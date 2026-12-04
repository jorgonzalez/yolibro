package com.yolibro.app.kobo

import com.yolibro.app.epub.TestEpubs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private fun kobo(bookmark: String?, chapterProgress: Double? = null, finished: Boolean = false) = KoboBook(
        path = "A/B.kepub.epub", title = "Kepub", author = "", kepub = true, percentRead = if (finished) 100 else 40,
        bookmark = bookmark, chapterProgress = chapterProgress, lastRead = 1L, finished = finished,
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
        assertEquals(KoboPlaces.Place(1, 1), KoboPlaces.toYolibro(file, kobo("text/part2.xhtml"), false))
        // A marker that isn't there: the progress again.
        assertEquals(KoboPlaces.Place(1, 4), KoboPlaces.toYolibro(file, kobo("text/part2.xhtml#kobo.99.1", 0.9), false))
    }

    @Test
    fun yolibrosPlaceAsTheKoboWritesIt() {
        val file = kepub()
        val w = KoboPlaces.toKobo(file, 1, 3, false)!!
        assertEquals("text/part2.xhtml#kobo.3.1", w.bookmark)
        assertTrue(w.chapterProgress > 0.3 && w.chapterProgress < 0.7)
        assertEquals("text/part1.xhtml#kobo.1.1", KoboPlaces.toKobo(file, 0, 1, false)!!.bookmark)
        // The top of a chapter: its first sentence, not just the file.
        assertEquals("text/part1.xhtml#kobo.1.1", KoboPlaces.toKobo(file, 0, 0, false)!!.bookmark)
        assertEquals(0.0, KoboPlaces.toKobo(file, 0, 0, false)!!.chapterProgress, 0.0)
        assertNull(KoboPlaces.toKobo(file, 9, 1, false))
        // And back again: the same paragraph.
        for (p in 1..4) {
            val w = KoboPlaces.toKobo(file, 1, p, false)!!
            assertEquals(KoboPlaces.Place(1, p), KoboPlaces.toYolibro(file, kobo(w.bookmark, w.chapterProgress), false))
        }
    }

    /** One file holding three chapters (as Calibre's split files often do), each starting at an anchor. */
    private fun oneFileThreeChapters(): File {
        var p = 0
        fun chapter(id: String, name: String) = buildString {
            p++
            append("<h2 id=\"$id\">${span(p, 1, name)}</h2>")
            repeat(3) { n ->
                p++
                append("<p>${span(p, 1, "$name, paragraph ${n + 1}. ")}${span(p, 2, "More of it.")}</p>")
            }
        }
        val body = chapter("a", "SEVEN") + chapter("b", "EIGHT") + chapter("c", "NINE")
        val nav = """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
            <nav epub:type="toc"><ol><li><a href="text/all.xhtml#a">SEVEN</a></li><li><a href="text/all.xhtml#b">EIGHT</a></li>
            <li><a href="text/all.xhtml#c">NINE</a></li></ol></nav></body></html>"""
        val bytes = TestEpubs.zip(
            mapOf(
                "META-INF/container.xml" to """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
                    <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray(),
                "content.opf" to """<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                    <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Split</dc:title><dc:language>en</dc:language></metadata>
                    <manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="all" href="text/all.xhtml" media-type="application/xhtml+xml"/></manifest>
                    <spine><itemref idref="all"/></spine></package>""".toByteArray(),
                "nav.xhtml" to nav.toByteArray(),
                "text/all.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body><div id="book-columns"><div id="book-inner">$body</div></div></body></html>""".toByteArray(),
            ),
        )
        return File.createTempFile("split", ".kepub.epub").apply { writeBytes(bytes); deleteOnExit() }
    }

    @Test
    fun aFileWithSeveralChaptersKeepsTheRightOne() {
        val file = oneFileThreeChapters()
        // Chapters 0, 1, 2 come from the one file. The top of the third (paragraph 0) must point
        // into the third, not just at the file, which Kobo reads as its start (the first chapter).
        val top = KoboPlaces.toKobo(file, 2, 0, false)!!
        assertEquals("text/all.xhtml#kobo.10.1", top.bookmark) // its first paragraph (the repeated heading isn't shown)
        assertTrue(top.chapterProgress > 0.6)
        assertEquals(KoboPlaces.Place(2, 1), KoboPlaces.toYolibro(file, kobo(top.bookmark, top.chapterProgress), false))
        // Every place there and back lands where it started (the top comes back as its first paragraph).
        for (chapter in 0..2) for (paragraph in 1..3) {
            val w = KoboPlaces.toKobo(file, chapter, paragraph, false)!!
            assertEquals(KoboPlaces.Place(chapter, paragraph), KoboPlaces.toYolibro(file, kobo(w.bookmark, w.chapterProgress), false))
        }
        // Kobo with no marker: how far through the whole file it is.
        assertEquals(0, KoboPlaces.toYolibro(file, kobo("text/all.xhtml", 0.0), false)!!.chapter)
        assertEquals(1, KoboPlaces.toYolibro(file, kobo("text/all.xhtml", 0.5), false)!!.chapter)
        assertEquals(2, KoboPlaces.toYolibro(file, kobo("text/all.xhtml", 0.95), false)!!.chapter)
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

    @Test
    fun finishedOnTheKoboIsTheEndOfTheBook() {
        val file = kepub()
        val end = KoboPlaces.Place(1, KoboPlaces.END)
        // The Kobo often clears its bookmark when a book is finished; and when it keeps one, finished still wins.
        assertEquals(end, KoboPlaces.toYolibro(file, kobo(null, finished = true), false))
        assertEquals(end, KoboPlaces.toYolibro(file, kobo("text/part1.xhtml#kobo.2.2", 0.3, finished = true), false))
        assertEquals(KoboPlaces.Spot("Part 2", ""), KoboPlaces.describe(file, 1, KoboPlaces.END, false))
    }
}
