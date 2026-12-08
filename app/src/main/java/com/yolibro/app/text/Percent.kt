package com.yolibro.app.text

import kotlin.math.floor

/** How progress shows as a percentage, the same in the library, the reader and Kobo sync. */
object Percent {

    /**
     * Whole percent reached, rounded down (so 100% only at the very end); a hair of
     * float error (0.29f * 100 = 28.999…) doesn't take a percent off.
     */
    fun of(fraction: Float): Int = floor(fraction.coerceIn(0f, 1f) * 100.0 + 1e-3).toInt()

    fun label(fraction: Float): String = "${of(fraction)}%"
}
