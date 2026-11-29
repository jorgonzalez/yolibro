package com.yolibro.app.settings

/** Page colours for reading. The rest of the app stays dark. */
enum class ReaderTheme(
    val label: String,
    val background: String,
    val text: String,
    val muted: String,
    val link: String,
    val line: String,
    val code: String,
    /** The paragraph being read aloud. */
    val mark: String,
    /** The same as [background], for the view behind the page (ARGB). */
    val backgroundArgb: Long,
) {
    DARK("Dark", "#0E0F12", "#E6E7EA", "#9AA0AB", "#7CB7FF", "#3A3F4A", "#1F222A", "rgba(124, 183, 255, 0.13)", 0xFF0E0F12),
    SEPIA("Sepia", "#F4ECD8", "#3B3024", "#7A6A55", "#1E5F74", "#D8CBAE", "#EAE0C8", "rgba(30, 95, 116, 0.12)", 0xFFF4ECD8),
    LIGHT("Light", "#FFFFFF", "#1C1C1E", "#6B6F76", "#1A5FB4", "#D9DCE1", "#F2F3F5", "rgba(26, 95, 180, 0.10)", 0xFFFFFFFF),
}

/** The font for book text. */
enum class ReaderFont(val label: String, val css: String) {
    SANS("Sans", "sans-serif"),
    SERIF("Serif", "serif"),
}

/** Space between lines of book text. */
enum class LineSpacing(val label: String, val css: String) {
    COMPACT("Compact", "1.4"),
    NORMAL("Normal", "1.6"),
    RELAXED("Relaxed", "1.8"),
    WIDE("Wide", "2"),
}

/** Everything that styles a book page; set as CSS variables, so it changes without reloading. */
data class ReaderLook(
    val zoomPercent: Int = TextZoom.DEFAULT,
    val theme: ReaderTheme = ReaderTheme.DARK,
    val font: ReaderFont = ReaderFont.SANS,
    val spacing: LineSpacing = LineSpacing.NORMAL,
) {
    /** The CSS variables, as "name: value" pairs. */
    fun variables(): List<Pair<String, String>> = listOf(
        "--yr-zoom" to (zoomPercent / 100.0).toString().removeSuffix(".0"),
        "--yr-bg" to theme.background,
        "--yr-fg" to theme.text,
        "--yr-muted" to theme.muted,
        "--yr-link" to theme.link,
        "--yr-line" to theme.line,
        "--yr-code" to theme.code,
        "--yr-mark" to theme.mark,
        "--yr-font" to font.css,
        "--yr-spacing" to spacing.css,
    )

    /** For the page's `style` attribute when it loads. */
    fun inlineStyle(): String = variables().joinToString("; ") { (k, v) -> "$k: $v" }

    /** Applies the variables to a loaded page. */
    fun script(): String = variables().joinToString("; ") { (k, v) ->
        "document.documentElement.style.setProperty('$k', '$v')"
    }
}
