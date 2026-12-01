package com.yolibro.app.ui.kobo

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yolibro.app.YoLibroApp
import com.yolibro.app.data.Book
import com.yolibro.app.data.Library
import com.yolibro.app.kobo.KoboBook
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
            _status.value = withContext(Dispatchers.IO) {
                when {
                    !kobo.isKobo() -> Status.NotPlugged
                    else -> kobo.books()?.let { Status.Ready(it) } ?: Status.Unreadable
                }
            }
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
            is Library.AddResult.Replaced -> result.book.takeIf { koboTime > (it.lastOpenedAt ?: 0L) }
            is Library.AddResult.AlreadyThere -> result.book.takeIf { koboTime > (it.lastOpenedAt ?: 0L) }
            is Library.AddResult.Failed -> null
        } ?: return false
        return withContext(Dispatchers.IO) {
            val place = try {
                KoboPlaces.toYolibro(app.bookFiles.bookFile(book), k, skipNoteRefs = !app.settings.readNoteRefs.value)
            } catch (e: Exception) {
                null
            } ?: return@withContext false
            val books = app.database.books()
            books.savePosition(book.id, place.chapter, place.paragraph, 0, k.percentRead / 100f)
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
    private fun stopReading(bookId: Long) {
        if (app.speaker.state.value.isActive && app.speaker.state.value.articleId == bookId) app.speaker.stop()
    }

    fun messageShown() {
        _message.value = null
    }
}
