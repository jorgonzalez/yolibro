package com.yolibro.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    private var clock = 1_000_000L
    private val timer = SleepTimer { clock }

    @Test
    fun chaptersCountTheCurrentOne() {
        timer.stopAfterChapters(2)
        assertFalse(timer.chapterFinished()) // the one being read
        assertEquals(SleepTimer.Setting.Chapters(1), timer.setting.value)
        assertTrue(timer.chapterFinished())
        assertNull(timer.setting.value)
        assertFalse(timer.chapterFinished()) // off now
    }

    @Test
    fun minutesRunOut() {
        timer.stopAfterMinutes(15)
        assertFalse(timer.takeIfDue())
        clock += 14 * 60_000L
        assertEquals(60_000L, timer.remainingMillis())
        assertFalse(timer.takeIfDue())
        clock += 60_000L
        assertTrue(timer.takeIfDue())
        assertNull(timer.setting.value)
    }

    @Test
    fun minutesIgnoreChapterEnds() {
        timer.stopAfterMinutes(10)
        assertFalse(timer.chapterFinished())
        assertTrue(timer.setting.value is SleepTimer.Setting.Until)
    }

    @Test
    fun cancelAndZeroTurnItOff() {
        timer.stopAfterChapters(3)
        timer.cancel()
        assertNull(timer.setting.value)
        timer.stopAfterMinutes(0)
        assertNull(timer.setting.value)
    }

    @Test
    fun labels() {
        assertNull(SleepTimer.label(null, null))
        assertEquals("End of ch.", SleepTimer.label(SleepTimer.Setting.Chapters(1), null))
        assertEquals("3 ch", SleepTimer.label(SleepTimer.Setting.Chapters(3), null))
        assertEquals("12 min", SleepTimer.label(SleepTimer.Setting.Until(0), 11 * 60_000L + 1))
        assertEquals("1:05 h", SleepTimer.label(SleepTimer.Setting.Until(0), 65 * 60_000L))
    }
}
