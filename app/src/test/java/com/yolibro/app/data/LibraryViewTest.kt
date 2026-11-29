package com.yolibro.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryViewTest {
    private fun book(id: Long, title: String, authors: String, progress: Float = 0f, opened: Boolean = progress > 0) = Book(
        id = id, title = title, authors = authors, language = null, fileName = "f$id", coverFileName = null,
        sha256 = "$id", chapterCount = 1, addedAt = id, lastOpenedAt = if (opened) id else null, progress = progress,
    )

    // In the database's order (recently read first).
    private val books = listOf(
        book(1, "The Keeper of the Northern Light", "Clara Ventura", 0.17f),
        book(2, "El faro del norte", "Lucía Ferro", 1f),
        book(3, "Atlas of Small Coasts", "Marta Vidal", 0.19f),
        book(4, "A Quiet Morning on the River", "Ana Ríos"),
    )

    private fun titles(query: String = "", filter: LibraryFilter = LibraryFilter.ALL, sort: LibrarySort = LibrarySort.RECENT) =
        LibraryView.apply(books, query, filter, sort).map { it.id }

    @Test
    fun searchesTitleAndAuthorIgnoringAccentsAndCase() {
        assertEquals(listOf(2L), titles("FARO"))
        assertEquals(listOf(4L), titles("rios")) // Ríos
        assertEquals(listOf(1L), titles("northern clara"))
        assertEquals(emptyList<Long>(), titles("nothing"))
    }

    @Test
    fun filtersByState() {
        assertEquals(listOf(4L), titles(filter = LibraryFilter.NEW))
        assertEquals(listOf(1L, 3L), titles(filter = LibraryFilter.READING))
        assertEquals(listOf(2L), titles(filter = LibraryFilter.FINISHED))
    }

    @Test
    fun sortsIgnoringLeadingArticles() {
        // Atlas, faro (El), Keeper (The), Quiet (A)
        assertEquals(listOf(3L, 2L, 1L, 4L), titles(sort = LibrarySort.TITLE))
        // Ana Ríos, Clara Ventura, Lucía Ferro, Marta Vidal
        assertEquals(listOf(4L, 1L, 2L, 3L), titles(sort = LibrarySort.AUTHOR))
        assertEquals(listOf(2L, 3L, 1L, 4L), titles(sort = LibrarySort.PROGRESS))
        assertEquals(listOf(1L, 2L, 3L, 4L), titles(sort = LibrarySort.RECENT))
    }
}
