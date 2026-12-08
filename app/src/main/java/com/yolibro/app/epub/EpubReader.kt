package com.yolibro.app.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeFilter
import org.jsoup.select.NodeTraversor
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Opens an EPUB (2 or 3) file: reads its package document (title, authors, language,
 * cover, spine) and table of contents (EPUB 3 nav document, or EPUB 2 NCX) on
 * construction, and chapter contents on demand.
 *
 * Nothing is extracted to disk: entries are read straight from the zip, only by the
 * names the book's own files give, each up to [MAX_ENTRY_BYTES].
 *
 * Throws [EpubException] when the file isn't a usable EPUB or is DRM-protected.
 */
class EpubReader(val file: File) : Closeable {

    private val zip: ZipFile = try {
        ZipFile(file)
    } catch (e: ZipException) {
        throw EpubException.NotEpub("not a zip file")
    } catch (e: IOException) {
        throw EpubException.NotEpub(e.message ?: "can't be read")
    }

    /** For files split into several chapters: each element id's position in the file.
     * Declared before [book], which fills it while parsing. */
    private val idOrder = HashMap<String, Map<String, Int>>()

    val book: EpubBook = try {
        parse()
    } catch (e: Exception) {
        zip.close()
        throw e
    }

    /**
     * The body of chapter [index] as HTML (just its part of the file, when the file
     * holds several chapters), with the XHTML made safe for an HTML parser (no
     * self-closing non-void tags). Links and image sources are left as written; resolve
     * them against [Chapter.path] with [EpubPaths.resolve].
     */
    fun chapterBody(index: Int): String {
        val chapter = book.chapters[index]
        val doc = parseXml(chapter.path) ?: return ""
        val body = doc.selectFirst("body") ?: doc.children().firstOrNull() ?: return ""
        cutToSection(body, chapter.startId, chapter.endId)
        return xhtmlToHtml(body)
    }

    /**
     * The chapter a link into file [path] (with an optional #[fragment]) lands in; null
     * if the book has no such file.
     */
    fun chapterFor(path: String, fragment: String?): Int? {
        val parts = book.chapters.filter { it.path == path }
        if (parts.size <= 1 || fragment == null) return parts.firstOrNull()?.index
        val order = idOrder[path] ?: return parts.first().index
        val at = order[fragment] ?: return parts.first().index
        return parts.lastOrNull { p -> (p.startId?.let { order[it] } ?: -1) <= at }?.index ?: parts.first().index
    }

    /** Raw bytes of a file in the book (an image, the cover); null if it isn't there. */
    fun resource(path: String): ByteArray? = readBytesOrNull(path)

    override fun close() = zip.close()

    // --- Parsing ---------------------------------------------------------------

