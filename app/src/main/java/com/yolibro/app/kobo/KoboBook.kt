package com.yolibro.app.kobo

import com.yolibro.app.text.SearchText
import java.time.Instant

/**
 * A book copied onto a Kobo (not one from the Kobo store), as Kobo's own database
 * (`.kobo/KoboReader.sqlite`, table `content`) describes it.
 *
 * [path] is the file's path from the Kobo's top folder ("Ventura, Clara/The Keeper.kepub.epub").
 * The place is Kobo's: [bookmark] is a file inside the book with a marker
 * ([KoboPlace]), [chapterProgress] how far into that file (0..1).
 */
data class KoboBook(
    val path: String,
    val title: String,
    val author: String,
    /** A kepub (Kobo's own kind of EPUB, made by Calibre or the Kobo store) rather than a plain EPUB. */
    val kepub: Boolean,
    val percentRead: Int,
    val bookmark: String?,
    val chapterProgress: Double?,
    /** When last read on the Kobo (epoch ms), null if never opened. */
    val lastRead: Long?,
    val finished: Boolean,
) {
    val fileName: String get() = path.substringAfterLast('/')
}

/** Kobo's way of naming the books copied onto it. */
object KoboPaths {
    /** Where the Kobo's own storage is, as its database writes it. */
    const val ON_BOARD = "file:///mnt/onboard/"

    /** Kobo's database, from the top folder. */
    const val DATABASE = ".kobo/KoboReader.sqlite"

    /** [contentId]'s path from the top folder, or null for a book that isn't a file there (a store book). */
    fun relative(contentId: String): String? =
        contentId.takeIf { it.startsWith(ON_BOARD) }?.removePrefix(ON_BOARD)?.takeIf { it.isNotBlank() }

    /** "2026-12-01T10:02:43Z" (or with fractions or an offset) as epoch ms; null if it can't be read. */
    fun time(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return try {
            Instant.parse(iso).toEpochMilli()
        } catch (e: Exception) {
            try {
                java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * Whether two paths name the same file, however their accents are stored ("ñ" as one
     * character or as "n" and a tilde: phones and Kobos don't always agree) and ignoring case.
     */
    fun samePath(a: String, b: String): Boolean {
        fun key(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC).lowercase()
        return key(a) == key(b)
    }

    /**
     * Which Kobo book a book sent from yolibro became once the Kobo added it: the one at
     * [sentPath] (however its accents are stored), or else the only one with [title] in
     * the folder it was sent to. Null if the Kobo hasn't added it (yet).
     */
    fun arrived(sentPath: String, title: String, onKobo: List<KoboBook>): KoboBook? {
        onKobo.firstOrNull { samePath(it.path, sentPath) }?.let { return it }
        val folder = sentPath.substringBeforeLast('/', "") + "/"
        return onKobo.filter { it.path.startsWith(folder) && sameTitle(it.title, title) }.singleOrNull()
    }

    /** Epoch ms as Kobo writes times: "2026-12-01T10:02:43Z". */
    fun isoTime(ms: Long): String = Instant.ofEpochSecond(ms / 1000).toString()

    /** Whether [mime] is a book yolibro can open (EPUB or kepub; not PDF). */
    fun isEpub(mime: String?): Boolean =
        mime == "application/epub+zip" || mime == "application/x-kobo-epub+zip"

    /** Titles compared loosely: case, accents, punctuation and a leading article ignored. */
    fun sameTitle(a: String, b: String): Boolean {
        fun key(s: String) = SearchText.normalize(s)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            .removePrefix("the ").removePrefix("a ").removePrefix("el ").removePrefix("la ")
            .replace(" ", "")
        return key(a).isNotEmpty() && key(a) == key(b)
    }
}

/**
 * Where a Kobo says reading stopped: [file] inside the book (as the book's zip names
 * it) and, after the "#", either a kepub marker ("kobo.368.1": paragraph 368, sentence 1
 * of that file, [spanId]) or a plain EPUB's point ("point(/1/4/2/12/1:371)"), which is
 * only used as far as the file goes.
 */
data class KoboPlace(val file: String, val spanId: String?) {
    companion object {
        private val SPAN = Regex("^kobo\\.\\d+\\.\\d+$")

        fun parse(bookmark: String?): KoboPlace? {
            if (bookmark.isNullOrBlank()) return null
            val file = bookmark.substringBefore('#').trim()
            if (file.isEmpty()) return null
            val fragment = bookmark.substringAfter('#', "").trim()
            return KoboPlace(file, fragment.takeIf { SPAN.matches(it) })
        }
    }
}
