package com.serigalan.kompendium.data

import com.serigalan.kompendium.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class WikiException(message: String, val notFound: Boolean = false) : IOException(message)

/** Access to the Wikipedia REST API. All calls run on the IO dispatcher. */
class Wiki(val client: OkHttpClient = defaultClient()) {

    companion object {
        /** Wikimedia asks every client to identify itself with a way to reach its maintainer. */
        val USER_AGENT = "Kompendium/${BuildConfig.VERSION_NAME} (https://github.com/Serigalan/Kompendium)"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .build()

        private val json = Json { ignoreUnknownKeys = true }

        fun base(lang: String): HttpUrl = "https://$lang.wikipedia.org/".toHttpUrl()
    }

    /** Article HTML. Redirects are followed; the returned article carries the target title. */
    suspend fun article(lang: String, title: String): Article = withContext(Dispatchers.IO) {
        val url = base(lang).newBuilder()
            .addPathSegments("w/rest.php/v1/page")
            .addPathSegment(title.replace(' ', '_'))
            .addPathSegment("html")
            .build()
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.code == 404) throw WikiException("Not found", notFound = true)
            if (!response.isSuccessful) throw WikiException("HTTP ${response.code}")
            val segments = response.request.url.pathSegments
            val finalTitle = segments.getOrNull(segments.size - 2)?.replace('_', ' ') ?: title
            Parser.article(response.body.string(), lang, finalTitle, System.currentTimeMillis())
        }
    }

    suspend fun search(lang: String, query: String, limit: Int = 20): List<SearchHit> = withContext(Dispatchers.IO) {
        val url = base(lang).newBuilder()
            .addPathSegments("w/rest.php/v1/search/page")
            .addQueryParameter("q", query)
            .addQueryParameter("limit", limit.toString())
            .build()
        val root = getJson(url).jsonObject
        root["pages"]?.jsonArray.orEmpty().map { it.jsonObject }.map { page ->
            SearchHit(
                title = page.string("title") ?: "",
                description = page.string("description"),
                excerpt = page.string("excerpt")?.let { org.jsoup.Jsoup.parse(it).text() },
            )
        }.filter { it.title.isNotEmpty() }
    }

    /**
     * The first stories of "In the news". The featured feed lists them in the order of
     * the main page; if it has none, the German main page box is read directly.
     */
    suspend fun news(lang: String, today: LocalDate = LocalDate.now()): List<NewsItem> = withContext(Dispatchers.IO) {
        var items: List<NewsItem> = emptyList()
        for (day in listOf(today, today.minusDays(1))) {
            items = runCatching { feedNews(lang, day) }.getOrElse { if (it is WikiException && it.notFound) emptyList() else throw it }
            if (items.isNotEmpty()) break
        }
        if (items.isEmpty() && lang == "de") items = mainPageNews()
        items
    }

    private fun feedNews(lang: String, day: LocalDate): List<NewsItem> {
        val url = base(lang).newBuilder()
            .addPathSegments("api/rest_v1/feed/featured")
            .addPathSegment(day.year.toString())
            .addPathSegment("%02d".format(day.monthValue))
            .addPathSegment("%02d".format(day.dayOfMonth))
            .build()
        val root = getJson(url).jsonObject
        return root["news"]?.jsonArray.orEmpty().map { it.jsonObject }.map { story ->
            NewsItem(
                story = Parser.story(story.string("story") ?: ""),
                links = story["links"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { link ->
                    val titles = link["titles"]?.jsonObject
                    val title = titles?.string("normalized") ?: link.string("title")?.replace('_', ' ')
                    title?.let { NewsLink(it, link.string("description")) }
                },
            )
        }.filter { !it.story.isBlank }
    }

    private fun mainPageNews(): List<NewsItem> {
        val url = base("de").newBuilder()
            .addPathSegments("w/api.php")
            .addQueryParameter("action", "parse")
            .addQueryParameter("page", "Wikipedia:Hauptseite/Aktuelles")
            .addQueryParameter("prop", "text")
            .addQueryParameter("formatversion", "2")
            .addQueryParameter("format", "json")
            .build()
        val html = getJson(url).jsonObject["parse"]?.jsonObject?.string("text") ?: return emptyList()
        return Parser.newsPage(html)
    }

    /** The bytes behind [url], such as a picture. */
    suspend fun bytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw WikiException("HTTP ${response.code}", notFound = response.code == 404)
            response.body.bytes()
        }
    }

    private fun getJson(url: HttpUrl) =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.code == 404) throw WikiException("Not found", notFound = true)
            if (!response.isSuccessful) throw WikiException("HTTP ${response.code}")
            json.parseToJsonElement(response.body.string())
        }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
}
