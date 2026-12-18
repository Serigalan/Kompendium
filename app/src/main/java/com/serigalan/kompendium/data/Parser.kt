package com.serigalan.kompendium.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Turns Wikipedia's Parsoid HTML (rest.php/v1/page/{title}/html) into the block model.
 *
 * The page is split into the lead (section 0) and one chapter per top-level section (h2).
 * Lower headings stay inside their chapter as [Block.Heading]. Infoboxes become a separate
 * "Steckbrief" chapter, because a 480 px wide page cannot show a floating table next to text.
 */
object Parser {

    const val FACTS_TITLE = "Steckbrief"

    /** Elements that carry no reading value on a small e-ink page. */
    private const val JUNK = "style, script, link, meta, noscript, sup.reference, sup.mw-ref, .mw-ref, " +
        ".mw-editsection, .mw-cite-backlink, .noprint, .navbox, .navbox-styles, .navbox-inner, " +
        ".navigation-not-searchable, .NavFrame, .ambox, .mbox-small, .metadata, .mw-empty-elt, " +
        ".toc, #toc, .coordinates, #coordinates, .geo, .sisterproject, .sistersitebox, .schwesterbox, " +
        ".catlinks, .printfooter, .mw-indicators, #normdaten, .normdaten, .Vorlage_Achtung, .portalbox, " +
        ".sortkey, [style*=display:none], [style*=display: none]"

    private val HEADING = Regex("h[1-6]")
    private val BLOCK_TAGS = setOf(
        "p", "div", "ul", "ol", "dl", "table", "figure", "section", "blockquote", "center", "pre", "hr",
        "h1", "h2", "h3", "h4", "h5", "h6", "dd", "dt", "li", "figcaption", "gallery",
    )
    private val NOT_ARTICLES = listOf(
        "Datei:", "File:", "Bild:", "Image:", "Kategorie:", "Category:", "Medium:", "Media:",
        "Spezial:", "Special:", "Fichier:", "Archivo:", "Categoría:", "Catégorie:",
    )
    private val APPENDIX = setOf(
        // de
        "literatur", "weblinks", "einzelnachweise", "anmerkungen", "quellen", "siehe auch", "fußnoten",
        "belege", "literatur und weblinks", "quellen und anmerkungen", "anmerkungen und einzelnachweise",
        // en
        "references", "external links", "further reading", "notes", "see also", "bibliography", "sources",
        "citations", "footnotes", "notes and references",
        // fr, es, it, nl
        "notes et références", "liens externes", "bibliographie", "voir aussi", "articles connexes", "références",
        "referencias", "enlaces externos", "véase también", "bibliografía", "notas",
        "note", "bibliografia", "voci correlate", "collegamenti esterni",
        "externe links", "literatuur", "bronnen", "zie ook",
    )
    private val BULLETS = arrayOf("•", "◦", "▪")

    fun article(html: String, lang: String, title: String, now: Long = 0): Article {
        val doc = Jsoup.parse(html)
        val body = doc.body()
        body.select(JUNK).remove()

        val ctx = Ctx()
        val lead = Sink()
        val chapters = mutableListOf<Sink>()
        for (child in body.children()) {
            val heading = if (child.normalName() == "section") {
                child.children().firstOrNull { HEADING.matches(it.normalName()) }
            } else null
            if (heading != null && child.attr("data-mw-section-id") != "0") {
                val sink = Sink(heading.text().trim(), heading.id())
                chapters += sink
                walk(child, sink, ctx, skip = heading)
            } else {
                walk(child, chapters.lastOrNull() ?: lead, ctx)
            }
        }
        lead.flush()
        chapters.forEach { it.flush() }

        // A large infobox picture introduces the article; flags and coats of arms are too small,
        // then the first picture of the lead is used, and only then a small infobox picture.
        var leadBlocks: List<Block> = lead.blocks
        var factBlocks: List<Block> = ctx.facts.blocks
        val bigFact = ctx.factImages.firstOrNull { it.second >= 200 }?.first
        val leadFigure = leadBlocks.firstOrNull { it is Block.Image } as Block.Image?
        val leadImage = bigFact ?: leadFigure ?: ctx.factImages.firstOrNull()?.first
        if (leadImage != null && leadImage === leadFigure && bigFact == null) leadBlocks = leadBlocks.filter { it !== leadImage }
        else if (leadImage != null) factBlocks = factBlocks.filter { it !== leadImage }

        val result = mutableListOf<Chapter>()
        if (factBlocks.any { it !is Block.Heading && it !is Block.Image }) {
            result += Chapter(FACTS_TITLE, trimHeadings(factBlocks))
        }
        for (c in chapters) {
            if (c.blocks.isEmpty()) continue
            result += Chapter(
                title = c.title,
                blocks = c.blocks,
                appendix = c.title.lowercase() in APPENDIX,
                anchors = listOfNotNull(c.anchor.ifBlank { null }) + c.anchors,
            )
        }
        return Article(
            lang = lang,
            title = title,
            displayTitle = doc.title().trim().ifBlank { title },
            lead = leadBlocks,
            leadImage = leadImage,
            chapters = result,
            fetched = now,
        )
    }

