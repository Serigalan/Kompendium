package com.serigalan.kompendium.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.text.TextMMD
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.serigalan.kompendium.data.Article
import com.serigalan.kompendium.data.Block
import com.serigalan.kompendium.data.Store
import com.serigalan.kompendium.data.Tab
import com.serigalan.kompendium.data.WikiException
import java.io.IOException
import java.text.DateFormat
import java.util.Date

private sealed interface Load {
    data object Loading : Load
    data class Ready(val article: Article) : Load
    data class Failed(val message: String) : Load
}

/** What the article start page shows, one paged child each, in order. */
sealed interface StartItem {
    data object Title : StartItem
    data object LeadImage : StartItem
    data class Lead(val block: Block) : StartItem
    data object Contents : StartItem
    data object Appendix : StartItem
    data class ChapterLink(val index: Int) : StartItem
    data object Source : StartItem
}

fun startItems(article: Article): List<StartItem> = buildList {
    add(StartItem.Title)
    if (article.leadImage != null) add(StartItem.LeadImage)
    // Pictures float beside the lead on a wide screen; here they follow the text, so the
    // summary starts right under the title.
    article.lead.filter { it !is Block.Image }.forEach { add(StartItem.Lead(it)) }
    article.lead.filterIsInstance<Block.Image>().forEach { add(StartItem.Lead(it)) }
    val main = article.chapters.indices.filter { !article.chapters[it].appendix }
    val appendix = article.chapters.indices.filter { article.chapters[it].appendix }
    if (main.isNotEmpty()) {
        add(StartItem.Contents)
        main.forEach { add(StartItem.ChapterLink(it)) }
    }
    if (appendix.isNotEmpty()) {
        add(StartItem.Appendix)
        appendix.forEach { add(StartItem.ChapterLink(it)) }
    }
    add(StartItem.Source)
}

/** Paged child index of the first block of a chapter page (the chapter title comes first). */
private const val CHAPTER_TITLE_ITEMS = 1

private class Pending {
    var atEnd = false
}

@Composable
fun ReadScreen(nav: Nav, tabId: Long) {
    val store = LocalStore.current
    val tab = store.tab(tabId)
    if (tab == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }
    val spot = tab.spot
    val key = spot.lang + "|" + spot.title
    var refreshes by remember(key) { mutableIntStateOf(0) }
    val loaded by produceState<Pair<String, Load>>(key to Load.Loading, key, refreshes) {
        value = key to load(store, spot.lang, spot.title, refresh = refreshes > 0)
    }
    val state = if (loaded.first == key) loaded.second else Load.Loading

    fun back() {
        when {
            spot.chapter >= 0 -> {
                val article = (state as? Load.Ready)?.article
                val item = article?.let { a ->
                    startItems(a).indexOfFirst { it is StartItem.ChapterLink && it.index == spot.chapter }
                }?.coerceAtLeast(0) ?: 0
                store.updateSpot(tabId) { it.copy(chapter = -1, item = item, char = 0, chapterTitle = null) }
            }
            tab.history.size > 1 -> store.updateTab(tabId) { it.copy(history = it.history.dropLast(1)) }
            else -> nav.back()
        }
    }
    BackHandler(enabled = spot.chapter >= 0 || tab.history.size > 1) { back() }

    Column(Modifier.fillMaxSize()) {
        when (state) {
            Load.Loading -> {
                Header(spot.title, "Wird geladen …", left = HeaderAction(Glyphs.Back, "Zurück") { back() })
                Message("Artikel wird geladen …")
            }
            is Load.Failed -> {
                Header(spot.title, "Nicht geladen", left = HeaderAction(Glyphs.Back, "Zurück") { back() })
                val page = remember { PagedState() }
                PagedList(page) {
                    Note(state.message)
                    WideButton("Erneut versuchen", trailing = null, modifier = Modifier.pagedItem(before = 16.dp)) { refreshes++ }
                }
            }
            is Load.Ready -> CompositionLocalProvider(LocalTextLang provides state.article.lang) {
                ArticleView(
                    store = store,
                    tab = tab,
                    article = state.article,
                    onBack = ::back,
                    onRefresh = { refreshes++ },
                )
            }
        }
    }
}

