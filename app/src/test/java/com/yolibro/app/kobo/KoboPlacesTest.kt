package com.yolibro.app.kobo

import com.yolibro.app.epub.TestEpubs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class KoboPlacesTest {

    private fun span(p: Int, s: Int, text: String) = """<span class="koboSpan" id="kobo.$p.$s">$text</span>"""

    /** A kepub like Calibre makes them: Kobo's wrappers, and a marker on every sentence. */
    private fun kepub(): File {
        fun chapter(n: Int) = """<html xmlns="http://www.w3.org/1999/xhtml"><body><div id="book-columns"><div id="book-inner">
            <h2>${span(1, 1, "Chapter $n")}</h2>
            <p>${span(2, 1, "First sentence of $n. ")}${span(2, 2, "Second one.")}</p>
            <p>${span(3, 1, "Another paragraph.")}</p>
            <p>${span(4, 1, "The last one, ")}${span(4, 2, "in two parts.")}</p>
            </div></div></body></html>""".toByteArray()
        val bytes = TestEpubs.zip(
            mapOf(
                "META-INF/container.xml" to """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
                    <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray(),
                "content.opf" to """<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                    <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Kepub</dc:title><dc:language>en</dc:language></metadata>
                    <manifest><item id="a" href="text/part1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="b" href="text/part2.xhtml" media-type="application/xhtml+xml"/></manifest>
                    <spine><itemref idref="a"/><itemref idref="b"/></spine></package>""".toByteArray(),
                "text/part1.xhtml" to chapter(1),
                "text/part2.xhtml" to chapter(2),
            ),
        )
        return File.createTempFile("kepub", ".epub").apply {
            writeBytes(bytes)
            deleteOnExit()
        }
    }

    private fun kobo(bookmark: String?, chapterProgress: Double? = null) = KoboBook(
        path = "A/B.kepub.epub", title = "Kepub", author = "", kepub = true, percentRead = 40,
        bookmark = bookmark, chapterProgress = chapterProgress, lastRead = 1L, finished = false,
    )

    @Test
    fun aKoboMarkerFindsItsParagraph() {
        val file = kepub()
        // The heading is paragraph 1 (0 is the chapter title the reader adds).
        assertEquals(KoboPlaces.Place(1, 3), KoboPlaces.toYolibro(file, kobo("text/part2.xhtml#kobo.3.1"), false))
        assertEquals(KoboPlaces.Place(1, 4), KoboPlaces.toYolibro(file, kobo("text/part2.xhtml#kobo.4.2"), false))
        assertEquals(KoboPlaces.Place(0, 2), KoboPlaces.toYolibro(file, kobo("text/part1.xhtml#kobo.2.2"), false))
    }

    @Test
    fun withoutAMarkerHowFarIntoTheChapter() {
        val file = kepub()
        // A plain EPUB's point: only the file is used, then Kobo's progress in it.
        assertEquals(KoboPlaces.Place(1, 3), KoboPlaces.toYolibro(file, kobo("text/part2.xhtml#point(/1/4/2:0)", 0.5), false))
        assertEquals(KoboPlaces.Place(1, 0), KoboPlaces.toYolibro(file, kobo("text/part2.xhtml"), false))
        // A marker that isn't there: the progress again.
        assertEquals(KoboPlaces.Place(1, 4), KoboPlaces.toYolibro(file, kobo("text/part2.xhtml#kobo.99.1", 0.9), false))
    }

    @Test
    fun yolibrosPlaceAsTheKoboWritesIt() {
        val file = kepub()
        assertEquals(KoboPlaces.KoboWrite("text/part2.xhtml#kobo.3.1", 0.5), KoboPlaces.toKobo(file, 1, 3, false))
        assertEquals("text/part1.xhtml#kobo.1.1", KoboPlaces.toKobo(file, 0, 1, false)!!.bookmark)
        // No such paragraph: the file only.
        assertEquals("text/part1.xhtml", KoboPlaces.toKobo(file, 0, 0, false)!!.bookmark)
        assertNull(KoboPlaces.toKobo(file, 9, 1, false))
        // And back again: the same paragraph.
        for (p in 1..4) {
            val w = KoboPlaces.toKobo(file, 1, p, false)!!
            assertEquals(KoboPlaces.Place(1, p), KoboPlaces.toYolibro(file, kobo(w.bookmark, w.chapterProgress), false))
        }
    }

    @Test
    fun placesForPeople() {
        val file = kepub()
        assertEquals(KoboPlaces.Spot("Part 2", "First sentence of 2. Second one."), KoboPlaces.describe(file, 1, 2, false))
        assertEquals("one two three…", KoboPlaces.words("one  two three four", 3))
        assertEquals("one two", KoboPlaces.words(" one two ", 3))
        assertEquals("2026-12-01T10:02:43Z", KoboPaths.isoTime(1_796_119_363_789L))
    }

    @Test
    fun noPlaceOrAnotherBook() {
        val file = kepub()
        assertNull(KoboPlaces.toYolibro(file, kobo(null), false))
        assertNull(KoboPlaces.toYolibro(file, kobo("text/elsewhere.xhtml#kobo.1.1"), false))
    }
}
