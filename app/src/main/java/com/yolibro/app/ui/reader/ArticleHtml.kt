package com.yolibro.app.ui.reader

import com.yolibro.app.text.Html
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import com.yolibro.app.text.SearchText

/**
 * Builds the page the reader's WebView shows: a header (meta line, title) and the
 * body, styled to match the app's dark theme.
 *
 * The page and the text read aloud come from the same [readable] call, so the reader
 * can highlight the paragraph being read: paragraph 0 is the title, then the body's.
 */
internal object ArticleHtml {

    /** The body as shown and the paragraphs read aloud from it, numbered from 1 (0 is the title). */
    fun readable(bodyHtml: String, title: String, skipNoteRefs: Boolean = false): Html.Readable =
        Html.readable(withoutRepeatedTitle(bodyHtml, title), firstIndex = 1, skipNoteRefs = skipNoteRefs)

    /**
     * A page with [title] (none shown when blank), a [meta] line and the body already
     * prepared by [readable]. Once loaded it shows the element with id [scrollTo] (a
     * link's #fragment), or else paragraph [paragraph] at the top (a saved place).
     */
    fun build(
        title: String,
        meta: List<String>,
        body: Html.Readable,
        language: String?,
        scrollTo: String? = null,
        paragraph: Int? = null,
    ): String = page(title, meta, body.html, language, scrollTo, paragraph)

    /** A short made-up article, to preview the text size in Options. */
    fun sample(): String = page(
        title = "A quiet morning on the river",
        meta = listOf("yolibro", "Preview"),
        body = "<p>The first boats left before sunrise, carrying fresh bread and the morning " +
            "papers to the villages downstream.</p>" +
            "<p>By nine the fog had lifted, and the market by the old bridge was already busy.</p>",
        language = "en",
    )

    private val HEADING = Regex("(?is)<h([1-3])\\b[^>]*>(.*?)</h\\1\\s*>")

    /**
     * Chapters often repeat their title as the first heading (or a plain first
     * paragraph); we already show the title in our header, so it is removed.
     */
    internal fun withoutRepeatedTitle(bodyHtml: String, title: String): String {
        val wanted = comparable(title)
        if (wanted.isEmpty()) return bodyHtml
        splitTitleRemoved(bodyHtml, wanted)?.let { return it }
        HEADING.find(bodyHtml)?.let { match ->
            if (match.range.first <= 3_000 && comparable(match.groupValues[2]) == wanted) {
                return bodyHtml.removeRange(match.range)
            }
        }
        // Books converted from other formats often set the title as a plain first
        // paragraph: drop it too, if nothing comes before it.
        FIRST_PARAGRAPH.find(bodyHtml)?.let { match ->
            val before = bodyHtml.substring(0, match.range.first)
            if (match.range.first <= 3_000 && Html.toPlainText(before).isBlank() &&
                comparable(match.groupValues[1]) == wanted
            ) {
                return bodyHtml.removeRange(match.range)
            }
        }
        return bodyHtml
    }

    /**
     * A title spread over the first few short blocks ("<h2>1</h2><p>Los comienzos…:</p>
     * <p>1931-1933</p>"): the HTML without them, or null if the chapter doesn't start
     * that way. Up to [MAX_TITLE_PARTS] blocks of at most [MAX_TITLE_PART] characters each.
     */
    private fun splitTitleRemoved(bodyHtml: String, wanted: String): String? {
        val body = Jsoup.parseBodyFragment(bodyHtml).body()
        val parts = mutableListOf<Element>()
        var sofar = ""
        for (el in body.select("h1, h2, h3, h4, h5, h6, p")) {
            if (el.parents().any { it in parts }) continue
            val text = el.text()
            if (text.isBlank()) continue
            if (text.length > MAX_TITLE_PART || parts.size >= MAX_TITLE_PARTS) return null
            sofar += comparable(text)
            parts += el
            if (sofar == wanted) {
                if (parts.size < 2) return null // a single block: the checks below handle it
                parts.forEach { it.remove() }
                body.ownerDocument()?.outputSettings()?.prettyPrint(false)
                return body.html()
            }
            if (!wanted.startsWith(sofar)) return null
        }
        return null
    }

    private const val MAX_TITLE_PARTS = 5
    private const val MAX_TITLE_PART = 120

    private val FIRST_PARAGRAPH = Regex("(?is)<p\\b[^>]*>(.*?)</p\\s*>")

