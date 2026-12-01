package com.yolibro.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {
    private fun book(title: String) = Book(
        title = title, authors = "", language = null, fileName = "f", coverFileName = null,
        sha256 = title, chapterCount = 1, addedAt = 0,
    )

    @Test
    fun summarisesOneFile() {
        assertEquals("Added “Dune”", Library.summary(listOf(Library.AddResult.Added(book("Dune")))))
        assertEquals("“Dune” is already in the library", Library.summary(listOf(Library.AddResult.AlreadyThere(book("Dune")))))
        assertEquals("Couldn't add a.pdf: Nope.", Library.summary(listOf(Library.AddResult.Failed("a.pdf", "Nope."))))
    }

    @Test
    fun chaptersFollowToAnotherCopyOfTheBook() {
        val before = listOf("text/part1.xhtml" to null, "text/part2.xhtml" to null, "text/part3.xhtml" to "s2")
        // The other copy has an extra title page first, and part3 split once more.
        val after = listOf(
            "titlepage.xhtml" to null,
            "text/part1.xhtml" to null,
            "text/part2.xhtml" to null,
            "text/part3.xhtml" to null,
            "text/part3.xhtml" to "s2",
        )
        assertEquals(1, Library.sameChapter(before, after, 0))
        assertEquals(2, Library.sameChapter(before, after, 1))
        assertEquals(4, Library.sameChapter(before, after, 2)) // same file and start
        assertEquals(3, Library.sameChapter(listOf("text/part3.xhtml" to "gone"), after, 0)) // same file
        assertEquals(1, Library.sameChapter(listOf("other.xhtml" to null, "x.xhtml" to null), after, 1)) // same position
        assertEquals(4, Library.sameChapter(before, after, 9)) // past the end
        assertEquals(0, Library.sameChapter(before, emptyList(), 2))
    }

    @Test
    fun summarisesAReplacedCopy() {
        assertEquals(
            "“Dune” now uses the Kobo's copy; your place is kept",
            Library.summary(listOf(Library.AddResult.Replaced(book("Dune")))),
        )
    }

    @Test
    fun summarisesSeveralFiles() {
        val results = listOf(
            Library.AddResult.Added(book("A")),
            Library.AddResult.Added(book("B")),
            Library.AddResult.AlreadyThere(book("C")),
            Library.AddResult.Failed("x.pdf", "no"),
            Library.AddResult.Failed("y.txt", "no"),
        )
        assertEquals("2 books added; 1 already in the library; couldn't add x.pdf, y.txt", Library.summary(results))
        assertEquals("Couldn't add x.pdf, y.txt", Library.summary(results.takeLast(2)))
    }
}
