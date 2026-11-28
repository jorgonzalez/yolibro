package com.yolibro.app.data

import com.yolibro.app.epub.EpubException
import com.yolibro.app.epub.EpubReader
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * The app's own copies of book files and their covers, under [root] (the app's files
 * directory): `books/` and `covers/`. Plain JVM code, so it is unit-tested directly.
 */
class BookFiles(root: File) {
    val booksDir = File(root, "books")
    val coversDir = File(root, "covers")

    fun bookFile(book: Book) = File(booksDir, book.fileName)
    fun coverFile(book: Book) = book.coverFileName?.let { File(coversDir, it) }

    /** A book copied in and read, ready to be stored as a [Book] (minus id and dates). */
    data class Copied(
        val fileName: String,
        val coverFileName: String?,
        val sha256: String,
        val title: String,
        val authors: String,
        val language: String?,
        val chapterCount: Int,
    )

    /**
     * Copies [input] into `books/`, opens it as an EPUB and saves its cover into
     * `covers/`. On any failure nothing is left behind and the error is rethrown
     * ([EpubException] for files that aren't usable books). The copy stops at
     * [MAX_BOOK_BYTES].
     */
    fun copyIn(input: InputStream, displayName: String?): Copied {
        booksDir.mkdirs()
        coversDir.mkdirs()
        val id = UUID.randomUUID().toString()
        val file = File(booksDir, "$id.epub")
        var cover: File? = null
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BOOK_BYTES) throw EpubException.TooLarge(displayName ?: "book")
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            EpubReader(file).use { r ->
                val b = r.book
                cover = b.coverPath?.let { path ->
                    r.resource(path)?.let { bytes ->
                        val ext = path.substringAfterLast('.', "img").lowercase().take(5)
                        File(coversDir, "$id.$ext").apply { writeBytes(bytes) }
                    }
                }
                val fallbackTitle = displayName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                return Copied(
                    fileName = file.name,
                    coverFileName = cover?.name,
                    sha256 = sha,
                    title = b.title.ifBlank { fallbackTitle ?: "Untitled" },
                    authors = b.authors.joinToString(", "),
                    language = b.language,
                    chapterCount = b.readingOrder.size,
                )
            }
        } catch (e: Throwable) {
            file.delete()
            cover?.delete()
            throw e
        }
    }

    /** Removes the files [copyIn] made (for a duplicate, or a deleted book). */
    fun remove(fileName: String, coverFileName: String?) {
        File(booksDir, fileName).delete()
        coverFileName?.let { File(coversDir, it).delete() }
    }

    companion object {
        /** Largest book file accepted: 500 MB (image-heavy books can be large). */
        const val MAX_BOOK_BYTES = 500L * 1024 * 1024
    }
}
