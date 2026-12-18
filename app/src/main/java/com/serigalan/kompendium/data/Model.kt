package com.serigalan.kompendium.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Inline formatting inside a [Rich] text. [end] is exclusive. */
@Serializable
data class Span(
    val start: Int,
    val end: Int,
    val kind: Kind,
    /** Article title for [Kind.LINK], optionally with "#fragment". */
    val target: String? = null,
) {
    @Serializable
    enum class Kind { BOLD, ITALIC, LINK, SUP, SUB }
}

@Serializable
data class Rich(val text: String, val spans: List<Span> = emptyList()) {
    val isBlank: Boolean get() = text.isBlank()

    companion object {
        val Empty = Rich("")
    }
}

/** One element of an article chapter, in reading order. */
@Serializable
sealed interface Block {
    /** Sub-heading inside a chapter (h3 and below) or a heading inside the fact box. */
    @Serializable
    @SerialName("h")
    data class Heading(val level: Int, val text: String, val anchor: String? = null) : Block

    @Serializable
    @SerialName("p")
    data class Para(val rich: Rich, val style: Style = Style.NORMAL, val indent: Int = 0) : Block

    @Serializable
    @SerialName("li")
    data class Item(val rich: Rich, val marker: String, val depth: Int = 0) : Block

    @Serializable
    @SerialName("img")
    data class Image(
        val url: String,
        val width: Int,
        val height: Int,
        val caption: Rich? = null,
    ) : Block

    @Serializable
    enum class Style { NORMAL, QUOTE, NOTE, ROW, CODE }
}

@Serializable
data class Chapter(
    val title: String,
    val blocks: List<Block>,
    /** The facts taken from the infobox; shown under a title of the app's own language. */
    val facts: Boolean = false,
    /** Literature, references, web links: listed apart on the article start page. */
    val appendix: Boolean = false,
    /** Heading ids inside this chapter, for links of the form Title#Anchor. */
    val anchors: List<String> = emptyList(),
)

@Serializable
data class Article(
    val lang: String,
    /** Canonical title as used in URLs, with spaces. */
    val title: String,
    val displayTitle: String = title,
    val lead: List<Block>,
    val leadImage: Block.Image? = null,
    val chapters: List<Chapter>,
    val fetched: Long = 0,
)

@Serializable
data class NewsLink(val title: String, val description: String? = null)

@Serializable
data class NewsItem(val story: Rich, val links: List<NewsLink>)

@Serializable
data class SearchHit(val title: String, val description: String? = null, val excerpt: String? = null)
