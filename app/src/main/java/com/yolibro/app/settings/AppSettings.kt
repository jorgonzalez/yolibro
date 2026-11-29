package com.yolibro.app.settings

import android.content.Context
import com.yolibro.app.data.LibrarySort
import com.yolibro.app.tts.ProgressScope
import com.yolibro.app.tts.TtsLanguages
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's choices from the Options screen, kept on the phone (SharedPreferences)
 * and offered as flows so screens update as soon as something changes.
 */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _textZoom = MutableStateFlow(TextZoom.snap(prefs.getInt(KEY_TEXT_ZOOM, TextZoom.DEFAULT)))

    /** Size of book text in the reader, in percent (100 = normal). */
    val textZoom: StateFlow<Int> = _textZoom.asStateFlow()

    fun setTextZoom(percent: Int) {
        val value = TextZoom.snap(percent)
        if (value == _textZoom.value) return
        _textZoom.value = value
        prefs.edit().putInt(KEY_TEXT_ZOOM, value).apply()
    }

    private val _paragraphPause = MutableStateFlow(
        prefs.getInt(KEY_PARAGRAPH_PAUSE, ParagraphPause.DEFAULT).takeIf { it in ParagraphPause.CHOICES }
            ?: ParagraphPause.DEFAULT
    )

    /** Silence between paragraphs when reading aloud, in ms ([ParagraphPause.CHOICES]). */
    val paragraphPause: StateFlow<Int> = _paragraphPause.asStateFlow()

    fun setParagraphPause(ms: Int) {
        if (ms !in ParagraphPause.CHOICES || ms == _paragraphPause.value) return
        _paragraphPause.value = ms
        prefs.edit().putInt(KEY_PARAGRAPH_PAUSE, ms).apply()
    }

    private val _progressScope = MutableStateFlow(
        ProgressScope.entries.firstOrNull { it.name == prefs.getString(KEY_PROGRESS_SCOPE, null) } ?: ProgressScope.CHAPTER
    )

    /** What the read-aloud progress bars (app and lock screen) measure: the chapter or the book. */
    val progressScope: StateFlow<ProgressScope> = _progressScope.asStateFlow()

    fun setProgressScope(value: ProgressScope) {
        _progressScope.value = value
        prefs.edit().putString(KEY_PROGRESS_SCOPE, value.name).apply()
    }

    private val _readNoteRefs = MutableStateFlow(prefs.getBoolean(KEY_READ_NOTE_REFS, false))

    /** Whether note markers ("text[1]") are read aloud; off by default, they stay on screen either way. */
    val readNoteRefs: StateFlow<Boolean> = _readNoteRefs.asStateFlow()

    fun setReadNoteRefs(on: Boolean) {
        _readNoteRefs.value = on
        prefs.edit().putBoolean(KEY_READ_NOTE_REFS, on).apply()
    }

    private val _librarySort = MutableStateFlow(
        LibrarySort.entries.firstOrNull { it.name == prefs.getString(KEY_LIBRARY_SORT, null) } ?: LibrarySort.RECENT
    )

    /** How the library list is ordered (kept across restarts). */
    val librarySort: StateFlow<LibrarySort> = _librarySort.asStateFlow()

    fun setLibrarySort(value: LibrarySort) {
        _librarySort.value = value
        prefs.edit().putString(KEY_LIBRARY_SORT, value.name).apply()
    }

    private val _ttsLanguages = MutableStateFlow(
        prefs.getStringSet(KEY_TTS_LANGUAGES, null)
            ?.filter { TtsLanguages.byId(it) != null }?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: TtsLanguages.DEFAULT_ENABLED
    )

    /** Ids of the read-aloud languages turned on ([TtsLanguages]); never empty. */
    val ttsLanguages: StateFlow<Set<String>> = _ttsLanguages.asStateFlow()

    /** Turns a read-aloud language on or off; the last one left can't be turned off. */
    fun setTtsLanguage(id: String, on: Boolean) {
        if (TtsLanguages.byId(id) == null) return
        val now = _ttsLanguages.value
        val next = if (on) now + id else now - id
        if (next.isEmpty() || next == now) return
        _ttsLanguages.value = next
        prefs.edit().putStringSet(KEY_TTS_LANGUAGES, next).apply()
    }

    private companion object {
        const val PREFS = "settings"
        const val KEY_TEXT_ZOOM = "text_zoom"
        const val KEY_TTS_LANGUAGES = "tts_languages"
        const val KEY_PARAGRAPH_PAUSE = "paragraph_pause_ms"
        const val KEY_PROGRESS_SCOPE = "progress_scope"
        const val KEY_READ_NOTE_REFS = "read_note_refs"
        const val KEY_LIBRARY_SORT = "library_sort"
    }
}

/** Pauses between paragraphs offered in Options, in ms, with their names. */
object ParagraphPause {
    val CHOICES = listOf(0, 400, 800, 1200, 1800)
    const val DEFAULT = 800

    fun label(ms: Int): String = when (ms) {
        0 -> "None"
        400 -> "Short"
        800 -> "Medium"
        1200 -> "Long"
        else -> "Very long"
    }
}

/** Text sizes offered: 80% to 150% in steps of 5. */
object TextZoom {
    const val MIN = 80
    const val MAX = 150
    const val STEP = 5
    const val DEFAULT = 100

    /** Number of stops between [MIN] and [MAX] (for a stepped slider). */
    const val STEPS_BETWEEN = (MAX - MIN) / STEP - 1

    /** The nearest offered size to [percent]. */
    fun snap(percent: Int): Int {
        val clamped = percent.coerceIn(MIN, MAX)
        return MIN + Math.round((clamped - MIN).toFloat() / STEP) * STEP
    }
}
