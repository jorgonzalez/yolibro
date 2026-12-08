package com.yolibro.app.ui.kobo

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yolibro.app.YoLibroApp
import com.yolibro.app.data.Book
import com.yolibro.app.data.Library
import com.yolibro.app.epub.EpubReader
import com.yolibro.app.kobo.Kepub
import com.yolibro.app.kobo.KoboBook
import com.yolibro.app.kobo.KoboDevice
import com.yolibro.app.kobo.KoboPaths
import com.yolibro.app.kobo.KoboPlaces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The Kobo screen: reaching the Kobo, its books, and adding the chosen ones to yolibro. */
class KoboViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YoLibroApp
    private val kobo = app.kobo

    sealed interface Status {
        /** The Kobo's folder was never allowed. */
        data object NoFolder : Status

        /** Allowed before, but not plugged in (or "Connect" not tapped on it). */
        data object NotPlugged : Status

        data object Reading : Status

        data class Ready(val books: List<KoboBook>) : Status

        /** Plugged in, but its database couldn't be read. */
        data object Unreadable : Status
    }

    /**
     * A Kobo book with what yolibro has of it: the same file ([linked]), and/or an earlier
     * copy with its title ([otherCopy], not linked), which adding or merging makes use the
     * Kobo's file.
     */
    data class Row(val kobo: KoboBook, val linked: Book?, val otherCopy: Book?)

    private val _status = MutableStateFlow<Status>(Status.Reading)
    val status: StateFlow<Status> = _status.asStateFlow()

    val rows: StateFlow<List<Row>> = combine(_status, app.library.books) { s, books ->
        if (s !is Status.Ready) return@combine emptyList()
        val byPath = books.filter { it.koboPath != null }.associateBy { it.koboPath }
        s.books.map { k ->
            val linked = byPath[k.path]
            Row(
                kobo = k,
                linked = linked,
                otherCopy = books.firstOrNull {
                    it.id != linked?.id && it.koboPath == null && KoboPaths.sameTitle(it.title, k.title)
                },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Which way to sync a book whose place differs. */
    enum class Direction { TO_YOLIBRO, TO_KOBO, LEAVE }

    /**
     * A linked book whose place isn't the same on both sides: each side's place for
     * people ([koboSpot], [yolibroSpot]) and when it was reached, Kobo's place in yolibro's
     * terms ([koboPlace], null if the Kobo hasn't opened it), and the suggested direction
     * ([suggest]: towards the side further into the book).
     */
    data class Difference(
        val book: Book,
        val kobo: KoboBook,
        val koboPlace: KoboPlaces.Place?,
        val koboSpot: KoboPlaces.Spot?,
        val yolibroSpot: KoboPlaces.Spot?,
        val koboAt: Long?,
        val yolibroAt: Long?,
        val suggested: Direction,
    )

    private val _differences = MutableStateFlow<List<Difference>>(emptyList())
    val differences: StateFlow<List<Difference>> = _differences.asStateFlow()

    private val _choices = MutableStateFlow<Map<Long, Direction>>(emptyMap())
    /** What the user chose per book (else the suggestion). */
    val choices: StateFlow<Map<Long, Direction>> = _choices.asStateFlow()

    fun choose(bookId: Long, direction: Direction) = _choices.update { it + (bookId to direction) }

    /** Whether yolibro may write places into the Kobo's database (Options). */
    val writeToKobo: StateFlow<Boolean> = app.settings.koboWrite

    /**
     * Books linked to a path the Kobo doesn't list exactly (a sent book whose name the
     * Kobo stores differently) are linked again to the Kobo's own path for it.
     */
    private suspend fun relink(koboBooks: List<KoboBook>) = withContext(Dispatchers.IO) {
        val dao = app.database.books()
        val books = dao.allNow()
        val taken = books.mapNotNull { it.koboPath }.toSet()
        val paths = koboBooks.map { it.path }.toSet()
        for (book in books) {
            val sent = book.koboPath ?: continue
            if (sent in paths) continue
            val k = KoboPaths.arrived(sent, book.title, koboBooks) ?: continue
            if (k.path !in taken) dao.linkKobo(book.id, k.path)
        }
    }

    /** Compares the places of the linked books (after reading the Kobo, and after syncing). */
    private suspend fun compare(koboBooks: List<KoboBook>) {
        val skip = !app.settings.readNoteRefs.value
        val found = withContext(Dispatchers.IO) {
            val books = app.database.books().allNow().filter { it.koboPath != null }.associateBy { it.koboPath }
            koboBooks.mapNotNull { k ->
                val book = books[k.path] ?: return@mapNotNull null
                val file = app.bookFiles.bookFile(book)
                try {
                    val place = KoboPlaces.toYolibro(file, k, skip)
                    val yolibroAt = book.positionAt ?: book.lastOpenedAt
                    val same = if (place == null) {
                        // Not opened on the Kobo: the same as long as yolibro hasn't moved on either.
                        yolibroAt == null || (book.chapterIndex == 0 && book.paragraph <= 1)
                    } else {
                        place.chapter == book.chapterIndex && kotlin.math.abs(place.paragraph - book.paragraph) <= 1
                    }
                    if (same) return@mapNotNull null
                    Difference(
                        book = book,
                        kobo = k,
                        koboPlace = place,
                        koboSpot = place?.let { KoboPlaces.describe(file, it.chapter, it.paragraph, skip) },
                        yolibroSpot = KoboPlaces.describe(file, book.chapterIndex, book.paragraph, skip),
                        koboAt = k.lastRead,
                        yolibroAt = yolibroAt,
                        suggested = suggest(
                            kobo = place,
                            yolibro = KoboPlaces.Place(book.chapterIndex, book.paragraph),
                            canWrite = app.settings.koboWrite.value,
                        ),
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
        _differences.value = found
        _choices.update { chosen -> chosen.filterKeys { id -> found.any { it.book.id == id } } }
    }

    /** Syncs each differing book the way chosen (or suggested); then reads the Kobo again. */
    fun sync() {
        if (_adding.value) return
        val todo = _differences.value.map { it to (_choices.value[it.book.id] ?: it.suggested) }.filter { it.second != Direction.LEAVE }
        if (todo.isEmpty()) return
        _adding.value = true
        viewModelScope.launch {
            val skip = !app.settings.readNoteRefs.value
            val books = app.database.books()
            var toYolibro = 0
            val updates = ArrayList<KoboDevice.PlaceUpdate>()
            for ((d, direction) in todo) {
                when (direction) {
                    Direction.TO_YOLIBRO -> d.koboPlace?.let { p ->
                        stopReading(d.book.id)
                        val progress = progressAt(d.book, p.chapter, p.paragraph) ?: (d.kobo.percentRead / 100f)
                        books.takePosition(d.book.id, p.chapter, p.paragraph, progress, d.koboAt ?: System.currentTimeMillis())
                        toYolibro++
                    }
                    Direction.TO_KOBO -> if (app.settings.koboWrite.value) {
                        val w = withContext(Dispatchers.IO) {
                            KoboPlaces.toKobo(app.bookFiles.bookFile(d.book), d.book.chapterIndex, d.book.paragraph, skip)
                        }
                        if (w != null) {
                            updates += KoboDevice.PlaceUpdate(
                                path = d.kobo.path,
                                bookmark = w.bookmark,
                                chapterProgress = w.chapterProgress,
                                percent = (d.book.progress * 100).toInt(),
                                at = d.yolibroAt ?: System.currentTimeMillis(),
                            )
                        }
                    }
                    Direction.LEAVE -> Unit
                }
            }
            val written = withContext(Dispatchers.IO) { kobo.writePlaces(updates, File(app.filesDir, "kobo-backups")) }
            _adding.value = false
            _message.value = listOfNotNull(
                toYolibro.takeIf { it > 0 }?.let { if (it == 1) "1 book now at its Kobo page" else "$it books now at their Kobo pages" },
                written.updated.takeIf { it > 0 }?.let {
                    (if (it == 1) "1 place written to the Kobo" else "$it places written to the Kobo") + "; it opens there once unplugged"
                },
                written.problem,
            ).joinToString("; ").replaceFirstChar { it.uppercase() }.ifEmpty { "Nothing to sync" }
            refresh()
        }
    }

    /** yolibro's books for the Kobo screen: not on the Kobo yet ([toSend]), or sent and not yet added by it ([waiting]). */
    data class Yours(val toSend: List<Book>, val waiting: List<Book>)

    val yours: StateFlow<Yours> = combine(_status, app.library.books) { s, books ->
        if (s !is Status.Ready) return@combine Yours(emptyList(), emptyList())
        val onKobo = s.books.map { it.path }.toSet()
        Yours(
            toSend = books.filter { b -> b.koboPath == null && s.books.none { KoboPaths.sameTitle(it.title, b.title) } }
                .sortedBy { it.title.lowercase() },
            waiting = books.filter { it.koboPath != null && it.koboPath !in onKobo },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Yours(emptyList(), emptyList()))

    private val _toSend = MutableStateFlow<Set<Long>>(emptySet())
    val toSend: StateFlow<Set<Long>> = _toSend.asStateFlow()

    fun toggleSend(id: Long) = _toSend.update { if (id in it) it - id else it + id }

    /**
     * Sends the chosen books to the Kobo as kepubs (so the Kobo records places exactly),
     * and makes yolibro's copy that same kepub, linked: both sides then hold the very
     * same file. Place and bookmark stay (a kepub has the same chapters and paragraphs).
     */
    fun sendSelected() {
        val ids = _toSend.value
        if (ids.isEmpty()) return
        send(yours.value.toSend.filter { it.id in ids })
    }

    /** Sends [book] again, over its file on the Kobo (the last send didn't reach it). */
    fun sendAgain(book: Book) = send(listOf(book))

    private fun send(books: List<Book>) {
        if (books.isEmpty() || _adding.value) return
        _adding.value = true
        viewModelScope.launch {
            var sent = 0
            val failed = ArrayList<String>()
            for (book in books) {
                stopReading(book.id)
                val ok = withContext(Dispatchers.IO) {
                    val kepub = File(app.cacheDir, "kepub/${book.id}${KoboDevice.KEPUB}")
                    kepub.parentFile?.mkdirs()
                    try {
                        // A book sent before is a kepub already: converting leaves it as it is.
                        Kepub.convert(app.bookFiles.bookFile(book), kepub)
                        val path = kobo.send(kepub, KoboDevice.fileName(book.title, book.authors), replacing = book.koboPath)
                            ?: return@withContext false
                        app.library.replaceFile(book, kepub.name, open = { kepub.inputStream() }, koboPath = path) !is Library.AddResult.Failed
                    } catch (e: Exception) {
                        false
                    } finally {
                        kepub.delete()
                    }
                }
                if (ok) sent++ else failed += book.title
            }
            _toSend.value = emptySet()
            _adding.value = false
            _message.value = listOfNotNull(
                sent.takeIf { it > 0 }?.let {
                    (if (it == 1) "Sent 1 book" else "Sent $it books") + ". Unplug the Kobo: it adds them then"
                },
                failed.takeIf { it.isNotEmpty() }?.let { "couldn't send " + it.joinToString(", ") { t -> "“$t”" } + " (is the Kobo still connected?)" },
            ).joinToString("; ").replaceFirstChar { it.uppercase() }
        }
    }

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    private val _adding = MutableStateFlow(false)
    val adding: StateFlow<Boolean> = _adding.asStateFlow()

    /** A message to show once (then [messageShown]). */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Whether a Kobo is plugged in (also before its folder was allowed). */
    val plugged: StateFlow<Boolean> = app.koboVolumes.plugged

    init {
        // Plugging the Kobo in or out while this screen is open.
        viewModelScope.launch { plugged.collect { refresh() } }
    }

    /** The folder picker opened right at the Kobo, when it's plugged in; else null (the plain picker). */
    fun pickerAtKobo(): Intent? = app.koboVolumes.pickerAtKobo()

    /** Looks at the Kobo again (on opening the screen, coming back to it, plugging in). */
    fun refresh() {
        viewModelScope.launch {
            if (app.settings.koboFolder.value == null) {
                _status.value = Status.NoFolder
                return@launch
            }
            if (_status.value !is Status.Ready) _status.value = Status.Reading
            val status = withContext(Dispatchers.IO) {
                when {
                    !kobo.isKobo() -> Status.NotPlugged
                    else -> kobo.books()?.let { Status.Ready(it) } ?: Status.Unreadable
                }
            }
            if (status is Status.Ready) relink(status.books)
            _status.value = status
            if (status is Status.Ready) compare(status.books) else _differences.value = emptyList()
        }
    }

    /** The folder picked by the user: kept if it's a Kobo's top folder. */
    fun choose(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { kobo.isKobo(uri) }
            if (!ok) {
                _message.value = "That folder isn't the Kobo's main folder. Choose the Kobo drive itself (KOBOeReader), not a folder inside it."
                return@launch
            }
            app.settings.koboFolder.value?.let { old -> if (old != uri.toString()) kobo.forget(Uri.parse(old)) }
            kobo.remember(uri)
            app.settings.setKoboFolder(uri.toString())
            refresh()
        }
    }

    fun toggle(path: String) = _selected.update { if (path in it) it - path else it + path }

    /**
     * Copies the chosen books from the Kobo, each linked to its file there, and brings the
     * Kobo's place: always for a book new to yolibro; for an earlier copy (which now takes
     * the Kobo's file) only if it was read more recently on the Kobo.
     */
    fun addSelected() {
        val paths = _selected.value.toList()
        if (paths.isEmpty() || _adding.value) return
        _adding.value = true
        viewModelScope.launch {
            val byPath = rows.value.associateBy { it.kobo.path }
            val outcomes = paths.mapNotNull { path ->
                val row = byPath[path] ?: return@mapNotNull null
                val earlier = row.otherCopy
                val result = if (earlier != null) {
                    // Already in yolibro as another copy: that one takes the Kobo's file.
                    stopReading(earlier.id)
                    app.library.replaceFile(earlier, row.kobo.fileName, open = { kobo.open(path) }, koboPath = path)
                } else {
                    app.library.add(row.kobo.fileName, open = { kobo.open(path) }, koboPath = path)
                }
                result to takePlace(result, row.kobo)
            }
            _selected.value = emptySet()
            _adding.value = false
            _message.value = describe(outcomes)
        }
    }

    /**
     * A book added from the Kobo while an earlier copy was in yolibro: the earlier one
     * (with its history) takes the Kobo's file, the one added goes, and the place is the
     * one read more recently.
     */
    fun merge(row: Row) {
        val earlier = row.otherCopy ?: return
        if (_adding.value) return
        _adding.value = true
        viewModelScope.launch {
            stopReading(earlier.id)
            row.linked?.let { stopReading(it.id) }
            val path = row.kobo.path
            val result = app.library.replaceFile(earlier, row.kobo.fileName, open = { kobo.open(path) }, koboPath = path)
            val moved = takePlace(result, row.kobo)
            _adding.value = false
            _message.value = if (result is Library.AddResult.Replaced) {
                "Merged “${earlier.title}”: " + if (moved) "at your page on the Kobo" else "your place in yolibro is kept (read more recently)"
            } else {
                Library.summary(listOf(result))
            }
        }
    }

    /**
     * Puts [result]'s book at [k]'s place on the Kobo: a new book always, one that was
     * already in yolibro only if the Kobo read it more recently. True if it moved.
     */
    private suspend fun takePlace(result: Library.AddResult, k: KoboBook): Boolean {
        val koboTime = k.lastRead ?: return false
        val book = when (result) {
            is Library.AddResult.Added -> result.book
            is Library.AddResult.Replaced -> result.book.takeIf { koboTime > (it.positionAt ?: it.lastOpenedAt ?: 0L) }
            is Library.AddResult.AlreadyThere -> result.book.takeIf { koboTime > (it.positionAt ?: it.lastOpenedAt ?: 0L) }
            is Library.AddResult.Failed -> null
        } ?: return false
        return withContext(Dispatchers.IO) {
            val place = try {
                KoboPlaces.toYolibro(app.bookFiles.bookFile(book), k, skipNoteRefs = !app.settings.readNoteRefs.value)
            } catch (e: Exception) {
                null
            } ?: return@withContext false
            val books = app.database.books()
            val progress = progressAt(book, place.chapter, place.paragraph) ?: (k.percentRead / 100f)
            books.takePosition(book.id, place.chapter, place.paragraph, progress, koboTime)
            books.markOpened(book.id, koboTime)
            true
        }
    }

    /** What adding did, in one line. */
    private fun describe(outcomes: List<Pair<Library.AddResult, Boolean>>): String {
        val single = outcomes.singleOrNull()
        if (single != null) {
            val (r, moved) = single
            return when (r) {
                is Library.AddResult.Added -> "Added “${r.book.title}”" + if (moved) ", at your page on the Kobo" else ""
                is Library.AddResult.Replaced -> "“${r.book.title}” now uses the Kobo's copy, " +
                    if (moved) "at your page on the Kobo" else "keeping your place in yolibro (read more recently)"
                else -> Library.summary(listOf(r))
            }
        }
        val moved = outcomes.count { it.second }
        return Library.summary(outcomes.map { it.first }) +
            if (moved > 0) "; ${if (moved == 1) "1 book" else "$moved books"} at your page on the Kobo" else ""
    }

    /** The book's file is about to change: stop reading it aloud first. */
    /**
     * How far through [book] a place is, counted as the library and the reader count it
     * (characters), not the Kobo's own percentage, which counts differently (30% on the
     * Kobo was 24% here). Null if the book can't be measured.
     */
    private suspend fun progressAt(book: Book, chapter: Int, paragraph: Int): Float? = withContext(Dispatchers.IO) {
        try {
            EpubReader(app.bookFiles.bookFile(book)).use { app.bookPlayer.lengths(book.id, it).fraction(chapter, paragraph) }
        } catch (e: Exception) {
            null
        }
    }

    private fun stopReading(bookId: Long) {
        if (app.speaker.state.value.isActive && app.speaker.state.value.articleId == bookId) app.speaker.stop()
    }

    fun messageShown() {
        _message.value = null
    }

    companion object {
        /**
         * Which way to sync a book whose places differ: from the side further into the
         * book, not the one read last (reading on the Kobo, then listening in yolibro from
         * an older place, must not send the Kobo back). [kobo] is null when the Kobo hasn't
         * opened it; writing to the Kobo only if [canWrite]. Either way can still be chosen.
         */
        internal fun suggest(kobo: KoboPlaces.Place?, yolibro: KoboPlaces.Place, canWrite: Boolean): Direction {
            val koboAhead = kobo != null &&
                (kobo.chapter > yolibro.chapter || (kobo.chapter == yolibro.chapter && kobo.paragraph > yolibro.paragraph))
            return when {
                koboAhead -> Direction.TO_YOLIBRO
                canWrite -> Direction.TO_KOBO
                else -> Direction.LEAVE
            }
        }
    }
}
