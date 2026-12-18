package com.serigalan.kompendium.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.radio_button.RadioButtonMMD
import com.mudita.mmd.components.switcher.SwitchMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD
import com.serigalan.kompendium.BuildConfig
import com.serigalan.kompendium.R
import com.serigalan.kompendium.data.APP_LANGUAGES
import com.serigalan.kompendium.data.LANGUAGES
import com.serigalan.kompendium.data.NewsItem
import com.serigalan.kompendium.data.PageKeys
import com.serigalan.kompendium.data.Rich
import com.serigalan.kompendium.data.Span
import com.serigalan.kompendium.data.Store
import com.serigalan.kompendium.data.Tab
import com.serigalan.kompendium.data.TextSize
import com.serigalan.kompendium.data.systemAppLang
import com.serigalan.kompendium.data.systemArticleLang
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun languageName(code: String): String = LANGUAGES.firstOrNull { it.first == code }?.second ?: code

/** Opens [title] in a tab (a new one, or the open tab that already shows it). */
fun openArticle(store: Store, nav: Nav, lang: String, title: String) {
    nav.read(store.open(lang, title))
}

private const val NEWS_MAX_AGE = 30 * 60 * 1000L

// ---- Home -------------------------------------------------------------------------------------

@Composable
fun HomeScreen(nav: Nav, session: Session) {
    val store = LocalStore.current
    val lang = store.settings.articleLang
    LaunchedEffect(lang) {
        val stale = System.currentTimeMillis() - session.newsAt > NEWS_MAX_AGE
        if (session.newsLang != lang) {
            session.news = withContext(Dispatchers.IO) { store.cachedNews(lang) }
            session.newsLang = lang
        } else if (!stale && session.news != null) {
            return@LaunchedEffect
        }
        session.newsError = null
        try {
            session.news = store.news(lang)
            session.newsAt = System.currentTimeMillis()
        } catch (e: IOException) {
            session.newsError = if (session.news == null) R.string.news_offline else R.string.news_offline_cached
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header(title = stringResource(R.string.app_name), subtitle = stringResource(R.string.wikipedia_language, languageName(lang)))
        val state = remember { PagedState() }
        PagedList(state) {
            WideButton(label = stringResource(R.string.search_wikipedia), leading = Glyphs.Search, trailing = null) { nav.tab(Place.SEARCH) }
            ListHeading(stringResource(R.string.in_the_news))
            val news = session.news
            when {
                news == null && session.newsError == null -> Note(stringResource(R.string.news_loading))
                news != null && news.isEmpty() -> Note(stringResource(R.string.news_none))
            }
            news.orEmpty().take(3).forEachIndexed { i, item ->
                NewsEntry(item) { nav.open(Screen.News(i)) }
                ListRule()
            }
            session.newsError?.let { Note(stringResource(it)) }
        }
    }
}

private fun Rich.withoutLinks(): Rich = copy(spans = spans.filter { it.kind != Span.Kind.LINK })

@Composable
private fun NewsEntry(item: NewsItem, onClick: () -> Unit) {
    val text = remember(item) { item.story.withoutLinks().toAnnotated() }
    PageText(
        text = text,
        style = readingStyle(),
        modifier = Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick),
    )
}

@Composable
fun NewsScreen(nav: Nav, session: Session, index: Int) {
    val store = LocalStore.current
    val news = session.news.orEmpty()
    val item = news.getOrNull(index)
    Column(Modifier.fillMaxSize()) {
        Header(
            title = stringResource(R.string.in_the_news),
            subtitle = if (item != null) stringResource(R.string.news_story_of, index + 1, news.size.coerceAtMost(3)) else null,
            left = HeaderAction(Glyphs.Back, stringResource(R.string.back)) { nav.back() },
        )
        val state = remember(index) { PagedState() }
        val lang = session.newsLang ?: store.settings.articleLang
        PagedList(state) {
            if (item == null) {
                Note(stringResource(R.string.news_gone))
                return@PagedList
            }
            val text = remember(item) { item.story.toAnnotated() }
            PageText(text, readingStyle(), onLink = { openArticle(store, nav, lang, it) })
            if (item.links.isNotEmpty()) {
                ListHeading(stringResource(R.string.news_articles))
                item.links.forEach { link ->
                    WideButton(label = link.title, detail = link.description, modifier = Modifier.pagedItem(before = 8.dp)) {
                        openArticle(store, nav, lang, link.title)
                    }
                }
            }
        }
    }
}

