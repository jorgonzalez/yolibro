package com.yolibro.app.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class LookAheadTest {

    @Test
    fun longPiecesKeepTheLeastNumberAhead() {
        // 400-character pieces: two ahead is already 800, a third makes 1200.
        val lengths = List(10) { 400 }
        assertEquals(4, LookAhead.wanted(lengths, -1, 2, 1000))
        assertEquals(7, LookAhead.wanted(lengths, 3, 2, 1000))
    }

    @Test
    fun veryLongPiecesStopAtTheLeastNumber() {
        val lengths = List(10) { 2000 }
        assertEquals(3, LookAhead.wanted(lengths, -1, 2, 1000))
        assertEquals(6, LookAhead.wanted(lengths, 3, 2, 1000))
    }

    @Test
    fun shortPiecesGoFurtherAhead() {
        // Dialogue: 20 characters each, so 50 pieces make the 1000 characters.
        val lengths = List(100) { 20 }
        assertEquals(51, LookAhead.wanted(lengths, -1, 2, 1000))
        assertEquals(61, LookAhead.wanted(lengths, 10, 2, 1000))
    }

    @Test
    fun neverPastTheEnd() {
        val lengths = List(5) { 20 }
        assertEquals(5, LookAhead.wanted(lengths, -1, 2, 1000))
        assertEquals(5, LookAhead.wanted(lengths, 4, 2, 1000))
        assertEquals(0, LookAhead.wanted(emptyList(), -1, 2, 1000))
    }
}