private suspend fun load(store: Store, lang: String, title: String, refresh: Boolean): Load = try {
    Load.Ready(store.article(lang, title, refresh))
} catch (e: WikiException) {
    store.cached(lang, title)?.let { Load.Ready(it) }
        ?: Load.Failed(if (e.notFound) "Diesen Artikel gibt es in der Wikipedia nicht." else "Der Artikel konnte nicht geladen werden (${e.message}).")
} catch (e: IOException) {
    store.cached(lang, title)?.let { Load.Ready(it) }
        ?: Load.Failed("Keine Verbindung. Der Artikel ist noch nicht offline gespeichert.")
}

@Composable
private fun Message(text: String) {
    val page = remember { PagedState() }
    PagedList(page) { Note(text) }
}

@Composable
private fun ArticleView(
    store: Store,
    tab: Tab,
    article: Article,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val spot = tab.spot
    val tabId = tab.id
    val pending = remember { Pending() }
    val expanded = remember(article.lang, article.title) { mutableStateMapOf<String, Boolean>() }
    val chapters = article.chapters

    // A redirect lands on another title; remember the real one.
    LaunchedEffect(article.title, spot.title) {
        if (article.title != spot.title) store.updateSpot(tabId) { it.copy(title = article.title) }
    }
    // Links like "Title#Anchor" open the chapter that holds the anchor.
    LaunchedEffect(spot.fragment) {
        val fragment = spot.fragment ?: return@LaunchedEffect
        val c = chapters.indexOfFirst { fragment in it.anchors }
        val item = if (c >= 0) {
            chapters[c].blocks.indexOfFirst { it is Block.Heading && it.anchor == fragment }
                .let { if (it < 0) 0 else it + CHAPTER_TITLE_ITEMS }
        } else 0
        store.updateSpot(tabId) {
            it.copy(chapter = c, item = item, char = 0, fragment = null, chapterTitle = chapters.getOrNull(c)?.title)
        }
    }

    fun goChapter(c: Int, atEnd: Boolean = false) {
        if (c !in chapters.indices) return
        pending.atEnd = atEnd
        store.updateSpot(tabId) { it.copy(chapter = c, item = 0, char = 0, chapterTitle = chapters[c].title) }
    }

    fun toStart(fromChapter: Int) {
        val item = startItems(article).indexOfFirst { it is StartItem.ChapterLink && it.index == fromChapter }
        store.updateSpot(tabId) { it.copy(chapter = -1, item = item.coerceAtLeast(0), char = 0, chapterTitle = null) }
    }

    fun follow(target: String) {
        val next = store.spotFor(article.lang, target)
        if (next.title == article.title || next.title == spot.title) {
            if (next.fragment != null) store.updateSpot(tabId) { it.copy(fragment = next.fragment) }
            return
        }
        store.updateTab(tabId) { it.copy(history = it.history + next) }
    }

    val chapter = spot.chapter.takeIf { it in chapters.indices }
    val page = remember(tabId, article.lang, article.title, chapter, tab.history.size) {
        PagedState(com.serigalan.kompendium.ui.Anchor(spot.item, spot.char), atEnd = pending.atEnd).also { pending.atEnd = false }
    }
    LaunchedEffect(page, page.page) {
        val a = page.anchor ?: return@LaunchedEffect
        store.updateSpot(tabId) { if (it.item != a.item || it.char != a.char) it.copy(item = a.item, char = a.char) else it }
    }

    if (chapter == null) {
        Header(
            title = article.displayTitle,
            subtitle = "Übersicht",
            left = HeaderAction(Glyphs.Back, "Zurück", onClick = onBack),
            right = if (chapters.isNotEmpty()) chapterButton(0, forward = true) { goChapter(0) } else null,
        )
        ReaderBody(page, onEdge = { forward -> if (forward) goChapter(0) }) {
            startItems(article).forEach { item ->
                when (item) {
                    StartItem.Title -> PageText(AnnotatedString(article.displayTitle), headingStyle(1))
                    StartItem.LeadImage -> BlockItem(article.leadImage!!, ::follow, expanded)
                    is StartItem.Lead -> BlockItem(item.block, ::follow, expanded)
                    StartItem.Contents -> ListHeading("Kapitel")
                    StartItem.Appendix -> ListHeading("Anhang")
                    is StartItem.ChapterLink -> WideButton(
                        label = chapters[item.index].title,
                        modifier = Modifier.pagedItem(before = 8.dp),
                    ) { goChapter(item.index) }
                    StartItem.Source -> SourceNote(article, onRefresh)
                }
            }
        }
    } else {
        val current = chapters[chapter]
        Header(
            title = article.displayTitle,
            subtitle = "Kapitel ${chapter + 1}: ${current.title}",
            left = if (chapter == 0) {
                HeaderAction(Glyphs.Overview, "Übersicht", outlined = true) { toStart(0) }
            } else {
                chapterButton(chapter - 1, forward = false) { goChapter(chapter - 1) }
            },
            right = if (chapter < chapters.lastIndex) chapterButton(chapter + 1, forward = true) { goChapter(chapter + 1) } else null,
            onTitle = { toStart(chapter) },
        )
        ReaderBody(
            page,
            onEdge = { forward ->
                when {
                    forward -> goChapter(chapter + 1)
                    chapter > 0 -> goChapter(chapter - 1, atEnd = true)
                    else -> toStart(0)
                }
            },
        ) {
            PageText(AnnotatedString(current.title), headingStyle(2), heading = true)
            current.blocks.forEach { BlockItem(it, ::follow, expanded) }
        }
    }
}