    /** A story of the featured feed ("In den Nachrichten") as rich text. */
    fun story(html: String): Rich {
        val b = RichBuilder()
        Jsoup.parseBodyFragment(html).body().childNodes().forEach { inline(it, b) }
        return b.build()
    }

    /**
     * Fallback for the news box: action=parse of "Wikipedia:Hauptseite/Aktuelles".
     * The first plain bullet list holds the stories; the list above it links ongoing events.
     */
    fun newsPage(html: String): List<NewsItem> {
        val root = Jsoup.parseBodyFragment(html).body()
        root.select(JUNK).remove()
        val list = root.select("ul").firstOrNull { ul ->
            !ul.hasClass("breadcrumb-nav-container") && ul.parents().none { it.normalName() == "li" }
        } ?: return emptyList()
        return list.children().filter { it.normalName() == "li" }.map { li ->
            val b = RichBuilder()
            li.childNodes().forEach { inline(it, b) }
            NewsItem(
                story = b.build(),
                links = li.select("a").mapNotNull { linkTarget(it) }
                    .map { NewsLink(it.substringBefore('#')) }
                    .distinctBy { it.title },
            )
        }
    }

    /** Title (with optional #fragment) of an internal article link, or null for anything else. */
    fun linkTarget(a: Element): String? {
        if (a.hasClass("new") || a.hasClass("mw-selflink") || a.hasClass("mw-selflink-fragment")) return null
        val rel = a.attr("rel")
        if (rel.isNotEmpty() && rel.split(' ').none { it == "mw:WikiLink" }) return null
        val href = a.attr("href")
        val path = when {
            href.startsWith("./") -> href.substring(2)
            href.startsWith("/wiki/") -> href.substring(6)
            else -> return null
        }
        val hash = path.indexOf('#')
        val name = decode(if (hash >= 0) path.substring(0, hash) else path).replace('_', ' ').trim()
        if (name.isEmpty() || NOT_ARTICLES.any { name.startsWith(it, ignoreCase = true) }) return null
        return if (hash >= 0) name + "#" + decode(path.substring(hash + 1)) else name
    }

