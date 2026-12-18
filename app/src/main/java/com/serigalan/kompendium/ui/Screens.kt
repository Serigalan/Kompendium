package com.serigalan.kompendium.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import com.serigalan.kompendium.data.LANGUAGES
import com.serigalan.kompendium.data.NewsItem
import com.serigalan.kompendium.data.PageKeys
import com.serigalan.kompendium.data.Rich
import com.serigalan.kompendium.data.Span
import com.serigalan.kompendium.data.Store
import com.serigalan.kompendium.data.Tab
import com.serigalan.kompendium.data.TextSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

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
    val lang = store.settings.lang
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
            session.newsError = if (session.news == null) "Keine Verbindung. Nachrichten können nicht geladen werden."
            else "Keine Verbindung – zuletzt geladene Nachrichten."
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header(title = "Kompendium", subtitle = "Wikipedia · ${languageName(lang)}")
        val state = remember { PagedState() }
        PagedList(state) {
            WideButton(label = "Wikipedia durchsuchen", leading = Glyphs.Search, trailing = null) { nav.tab(Place.SEARCH) }
            ListHeading("In den Nachrichten")
            val news = session.news
            when {
                news == null && session.newsError == null -> Note("Nachrichten werden geladen …")
                news != null && news.isEmpty() -> Note("Für diese Sprache gibt es keine Nachrichten.")
            }
            news.orEmpty().take(3).forEachIndexed { i, item ->
                if (i > 0) ListRule()
                NewsEntry(item) { nav.open(Screen.News(i)) }
            }
            session.newsError?.let { Note(it) }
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
            title = "In den Nachrichten",
            subtitle = if (item != null) "Meldung ${index + 1} von ${news.size.coerceAtMost(3)}" else null,
            left = HeaderAction(Glyphs.Back, "Zurück") { nav.back() },
        )
        val state = remember(index) { PagedState() }
        val lang = session.newsLang ?: store.settings.lang
        PagedList(state) {
            if (item == null) {
                Note("Diese Meldung ist nicht mehr verfügbar.")
                return@PagedList
            }
            val text = remember(item) { item.story.toAnnotated() }
            PageText(text, readingStyle(), onLink = { openArticle(store, nav, lang, it) })
            if (item.links.isNotEmpty()) {
                ListHeading("Artikel zur Meldung")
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
    val lang = store.settings.lang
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
                session.searchError = "Keine Verbindung. Die Suche braucht Internet."
            }
            loading = false
            searches++
        }
    }

    LaunchedEffect(Unit) {
        if (session.results == null && session.query.isEmpty()) focus.requestFocus()
    }

    Column(Modifier.fillMaxSize()) {
        Header(title = "Suche", subtitle = "Wikipedia · ${languageName(lang)}")
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextFieldMMD(
                value = session.query,
                onValueChange = { session.query = it },
                modifier = Modifier.weight(1f).focusRequester(focus),
                singleLine = true,
                placeholder = { TextMMD("Suchbegriff", style = MaterialTheme.typography.bodyLarge) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButtonMMD(onClick = { run() }) {
                Icon(Glyphs.Search, contentDescription = "Suchen", tint = Ink, modifier = Modifier.size(24.dp))
            }
        }
        Rule(thickness = 1.dp)
        val state = remember(searches) { PagedState() }
        PagedList(state) {
            val results = session.results
            when {
                loading -> Note("Suche läuft …")
                session.searchError != null -> Note(session.searchError!!)
                results == null -> Note("Suchbegriff eingeben und auf die Lupe tippen.")
                results.isEmpty() -> Note("Keine Treffer für »${session.query.trim()}«.")
                else -> results.forEachIndexed { i, hit ->
                    if (i > 0) ListRule()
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
            title = "Tabs",
            subtitle = when (tabs.size) {
                0 -> "Keine offenen Artikel"
                1 -> "1 offener Artikel"
                else -> "${tabs.size} offene Artikel"
            },
        )
        val state = remember { PagedState() }
        PagedList(state) {
            if (tabs.isEmpty()) {
                Note("Artikel aus der Suche und den Nachrichten erscheinen hier und bleiben ohne Internet lesbar.")
            }
            tabs.toList().forEachIndexed { i, tab ->
                if (i > 0) ListRule()
                TabEntry(tab, onOpen = { nav.read(tab.id) }, onClose = { store.close(tab.id) })
            }
            if (tabs.size > 1) {
                WideButton(
                    label = "Alle Tabs schließen",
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpen),
        ) {
            TextMMD(
                text = spot.title,
                style = readingStyle().copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val where = if (spot.chapter < 0) "Übersicht"
            else "Kapitel ${spot.chapter + 1}" + (spot.chapterTitle?.let { ": $it" } ?: "")
            TextMMD(text = where, style = smallStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier
                .size(48.dp)
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Schließen", onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Glyphs.Close, contentDescription = "Tab schließen", tint = Ink, modifier = Modifier.size(24.dp))
        }
    }
}

// ---- Menu -------------------------------------------------------------------------------------

@Composable
fun MenuScreen(nav: Nav) {
    val store = LocalStore.current
    val settings = store.settings
    var cleared by remember { mutableIntStateOf(0) }
    val cacheBytes by produceState(-1L, cleared) { value = withContext(Dispatchers.IO) { store.cacheBytes() } }
    Column(Modifier.fillMaxSize()) {
        Header(title = "Menü")
        val state = remember { PagedState() }
        PagedList(state) {
            ListHeading("Bilder", first = true)
            SwitchRow("Bilder anzeigen", settings.images) { on -> store.update { it.copy(images = on) } }
            SwitchRow(
                label = "Bilder eingeklappt",
                detail = "Bilder erst nach Tippen auf »Bild anzeigen« laden",
                checked = settings.imagesCollapsed,
                enabled = settings.images,
            ) { on -> store.update { it.copy(imagesCollapsed = on) } }

            ListHeading("Reiterleiste")
            SwitchRow(
                label = "Immer sichtbar",
                detail = "Auch beim Lesen eines Artikels",
                checked = settings.tabBar,
            ) { on -> store.update { it.copy(tabBar = on) } }

            ListHeading("Blättern mit Lautstärketasten")
            PageKeys.entries.forEach { keys ->
                RadioRow(keys.label, settings.pageKeys == keys) { store.update { it.copy(pageKeys = keys) } }
            }

            ListHeading("Schriftgröße")
            TextSize.entries.forEach { size ->
                RadioRow(size.label, settings.textSize == size) { store.update { it.copy(textSize = size) } }
            }

            ListHeading("Sprache")
            WideButton(label = languageName(settings.lang), detail = "${settings.lang}.wikipedia.org") {
                nav.open(Screen.Languages)
            }

            ListHeading("Speicher")
            WideButton(
                label = "Zwischenspeicher leeren",
                detail = if (cacheBytes < 0) "Wird berechnet …"
                else "%.1f MB · Artikel in offenen Tabs bleiben erhalten".format(cacheBytes / 1_048_576.0),
                trailing = null,
            ) {
                store.clearCache()
                cleared++
            }

            WideButton(label = "Über Kompendium", modifier = Modifier.pagedItem(before = 22.dp)) { nav.open(Screen.About) }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    detail: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = null,
                indication = null,
                onValueChange = onChange,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            TextMMD(text = label, style = readingStyle().copy(color = if (enabled) Ink else Faint))
            if (detail != null) TextMMD(text = detail, style = smallStyle().copy(color = Faint))
        }
        Spacer(Modifier.width(8.dp))
        SwitchMMD(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, interactionSource = null, indication = null, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButtonMMD(selected = selected, onClick = null)
        Spacer(Modifier.width(10.dp))
        TextMMD(text = label, style = readingStyle())
    }
}

@Composable
fun LanguagesScreen(nav: Nav) {
    val store = LocalStore.current
    Column(Modifier.fillMaxSize()) {
        Header(title = "Sprache", subtitle = "Für Suche und Nachrichten", left = HeaderAction(Glyphs.Back, "Zurück") { nav.back() })
        val state = remember { PagedState() }
        PagedList(state) {
            LANGUAGES.forEach { (code, name) ->
                RadioRow("$name ($code)", store.settings.lang == code) {
                    store.update { it.copy(lang = code) }
                    nav.back()
                }
            }
        }
    }
}

@Composable
fun AboutScreen(nav: Nav) {
    Column(Modifier.fillMaxSize()) {
        Header(title = "Über Kompendium", subtitle = "Version ${BuildConfig.VERSION_NAME}", left = HeaderAction(Glyphs.Back, "Zurück") { nav.back() })
        val state = remember { PagedState() }
        PagedList(state) {
            val style = readingStyle()
            val small = smallStyle()
            PageText(AnnotatedString("Kompendium ist ein Wikipedia-Leser für das Mudita Kompakt. Artikel werden wie ein Buch in Kapiteln gelesen und seitenweise umgeblättert."), style)
            ListHeading("Inhalte")
            PageText(
                AnnotatedString(
                    "Die Texte stammen aus der Wikipedia und stehen unter der Lizenz Creative Commons " +
                        "Namensnennung – Weitergabe unter gleichen Bedingungen 4.0 (CC BY-SA 4.0). Die Autorinnen " +
                        "und Autoren eines Artikels sind in seiner Versionsgeschichte auf wikipedia.org aufgeführt. " +
                        "Bilder stammen meist aus Wikimedia Commons; ihre Lizenzen stehen auf der jeweiligen Dateiseite.",
                ),
                style,
            )
            PageText(AnnotatedString("Wikipedia ist eine eingetragene Marke der Wikimedia Foundation. Kompendium ist kein Angebot der Wikimedia Foundation."), small)
            ListHeading("Software")
            PageText(
                AnnotatedString(
                    "Gestaltet mit Mudita Mindful Design (Apache 2.0) und der Schrift Lato (SIL Open Font License). " +
                        "Verwendet Jsoup (MIT), OkHttp, Coil, Kotlin und AndroidX (Apache 2.0).",
                ),
                small,
            )
            PageText(AnnotatedString("Quellcode: github.com/Serigalan/Kompendium"), small)
        }
    }
}
