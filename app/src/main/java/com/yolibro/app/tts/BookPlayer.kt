package com.yolibro.app.tts

import android.util.Log
import com.yolibro.app.data.AppDatabase
import com.yolibro.app.data.BookFiles
import com.yolibro.app.epub.BookLengths
import com.yolibro.app.epub.BookNavigation
import com.yolibro.app.epub.EpubReader
import com.yolibro.app.kobo.KoboPlaces
import com.yolibro.app.ui.reader.ArticleHtml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Reads books aloud: gives [speaker] one chapter at a time (the same paragraphs the
 * reader numbers on screen), goes on to the next chapter by itself (also with the
 * screen off), and saves the place being read (chapter, paragraph, character) so the
 * book reopens there.
 *
 * The speaker's articleId is the book's id and its contentKey the chapter's spine
 * index, so screens can tell what is being read.
 */
class BookPlayer(
    private val speaker: ArticleSpeaker,
    private val db: AppDatabase,
    private val files: BookFiles,
    private val scope: CoroutineScope,
    /** Leave note markers ("text[1]") out of what is read (Options). */
    private val skipNoteRefs: () -> Boolean = { true },
) {
    private class Open(val bookId: Long, val title: String, val language: String?, val reader: EpubReader, val cover: java.io.File?) {
        val nav = BookNavigation(reader.book)

        /** Paragraph lengths of every chapter, for book-wide progress; null until measured. */
        @Volatile var lengths: BookLengths? = null
    }

    /**
     * The last few books measured (by id, file, and whether note markers are read: a book
     * that took the Kobo's copy keeps its id but is another file), shared with
     * the reader so both count progress alike. Several, so going back and forth between
     * books doesn't measure each again (slow for a long book).
     */
    private val measured = object : LinkedHashMap<List<Any>, BookLengths>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Any>, BookLengths>) =
            size > MEASURED_BOOKS
    }

    /**
     * Paragraph lengths of book [bookId] (open in [reader]), measured once and kept for
     * the last few books asked about. Slow for a big book: call it off the main thread.
     */
    fun lengths(bookId: Long, reader: EpubReader): BookLengths {
        val f = reader.file
        val key = listOf(bookId, f.path, f.length(), f.lastModified(), skipNoteRefs())
        synchronized(measured) { measured[key] }?.let { return it }
        val order = reader.book.readingOrder.map { it.index }.toSet()
        val lengths = BookLengths(
            Array(reader.book.chapters.size) { i ->
                if (i !in order) return@Array IntArray(0)
                try {
                    val c = reader.book.chapters[i]
                    val title = c.title.orEmpty()
                    val r = ArticleHtml.readable(reader.chapterBody(i), title, skipNoteRefs())
                    (listOf(title) + r.paragraphs).map { it.length }.toIntArray()
                } catch (e: Exception) {
                    IntArray(0)
                }
            },
        )
        synchronized(measured) { measured[key] = lengths }
        return lengths
    }

    /** Measures every chapter of [o] once (for whole-book progress and seeking). */
    private fun measure(o: Open) {
        if (o.lengths != null) return
        scope.launch(Dispatchers.Default) {
            o.lengths = lengths(o.bookId, o.reader)
        }
    }

    /**
     * How far reading has got, in characters, [within] the chapter being read, or
     * the whole book once measured); null when no book is being read.
     */
    fun progress(within: ProgressScope): TextProgress? {
        val s = speaker.state.value
        if (!s.isActive) return null
        if (within == ProgressScope.CHAPTER) return TextProgress(s.charsDone, s.charsTotal)
        val o = synchronized(lock) { open }?.takeIf { it.bookId == s.articleId } ?: return null
        val lengths = o.lengths ?: return TextProgress(s.charsDone, s.charsTotal)
        val chapter = s.contentKey?.toIntOrNull() ?: return null
        return TextProgress(lengths.before(chapter) + s.charsDone, lengths.total)
    }

    /** Moves reading to character [chars] [within] the chapter or book (a progress bar was dragged). */
    fun seekTo(within: ProgressScope, chars: Int) {
        val s = speaker.state.value
        if (!s.isActive) return
        val current = s.contentKey?.toIntOrNull() ?: return
        val o = synchronized(lock) { open }?.takeIf { it.bookId == s.articleId }
        val lengths = o?.lengths?.paragraphs
        if (within == ProgressScope.CHAPTER || o == null || lengths == null) {
            speaker.seekToChar(chars)
            return
        }
        // Which chapter holds that character, and where in it.
        var left = chars.coerceAtLeast(0)
        var chapter = current
        for (i in lengths.indices) {
            val len = lengths[i].sum()
            if (len == 0) continue
            chapter = i
            if (left < len) break
            left -= len
        }
        if (chapter == current) {
            speaker.seekToChar(left)
            return
        }
        var paragraph = 0
        for (len in lengths[chapter]) {
            if (left < len) break
            left -= len
            paragraph++
        }
        val id = o.bookId
        val at = paragraph.coerceAtMost(lengths[chapter].lastIndex)
        scope.launch { play(id, chapter, at, if (at == paragraph) left else 0) }
    }

    /** "Stop after X chapters or Y minutes"; turned off when reading stops. */
    val sleepTimer = SleepTimer()

    /** The book being read aloud; only touched under the lock. */
    private var open: Open? = null
    private val lock = Any()

    init {
        speaker.onFinished = ::nextChapter
        // Save the place whenever reading moves to another paragraph, pauses or stops.
        scope.launch {
            speaker.state
                .map { s -> Place(s.articleId, s.contentKey?.toIntOrNull(), s.paragraph, s.paragraphOffset, s.status) }
                .distinctUntilChanged { a, b -> a.sameSpot(b) }
                .collect { save(it) }
        }
        // A timer belongs to one listening session.
        scope.launch {
            speaker.state.map { it.isActive }.distinctUntilChanged().collect { active ->
                if (!active) sleepTimer.cancel()
            }
        }
        // Minutes: when they run out, save the exact place and stop.
        scope.launch {
            sleepTimer.setting.collectLatest { setting ->
                if (setting !is SleepTimer.Setting.Until) return@collectLatest
                delay(sleepTimer.remainingMillis() ?: return@collectLatest)
                if (sleepTimer.takeIfDue()) stopAndSave()
            }
        }
    }

    /** Stops reading, saving the place first (Listen then continues from that sentence). */
    private suspend fun stopAndSave() {
        val s = speaker.state.value
        save(Place(s.articleId, s.contentKey?.toIntOrNull(), s.paragraph, s.paragraphOffset, ArticleSpeaker.Status.PAUSED))
        speaker.stop()
    }

    /** The cover file of book [bookId] if it is the one open for reading and has a cover. */
    fun coverFile(bookId: Long): java.io.File? =
        synchronized(lock) { open }?.takeIf { it.bookId == bookId }?.cover?.takeIf { it.exists() }

    /** The name of the chapter being read, if a book of ours is being read. */
    fun chapterName(): String? {
        val s = speaker.state.value
        val o = synchronized(lock) { open }?.takeIf { it.bookId == s.articleId } ?: return null
        return s.contentKey?.toIntOrNull()?.let { o.nav.title(it) }
    }

    /** Starts reading book [bookId] at chapter [chapter] (spine index), paragraph and character. */
    suspend fun play(bookId: Long, chapter: Int, paragraph: Int, offset: Int) {
        val book = db.books().byId(bookId) ?: return
        val o = withContext(Dispatchers.IO) {
            synchronized(lock) {
                open?.takeIf { it.bookId == bookId } ?: run {
                    open?.reader?.close()
                    Open(bookId, book.title, book.language, EpubReader(files.bookFile(book)), files.coverFile(book)).also { open = it }
                }
            }
        }
        withContext(Dispatchers.Default) { speak(o, chapter, paragraph, offset) }
        measure(o)
    }

    /** Reads [chapter] of [o] from [paragraph]/[offset]; false if it has nothing to read. */
    private fun speak(o: Open, chapter: Int, paragraph: Int, offset: Int): Boolean {
        val c = o.reader.book.chapters.getOrNull(chapter) ?: return false
        val title = c.title.orEmpty()
        val readable = ArticleHtml.readable(o.reader.chapterBody(chapter), title, skipNoteRefs())
        if (title.isBlank() && readable.paragraphs.isEmpty()) return false
        val chapterName = o.nav.title(chapter)
        speaker.play(
            articleId = o.bookId,
            title = title,
            paragraphs = readable.paragraphs,
            language = o.language,
            sourceKey = "book:${o.bookId}",
            contentKey = chapter.toString(),
            subtitle = listOfNotNull(chapterName, "${o.nav.number(chapter)} of ${o.nav.count}").joinToString(" · "),
            startParagraph = paragraph,
            displayTitle = o.title,
            startOffset = offset,
        )
        return true
    }

    /** The chapter ended: read the next one (skipping empty ones), or stop at the end of the book. */
    private fun nextChapter(): Boolean {
        val o = synchronized(lock) { open } ?: return false
        var chapter = speaker.state.value.contentKey?.toIntOrNull() ?: return false
        if (sleepTimer.chapterFinished()) {
            // The timer's last chapter: stop, ready to start the next one next time.
            val next = o.nav.next(chapter)
            if (next != null) {
                runBlocking { db.books().savePosition(o.bookId, next, 0, 0, o.lengths?.fraction(next, 0, 0)) }
                return false
            }
        }
        while (true) {
            chapter = o.nav.next(chapter) ?: break
            try {
                if (speak(o, chapter, 0, 0)) return true
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read chapter $chapter", e)
                return false
            }
        }
        // End of the book.
        val id = o.bookId
        runBlocking { db.books().savePosition(id, lastChapter(o), KoboPlaces.END, 0, 1f) }
        return false
    }

    private fun lastChapter(o: Open) = o.reader.book.readingOrder.lastOrNull()?.index ?: 0

    private data class Place(
        val bookId: Long?,
        val chapter: Int?,
        val paragraph: Int,
        val offset: Int,
        val status: ArticleSpeaker.Status,
    ) {
        /**
         * Close enough not to save again: same paragraph and status, and within the same
         * [SAVE_EVERY_CHARS] (the offset moves every word; this saves every few seconds).
         */
        fun sameSpot(other: Place) = bookId == other.bookId && chapter == other.chapter &&
            paragraph == other.paragraph && status == other.status &&
            offset / SAVE_EVERY_CHARS == other.offset / SAVE_EVERY_CHARS
    }

    private suspend fun save(p: Place) {
        val id = p.bookId ?: return
        val chapter = p.chapter ?: return
        if (p.status == ArticleSpeaker.Status.IDLE) return
        val o = synchronized(lock) { open }?.takeIf { it.bookId == id } ?: return
        // Not measured yet: keep the saved progress rather than a by-chapters guess.
        db.books().savePosition(id, chapter, p.paragraph, p.offset, o.lengths?.fraction(chapter, p.paragraph, p.offset))
    }

    private companion object {
        const val TAG = "BookPlayer"
        const val SAVE_EVERY_CHARS = 120
        const val MEASURED_BOOKS = 6
    }
}
