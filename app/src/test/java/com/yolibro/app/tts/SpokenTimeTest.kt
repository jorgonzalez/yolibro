package com.yolibro.app.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTimeTest {
    @Test
    fun timeFollowsLengthAndSpeed() {
        assertEquals(60_000L, SpokenTime.millis(900, 1f)) // 900 characters ≈ a minute
        assertEquals(30_000L, SpokenTime.millis(900, 2f))
        assertEquals(900, SpokenTime.chars(60_000L, 1f))
        assertEquals(450, SpokenTime.chars(60_000L, 0.5f))
    }

    @Test
    fun labelsTimeLeft() {
        assertEquals("45 s left", SpokenTime.leftLabel(45_000))
        assertEquals("12 min left", SpokenTime.leftLabel(12 * 60_000L + 10_000))
        assertEquals("2 h 05 min left", SpokenTime.leftLabel(125 * 60_000L))
    }

    @Test
    fun progressFraction() {
        assertEquals(0.25f, TextProgress(25, 100).fraction, 0.0001f)
        assertEquals(0f, TextProgress(5, 0).fraction, 0.0001f)
        assertEquals(1f, TextProgress(120, 100).fraction, 0.0001f)
    }
}
