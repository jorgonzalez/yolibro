package com.yolibro.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * Plays speech in our own process: the speech engine writes each piece of text to a
 * WAV file ([Part]), a couple of pieces ahead, and this plays them in order.
 *
 * Why: Android sends headphone, car and watch media buttons to the app that last
 * played sound. When the engine spoke for us, that was the engine (or whichever app
 * played before it), so the buttons didn't reach our media session.
 *
 * Where the voice is comes from the engine's word marks (onRangeStart gives each
 * word's audio frame), matched against the player's position; engines without them
 * get an estimate by time. Everything here runs on the main thread; the engine's
 * callbacks are posted to it.
 *
 * The pause before each piece (a paragraph's pause, or a short one) is silence written
 * at the start of its file, not a wait between players: when nothing played for a
 * moment, the sound output took a while to wake and cut the first word.
 */
internal class SpeechAudio(context: Context, private val events: Events) {

    interface Events {
        /** Run [run] is speaking chunk [index] at character [offset] (a piece started or a word went by). */
        fun at(run: Int, index: Int, offset: Int)

        /** The last piece of run [run] has been played (called off the main thread). */
        fun ended(run: Int)

        fun failed(run: Int, message: String)
    }

    /** A piece of chunk [index] starting at character [from] of it; [text] is what the engine reads. */
    class Part(val index: Int, val from: Int, val text: String, val pauseAfterMs: Long) {
        fun id(run: Int) = "$run:$index:$from"
    }

    private class Audio(val file: File, val padMs: Long) {
        var sampleRate = 0
        var done = false
        /** The engine's word marks, as it gives them: (start, frame). */
        val marks = ArrayList<Pair<Int, Int>>()
        /** (audio frame, character offset) of each word once checked; null: not usable. */
        var words: List<Pair<Int, Int>>? = null
        /** Silence at the start of the file actually added (0 if the file couldn't be read). */
        var silenceMs = 0L
    }

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    /** For the word poll only: [halt] clears it. */
    private val timers = Handler(Looper.getMainLooper())
    private val background = Executors.newSingleThreadExecutor()
    private val dir = File(appContext.cacheDir, "speech")
    private val wakeLock = (appContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yolibro:speech")
        .apply { setReferenceCounted(false) }

    private var run = NONE
    private var parts: List<Part> = emptyList()
    private var synthesize: (Part, File) -> Boolean = { _, _ -> false }
    private val audio = HashMap<Int, Audio>()
    private val byId = HashMap<String, Int>()
    /** The next piece to ask the engine for. */
    private var requested = 0
    /** The piece playing, or waiting for its audio; -1 during the lead-in silence. */
    private var current = -1
    private var waiting = false
    private var player: MediaPlayer? = null
    private var lastOffset = -1

    /**
     * Starts run [run]: [parts] in order, after a short silence (so Bluetooth outputs are
     * awake when the first word comes). [synthesize] asks the engine to write a part to a
     * file under the part's id; false if it refused.
     */
    fun start(run: Int, parts: List<Part>, synthesize: (Part, File) -> Boolean) = onMain {
        halt()
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        this.run = run
        this.parts = parts
        this.synthesize = synthesize
        wakeLock.acquire(WAKE_MS)
        requestMore()
        current = -1
        playFile(leadIn(), onDone = { advance(0) })
    }

    /** Stops playing and forgets the run; the engine's late callbacks are ignored. */
    fun stop() = onMain {
        halt()
        run = NONE
        dir.listFiles()?.forEach { it.delete() }
    }

    // Engine callbacks (any thread).

    fun began(id: String?, sampleRate: Int) = onMain { find(id)?.sampleRate = sampleRate }

    fun word(id: String?, start: Int, frame: Int) = onMain { find(id)?.marks?.add(start to frame) }

    fun written(id: String?) = onMain {
        val k = byId[id] ?: return@onMain
        val a = audio[k] ?: return@onMain
        val marks = ArrayList(a.marks)
        val length = parts[k].text.length
        background.execute {
            // Read the file, put the pause in front of the speech, and check the word marks.
            var words: List<Pair<Int, Int>>? = null
            var silenceMs = 0L
            var rate = a.sampleRate
            try {
                val bytes = a.file.readBytes()
                val f = Wav.format(bytes)
                if (f != null) {
                    rate = f.sampleRate
                    val padded = if (a.padMs > 0) Wav.withSilenceFirst(bytes, a.padMs) else null
                    val shift = if (padded != null) {
                        a.file.writeBytes(padded)
                        silenceMs = a.padMs
                        Wav.silenceFrames(rate, a.padMs)
                    } else 0
                    words = SpeechMarks.words(marks, length, rate, f.frames.toLong())?.map { (frame, offset) -> frame + shift to offset }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read ${a.file.name}", e)
            }
            onMain {
                if (audio[k] !== a) return@onMain
                a.sampleRate = rate
                a.words = words
                a.silenceMs = silenceMs
                a.done = true
                if (waiting && k == current) advance(k)
            }
        }
    }

    fun error(id: String?, message: String) = onMain {
        if (byId[id] != null) {
            val r = run
            halt()
            events.failed(r, message)
        }
    }

    private fun find(id: String?): Audio? = byId[id]?.let { audio[it] }

    /** Asks for pieces up to [AHEAD] past the one playing. */
    private fun requestMore() {
        while (requested < parts.size && requested <= current.coerceAtLeast(0) + AHEAD) {
            val k = requested++
            val part = parts[k]
            val pause = if (k == 0) 0L else parts[k - 1].pauseAfterMs
            val a = Audio(File(dir, "$run-$k.wav"), pause.coerceAtLeast(MIN_SILENCE_MS))
            audio[k] = a
            byId[part.id(run)] = k
            if (!synthesize(part, a.file)) {
                val r = run
                halt()
                events.failed(r, "Text-to-speech couldn't make the audio")
                return
            }
        }
    }

    /** Plays piece [k] once its audio is ready. */
    private fun advance(k: Int) {
        current = k
        requestMore()
        val a = audio[k] ?: return
        if (!a.done) {
            waiting = true
            return
        }
        waiting = false
        val part = parts[k]
        lastOffset = -1
        wakeLock.acquire(WAKE_MS)
        playFile(a.file, onDone = {
            if (lastOffset == -1) events.at(run, part.index, part.from)
            a.file.delete()
            audio.remove(k)
            val r = run
            if (k == parts.lastIndex) {
                halt()
                background.execute { events.ended(r) }
            } else {
                advance(k + 1)
            }
        })
        timers.post(poll)
    }

    private fun playFile(file: File, onDone: () -> Unit) {
        releasePlayer()
        val r = run
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            p.setWakeMode(appContext, PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(file.path)
            p.setOnCompletionListener { if (run == r && player === p) onDone() }
            p.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "Player error $what/$extra")
                if (run == r && player === p) {
                    halt()
                    events.failed(r, "Couldn't play the speech")
                }
                true
            }
            p.prepare()
            player = p
            p.start()
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't play ${file.name}", e)
            p.release()
            halt()
            events.failed(r, "Couldn't play the speech")
        }
    }

    /** Reports the word being heard, a few times a second. */
    private val poll = object : Runnable {
        override fun run() {
            val p = player ?: return
            val k = current
            val a = audio[k] ?: return
            val part = parts.getOrNull(k) ?: return
            val ms = try {
                p.currentPosition.toLong()
            } catch (e: IllegalStateException) {
                return
            }
            if (ms < a.silenceMs) {
                // Still in the pause before this piece: the previous one is what was heard last.
                timers.postDelayed(this, POLL_MS)
                return
            }
            val total = (p.duration.toLong() - a.silenceMs).takeIf { it > 0 } ?: 1L
            val words = a.words
            val offset = if (words != null) {
                words.lastOrNull { it.first * 1000L / a.sampleRate <= ms }?.second ?: 0
            } else {
                // No usable word marks from this engine: estimate by time.
                (part.text.length * (ms - a.silenceMs) / total).toInt().coerceIn(0, part.text.length)
            }
            if (offset != lastOffset) {
                lastOffset = offset
                events.at(run, part.index, part.from + offset.coerceAtMost(part.text.length))
            }
            timers.postDelayed(this, POLL_MS)
        }
    }

    private fun halt() {
        timers.removeCallbacksAndMessages(null)
        releasePlayer()
        audio.clear()
        byId.clear()
        requested = 0
        waiting = false
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun releasePlayer() {
        player?.let {
            player = null
            try {
                it.stop()
            } catch (e: IllegalStateException) {
                // Not started.
            }
            it.release()
        }
    }

    /** A short silent WAV (16-bit mono), made once. */
    private fun leadIn(): File {
        val file = File(appContext.cacheDir, "lead-in.wav")
        if (file.length() > 44) return file
        val rate = 16_000
        val samples = (rate * LEAD_IN_MS / 1000).toInt()
        val data = samples * 2
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2)
            putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data)
        }.array()
        file.writeBytes(header + ByteArray(data))
        return file
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action)
    }

    private companion object {
        const val TAG = "SpeechAudio"
        const val NONE = Int.MIN_VALUE
        /** Pieces made ahead of the one playing. */
        const val AHEAD = 2
        const val POLL_MS = 150L
        /** Silence before speech (re)starts, so its first word isn't clipped. */
        const val LEAD_IN_MS = 250L
        /** The least silence at the start of each piece, so a slow start of the player only cuts silence. */
        const val MIN_SILENCE_MS = 120L
        /** Held while speaking (renewed every piece), so pauses between pieces don't let the CPU sleep. */
        const val WAKE_MS = 10 * 60_000L
    }
}
