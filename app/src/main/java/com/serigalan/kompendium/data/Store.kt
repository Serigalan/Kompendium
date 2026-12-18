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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
    /** Language of articles, search and news; null follows the phone. */
    val lang: String? = null,
    /** Language of the interface; null follows the phone. */
    val appLang: String? = null,
) {
    val articleLang: String get() = lang ?: systemArticleLang()
}

/** The phone's first language. */
private fun systemLanguage(): String = android.os.LocaleList.getDefault()[0]?.language.let { if (it == "no") "nb" else it } ?: "en"

/** The phone's language if Wikipedia offers it here, otherwise English. */
fun systemArticleLang(): String = systemLanguage().takeIf { lang -> LANGUAGES.any { it.first == lang } } ?: "en"

/** The phone's language if the interface has it, otherwise English. */
fun systemAppLang(): String = systemLanguage().takeIf { lang -> APP_LANGUAGES.any { it.first == lang } } ?: "en"

/** An article saved with its pictures for reading without internet. */
@Serializable
data class Download(
    val lang: String,
    val title: String,
    val time: Long,
    /** Addresses of the pictures saved with it. */
    val pictures: List<String> = emptyList(),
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

/** Languages of the interface, as in res/values*. */
val APP_LANGUAGES = listOf("en" to "English", "de" to "Deutsch")

val LANGUAGES = listOf(
    "de" to "Deutsch", "en" to "English", "fr" to "Français", "es" to "Español", "it" to "Italiano",
    "nl" to "Nederlands", "pl" to "Polski", "pt" to "Português", "sv" to "Svenska", "da" to "Dansk",
    "nb" to "Norsk (bokmål)", "fi" to "Suomi", "cs" to "Čeština", "hu" to "Magyar", "ru" to "Русский",
    "uk" to "Українська", "tr" to "Türkçe", "simple" to "Simple English", "la" to "Latina", "eo" to "Esperanto",
)

/**
 * Settings, open tabs, downloads and the offline copies of articles. Articles of open tabs and
 * downloaded articles are never evicted, so they stay readable without network.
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
    private val downloadsFile = File(files, "downloads.json")
    private val pictureDir = File(files, "pictures").apply { mkdirs() }

    var settings by mutableStateOf(loadSettings())
        private set

    val tabs = mutableStateListOf<Tab>().apply { addAll(loadTabs()) }

    val downloads = mutableStateListOf<Download>().apply { addAll(loadDownloads()) }

    /** Articles being downloaded, as "lang|title". */
    val downloading = mutableStateListOf<String>()

    /** Downloads run here, so that they go on when the article is left. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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

    private fun articleFile(lang: String, title: String): File = File(articleDir, sha1("$lang|$title") + ".json")

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun keptFiles(): Set<File> =
        (tabs.flatMap { it.history }.map { articleFile(it.lang, it.title) } + downloads.map { articleFile(it.lang, it.title) }).toSet()

    private fun evict(max: Int = 120) {
        val all = articleDir.listFiles()?.toList().orEmpty()
        if (all.size <= max) return
        val kept = keptFiles()
        all.filter { it !in kept }.sortedBy { it.lastModified() }.take(all.size - max).forEach { it.delete() }
    }

    /** Size of what [clearCache] would remove. */
    fun cacheBytes(): Long {
        val kept = keptFiles()
        return (articleDir.listFiles()?.filter { it !in kept }?.sumOf { it.length() } ?: 0L) +
            File(files.parentFile, "cache/images").walkSize()
    }

    private fun File.walkSize(): Long = if (exists()) walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L

    /** Removes everything that open tabs and downloads do not need, and all cached pictures. */
    fun clearCache() {
        val kept = keptFiles()
        articleDir.listFiles()?.filter { it !in kept }?.forEach { it.delete() }
        newsFile.delete()
        clearImages()
    }

    // ---- Downloads ----------------------------------------------------------------------------

    fun isDownloaded(lang: String, title: String): Boolean = downloads.any { it.lang == lang && it.title == title }

    /** The saved copy of a picture of a downloaded article, if there is one. */
    fun picture(url: String): File? = pictureFile(url).takeIf { it.exists() }

    private fun pictureFile(url: String): File = File(pictureDir, sha1(url))

    /**
     * Keeps [article] for reading without internet, with its pictures unless pictures are
     * switched off. Pictures that cannot be fetched are left out; they load later when online.
     */
    suspend fun download(article: Article) {
        val key = article.lang + "|" + article.title
        if (key in downloading) return
        downloading += key
        try {
            val urls = if (settings.images) article.pictureUrls() else emptyList()
            withContext(Dispatchers.IO) {
                writeAtomic(articleFile(article.lang, article.title), json.encodeToString(Article.serializer(), article))
                for (url in urls) {
                    val file = pictureFile(url)
                    if (file.exists()) continue
                    val bytes = try {
                        wiki.bytes(url)
                    } catch (e: java.io.IOException) {
                        continue
                    }
                    writeAtomic(file, bytes)
                }
            }
            val old = downloads.firstOrNull { it.lang == article.lang && it.title == article.title }
            if (old != null) downloads.remove(old)
            downloads.add(0, Download(article.lang, article.title, System.currentTimeMillis(), urls))
            saveDownloads()
            if (old != null) deletePictures(old.pictures - urls.toSet())
        } finally {
            downloading -= key
        }
    }

    fun startDownload(article: Article) {
        scope.launch { download(article) }
    }

    fun removeDownload(lang: String, title: String) {
        val download = downloads.firstOrNull { it.lang == lang && it.title == title } ?: return
        downloads.remove(download)
        saveDownloads()
        deletePictures(download.pictures)
    }

    /** Deletes saved pictures that no other download uses. */
    private fun deletePictures(urls: Collection<String>) {
        val used = downloads.flatMap { it.pictures }.toSet()
        urls.filter { it !in used }.forEach { pictureFile(it).delete() }
    }

    fun downloadBytes(): Long =
        downloads.sumOf { articleFile(it.lang, it.title).length() } + pictureDir.walkSize()

    private fun loadDownloads(): List<Download> = runCatching {
        json.decodeFromString(ListSerializer(Download.serializer()), downloadsFile.readText())
    }.getOrDefault(emptyList())

    private fun saveDownloads() =
        writeAtomic(downloadsFile, json.encodeToString(ListSerializer(Download.serializer()), downloads.toList()))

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

    private fun writeAtomic(file: File, text: String) = writeAtomic(file, text.toByteArray())

    private fun writeAtomic(file: File, bytes: ByteArray) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}

/** Addresses of all pictures of an article, the lead picture first. */
fun Article.pictureUrls(): List<String> =
    (listOfNotNull(leadImage) + lead + chapters.flatMap { it.blocks })
        .filterIsInstance<Block.Image>()
        .map { it.url }
        .distinct()