    /** Text for comparing titles: only letters and digits, no case or accents ("<span>ON</span>E" = "One", "1." = "1"). */
    private fun comparable(html: String): String =
        SearchText.normalize(Html.toPlainText(html)).filter { it.isLetterOrDigit() }

    /** [body]: already prepared by [readable] (or our own placeholder). */
    private fun page(
        title: String,
        meta: List<String>,
        body: String,
        language: String?,
        scrollTo: String? = null,
        paragraph: Int? = null,
    ): String {
        val metaLine = meta.joinToString(" · ") { Html.escape(it) }
        val lang = language?.let { " lang=\"${Html.escape(it)}\"" }.orEmpty()

        return """
            <!DOCTYPE html>
            <html$lang style="$STYLE_TOKEN">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>$CSS</style>
            <script>$SCRIPT</script>
            </head>
            <body>
            <header>
              <p class="meta">$metaLine</p>
              ${if (title.isBlank()) "" else "<h1 ${Html.PARAGRAPH_ATTR}=\"0\">${Html.escape(title)}</h1>"}
            </header>
            <article>
            $body
            </article>
            ${scrollScript(scrollTo, paragraph)}
            </body>
            </html>
        """.trimIndent()
    }

    // Colours come from the reader theme (CSS variables; the defaults mirror
    // ui/theme/Color.kt). Book HTML may hard-code black text or white
    // backgrounds, which would be unreadable on a dark page, so those are overridden.
    private val CSS = """
        html { -webkit-text-size-adjust: 100%; }
        body {
          margin: 0; padding: 8px 18px 48px;
          background: var(--yr-bg, #0E0F12); color: var(--yr-fg, #E6E7EA);
          font-family: var(--yr-font, sans-serif); font-size: calc(18px * var(--yr-zoom, 1)); line-height: var(--yr-spacing, 1.6);
          overflow-wrap: break-word;
        }
        article * { color: inherit !important; background-color: transparent !important; }
        a, article a { color: var(--yr-link, #7CB7FF) !important; }
        .meta { color: var(--yr-muted, #9AA0AB); font-family: sans-serif; font-size: calc(14px * var(--yr-zoom, 1)); margin: 8px 0 4px; }
        /* The headline grows half as much as the text, so large sizes don't fill the screen with it. */
        h1 { font-size: calc(26px * (0.5 + var(--yr-zoom, 1) / 2)); line-height: 1.25; margin: 0 0 20px; }
        h2, h3, h4 { line-height: 1.3; }
        /* Book text is justified, like a printed page; hyphenation (in the page's language)
           keeps the spaces between words from stretching on a narrow screen. */
        article { text-align: justify; -webkit-hyphens: auto; hyphens: auto; }
        article h1, article h2, article h3, article h4, article h5, article h6,
        article figcaption, article pre, article td, article th { text-align: left; -webkit-hyphens: manual; hyphens: manual; }
        img, video, iframe, svg { max-width: 100%; height: auto; border-radius: 6px; }
        figure { margin: 16px 0; }
        figcaption { color: var(--yr-muted, #9AA0AB) !important; font-size: calc(14px * var(--yr-zoom, 1)); }
        blockquote { margin: 16px 0; padding-left: 14px; border-left: 3px solid var(--yr-line, #3A3F4A); color: var(--yr-muted, #9AA0AB) !important; }
        pre, code { font-family: monospace; font-size: calc(15px * var(--yr-zoom, 1)); }
        pre { overflow-x: auto; padding: 12px; background-color: var(--yr-code, #1F222A) !important; border-radius: 6px; }
        table { display: block; overflow-x: auto; border-collapse: collapse; }
        td, th { border: 1px solid var(--yr-line, #3A3F4A); padding: 4px 8px; }
        hr { border: none; border-top: 1px solid var(--yr-line, #3A3F4A); }
        .empty { color: var(--yr-muted, #9AA0AB); font-style: italic; }
        /* The paragraph being read aloud. */
        .yr-reading, article .yr-reading {
          background-color: var(--yr-mark, rgba(124, 183, 255, 0.13)) !important;
          box-shadow: 0 0 0 6px var(--yr-mark, rgba(124, 183, 255, 0.13));
          border-radius: 4px;
          transition: background-color 0.3s;
        }
    """.trimIndent()

    /**
     * Called by the app (WebView.evaluateJavascript) as reading moves on:
     * yrRead(paragraph, progress 0..1, follow). Highlights that paragraph's element
     * (-1: none) and, with follow, scrolls smoothly to keep the text being read in
     * view: a short paragraph as a whole, a long one at the line being read.
     */
    const val READ_FUNCTION = "yrRead"