    /** Percent-decoding without turning '+' into a space (titles may contain '+'). */
    fun decode(s: String): String {
        if ('%' !in s) return s
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && s[i + 1].isHex() && s[i + 2].isHex()) {
                bytes.write(s.substring(i + 1, i + 3).toInt(16))
                i += 3
            } else {
                bytes.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    // ----------------------------------------------------------------------------------------

    private class Ctx {
        val facts = Sink()
        /** Infobox pictures with their displayed width. */
        val factImages = mutableListOf<Pair<Block.Image, Int>>()
    }

    /** Collects the blocks of one chapter, merging loose inline content into paragraphs. */
    private class Sink(val title: String = "", val anchor: String = "") {
        val blocks = mutableListOf<Block>()
        val anchors = mutableListOf<String>()
        private var run: RichBuilder? = null

        fun inlineRun(): RichBuilder = run ?: RichBuilder().also { run = it }

        fun flush() {
            val r = run?.build()
            run = null
            if (r != null && !r.isBlank) blocks += Block.Para(r)
        }

        fun add(block: Block) {
            flush()
            blocks += block
        }
    }

    private fun walk(parent: Element, sink: Sink, ctx: Ctx, skip: Element? = null) {
        for (node in parent.childNodes()) {
            if (node === skip) continue
            when (node) {
                is TextNode -> if (!node.isBlank) inline(node, sink.inlineRun())
                is Element -> element(node, sink, ctx)
            }
        }
    }

    private fun element(el: Element, sink: Sink, ctx: Ctx) {
        val name = el.normalName()
        when {
            HEADING.matches(name) -> {
                val text = el.text().trim()
                if (text.isNotEmpty()) {
                    sink.add(Block.Heading(name[1].digitToInt(), text, el.id().ifBlank { null }))
                    if (el.id().isNotBlank()) sink.anchors += el.id()
                }
            }
            name == "p" -> sink.add(para(el) ?: return)
            name == "ul" && el.hasClass("gallery") -> gallery(el, sink)
            name == "ul" || name == "ol" -> {
                sink.flush()
                list(el, sink, depth = 0, ordered = name == "ol")
            }
            name == "dl" -> {
                sink.flush()
                definitions(el, sink, indent = 0)
            }
            name == "blockquote" -> {
                sink.flush()
                val ps = el.children().filter { it.normalName() == "p" }
                if (ps.isEmpty()) richOf(el)?.let { sink.add(Block.Para(it, Block.Style.QUOTE)) }
                else ps.forEach { p -> richOf(p)?.let { sink.add(Block.Para(it, Block.Style.QUOTE)) } }
            }
            name == "figure" || (el.attr("typeof").contains("mw:File") && name != "span") -> {
                image(el)?.let { sink.add(it) }
            }
            name == "span" && el.attr("typeof").contains("mw:File") -> {
                // Inline pictures are icons; only larger ones stand on their own.
                val img = image(el)
                if (img != null && displayWidth(el) >= 120) sink.add(img)
            }
            name == "table" -> {
                sink.flush()
                table(el, sink, ctx)
            }
            name == "pre" -> sink.add(Block.Para(Rich(el.wholeText().trimEnd('\n', ' ')), Block.Style.CODE))
            name == "hr" -> sink.flush()
            name == "div" && (el.hasClass("hatnote") || el.hasClass("sieheauch") ||
                el.hasClass("hauptartikel") || el.hasClass("dablink") || el.hasClass("rellink")) -> {
                richOf(el)?.let { sink.add(Block.Para(it, Block.Style.NOTE)) }
            }
            name in BLOCK_TAGS -> walk(el, sink, ctx)
            // An inline element that wraps block content (seen with templates) is walked as a block.
            el.children().any { it.normalName() in BLOCK_TAGS } -> walk(el, sink, ctx)
            else -> inline(el, sink.inlineRun())
        }
    }

    private fun para(el: Element): Block.Para? = richOf(el)?.let { Block.Para(it) }

    private fun richOf(el: Element): Rich? {
        val b = RichBuilder()
        el.childNodes().forEach { inline(it, b) }
        return b.build().takeIf { !it.isBlank }
    }

    private fun list(el: Element, sink: Sink, depth: Int, ordered: Boolean) {
        var n = el.attr("start").toIntOrNull() ?: 1
        for (li in el.children()) {
            if (li.normalName() != "li") continue
            val b = RichBuilder()
            val nested = mutableListOf<Element>()
            for (c in li.childNodes()) {
                if (c is Element && c.normalName() in setOf("ul", "ol", "dl")) nested.add(c)
                else if (c is Element && c.normalName() in setOf("figure", "table")) continue
                else inline(c, b)
            }
            val r = b.build()
            if (!r.isBlank) {
                sink.blocks += Block.Item(r, if (ordered) "$n." else BULLETS[depth.coerceAtMost(2)], depth)
            }
            n++
            for (sub in nested) {
                if (sub.normalName() == "dl") definitions(sub, sink, depth + 1)
                else list(sub, sink, depth + 1, sub.normalName() == "ol")
            }
        }
    }

    private fun definitions(el: Element, sink: Sink, indent: Int) {
        for (c in el.children()) {
            when (c.normalName()) {
                "dt" -> richOf(c)?.let { sink.blocks += Block.Para(bold(it), indent = indent) }
                "dd" -> {
                    val b = RichBuilder()
                    val nested = mutableListOf<Element>()
                    for (n in c.childNodes()) {
                        if (n is Element && n.normalName() in setOf("ul", "ol", "dl")) nested.add(n)
                        else if (n is Element && n.normalName() in setOf("figure", "table")) continue
                        else inline(n, b)
                    }
                    val r = b.build()
                    if (!r.isBlank) sink.blocks += Block.Para(r, indent = indent + 1)
                    for (sub in nested) {
                        if (sub.normalName() == "dl") definitions(sub, sink, indent + 1)
                        else list(sub, sink, indent + 1, sub.normalName() == "ol")
                    }
                }
            }
        }
    }

    private fun gallery(el: Element, sink: Sink) {
        sink.flush()
        for (box in el.select("li.gallerybox")) {
            val holder = box.selectFirst("[typeof*=mw:File]") ?: box
            val img = image(holder) ?: continue
            val caption = box.selectFirst(".gallerytext")?.let { richOf(it) }
            sink.blocks += img.copy(caption = caption ?: img.caption)
        }
    }

    private fun displayWidth(el: Element): Int =
        el.selectFirst("img")?.attr("width")?.toIntOrNull() ?: 0

    private val SIZE = Regex("/(\\d+)px-([^/]+)$")

    /** An image block from a figure or file span; null for audio, video and tiny icons. */
    private fun image(el: Element): Block.Image? {
        if (el.selectFirst("video, audio") != null) return null
        val img = el.selectFirst("img") ?: return null
        var src = img.attr("src").substringBefore('?')
        if (src.isBlank()) return null
        if (src.startsWith("//")) src = "https:$src"
        val shownWidth = img.attr("width").toIntOrNull() ?: 0
        if (shownWidth in 1..39) return null
        val fileWidth = img.attr("data-file-width").toIntOrNull() ?: shownWidth
        val fileHeight = img.attr("data-file-height").toIntOrNull() ?: (img.attr("height").toIntOrNull() ?: 0)
        // Thumbnails come in fixed steps; 500 px fills the 480 px screen without upscaling.
        if ("/thumb/" in src && fileWidth >= 500) src = SIZE.replace(src) { "/500px-${it.groupValues[2]}" }
        val caption = el.selectFirst("figcaption")?.let { richOf(it) }
            ?: img.attr("alt").takeIf { it.isNotBlank() }?.let { Rich(it) }
        return Block.Image(src, fileWidth, fileHeight, caption)
    }

    private fun table(t: Element, sink: Sink, ctx: Ctx) {
        val classes = t.classNames()
        if ("infobox" in classes || "taxobox" in classes) {
            facts(t, ctx)
            return
        }
        t.selectFirst("> caption")?.let { cap -> richOf(cap)?.let { sink.blocks += Block.Para(bold(it)) } }
        val rows = rows(t)
        if (rows.isEmpty()) return
        val first = cells(rows[0])
        val header = if (first.isNotEmpty() && first.all { it.normalName() == "th" } && rows.size > 1) {
            first.map { it.text().trim() }
        } else null
        for ((i, row) in rows.withIndex()) {
            if (header != null && i == 0) continue
            val cells = cells(row)
            if (cells.isEmpty()) continue
            val b = RichBuilder()
            var any = false
            for ((j, cell) in cells.withIndex()) {
                val cellRich = cellRich(cell, ctx) ?: continue
                if (any) b.text(" · ")
                val label = header?.getOrNull(j)?.takeIf { it.isNotBlank() && cells.size > 1 }
                if (label != null) b.mark(Span.Kind.BOLD) { b.text("$label: ") }
                if (header == null && j == 0 && cell.normalName() == "th" && cells.size > 1) {
                    b.mark(Span.Kind.BOLD) { b.append(cellRich) }
                } else {
                    b.append(cellRich)
                }
                any = true
            }
            val r = b.build()
            if (!r.isBlank) sink.blocks += Block.Para(r, Block.Style.ROW)
        }
    }

    /** Infobox rows: "label: value" lines, single header cells as headings, the first picture as lead image. */
    private fun facts(t: Element, ctx: Ctx) {
        val sink = ctx.facts
        t.selectFirst("> caption")?.let { cap ->
            cap.text().trim().takeIf { it.isNotEmpty() }?.let { sink.blocks += Block.Heading(4, it) }
        }
        for (row in rows(t)) {
            val cells = cells(row)
            if (cells.isEmpty()) continue
            val holders = row.select("[typeof*=mw:File], figure").filter { el -> el.parents().none { it.attr("typeof").contains("mw:File") } }
            val pictures = holders.mapNotNull { el -> image(el)?.let { it to displayWidth(el) } }
            if (pictures.isNotEmpty() && (cells.size == 1 || cells.all { it.selectFirst("img") != null })) {
                val caption = cells[0].children().filter { it.normalName() == "p" || it.hasClass("taxo-bild") }
                    .firstNotNullOfOrNull { richOf(it) }
                pictures.forEachIndexed { i, (p, shown) ->
                    val withCaption = if (i == 0 && p.caption == null && caption != null) p.copy(caption = caption) else p
                    ctx.factImages += withCaption to shown
                    sink.blocks += withCaption
                }
                continue
            }
            val nested = cells.flatMap { c -> c.select("table") }
            if (cells.size == 1 && nested.isNotEmpty()) {
                nested.filter { n -> n.parents().none { it in nested } }.forEach { facts(it, ctx) }
                continue
            }
            if (cells.size == 1) {
                val cell = cells[0]
                if (cell.normalName() == "th") {
                    cell.text().trim().takeIf { it.isNotEmpty() }?.let { sink.blocks += Block.Heading(4, it) }
                } else {
                    cellRich(cell, ctx)?.let { sink.blocks += Block.Para(it, Block.Style.ROW) }
                }
                continue
            }
            val label = cellRich(cells[0], ctx) ?: continue
            val b = RichBuilder()
            b.mark(Span.Kind.BOLD) { b.append(label) }
            b.text(if (label.text.endsWith(':')) " " else ": ")
            var first = true
            for (cell in cells.drop(1)) {
                val r = cellRich(cell, ctx) ?: continue
                if (!first) b.text(" · ")
                b.append(r)
                first = false
            }
            if (!first) sink.blocks += Block.Para(b.build(), Block.Style.ROW)
        }
    }

    private fun cellRich(cell: Element, ctx: Ctx): Rich? {
        val b = RichBuilder()
        for (n in cell.childNodes()) {
            if (n is Element && n.normalName() in setOf("ul", "ol")) {
                n.children().forEach { li ->
                    b.newline()
                    b.text("• ")
                    li.childNodes().forEach { inline(it, b) }
                }
                b.newline()
            } else if (n is Element && (n.normalName() == "p" || n.normalName() == "div")) {
                b.newline()
                n.childNodes().forEach { inline(it, b) }
                b.newline()
            } else {
                inline(n, b)
            }
        }
        return b.build().takeIf { !it.isBlank }
    }

    private fun rows(t: Element): List<Element> =
        t.children().flatMap { c ->
            when (c.normalName()) {
                "tr" -> listOf(c)
                "tbody", "thead", "tfoot" -> c.children().filter { it.normalName() == "tr" }
                else -> emptyList()
            }
        }

    private fun cells(row: Element): List<Element> =
        row.children().filter { it.normalName() == "td" || it.normalName() == "th" }

    private fun bold(r: Rich): Rich = Rich(r.text, listOf(Span(0, r.text.length, Span.Kind.BOLD)) + r.spans)

    private fun trimHeadings(blocks: List<Block>): List<Block> {
        // A heading with nothing under it (an empty infobox section) is dropped.
        val out = mutableListOf<Block>()
        for ((i, b) in blocks.withIndex()) {
            val next = blocks.getOrNull(i + 1)
            if (b is Block.Heading && (next == null || next is Block.Heading)) continue
            out += b
        }
        return out
    }

    // ----------------------------------------------------------------------------------------

    fun inline(node: Node, b: RichBuilder) {
        when (node) {
            is TextNode -> b.text(node.wholeText)
            is Element -> {
                val name = node.normalName()
                when {
                    name == "br" -> b.newline()
                    name in setOf("style", "script", "link", "meta", "img", "figure", "table", "video", "audio") -> Unit
                    node.hasClass("mwe-math-element") -> {
                        val tex = node.selectFirst("annotation[encoding=application/x-tex]")?.text()
                            ?: node.selectFirst("img")?.attr("alt")
                            ?: node.text()
                        b.mark(Span.Kind.ITALIC) { b.text(tex.trim()) }
                    }
                    node.attr("typeof").contains("mw:File") -> Unit
                    name == "b" || name == "strong" -> b.mark(Span.Kind.BOLD) { children(node, b) }
                    name == "i" || name == "em" || name == "var" -> b.mark(Span.Kind.ITALIC) { children(node, b) }
                    name == "sup" -> b.mark(Span.Kind.SUP) { children(node, b) }
                    name == "sub" -> b.mark(Span.Kind.SUB) { children(node, b) }
                    name == "a" -> {
                        val target = linkTarget(node)
                        if (target != null) b.mark(Span.Kind.LINK, target) { children(node, b) }
                        else children(node, b)
                    }
                    name == "p" || name == "div" || name == "li" -> {
                        if (b.length > 0) b.newline()
                        children(node, b)
                    }
                    else -> children(node, b)
                }
            }
        }
    }

    private fun children(el: Element, b: RichBuilder) = el.childNodes().forEach { inline(it, b) }
}

/** Builds [Rich] text with collapsed white space, the way a browser renders inline HTML. */
class RichBuilder {
    private val sb = StringBuilder()
    private val spans = mutableListOf<Span>()
    private var space = false

