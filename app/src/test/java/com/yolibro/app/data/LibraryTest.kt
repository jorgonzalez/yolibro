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
