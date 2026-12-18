package com.serigalan.kompendium.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.text.TextMMD
import com.serigalan.kompendium.R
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
    data class Failed(@StringRes val message: Int, val detail: String? = null) : Load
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
                Header(spot.title, stringResource(R.string.loading), left = HeaderAction(Glyphs.Back, stringResource(R.string.back)) { back() })
                Message(stringResource(R.string.article_loading))
            }
            is Load.Failed -> {
                Header(spot.title, stringResource(R.string.not_loaded), left = HeaderAction(Glyphs.Back, stringResource(R.string.back)) { back() })
                val page = remember { PagedState() }
                PagedList(page) {
                    Note(stringResource(state.message, state.detail.orEmpty()))
                    WideButton(stringResource(R.string.retry), trailing = null, modifier = Modifier.pagedItem(before = 16.dp)) { refreshes++ }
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
        ?: if (e.notFound) Load.Failed(R.string.article_not_found) else Load.Failed(R.string.article_failed, e.message)
} catch (e: IOException) {
    store.cached(lang, title)?.let { Load.Ready(it) }
        ?: Load.Failed(R.string.article_offline)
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
    val factsTitle = stringResource(R.string.facts)
    fun titleOf(c: Int): String = chapters[c].let { if (it.facts) factsTitle else it.title }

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
            it.copy(chapter = c, item = item, char = 0, fragment = null, chapterTitle = if (c >= 0) titleOf(c) else null)
        }
    }

    fun goChapter(c: Int, atEnd: Boolean = false) {
        if (c !in chapters.indices) return
        pending.atEnd = atEnd
        store.updateSpot(tabId) { it.copy(chapter = c, item = 0, char = 0, chapterTitle = titleOf(c)) }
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

    // A downloaded article that was loaded again is saved again, with its new pictures.
    LaunchedEffect(article.lang, article.title, article.fetched) {
        val download = store.downloads.firstOrNull { it.lang == article.lang && it.title == article.title }
        if (download != null && article.fetched > download.time) store.startDownload(article)
    }

    if (chapter == null) {
        Header(
            title = article.displayTitle,
            subtitle = stringResource(R.string.overview),
            left = HeaderAction(Glyphs.Back, stringResource(R.string.back), onClick = onBack),
            extra = downloadButton(store, article),
            right = if (chapters.isNotEmpty()) chapterButton(0, forward = true) { goChapter(0) } else null,
        )
        ReaderBody(page, onEdge = { forward -> if (forward) goChapter(0) }) {
            startItems(article).forEach { item ->
                when (item) {
                    StartItem.Title -> PageText(AnnotatedString(article.displayTitle), headingStyle(1))
                    StartItem.LeadImage -> BlockItem(article.leadImage!!, ::follow, expanded)
                    is StartItem.Lead -> BlockItem(item.block, ::follow, expanded)
                    StartItem.Contents -> ListHeading(stringResource(R.string.chapters))
                    StartItem.Appendix -> ListHeading(stringResource(R.string.appendix))
                    is StartItem.ChapterLink -> WideButton(
                        label = titleOf(item.index),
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
            subtitle = stringResource(R.string.chapter_titled, chapter + 1, titleOf(chapter)),
            left = if (chapter == 0) {
                HeaderAction(Glyphs.Overview, stringResource(R.string.overview), outlined = true) { toStart(0) }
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
            PageText(AnnotatedString(titleOf(chapter)), headingStyle(2), heading = true)
            current.blocks.forEach { BlockItem(it, ::follow, expanded) }
        }
    }
}

/** Saves the article for reading offline; once saved, the same button removes it again. */
@Composable
private fun downloadButton(store: Store, article: Article): HeaderAction {
    val busy = (article.lang + "|" + article.title) in store.downloading
    val downloaded = store.isDownloaded(article.lang, article.title)
    return HeaderAction(
        icon = if (downloaded) Glyphs.Downloaded else Glyphs.Download,
        description = stringResource(
            when {
                busy -> R.string.download_running
                downloaded -> R.string.download_remove
                else -> R.string.download
            },
        ),
        enabled = !busy,
        outlined = true,
    ) {
        if (downloaded) store.removeDownload(article.lang, article.title) else store.startDownload(article)
    }
}

/** Outlined header button "← C2" or "C4 →" for the chapter with index [index]. */
@Composable
private fun chapterButton(index: Int, forward: Boolean, onClick: () -> Unit) = HeaderAction(
    icon = if (forward) Glyphs.Forward else Glyphs.Back,
    description = stringResource(if (forward) R.string.chapter_forward else R.string.chapter_backward, index + 1),
    label = stringResource(R.string.chapter_short, index + 1),
    labelFirst = forward,
    onClick = onClick,
)

@Composable
private fun SourceNote(article: Article, onRefresh: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val date = if (article.fetched > 0) DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(article.fetched)) else null
    Column(Modifier.pagedItem(before = 24.dp)) {
        PageText(
            AnnotatedString(
                if (date != null) stringResource(R.string.source_note_dated, article.title, article.lang, date)
                else stringResource(R.string.source_note, article.title, article.lang),
            ),
            smallStyle().copy(color = Faint),
            paged = false,
        )
        WideButton(stringResource(R.string.reload_article), trailing = null, modifier = Modifier.padding(top = 10.dp), onClick = onRefresh)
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
            text = stringResource(R.string.page_of, state.page + 1, state.count),
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
            textAlign = TextAlign.Center,
        )
    }
}
