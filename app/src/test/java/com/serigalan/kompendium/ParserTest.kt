package com.serigalan.kompendium

import com.serigalan.kompendium.data.Block
import com.serigalan.kompendium.data.Parser
import com.serigalan.kompendium.data.Span
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

fun fixture(name: String): String =
    requireNotNull(ParserTest::class.java.classLoader!!.getResource("fixtures/$name")) { name }.readText()

class ParserTest {

    private val wespe by lazy { Parser.article(fixture("gewoehnliche_wespenbiene.html"), "de", "Gewöhnliche Wespenbiene") }

    @Test fun leadKeepsTextAndLinksWithoutReferenceMarkers() {
        val first = wespe.lead.first() as Block.Para
        assertTrue(first.rich.text.startsWith("Nomada fucata, auch als Gewöhnliche Wespenbiene bekannt"))
        assertFalse("reference marker left in text", "[1]" in first.rich.text)
        val link = first.rich.spans.first { it.kind == Span.Kind.LINK }
        assertEquals("Biene", first.rich.text.substring(link.start, link.end))
        assertEquals("Bienen", link.target)
    }

    @Test fun infoboxBecomesFactsChapterAndLeadImage() {
        assertTrue(wespe.chapters.first().facts)
        val rows = wespe.chapters.first().blocks.filterIsInstance<Block.Para>().map { it.rich.text }
        assertTrue(rows.toString(), "Gattung: Wespenbienen (Nomada)" in rows)
        assertNotNull(wespe.leadImage)
        val image = wespe.leadImage!!
        assertEquals(
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/b/ba/Nomada_fucata-pjt.jpg/500px-Nomada_fucata-pjt.jpg",
            image.url,
        )
        assertEquals("Gewöhnliche Wespenbiene (Nomada fucata)", image.caption?.text)
    }

    @Test fun sectionsBecomeChaptersWithAppendixLast() {
        assertEquals(
            listOf("", "Merkmale", "Vorkommen und Lebensweise", "Literatur", "Weblinks", "Einzelnachweise"),
            wespe.chapters.map { it.title },
        )
        assertEquals(listOf(true, false, false, false, false, false), wespe.chapters.map { it.facts })
        assertEquals(listOf(false, false, false, true, true, true), wespe.chapters.map { it.appendix })
        val refs = wespe.chapters.last().blocks.filterIsInstance<Block.Item>()
        assertEquals("1.", refs.first().marker)
        assertTrue(refs.first().rich.text.startsWith("dpa: Gewöhnliche Wespenbiene"))
    }

    @Test fun tableRowsCarryTheirColumnNames() {
        val a = Parser.article(fixture("wildbiene_des_jahres.html"), "de", "Wildbiene des Jahres")
        val rows = a.chapters.flatMap { it.blocks }.filterIsInstance<Block.Para>().filter { it.style == Block.Style.ROW }
        assertEquals(15, rows.size)
        assertEquals(
            "Jahr: 2027 · Name (deutsch): Gewöhnliche Wespenbiene · Name (wissenschaftlich): Nomada fucata",
            rows.last().rich.text,
        )
    }

    @Test fun subheadingsStayInsideTheirChapter() {
        val a = Parser.article(fixture("honigbienen.html"), "de", "Honigbienen")
        val headings = a.chapters.flatMap { c -> c.blocks.filterIsInstance<Block.Heading>().map { c.title to it } }
        assertTrue(headings.isNotEmpty())
        assertTrue(headings.all { it.second.level >= 3 })
        val withSub = a.chapters.first { c -> !c.facts && c.blocks.any { it is Block.Heading } }
        assertTrue(withSub.anchors.size > 1)
        assertTrue(a.chapters.none { !it.facts && it.title.isBlank() })
    }