    private fun parse(): EpubBook {
        checkNoDrm()
        val container = parseXml(CONTAINER) ?: throw EpubException.NotEpub("no $CONTAINER")
        val opfPath = container.elements("rootfile")
            .firstOrNull { it.attr("media-type").ifEmpty { OPF_TYPE } == OPF_TYPE }
            ?.attr("full-path")?.takeIf { it.isNotBlank() }
            ?.let { EpubPaths.decode(it).trimStart('/') }
            ?: throw EpubException.NotEpub("no package document")
        val opf = parseXml(opfPath) ?: throw EpubException.NotEpub("missing $opfPath")

        data class Item(val id: String, val path: String, val mediaType: String, val properties: Set<String>)

        val items = opf.elements("item").mapNotNull { e ->
            val href = e.attr("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Item(
                id = e.attr("id"),
                path = EpubPaths.resolve(opfPath, href),
                mediaType = e.attr("media-type").lowercase(),
                properties = e.attr("properties").split(' ').filter { it.isNotBlank() }.toSet(),
            )
        }
        val byId = items.associateBy { it.id }

        val metadata = opf.elements("metadata").firstOrNull() ?: opf
        val title = metadata.elements("title").firstNotNullOfOrNull { it.text().trim().ifEmpty { null } }
            ?: opfPath.substringAfterLast('/').substringBeforeLast('.')
        val authors = metadata.elements("creator").map { it.text().trim() }.filter { it.isNotEmpty() }.distinct()
        val language = metadata.elements("language").firstNotNullOfOrNull { it.text().trim().ifEmpty { null } }

        val coverPath = items.firstOrNull { "cover-image" in it.properties }?.path
            ?: metadata.elements("meta").firstOrNull { it.attr("name") == "cover" }
                ?.attr("content")?.let { byId[it] }?.takeIf { it.mediaType.startsWith("image/") }?.path
            ?: items.firstOrNull { it.mediaType.startsWith("image/") && "cover" in it.id.lowercase() }?.path
            ?: items.firstOrNull {
                it.mediaType.startsWith("image/") && "cover" in it.path.substringAfterLast('/').lowercase()
            }?.path

        val spine = opf.elements("spine").firstOrNull()
        val spineItems = spine?.elements("itemref").orEmpty().mapNotNull { ref ->
            byId[ref.attr("idref")]?.let { it to (ref.attr("linear").lowercase() != "no") }
        }
        if (spineItems.isEmpty()) throw EpubException.NotEpub("no chapters")

        val toc = items.firstOrNull { "nav" in it.properties }?.let { navToc(it.path) }?.takeIf { it.isNotEmpty() }
            ?: (spine?.attr("toc")?.let { byId[it] } ?: items.firstOrNull { it.mediaType == NCX_TYPE })
                ?.let { ncxToc(it.path) }
            ?: emptyList()

        // A file's chapters: split where the contents point inside it (books converted
        // from one long file); otherwise the whole file, titled by its first entry.
        val chapters = mutableListOf<Chapter>()
        for ((item, linear) in spineItems) {
            val entries = toc.filter { it.path == item.path }
            // Only entries at the file's top contents level split it: sections inside a
            // chapter (deeper entries) stay in their chapter.
            val top = entries.minOfOrNull { it.level }
            val splitting = entries.filter { it.level == top }
            val parts = if (splitting.any { it.fragment != null }) splitPoints(item.path, splitting) else null
            if (parts == null) {
                chapters += Chapter(chapters.size, item.path, entries.firstOrNull()?.title, linear)
            } else {
                parts.forEachIndexed { k, (startId, title) ->
                    chapters += Chapter(chapters.size, item.path, title, linear, startId, parts.getOrNull(k + 1)?.first)
                }
            }
        }
        return EpubBook(title, authors, language, coverPath, chapters, toc)
    }

    /**
     * Where file [path] splits into chapters, from the contents [entries] pointing into
     * it: (start element id, title) in document order, the first with a null id when
     * text comes before the first entry's element. Null when it doesn't need splitting.
     */
    private fun splitPoints(path: String, entries: List<TocEntry>): List<Pair<String?, String?>>? {
        val doc = parseXml(path) ?: return null
        val body = doc.selectFirst("body") ?: return null
        val order = HashMap<String, Int>()
        body.allElements.forEachIndexed { i, e -> e.id().takeIf { it.isNotEmpty() }?.let { order.putIfAbsent(it, i) } }
        val starts = entries.mapNotNull { e ->
            if (e.fragment == null) Triple(0, null, e.title) else order[e.fragment]?.let { Triple(it, e.fragment, e.title) }
        }.distinctBy { it.first }.sortedBy { it.first }
        if (starts.isEmpty()) return null
        val points: MutableList<Pair<String?, String?>> =
            starts.map { (pos, id, title) -> (if (pos == 0) null else id) to title }.toMutableList()
        val firstId = points.first().first
        if (firstId != null && textBefore(body, body.getElementById(firstId)).isNotBlank()) {
            points.add(0, null to entries.firstOrNull { it.fragment == null }?.title)
        }
        if (points.size < 2) return null
        idOrder[path] = order
        return points
    }

