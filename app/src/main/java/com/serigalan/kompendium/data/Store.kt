package com.serigalan.kompendium.data

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.serigalan.kompendium.R
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

enum class PageKeys(@StringRes val label: Int) {
    DOWN_FORWARD(R.string.page_keys_down),
    UP_FORWARD(R.string.page_keys_up),
    OFF(R.string.page_keys_off),
}

enum class TextSize(@StringRes val label: Int, val sp: Float) {
    SMALL(R.string.text_size_small, 16f),
    NORMAL(R.string.text_size_normal, 18f),
    LARGE(R.string.text_size_large, 20f),
    HUGE(R.string.text_size_huge, 23f),
}

@Serializable
data class Settings(
    val images: Boolean = true,
    val imagesCollapsed: Boolean = true,
    /** Bottom tab bar also inside articles; otherwise only on the four main screens. */
    val tabBar: Boolean = true,
    val pageKeys: PageKeys = PageKeys.DOWN_FORWARD,
    val textSize: TextSize = TextSize.NORMAL,
    /** Article text set flush on both sides. */
    val justify: Boolean = true,
    /** Article text hyphenated with the patterns of the article's language. */
    val hyphenate: Boolean = true,
    val lang: String = "de",
)

/** A reading position: article, chapter (-1 = start page) and the first line of the page. */
@Serializable
data class Spot(
    val lang: String,
    val title: String,
    val chapter: Int = -1,
    val item: Int = 0,
    val char: Int = 0,
    /** Title of [chapter], shown in the tab list. */
    val chapterTitle: String? = null,
    /** Heading id from a link like "Title#Anchor", resolved once the article is loaded. */
    val fragment: String? = null,
)

/** An open article with its own link history, like a browser tab. */
@Serializable
data class Tab(val id: Long, val history: List<Spot>) {
    val spot: Spot get() = history.last()
}

val LANGUAGES = listOf(
    "de" to "Deutsch", "en" to "English", "fr" to "Français", "es" to "Español", "it" to "Italiano",
    "nl" to "Nederlands", "pl" to "Polski", "pt" to "Português", "sv" to "Svenska", "da" to "Dansk",
    "nb" to "Norsk (bokmål)", "fi" to "Suomi", "cs" to "Čeština", "hu" to "Magyar", "ru" to "Русский",
    "uk" to "Українська", "tr" to "Türkçe", "simple" to "Simple English", "la" to "Latina", "eo" to "Esperanto",
)

/**
 * Settings, open tabs and the offline copies of articles. Articles of open tabs are never
 * evicted, so a tab stays readable without network.
 */
