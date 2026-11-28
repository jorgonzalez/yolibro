package com.yolibro.app.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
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
class EpubReader(file: File) : Closeable {

    private val zip: ZipFile = try {
        ZipFile(file)
    } catch (e: ZipException) {
        throw EpubException.NotEpub("not a zip file")
    } catch (e: IOException) {
        throw EpubException.NotEpub(e.message ?: "can't be read")
    }

    val book: EpubBook = try {
        parse()
    } catch (e: Exception) {
        zip.close()
        throw e
    }

    /**
     * The body of chapter [index] (a spine position) as HTML, with the XHTML made safe
     * for an HTML parser (no self-closing non-void tags). Links and image sources are
     * left as written; resolve them against [Chapter.path] with [EpubPaths.resolve].
     */
    fun chapterBody(index: Int): String {
        val chapter = book.chapters[index]
        val doc = parseXml(chapter.path) ?: return ""
        val body = doc.selectFirst("body") ?: doc.children().firstOrNull() ?: return ""
        return xhtmlToHtml(body)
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

        // A chapter's title: the first table-of-contents entry pointing into it.
        val titles = HashMap<String, String>()
        for (entry in toc) titles.putIfAbsent(entry.path, entry.title)

        val chapters = spineItems.mapIndexed { i, (item, linear) ->
            Chapter(index = i, path = item.path, title = titles[item.path], linear = linear)
        }
        return EpubBook(title, authors, language, coverPath, chapters, toc)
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
