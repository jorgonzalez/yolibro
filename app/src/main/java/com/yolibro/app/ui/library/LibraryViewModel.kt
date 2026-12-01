package com.yolibro.app.ui.library

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yolibro.app.YoLibroApp
import com.yolibro.app.data.Book
import com.yolibro.app.data.Library
import com.yolibro.app.data.LibraryFilter
import com.yolibro.app.data.LibrarySort
import com.yolibro.app.data.LibraryView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YoLibroApp
    private val library = app.library
    val files = app.bookFiles

    /** Null until the first load, so the screen doesn't flash "No books yet". */
    val books: StateFlow<List<Book>?> =
        library.books.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Search text (title and author); filter; sort (kept in settings). */
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(LibraryFilter.ALL)
    val sort: StateFlow<LibrarySort> = app.settings.librarySort

    fun setSort(value: LibrarySort) = app.settings.setLibrarySort(value)

    /** The books listed: searched, filtered and sorted; null until the first load. */
    val shown: StateFlow<List<Book>?> = combine(books, query, filter, sort) { all, q, f, s ->
        all?.let { LibraryView.apply(it, q, f, s) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _importing = MutableStateFlow(0)

    /** Files still being added. */
    val importing: StateFlow<Int> = _importing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)

    /** One message to show (snackbar), cleared with [messageShown]. */
    val message: StateFlow<String?> = _message.asStateFlow()

    fun messageShown() {
        _message.value = null
    }

    private val _openBook = MutableStateFlow<Long?>(null)

    /** A book to open right away (a single file opened with yolibro); cleared with [bookOpened]. */
    val openBook: StateFlow<Long?> = _openBook.asStateFlow()

    fun bookOpened() {
        _openBook.value = null
    }

    /**
     * Adds the picked files one after another and sums up what happened. With [open], a
     * single file that is (or already was) in the library is then opened.
     */
    fun add(uris: List<Uri>, open: Boolean = false) {
        if (uris.isEmpty()) return
        _importing.update { it + uris.size }
        viewModelScope.launch {
            val results = uris.map { uri ->
                val resolver = app.contentResolver
                library.add(displayName(uri), { resolver.openInputStream(uri) }).also {
                    _importing.update { n -> n - 1 }
                }
            }
            _message.value = Library.summary(results)
            if (open && results.size == 1) {
                when (val r = results.single()) {
                    is Library.AddResult.Added -> _openBook.value = r.book.id
                    is Library.AddResult.AlreadyThere -> _openBook.value = r.book.id
                    is Library.AddResult.Replaced -> _openBook.value = r.book.id
                    is Library.AddResult.Failed -> Unit
                }
            }
        }
    }

    fun remove(book: Book) {
        viewModelScope.launch {
            library.remove(book)
            _message.value = "Removed “${book.title}”"
        }
    }

    private fun displayName(uri: Uri): String? = try {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    } ?: uri.lastPathSegment
}
