package com.yolibro.app.kobo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KoboBookTest {

    @Test
    fun pathsFromTheKobosDatabase() {
        assertEquals("Ventura, Clara/The Keeper of the Northern Light.epub", KoboPaths.relative("file:///mnt/onboard/Ventura, Clara/The Keeper of the Northern Light.epub"))
        assertNull(KoboPaths.relative("0539aad6-a8b2-4c1e-9f00-000000000000")) // a store book
        assertNull(KoboPaths.relative(KoboPaths.ON_BOARD))
        assertTrue(KoboPaths.isEpub("application/x-kobo-epub+zip"))
        assertTrue(KoboPaths.isEpub("application/epub+zip"))
        assertFalse(KoboPaths.isEpub("application/pdf"))
    }

    @Test
    fun timesFromTheKobosDatabase() {
        assertEquals(1_796_119_363_000L, KoboPaths.time("2026-12-01T10:02:43Z"))
        assertEquals(1_796_119_363_500L, KoboPaths.time("2026-12-01T10:02:43.500Z"))
        assertEquals(1_796_119_363_000L, KoboPaths.time("2026-12-01T11:02:43+01:00"))
        assertNull(KoboPaths.time(""))
        assertNull(KoboPaths.time("yesterday"))
    }

    @Test
    fun titlesMatchLoosely() {
        assertTrue(KoboPaths.sameTitle("River Songs", "river songs"))
        assertTrue(KoboPaths.sameTitle("Who Keeps the Light?", "Who Keeps the Light"))
        assertTrue(KoboPaths.sameTitle("The Northern Light", "Northern Light"))
        assertTrue(KoboPaths.sameTitle("El faro del norte", "Faro del Norte"))
        assertFalse(KoboPaths.sameTitle("Winter Atlas", "Summer Atlas"))
        assertFalse(KoboPaths.sameTitle("", ""))
    }

    @Test
    fun placesAsKoboWritesThem() {
        assertEquals(
            KoboPlace("content/book_split_1.html", "kobo.368.1"),
            KoboPlace.parse("content/book_split_1.html#kobo.368.1"),
        )
        // A plain EPUB's point: the file only.
        assertEquals(
            KoboPlace("index_split_014.html", null),
            KoboPlace.parse("index_split_014.html#point(/1/4/2/2/12/1:371)"),
        )
        assertEquals(KoboPlace("OEBPS/cover.xhtml", null), KoboPlace.parse("OEBPS/cover.xhtml"))
        assertNull(KoboPlace.parse(""))
        assertNull(KoboPlace.parse("#kobo.1.1"))
    }
}
