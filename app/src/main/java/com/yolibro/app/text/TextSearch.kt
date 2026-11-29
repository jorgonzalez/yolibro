package com.yolibro.app.text

/** Finding words in a chapter's paragraphs, for search inside a book. Plain logic, unit-tested. */
object TextSearch {
    /** A paragraph that matches, with a [snippet] around the first match. */
    data class Hit(val paragraph: Int, val snippet: String)

    /**
     * The paragraphs (numbered from [firstIndex]) containing every word of [query],
     * ignoring case and accents. Snippets show up to [around] characters on each side.
     */
    fun find(paragraphs: List<String>, query: String, firstIndex: Int = 0, around: Int = 50): List<Hit> {
        val words = SearchText.normalize(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return paragraphs.mapIndexedNotNull { i, p ->
            val folded = SearchText.normalize(p)
            if (!words.all { it in folded }) return@mapIndexedNotNull null
            Hit(firstIndex + i, snippet(p, folded.indexOf(words.first()), words.first().length, around))
        }
    }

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
