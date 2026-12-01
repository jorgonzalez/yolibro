package com.yolibro.app.kobo

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Turns an EPUB into a kepub, Kobo's own kind of EPUB, the way Calibre does when it
 * sends a book to a Kobo: in every page, the body is wrapped in Kobo's two page
 * divs, and each sentence in a span with a marker, `kobo.<paragraph>.<sentence>`,
 * which is how a Kobo records places exactly. The text and everything else stay as
 * they are; the file is to be saved as `<name>.kepub.epub`.
 */
object Kepub {

    /** Writes [input] as a kepub to [output]. Pages that can't be read as XHTML are copied unchanged. */
    fun convert(input: File, output: File) {
        ZipFile(input).use { zip ->
            val pages = pageNames(zip)
            ZipOutputStream(output.outputStream().buffered()).use { out ->
                // "mimetype" first and stored, as EPUB readers expect.
                val mime = zip.getEntry("mimetype")?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
                    ?: "application/epub+zip".toByteArray()
                out.putNextEntry(ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mime.size.toLong()
                    crc = CRC32().apply { update(mime) }.value
                })
                out.write(mime)
                out.closeEntry()
                for (entry in zip.entries()) {
                    if (entry.name == "mimetype" || entry.isDirectory) continue
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    val data = if (entry.name in pages) page(bytes) ?: bytes else bytes
                    out.putNextEntry(ZipEntry(entry.name))
                    out.write(data)
                    out.closeEntry()
                }
            }
        }
    }

    /** The book's XHTML pages, from its package's manifest (paths inside the zip). */
    private fun pageNames(zip: ZipFile): Set<String> {
        val container = zip.getEntry("META-INF/container.xml") ?: return emptySet()
        val opfPath = zip.getInputStream(container).use { Jsoup.parse(it, "UTF-8", "", Parser.xmlParser()) }
            .selectFirst("rootfile")?.attr("full-path")?.takeIf { it.isNotBlank() } ?: return emptySet()
        val opf = zip.getEntry(opfPath)?.let { e -> zip.getInputStream(e).use { Jsoup.parse(it, "UTF-8", "", Parser.xmlParser()) } }
            ?: return emptySet()
        val base = opfPath.substringBeforeLast('/', "")
        return opf.getElementsByTag("item")
            .filter { it.attr("media-type") == "application/xhtml+xml" }
            .map { resolve(base, it.attr("href")) }
            .toSet()
    }

    private fun resolve(base: String, href: String): String {
        val parts = ArrayList<String>()
        for (p in ((if (base.isEmpty()) "" else "$base/") + java.net.URLDecoder.decode(href.substringBefore('#'), "UTF-8")).split('/')) {
            when (p) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += p
            }
        }
        return parts.joinToString("/")
    }

    /** One page as a kepub page; null if it isn't XHTML with a body (then it's left alone). */
    internal fun page(bytes: ByteArray): ByteArray? {
        val doc = try {
            Jsoup.parse(String(bytes, Charsets.UTF_8), "", Parser.xmlParser())
        } catch (e: Exception) {
            return null
        }
        val body = doc.getElementsByTag("body").firstOrNull() ?: return null
        if (body.getElementById("book-columns") != null || body.select("span.koboSpan").isNotEmpty()) return null // already a kepub
        addSpans(body)
        wrap(body)
        doc.outputSettings()
            .syntax(Document.OutputSettings.Syntax.xml)
            .escapeMode(Entities.EscapeMode.xhtml)
            .charset(Charsets.UTF_8)
            .prettyPrint(false)
        return doc.outerHtml().toByteArray(Charsets.UTF_8)
    }

    /** Kobo's page wrappers: body > div#book-columns > div#book-inner > (the body's content). */
    private fun wrap(body: Element) {
        val inner = Element("div").attr("id", "book-inner")
        for (child in body.childNodes().toList()) inner.appendChild(child)
        body.appendChild(Element("div").attr("id", "book-columns").appendChild(inner))
    }

    /** Elements that start a new paragraph number (as Kobo and Calibre count them). */
    private val BLOCKS = setOf(
        "p", "h1", "h2", "h3", "h4", "h5", "h6", "li", "dt", "dd", "blockquote", "pre",
        "div", "td", "th", "figcaption", "caption", "section", "article", "aside", "header", "footer",
    )

    /** Text that's never read: not given markers. */
    private val SKIP = setOf("script", "style", "svg", "math", "head", "title")

    /** Ends of sentences: the space after . ! ? … (and closing quotes or brackets). */
    private val SENTENCE_END = Regex("""[.!?…]+["'”’»)\]]*\s+""")

    private class Counter {
        var paragraph = 0
        var sentence = 0
        /** Whether the paragraph number in use already has markers (so the next block takes a new one). */
        var used = true

        fun next(): String {
            sentence++
            used = true
            return "kobo.$paragraph.$sentence"
        }

        fun newParagraph() {
            if (!used) return
            paragraph++
            sentence = 0
            used = false
        }
    }

    private fun addSpans(body: Element) {
        val c = Counter()
        c.newParagraph()
        visit(body, c)
    }

    private fun visit(el: Element, c: Counter) {
        for (node in el.childNodes().toList()) {
            when (node) {
                is TextNode -> spanText(node, c)
                is Element -> {
                    val name = node.normalName().substringAfter(':')
                    when {
                        name in SKIP -> Unit
                        name == "img" || name == "image" -> {
                            // A picture gets a marker of its own, as Kobo pages have them.
                            val span = span(c.next())
                            node.before(span)
                            span.appendChild(node)
                        }
                        name in BLOCKS -> {
                            c.newParagraph()
                            visit(node, c)
                            c.newParagraph()
                        }
                        else -> visit(node, c)
                    }
                }
            }
        }
    }

    /** Wraps [text]'s sentences in marker spans (blank text is left as it is). */
    private fun spanText(text: TextNode, c: Counter) {
        val s = text.wholeText
        if (s.isBlank()) return
        val parts = ArrayList<String>()
        var from = 0
        for (m in SENTENCE_END.findAll(s)) {
            if (m.range.last + 1 < s.length) {
                parts += s.substring(from, m.range.last + 1)
                from = m.range.last + 1
            }
        }
        parts += s.substring(from)
        val spans: List<Node> = parts.map { part ->
            if (part.isBlank()) TextNode(part) else span(c.next()).appendChild(TextNode(part))
        }
        text.before(spans.first())
        var last: Node = spans.first()
        for (n in spans.drop(1)) {
            last.after(n)
            last = n
        }
        text.remove()
    }

    private fun span(id: String) = Element("span").attr("class", "koboSpan").attr("id", id)
}