    /**
     * Stands for the page's look (text size, colours, font, spacing: [ReaderLook]) in a
     * built page; [ArticleWebView] fills it in when loading (so a change doesn't count as
     * new content) and later changes it with [ReaderLook.script], without reloading.
     */
    const val STYLE_TOKEN = "__YR_STYLE__"

    /**
     * Where a tap on a paragraph goes: the page navigates to "yolibro-tap:<paragraph>",
     * which the app catches as a link ([tappedParagraph]). Taps on links are left alone.
     */
    const val TAP_SCHEME = "yolibro-tap"

    /** The paragraph a tap reported through [TAP_SCHEME], or null for any other link. */
    fun tappedParagraph(url: String): Int? =
        url.takeIf { it.startsWith("$TAP_SCHEME:") }?.substringAfter(':')?.toIntOrNull()

    /** Scrolls to the element with [id], or puts [paragraph] at the top, as the page opens. */
    private fun scrollScript(id: String?, paragraph: Int?): String {
        val target = when {
            id != null -> {
                val js = id.replace("\\", "\\\\").replace("'", "\\'").replace("<", "\\x3c")
                "document.getElementById('$js')"
            }
            paragraph != null && paragraph > 0 -> "yrFind($paragraph)"
            else -> return ""
        }
        // Right away (before the app first asks where the reader is, at page finished),
        // and again once images have loaded and may have moved things.
        return "<script>(function () { function go() { var e = $target; if (e) e.scrollIntoView(); } " +
            "go(); window.addEventListener('load', go); })();</script>"
    }

    /**
     * Called by the app (evaluateJavascript) to learn where the reader is: the number
     * of the first paragraph whose element is still on screen, or [AT_END] when the
     * page is scrolled to its bottom (-1 if there's nothing numbered).
     */
    const val TOP_FUNCTION = "yrTop"
    const val AT_END = 1_000_000

    private val SCRIPT = """
        var yrEl = null;
        // The element of paragraph i, or else of the nearest one before it. One pass over
        // the numbered elements: counting down from i, one query each, hung the page when
        // i was far past the end (a book listened to the end is saved at a huge paragraph).
        function yrFind(i) {
          var els = document.querySelectorAll('[${Html.PARAGRAPH_ATTR}]');
          var best = null, bestN = -1;
          for (var k = 0; k < els.length; k++) {
            var ns = els[k].getAttribute('${Html.PARAGRAPH_ATTR}').split(' ');
            for (var j = 0; j < ns.length; j++) {
              var n = parseInt(ns[j], 10);
              if (!isNaN(n) && n <= i && n > bestN) { best = els[k]; bestN = n; }
            }
          }
          return best;
        }
        document.addEventListener('click', function (e) {
          if (!e.target.closest || e.target.closest('a')) return;
          var el = e.target.closest('[${Html.PARAGRAPH_ATTR}]');
          if (!el) return;
          var n = parseInt(el.getAttribute('${Html.PARAGRAPH_ATTR}').split(' ')[0], 10);
          if (!isNaN(n)) window.location.href = '$TAP_SCHEME:' + n;
        });
        function $TOP_FUNCTION() {
          if (window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 4 &&
              window.scrollY > 0) return $AT_END;
          var els = document.querySelectorAll('[${Html.PARAGRAPH_ATTR}]');
          for (var k = 0; k < els.length; k++) {
            if (els[k].getBoundingClientRect().bottom > 8) {
              return parseInt(els[k].getAttribute('${Html.PARAGRAPH_ATTR}').split(' ')[0], 10);
            }
          }
          return -1;
        }
        function $READ_FUNCTION(i, progress, follow) {
          var el = i >= 0 ? yrFind(i) : null;
          if (el !== yrEl) {
            if (yrEl) yrEl.classList.remove('yr-reading');
            if (el) el.classList.add('yr-reading');
            yrEl = el;
          }
          if (!el || !follow) return;
          var r = el.getBoundingClientRect(), h = window.innerHeight, y;
          if (r.height < h * 0.6) {
            if (r.top >= h * 0.08 && r.bottom <= h * 0.85) return;
            y = r.top - h * 0.2;
          } else {
            var line = r.top + r.height * progress;
            if (line >= h * 0.15 && line <= h * 0.7) return;
            y = line - h * 0.3;
          }
          window.scrollTo({ top: Math.max(0, window.scrollY + y), behavior: 'smooth' });
        }
    """.trimIndent()
}
