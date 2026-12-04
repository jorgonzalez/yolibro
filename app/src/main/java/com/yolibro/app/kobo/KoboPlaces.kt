package com.yolibro.app.kobo

import com.yolibro.app.epub.EpubReader
import com.yolibro.app.text.Html
import com.yolibro.app.ui.reader.ArticleHtml
import org.jsoup.Jsoup
import java.io.File

/** A Kobo place turned into yolibro's: chapter (spine index) and paragraph, numbered as the reader does. */
object KoboPlaces {
    data class Place(val chapter: Int, val paragraph: Int)

    /**
     * The paragraph that stands for "the end of the chapter", past its last one: what the
     * player saves when a book is listened to the end, and where a book finished on the Kobo goes.
     */
    const val END = Int.MAX_VALUE / 2

    /**
     * The chapters yolibro made from one file of the book (a file can hold several: Kobo
     * counts places in files, yolibro in chapters), in order, with their paragraphs.
     */
    private class Part(val chapter: Int, val readable: Html.Readable) {
        /** Each paragraph's length (+1 for the break), to measure how far into the file a place is. */
        val lengths = readable.paragraphs.map { it.length + 1 }
        val total = lengths.sum()
    }

    private fun parts(r: EpubReader, path: String, skipNoteRefs: Boolean): List<Part> =
        r.book.chapters.filter { it.path == path }.map { c ->
            Part(c.index, ArticleHtml.readable(r.chapterBody(c.index), c.title.orEmpty(), skipNoteRefs))
        }

    /**
     * Where [kobo] says reading stopped, in [file] (the same book): the paragraph holding
     * Kobo's marker (kepubs: exact); without one, as far through the file Kobo names as
     * Kobo says (its progress counts the whole file, which may hold several chapters).
     * A book finished on the Kobo is at the end of its last chapter ([END]), whatever its
     * bookmark says (the Kobo often clears it on finishing).
     * Null when Kobo has no place or the file isn't in this book. Paragraphs are numbered
     * as the reader numbers them ([skipNoteRefs] as set).
     */
    fun toYolibro(file: File, kobo: KoboBook, skipNoteRefs: Boolean): Place? {
        if (kobo.finished) {
            return EpubReader(file).use { r -> r.book.readingOrder.lastOrNull()?.let { Place(it.index, END) } }
        }
        val place = KoboPlace.parse(kobo.bookmark) ?: return null
        return EpubReader(file).use { r ->
            val parts = parts(r, place.file, skipNoteRefs)
            if (parts.isEmpty()) return@use null
            place.spanId?.let { id ->
                val chapter = r.chapterFor(place.file, id)
                val part = parts.firstOrNull { it.chapter == chapter }
                part?.let { paragraphOf(it.readable.html, id) }?.let { return@use Place(part.chapter, it) }
            }
            atFraction(parts, kobo.chapterProgress ?: 0.0)
        }
    }

    /** The paragraph [fraction] of the way through the file made of [parts]. */
    private fun atFraction(parts: List<Part>, fraction: Double): Place {
        val all = parts.sumOf { it.total }
        if (all == 0) return Place(parts.first().chapter, 0)
        var left = (fraction.coerceIn(0.0, 1.0) * all).toLong()
        for (part in parts) {
            if (left < part.total) {
                for ((i, n) in part.lengths.withIndex()) {
                    if (left < n) return Place(part.chapter, i + 1)
                    left -= n
                }
            }
            left -= part.total
        }
        val last = parts.last()
        return Place(last.chapter, last.lengths.size.coerceAtLeast(0))
    }

    /** Where to write a place into Kobo's database: its bookmark ("file#kobo.P.S" or the file) and how far into that file. */
    data class KoboWrite(val bookmark: String, val chapterProgress: Double)

    /**
     * yolibro's place (chapter, paragraph) in [file] as Kobo records it: the chapter's file
     * and a Kobo marker (a kepub): the first in that paragraph, or the next one after it
     * (the top of a chapter is its first sentence), never just the file, which Kobo reads
     * as the file's start and so the first chapter in it. Also how far through that whole
     * file the place is. Without markers (a plain EPUB), the file and that fraction. Null
     * if the chapter isn't in the book.
     */
    fun toKobo(file: File, chapter: Int, paragraph: Int, skipNoteRefs: Boolean): KoboWrite? =
        EpubReader(file).use { r ->
            val c = r.book.chapters.getOrNull(chapter) ?: return@use null
            val parts = parts(r, c.path, skipNoteRefs)
            val part = parts.firstOrNull { it.chapter == chapter } ?: return@use null
            val all = parts.sumOf { it.total }
            val before = parts.takeWhile { it !== part }.sumOf { it.total } +
                part.lengths.take((paragraph - 1).coerceAtLeast(0)).sum()
            val progress = if (all == 0) 0.0 else (before.toDouble() / all).coerceIn(0.0, 1.0)
            val marker = markerFrom(part.readable.html, paragraph)
            KoboWrite(if (marker != null) "${c.path}#$marker" else c.path, progress)
        }

    /**
     * A place for people: the chapter's name (or "Part N") and the first words of the
     * paragraph; no words at the end of the chapter ([END]).
     */
    data class Spot(val chapter: String, val words: String)

    fun describe(file: File, chapter: Int, paragraph: Int, skipNoteRefs: Boolean): Spot? =
        EpubReader(file).use { r ->
            val c = r.book.chapters.getOrNull(chapter) ?: return@use null
            val readable = ArticleHtml.readable(r.chapterBody(chapter), c.title.orEmpty(), skipNoteRefs)
            val name = c.title?.takeIf { it.isNotBlank() }
                ?: "Part ${r.book.readingOrder.indexOfFirst { it.index == chapter }.coerceAtLeast(0) + 1}"
            if (paragraph > readable.paragraphs.size) return@use Spot(name, "")
            val text = readable.paragraphs.getOrNull(paragraph - 1) ?: readable.paragraphs.firstOrNull().orEmpty()
            Spot(name, words(text, WORDS))
        }

    private const val WORDS = 8

    /** The first [n] words of [text], with "…" if there are more. */
    internal fun words(text: String, n: Int): String {
        val all = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return all.take(n).joinToString(" ") + if (all.size > n) "…" else ""
    }

    /**
     * The first Kobo marker in paragraph [paragraph] of the reader's [html], or else in the
     * first paragraph after it that has one; for paragraph 0 or 1 (the top), the first in
     * the chapter. Null if there's none from there on.
     */
    internal fun markerFrom(html: String, paragraph: Int): String? {
        val doc = Jsoup.parseBodyFragment(html)
        if (paragraph <= 1) return doc.select("span.koboSpan[id]").firstOrNull()?.id()
        for (block in doc.getElementsByAttribute(Html.PARAGRAPH_ATTR)) {
            val numbers = block.attr(Html.PARAGRAPH_ATTR).split(' ').mapNotNull { it.toIntOrNull() }
            if (numbers.none { it >= paragraph }) continue
            block.select("span.koboSpan[id]").firstOrNull()?.let { return it.id() }
        }
        return null
    }

    /** The paragraph number of the element with [id] in the reader's [html] (its nearest numbered block). */
    internal fun paragraphOf(html: String, id: String): Int? {
        var el = Jsoup.parseBodyFragment(html).getElementById(id) ?: return null
        while (!el.hasAttr(Html.PARAGRAPH_ATTR)) el = el.parent() ?: return null
        return el.attr(Html.PARAGRAPH_ATTR).split(' ').firstOrNull()?.toIntOrNull()
    }
}
