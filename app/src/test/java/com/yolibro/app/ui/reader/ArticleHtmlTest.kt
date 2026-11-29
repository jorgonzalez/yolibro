package com.yolibro.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ArticleHtmlTest {

    @Test
    fun removesHeadingThatRepeatsTheTitle() {
        val body = "<a href=\"/t\">Tribunales</a><h1 class=\"x\">El PSOE lleva a Hacienda los 242.000 euros de &quot;Okdiario&quot;</h1><p>Texto</p>"
        assertEquals(
            "<a href=\"/t\">Tribunales</a><p>Texto</p>",
            ArticleHtml.withoutRepeatedTitle(body, "El PSOE lleva a Hacienda los 242.000 euros de \"Okdiario\""),
        )
    }

    @Test
    fun keepsOtherHeadings() {
        val body = "<h2>Una sección</h2><p>Texto</p>"
        assertEquals(body, ArticleHtml.withoutRepeatedTitle(body, "Otro título"))
    }


    @Test
    fun builtPagesCarryTheZoomToken() {
        assert(ArticleHtml.sample().contains("style=\"${ArticleHtml.STYLE_TOKEN}\""))
    }

    @Test
    fun tapAddressesCarryTheParagraph() {
        assertEquals(7, ArticleHtml.tappedParagraph("yolibro-tap:7"))
        assertEquals(null, ArticleHtml.tappedParagraph("https://book.yolibro.invalid/a.xhtml"))
        assertEquals(null, ArticleHtml.tappedParagraph("yolibro-tap:x"))
    }

    @Test
    fun removesAFirstParagraphThatRepeatsTheTitle() {
        val body = "<p id=\"x\" class=\"c\"><span>ON</span><span>E\n</span></p><p>Rick said.</p>"
        assertEquals("<p>Rick said.</p>", ArticleHtml.withoutRepeatedTitle(body, "ONE"))
    }

    @Test
    fun keepsAFirstParagraphWithOtherText() {
        val body = "<p>One morning, Rick said.</p>"
        assertEquals(body, ArticleHtml.withoutRepeatedTitle(body, "ONE"))
        val after = "<p>Intro.</p><p>ONE</p>"
        assertEquals(after, ArticleHtml.withoutRepeatedTitle(after, "ONE"))
    }

    @Test
    fun removesATitleSplitOverSeveralShortBlocks() {
        val body = """<h2 title="x">1</h2> <p class="tit2">Los comienzos de la guerra social:</p> <p>1931-1933</p>""" +
            "<p>Un terrateniente de la provincia de Salamanca.</p>"
        val out = ArticleHtml.withoutRepeatedTitle(body, "1. Los comienzos de la guerra social: 1931-1933")
        assertEquals(listOf("Un terrateniente de la provincia de Salamanca."), com.yolibro.app.text.Html.readable(out).paragraphs)
    }

    @Test
    fun keepsShortOpeningsThatAreNotTheTitle() {
        val body = "<h2>1</h2><p>Era una noche oscura.</p><p>Llovía.</p>"
        assertEquals(body, ArticleHtml.withoutRepeatedTitle(body, "1. Los comienzos de la guerra social"))
    }

    @Test
    fun lookBecomesCssVariables() {
        val look = com.yolibro.app.settings.ReaderLook(
            130, com.yolibro.app.settings.ReaderTheme.SEPIA, com.yolibro.app.settings.ReaderFont.SERIF,
            com.yolibro.app.settings.LineSpacing.RELAXED,
        )
        val style = look.inlineStyle()
        assert("--yr-zoom: 1.3" in style)
        assert("--yr-bg: #F4ECD8" in style)
        assert("--yr-font: serif" in style)
        assert("--yr-spacing: 1.8" in style)
        assert(look.script().contains("setProperty('--yr-bg', '#F4ECD8')"))
    }
}
