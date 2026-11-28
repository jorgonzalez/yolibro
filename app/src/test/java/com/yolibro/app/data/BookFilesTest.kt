package com.yolibro.app.data

import com.yolibro.app.epub.EpubException
import com.yolibro.app.epub.TestEpubs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val files by lazy { BookFiles(tmp.root) }

    private fun listing(dir: File) = dir.listFiles().orEmpty().map { it.name }

    @Test
    fun copiesBookAndCover() {
        val cover = byteArrayOf(9, 8, 7)
        val c = files.copyIn(TestEpubs.book("Dune", "Frank Herbert", chapters = 3, cover = cover).inputStream(), "dune.epub")
        assertEquals("Dune", c.title)
        assertEquals("Frank Herbert", c.authors)
        assertEquals("en", c.language)
        assertEquals(3, c.chapterCount)
        assertEquals(listOf(c.fileName), listing(files.booksDir))
        assertTrue(c.coverFileName!!.endsWith(".png"))
        assertArrayEquals(cover, File(files.coversDir, c.coverFileName!!).readBytes())
        assertEquals(64, c.sha256.length)
    }

    @Test
    fun sameBytesGiveSameHash() {
        val bytes = TestEpubs.book("A")
        val one = files.copyIn(bytes.inputStream(), null)
        val two = files.copyIn(bytes.inputStream(), null)
        assertEquals(one.sha256, two.sha256)
        assertNotEquals(one.fileName, two.fileName)
        assertNotEquals(one.sha256, files.copyIn(TestEpubs.book("B").inputStream(), null).sha256)
    }

    @Test
    fun noCoverIsFine() {
        val c = files.copyIn(TestEpubs.book("Plain").inputStream(), null)
        assertNull(c.coverFileName)
        assertTrue(listing(files.coversDir).isEmpty())
    }

    @Test
    fun failedImportLeavesNothingBehind() {
        try {
            files.copyIn("not a book".byteInputStream(), "notes.txt")
            fail("imported a text file")
        } catch (e: EpubException.NotEpub) {
            // expected
        }
        assertTrue(listing(files.booksDir).isEmpty())
        assertTrue(listing(files.coversDir).isEmpty())
    }

    @Test
    fun removeDeletesBothFiles() {
        val c = files.copyIn(TestEpubs.book("X", cover = byteArrayOf(1)).inputStream(), null)
        files.remove(c.fileName, c.coverFileName)
        assertTrue(listing(files.booksDir).isEmpty())
        assertTrue(listing(files.coversDir).isEmpty())
    }
}
