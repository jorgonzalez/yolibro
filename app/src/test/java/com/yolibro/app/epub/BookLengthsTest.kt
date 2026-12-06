package com.yolibro.app.epub

import org.junit.Assert.assertEquals
import org.junit.Test

class BookLengthsTest {
    // A short chapter (10 chars), a non-linear one (empty), and a long one (90 chars).
    private val lengths = BookLengths(arrayOf(intArrayOf(4, 6), IntArray(0), intArrayOf(10, 50, 30)))

    @Test
    fun countsCharactersNotChapters() {
        assertEquals(100, lengths.total)
        // The start of the long chapter is 10% in, not halfway as counting chapters would say.
        assertEquals(0.10f, lengths.fraction(2, 0), 0.0001f)
        assertEquals(0.70f, lengths.fraction(2, 2), 0.0001f)
        assertEquals(0.75f, lengths.fraction(2, 2, 5), 0.0001f)
    }

    @Test
    fun endsOfChaptersAndOutOfRangePlaces() {
        assertEquals(0f, lengths.fraction(0, 0), 0f)
        // Scrolled to the end of a chapter: paragraph = its paragraph count.
        assertEquals(0.10f, lengths.fraction(0, 2), 0.0001f)
        assertEquals(1f, lengths.fraction(2, 3), 0f)
        // An offset past its paragraph stops at the paragraph's end.
        assertEquals(0.04f, lengths.fraction(0, 0, 99), 0.0001f)
        assertEquals(0f, BookLengths(emptyArray()).fraction(0, 0), 0f)
    }
}
