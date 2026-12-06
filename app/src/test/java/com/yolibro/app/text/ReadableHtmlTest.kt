package com.yolibro.app.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.jsoup.Jsoup
import org.junit.Test

class ReadableHtmlTest {

    @Test
    fun marksTheElementOfEachParagraphReadAloud() {
        val r = Html.readable(
            "<h2>Título</h2><p>Uno <b>dos</b></p><figure><img src=x><figcaption>pie</figcaption></figure>" +
                "<div>Tres<br>cuatro</div><ul><li>cinco</li></ul>",
            firstIndex = 1,
        )
        assertEquals(listOf("Título", "Uno dos", "Tres", "cuatro", "cinco"), r.paragraphs)
        val doc = Jsoup.parseBodyFragment(r.html)
        assertEquals("1", doc.selectFirst("h2")!!.attr(Html.PARAGRAPH_ATTR))
        assertEquals("2", doc.selectFirst("p")!!.attr(Html.PARAGRAPH_ATTR))
        // Both lines of the div belong to it; the skipped figure stays on screen, unmarked.
        assertEquals("3 4", doc.selectFirst("div")!!.attr(Html.PARAGRAPH_ATTR))
        assertEquals("5", doc.selectFirst("li")!!.attr(Html.PARAGRAPH_ATTR))
        assertTrue(doc.selectFirst("figure img") != null)
        assertFalse(doc.selectFirst("figure")!!.hasAttr(Html.PARAGRAPH_ATTR))
    }

    @Test
    fun removesTheArticlesOwnScripts() {
        val r = Html.readable(
            "<p onclick=\"steal()\">Hola <a href=\"javascript:steal()\">x</a> <a href=\"https://a.es/\">y</a></p>" +
                "<script>steal()</script><iframe src=\"https://video.example/embed\"></iframe>"
        )
        val doc = Jsoup.parseBodyFragment(r.html)
        assertTrue(doc.select("script").isEmpty())
        assertFalse(doc.selectFirst("p")!!.hasAttr("onclick"))
        assertFalse(doc.select("a")[0].hasAttr("href"))
        assertEquals("https://a.es/", doc.select("a")[1].attr("href"))
        assertTrue(doc.selectFirst("iframe")!!.hasAttr("sandbox"))
    }

    @Test
    fun noteReferencesCanBeLeftOutOfWhatIsRead() {
        val html = """<p>de octubre<a href="../Text/notas4.xhtml#nt1" id="rf1"><sup>[1]</sup></a>. En Málaga.</p>
            <p>Otra frase[12] y un asterisco<sup>*</sup>, y <a epub:type="noteref" href="#n3">nota</a> fin.</p>
            <p>Ver <a href="#cap3">el capítulo 3</a> y el año 1936<sup>2</sup>.</p>"""
        assertEquals(
            listOf("de octubre. En Málaga.", "Otra frase y un asterisco, y fin.", "Ver el capítulo 3 y el año 1936."),
            Html.readable(html, skipNoteRefs = true).paragraphs,
        )
        // Off: read as written.
        assertEquals("de octubre[1]. En Málaga.", Html.readable(html).paragraphs.first())
        // The page still shows the markers.
        assert(Html.readable(html, skipNoteRefs = true).html.contains("[1]"))
    }

    @Test
    fun underscoreBlanksAreNotRead() {
        val html = "<p>Yo ____ a la escuela.</p><p>__________</p><p>snake_case stays</p>"
        val r = Html.readable(html)
        assertEquals(listOf("Yo a la escuela.", "snake_case stays"), r.paragraphs)
        // The page still shows them.
        assertTrue(r.html.contains("____"))
    }
}
