package com.yolibro.app.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookNavigationTest {
    private fun ch(i: Int, title: String?, linear: Boolean = true) = Chapter(i, "OEBPS/c$i.xhtml", title, linear)

    // 0 cover (linear, untitled), 1 "One", 2 (rest of One), 3 notes (non-linear), 4 "Two"
    private val book = EpubBook(
        title = "B", authors = emptyList(), language = null, coverPath = null,
        chapters = listOf(ch(0, null), ch(1, "One"), ch(2, null), ch(3, "Notes", linear = false), ch(4, "Two")),
        toc = emptyList(),
    )
    private val nav = BookNavigation(book)

    @Test
    fun movesThroughLinearChaptersOnly() {
        assertEquals(0, nav.first)
        assertEquals(2, nav.next(1))
        assertEquals(4, nav.next(2))
        assertEquals(4, nav.next(3)) // from a note, on to the next chapter
        assertNull(nav.next(4))
        assertEquals(2, nav.previous(4))
        assertNull(nav.previous(0))
    }

    @Test
    fun numbersAmongLinearChapters() {
        assertEquals(4, nav.count)
        assertEquals(1, nav.number(0))
        assertEquals(4, nav.number(4))
        assertEquals(3, nav.number(3))
    }

    @Test
    fun untitledChapterTakesThePreviousTitle() {
        assertNull(nav.title(0))
        assertEquals("One", nav.title(2))
        assertEquals("Notes", nav.title(3))
    }

    @Test
    fun findsChaptersByPath() {
        assertEquals(4, nav.indexOf("OEBPS/c4.xhtml"))
        assertNull(nav.indexOf("OEBPS/missing.xhtml"))
    }

    @Test
    fun bookUrlsRoundTrip() {
        val url = BookUrls.of("OEBPS/Text/chapter one.xhtml")
        assertEquals("https://book.yolibro.invalid/OEBPS/Text/chapter%20one.xhtml", url)
        assertEquals(BookUrls.Target("OEBPS/Text/chapter one.xhtml", null), BookUrls.target(url))
        assertEquals(BookUrls.Target("OEBPS/n.xhtml", "note-3"), BookUrls.target("https://book.yolibro.invalid/OEBPS/Text/../n.xhtml#note-3"))
        assertNull(BookUrls.target("https://example.com/a.html"))
        assertNull(BookUrls.target("mailto:a@b.c"))
    }

    @Test
    fun progressCountsChaptersEquallyAndWithin() {
        // 4 linear chapters: 0, 1, 2, 4.
        assertEquals(0f, nav.progress(0, 0, 10), 0.001f)
        assertEquals(0.125f, nav.progress(0, 5, 10), 0.001f)
        assertEquals(0.25f, nav.progress(1, 0, 10), 0.001f)
        assertEquals(1f, nav.progress(4, 10, 10), 0.001f) // scrolled to the end
        assertEquals(1f, nav.progress(4, 99, 10), 0.001f)
        assertEquals(0.75f, nav.progress(4, 0, 0), 0.001f) // empty chapter
    }
}
