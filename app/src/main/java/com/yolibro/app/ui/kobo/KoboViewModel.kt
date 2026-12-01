package com.yolibro.app.ui.kobo

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.annotation.RequiresApi
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yolibro.app.YoLibroApp
import com.yolibro.app.data.Book
import com.yolibro.app.data.Library
import com.yolibro.app.kobo.KoboBook
import com.yolibro.app.kobo.KoboPaths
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

    /** A Kobo book with what yolibro has of it: the same file ([linked]) or another copy with its title. */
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
                otherCopy = if (linked != null) null else books.firstOrNull { it.koboPath == null && KoboPaths.sameTitle(it.title, k.title) },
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

    // Plugging the Kobo in or out while this screen is open (Android 11 and later tell).
    private val storage = application.getSystemService(StorageManager::class.java)
    private val volumes: Volumes? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Volumes() else null

    @RequiresApi(Build.VERSION_CODES.R)
    private inner class Volumes : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volume: StorageVolume) = refresh()
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            volumes?.let { storage.registerStorageVolumeCallback(application.mainExecutor, it) }
        }
        refresh()
    }

    override fun onCleared() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volumes?.let { storage.unregisterStorageVolumeCallback(it) }
    }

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
                _message.value = "That folder isn't a Kobo's main folder. Choose KOBOeReader itself, with the Kobo plugged in."
                return@launch
            }
            app.settings.koboFolder.value?.let { old -> if (old != uri.toString()) kobo.forget(Uri.parse(old)) }
            kobo.remember(uri)
            app.settings.setKoboFolder(uri.toString())
            refresh()
        }
    }

    fun toggle(path: String) = _selected.update { if (path in it) it - path else it + path }

    /** Copies the chosen books from the Kobo, each linked to its file there. */
    fun addSelected() {
        val paths = _selected.value.toList()
        if (paths.isEmpty() || _adding.value) return
        _adding.value = true
        viewModelScope.launch {
            val results = paths.map { path ->
                app.library.add(path.substringAfterLast('/'), open = { kobo.open(path) }, koboPath = path)
            }
            _selected.value = emptySet()
            _adding.value = false
            _message.value = Library.summary(results)
        }
    }

    fun messageShown() {
        _message.value = null
    }
}
