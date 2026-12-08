package com.yolibro.app.text

import org.junit.Assert.assertEquals
import org.junit.Test

class PercentTest {

    @Test
    fun roundsDownLikeTheReader() {
        // The library used to round (27%) while the reader cut off (26%).
        assertEquals("26%", Percent.label(0.2675f))
        assertEquals(26, Percent.of(0.2699f))
    }

    @Test
    fun floatErrorDoesNotTakeAPercentOff() {
        assertEquals(29, Percent.of(0.29f))
        assertEquals(57, Percent.of(0.57f))
    }

    @Test
    fun hundredOnlyAtTheEnd() {
        assertEquals(99, Percent.of(0.998f))
        assertEquals(100, Percent.of(1f))
        assertEquals(0, Percent.of(-0.1f))
        assertEquals(100, Percent.of(1.2f))
    }
}