    /** EPUB 3: the `<nav epub:type="toc">` list (or the first nav if none says so). */
    private fun navToc(navPath: String): List<TocEntry> {
        val doc = parseXml(navPath) ?: return emptyList()
        val navs = doc.elements("nav")
        val nav = navs.firstOrNull { "toc" in it.attr("epub:type").split(' ') } ?: navs.firstOrNull() ?: return emptyList()
        val list = nav.children().firstOrNull { it.localName() == "ol" } ?: return emptyList()
        val out = mutableListOf<TocEntry>()
        fun walk(ol: Element, level: Int) {
            for (li in ol.children().filter { it.localName() == "li" }) {
                val label = li.children().firstOrNull { it.localName() == "a" || it.localName() == "span" }
                val href = label?.takeIf { it.localName() == "a" }?.attr("href")
                val text = label?.text()?.trim().orEmpty()
                if (href != null && href.isNotBlank() && text.isNotEmpty()) out += entry(navPath, href, text, level)
                li.children().firstOrNull { it.localName() == "ol" }?.let { walk(it, level + 1) }
            }
        }
        walk(list, 0)
        return out
    }

    /** EPUB 2: the NCX `navMap`, nested `navPoint`s. */
    private fun ncxToc(ncxPath: String): List<TocEntry> {
        val doc = parseXml(ncxPath) ?: return emptyList()
        val map = doc.elements("navMap").firstOrNull() ?: return emptyList()
        val out = mutableListOf<TocEntry>()
        fun walk(parent: Element, level: Int) {
            for (point in parent.children().filter { it.localName() == "navPoint" }) {
                val text = point.children().firstOrNull { it.localName() == "navLabel" }?.text()?.trim().orEmpty()
                val src = point.children().firstOrNull { it.localName() == "content" }?.attr("src").orEmpty()
                if (src.isNotBlank() && text.isNotEmpty()) out += entry(ncxPath, src, text, level)
                walk(point, level + 1)
            }
        }
        walk(map, 0)
        return out
    }

    private fun entry(fromPath: String, href: String, title: String, level: Int): TocEntry {
        val fragment = href.substringAfter('#', "").ifEmpty { null }
        return TocEntry(title, EpubPaths.resolve(fromPath, href), fragment, level)
    }

    /**
     * META-INF/encryption.xml lists encrypted files. Font obfuscation (IDPF, Adobe) is
     * harmless; anything else means the text is encrypted, i.e. DRM.
     */
    private fun checkNoDrm() {
        val enc = parseXml(ENCRYPTION) ?: return
        val drm = enc.elements("EncryptionMethod").any { it.attr("Algorithm") !in FONT_OBFUSCATION }
        if (drm) throw EpubException.Drm()
    }

    // --- Zip and XML -------------------------------------------------------------

    private fun readBytesOrNull(path: String): ByteArray? {
        val entry = zip.getEntry(path)
            ?: zip.entries().asSequence().firstOrNull { it.name.equals(path, ignoreCase = true) }
            ?: return null
        if (entry.isDirectory) return null
        zip.getInputStream(entry).use { input ->
            val bytes = input.readNBytesCompat(MAX_ENTRY_BYTES + 1)
            if (bytes.size > MAX_ENTRY_BYTES) throw EpubException.TooLarge(path)
            return bytes
        }
    }

    /** jsoup in XML mode: keeps XHTML's self-closing tags, honours the declared encoding. */
    private fun parseXml(path: String): Document? {
        val bytes = readBytesOrNull(path) ?: return null
        return Jsoup.parse(ByteArrayInputStream(bytes), null, "", Parser.xmlParser())
    }