    val length: Int get() = sb.length

    fun text(s: String) {
        for (c in s) {
            if (c == ' ' || c == '\n' || c == '\t' || c == '\r') {
                if (sb.isNotEmpty() && sb.last() != '\n') space = true
            } else {
                // A no-break space already separates words (seen before removed "(Bild)" notes).
                if (space && sb.last() != '\u00A0') sb.append(' ')
                space = false
                sb.append(c)
            }
        }
    }

    fun newline() {
        space = false
        if (sb.isNotEmpty() && sb.last() != '\n') {
            while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1)
            sb.append('\n')
        }
    }

    fun append(r: Rich) {
        if (r.text.isEmpty()) return
        if (space) {
            sb.append(' ')
            space = false
        }
        val offset = sb.length
        sb.append(r.text)
        r.spans.forEach { spans += it.copy(start = it.start + offset, end = it.end + offset) }
    }

    fun mark(kind: Span.Kind, target: String? = null, content: () -> Unit) {
        val before = sb.length
        val spaced = space
        content()
        var start = before
        if (spaced && sb.length > start && sb[start] == ' ') start++
        val end = sb.length
        if (end > start) spans += Span(start, end, kind, target)
    }

    fun build(): Rich {
        var end = sb.length
        while (end > 0 && (sb[end - 1] == ' ' || sb[end - 1] == '\n')) end--
        var start = 0
        while (start < end && (sb[start] == ' ' || sb[start] == '\n')) start++
        val text = sb.substring(start, end)
        val clipped = spans.mapNotNull {
            val s = (it.start - start).coerceIn(0, text.length)
            val e = (it.end - start).coerceIn(0, text.length)
            if (e > s) it.copy(start = s, end = e) else null
        }
        return cut(Rich(text, clipped), EMPTY_PARENS.findAll(text).map { it.range }.toList())
    }

    companion object {
        /** Brackets left empty after pronunciation, audio or reference markers were removed. */
        private val EMPTY_PARENS = Regex(" ?\\((?:\\s|[;,])*\\)")

        /** Removes character ranges and moves the spans after them. */
        fun cut(rich: Rich, ranges: List<IntRange>): Rich {
            if (ranges.isEmpty()) return rich
            fun map(i: Int): Int = i - ranges.sumOf { r -> if (r.last < i) r.last - r.first + 1 else if (r.first < i) i - r.first else 0 }
            val sb = StringBuilder()
            var pos = 0
            for (r in ranges) {
                sb.append(rich.text, pos, r.first)
                pos = r.last + 1
            }
            sb.append(rich.text, pos, rich.text.length)
            val spans = rich.spans.mapNotNull {
                val s = map(it.start)
                val e = map(it.end)
                if (e > s) it.copy(start = s, end = e) else null
            }
            return Rich(sb.toString(), spans)
        }
    }
}