class Store(
    private val files: File,
    private val prefs: SharedPreferences,
    val wiki: Wiki,
    private val clearImages: () -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val articleDir = File(files, "articles").apply { mkdirs() }
    private val tabsFile = File(files, "tabs.json")
    private val newsFile = File(files, "news.json")

    var settings by mutableStateOf(loadSettings())
        private set

    val tabs = mutableStateListOf<Tab>().apply { addAll(loadTabs()) }

    fun update(change: (Settings) -> Settings) {
        settings = change(settings)
        prefs.edit().putString("settings", json.encodeToString(Settings.serializer(), settings)).apply()
    }

    private fun loadSettings(): Settings = prefs.getString("settings", null)
        ?.let { runCatching { json.decodeFromString(Settings.serializer(), it) }.getOrNull() }
        ?: Settings()

    // ---- Tabs ---------------------------------------------------------------------------------

    fun tab(id: Long): Tab? = tabs.firstOrNull { it.id == id }

    /** Opens an article in a new tab, or brings an existing tab with the same article forward. */
    fun open(lang: String, title: String): Long {
        val plain = title.substringBefore('#')
        val existing = tabs.firstOrNull { it.spot.lang == lang && it.spot.title.equals(plain, ignoreCase = false) }
        if (existing != null && '#' !in title) {
            tabs.remove(existing)
            tabs.add(0, existing)
            saveTabs()
            return existing.id
        }
        val id = (tabs.maxOfOrNull { it.id } ?: 0L) + 1
        tabs.add(0, Tab(id, listOf(spotFor(lang, title))))
        saveTabs()
        return id
    }

    fun spotFor(lang: String, title: String): Spot {
        val hash = title.indexOf('#')
        return if (hash < 0) Spot(lang, title)
        else Spot(lang, title.substring(0, hash), fragment = title.substring(hash + 1))
    }

    fun updateTab(id: Long, change: (Tab) -> Tab) {
        val i = tabs.indexOfFirst { it.id == id }
        if (i < 0) return
        val next = change(tabs[i])
        if (next != tabs[i]) {
            tabs[i] = next
            saveTabs()
        }
    }

    fun updateSpot(id: Long, change: (Spot) -> Spot) =
        updateTab(id) { tab -> tab.copy(history = tab.history.dropLast(1) + change(tab.spot)) }

    fun close(id: Long) {
        tabs.removeAll { it.id == id }
        saveTabs()
    }

    fun closeAll() {
        tabs.clear()
        saveTabs()
    }

    private fun loadTabs(): List<Tab> = runCatching {
        json.decodeFromString(ListSerializer(Tab.serializer()), tabsFile.readText())
    }.getOrDefault(emptyList()).filter { it.history.isNotEmpty() }

    private fun saveTabs() = writeAtomic(tabsFile, json.encodeToString(ListSerializer(Tab.serializer()), tabs.toList()))

    // ---- Articles -----------------------------------------------------------------------------

    fun cached(lang: String, title: String): Article? {
        val file = articleFile(lang, title)
        if (!file.exists()) return null
        return runCatching { json.decodeFromString(Article.serializer(), file.readText()) }.getOrNull()
    }

    /** Offline copy first; the network only when the article was never loaded or [refresh] is set. */
    suspend fun article(lang: String, title: String, refresh: Boolean = false): Article {
        if (!refresh) withContext(Dispatchers.IO) { cached(lang, title) }?.let { return it }
        val article = wiki.article(lang, title)
        withContext(Dispatchers.IO) {
            val text = json.encodeToString(Article.serializer(), article)
            writeAtomic(articleFile(lang, article.title), text)
            if (article.title != title) writeAtomic(articleFile(lang, title), text)
            evict()
        }
        return article
    }

    private fun articleFile(lang: String, title: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest("$lang|$title".toByteArray())
        return File(articleDir, digest.joinToString("") { "%02x".format(it) } + ".json")
    }

    private fun keptFiles(): Set<File> =
        tabs.flatMap { it.history }.map { articleFile(it.lang, it.title) }.toSet()

    private fun evict(max: Int = 120) {
        val all = articleDir.listFiles()?.toList().orEmpty()
        if (all.size <= max) return
        val kept = keptFiles()
        all.filter { it !in kept }.sortedBy { it.lastModified() }.take(all.size - max).forEach { it.delete() }
    }

    fun cacheBytes(): Long =
        (articleDir.listFiles()?.sumOf { it.length() } ?: 0L) + File(files.parentFile, "cache/images").walkSize()

    private fun File.walkSize(): Long = if (exists()) walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L

    /** Removes everything that open tabs do not need, and all cached pictures. */
    fun clearCache() {
        val kept = keptFiles()
        articleDir.listFiles()?.filter { it !in kept }?.forEach { it.delete() }
        newsFile.delete()
        clearImages()
    }

    // ---- News ---------------------------------------------------------------------------------

    @Serializable
    private data class NewsCache(val lang: String, val items: List<NewsItem>)

    fun cachedNews(lang: String): List<NewsItem>? = runCatching {
        json.decodeFromString(NewsCache.serializer(), newsFile.readText())
    }.getOrNull()?.takeIf { it.lang == lang }?.items

    suspend fun news(lang: String): List<NewsItem> {
        val items = wiki.news(lang)
        withContext(Dispatchers.IO) {
            writeAtomic(newsFile, json.encodeToString(NewsCache.serializer(), NewsCache(lang, items)))
        }
        return items
    }

    private fun writeAtomic(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
