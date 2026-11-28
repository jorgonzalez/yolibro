package com.yolibro.app.epub

import java.net.URI
import java.net.URLEncoder

/** Moving through a book: chapter order, and links between its files. */
class BookNavigation(private val book: EpubBook) {
    private val order = book.readingOrder
    private val byPath = book.chapters.associateBy { it.path }

    /** First chapter to show in a new book. */
    val first: Int get() = order.firstOrNull()?.index ?: 0

    /** The linear chapter after spine index [index] (also from a non-linear one); null at the end. */
    fun next(index: Int): Int? = order.firstOrNull { it.index > index }?.index

    fun previous(index: Int): Int? = order.lastOrNull { it.index < index }?.index

    /** 1-based place of [index] among the chapters read in order (a non-linear one counts as the one before it). */
    fun number(index: Int): Int = order.count { it.index <= index }.coerceAtLeast(1)

    val count: Int get() = order.size

    /**
     * How far through the book (0..1) paragraph [paragraph] of chapter [index] is, the
     * chapter having [paragraphs] paragraphs (numbered from 0); [paragraph] >= [paragraphs]
     * means the end of the chapter. Each chapter read in order counts the same.
     */
    fun progress(index: Int, paragraph: Int, paragraphs: Int): Float {
        if (count == 0) return 0f
        val within = if (paragraphs <= 0) 0f else (paragraph.toFloat() / paragraphs).coerceIn(0f, 1f)
        return ((number(index) - 1 + within) / count).coerceIn(0f, 1f)
    }

    /** Spine index of the chapter in file [path]; null if the book has no such chapter. */
    fun indexOf(path: String): Int? = byPath[path]?.index

    /**
     * The chapter's title: its own, or else the last contents entry before it (a chapter
     * split over several files keeps its name); null when the book has no contents.
     */
    fun title(index: Int): String? {
        book.chapters.getOrNull(index)?.title?.let { return it }
        return book.chapters.take(index).lastOrNull { it.title != null }?.title
    }
}

/**
 * The made-up web address book pages are loaded under, so relative links and images
 * resolve to files in the book. It is never fetched: requests to it are answered from
 * the EPUB, and all others are refused.
 */
object BookUrls {
    const val HOST = "book.yolibro.invalid"
    private const val ORIGIN = "https://$HOST/"

    /** Address of the file at [path] inside the book. */
    fun of(path: String): String =
        ORIGIN + path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** A link inside the book: file path and #fragment. */
    data class Target(val path: String, val fragment: String?)

    /** The book file a URL points to, or null when it's outside the book. */
    fun target(url: String): Target? {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return null
        }
        if (uri.host != HOST) return null
        val path = EpubPaths.normalize(uri.path.orEmpty())
        return Target(path, uri.fragment?.ifEmpty { null })
    }
}
