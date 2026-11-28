package com.yolibro.app.epub

/**
 * What [EpubReader] finds in an EPUB file: the book's details, its chapters in reading
 * order and its table of contents. Paths ([Chapter.path], [coverPath]) are full paths
 * inside the zip, already resolved and decoded.
 */
data class EpubBook(
    val title: String,
    val authors: List<String>,
    /** BCP 47 tag from the book (e.g. "en", "es-ES"); null when it doesn't say. */
    val language: String?,
    val coverPath: String?,
    /** The spine: every document in reading order, including non-linear ones. */
    val chapters: List<Chapter>,
    val toc: List<TocEntry>,
) {
    /** Chapters read in order; non-linear ones (notes, pop-ups) are only reached by links. */
    val readingOrder: List<Chapter> get() = chapters.filter { it.linear }
}

/**
 * One chapter: a file of the spine, or a part of one. Books that keep several chapters
 * in a file (common in converted books) are split at the places their table of
 * contents points to: the part from the element with id [startId] up to (not
 * including) the one with id [endId]; null means the file's start or end.
 */
data class Chapter(
    /** Position in reading order (0-based); used to remember where a book was left. */
    val index: Int,
    val path: String,
    /** From the table of contents, when an entry points into this chapter. */
    val title: String?,
    val linear: Boolean,
    val startId: String? = null,
    val endId: String? = null,
)

data class TocEntry(
    val title: String,
    /** Full path inside the zip, without the #fragment. */
    val path: String,
    val fragment: String?,
    /** 0 for top-level entries, 1 for their children, and so on. */
    val level: Int,
)

/** Why a file can't be opened as a book; [message] is shown to the user as is. */
sealed class EpubException(message: String) : Exception(message) {
    class NotEpub(detail: String) : EpubException("This file isn't a readable EPUB book ($detail).")
    class Drm : EpubException("This book is protected with DRM, so it can't be opened. Only DRM-free EPUB books work.")
    class TooLarge(path: String) : EpubException("Part of this book is too large to open ($path).")
}