// ---- Search -----------------------------------------------------------------------------------

@Composable
fun SearchScreen(nav: Nav, session: Session) {
    val store = LocalStore.current
    val lang = store.settings.articleLang
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var loading by remember { mutableStateOf(false) }
    var searches by remember { mutableIntStateOf(0) }

    fun run() {
        val query = session.query.trim()
        if (query.isEmpty()) return
        keyboard?.hide()
        focusManager.clearFocus()
        loading = true
        session.searchError = null
        scope.launch {
            try {
                session.results = store.wiki.search(lang, query)
            } catch (e: IOException) {
                session.results = null
                session.searchError = R.string.search_offline
            }
            loading = false
            searches++
        }
    }

    LaunchedEffect(Unit) {
        if (session.results == null && session.query.isEmpty()) focus.requestFocus()
    }

    Column(Modifier.fillMaxSize()) {
        Header(title = stringResource(R.string.tab_search), subtitle = stringResource(R.string.wikipedia_language, languageName(lang)))
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextFieldMMD(
                value = session.query,
                onValueChange = { session.query = it },
                modifier = Modifier.weight(1f).focusRequester(focus),
                singleLine = true,
                placeholder = { TextMMD(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyLarge) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButtonMMD(onClick = { run() }) {
                Icon(Glyphs.Search, contentDescription = stringResource(R.string.search_action), tint = Ink, modifier = Modifier.size(24.dp))
            }
        }
        Rule(thickness = 1.dp)
        val state = remember(searches) { PagedState() }
        PagedList(state) {
            val results = session.results
            when {
                loading -> Note(stringResource(R.string.search_running))
                session.searchError != null -> Note(stringResource(session.searchError!!))
                results == null -> Note(stringResource(R.string.search_prompt))
                results.isEmpty() -> Note(stringResource(R.string.search_no_results, session.query.trim()))
                else -> results.forEach { hit ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable(interactionSource = null, indication = null, role = Role.Button) {
                                openArticle(store, nav, lang, hit.title)
                            },
                    ) {
                        TextMMD(
                            text = hit.title,
                            style = readingStyle().copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detail = hit.description ?: hit.excerpt
                        if (!detail.isNullOrBlank()) {
                            TextMMD(text = detail, style = smallStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        DashedDivider(Modifier.padding(top = 10.dp))
                    }
                }
            }
        }
    }
}

// ---- Tabs -------------------------------------------------------------------------------------

@Composable
fun TabsScreen(nav: Nav) {
    val store = LocalStore.current
    val tabs = store.tabs
    Column(Modifier.fillMaxSize()) {
        Header(
            title = stringResource(R.string.tab_tabs),
            subtitle = if (tabs.isEmpty()) stringResource(R.string.tabs_none)
            else pluralStringResource(R.plurals.tabs_open, tabs.size, tabs.size),
        )
        val state = remember { PagedState() }
        PagedList(state) {
            if (tabs.isEmpty()) {
                Note(stringResource(R.string.tabs_empty))
            }
            tabs.toList().forEach { tab ->
                TabEntry(tab, onOpen = { nav.read(tab.id) }, onClose = { store.close(tab.id) })
            }
            if (tabs.size > 1) {
                WideButton(
                    label = stringResource(R.string.tabs_close_all),
                    trailing = Glyphs.Close,
                    modifier = Modifier.pagedItem(before = 20.dp),
                ) { store.closeAll() }
            }
        }
    }
}

@Composable
private fun TabEntry(tab: Tab, onOpen: () -> Unit, onClose: () -> Unit) {
    val spot = tab.spot
    val where = when {
        spot.chapter < 0 -> stringResource(R.string.overview)
        spot.chapterTitle.isNullOrEmpty() -> stringResource(R.string.chapter_number, spot.chapter + 1)
        else -> stringResource(R.string.chapter_titled, spot.chapter + 1, spot.chapterTitle)
    }
    EntryRow(spot.title, where, stringResource(R.string.tab_close), onOpen, onClose)
}

/** A list entry with a title, a second line and an outlined close button. */
@Composable
private fun EntryRow(title: String, detail: String, closeDescription: String, onOpen: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpen),
            ) {
                TextMMD(
                    text = title,
                    style = readingStyle().copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TextMMD(text = detail, style = smallStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            OutlinedIconButton(Glyphs.Close, closeDescription, onClose)
        }
        DashedDivider(Modifier.padding(top = 10.dp))
    }
}

// ---- Menu -------------------------------------------------------------------------------------

/** The parts of the menu, each on a page of its own. */
enum class MenuSection(@StringRes val title: Int) {
    PICTURES(R.string.pictures),
    TEXT(R.string.text),
    CONTROLS(R.string.controls),
    LANGUAGE(R.string.language),
    STORAGE(R.string.storage),
}

@Composable
fun MenuScreen(nav: Nav) {
    Column(Modifier.fillMaxSize()) {
        Header(title = stringResource(R.string.tab_menu))
        val state = remember { PagedState() }
        PagedList(state, inset = false) {
            MenuRow(stringResource(R.string.downloads)) { nav.open(Screen.Downloads) }
            MenuSection.entries.forEach { section ->
                MenuRow(stringResource(section.title)) { nav.open(Screen.MenuPage(section)) }
            }
            MenuRow(stringResource(R.string.about)) { nav.open(Screen.About) }
        }
    }
}

/**
 * A row of a list that reaches the screen edges, laid out like the settings rows of Mudita's
 * own apps: text from 16 dp, a control or chevron 16 dp from the right edge, and a dashed
 * divider below that starts at 16 dp and runs to the edge.
 */
@Composable
private fun ListRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.pagedItem(before = 0.dp).fillMaxWidth().then(modifier)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
        DashedDivider(Modifier.padding(start = 16.dp))
    }
}