    companion object {
        const val CONTAINER = "META-INF/container.xml"
        const val ENCRYPTION = "META-INF/encryption.xml"
        const val OPF_TYPE = "application/oebps-package+xml"
        const val NCX_TYPE = "application/x-dtbncx+xml"

        /** Largest single file read from a book (a chapter, an image): 32 MB. */
        const val MAX_ENTRY_BYTES = 32 * 1024 * 1024

        private val FONT_OBFUSCATION = setOf(
            "http://www.idpf.org/2008/embedding",
            "http://ns.adobe.com/pdf/enc#RC",
        )

        /**
         * Cuts [body] down to the part from the element with id [startId] up to (not
         * including) the one with id [endId]; nulls (or ids not found) mean the start or
         * end. Ancestors are kept, so the part stays well formed.
         */
        internal fun cutToSection(body: Element, startId: String?, endId: String?) {
            endId?.let { body.getElementById(it) }?.let { end ->
                var n: Node = end
                var first = true
                while (n !== body) {
                    val parent = n.parentNode() ?: break
                    var s = n.nextSibling()
                    while (s != null) {
                        val next = s.nextSibling()
                        s.remove()
                        s = next
                    }
                    if (first) {
                        n.remove()
                        first = false
                    }
                    n = parent
                }
            }
            startId?.let { body.getElementById(it) }?.let { start ->
                var n: Node = start
                while (n !== body) {
                    var s = n.previousSibling()
                    while (s != null) {
                        val prev = s.previousSibling()
                        s.remove()
                        s = prev
                    }
                    n = n.parentNode() ?: break
                }
            }
        }

        /** The text in [root] before element [el] (all of it if [el] is null). */
        internal fun textBefore(root: Element, el: Element?): String {
            val out = StringBuilder()
            NodeTraversor.filter(object : NodeFilter {
                override fun head(node: Node, depth: Int): NodeFilter.FilterResult {
                    if (node === el) return NodeFilter.FilterResult.STOP
                    if (node is TextNode) out.append(node.text())
                    return NodeFilter.FilterResult.CONTINUE
                }

                override fun tail(node: Node, depth: Int) = NodeFilter.FilterResult.CONTINUE
            }, root)
            return out.toString()
        }

        /** Void elements in HTML: the only ones that may be written `<x/>`. */
        private val VOID = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr",
        )

        /**
         * The inner HTML of [root], written so an HTML parser rebuilds the same tree:
         * namespace prefixes dropped from tag names, empty non-void elements written
         * with an end tag (`<a id="x"/>` would otherwise swallow what follows).
         */
        internal fun xhtmlToHtml(root: Element): String {
            for (el in root.allElements) {
                if (el === root) continue
                val local = el.localName()
                if (local != el.tagName()) el.tagName(local)
                if (local !in VOID && el.childNodeSize() == 0) el.appendText("")
            }
            root.ownerDocument()?.outputSettings()
                ?.syntax(Document.OutputSettings.Syntax.html)
                ?.prettyPrint(false)
            return root.html()
        }
    }
}

/** Paths inside the zip. */
object EpubPaths {
    /**
     * Resolves [href] (relative, possibly %-encoded, with a #fragment) against the
     * file it appears in ([fromPath]), giving a normalized full path without fragment.
     */
    fun resolve(fromPath: String, href: String): String {
        val clean = decode(href.substringBefore('#').substringBefore('?'))
        if (clean.isEmpty()) return fromPath
        val base = if (clean.startsWith('/')) "" else fromPath.substringBeforeLast('/', "")
        return normalize(if (base.isEmpty()) clean else "$base/$clean")
    }

    /** Removes "." and ".." segments and empty ones; never climbs above the root. */
    fun normalize(path: String): String {
        val out = ArrayDeque<String>()
        for (part in path.split('/')) when (part) {
            "", "." -> {}
            ".." -> out.removeLastOrNull()
            else -> out.addLast(part)
        }
        return out.joinToString("/")
    }

    fun decode(s: String): String =
        if ('%' !in s) s else try {
            URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
        } catch (e: IllegalArgumentException) {
            s
        }
}

/** Elements anywhere below with this local name (namespace prefix ignored, any case). */
private fun Element.elements(localName: String): List<Element> =
    allElements.filter { it !== this && it.localName().equals(localName, ignoreCase = true) }

private fun Element.localName(): String = tagName().substringAfter(':')

/** InputStream.readNBytes is API 33+ on Android; this works everywhere. */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
