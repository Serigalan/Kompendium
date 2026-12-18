package com.serigalan.kompendium

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import com.serigalan.kompendium.data.PageKeys
import com.serigalan.kompendium.data.Wiki
import com.serigalan.kompendium.ui.MenuSection
import com.serigalan.kompendium.ui.Place
import com.serigalan.kompendium.ui.Screen
import java.io.File
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Answers like Wikipedia from the test fixtures; pictures are not available. */
class FakeWikipedia : Interceptor {
    private val pages = mapOf(
        "Gewöhnliche_Wespenbiene" to "gewoehnliche_wespenbiene.html",
        "Nomada_fucata" to "gewoehnliche_wespenbiene.html",
        "Honigbienen" to "honigbienen.html",
        "Wildbiene_des_Jahres" to "wildbiene_des_jahres.html",
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val path = url.pathSegments
        val (code, body, type) = when {
            "featured" in path -> Triple(200, fixture("feed_news.json"), "application/json")
            path.take(4) == listOf("w", "rest.php", "v1", "page") -> {
                val file = pages[path[4]]
                if (file != null) Triple(200, fixture(file), "text/html") else Triple(404, "{}", "application/json")
            }
            "search" in path -> Triple(
                200,
                """{"pages":[
                    {"title":"Gewöhnliche Wespenbiene","description":"Art der Gattung Wespenbienen"},
                    {"title":"Honigbienen","description":"Gattung der Echten Bienen"},
                    {"title":"Wildbiene des Jahres","description":"jährlich gekürte Wildbienenart"}]}""",
                "application/json",
            )
            else -> Triple(404, "", "text/plain")
        }
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Not Found")
            .body(body.toResponseBody(type.toMediaType()))
            .build()
    }
}

class TestApp : KompendiumApp() {
    override fun createWiki(): Wiki = Wiki(OkHttpClient.Builder().addInterceptor(FakeWikipedia()).build())
}