/** Outlined header button "← K2" or "K4 →" for the chapter with index [index]. */
private fun chapterButton(index: Int, forward: Boolean, onClick: () -> Unit) = HeaderAction(
    icon = if (forward) Glyphs.Forward else Glyphs.Back,
    description = if (forward) "Weiter zu Kapitel ${index + 1}" else "Zurück zu Kapitel ${index + 1}",
    label = "K${index + 1}",
    labelFirst = forward,
    onClick = onClick,
)

@Composable
private fun SourceNote(article: Article, onRefresh: () -> Unit) {
    val date = if (article.fetched > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(article.fetched)) else null
    Column(Modifier.pagedItem(before = 24.dp)) {
        PageText(
            AnnotatedString(
                "Quelle: Artikel »${article.title}« der Wikipedia (${article.lang}.wikipedia.org), " +
                    "Lizenz CC BY-SA 4.0" + (date?.let { ", abgerufen am $it" } ?: "") + ".",
            ),
            smallStyle().copy(color = Faint),
            paged = false,
        )
        WideButton("Artikel neu laden", trailing = null, modifier = Modifier.padding(top = 10.dp), onClick = onRefresh)
    }
}

/**
 * The reading area: paged text, swipes and page keys, the page number below the text;
 * past either end [onEdge] is called.
 */
@Composable
private fun ReaderBody(state: PagedState, onEdge: (forward: Boolean) -> Unit, content: @Composable () -> Unit) {
    val turn: (Boolean) -> Unit = { forward -> if (!state.turn(forward)) onEdge(forward) }
    KeyTurnTarget(turn)
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 4.dp),
        ) {
            CompositionLocalProvider(LocalPageSize provides DpSize(maxWidth, maxHeight)) {
                Paged(state, Modifier.fillMaxSize(), onTurn = turn, content = content)
            }
        }
        TextMMD(
            text = "Seite ${state.page + 1} von ${state.count}",
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
            textAlign = TextAlign.Center,
        )
    }
}
