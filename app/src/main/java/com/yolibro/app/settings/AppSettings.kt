package com.yolibro.app.settings

import android.content.Context
import com.yolibro.app.data.LibrarySort
import com.yolibro.app.tts.ProgressScope
import com.yolibro.app.tts.TtsLanguages
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The user's choices from the Options screen, kept on the phone (SharedPreferences)
 * and offered as flows so screens update as soon as something changes.
 */
class AppSettings(context: Context) {
    /** For combined settings flows ([readerLook]). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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

    private val _bookBar = MutableStateFlow(prefs.getBoolean(KEY_BOOK_BAR, true))

    /** Whether the reader shows a second bar, for the whole book, at the very bottom (when the main one measures the chapter). */
    val bookBar: StateFlow<Boolean> = _bookBar.asStateFlow()

    fun setBookBar(on: Boolean) {
        _bookBar.value = on
        prefs.edit().putBoolean(KEY_BOOK_BAR, on).apply()
    }

    private val _coverWhileListening = MutableStateFlow(prefs.getBoolean(KEY_COVER_WHILE_LISTENING, false))

    /** Whether the reader shows the book's cover instead of the page while it is read aloud. */
    val coverWhileListening: StateFlow<Boolean> = _coverWhileListening.asStateFlow()

    fun setCoverWhileListening(on: Boolean) {
        _coverWhileListening.value = on
        prefs.edit().putBoolean(KEY_COVER_WHILE_LISTENING, on).apply()
    }

    private val _koboFolder = MutableStateFlow(prefs.getString(KEY_KOBO_FOLDER, null))

    /** The Kobo's top folder as allowed by the user (a document tree URI), or null before that. */
    val koboFolder: StateFlow<String?> = _koboFolder.asStateFlow()

    fun setKoboFolder(uri: String?) {
        _koboFolder.value = uri
        prefs.edit().putString(KEY_KOBO_FOLDER, uri).apply()
    }

    private val _koboWrite = MutableStateFlow(prefs.getBoolean(KEY_KOBO_WRITE, true))

    /** Whether yolibro may write reading places into the Kobo's database (when syncing). */
    val koboWrite: StateFlow<Boolean> = _koboWrite.asStateFlow()

    fun setKoboWrite(on: Boolean) {
        _koboWrite.value = on
        prefs.edit().putBoolean(KEY_KOBO_WRITE, on).apply()
    }

    private val _lookUpApp = MutableStateFlow(prefs.getString(KEY_LOOK_UP_APP, null))

    /**
     * The app that "Look up" sends selected words to (a flattened ComponentName), or null
     * to ask which one next time.
     */
    val lookUpApp: StateFlow<String?> = _lookUpApp.asStateFlow()

    fun setLookUpApp(component: String?) {
        _lookUpApp.value = component
        prefs.edit().putString(KEY_LOOK_UP_APP, component).apply()
    }

    private val _readNoteRefs = MutableStateFlow(prefs.getBoolean(KEY_READ_NOTE_REFS, false))

    /** Whether note markers ("text[1]") are read aloud; off by default, they stay on screen either way. */
    val readNoteRefs: StateFlow<Boolean> = _readNoteRefs.asStateFlow()

    fun setReadNoteRefs(on: Boolean) {
        _readNoteRefs.value = on
        prefs.edit().putBoolean(KEY_READ_NOTE_REFS, on).apply()
    }

    private val _quoteVoice = MutableStateFlow(prefs.getBoolean(KEY_QUOTE_VOICE, false))

    /** Whether quotes are read aloud in a slightly higher voice, with a short pause around them; off by default. */
    val quoteVoice: StateFlow<Boolean> = _quoteVoice.asStateFlow()

    fun setQuoteVoice(on: Boolean) {
        _quoteVoice.value = on
        prefs.edit().putBoolean(KEY_QUOTE_VOICE, on).apply()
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

    private val _readerTheme = MutableStateFlow(
        ReaderTheme.entries.firstOrNull { it.name == prefs.getString(KEY_READER_THEME, null) } ?: ReaderTheme.DARK
    )
    private val _readerFont = MutableStateFlow(
        ReaderFont.entries.firstOrNull { it.name == prefs.getString(KEY_READER_FONT, null) } ?: ReaderFont.SANS
    )
    private val _lineSpacing = MutableStateFlow(
        LineSpacing.entries.firstOrNull { it.name == prefs.getString(KEY_LINE_SPACING, null) } ?: LineSpacing.NORMAL
    )

    /** The book page's look: text size, theme, font and line spacing together. */
    val readerLook: StateFlow<ReaderLook> = combine(_textZoom, _readerTheme, _readerFont, _lineSpacing) { z, t, f, l ->
        ReaderLook(z, t, f, l)
    }.stateIn(scope, SharingStarted.Eagerly, ReaderLook(_textZoom.value, _readerTheme.value, _readerFont.value, _lineSpacing.value))

    val readerTheme: StateFlow<ReaderTheme> = _readerTheme.asStateFlow()
    val readerFont: StateFlow<ReaderFont> = _readerFont.asStateFlow()
    val lineSpacing: StateFlow<LineSpacing> = _lineSpacing.asStateFlow()

    fun setReaderTheme(value: ReaderTheme) {
        _readerTheme.value = value
        prefs.edit().putString(KEY_READER_THEME, value.name).apply()
    }

    fun setReaderFont(value: ReaderFont) {
        _readerFont.value = value
        prefs.edit().putString(KEY_READER_FONT, value.name).apply()
    }

    fun setLineSpacing(value: LineSpacing) {
        _lineSpacing.value = value
        prefs.edit().putString(KEY_LINE_SPACING, value.name).apply()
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
        const val KEY_QUOTE_VOICE = "quote_voice"
        const val KEY_BOOK_BAR = "book_bar"
        const val KEY_COVER_WHILE_LISTENING = "cover_while_listening"
        const val KEY_KOBO_FOLDER = "kobo_folder"
        const val KEY_KOBO_WRITE = "kobo_write"
        const val KEY_LOOK_UP_APP = "look_up_app"
        const val KEY_LIBRARY_SORT = "library_sort"
        const val KEY_READER_THEME = "reader_theme"
        const val KEY_READER_FONT = "reader_font"
        const val KEY_LINE_SPACING = "line_spacing"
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
