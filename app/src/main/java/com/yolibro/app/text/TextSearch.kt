package com.yolibro.app.text

/** Finding words in a chapter's paragraphs, for search inside a book. Plain logic, unit-tested. */
object TextSearch {
    /** A paragraph that matches, with a [snippet] around the first match. */
    data class Hit(val paragraph: Int, val snippet: String)

    /** How [find] matches the query's words. */
    enum class Mode {
        /** The words together and in order ("en sevilla" in "En Sevilla, al igual"), each from the start of a word. */
        PHRASE,

        /** Every word somewhere in the paragraph, in any order and also inside other words. */
        ALL_WORDS,
    }

    /**
     * The paragraphs (numbered from [firstIndex]) matching [query] as [mode] says,
     * ignoring case, accents and punctuation between the words. Snippets show up to
     * [around] characters on each side of the match.
     */
    fun find(
        paragraphs: List<String>,
        query: String,
        firstIndex: Int = 0,
        around: Int = 50,
        mode: Mode = Mode.ALL_WORDS,
    ): List<Hit> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        val phrase = if (mode == Mode.PHRASE) phrase(words) else null
        return paragraphs.mapIndexedNotNull { i, p ->
            val folded = SearchText.normalize(p)
            if (phrase != null) {
                val m = phrase.find(folded) ?: return@mapIndexedNotNull null
                Hit(firstIndex + i, snippet(p, m.range.first, m.value.length, around))
            } else {
                if (!words.all { it in folded }) return@mapIndexedNotNull null
                Hit(firstIndex + i, snippet(p, folded.indexOf(words.first()), words.first().length, around))
            }
        }
    }

    /** The query's words, folded; punctuation such as "Sevilla," is left out. */
    private fun words(query: String): List<String> =
        SearchText.normalize(query).split(NOT_WORD).filter { it.isNotEmpty() }

    /** The words in order, the first from a word start, anything but letters and digits between them. */
    private fun phrase(words: List<String>): Regex =
        Regex("(?<![\\p{L}\\p{N}])" + words.joinToString("[^\\p{L}\\p{N}]+") { Regex.escape(it) })

    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** [text] around [at] (an index into its folded form, which keeps the same length for letters). */
    private fun snippet(text: String, at: Int, length: Int, around: Int): String {
        val start = (at - around).coerceAtLeast(0)
        val end = (at + length + around).coerceAtMost(text.length)
        // Start and end on word boundaries.
        val from = if (start == 0) 0 else text.indexOf(' ', start).let { if (it in start until at) it + 1 else start }
        val to = if (end == text.length) end else text.lastIndexOf(' ', end).let { if (it > at + length) it else end }
        return (if (from > 0) "…" else "") + text.substring(from, to).trim() + (if (to < text.length) "…" else "")
    }
}
