package com.yolibro.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Reads one text (a book chapter) at a time with Android's TextToSpeech. App-wide
 * (lives in the Application), so reading continues while the user moves around the
 * app; [onFinished] lets it carry on into the next chapter.
 */
class ArticleSpeaker(
    context: Context,
    /** Ids of the read-aloud languages turned on in Options ([TtsLanguages]). */
    private val enabledLanguages: () -> Set<String> = { TtsLanguages.DEFAULT_ENABLED },
    /** Silence between paragraphs, in ms (Options); applies from the next (re)start. */
    private val paragraphPauseMs: () -> Int = { 0 },
    /** Whether quotes are read in a slightly higher voice (Options → Quotes). */
    private val quoteVoice: () -> Boolean = { false },
) {

    enum class Status { IDLE, PREPARING, SPEAKING, PAUSED }

    data class State(
        val status: Status = Status.IDLE,
        val articleId: Long? = null,
        val title: String = "",
        /** Shown under the title (e.g. the chapter), in the notification too. */
        val subtitle: String? = null,
        /** 0-based index of the chunk being read, and how many there are. */
        val position: Int = 0,
        val total: Int = 0,
        /** Shown once by the UI when something went wrong, e.g. no Spanish voice. */
        val error: String? = null,
        /** Set when reading a web page opened in the app rather than a stored article. */
        val pageUrl: String? = null,
        /** Id of the voice being used ([TtsLanguages]): "es", "en", "pt-BR"... */
        val language: String = "en",
        /**
         * The paragraph being read, as an index into title + paragraphs given to [play]
         * (0 is the title), and how far into it (0..1, by characters). Lets the reader
         * show and follow the text being read.
         */
        val paragraph: Int = 0,
        val paragraphProgress: Float = 0f,
        /** Character in that paragraph where the word being spoken starts. */
        val paragraphOffset: Int = 0,
        /** Characters read so far in this text (title and paragraphs), and in all. */
        val charsDone: Int = 0,
        val charsTotal: Int = 0,
        /** Which version of the text is being read (e.g. "cleaned" or "feed"), as given to [play]. */
        val contentKey: String? = null,
    ) {
        val isActive get() = articleId != null && status != Status.IDLE
    }

    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _rate = MutableStateFlow(prefs.getFloat(KEY_RATE, SpeechRate.NORMAL))

    /**
     * Speech speed of the voice in use. Each language keeps its own (some voices need to
     * go faster than others), across books and app restarts.
     */
    val rate: StateFlow<Float> = _rate

    /** [lang]'s own speed; one never set starts at the speed shared before speeds were per language. */
    private fun rateFor(lang: String): Float =
        prefs.getFloat(SpeechRate.key(lang), prefs.getFloat(KEY_RATE, SpeechRate.NORMAL))

    private val _voices = MutableStateFlow<Set<String>?>(null)

    /**
     * Ids of the [TtsLanguages] this phone has a voice for; null until the speech engine
     * has been asked ([checkVoices], or the first time something is read).
     */
    val voices: StateFlow<Set<String>?> = _voices

    private var tts: TextToSpeech? = null

    /** Plays the speech the engine writes to files, so media buttons reach us ([SpeechAudio]). */
    private val audio = SpeechAudio(context, object : SpeechAudio.Events {
        override fun at(run: Int, index: Int, offset: Int) {
            if (run != session) return
            spokenOffset = offset
            _state.update { if (it.status == Status.IDLE) it else at(it.copy(status = Status.SPEAKING), index, offset) }
        }

        override fun ended(run: Int) {
            // Off the main thread; under [control], so a pause pressed while the next
            // chapter is being set up waits for it and then pauses that.
            synchronized(control) { if (run == session) finished() }
        }

        override fun failed(run: Int, message: String) {
            if (run == session) fail(message)
        }
    })

    /** Stops the engine and the playback (callers bump [session] first). */
    private fun halt() {
        // The audio first: it stops asking the engine for pieces before its queue is cleared.
        audio.stop()
        tts?.stop()
    }

    /**
     * Releasing the engine when it isn't needed: a bound engine keeps its process at the
     * priority of ours, so it stayed "foreground" for hours after reading ended and used
     * battery. It is started again (well under a second) the next time it's needed.
     */
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val release = Runnable {
        val s = _state.value.status
        if (s == Status.IDLE || s == Status.PAUSED) {
            Log.d(TAG, "Releasing the speech engine (not used for a while)")
            pendingStart = null
            engineReady = false
            tts?.shutdown()
            tts = null
        }
    }

    /** Releases the engine after [delayMs] unless it's used again before. */
    private fun releaseLater(delayMs: Long) {
        main.removeCallbacks(release)
        main.postDelayed(release, delayMs)
    }
    private var engineReady = false
    /** Runs once the engine has initialized. */
    private var pendingStart: (() -> Unit)? = null

    private var chunks: List<String> = emptyList()
    /** For each chunk: its paragraph (index into title + paragraphs), and where in it it starts. */
    private var chunkParagraph = IntArray(0)
    private var chunkStart = IntArray(0)
    private var paragraphLength = IntArray(0)
    /** Where each chunk starts, counting characters through the whole text. */
    private var chunkCharStart = IntArray(0)
    /**
     * Character offset, within the chunk being read, of the word being spoken (from
     * onRangeStart). Lets a speed change or pause continue near where the listener is,
     * instead of from the start of the chunk. Stays 0 on engines that don't report it.
     */
    @Volatile private var spokenOffset = 0
    /** Identifies where the text comes from ("feed:12", "site:elplural.com"), for language choices. */
    private var sourceKey: String? = null
    /** Where to continue after a pause: chunk offset of the interrupted sentence/word. */
    private var resumeOffset = 0
    private var locale: Locale = Locale.getDefault()
    /**
     * Called (on the speech engine's thread) when the last part has been read. It may
     * start something else with [play] right away and return true (e.g. the next
     * chapter), so reading carries on without stopping in between.
     */
    @Volatile var onFinished: (() -> Boolean)? = null

    /**
     * Held while reading starts, pauses, resumes, stops or moves on to the next chapter:
     * those come from the main thread, the audio's end on a background one, and a book's
     * start on another, and a pause in between was lost.
     */
    private val control = Any()

    /** Where in its chunk reading starts while [Status.PREPARING] (for a pause then). */
    private var startingAt = 0

    /** Bumped on every start/stop so callbacks from an older run are ignored. */
    @Volatile private var session = 0

    /**
     * Starts reading [paragraphs] (title first) in [language] (a detected or declared
     * language such as "es" or "pt", a voice id like "pt-BR", or null for the device
     * default), among the languages turned on. Replaces whatever was being read.
     * [pageUrl] marks a web page (not a stored article), so the UI can link back to it.
     */
    fun play(
        articleId: Long,
        title: String,
        paragraphs: List<String>,
        language: String?,
        pageUrl: String? = null,
        sourceKey: String? = null,
        contentKey: String? = null,
        subtitle: String? = null,
        /** Shown as the title instead of [title] (which is read as paragraph 0). */
        displayTitle: String? = null,
        startParagraph: Int = 0,
        startOffset: Int = 0,
    ) {
        val all = listOf(title) + paragraphs
        // Chunks never span paragraphs (long ones are split), so each chunk maps to one.
        // Empty ones (no title) are left out.
        val pieces = all.flatMapIndexed { i, p ->
            var start = 0
            SpeechText.chunks(listOf(p)).filter { it.isNotBlank() }.map { c ->
                val at = p.indexOf(c.take(40), start).takeIf { it >= 0 } ?: start
                start = at + c.length
                Triple(i, at, c)
            }
        }
        val text = pieces.map { it.third }
        if (text.isEmpty()) return
        synchronized(control) { start(all, pieces, articleId, title, language, pageUrl, sourceKey, contentKey, subtitle, displayTitle, startParagraph, startOffset) }
    }

    /** [play] once its text is cut into [pieces] of [all] (title first): under [control]. */
    private fun start(
        all: List<String>,
        pieces: List<Triple<Int, Int, String>>,
        articleId: Long,
        title: String,
        language: String?,
        pageUrl: String?,
        sourceKey: String?,
        contentKey: String?,
        subtitle: String?,
        displayTitle: String?,
        startParagraph: Int,
        startOffset: Int,
    ) {
        val text = pieces.map { it.third }
        session++
        chunks = text
        chunkParagraph = pieces.map { it.first }.toIntArray()
        chunkStart = pieces.map { it.second }.toIntArray()
        paragraphLength = all.map { it.length.coerceAtLeast(1) }.toIntArray()
        chunkCharStart = text.runningFold(0) { acc, c -> acc + c.length }.dropLast(1).toIntArray()
        this.sourceKey = sourceKey
        // A language the user picked for this source wins over detection; then the
        // detected one, the phone's own language, and else the first one turned on.
        val choices = readingLanguages()
        val sample = all.joinToString("\n").take(20_000)
        val lang = sourceKey?.let { prefs.getString(KEY_LANG_PREFIX + it, null) }?.takeIf { it in choices }
            ?: TtsLanguages.voiceFor(language, choices, sample)
            ?: TtsLanguages.voiceFor(Locale.getDefault().language, choices, sample)
            ?: choices.firstOrNull { it == "en" }
            ?: choices.first()
        locale = localeFor(lang)
        _rate.value = rateFor(lang)
        // Start at [startParagraph], from the sentence holding [startOffset].
        var first = pieces.indexOfLast { it.first == startParagraph && it.second <= startOffset }
            .takeIf { it >= 0 } ?: pieces.indexOfFirst { it.first >= startParagraph }.takeIf { it >= 0 } ?: 0
        val from = if (pieces[first].first == startParagraph) {
            SpeechText.resumePoint(text[first], (startOffset - pieces[first].second).coerceAtLeast(0))
        } else {
            0
        }
        // Already at the paragraph it starts from: the page follows this state, and a
        // first "paragraph 0" would send it to the chapter's top and back.
        _state.value = at(
            State(
                status = Status.PREPARING, articleId = articleId, title = displayTitle ?: title,
                position = first, total = text.size, pageUrl = pageUrl, language = lang,
                contentKey = contentKey, subtitle = subtitle, charsTotal = text.sumOf { it.length },
            ),
            first, from,
        )
        startingAt = from
        withEngine { speakFrom(first, from) }
    }

    /** Back to the start of the sentence being read (or the one before, if it just began). */
    fun previousSentence() {
        val s = _state.value
        if (!s.isActive || chunks.isEmpty()) return
        val at = recentBack() ?: SpeechText.Spot(s.position, if (s.status == Status.PAUSED) resumeOffset else spokenOffset)
        backTo(SpeechText.previousSentence(chunks, at))
    }

    /** On to the next sentence; past the last one, to whatever comes next ([onFinished]). */
    fun nextSentence() {
        val s = _state.value
        if (!s.isActive || chunks.isEmpty()) return
        val at = SpeechText.Spot(s.position, if (s.status == Status.PAUSED) resumeOffset else spokenOffset)
        val next = SpeechText.nextSentence(chunks, at)
        if (next != null) {
            jumpTo(next)
        } else {
            session++
            halt()
            finished()
        }
    }

    /**
     * Reads on from the start of [paragraph] (as numbered in [play]: 0 is the title),
     * resuming if paused. False if nothing is being read or there's no such paragraph.
     */
    fun readFromParagraph(paragraph: Int): Boolean {
        val s = _state.value
        if (!s.isActive) return false
        val chunk = chunkParagraph.indexOfFirst { it == paragraph }.takeIf { it >= 0 } ?: return false
        when (s.status) {
            Status.SPEAKING -> jumpTo(SpeechText.Spot(chunk, 0))
            Status.PAUSED -> {
                jumpTo(SpeechText.Spot(chunk, 0))
                resume()
            }
            Status.PREPARING, Status.IDLE -> return false
        }
        return true
    }

    /** Back to the start of the paragraph being read (or the one before, if it just began). */
    fun previousParagraph() {
        val s = _state.value
        if (!s.isActive || chunks.isEmpty()) return
        val at = recentBack() ?: SpeechText.Spot(s.position, if (s.status == Status.PAUSED) resumeOffset else spokenOffset)
        backTo(SpeechText.previousParagraph(chunkParagraph, chunkStart, at))
    }

    /** On to the next paragraph; past the last one, to whatever comes next ([onFinished]). */
    fun nextParagraph() {
        val s = _state.value
        if (!s.isActive || chunks.isEmpty()) return
        val next = SpeechText.nextParagraph(chunkParagraph, SpeechText.Spot(s.position, 0))
        if (next != null) {
            jumpTo(next)
        } else {
            session++
            halt()
            finished()
        }
    }

    /**
     * Moves reading to character [chars] of this text (a progress bar was dragged), from
     * the start of the sentence there.
     */
    fun seekToChar(chars: Int) {
        val s = _state.value
        if (!s.isActive || chunks.isEmpty()) return
        val i = chunkCharStart.indexOfLast { it <= chars }.coerceAtLeast(0)
        val local = (chars - chunkCharStart[i]).coerceIn(0, chunks[i].length)
        jumpTo(SpeechText.Spot(i, SpeechText.resumePoint(chunks[i], local)))
    }

    /** Reading moves to [spot]: speaking from there, or (paused) ready to resume there. */
    // Where the last "back" went, and when. Another back soon after goes on from there to
    // the sentence or paragraph before, however much has been read since: without this,
    // a second tap had to land within the first few characters or it only restarted the
    // same sentence again.
    private var lastBackSpot: SpeechText.Spot? = null
    private var lastBackAt = 0L

    private fun recentBack(): SpeechText.Spot? =
        lastBackSpot?.takeIf { SystemClock.elapsedRealtime() - lastBackAt < BACK_AGAIN_MS }

    private fun backTo(spot: SpeechText.Spot) {
        jumpTo(spot)
        lastBackSpot = spot
        lastBackAt = SystemClock.elapsedRealtime()
    }

    private fun jumpTo(spot: SpeechText.Spot) {
        lastBackSpot = null // any other move starts afresh
        val s = _state.value
        when (s.status) {
            Status.SPEAKING -> if (engineReady) {
                session++
                halt()
                speakFrom(spot.chunk, spot.offset)
            }
            Status.PAUSED -> {
                resumeOffset = spot.offset
                spokenOffset = spot.offset
                _state.update { at(it, spot.chunk, spot.offset) }
            }
            Status.PREPARING, Status.IDLE -> Unit
        }
    }

    /** The last part was read: carry on with whatever [onFinished] starts, or stop. */
    private fun finished() {
        val started = try {
            onFinished?.invoke() == true
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't go on after the end", e)
            false
        }
        if (!started) {
            session++
            _state.value = State()
            releaseLater(RELEASE_IDLE_MS)
        }
    }

    /**
     * Pauses, also while reading is still starting (the engine waking up, a new chapter
     * being set up): the lock screen shows Pause then too, and ignoring it there left
     * the player reading on as if Pause did nothing.
     */
    fun pause() = synchronized(control) {
        val s = _state.value
        resumeOffset = when (s.status) {
            Status.SPEAKING -> currentResumePoint(s.position)
            Status.PREPARING -> {
                pendingStart = null // the engine is still starting: don't begin when it's ready
                startingAt
            }
            else -> return
        }
        session++ // the stop below triggers callbacks we don't want to act on
        halt()
        _state.update { it.copy(status = Status.PAUSED) }
        releaseLater(RELEASE_PAUSED_MS)
    }

    /** Continues from the sentence (or word) that was interrupted. */
    fun resume() = synchronized(control) {
        val s = _state.value
        if (s.status != Status.PAUSED) return
        session++
        _state.update { it.copy(status = Status.PREPARING) }
        val offset = resumeOffset
        startingAt = offset
        withEngine { speakFrom(s.position, offset) }
    }

    fun stop() = synchronized(control) {
        session++
        pendingStart = null
        halt()
        _state.value = State()
        releaseLater(RELEASE_IDLE_MS)
    }

    fun faster() = setRate(SpeechRate.faster(_rate.value))

    fun slower() = setRate(SpeechRate.slower(_rate.value))

    private fun setRate(value: Float) {
        if (value == _rate.value) return
        _rate.value = value
        prefs.edit().putFloat(SpeechRate.key(_state.value.language), value).apply()
        // Engines apply a new rate only to text queued after it, so re-queue from the
        // sentence being read (or the word, in a very long sentence) at the new speed.
        val s = _state.value
        if (s.status == Status.SPEAKING && engineReady) {
            val offset = currentResumePoint(s.position)
            session++
            halt()
            speakFrom(s.position, offset)
        }
    }

    /**
     * Reads on in language [lang] (a voice id) at its own speed, from the current
     * sentence, and remembers the choice for this source (the book).
     */
    fun setLanguage(lang: String) {
        val s = _state.value
        if (!s.isActive || lang == s.language || TtsLanguages.byId(lang) == null) return
        sourceKey?.let { prefs.edit().putString(KEY_LANG_PREFIX + it, lang).apply() }
        locale = localeFor(lang)
        _rate.value = rateFor(lang)
        _state.update { it.copy(language = lang) }
        when (s.status) {
            Status.SPEAKING -> if (engineReady) {
                val offset = currentResumePoint(s.position)
                session++
                halt()
                speakFrom(s.position, offset)
            }
            // Paused or starting: the new locale applies when speech (re)starts.
            Status.PAUSED, Status.PREPARING, Status.IDLE -> Unit
        }
    }

    private fun localeFor(lang: String): Locale = TtsLanguages.byId(lang)?.locale ?: Locale.US

    /**
     * The languages to choose from: those turned on that have a voice on this phone
     * (all turned on while that isn't known yet), in [TtsLanguages.ALL] order.
     */
    fun readingLanguages(): List<String> {
        val on = enabledLanguages()
        val known = _voices.value
        val usable = TtsLanguages.ALL.map { it.id }.filter { it in on && (known == null || it in known) }
        return usable.ifEmpty { TtsLanguages.ALL.map { it.id }.filter { it in on }.ifEmpty { listOf("en") } }
    }

    /** The language of [text] among those to choose from (a base code like "pt"), or null. */
    fun guessLanguage(text: String): String? {
        val bases = readingLanguages().map { it.substringBefore('-') }.toSet()
        return bases.singleOrNull() ?: LanguageGuess.guess(text, bases)
    }

    /** Asks the speech engine which voices this phone has (result in [voices]). */
    fun checkVoices() {
        if (engineReady) updateVoices() else startEngine()
        // Asked from Options: no need to keep the engine once that's answered.
        if (_state.value.status == Status.IDLE) releaseLater(RELEASE_IDLE_MS)
    }

    private fun updateVoices() {
        val engine = tts ?: return
        // Installed voices only: engines also list voices they'd still have to download.
        val installed = try {
            engine.voices.orEmpty()
                .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                .map { it.locale }
        } catch (e: Exception) {
            null
        }
        _voices.value = TtsLanguages.ALL.filter { lang ->
            if (installed != null) {
                installed.any { v ->
                    v.language == lang.locale.language && (!lang.needsCountry || v.country == lang.locale.country)
                }
            } else {
                // No voice list from this engine: ask per language instead.
                val result = try {
                    engine.isLanguageAvailable(lang.locale)
                } catch (e: Exception) {
                    TextToSpeech.LANG_NOT_SUPPORTED
                }
                result >= if (lang.needsCountry) TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_AVAILABLE
            }
        }.map { it.id }.toSet()
        Log.d(TAG, "Voices on this phone: ${_voices.value}")
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun withEngine(action: () -> Unit) {
        main.removeCallbacks(release)
        val engine = tts
        if (engine != null && engineReady) {
            action()
            return
        }
        pendingStart = action
        if (engine != null) return // still initializing
        startEngine()
    }

    /** Creates the engine (once); runs [pendingStart] when it's ready. */
    private fun startEngine() {
        if (tts != null) return
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engineReady = true
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(listener)
                updateVoices()
                synchronized(control) {
                    pendingStart?.invoke()
                    pendingStart = null
                }
            } else {
                tts = null
                pendingStart = null
                fail("Text-to-speech isn't available on this device")
            }
        }
    }

    private fun currentResumePoint(index: Int): Int =
        chunks.getOrNull(index)?.let { SpeechText.resumePoint(it, spokenOffset) } ?: 0

    /** Queues chunk [index] from character [offset], then all following chunks. */
    private fun speakFrom(index: Int, offset: Int = 0) {
        val engine = tts ?: return
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            val name = TtsLanguages.byId(_state.value.language)?.name
                ?: locale.getDisplayLanguage(Locale.ENGLISH)
            fail("No $name voice installed. Add one in Android Settings › Text-to-speech.")
            return
        }
        engine.setSpeechRate(_rate.value)
        val run = session
        // Nothing left in this chunk (interrupted on its last word): start at the next.
        var first = index
        var start = offset
        if (chunks.getOrNull(first)?.substring(start.coerceAtMost(chunks[first].length))?.isBlank() == true) {
            first++
            start = 0
        }
        if (first >= chunks.size) {
            finished()
            return
        }
        spokenOffset = start
        Log.d(TAG, "Reading part ${first + 1}/${chunks.size} from character $start of ${chunks[first].length}")
        val pause = paragraphPauseMs()
        val language = _state.value.language
        val quoted = quoteVoice()
        // Pieces of a few sentences (the first one short, so the voice starts soon), with a
        // breath after each paragraph; cut at quotes when they get their own voice.
        val runs = (first until chunks.size).flatMap { i ->
            val text = chunks[i]
            val starts = SpeechText.pieceStarts(text, if (i == first) start else 0, FIRST_PIECE, PIECE)
            val quotes = if (quoted) SpeechText.quotes(text) else emptyList()
            starts.flatMapIndexed { j, from ->
                val end = starts.getOrElse(j + 1) { text.length }
                val pauseAfter = if (j == starts.lastIndex) SpeechText.pauseAfter(chunkParagraph, i, pause).toLong() else 0L
                val cuts = SpeechText.splitAtQuotes(from, end, quotes)
                cuts.mapIndexed { k, (s, e, q) ->
                    Run(i, s, SpeechText.spoken(text.substring(s, e), language), q, if (k == cuts.lastIndex) pauseAfter else 0L)
                }
            }
        }
        val parts = withQuoteVoice(runs)
        if (parts.isEmpty()) {
            finished()
            return
        }
        // QUEUE_FLUSH drops anything an earlier run still had queued (the old run stops
        // asking for more first).
        audio.stop()
        engine.stop()
        audio.start(run, parts) { part, file ->
            // The engine takes the pitch with each request, so quotes can have their own.
            engine.setPitch(part.pitch)
            engine.synthesizeToFile(part.text, null, file, part.id(run)) == TextToSpeech.SUCCESS
        }
        _state.update { at(it.copy(status = Status.SPEAKING), first, start) }
    }

    /** Text of chunk [index] from character [from], all quoted or all not, then [pauseMs] of silence. */
    private data class Run(val index: Int, val from: Int, val spoken: SpeechText.Spoken, val quoted: Boolean, val pauseMs: Long)

    /**
     * [runs] as parts for the engine, blank ones left out (their pause goes to the part
     * before). Quotes are read a little higher ([QUOTE_PITCH]), with a short pause
     * ([QUOTE_PAUSE_MS]) after them. Before them only [QUOTE_LEAD_MS] (less than
     * between other pieces): the engine already ends the text before a quote with a
     * little silence, and more sounded too long.
     */
    private fun withQuoteVoice(runs: List<Run>): List<SpeechAudio.Part> {
        val kept = mutableListOf<Run>()
        for (r in runs) {
            if (r.spoken.text.isNotBlank()) {
                kept += r
            } else if (kept.isNotEmpty()) {
                val last = kept.removeAt(kept.lastIndex)
                kept += last.copy(pauseMs = maxOf(last.pauseMs, r.pauseMs))
            }
        }
        return kept.mapIndexed { k, r ->
            val quotePause = if (r.quoted) QUOTE_PAUSE_MS else 0L
            SpeechAudio.Part(
                r.index, r.from, r.spoken.text,
                pauseAfterMs = maxOf(r.pauseMs, quotePause),
                pitch = if (r.quoted) QUOTE_PITCH else 1f,
                original = r.spoken::original,
                leastSilenceMs = if (r.quoted) QUOTE_LEAD_MS else null,
            )
        }
    }

    /** [s] positioned at character [offset] of chunk [index]. */
    private fun at(s: State, index: Int, offset: Int): State {
        val paragraph = chunkParagraph.getOrElse(index) { 0 }
        val inParagraph = chunkStart.getOrElse(index) { 0 } + offset
        val progress = (inParagraph.toFloat() / paragraphLength.getOrElse(paragraph) { 1 }).coerceIn(0f, 1f)
        return s.copy(
            position = index, paragraph = paragraph, paragraphProgress = progress, paragraphOffset = inParagraph,
            charsDone = chunkCharStart.getOrElse(index) { 0 } + offset,
        )
    }

    private fun fail(message: String) {
        session++
        _state.value = State(error = message)
        releaseLater(RELEASE_IDLE_MS)
    }

    private companion object {
        const val TAG = "ArticleSpeaker"
        /** How soon another "back" must come to keep stepping back, not restart. */
        const val BACK_AGAIN_MS = 3000L
        const val PREFS = "speech"
        const val KEY_RATE = "rate"

        /** The engine is released this long after reading stops, or after a pause. */
        const val RELEASE_IDLE_MS = 60_000L
        const val RELEASE_PAUSED_MS = 10 * 60_000L

        /** Characters in the first piece made into audio after a (re)start, and in the others. */
        const val FIRST_PIECE = 1
        const val PIECE = 400
        /** The voice's pitch for quotes, when they get their own voice (1 = normal). */
        const val QUOTE_PITCH = 1.2f
        /** Silence after a quote, in ms. */
        const val QUOTE_PAUSE_MS = 200L
        /** The least silence before a quote, in ms (120 between other pieces sounded a little long). */
        const val QUOTE_LEAD_MS = 60L
        const val KEY_LANG_PREFIX = "lang:"
    }

    /** The engine writing pieces to files: passed on to [audio], which plays them. */
    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onBeginSynthesis(utteranceId: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
            audio.began(utteranceId, sampleRateInHz)
        }

        /** Text[start, end) of this piece is at audio frame [frame]. */
        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            audio.word(utteranceId, start, frame)
        }

        override fun onDone(utteranceId: String?) {
            audio.written(utteranceId)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            audio.error(utteranceId, "Text-to-speech stopped with an error")
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            audio.error(utteranceId, "Text-to-speech stopped with an error ($errorCode)")
        }
    }
}
