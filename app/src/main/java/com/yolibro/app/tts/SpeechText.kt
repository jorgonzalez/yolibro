package com.yolibro.app.tts

import java.util.Locale

/** Text preparation for read-aloud: chunking and where to resume. */
object SpeechText {

    /**
     * "es" or "en" for [text], or null when it can't tell (see [LanguageGuess], which
     * handles any set of read-aloud languages).
     */
    fun guessLanguage(text: String): String? = LanguageGuess.guess(text, setOf("es", "en"))

    /** Where a sentence ends: after . ! ? … or a closing quote, but not after an initial ([INITIAL_DOT]). */
    private val SENTENCE_END = Regex("(?<=[.!?…»”\"])(?<!(?:^|[\\s“\"«(])\\p{Lu}\\.)\\s+")

    /**
     * The dot of an initial in a name: the "W." of "George W. Bush", each of
     * "J. R. R. Tolkien" (a single capital letter after a space or an opening quote, a
     * dot, then a capital). Not the end of "B.C." or "72'W.", which can end a sentence.
     */
    private val INITIAL_DOT = Regex("(?<=(?:^|[\\s“\"«(])\\p{Lu})\\.(?=\\s+\\p{Lu})")

    /**
     * Spanish titles before a name, written short, and said in full for a Spanish voice
     * ("la Sra. García" → "la señora García"), so there's no pause at their dot.
     */
    private val SPANISH_TITLES = mapOf(
        "Sr" to "señor", "Sra" to "señora", "Srta" to "señorita", "Sres" to "señores",
        "Srs" to "señores", "Sras" to "señoras", "Dr" to "doctor", "Dra" to "doctora",
        "Dres" to "doctores", "Dña" to "doña", "Ud" to "usted", "Uds" to "ustedes",
        "Vd" to "usted", "Vds" to "ustedes", "Prof" to "profesor", "Profa" to "profesora",
        "Excmo" to "excelentísimo", "Excma" to "excelentísima", "Ilmo" to "ilustrísimo",
        "Ilma" to "ilustrísima", "Gral" to "general", "Pdte" to "presidente", "Pdta" to "presidenta",
    )

    /** A Spanish title and its dot, before a space. */
    private val SPANISH_TITLE = Regex("(?<![\\p{L}\\p{N}])(${SPANISH_TITLES.keys.joinToString("|")})\\.(?=\\s)")

    /**
     * Titles and similar abbreviations whose full stop doesn't end a sentence ("Mr.
     * Deckard", "la Sra. Pérez"), in the read-aloud languages' most common forms.
     */
    private val TITLES = setOf(
        "mr", "mrs", "ms", "mx", "dr", "prof", "rev", "sgt", "capt", "lt", "col", "gen", "gov",
        "sen", "rep", "st", "mt", "messrs", "jr", "sr", "sra", "srta", "sres", "dra", "ud", "uds",
        "mme", "mlle", "hr", "fr", "frau",
    ) + SPANISH_TITLES.keys.map { it.lowercase() }

    /** Whether the full stop just before [at] in [text] belongs to a title ("Mr."). */
    private fun afterTitle(text: String, at: Int): Boolean {
        val dot = at - 1
        if (dot < 1 || text[dot] != '.') return false
        var start = dot
        while (start > 0 && text[start - 1].isLetter()) start--
        return start < dot && text.substring(start, dot).lowercase() in TITLES
    }

    /**
     * Where sentences end in [text]: the spaces after their final punctuation, but not
     * after a title, and not before a lowercase word ("the U.S. government", "a.m. and",
     * "Pero... no"): a new sentence starts with a capital, so those are inside one.
     */
    private fun sentenceBreaks(text: String): Sequence<IntRange> =
        SENTENCE_END.findAll(text).map { it.range }
            .filterNot { afterTitle(text, it.first) || text.getOrNull(it.last + 1)?.isLowerCase() == true }

