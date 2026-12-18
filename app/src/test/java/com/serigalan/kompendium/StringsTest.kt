package com.serigalan.kompendium

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Every text of the interface has a German translation, with the same placeholders. */
class StringsTest {

    private fun texts(folder: String): Map<String, String> {
        val file = File("src/main/res/$folder/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val result = mutableMapOf<String, String>()
        for (tag in listOf("string", "plurals")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as Element
                if (element.getAttribute("translatable") == "false") continue
                result[tag + ":" + element.getAttribute("name")] = element.textContent
            }
        }
        return result
    }

    private val placeholder = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z]")

    @Test fun germanMatchesEnglish() {
        val english = texts("values")
        val german = texts("values-de")
        assertTrue(english.isNotEmpty())
        assertEquals(english.keys.sorted(), german.keys.sorted())
        for ((key, text) in english) {
            assertEquals(key, placeholder.findAll(text).map { it.value }.toList(), placeholder.findAll(german.getValue(key)).map { it.value }.toList())
        }
    }
}
