package com.yolibro.app.ui.reader

import android.app.Application
import android.webkit.WebResourceResponse
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.yolibro.app.YoLibroApp
import com.yolibro.app.epub.BookLengths
import com.yolibro.app.epub.BookNavigation
import com.yolibro.app.epub.BookUrls
import com.yolibro.app.epub.EpubBook
import com.yolibro.app.epub.EpubException
import com.yolibro.app.epub.EpubReader
import com.yolibro.app.epub.TocEntry
import com.yolibro.app.text.Percent
import com.yolibro.app.text.TextSearch
import com.yolibro.app.tts.ArticleSpeaker
import com.yolibro.app.tts.ProgressScope
import com.yolibro.app.tts.SleepTimer
import com.yolibro.app.tts.SpokenTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.URLConnection

/**
 * One open book: keeps its EPUB open while the reader is on screen, builds the page
 * for the chapter shown, and serves the chapter's images to the page.
 */
class BookReaderViewModel(application: Application, saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as YoLibroApp
    val bookId: Long = checkNotNull(saved.get<Long>(ARG_BOOK_ID))

    data class UiState(
        val loading: Boolean = true,
        val error: String? = null,
        val bookTitle: String = "",
        /** Spine index of the chapter shown. */
        val chapter: Int = 0,
        /** Its file inside the book, and where in it the chapter starts (null: the file's start). */
        val chapterPath: String = "",
        val chapterStartId: String? = null,
        val chapterTitle: String? = null,
        val chapterNumber: Int = 0,
        val chapterCount: Int = 0,
        val hasPrevious: Boolean = false,
        val hasNext: Boolean = false,
        /** The page; null while the chapter is being prepared. */
        val html: String? = null,
        /** Address the page is loaded under (the chapter file's), for relative links. */
        val baseUrl: String = "",
        val toc: List<TocEntry> = emptyList(),
        /** The paragraph at the top of the screen (-1 until known), to fold the corner on the bookmarked page. */
        val topParagraph: Int = -1,
        /** The book's one bookmark (chapter, paragraph), and that chapter's name. */
        val bookmark: Pair<Int, Int>? = null,
        val bookmarkTitle: String? = null,
        /** Back returns to the chapter a link or the contents came from (not leaving the book). */
        val canGoBack: Boolean = false,
    ) {
        /** Whether the page shown is the bookmarked one (its top paragraph is the bookmark's). */
        val onBookmarkedPage get() = bookmark != null && bookmark.first == chapter && bookmark.second == topParagraph
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var reader: EpubReader? = null
    private var nav: BookNavigation? = null

    /** Paragraph lengths, for book progress by characters (as listening counts it); null until measured. */
    @Volatile private var lengths: BookLengths? = null

    /** The saved place and its progress, as the library shows it: what the bar shows there until measured. */
    private var savedPlace: Triple<Int, Int, Float>? = null
    private var book: EpubBook? = null
    private var loadJob: Job? = null

    /** Places (chapter, paragraph) left by following a link or a contents entry, most recent last. */
    private val history = ArrayDeque<Pair<Int, Int>>()

    /** Paragraph at the top of the screen in the chapter shown (0 = its title). */
    private var paragraph = 0

    /** Character in [paragraph] where listening last stopped (0 when the place came from scrolling). */
    private var charOffset = 0

    /** Reading aloud (shared by the whole app): what's being read, how fast, in which voice. */
    val speech: StateFlow<ArticleSpeaker.State> = app.speaker.state
    val rate: StateFlow<Float> = app.speaker.rate

    /** Whether the speaker is reading this book (any chapter). */
    private fun readingThisBook(s: ArticleSpeaker.State = app.speaker.state.value) = s.isActive && s.articleId == bookId

    /** Numbered paragraphs in the chapter shown, title included. */
    private var paragraphCount = 0

    /** False from a chapter change until its page is ready: reports until then are about the old page. */
    private var pageReady = false

    init {
        viewModelScope.launch {
            val row = app.database.books().byId(bookId)
            if (row == null) {
                _state.update { it.copy(loading = false, error = "This book is no longer in the library.") }
                return@launch
            }
            coverFile = app.bookFiles.coverFile(row)?.takeIf { it.exists() }
            try {
                val opened = withContext(Dispatchers.IO) { EpubReader(app.bookFiles.bookFile(row)) }
                reader = opened
                book = opened.book
                nav = BookNavigation(opened.book)
                _state.update {
                    it.copy(bookTitle = row.title, chapterCount = nav!!.count, toc = opened.book.toc)
                }
                app.database.books().markOpened(bookId, System.currentTimeMillis())
                val saved = row.chapterIndex.takeIf { it in opened.book.chapters.indices }
                charOffset = row.charOffset
                if (saved != null) savedPlace = Triple(saved, row.paragraph, row.progress)
                setBookmarkState(row.bookmarkChapter?.let { c -> row.bookmarkParagraph?.let { c to it } })
                if (saved != null) show(saved, paragraph = row.paragraph, keepOffset = true) else show(nav!!.first)
                followSpeech()
                lengths = withContext(Dispatchers.Default) { app.bookPlayer.lengths(bookId, opened) }
                // The place saved on opening had no progress yet: save it measured.
                if (pageReady && !readingThisBook()) savePosition()
            } catch (e: EpubException) {
                _state.update { it.copy(loading = false, error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = "This book couldn't be opened (${e.message}).") }
            }
        }
    }

    fun next() = state.value.chapter.let { nav?.next(it) }?.let { show(it) }

    fun previous() = state.value.chapter.let { nav?.previous(it) }?.let { show(it) }

    /** A contents entry or a link inside the book; Back then returns here. */
    fun goTo(path: String, fragment: String?) {
        val index = reader?.chapterFor(path, fragment) ?: return
        if (index != state.value.chapter) {
            history.addLast(state.value.chapter to paragraph)
            if (history.size > MAX_HISTORY) history.removeFirst()
        }
        show(index, fragment)
    }

    fun back() {
        val (index, at) = history.removeLastOrNull() ?: return
        show(index, paragraph = at)
    }

    /**
     * While this book is read aloud: the page turns to each chapter the speaker reaches,
     * and the place to continue from is the speaker's (it also saves it).
     */
    private fun followSpeech() {
        viewModelScope.launch {
            // Word by word while the screen is on; nothing while it's off (no page is built
            // for chapters nobody sees): [setVisible] catches up on return.
            app.speaker.state.collect { s -> if (visible) sync(s) }
        }
    }

    /** Whether the reader is on screen (started); set by the screen. */
    private var visible = true

    fun setVisible(on: Boolean) {
        visible = on
        if (on) sync(app.speaker.state.value)
    }

    private fun sync(s: ArticleSpeaker.State) {
        val reading = readingThisBook(s)
        if (wasReading && !reading) takeSavedPlace()
        wasReading = reading
        if (!reading) return
        val chapter = s.contentKey?.toIntOrNull() ?: return
        if (chapter != state.value.chapter && chapter != speakerChapter) {
            speakerChapter = chapter
            show(chapter, paragraph = s.paragraph, keepOffset = true)
        }
        speakerChapter = chapter
        if (chapter == state.value.chapter) {
            paragraph = s.paragraph
            charOffset = s.paragraphOffset
        }
    }

    /** The chapter the speaker was last seen in (to turn the page only when it moves on). */
    private var speakerChapter: Int? = null

    private var wasReading = false

    /**
     * The paragraph at the top of the screen when listening stopped: the place saved by
     * listening wins until the reader actually scrolls away from there.
     */
    private var topWhenListening: Int? = null

    /**
     * Listening stopped (by hand, or the sleep timer): continue from the place it saved,
     * turning to the next chapter if the timer stopped at a chapter's end.
     */
    private fun takeSavedPlace() {
        viewModelScope.launch {
            val row = app.database.books().byId(bookId) ?: return@launch
            // Same chapter: the place followed while listening is already here (and newer).
            if (row.chapterIndex == state.value.chapter) return@launch
            topWhenListening = null
            charOffset = row.charOffset
            show(row.chapterIndex, paragraph = row.paragraph, keepOffset = true)
        }
    }

    /** Play/pause: starts reading this book from the place shown, or pauses/resumes it. */
    fun playPause() {
        val s = app.speaker.state.value
        when {
            readingThisBook(s) && s.status == ArticleSpeaker.Status.SPEAKING -> app.speaker.pause()
            readingThisBook(s) && s.status == ArticleSpeaker.Status.PAUSED -> app.speaker.resume()
            readingThisBook(s) -> Unit // starting
            else -> listen()
        }
    }

    /**
     * A tap on paragraph [index] of the chapter shown: reads aloud from there, jumping
     * to it if this chapter is already being read.
     */
    fun readFromParagraph(index: Int) {
        val s = app.speaker.state.value
        val sameChapter = readingThisBook(s) && s.contentKey == state.value.chapter.toString()
        if (sameChapter && app.speaker.readFromParagraph(index)) return
        paragraph = index
        charOffset = 0
        listen()
    }

    /** Reads aloud from the paragraph at the top of the screen (from the exact word, if listening stopped there). */
    private fun listen() {
        val chapter = state.value.chapter
        val at = paragraph
        val offset = charOffset
        speakerChapter = chapter
        app.appScope.launch {
            try {
                app.bookPlayer.play(bookId, chapter, at, offset)
            } catch (e: Exception) {
                _state.update { it.copy(error = "This book can't be read aloud (${e.message}).") }
            }
        }
    }

    /** The sleep timer ("stop after X chapters or Y minutes") while listening. */
    val sleepTimer: StateFlow<SleepTimer.Setting?> = app.bookPlayer.sleepTimer.setting

    fun sleepTimerRemaining(): Long? = app.bookPlayer.sleepTimer.remainingMillis()
    fun stopAfterChapters(count: Int) = app.bookPlayer.sleepTimer.stopAfterChapters(count)
    fun stopAfterMinutes(minutes: Int) = app.bookPlayer.sleepTimer.stopAfterMinutes(minutes)
    fun cancelSleepTimer() = app.bookPlayer.sleepTimer.cancel()

    /** What the progress bar measures (Options): the chapter or the whole book. */
    val progressScope: StateFlow<ProgressScope> = app.settings.progressScope

    /** Whether to show the cover instead of the page while listening (Options). */
    val coverWhileListening: StateFlow<Boolean> = app.settings.coverWhileListening

    /** The book's cover file, or null when it has none (known once the book is loaded). */
    var coverFile: java.io.File? = null
        private set

    /** Whether to show the whole book's bar at the very bottom too (Options). */
    val bookBar: StateFlow<Boolean> = app.settings.bookBar

    /** The progress bar: fraction and label, from listening if this book is being read, else from scrolling. */
    fun progressBar(scope: ProgressScope, speech: ArticleSpeaker.State, rate: Float): Pair<Float, String> {
        if (readingThisBook(speech)) {
            val p = app.bookPlayer.progress(scope)
            if (p != null && p.total > 0) {
                val left = SpokenTime.millis(p.total - p.done, rate)
                return p.fraction to "${Percent.label(p.fraction)} · ${SpokenTime.leftLabel(left)}"
            }
        }
        val s = state.value
        val n = nav ?: return 0f to ""
        val top = s.topParagraph.coerceAtLeast(0)
        val f = when (scope) {
            ProgressScope.CHAPTER -> if (paragraphCount <= 0) 0f else (top.toFloat() / paragraphCount).coerceIn(0f, 1f)
            // The saved place keeps its offset into the paragraph, so the bar matches the library.
            ProgressScope.BOOK -> bookProgress(n, s.chapter, top, if (top == paragraph) charOffset else 0)
        }
        return f to Percent.label(f)
    }

    /** The progress bar was tapped or dragged to [fraction] while listening. */
    fun seekTo(scope: ProgressScope, fraction: Float) {
        val p = app.bookPlayer.progress(scope) ?: return
        app.bookPlayer.seekTo(scope, (p.total * fraction).toInt())
    }

    fun stopReading() = app.speaker.stop()
    fun previousSentence() = app.speaker.previousSentence()
    fun nextSentence() = app.speaker.nextSentence()
    fun previousParagraph() = app.speaker.previousParagraph()
    fun nextParagraph() = app.speaker.nextParagraph()
    fun faster() = app.speaker.faster()
    fun slower() = app.speaker.slower()
    fun setLanguage(lang: String) = app.speaker.setLanguage(lang)
    fun readingLanguages() = app.speaker.readingLanguages()
    fun clearSpeechError() = app.speaker.clearError()

    private fun setBookmarkState(mark: Pair<Int, Int>?) {
        _state.update { it.copy(bookmark = mark, bookmarkTitle = mark?.let { (c, _) -> nav?.title(c) }) }
    }

    /**
     * The folded corner: bookmarks the page shown (replacing the book's bookmark), or,
     * on the bookmarked page, removes it. Returns the bookmark removed, for Undo.
     */
    fun toggleBookmark(): Pair<Int, Int>? {
        val s = state.value
        if (s.topParagraph < 0 || !pageReady) return null
        val removed = if (s.onBookmarkedPage) s.bookmark else null
        val mark = if (removed != null) null else s.chapter to s.topParagraph
        setBookmarkState(mark)
        app.appScope.launch { app.database.books().setBookmark(bookId, mark?.first, mark?.second) }
        return removed
    }

    /** Removes the book's bookmark, from any page. Returns it, for Undo. */
    fun removeBookmark(): Pair<Int, Int>? {
        val removed = state.value.bookmark ?: return null
        setBookmarkState(null)
        app.appScope.launch { app.database.books().setBookmark(bookId, null, null) }
        return removed
    }

    /** Puts back a bookmark removed by [toggleBookmark] or [removeBookmark]. */
    fun restoreBookmark(mark: Pair<Int, Int>) {
        setBookmarkState(mark)
        app.appScope.launch { app.database.books().setBookmark(bookId, mark.first, mark.second) }
    }

    /** Opens the bookmarked page; Back returns here. */
    fun goToBookmark() {
        val (chapter, at) = state.value.bookmark ?: return
        if (chapter != state.value.chapter || at != paragraph) {
            history.addLast(state.value.chapter to paragraph)
            if (history.size > MAX_HISTORY) history.removeFirst()
        }
        show(chapter, paragraph = at)
        _state.update { it.copy(topParagraph = at) }
    }

    /** A search result: where, the chapter's name, and the words around the match. */
    data class SearchHit(val chapter: Int, val chapterTitle: String?, val paragraph: Int, val snippet: String)

    private val _searchHits = MutableStateFlow<List<SearchHit>?>(null)

    /** Results of the last [search]; null while searching or before any. */
    val searchHits: StateFlow<List<SearchHit>?> = _searchHits.asStateFlow()

    /** Each chapter's paragraphs (title first), as numbered on the page, kept for repeated searches. */
    private val chapterText = HashMap<Int, List<String>>()
    private var searchJob: Job? = null

    /** Searches the whole book for [query] (all words, case and accents ignored). */
    fun search(query: String) {
        searchJob?.cancel()
        val r = reader ?: return
        val b = book ?: return
        if (query.trim().length < 2) {
            _searchHits.value = emptyList()
            return
        }
        _searchHits.value = null
        searchJob = viewModelScope.launch {
            val hits = withContext(Dispatchers.Default) {
                // The words together first ("En Sevilla"); only if that finds nothing, all of them anywhere.
                searchBook(r, b, query, TextSearch.Mode.PHRASE).ifEmpty { searchBook(r, b, query, TextSearch.Mode.ALL_WORDS) }
            }
            _searchHits.value = hits
        }
    }

    private fun searchBook(r: EpubReader, b: EpubBook, query: String, mode: TextSearch.Mode): List<SearchHit> {
        val out = mutableListOf<SearchHit>()
        for (c in b.readingOrder) {
            val text = chapterText.getOrPut(c.index) {
                val title = c.title.orEmpty()
                val readable = try {
                    ArticleHtml.readable(r.chapterBody(c.index), title, skipNoteRefs = !app.settings.readNoteRefs.value)
                } catch (e: Exception) {
                    null
                }
                listOf(title) + readable?.paragraphs.orEmpty()
            }
            for (h in TextSearch.find(text, query, mode = mode)) {
                out += SearchHit(c.index, nav?.title(c.index), h.paragraph, h.snippet)
                if (out.size >= MAX_SEARCH_HITS) return out
            }
        }
        return out
    }

    /** Opens a search result: its paragraph at the top of the page; Back returns here. */
    fun openHit(hit: SearchHit) {
        if (hit.chapter != state.value.chapter || hit.paragraph != paragraph) {
            history.addLast(state.value.chapter to paragraph)
            if (history.size > MAX_HISTORY) history.removeFirst()
        }
        show(hit.chapter, paragraph = hit.paragraph)
    }

    /** The paragraph now at the top of the screen ([ArticleHtml.AT_END]: scrolled to the end). */
    fun onTopParagraph(top: Int) {
        if (!pageReady) return
        val shown = if (top >= ArticleHtml.AT_END) paragraphCount else top
        if (shown != state.value.topParagraph) _state.update { it.copy(topParagraph = shown) }
        // While listening, the place is the speaker's (the page follows it on its own).
        if (readingThisBook()) {
            topWhenListening = top
            return
        }
        topWhenListening?.let { if (top == it) return else topWhenListening = null }
        val at = if (top >= ArticleHtml.AT_END) paragraphCount else top
        if (at == paragraph) return
        paragraph = at
        charOffset = 0
        savePosition()
    }

    /** Saves where reading is, in the app's scope so it finishes even as the reader closes. */
    private fun savePosition() {
        val n = nav ?: return
        val chapter = state.value.chapter
        val at = paragraph
        val offset = charOffset
        // Not measured yet: keep the saved progress rather than a by-chapters guess.
        val progress = lengths?.fraction(chapter, at, offset)
        app.appScope.launch {
            app.database.books().savePosition(bookId, chapter, at, offset, progress)
        }
    }

    /** How far through the book a place is: by characters once measured, else the saved figure or by chapters. */
    private fun bookProgress(n: BookNavigation, chapter: Int, paragraph: Int, offset: Int): Float {
        lengths?.let { return it.fraction(chapter, paragraph, offset) }
        // Still measuring: at the saved place, the library's figure, not a by-chapters guess.
        savedPlace?.let { (c, p, progress) -> if (c == chapter && p == paragraph) return progress }
        return n.progress(chapter, paragraph, paragraphCount)
    }

    /**
     * Shows chapter [index] (a spine position), scrolled to [fragment] if given, or else
     * with [paragraph] at the top.
     */
    fun show(index: Int, fragment: String? = null, paragraph: Int = 0, keepOffset: Boolean = false) {
        val r = reader ?: return
        val b = book ?: return
        val n = nav ?: return
        val chapter = b.chapters.getOrNull(index) ?: return
        loadJob?.cancel()
        pageReady = false
        this.paragraph = paragraph
        // Where the page will open (a #fragment: unknown until the page says).
        _state.update { it.copy(topParagraph = if (fragment == null) paragraph else -1) }
        if (!keepOffset) charOffset = 0
        _state.update {
            it.copy(
                loading = true,
                chapter = index,
                chapterPath = chapter.path,
                chapterStartId = chapter.startId,
                chapterTitle = n.title(index),
                chapterNumber = n.number(index),
                hasPrevious = n.previous(index) != null,
                hasNext = n.next(index) != null,
                canGoBack = history.isNotEmpty(),
            )
        }
        loadJob = viewModelScope.launch {
            val (html, count) = withContext(Dispatchers.Default) {
                val body = withContext(Dispatchers.IO) { r.chapterBody(index) }
                val title = chapter.title.orEmpty()
                // Same paragraphs as read aloud ([BookPlayer]), so numbering matches.
                val readable = ArticleHtml.readable(body, title, skipNoteRefs = !app.settings.readNoteRefs.value)
                val meta = listOf(b.title, "${n.number(index)} of ${n.count}")
                ArticleHtml.build(title, meta, readable, b.language, scrollTo = fragment, paragraph = paragraph) to
                    readable.paragraphs.size + 1
            }
            paragraphCount = count
            pageReady = true
            if (!readingThisBook()) savePosition()
            _state.update { it.copy(loading = false, html = html, baseUrl = BookUrls.of(chapter.path)) }
        }
    }

    /**
     * The page's requests: files of the book are served from the EPUB; anything else
     * (web fonts, trackers, remote images) is refused, so reading never goes online.
     */
    fun resource(url: String): WebResourceResponse {
        val target = BookUrls.target(url)
        val bytes = target?.let { t -> try { reader?.resource(t.path) } catch (e: Exception) { null } }
            ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        val type = URLConnection.guessContentTypeFromName(target.path) ?: when (target.path.substringAfterLast('.').lowercase()) {
            "svg" -> "image/svg+xml"
            "webp" -> "image/webp"
            "css" -> "text/css"
            else -> "application/octet-stream"
        }
        return WebResourceResponse(type, null, ByteArrayInputStream(bytes))
    }

    override fun onCleared() {
        reader?.close()
    }

    companion object {
        const val ARG_BOOK_ID = "bookId"
        private const val MAX_HISTORY = 50
        private const val MAX_SEARCH_HITS = 300
    }
}