/** A row that opens a page; a thin chevron at the end. */
@Composable
private fun MenuRow(label: String, onClick: () -> Unit) {
    ListRow(Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)) {
        TextMMD(
            text = label,
            modifier = Modifier.weight(1f),
            style = readingStyle(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Icon(Glyphs.RowNext, contentDescription = null, tint = Ink, modifier = Modifier.size(24.dp))
    }
}

/** A heading above a group of rows. */
@Composable
private fun MenuHeading(text: String) {
    PageText(
        AnnotatedString(text),
        headingStyle(3),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 2.dp),
        heading = true,
        before = 0.dp,
    )
}

@Composable
fun MenuPageScreen(nav: Nav, section: MenuSection) {
    val store = LocalStore.current
    val settings = store.settings
    Column(Modifier.fillMaxSize()) {
        Header(
            title = stringResource(section.title),
            left = HeaderAction(Glyphs.Back, stringResource(R.string.back)) { nav.back() },
        )
        val state = remember(section) { PagedState() }
        PagedList(state, inset = false) {
            when (section) {
                MenuSection.PICTURES -> {
                    SwitchRow(stringResource(R.string.pictures_show), settings.images) { on -> store.update { it.copy(images = on) } }
                    SwitchRow(
                        label = stringResource(R.string.pictures_collapsed),
                        checked = settings.imagesCollapsed,
                        enabled = settings.images,
                    ) { on -> store.update { it.copy(imagesCollapsed = on) } }
                }
                MenuSection.TEXT -> {
                    SwitchRow(stringResource(R.string.justify), settings.justify) { on -> store.update { it.copy(justify = on) } }
                    SwitchRow(stringResource(R.string.hyphenate), settings.hyphenate) { on -> store.update { it.copy(hyphenate = on) } }
                    MenuHeading(stringResource(R.string.text_size))
                    TextSize.entries.forEach { size ->
                        RadioRow(stringResource(size.label), settings.textSize == size) { store.update { it.copy(textSize = size) } }
                    }
                }
                MenuSection.CONTROLS -> {
                    MenuHeading(stringResource(R.string.tab_bar))
                    SwitchRow(stringResource(R.string.tab_bar_always), settings.tabBar) { on -> store.update { it.copy(tabBar = on) } }
                    MenuHeading(stringResource(R.string.page_keys))
                    PageKeys.entries.forEach { keys ->
                        RadioRow(stringResource(keys.label), settings.pageKeys == keys) { store.update { it.copy(pageKeys = keys) } }
                    }
                }
                MenuSection.LANGUAGE -> {
                    MenuHeading(stringResource(R.string.language_app))
                    RadioRow(stringResource(R.string.language_system, languageName(systemAppLang())), settings.appLang == null) {
                        store.update { it.copy(appLang = null) }
                    }
                    APP_LANGUAGES.forEach { (code, name) ->
                        RadioRow(name, settings.appLang == code) { store.update { it.copy(appLang = code) } }
                    }
                    MenuHeading(stringResource(R.string.language_articles))
                    val articles = settings.lang?.let { languageName(it) }
                        ?: stringResource(R.string.language_system, languageName(systemArticleLang()))
                    MenuRow(articles) { nav.open(Screen.Languages) }
                }
                MenuSection.STORAGE -> {
                    var cleared by remember { mutableIntStateOf(0) }
                    val cacheBytes by produceState(-1L, cleared) { value = withContext(Dispatchers.IO) { store.cacheBytes() } }
                    WideButton(
                        label = if (cacheBytes < 0) stringResource(R.string.clear_cache)
                        else stringResource(R.string.clear_cache_size, cacheBytes / 1_048_576.0),
                        modifier = Modifier.padding(16.dp),
                        trailing = null,
                    ) {
                        store.clearCache()
                        cleared++
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    ListRow(
        Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = null,
            indication = null,
            onValueChange = onChange,
        ),
    ) {
        TextMMD(text = label, modifier = Modifier.weight(1f), style = readingStyle().copy(color = if (enabled) Ink else Faint))
        Spacer(Modifier.width(8.dp))
        SwitchMMD(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    ListRow(
        Modifier.selectable(selected = selected, role = Role.RadioButton, interactionSource = null, indication = null, onClick = onSelect),
    ) {
        TextMMD(text = label, modifier = Modifier.weight(1f), style = readingStyle())
        Spacer(Modifier.width(8.dp))
        RadioButtonMMD(selected = selected, onClick = null)
    }
}

/** Language of articles, search and news. */
@Composable
fun LanguagesScreen(nav: Nav) {
    val store = LocalStore.current
    Column(Modifier.fillMaxSize()) {
        Header(
            title = stringResource(R.string.language_articles),
            subtitle = stringResource(R.string.language_for),
            left = HeaderAction(Glyphs.Back, stringResource(R.string.back)) { nav.back() },
        )
        val state = remember { PagedState() }
        PagedList(state, inset = false) {
            RadioRow(stringResource(R.string.language_system, languageName(systemArticleLang())), store.settings.lang == null) {
                store.update { it.copy(lang = null) }
                nav.back()
            }
            LANGUAGES.forEach { (code, name) ->
                RadioRow("$name ($code)", store.settings.lang == code) {
                    store.update { it.copy(lang = code) }
                    nav.back()
                }
            }
        }
    }
}

// ---- Downloads --------------------------------------------------------------------------------

@Composable
fun DownloadsScreen(nav: Nav) {
    val store = LocalStore.current
    val downloads = store.downloads
    val bytes by produceState(0L, downloads.toList()) { value = withContext(Dispatchers.IO) { store.downloadBytes() } }
    val locale = LocalConfiguration.current.locales[0]
    Column(Modifier.fillMaxSize()) {
        Header(
            title = stringResource(R.string.downloads),
            subtitle = if (downloads.isEmpty()) stringResource(R.string.downloads_none)
            else pluralStringResource(R.plurals.downloads_count, downloads.size, downloads.size, bytes / 1_048_576.0),
            left = HeaderAction(Glyphs.Back, stringResource(R.string.back)) { nav.back() },
        )
        val state = remember { PagedState() }
        PagedList(state) {
            if (downloads.isEmpty()) Note(stringResource(R.string.downloads_empty))
            downloads.toList().forEach { download ->
                val date = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(download.time))
                EntryRow(
                    title = download.title,
                    detail = "$date · ${languageName(download.lang)}",
                    closeDescription = stringResource(R.string.download_remove),
                    onOpen = { openArticle(store, nav, download.lang, download.title) },
                    onClose = { store.removeDownload(download.lang, download.title) },
                )
            }
        }
    }
}

@Composable
fun AboutScreen(nav: Nav) {
    Column(Modifier.fillMaxSize()) {
        Header(
            title = stringResource(R.string.about),
            subtitle = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
            left = HeaderAction(Glyphs.Back, stringResource(R.string.back)) { nav.back() },
        )
        val state = remember { PagedState() }
        PagedList(state) {
            val style = readingStyle()
            val small = smallStyle()
            PageText(AnnotatedString(stringResource(R.string.about_intro)), style)
            ListHeading(stringResource(R.string.about_content))
            PageText(AnnotatedString(stringResource(R.string.about_content_text)), style)
            PageText(AnnotatedString(stringResource(R.string.about_trademark)), small)
            ListHeading(stringResource(R.string.about_software))
            PageText(AnnotatedString(stringResource(R.string.about_software_text)), small)
            PageText(AnnotatedString(stringResource(R.string.about_source)), small)
        }
    }
}
