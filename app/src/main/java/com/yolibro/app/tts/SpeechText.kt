package com.yolibro.app.tts

import java.util.Locale

/** Text preparation for read-aloud: chunking and where to resume. */
object SpeechText {

    /**
     * "es" or "en" for [text], or null when it can't tell (see [LanguageGuess], which
     * handles any set of read-aloud languages).
     */
    fun guessLanguage(text: String): String? = LanguageGuess.guess(text, setOf("es", "en"))

    private val SENTENCE_END = Regex("(?<=[.!?…»”\"])\\s+")

    /**
     * Splits paragraphs into speakable chunks of at most [maxChars] (TTS engines cap
     * the input length). Paragraphs stay whole when they fit; longer ones are split at
     * sentence ends, and as a last resort at spaces.
     */
    fun chunks(paragraphs: List<String>, maxChars: Int = 3_000): List<String> {
        val out = mutableListOf<String>()
        for (p in paragraphs) {
            if (p.length <= maxChars) {
                out += p
                continue
            }
            val current = StringBuilder()
            for (sentence in p.split(SENTENCE_END).flatMap { hardSplit(it, maxChars) }) {
                if (current.isNotEmpty() && current.length + 1 + sentence.length > maxChars) {
                    out += current.toString()
                    current.clear()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            }
            if (current.isNotEmpty()) out += current.toString()
        }
        return out
    }

    /**
     * Where to continue reading [text] after an interruption (speed change, pause) at
     * character [offset]: the start of the sentence being read, so the listener hears
     * it whole; but if that is more than [maxBack] characters back (a very long
     * sentence), the start of the current word instead.
     */
    fun resumePoint(text: String, offset: Int, maxBack: Int = 150): Int {
        val o = offset.coerceIn(0, text.length)
        var sentenceStart = 0
        for (m in SENTENCE_END.findAll(text)) {
            val next = m.range.last + 1
            if (next <= o) sentenceStart = next else break
        }
        if (o - sentenceStart <= maxBack) return sentenceStart
        var word = o
        while (word > 0 && !text[word - 1].isWhitespace()) word--
        return word
    }

    /** Where each sentence of [text] starts (always 0 first). */
    fun sentenceStarts(text: String): List<Int> =
        listOf(0) + SENTENCE_END.findAll(text).map { it.range.last + 1 }.filter { it < text.length }

    /** A place in a list of chunks: chunk index and character offset in it. */
    data class Spot(val chunk: Int, val offset: Int)

    /**
     * Where "back" goes from [at]: the start of the sentence being read, or, when that
     * sentence has only just started (within [restartChars] characters), the start of
     * the one before it (possibly in the previous chunk). Like a music player's ⏮.
     */
    fun previousSentence(chunks: List<String>, at: Spot, restartChars: Int = 12): Spot {
        val text = chunks.getOrNull(at.chunk) ?: return at
        val starts = sentenceStarts(text)
        val current = starts.lastOrNull { it <= at.offset } ?: 0
        if (at.offset - current > restartChars) return Spot(at.chunk, current)
        val before = starts.lastOrNull { it < current }
        if (before != null) return Spot(at.chunk, before)
        // First sentence of the chunk: the last one of the chunk before, if any.
        val prev = at.chunk - 1
        if (prev < 0) return Spot(at.chunk, 0)
        return Spot(prev, sentenceStarts(chunks[prev]).last())
    }

    /** Where "forward" goes from [at]: the next sentence's start; null past the last one. */
    fun nextSentence(chunks: List<String>, at: Spot): Spot? {
        val text = chunks.getOrNull(at.chunk) ?: return null
        sentenceStarts(text).firstOrNull { it > at.offset }?.let { return Spot(at.chunk, it) }
        return if (at.chunk + 1 < chunks.size) Spot(at.chunk + 1, 0) else null
    }

    /**
     * Where "previous paragraph" goes from [at], given each chunk's paragraph
     * ([chunkParagraph]) and where in it the chunk starts ([chunkStart]): the start of the
     * paragraph being read, or, within [restartChars] of its start, the start of the one
     * before.
     */
    fun previousParagraph(chunkParagraph: IntArray, chunkStart: IntArray, at: Spot, restartChars: Int = 12): Spot {
        val p = chunkParagraph.getOrNull(at.chunk) ?: return at
        val inParagraph = chunkStart[at.chunk] + at.offset
        val target = if (inParagraph > restartChars) p else chunkParagraph.filter { it < p }.maxOrNull() ?: p
        return Spot(chunkParagraph.indexOfFirst { it == target }, 0)
    }

    /** Where "next paragraph" goes from [at]: the next paragraph's start; null past the last one. */
    fun nextParagraph(chunkParagraph: IntArray, at: Spot): Spot? {
        val p = chunkParagraph.getOrNull(at.chunk) ?: return null
        val next = chunkParagraph.indexOfFirst { it > p }
        return if (next >= 0) Spot(next, 0) else null
    }

    /**
     * The silence (ms) to leave after chunk [i]: [pauseMs] where a paragraph ends, twice
     * that after the title (paragraph 0), none inside a paragraph or after the last chunk.
     */
    fun pauseAfter(chunkParagraph: IntArray, i: Int, pauseMs: Int): Int {
        if (pauseMs <= 0 || i + 1 >= chunkParagraph.size) return 0
        if (chunkParagraph[i + 1] == chunkParagraph[i]) return 0
        return if (chunkParagraph[i] == 0) pauseMs * 2 else pauseMs
    }

    private fun hardSplit(s: String, max: Int): List<String> {
        if (s.length <= max) return listOf(s)
        val parts = mutableListOf<String>()
        var rest = s
        while (rest.length > max) {
            val cut = rest.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
            parts += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) parts += rest
        return parts
    }
}