    private fun splitSentences(text: String): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        for (r in sentenceBreaks(text)) {
            out += text.substring(start, r.first)
            start = r.last + 1
        }
        out += text.substring(start)
        return out
    }

    /** English titles the voice should read as words, without a sentence's pause. */
    private val SPOKEN_TITLES =
        Regex("\\b(Mr|Mrs|Ms|Mx|Dr|Prof|Rev|Sgt|Capt|Lt|Col|Gen|Gov|Sen|Rep|St|Mt|Messrs)\\.(?=\\s+\\p{Lu})")

    /**
     * [text] as handed to the voice in [language]: in English, the full stop after a title
     * before a name ("Mr. Deckard") becomes a space, so the voice reads "Mister Deckard"
     * without stopping as if a sentence ended; in every language, capital words that
     * read as words are said, not spelled (see [sayCapitals]), and the dot after an
     * initial ("George W. Bush") is dropped, so there's no pause there, and "[...]" /
     * "(…)" marks of cut text are left out, and a drawn-out sound run into a word
     * ("Awwwright") is split off it ([DRAWN_OUT]). List marks ("5) Am Ende", "b) ...") get a
     * small pause (see [pauseAfterListMarks]). Same length as [text],
     * so the offsets the engine reports still point into the text on screen.
     */
    fun forSpeech(text: String, language: String): String {
        val titled = if (language.substringBefore('-') != "en") text else SPOKEN_TITLES.replace(text) { "${it.groupValues[1]} " }
        val spoken = sayCapitals(titled, language).replace(INITIAL_DOT, " ").replace(CUT_MARK) { " ".repeat(it.value.length) }
            .replace(DRAWN_OUT) { it.value.dropLast(1) + "-" }
        return pauseAfterListMarks(spoken)
    }

    /**
     * Text as handed to the voice, which may differ in length from the text on screen
     * ("kWh" said in words), and where each of its characters came from there.
     */
    class Spoken internal constructor(val text: String, private val origin: IntArray?) {
        /** The offset in the text on screen of [offset] in [text]; a respelled word maps to its start. */
        fun original(offset: Int): Int = origin?.get(offset.coerceIn(0, text.length)) ?: offset.coerceIn(0, text.length)
    }

    /**
     * [text] as handed to the voice in [language] ([forSpeech]), with energy units said
     * in words ([unitWords]), Italian names spelled the way they sound
     * ([ItalianNames]), the silent h of Spanish "hacha" left out ([spanishSilentH]) and
     * Spanish titles said in full ([spanishTitles]),
     * and the way back to [text]'s offsets.
     */
    fun spoken(text: String, language: String): Spoken =
        respell(
            forSpeech(text, language),
            unitWords(text, language) + ItalianNames.respellings(text, language) + spanishSilentH(text, language) +
                spanishTitles(text, language),
        )

    /**
     * For a Spanish voice, [SPANISH_TITLES] said in full, as ranges of [text]: "Sra." →
     * "señora", "Señora" at the start of a sentence. A title at the very end of [text] stays.
     */
    private fun spanishTitles(text: String, language: String): List<Pair<IntRange, String>> {
        if (language.substringBefore('-') != "es") return emptyList()
        return SPANISH_TITLE.findAll(text).map { m ->
            val full = SPANISH_TITLES.getValue(m.groupValues[1])
            m.range to if (startsSentence(text, m.range.first)) full.replaceFirstChar { it.uppercaseChar() } else full
        }.toList()
    }

    /** Whether [at] starts a sentence of [text]: nothing, or only spaces after . ! ? … or a quote, before it. */
    private fun startsSentence(text: String, at: Int): Boolean {
        val before = text.substring(0, at).trimEnd()
        return before.isEmpty() || before.last() in ".!?…»”\"¿¡«“"
    }

    /**
     * Words starting with "hach" ("hacha", "hachazos"), whose h the Spanish voice says
     * like a j ("jachazos"), as it rightly does in "hachís". Not "hachís" and its forms.
     */
    private val SPANISH_HACH = Regex("(?<![\\p{L}\\p{N}])[Hh](?=[Aa][Cc][Hh])(?![Aa][Cc][Hh][IiÍí][Ss])(?=\\p{L}+(?![\\p{L}\\p{N}]))")

    /** For a Spanish voice, the silent h of [SPANISH_HACH] left out ("Hachazos" → "Achazos"), as ranges of [text]. */
    private fun spanishSilentH(text: String, language: String): List<Pair<IntRange, String>> {
        if (language.substringBefore('-') != "es") return emptyList()
        return SPANISH_HACH.findAll(text).map { m ->
            val next = text[m.range.first + 1]
            (m.range.first..m.range.first + 1) to if (m.value == "H") next.uppercase() else next.toString()
        }.toList()
    }

    /** kWh, MWh, GWh, TWh (any case of k, w, h); kW, MW, GW only after a number. */
    private val ENERGY_UNIT = Regex("(?<![\\p{L}\\p{N}])([kKMGT])([wW][hH]|W)(?![\\p{L}\\p{N}])")

    /** A number just before a unit ("5 ", "2,5", "1\u00A0"), and how it ends. */
    private val NUMBER_BEFORE = Regex("(\\d+(?:[.,]\\d+)?)[\\s\\u00A0]*$")

    /** Per language: the prefixes, then (singular, plural) of watt and of watt hour. */
    private class UnitNames(val prefixes: Map<Char, String>, val watt: Pair<String, String>, val wattHour: Pair<String, String>)

    private val UNIT_NAMES: Map<String, UnitNames> = mapOf(
        "es" to UnitNames(mapOf('k' to "kilo", 'M' to "mega", 'G' to "giga", 'T' to "tera"), "vatio" to "vatios", "vatio hora" to "vatios hora"),
        "en" to UnitNames(mapOf('k' to "kilo", 'M' to "mega", 'G' to "giga", 'T' to "tera"), "watt" to "watts", "watt hour" to "watt hours"),
        "de" to UnitNames(mapOf('k' to "Kilo", 'M' to "Mega", 'G' to "Giga", 'T' to "Tera"), "watt" to "watt", "wattstunde" to "wattstunden"),
        "it" to UnitNames(mapOf('k' to "chilo", 'M' to "mega", 'G' to "giga", 'T' to "tera"), "watt" to "watt", "wattora" to "wattora"),
        "fr" to UnitNames(mapOf('k' to "kilo", 'M' to "méga", 'G' to "giga", 'T' to "téra"), "watt" to "watts", "wattheure" to "wattheures"),
        "pt" to UnitNames(mapOf('k' to "quilo", 'M' to "mega", 'G' to "giga", 'T' to "tera"), "watt" to "watts", "watt-hora" to "watts-hora"),
        "nl" to UnitNames(mapOf('k' to "kilo", 'M' to "mega", 'G' to "giga", 'T' to "tera"), "watt" to "watt", "wattuur" to "wattuur"),
    )

    /**
     * Energy units in [text] said in words in [language] ("KWh" → "kilovatio hora"),
     * as ranges of [text] and their replacement: plural after a number other than 1,
     * singular after 1 or with no number ("el precio del kWh"). Voices spell them
     * otherwise ("K W H"). Languages without names here are left alone.
     */
    private fun unitWords(text: String, language: String): List<Pair<IntRange, String>> {
        val names = UNIT_NAMES[language.substringBefore('-')] ?: return emptyList()
        return ENERGY_UNIT.findAll(text).mapNotNull { m ->
            val prefix = names.prefixes[if (m.groupValues[1] == "K") 'k' else m.groupValues[1][0]] ?: return@mapNotNull null
            val hour = m.groupValues[2].length == 2
            val number = NUMBER_BEFORE.find(text.substring(0, m.range.first))?.groupValues?.get(1)
            if (!hour && (number == null || m.groupValues[1] == "T")) return@mapNotNull null
            val (one, many) = if (hour) names.wattHour else names.watt
            m.range to prefix + if (number == null || number == "1") one else many
        }.toList()
    }

    /**
     * [text] with each range in [changes] replaced by its string (overlaps after the
     * first are skipped), and the offsets back to [text].
     */
    internal fun respell(text: String, changes: List<Pair<IntRange, String>>): Spoken {
        if (changes.isEmpty()) return Spoken(text, null)
        val out = StringBuilder()
        val origin = ArrayList<Int>(text.length + 1)
        var at = 0
        for ((range, with) in changes.sortedBy { it.first.first }) {
            if (range.first < at) continue
            for (i in at until range.first) { out.append(text[i]); origin += i }
            for (c in with) { out.append(c); origin += range.first }
            at = range.last + 1
        }
        for (i in at until text.length) { out.append(text[i]); origin += i }
        origin += text.length
        return Spoken(out.toString(), origin.toIntArray())
    }

    /**
     * The ")" of a list mark ("5) Am Ende", "b) dann", "iv) zuletzt") becomes a comma,
     * so the voice stops briefly after the number instead of running it into the text.
     * A ")" that closes an earlier "(" ("(siehe Seite 5) und") is left alone.
     */
    private fun pauseAfterListMarks(text: String): String {
        val marks = LIST_MARK.findAll(text).toList()
        if (marks.isEmpty()) return text
        val out = StringBuilder(text)
        for (m in marks) {
            val at = m.range.first
            val before = text.substring(0, at)
            if (before.count { it == '(' } > before.count { it == ')' }) continue
            out.setCharAt(at, ',')
        }
        return out.toString()
    }

    /** The ")" after a list number or letter, at the start or after a space, before a space. */
    private val LIST_MARK = Regex("(?<=(?:^|\\s)(?:\\d{1,3}|\\p{L}|[ivxIVX]{1,4}))\\)(?=\\s)")

    /**
     * Voices spell out words in capitals ("N-A-T-O"). Capital words that read as a word
     * become "Nato", "Unesco", "Strasse"; ones that don't ("HTML", "PSOE", "ASML") and
     * short ones ("USA", "FBI") stay spelled. Inside a shouted line, a run of 2+ capital
     * words that mostly read as words ("WE HAVE GREAT FAITH IN YOU, CROWLEY"), every
     * word of 2+ letters is read as a word. In Spanish, also three-letter ones made of a
     * consonant and a diphthong ("FAI" → "Fai") or consonant, vowel, consonant ("PAC",
     * "PIB", "NIF"; not "VIH" or "SOS"), and an acronym said as a word with one
     * vowel gets an accent on it ("JONS" → "Jóns"), or the voice takes it for an English
     * name ("yons"). Keeps the length of [text].
     */
    private fun sayCapitals(text: String, language: String = ""): String {
        val spanish = language.substringBefore('-') == "es"
        val words = CAPS_WORD.findAll(text).toList()
        if (words.isEmpty()) return text
        val shouted = BooleanArray(words.size)
        var runStart = 0
        for (i in 1..words.size) {
            val joined = i < words.size &&
                text.substring(words[i - 1].range.last + 1, words[i].range.first).none { it.isLetter() }
            if (joined) continue
            if (i - runStart >= SHOUT_WORDS && mostlySayable(words.subList(runStart, i))) {
                for (k in runStart until i) shouted[k] = true
            }
            runStart = i
        }
        val out = StringBuilder(text)
        words.forEachIndexed { i, m ->
            val w = m.value
            val letters = w.count { it.isLetter() }
            val say = if (shouted[i]) {
                letters >= 2
            } else {
                letters >= 4 && w.all { it.isLetter() } && sayable(w) ||
                    spanish && (SPANISH_DIPHTHONG_WORD.matches(w) || SPANISH_SHORT_WORD.matches(w) && w != "SOS")
            }
            if (!say) return@forEachIndexed
            var lower = w[0] + w.substring(1).lowercase(Locale.ROOT)
            if (spanish && !shouted[i]) lower = withSpanishAccent(lower)
            if (lower.length == w.length) out.replace(m.range.first, m.range.last + 1, lower)
        }
        return out.toString()
    }

    /**
     * Whether a run of capital words is a shouted line rather than a list of acronyms
     * ("HTML, HTTPS, PSOE"): at least half its words of 4+ letters read as words.
     */
    private fun mostlySayable(run: List<MatchResult>): Boolean {
        val long = run.map { it.value }.filter { w -> w.length >= 4 && w.all { it.isLetter() } }
        return long.isNotEmpty() && long.count { sayable(it) } * 2 >= long.size
    }

    /** A Spanish three-letter acronym read as a word: a consonant and a diphthong ("FAI"). */
    private val SPANISH_DIPHTHONG_WORD = Regex("[B-DF-HJ-NP-TV-Z](?:AI|EI|OI|AU|EU)")

    /** A Spanish three-letter acronym read as a word: consonant, vowel, consonant, not a silent H ("PAC"). */
    private val SPANISH_SHORT_WORD = Regex("[B-DF-HJ-NP-TV-Z][AEIOU][B-DF-GJ-NP-TV-Z]")

    /** [word] with an acute accent on its vowel if it has exactly one ("Jons" → "Jóns"). */
    private fun withSpanishAccent(word: String): String {
        val vowels = word.withIndex().filter { it.value in "aeiouAEIOU" }
        if (vowels.size != 1 || word.any { it in "áéíóúÁÉÍÓÚ" }) return word
        val (at, v) = vowels[0]
        val accented = "áéíóúÁÉÍÓÚ"["aeiouAEIOU".indexOf(v)]
        return word.substring(0, at) + accented + word.substring(at + 1)
    }

    /**
     * A drawn-out "aww", "ohh" or "hmm" run into the word after it ("Awwwright",
     * "Ohhhkay"): three or more w, h or m after a letter, then at least three letters.
     * Its last letter becomes a hyphen ("Aww-right"), so the voice says the sound and
     * then the word instead of stumbling over one long word it doesn't know.
     */
    private val DRAWN_OUT = Regex("(?i)(?<=\\p{L})([hmw])\\1{2,}+(?=\\p{L}{3})")

    /** "[...]", "[…]", "(...)": text left out of a quote. */
    private val CUT_MARK = Regex("[\\[(]\\s*(?:\\.{3}|…)\\s*[\\])]")

    /** A word in capitals, apostrophes inside it included ("HASN'T"). */
    private val CAPS_WORD = Regex("(?<![\\p{L}\\p{N}])\\p{Lu}+(?:['’]\\p{Lu}+)*(?![\\p{L}\\p{N}])")
    private const val SHOUT_WORDS = 2
    private const val VOWELS = "AEIOUÁÉÍÓÚÀÈÌÒÙÂÊÎÔÛÄËÏÖÜY"

    /** Consonants a word can start with, in English, Spanish and German. */
    private val ONSETS = setOf(
        "BL", "BR", "CH", "CL", "CR", "DR", "FL", "FR", "GL", "GN", "GR", "KL", "KN", "KR",
        "PF", "PH", "PL", "PR", "SC", "SH", "SK", "SL", "SM", "SN", "SP", "ST", "SW", "TH",
        "TR", "TW", "WH", "WR", "ZW", "CHR", "PFL", "PFR", "PHR", "SCH", "SCR", "SHR", "SPL",
        "SPR", "STR", "THR", "SCHL", "SCHM", "SCHN", "SCHR", "SCHW",
    )

    /**
     * Whether a capital word reads as a word: it has vowels and consonants, starts
     * with a consonant cluster words can start with, and after that never has three
     * vowels or three consonants in a row (four in words of 6+ letters: "BEINGS",
     * "UNDERSTAND").
     */
    private fun sayable(w: String): Boolean {
        val lead = w.takeWhile { it !in VOWELS }
        if (lead.length >= 2 && lead !in ONSETS) return false
        val vowel = w.substring(lead.length).map { it in VOWELS }
        if (vowel.none { !it } && lead.isEmpty()) return false // all vowels: "IEEE"
        if (vowel.isEmpty()) return false // no vowel: "HTML"
        val tooMany = if (w.length >= 6) 4 else 3
        var run = 0
        var last: Boolean? = null
        for (v in vowel) {
            run = if (v == last) run + 1 else 1
            last = v
            if (run >= tooMany) return false
        }
        return true
    }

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
            for (sentence in splitSentences(p).flatMap { hardSplit(it, maxChars) }) {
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
        for (r in sentenceBreaks(text)) {
            val next = r.last + 1
            if (next <= o) sentenceStart = next else break
        }
        if (o - sentenceStart <= maxBack) return sentenceStart
        var word = o
        while (word > 0 && !text[word - 1].isWhitespace()) word--
        return word
    }

    /** Where each sentence of [text] starts (always 0 first). */
    fun sentenceStarts(text: String): List<Int> =
        listOf(0) + sentenceBreaks(text).map { it.last + 1 }.filter { it < text.length }

    /**
     * Where to cut [text], from [from] on, into pieces made into audio one at a time:
     * at sentence starts, each piece at least [size] characters long, except the first,
     * which only needs [firstSize] (short, so listening starts soon). Starts of the
     * pieces, [from] first.
     */
    fun pieceStarts(text: String, from: Int, firstSize: Int, size: Int): List<Int> {
        val out = mutableListOf(from)
        var want = firstSize
        for (start in sentenceStarts(text)) {
            if (start <= from || start - out.last() < want) continue
            out += start
            want = size
        }
        return out
    }

    /**
     * The whole pause, in ms, between a piece and the next when one of them is a quote
     * and they're in the same paragraph (the piece before has no pause of its own,
     * [beforePauseMs] 0): [QUOTE_GAP_BEFORE_MS] before a quote, after one
     * [QUOTE_GAP_AFTER_SENTENCE_MS] if it ends a sentence («¿Y si llueve?».) or
     * [QUOTE_GAP_AFTER_MS] if the sentence goes on (“el Breve” porque). Null otherwise.
     */
    fun quoteGap(beforeQuoted: Boolean, beforeText: String, beforePauseMs: Long, quoted: Boolean): Long? = when {
        beforePauseMs > 0 || beforeQuoted == quoted -> null
        quoted -> QUOTE_GAP_BEFORE_MS
        QUOTE_ENDS_SENTENCE.containsMatchIn(beforeText) -> QUOTE_GAP_AFTER_SENTENCE_MS
        else -> QUOTE_GAP_AFTER_MS
    }

    const val QUOTE_GAP_BEFORE_MS = 450L
    const val QUOTE_GAP_AFTER_SENTENCE_MS = 620L
    const val QUOTE_GAP_AFTER_MS = 470L

    /** A quote ending its sentence: . ? ! … before or after the closing mark ("pronto».", "llueve?»"). */
    private val QUOTE_ENDS_SENTENCE = Regex("(?:[.?!…][»”\"’)]*|[»”\"’)]+[.?!…])\\s*$")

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

    /**
     * Opening quote marks and the mark that closes each: “English”, «Spanish»,
     * „German“ and »German«, ‘British’ and "straight".
     */
    private val QUOTE_PAIRS = mapOf('“' to '”', '«' to '»', '„' to '“', '»' to '«', '‘' to '’', '"' to '"')

    /** Punctuation read with the quote it follows ("”.", "”,", "»)"). */
    private const val AFTER_QUOTE = ".,;:!?…)]"

    /**
     * Where [text] quotes someone: the ranges from an opening quote mark to its closing
     * one (both included), with at least one word inside. A quote mark left open is
     * ignored. ‘ only opens after a space or punctuation, and ’ only closes when no letter
     * follows, so the apostrophe in "don’t" doesn't end a quote. Punctuation right after
     * the closing mark ("”.", "”,", "»)") belongs to the range: left on its own, the
     * voice would say it ("period").
     */
    fun quotes(text: String): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var i = 0
        while (i < text.length) {
            val open = text[i]
            val close = QUOTE_PAIRS[open]
            if (close == null || (open == '‘' && i > 0 && text[i - 1].isLetterOrDigit())) {
                i++
                continue
            }
            val end = closingMark(text, close, i + 1)
            if (end < 0) {
                i++
                continue
            }
            var last = end
            while (last + 1 < text.length && text[last + 1] in AFTER_QUOTE) last++
            if (text.substring(i + 1, end).any { it.isLetterOrDigit() }) out += i..last
            i = last + 1
        }
        return out
    }

    /** Where [close] closes a quote in [text], from [from] on; -1 if it doesn't. */
    private fun closingMark(text: String, close: Char, from: Int): Int {
        var at = text.indexOf(close, from)
        if (close != '’') return at
        while (at >= 0 && text.getOrNull(at + 1)?.isLetter() == true) at = text.indexOf(close, at + 1)
        return at
    }

    /**
     * Cuts [from, end) of a text whose quotes are [quotes] into runs that are all
     * quoted or all not: (start, end, quoted) each, in order, none empty.
     */
    fun splitAtQuotes(from: Int, end: Int, quotes: List<IntRange>): List<Triple<Int, Int, Boolean>> {
        val out = mutableListOf<Triple<Int, Int, Boolean>>()
        var at = from
        for (q in quotes) {
            val qs = q.first.coerceAtLeast(from)
            val qe = (q.last + 1).coerceAtMost(end)
            if (qs >= qe) continue
            if (qs > at) out += Triple(at, qs, false)
            out += Triple(qs, qe, true)
            at = qe
        }
        if (at < end) out += Triple(at, end, false)
        return out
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
