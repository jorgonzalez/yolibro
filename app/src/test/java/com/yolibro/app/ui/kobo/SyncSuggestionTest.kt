package com.yolibro.app.ui.kobo

import com.yolibro.app.kobo.KoboPlaces.Place
import com.yolibro.app.ui.kobo.KoboViewModel.Direction
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncSuggestionTest {
    private fun suggest(kobo: Place?, yolibro: Place, canWrite: Boolean = true) =
        KoboViewModel.suggest(kobo, yolibro, canWrite)

    @Test
    fun koboFurtherOnIsTakenIntoYolibro() {
        // Read on the Kobo to chapter 18, then listened in yolibro up to 16 (read later).
        assertEquals(Direction.TO_YOLIBRO, suggest(Place(18, 3), Place(16, 40)))
        assertEquals(Direction.TO_YOLIBRO, suggest(Place(16, 41), Place(16, 40)))
    }

    @Test
    fun yolibroFurtherOnIsWrittenToTheKobo() {
        assertEquals(Direction.TO_KOBO, suggest(Place(16, 40), Place(18, 3)))
        assertEquals(Direction.TO_KOBO, suggest(null, Place(2, 5)))
    }

    @Test
    fun withoutWritingToTheKoboItIsLeft() {
        assertEquals(Direction.LEAVE, suggest(Place(16, 40), Place(18, 3), canWrite = false))
        assertEquals(Direction.TO_YOLIBRO, suggest(Place(18, 3), Place(16, 40), canWrite = false))
    }
}
