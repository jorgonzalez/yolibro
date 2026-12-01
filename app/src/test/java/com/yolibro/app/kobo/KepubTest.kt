package com.yolibro.app.kobo

import com.yolibro.app.epub.EpubReader
import com.yolibro.app.epub.TestEpubs
import com.yolibro.app.ui.reader.ArticleHtml
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

class KepubTest {

    private val page = """<?xml version="1.0" encoding="utf-8"?>
        |<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>T</title><style>p{}</style></head>
        |<body><h1>Chapter One</h1>
        |<p>It was late. “Who’s there?” she asked. <em>Nobody</em> answered…</p>
        |<p>A second paragraph<a epub:type="noteref" href="#n1">1</a> with a note.</p>
        |<div><img src="a.png" alt=""/></div>
        |<p>Fin&#160;del capítulo.</p></body></html>""".trimMargin()

    private fun spans(xhtml: String) = Jsoup.parse(xhtml, "", Parser.xmlParser()).select("span.koboSpan").map { it.id() to it.text() }

    @Test
    fun everySentenceGetsAMarkerAndTheTextStaysTheSame() {
        val out = String(Kepub.page(page.toByteArray())!!, Charsets.UTF_8)
        assertEquals(
            listOf(
                "kobo.1.1" to "Chapter One",
                "kobo.2.1" to "It was late.",
                "kobo.2.2" to "“Who’s there?”",
                "kobo.2.3" to "she asked.",
                "kobo.2.4" to "Nobody",
                "kobo.2.5" to "answered…",
                "kobo.3.1" to "A second paragraph",
                "kobo.3.2" to "1",
                "kobo.3.3" to "with a note.",
                "kobo.4.1" to "",
                "kobo.5.1" to "Fin del capítulo.",
            ),
            spans(out),
        )
        val before = Jsoup.parse(page, "", Parser.xmlParser()).selectFirst("body")!!.text()
        val after = Jsoup.parse(out, "", Parser.xmlParser()).selectFirst("body")!!.text()
        assertEquals(before, after)
        // Kobo's page wrappers, and still well-formed XML with its namespaces.
        assertTrue(out, "<body><div id=\"book-columns\"><div id=\"book-inner\"><h1>" in out)
        assertTrue(out, out.startsWith("<?xml"))
        assertTrue(out, "epub:type=\"noteref\"" in out)
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(out.byteInputStream())
    }

    @Test
    fun aKepubIsLeftAlone() {
        val out = String(Kepub.page(page.toByteArray())!!, Charsets.UTF_8)
        assertNull(Kepub.page(out.toByteArray()))
        assertNull(Kepub.page("not xml at all, no body".toByteArray()))
    }

    @Test
    fun aWholeBookReadsTheSameAfterwards() {
        val epub = File.createTempFile("book", ".epub").apply { writeBytes(TestEpubs.book("Kepub me", chapters = 3)); deleteOnExit() }
        val kepub = File.createTempFile("book", ".kepub.epub").apply { deleteOnExit() }
        Kepub.convert(epub, kepub)

        ZipFile(kepub).use { zip ->
            val first = zip.entries().nextElement()
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            assertTrue(zip.getEntry("c2.xhtml")!!.let { e -> zip.getInputStream(e).use { String(it.readBytes()) } }.contains("koboSpan"))
            assertEquals(zip.size(), ZipFile(epub).use { it.size() })
        }
        fun paragraphs(f: File) = EpubReader(f).use { r ->
            r.book.readingOrder.map { c -> ArticleHtml.readable(r.chapterBody(c.index), c.title.orEmpty()).paragraphs }
        }
        assertEquals(paragraphs(epub), paragraphs(kepub))
        // And a Kobo place in it maps back to the right paragraph.
        val place = KoboPlaces.toYolibro(
            kepub,
            KoboBook("x", "Kepub me", "", true, 10, "c2.xhtml#kobo.1.1", null, 1L, false),
            skipNoteRefs = false,
        )
        assertEquals(KoboPlaces.Place(1, 1), place)
    }
}
