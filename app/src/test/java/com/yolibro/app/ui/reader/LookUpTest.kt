package com.yolibro.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class LookUpTest {
    @Test
    fun aWordIsUnquoted() {
        assertEquals("sheep", LookUp.selectedText("\"sheep\""))
    }

    @Test
    fun nothingSelectedIsEmpty() {
        assertEquals("", LookUp.selectedText("null"))
        assertEquals("", LookUp.selectedText(null))
        assertEquals("", LookUp.selectedText("\"   \""))
    }

    @Test
    fun escapesAreUndoneAndSpacesCollapsed() {
        assertEquals("said \"no\" then", LookUp.selectedText("\"  said \\\"no\\\"\\n\\n then \""))
        assertEquals("a\\b", LookUp.selectedText("\"a\\\\b\""))
        assertEquals("niño", LookUp.selectedText("\"ni\\u00f1o\""))
    }

    @Test
    fun longSelectionsAreCut() {
        val long = "word ".repeat(200)
        val text = LookUp.selectedText("\"$long\"")
        assertEquals(true, text.length <= LookUp.MAX_CHARS)
        assertEquals(true, text.startsWith("word word"))
    }
}