/**
 * Drives the real activity on a Kompakt-sized screen (480 × 800 px, hdpi) and saves
 * screenshots to build/shots for a visual check. It runs in German, the language of the
 * fixture articles.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "de-w320dp-h533dp-hdpi", application = TestApp::class)
class UiTest {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val activity get() = rule.activity

    /** Lets coroutines on the IO dispatcher finish and the UI recompose. */
    private fun settle() {
        repeat(4) {
            rule.waitForIdle()
            Thread.sleep(40)
        }
        rule.waitForIdle()
    }

    private fun str(id: Int, vararg args: Any): String = activity.getString(id, *args)

    private fun ui(block: () -> Unit) {
        rule.runOnUiThread(block)
        settle()
    }

    private fun waitForText(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        settle()
    }

    private fun shot(name: String) {
        settle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun press(keyCode: Int) = ui {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun openLink(title: String) {
        val uri = Uri.parse("https://de.wikipedia.org/wiki/" + Uri.encode(title.replace(' ', '_')))
        ui { activity.handle(Intent(Intent.ACTION_VIEW, uri)) }
        waitForText(str(R.string.overview))
    }

    @Test fun screens() {
        waitForText("Beide Kammern")
        shot("01-home")

        ui { activity.nav.open(Screen.News(0)) }
        shot("02-news-story")

        ui { activity.nav.tab(Place.SEARCH) }
        ui { activity.nav.tab(Place.MENU) }
        shot("04-menu")
        // The menu fits on one page, so it has no page bar; the article languages need more.
        rule.onAllNodesWithContentDescription(str(R.string.page_next)).assertCountEquals(0)
        ui { activity.nav.open(Screen.MenuPage(MenuSection.LANGUAGE)) }
        shot("04-menu-language")
        ui { activity.nav.open(Screen.Languages) }
        rule.onNodeWithContentDescription(str(R.string.page_next)).assertExists()

        openLink("Honigbienen")
        shot("05-article-start")

        ui { activity.nav.tab(Place.TABS) }
        shot("06-tabs")
        // One tab fits on one page: no page bar.
        rule.onAllNodesWithContentDescription(str(R.string.page_next)).assertCountEquals(0)
    }

    @Test fun search() {
        ui { activity.nav.tab(Place.SEARCH) }
        rule.onNode(hasSetTextAction()).performTextInput("Biene")
        rule.onNodeWithContentDescription(str(R.string.search_action)).performClick()
        waitForText("Honigbienen")
        shot("03-search")
        rule.onNodeWithText("Honigbienen").performClick()
        waitForText(str(R.string.overview))
        assertEquals("Honigbienen", activity.store.tabs.first().spot.title)
    }

    @Test fun volumeKeysTurnPagesAndChapters() {
        val store = activity.store
        assertEquals(PageKeys.DOWN_FORWARD, store.settings.pageKeys)
        openLink("Honigbienen")
        val tab = store.tabs.first()
        assertEquals("Honigbienen", tab.spot.title)
        assertEquals(-1, tab.spot.chapter)
        assertEquals(0, tab.spot.item)

        // Volume down turns to the next page of the start page.
        press(KeyEvent.KEYCODE_VOLUME_DOWN)
        val afterOne = store.tab(tab.id)!!.spot
        assertEquals(-1, afterOne.chapter)
        assertTrue("page did not turn: $afterOne", afterOne.item > 0)
        shot("07-article-page-2")

        // Volume up goes back to the first page.
        press(KeyEvent.KEYCODE_VOLUME_UP)
        assertEquals(0, store.tab(tab.id)!!.spot.item)

        // Turning past the last page opens the first chapter.
        repeat(30) { if (store.tab(tab.id)!!.spot.chapter < 0) press(KeyEvent.KEYCODE_VOLUME_DOWN) }
        assertEquals(0, store.tab(tab.id)!!.spot.chapter)
        shot("08-chapter-facts")
        repeat(40) { if (store.tab(tab.id)!!.spot.chapter < 1) press(KeyEvent.KEYCODE_VOLUME_DOWN) }
        assertEquals(1, store.tab(tab.id)!!.spot.chapter)
        shot("09-chapter-2")

        // At the first page of a chapter, the previous key lands on the end of the previous chapter.
        press(KeyEvent.KEYCODE_VOLUME_UP)
        assertEquals(0, store.tab(tab.id)!!.spot.chapter)

        // With page keys switched off, the volume keys are left to the system.
        ui { store.update { it.copy(pageKeys = PageKeys.OFF) } }
        val before = store.tab(tab.id)!!.spot
        press(KeyEvent.KEYCODE_VOLUME_DOWN)
        assertEquals(before, store.tab(tab.id)!!.spot)
    }

    @Test fun swipeTurnsThePage() {
        openLink("Honigbienen")
        val store = activity.store
        val id = store.tabs.first().id
        rule.onRoot().performTouchInput { swipeUp(startY = centerY + 150f, endY = centerY - 150f) }
        settle()
        assertTrue(store.tab(id)!!.spot.item > 0)
        rule.onRoot().performTouchInput { swipeRight(startX = centerX - 150f, endX = centerX + 150f) }
        settle()
        assertEquals(0, store.tab(id)!!.spot.item)
    }

    /** Layout of the text that contains [text]. */
    private fun layoutOf(text: String): TextLayoutResult {
        val node = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().first()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.first()
    }

    private fun styleOf(text: String): TextStyle = layoutOf(text).layoutInput.style

    @Test fun justifiedAndHyphenatedTextCanBeSwitchedOff() {
        val store = activity.store
        assertTrue(store.settings.justify && store.settings.hyphenate)
        openLink("Honigbienen")
        val lead = "Gattung aus der Familie"
        styleOf(lead).let {
            assertEquals(TextAlign.Justify, it.textAlign)
            assertEquals(Hyphens.Auto, it.hyphens)
            assertEquals("de", it.localeList?.first()?.language)
        }
        ui { store.update { it.copy(justify = false, hyphenate = false) } }
        styleOf(lead).let {
            assertEquals(TextAlign.Start, it.textAlign)
            assertEquals(Hyphens.None, it.hyphens)
        }
        shot("13-ragged")
    }

    @Test fun languagesFollowThePhone() {
        val store = activity.store
        assertEquals(null, store.settings.lang)
        assertEquals("de", store.settings.articleLang)
        assertEquals(null, store.settings.appLang)
        ui { activity.nav.tab(Place.MENU) }
        waitForText("Menü")

        // The interface switches language at once, without restarting.
        ui { store.update { it.copy(appLang = "en") } }
        waitForText("Downloads")
        assertTrue(rule.onAllNodesWithText("Menu").fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("Menü").fetchSemanticsNodes().isEmpty())
        shot("15-menu-english")
    }

    @Test fun articlesCanBeDownloaded() {
        val store = activity.store
        openLink("Honigbienen")
        rule.onNodeWithContentDescription(str(R.string.download)).performClick()
        settle() // the download resumes on the main looper, which only runs while the rule idles it
        rule.waitUntil(10_000) { store.isDownloaded("de", "Honigbienen") }
        settle()
        rule.onNodeWithContentDescription(str(R.string.download_remove)).assertExists()
        assertTrue(store.downloads.first().pictures.isNotEmpty())

        ui { activity.nav.tab(Place.MENU) }
        ui { activity.nav.open(Screen.Downloads) }
        waitForText("Honigbienen")
        shot("14-downloads")
        rule.onNodeWithContentDescription(str(R.string.download_remove)).performClick()
        settle()
        assertTrue(store.downloads.isEmpty())
        waitForText(str(R.string.downloads_none))
    }

    @Test fun imagesCanBeExpandedAndTabBarHidden() {
        val store = activity.store
        openLink("Gewöhnliche Wespenbiene")
        shot("10-picture-collapsed")
        rule.onNodeWithText(str(R.string.picture_show)).performClick()
        settle()
        rule.onNodeWithText(str(R.string.picture_hide)).assertExists()
        shot("11-picture-open")
        ui { store.update { it.copy(tabBar = false) } }
        rule.onNodeWithText(str(R.string.tab_menu)).assertDoesNotExist()
        shot("12-without-tab-bar")
    }
}
