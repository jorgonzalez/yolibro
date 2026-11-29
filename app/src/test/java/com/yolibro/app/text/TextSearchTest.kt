package com.yolibro.app.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSearchTest {
    private val paragraphs = listOf(
        "1. Winter",
        "The first storm of the year arrived on a Tuesday, which Elena found fitting.",
        "She climbed the hundred and twelve steps every evening to check the lamp.",
        "Al amanecer, el mar estaba en calma y Elena bajó al muelle.",
    )

    @Test
    fun findsParagraphsWithAllWordsIgnoringCaseAndAccents() {
        assertEquals(listOf(1, 3), TextSearch.find(paragraphs, "elena").map { it.paragraph })
        assertEquals(listOf(3), TextSearch.find(paragraphs, "BAJO muelle").map { it.paragraph }) // bajó
        assertEquals(emptyList<Int>(), TextSearch.find(paragraphs, "elena lamp").map { it.paragraph })
        assertEquals(listOf(5), TextSearch.find(paragraphs, "lamp", firstIndex = 3).map { it.paragraph })
        assertTrue(TextSearch.find(paragraphs, "  ").isEmpty())
    }

    @Test
    fun snippetsShowTheMatchWithEllipses() {
        val hit = TextSearch.find(paragraphs, "twelve", around = 15).single()
        assertTrue(hit.snippet, hit.snippet.startsWith("…") && hit.snippet.endsWith("…"))
        assertTrue(hit.snippet, "hundred and twelve steps" in hit.snippet)
        assertEquals("1. Winter", TextSearch.find(paragraphs, "winter").single().snippet)
    }
}