    @Test fun inlineDetails() {
        val html = """
            <html><head><title>Probe</title></head><body>
            <section data-mw-section-id="0">
              <p>Der <a rel="mw:WikiLink" href="./Gro%C3%9Fe_Wollbiene#Lebensweise">Wollbiene</a> folgt
                 ein <a rel="mw:WikiLink" class="new" href="./Fehlt">roter Link</a>, eine Datei
                 <a rel="mw:WikiLink" href="./Datei:Bild.jpg">Bild</a> und C++ <a rel="mw:WikiLink" href="./C%2B%2B">Sprache</a>.
                 Berlin (<span class="noprint">Aussprache</span>) liegt<sup class="mw-ref reference"><a>[1]</a></sup> an der Spree.</p>
            </section>
            <section data-mw-section-id="1"><h2 id="Teil">Teil</h2>
              <dl><dt>Begriff</dt><dd>Erklärung</dd></dl>
              <blockquote><p>Ein Zitat.</p></blockquote>
              <ul class="gallery"><li class="gallerybox"><div class="thumb"><span typeof="mw:File"><a><img src="//upload.wikimedia.org/a.jpg" width="120" height="80" data-file-width="300" data-file-height="200"/></a></span></div><div class="gallerytext">Unterschrift</div></li></ul>
              <ul><li>Eins<ul><li>Unterpunkt</li></ul></li><li>Zwei</li></ul>
            </section></body></html>
        """.trimIndent()
        val a = Parser.article(html, "de", "Probe")
        val p = a.lead.single() as Block.Para
        val links = p.rich.spans.filter { it.kind == Span.Kind.LINK }.map { it.target }
        assertEquals(listOf("Große Wollbiene#Lebensweise", "C++"), links)
        assertTrue(p.rich.text, p.rich.text.endsWith("Berlin liegt an der Spree."))
        val blocks = a.chapters.single().blocks
        assertEquals(Block.Para::class, blocks[0]::class)
        assertEquals(1, (blocks[1] as Block.Para).indent)
        assertEquals(Block.Style.QUOTE, (blocks[2] as Block.Para).style)
        val image = blocks[3] as Block.Image
        assertEquals("https://upload.wikimedia.org/a.jpg", image.url)
        assertEquals("Unterschrift", image.caption?.text)
        assertEquals(listOf(0, 1, 0), blocks.filterIsInstance<Block.Item>().map { it.depth })
        assertEquals(listOf("Teil"), a.chapters.single().anchors)
    }

    @Test fun newsStoryFromFeed() {
        val feed = Json.parseToJsonElement(fixture("feed_news.json")).jsonObject
        val story = feed["news"]!!.let { (it as kotlinx.serialization.json.JsonArray)[0].jsonObject["story"]!!.jsonPrimitive.content }
        val rich = Parser.story(story)
        assertTrue(rich.text.startsWith("Beide Kammern des Kongres"))
        assertEquals(
            listOf("Kongress der Vereinigten Staaten", "Epstein-Akten#2026:_Große_Veröffentlichung_und_zweites_Gesetz"),
            rich.spans.filter { it.kind == Span.Kind.LINK }.map { it.target },
        )
    }

    @Test fun newsFallbackFromMainPageBox() {
        val json = Json.parseToJsonElement(fixture("hauptseite_aktuelles.json")).jsonObject
        val html = json["parse"]!!.jsonObject["text"]!!.jsonPrimitive.content
        val items = Parser.newsPage(html)
        assertEquals(3, items.size)
        assertTrue(items[0].story.text.startsWith("Beide Kammern"))
        assertEquals(listOf("Kongress der Vereinigten Staaten", "Epstein-Akten"), items[0].links.map { it.title })
        assertTrue(items[2].links.any { it.title == "Gewöhnliche Wespenbiene" })
    }

    @Test fun decodeKeepsPlusSigns() {
        assertEquals("C++ (Programmiersprache)", Parser.decode("C++_(Programmiersprache)").replace('_', ' '))
        assertEquals("Große", Parser.decode("Gro%C3%9Fe"))
        assertNull(Parser.linkTarget(org.jsoup.Jsoup.parse("<a href='https://example.org'>x</a>").selectFirst("a")!!))
    }
}
