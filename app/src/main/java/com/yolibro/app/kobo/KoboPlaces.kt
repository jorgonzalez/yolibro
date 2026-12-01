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

    /** The paragraph number of the element with [id] in the reader's [html] (its nearest numbered block). */
    internal fun paragraphOf(html: String, id: String): Int? {
        var el = Jsoup.parseBodyFragment(html).getElementById(id) ?: return null
        while (!el.hasAttr(Html.PARAGRAPH_ATTR)) el = el.parent() ?: return null
        return el.attr(Html.PARAGRAPH_ATTR).split(' ').firstOrNull()?.toIntOrNull()
    }
}
