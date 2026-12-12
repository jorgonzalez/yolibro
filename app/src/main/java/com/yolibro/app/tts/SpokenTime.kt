package com.yolibro.app.tts

import kotlin.math.roundToLong

/**
 * Rough listening times from text lengths, for progress bars: speech engines don't say
 * how long a text will take, but narration runs at a fairly steady pace.
 */
object SpokenTime {
    /** Characters per second at normal speed (about 150 words a minute). */
    const val CHARS_PER_SECOND = 15f

    fun millis(chars: Int, rate: Float): Long = (chars / (CHARS_PER_SECOND * rate) * 1000).roundToLong()

    fun chars(millis: Long, rate: Float): Int = (millis / 1000f * CHARS_PER_SECOND * rate).toInt()

    /** "45 s left", "12 min left", "2 h 05 min left". */
    fun leftLabel(millis: Long): String {
        val s = (millis / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> "$s s left"
            s < 3600 -> "${(s + 30) / 60} min left"
            // Rounded to the minute first, so 2 h 59 min 40 s is "3 h 00", not "2 h 60".
            else -> ((s + 30) / 60).let { m -> "%d h %02d min left".format(m / 60, m % 60) }
        }
    }
}

/** What the progress bars measure: the chapter being read, or the whole book. */
enum class ProgressScope { CHAPTER, BOOK }

/** Characters read and in total, within a [ProgressScope]. */
data class TextProgress(val done: Int, val total: Int) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}
