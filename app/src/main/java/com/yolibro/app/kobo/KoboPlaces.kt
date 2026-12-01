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
     * Where [kobo] says reading stopped, in [file] (the same book): the chapter from the
     * file Kobo names, and in it the paragraph holding Kobo's marker (kepubs: exact), or
     * else as far into the chapter as Kobo says. Null when Kobo has no place or it isn't in
     * this file. Paragraphs are numbered as the reader numbers them ([skipNoteRefs] as set).
     */
    fun toYolibro(file: File, kobo: KoboBook, skipNoteRefs: Boolean): Place? {
        val place = KoboPlace.parse(kobo.bookmark) ?: return null
        return EpubReader(file).use { r ->
            val chapter = r.chapterFor(place.file, place.spanId) ?: return@use null
            val title = r.book.chapters[chapter].title.orEmpty()
            val readable = ArticleHtml.readable(r.chapterBody(chapter), title, skipNoteRefs)
            val count = readable.paragraphs.size
            val paragraph = place.spanId?.let { paragraphOf(readable.html, it) }
                ?: kobo.chapterProgress?.takeIf { count > 0 }?.let { (1 + (it * count).toInt()).coerceIn(1, count) }
                ?: 0
            Place(chapter, paragraph)
        }
    }

    /** Where to write a place into Kobo's database: its bookmark ("file#kobo.P.S" or the file) and how far into that file. */
    data class KoboWrite(val bookmark: String, val chapterProgress: Double)

    /**
     * yolibro's place (chapter, paragraph) in [file] as Kobo records it: the chapter's file
     * and the first Kobo marker in that paragraph (a kepub: exact), or else just the file
     * and how far into it. Null if the chapter isn't in the book.
     */
    fun toKobo(file: File, chapter: Int, paragraph: Int, skipNoteRefs: Boolean): KoboWrite? =
        EpubReader(file).use { r ->
            val c = r.book.chapters.getOrNull(chapter) ?: return@use null
            val readable = ArticleHtml.readable(r.chapterBody(chapter), c.title.orEmpty(), skipNoteRefs)
            val count = readable.paragraphs.size
            val progress = if (count == 0) 0.0 else ((paragraph - 1).coerceAtLeast(0).toDouble() / count).coerceIn(0.0, 1.0)
            val marker = firstMarker(readable.html, paragraph)
            KoboWrite(if (marker != null) "${c.path}#$marker" else c.path, progress)
        }

    /** A place for people: the chapter's name (or "Part N") and the first words of the paragraph. */
    data class Spot(val chapter: String, val words: String)

    fun describe(file: File, chapter: Int, paragraph: Int, skipNoteRefs: Boolean): Spot? =
        EpubReader(file).use { r ->
            val c = r.book.chapters.getOrNull(chapter) ?: return@use null
            val readable = ArticleHtml.readable(r.chapterBody(chapter), c.title.orEmpty(), skipNoteRefs)
            val name = c.title?.takeIf { it.isNotBlank() }
                ?: "Part ${r.book.readingOrder.indexOfFirst { it.index == chapter }.coerceAtLeast(0) + 1}"
            val text = readable.paragraphs.getOrNull(paragraph - 1) ?: readable.paragraphs.firstOrNull().orEmpty()
            Spot(name, words(text, WORDS))
        }

    private const val WORDS = 8

    /** The first [n] words of [text], with "…" if there are more. */
    internal fun words(text: String, n: Int): String {
        val all = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return all.take(n).joinToString(" ") + if (all.size > n) "…" else ""
    }

    /** The first Kobo marker inside paragraph [paragraph] of the reader's [html]; null if it has none. */
    internal fun firstMarker(html: String, paragraph: Int): String? {
        val wanted = paragraph.toString()
        val block = Jsoup.parseBodyFragment(html).getElementsByAttribute(Html.PARAGRAPH_ATTR)
            .firstOrNull { wanted in it.attr(Html.PARAGRAPH_ATTR).split(' ') } ?: return null
        return block.select("span.koboSpan[id]").firstOrNull()?.id()
    }

    /** The paragraph number of the element with [id] in the reader's [html] (its nearest numbered block). */
    internal fun paragraphOf(html: String, id: String): Int? {
        var el = Jsoup.parseBodyFragment(html).getElementById(id) ?: return null
        while (!el.hasAttr(Html.PARAGRAPH_ATTR)) el = el.parent() ?: return null
        return el.attr(Html.PARAGRAPH_ATTR).split(' ').firstOrNull()?.toIntOrNull()
    }
}
