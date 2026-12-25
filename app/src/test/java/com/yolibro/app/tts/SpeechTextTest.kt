package com.yolibro.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {

    @Test
    fun guessesSpanishAndEnglish() {
        assertEquals(
            "es",
            SpeechText.guessLanguage(
                "El Gobierno estonio anunció este domingo que ha decidido cerrar la frontera del " +
                    "país báltico con Rusia el 1 de diciembre, después de que se produjera un intento de sabotaje."
            ),
        )
        assertEquals(
            "en",
            SpeechText.guessLanguage(
                "Huawei believes its new battery is more than just a home backup, and the company says " +
                    "that it will be available in the first half of the year for owners of solar panels."
            ),
        )
    }

    @Test
    fun tooLittleTextIsUnknown() {
        assertNull(SpeechText.guessLanguage("Hola mundo"))
        assertNull(SpeechText.guessLanguage(""))
    }

    @Test
    fun shortParagraphsStayWhole() {
        assertEquals(listOf("Uno.", "Dos."), SpeechText.chunks(listOf("Uno.", "Dos.")))
    }

    @Test
    fun longParagraphsSplitAtSentences() {
        val sentence = "Esta es una frase de prueba bastante larga para el lector. "
        val paragraph = sentence.repeat(20).trim()
        val chunks = SpeechText.chunks(listOf(paragraph), maxChars = 200)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 200 })
        assertTrue(chunks.all { it.endsWith(".") }) // cut at sentence ends
        assertEquals(paragraph, chunks.joinToString(" "))
    }

    @Test
    fun hugeSentenceIsSplitAtSpaces() {
        val words = "palabra ".repeat(100).trim()
        val chunks = SpeechText.chunks(listOf(words), maxChars = 100)
        assertTrue(chunks.all { it.length <= 100 })
        assertEquals(words, chunks.joinToString(" "))
    }

    private val text = "Primera frase corta. Segunda frase, que estamos leyendo ahora mismo. Tercera."

    @Test
    fun resumesAtStartOfCurrentSentence() {
        val inSecond = text.indexOf("leyendo")
        assertEquals(text.indexOf("Segunda"), SpeechText.resumePoint(text, inSecond))
    }

    @Test
    fun resumesAtStartWhenInFirstSentence() {
        assertEquals(0, SpeechText.resumePoint(text, text.indexOf("corta")))
        assertEquals(0, SpeechText.resumePoint(text, 0))
    }

    @Test
    fun atSentenceStartStaysThere() {
        val third = text.indexOf("Tercera")
        assertEquals(third, SpeechText.resumePoint(text, third))
    }

    @Test
    fun veryLongSentenceResumesAtCurrentWord() {
        val long = "Inicio. " + "palabra ".repeat(60) + "objetivo y más palabras después"
        val target = long.indexOf("objetivo")
        // Pointing into the middle of the word still goes back to its start.
        assertEquals(target, SpeechText.resumePoint(long, target + 3))
    }

    @Test
    fun outOfRangeOffsetsAreClamped() {
        assertEquals(0, SpeechText.resumePoint(text, -5))
        assertEquals(text.indexOf("Tercera"), SpeechText.resumePoint(text, 10_000))
    }

    @Test
    fun shortSpanishSummaryIsSpanish() {
        // Few function words, but accents give it away (feeds often say en-US anyway).
        assertEquals("es", SpeechText.guessLanguage("¿Turistas que pagan 1.000 euros por noche en Madrid? Son y serán una ínfima minoría"))
        assertEquals("es", SpeechText.guessLanguage("Moscú, la tercera Roma: el invento que justifica casi todo desde el siglo XVI"))
    }

    @Test
    fun englishWithSpanishNamesStaysEnglish() {
        assertEquals(
            "en",
            SpeechText.guessLanguage(
                "José Mourinho said on Sunday that the team will travel to Málaga and Cádiz, " +
                    "and that he is not worried about the results of the last games of the season."
            ),
        )
    }

    private val para = listOf("One two. Three four five six seven. Eight.", "Nine ten. Eleven.")

    @Test
    fun sentenceStartsIncludeZero() {
        assertEquals(listOf(0, 9, 36), SpeechText.sentenceStarts(para[0]))
    }

    @Test
    fun aFullStopBeforeALowercaseWordDoesNotEndTheSentence() {
        // "U.S. something": no new piece (and no pause) after "U.S.".
        val text = "The U.S. government said no. It was 9 a.m. and late... but fine. Then it ended."
        assertEquals(listOf(0, text.indexOf("It"), text.indexOf("Then")), SpeechText.sentenceStarts(text))
        assertEquals(listOf(0, text.indexOf("It")), SpeechText.pieceStarts(text, 0, 1, 400))
        // Before a capital it still may end one.
        assertEquals(listOf(0, 19), SpeechText.sentenceStarts("I live in the U.S. It is big."))
    }

    @Test
    fun backRestartsTheSentenceBeingRead() {
        // In the middle of "Three four five six seven." (starts at 9).
        assertEquals(SpeechText.Spot(0, 9), SpeechText.previousSentence(para, SpeechText.Spot(0, 30)))
    }

    @Test
    fun backJustAfterAStartGoesToThePreviousSentence() {
        assertEquals(SpeechText.Spot(0, 0), SpeechText.previousSentence(para, SpeechText.Spot(0, 12)))
        // Start of the second chunk: the last sentence of the first one.
        assertEquals(SpeechText.Spot(0, 36), SpeechText.previousSentence(para, SpeechText.Spot(1, 2)))
        // Very start: stays.
        assertEquals(SpeechText.Spot(0, 0), SpeechText.previousSentence(para, SpeechText.Spot(0, 0)))
    }

    @Test
    fun forwardGoesToTheNextSentenceOrChunk() {
        assertEquals(SpeechText.Spot(0, 9), SpeechText.nextSentence(para, SpeechText.Spot(0, 0)))
        assertEquals(SpeechText.Spot(1, 0), SpeechText.nextSentence(para, SpeechText.Spot(0, 37)))
        assertEquals(SpeechText.Spot(1, 10), SpeechText.nextSentence(para, SpeechText.Spot(1, 3)))
        assertEquals(null, SpeechText.nextSentence(para, SpeechText.Spot(1, 12)))
    }

    // Chunks: 0 = paragraph 0 (title), 1-2 = paragraph 1 (split; second part starts at 3000), 3 = paragraph 2.
    private val chunkParagraph = intArrayOf(0, 1, 1, 2)
    private val chunkStart = intArrayOf(0, 0, 3000, 0)

    @Test
    fun backAParagraphRestartsTheOneBeingRead() {
        // Deep into paragraph 1 (its second chunk): back to its first chunk.
        assertEquals(SpeechText.Spot(1, 0), SpeechText.previousParagraph(chunkParagraph, chunkStart, SpeechText.Spot(2, 5)))
        assertEquals(SpeechText.Spot(3, 0), SpeechText.previousParagraph(chunkParagraph, chunkStart, SpeechText.Spot(3, 40)))
    }

    @Test
    fun backAParagraphJustAfterItsStartGoesToThePreviousOne() {
        assertEquals(SpeechText.Spot(1, 0), SpeechText.previousParagraph(chunkParagraph, chunkStart, SpeechText.Spot(3, 3)))
        assertEquals(SpeechText.Spot(0, 0), SpeechText.previousParagraph(chunkParagraph, chunkStart, SpeechText.Spot(0, 0)))
    }

    @Test
    fun nextParagraphSkipsTheRestOfALongOne() {
        assertEquals(SpeechText.Spot(3, 0), SpeechText.nextParagraph(chunkParagraph, SpeechText.Spot(1, 0)))
        assertEquals(SpeechText.Spot(1, 0), SpeechText.nextParagraph(chunkParagraph, SpeechText.Spot(0, 0)))
        assertNull(SpeechText.nextParagraph(chunkParagraph, SpeechText.Spot(3, 0)))
    }

    @Test
    fun pausesGoBetweenParagraphsOnly() {
        // chunkParagraph = 0 (title), 1, 1 (split paragraph), 2
        assertEquals(1600, SpeechText.pauseAfter(chunkParagraph, 0, 800)) // after the title: double
        assertEquals(0, SpeechText.pauseAfter(chunkParagraph, 1, 800)) // inside a paragraph
        assertEquals(800, SpeechText.pauseAfter(chunkParagraph, 2, 800))
        assertEquals(0, SpeechText.pauseAfter(chunkParagraph, 3, 800)) // after the last
        assertEquals(0, SpeechText.pauseAfter(chunkParagraph, 0, 0)) // turned off
    }

    @Test
    fun titlesDontEndSentences() {
        val t = "Mr. Deckard came in. Dr. Bryant waited. La Sra. Pérez no."
        assertEquals(listOf(0, 21, 40), SpeechText.sentenceStarts(t))
        // Back from inside "Dr. Bryant waited." goes to its start, not to "Bryant".
        assertEquals(SpeechText.Spot(0, 21), SpeechText.previousSentence(listOf(t), SpeechText.Spot(0, 35)))
    }

    @Test
    fun englishTitlesAreSpokenWithoutAStop() {
        val t = "Mr. Deckard met Mrs. Rosen and Dr. Who. It was late."
        val spoken = SpeechText.forSpeech(t, "en")
        assertEquals("Mr  Deckard met Mrs  Rosen and Dr  Who. It was late.", spoken)
        assertEquals(t.length, spoken.length)
        assertEquals(t, SpeechText.forSpeech(t, "es")) // other voices: unchanged
        assertEquals("Ask the Dr. then.", SpeechText.forSpeech("Ask the Dr. then.", "en-GB")) // no name after it
    }

    @Test
    fun respelledTextMapsBackToTheTextOnScreen() {
        val text = "Uses 5 kWh a day."
        val spoken = SpeechText.respell(text, listOf(7..9 to "kilowatt hours"))
        assertEquals("Uses 5 kilowatt hours a day.", spoken.text)
        assertEquals(5, spoken.original(5)) // "5"
        assertEquals(7, spoken.original(7)) // the respelled word: its start
        assertEquals(7, spoken.original(15))
        assertEquals(text.indexOf("a day"), spoken.original(spoken.text.indexOf("a day")))
        assertEquals(text.length, spoken.original(spoken.text.length))
        assertEquals(text.length, spoken.original(999))
        // Without changes: the same offsets.
        val same = SpeechText.spoken("Plain text.", "en")
        assertEquals("Plain text.", same.text)
        assertEquals(6, same.original(6))
    }

    @Test
    fun energyUnitsAreSaidInWords() {
        assertEquals(
            "El precio del kilovatio hora: 1 kilovatio hora, 250 kilovatios hora, 3,5 megavatios hora y 40 kilovatios.",
            SpeechText.spoken("El precio del KWh: 1 kWh, 250 kWh, 3,5 MWh y 40 kW.", "es").text,
        )
        assertEquals("a 2 gigawatt hours plant, 1 kilowatt hour", SpeechText.spoken("a 2 GWh plant, 1 kWh", "en-GB").text)
        assertEquals("100 Kilowattstunden, 5 Kilowatt", SpeechText.spoken("100 kWh, 5 kW", "de").text)
        assertEquals("10 chilowattora", SpeechText.spoken("10 kWh", "it").text)
        // A lone kW, or a unit inside a word, isn't changed; nor are languages without names here.
        assertEquals("the kW key, okWh", SpeechText.spoken("the kW key, okWh", "en").text)
        assertEquals("5 kWh", SpeechText.spoken("5 kWh", "tr").text)
        // Places still point at the unit on screen.
        val text = "Son 5 KWh al día."
        val spoken = SpeechText.spoken(text, "es")
        assertEquals(text.indexOf("KWh"), spoken.original(spoken.text.indexOf("kilovatios")))
        assertEquals(text.indexOf("al día"), spoken.original(spoken.text.indexOf("al día")))
    }

    @Test
    fun piecesStartShortThenGrowAtSentenceStarts() {
        val text = "One. Two is longer. Three is longer still. Four. Five is the last one here."
        // First piece: one sentence; then pieces of at least 30 characters.
        assertEquals(listOf(0, 5, 43), SpeechText.pieceStarts(text, 0, 1, 30))
        // From the middle of the text: starts there.
        assertEquals(listOf(20, 43), SpeechText.pieceStarts(text, 20, 1, 100).take(2))
        assertEquals(listOf(0), SpeechText.pieceStarts("No breaks at all", 0, 1, 10))
    }

    @Test
    fun sayableCapitalWordsAreNotSpelled() {
        assertEquals(
            "Yaml, the Nato summit, Unesco, Covid-19, the Erte, Nasa.",
            SpeechText.forSpeech("YAML, the NATO summit, UNESCO, COVID-19, the ERTE, NASA.", "en"),
        )
        assertEquals("Die Strasse, Schwarz.", SpeechText.forSpeech("Die STRASSE, SCHWARZ.", "de"))
        assertEquals("Supernatural Beings", SpeechText.forSpeech("SUPERNATURAL BEINGS", "en"))
        assertEquals("a Beings fan", SpeechText.forSpeech("a BEINGS fan", "en"))
    }

    @Test
    fun unsayableOrShortCapitalWordsStay() {
        val text = "HTML, HTTPS, PSOE, ASML, RTVE, IEEE, XVIII, USA, FBI and BBVA."
        assertEquals(text, SpeechText.forSpeech(text, "es"))
        assertEquals("NATOs", SpeechText.forSpeech("NATOs", "en"))
    }

    @Test
    fun drawnOutSoundsAreSplitFromTheWord() {
        assertEquals(
            "Aww-right, Ohhh-kay, Hmmm-okay. Awww, ohh, Shhhhut up, Hmmmm.",
            SpeechText.forSpeech("Awwwright, Ohhhhkay, Hmmmmokay. Awww, ohh, Shhhhut up, Hmmmm.", "en"),
        )
        // Ordinary double letters stay.
        assertEquals("Hammock, Ohm", SpeechText.forSpeech("Hammock, Ohm", "en"))
    }

    @Test
    fun spanishThreeLetterAcronymsMadeLikeAWordAreSaid() {
        assertEquals(
            "La Pác, el Píb, el Níf, la USA, el VIH, un SOS, la ONU y la DGT.",
            SpeechText.forSpeech("La PAC, el PIB, el NIF, la USA, el VIH, un SOS, la ONU y la DGT.", "es"),
        )
        // Other languages keep spelling them ("the PAC").
        assertEquals("the PAC and the GOP", SpeechText.forSpeech("the PAC and the GOP", "en"))
    }

    @Test
    fun shoutedLinesAreSaidAsWords() {
        // Death's lines in Good Omens: every word of 2+ letters, even short or clumped ones.
        assertEquals(
            "We Have Great Faith In You, Crowley. Strength, I Hasn't.",
            SpeechText.forSpeech("WE HAVE GREAT FAITH IN YOU, CROWLEY. STRENGTH, I HASN'T.", "en"),
        )
        assertEquals(
            "I Do Not Understand, he said. Chapter Six. Hell's Angels.",
            SpeechText.forSpeech("I DO NOT UNDERSTAND, he said. CHAPTER SIX. HELL'S ANGELS.", "en"),
        )
        // Acronyms apart, or together but not words, aren't a shouted line.
        assertEquals("the USA and FBI agree", SpeechText.forSpeech("the USA and FBI agree", "en"))
        assertEquals("the FBI CIA deal", SpeechText.forSpeech("the FBI CIA deal", "en"))
    }

    @Test
    fun capitalWordsKeepTheLength() {
        val text = "Los ministros de la OTAN y la UNESCO, según AEMET. ÉL DIJO QUE NO."
        assertEquals(text.length, SpeechText.forSpeech(text, "es").length)
    }

    @Test
    fun initialsDontEndASentence() {
        val text = "George W. Bush met J. R. R. Tolkien fans. Then he left."
        assertEquals(listOf(0, text.indexOf("Then")), SpeechText.sentenceStarts(text))
        assertEquals("George W  Bush met J  R  R  Tolkien fans. Then he left.", SpeechText.forSpeech(text, "de"))
        assertEquals("Mr  J  Smith came.", SpeechText.forSpeech("Mr. J. Smith came.", "en"))
        assertEquals("“A  J  Crowley.”", SpeechText.forSpeech("“A. J. Crowley.”", "en"))
    }

    @Test
    fun capitalsBeforeADotStillEndASentence() {
        val text = "It joined the USA. Then NATO."
        assertEquals(listOf(0, text.indexOf("Then")), SpeechText.sentenceStarts(text))
        assertEquals("It joined the USA. Then Nato.", SpeechText.forSpeech(text, "en"))
        val dated = "It was 3760 B.C. Greek scholars said 72'W. First Mate."
        assertEquals(listOf(0, dated.indexOf("Greek"), dated.indexOf("First")), SpeechText.sentenceStarts(dated))
        assertEquals(dated, SpeechText.forSpeech(dated, "en"))
    }

    @Test
    fun spanishAcronymsSaidAsWords() {
        assertEquals("la CNT y la Fai, Falange de las Jóns", SpeechText.forSpeech("la CNT y la FAI, Falange de las JONS", "es"))
        // other languages: unchanged rules (FAI spelled, no accent)
        assertEquals("the FAI and Jons", SpeechText.forSpeech("the FAI and JONS", "en"))
        // two vowels: no accent; spelled ones stay
        assertEquals("la Otan y el PSOE, la ONU", SpeechText.forSpeech("la OTAN y el PSOE, la ONU", "es"))
        // shouted Spanish lines keep their words as they are
        assertEquals("No Sabes Nada", SpeechText.forSpeech("NO SABES NADA", "es"))
    }

    @Test
    fun cutMarksAreNotRead() {
        assertEquals(
            "The plan was approved       and then       \"we go on\"       ",
            SpeechText.forSpeech("The plan was approved [...] and then [ … ] \"we go on\" (...) ", "en"),
        )
        assertEquals("Wait... and see", SpeechText.forSpeech("Wait... and see", "en"))
    }

    @Test
    fun listMarksGetASmallPause() {
        assertEquals("5, Am Ende des Kapitels hören", SpeechText.forSpeech("5) Am Ende des Kapitels hören", "de"))
        assertEquals("Drei Dinge: a, essen, b, schlafen, iv, lesen.", SpeechText.forSpeech("Drei Dinge: a) essen, b) schlafen, iv) lesen.", "de"))
        // a ")" that closes a "(" stays, and so does one not followed by a space
        assertEquals("(siehe Seite 5) und dann", SpeechText.forSpeech("(siehe Seite 5) und dann", "de"))
        assertEquals("Kapitel (a) und 5)", SpeechText.forSpeech("Kapitel (a) und 5)", "de"))
        assertEquals("f(x) = 2", SpeechText.forSpeech("f(x) = 2", "en"))
    }

    @Test
    fun findsQuotes() {
        val text = "Su “total rechazo” a la orden. «Es el camino equivocado» y \"lo diremos\". " +
            "Er sagte „Guten Tag“ und »Auf Wiedersehen«. Un “…” vacío y un “abierto"
        assertEquals(
            listOf("“total rechazo”", "«Es el camino equivocado»", "\"lo diremos\".", "„Guten Tag“", "»Auf Wiedersehen«."),
            SpeechText.quotes(text).map { text.substring(it) },
        )
    }

    @Test
    fun singleQuotesSkipApostrophes() {
        val text = "‘I don’t know,’ said Crowley. ‘It’s the dogs’ dinner.’ Aziraphale’s ‘ineffable’ plan."
        // A plural possessive (dogs’) ends a quote early: rare, accepted.
        assertEquals(
            listOf("‘I don’t know,’", "‘It’s the dogs’", "‘ineffable’"),
            SpeechText.quotes(text).map { text.substring(it) },
        )
    }

    @Test
    fun splitsAPieceAtItsQuotes() {
        val text = "Dijo: “no vamos a parar nunca”, y se fue."
        val q = SpeechText.quotes(text)
        val runs = SpeechText.splitAtQuotes(0, text.length, q).map { (s, e, quoted) -> text.substring(s, e) to quoted }
        assertEquals(
            listOf("Dijo: " to false, "“no vamos a parar nunca”," to true, " y se fue." to false),
            runs,
        )
        // A piece that starts inside the quote (e.g. resuming mid-quote) keeps it quoted.
        val from = text.indexOf("parar")
        assertEquals(
            listOf("parar nunca”," to true, " y se fue." to false),
            SpeechText.splitAtQuotes(from, text.length, q).map { (s, e, quoted) -> text.substring(s, e) to quoted },
        )
        // No quotes: the piece stays whole.
        assertEquals(listOf(Triple(3, 9, false)), SpeechText.splitAtQuotes(3, 9, emptyList()))
    }

    @Test
    fun punctuationAfterAQuoteIsNotLeftAlone() {
        // A lone "." after the quote was read out as "period".
        val text = "He called it “a mistake”. Then (“enough”). And «ya»… ‘Fine’, she said."
        val runs = SpeechText.splitAtQuotes(0, text.length, SpeechText.quotes(text)).map { text.substring(it.first, it.second) }
        assertEquals(
            listOf("He called it ", "“a mistake”.", " Then (", "“enough”).", " And ", "«ya»…", " ", "‘Fine’,", " she said."),
            runs,
        )
    }

    @Test
    fun spanishHachIsSaidWithASilentH() {
        val text = "Hachazos, a hachazos con el hacha; HACHA. El hachís no."
        val spoken = SpeechText.spoken(text, "es")
        assertEquals("Achazos, a achazos con el acha; Acha. El hachís no.", spoken.text)
        assertEquals(text.indexOf("hacha;"), spoken.original(spoken.text.indexOf("acha;")))
        assertEquals(text.indexOf("El hachís"), spoken.original(spoken.text.indexOf("El hachís")))
        // Other languages, and words with "hach" inside, are left alone.
        assertEquals("the hachazos", SpeechText.spoken("the hachazos", "en").text)
        assertEquals("muchacha", SpeechText.spoken("muchacha", "es").text)
    }

    @Test
    fun pausesAroundQuotesInsideAParagraph() {
        val before = SpeechText.QUOTE_GAP_BEFORE_MS
        val sentence = SpeechText.QUOTE_GAP_AFTER_SENTENCE_MS
        val goesOn = SpeechText.QUOTE_GAP_AFTER_MS
        // Before a quote.
        assertEquals(before, SpeechText.quoteGap(false, "y preguntó: ", 0, true))
        // After one that ends a sentence, whatever the punctuation; after one inside a sentence.
        assertEquals(sentence, SpeechText.quoteGap(true, "«Mañana salimos, así que dormid pronto».", 0, false))
        assertEquals(sentence, SpeechText.quoteGap(true, "«¿Y si llueve?».", 0, false))
        assertEquals(sentence, SpeechText.quoteGap(true, "“Run!” ", 0, false))
        assertEquals(goesOn, SpeechText.quoteGap(true, "“el Breve”", 0, false))
        // A paragraph's own pause, or two pieces of the same kind: no exact gap.
        assertEquals(null, SpeechText.quoteGap(false, "dijo: ", 800, true))
        assertEquals(null, SpeechText.quoteGap(false, "Uno. ", 0, false))
    }

    @Test
    fun titlesDontEndASentenceAndAreSaidInFull() {
        val text = "Habló la Sra. García con el Dr. Pérez. Sr. López, ¿y Ud. qué dice? Mr. Smith llegó con Dña. Rosa."
        // Only the real sentence ends cut the text into pieces.
        assertEquals(
            listOf(0, text.indexOf("Sr. López"), text.indexOf("Mr. Smith")),
            SpeechText.sentenceStarts(text),
        )
        val spoken = SpeechText.spoken(text, "es")
        assertEquals(
            "Habló la señora García con el doctor Pérez. Señor López, ¿y usted qué dice? Mr. Smith llegó con doña Rosa.",
            spoken.text,
        )
        assertEquals(text.indexOf("García"), spoken.original(spoken.text.indexOf("García")))
        assertEquals(text.indexOf("Rosa"), spoken.original(spoken.text.indexOf("Rosa")))
        // Other voices get them as written; "Sr." at the end of the text stays too.
        assertEquals("la Sra. García", SpeechText.spoken("la Sra. García", "de").text)
        assertEquals("el Sr.", SpeechText.spoken("el Sr.", "es").text)
    }
}
