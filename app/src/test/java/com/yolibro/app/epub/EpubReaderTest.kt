package com.yolibro.app.epub

import com.yolibro.app.text.Html
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubReaderTest {

    private val files = mutableListOf<File>()

    @After
    fun cleanUp() = files.forEach { it.delete() }

    /** Writes an EPUB with these entries (mimetype first, stored, as the spec asks). */
    private fun epub(entries: Map<String, ByteArray>): File {
        val file = File.createTempFile("test", ".epub").also { files += it }
        ZipOutputStream(file.outputStream()).use { zip ->
            val mime = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                crc = java.util.zip.CRC32().apply { update(mime) }.value
            })
            zip.write(mime)
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
        return file
    }

    private fun text(vararg entries: Pair<String, String>) = entries.associate { it.first to it.second.toByteArray() }

    private fun container(opf: String) = """<?xml version="1.0"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles><rootfile full-path="$opf" media-type="application/oebps-package+xml"/></rootfiles>
        </container>"""

    private fun chapter(title: String, body: String) = """<?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
        <head><title>$title</title></head><body>$body</body></html>"""

    // --- EPUB 3 ------------------------------------------------------------------

    private fun epub3() = epub(text(
        "META-INF/container.xml" to container("OEBPS/content.opf"),
        "OEBPS/content.opf" to """<?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="id">urn:uuid:1</dc:identifier>
                <dc:title>The River Book</dc:title>
                <dc:creator>Ana Ríos</dc:creator>
                <dc:creator>Ben Lake</dc:creator>
                <dc:language>en-GB</dc:language>
              </metadata>
              <manifest>
                <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                <item id="cov" href="images/the%20cover.jpg" media-type="image/jpeg" properties="cover-image"/>
                <item id="c1" href="text/one.xhtml" media-type="application/xhtml+xml"/>
                <item id="c2" href="text/two.xhtml" media-type="application/xhtml+xml"/>
                <item id="notes" href="text/notes.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine>
                <itemref idref="c1"/>
                <itemref idref="notes" linear="no"/>
                <itemref idref="c2"/>
              </spine>
            </package>""",
        "OEBPS/nav.xhtml" to chapter("Contents", """
            <nav epub:type="landmarks"><ol><li><a href="text/two.xhtml">Wrong list</a></li></ol></nav>
            <nav epub:type="toc"><h1>Contents</h1><ol>
              <li><a href="text/one.xhtml">Part One</a>
                <ol><li><a href="text/one.xhtml#s2">The bridge</a></li></ol></li>
              <li><span>Interlude</span><ol><li><a href="text/two.xhtml">Part Two</a></li></ol></li>
            </ol></nav>"""),
        "OEBPS/text/one.xhtml" to chapter("One", """
            <h1>Part One</h1><p>The boats left<a id="n1"/> before&#160;sunrise.</p>
            <div class="sep"/><p id="s2">By nine the fog had lifted.</p>
            <p><img src="../images/the%20cover.jpg" alt=""/></p>"""),
        "OEBPS/text/two.xhtml" to chapter("Two", "<p>The end.</p>"),
        "OEBPS/text/notes.xhtml" to chapter("Notes", "<p>A note.</p>"),
    ) + mapOf("OEBPS/images/the cover.jpg" to byteArrayOf(1, 2, 3)))

    @Test
    fun readsEpub3Metadata() = EpubReader(epub3()).use { r ->
        val b = r.book
        assertEquals("The River Book", b.title)
        assertEquals(listOf("Ana Ríos", "Ben Lake"), b.authors)
        assertEquals("en-GB", b.language)
        assertEquals("OEBPS/images/the cover.jpg", b.coverPath)
        assertEquals(3, r.resource(b.coverPath!!)!!.size)
    }

    @Test
    fun readsSpineInOrderWithLinearFlag() = EpubReader(epub3()).use { r ->
        val c = r.book.chapters
        assertEquals(listOf("OEBPS/text/one.xhtml", "OEBPS/text/notes.xhtml", "OEBPS/text/two.xhtml"), c.map { it.path })
        assertEquals(listOf(true, false, true), c.map { it.linear })
        assertEquals(listOf(0, 2), r.book.readingOrder.map { it.index })
    }

    @Test
    fun readsNestedNavTocAndNamesChapters() = EpubReader(epub3()).use { r ->
        val toc = r.book.toc
        assertEquals(listOf("Part One", "The bridge", "Part Two"), toc.map { it.title })
        assertEquals(listOf(0, 1, 1), toc.map { it.level })
        assertEquals("s2", toc[1].fragment)
        assertEquals("OEBPS/text/one.xhtml", toc[1].path)
        assertEquals(listOf("Part One", null, "Part Two"), r.book.chapters.map { it.title })
    }

    @Test
    fun chapterBodySurvivesHtmlParsing() = EpubReader(epub3()).use { r ->
        val body = r.chapterBody(0)
        // A self-closing <a/> or <div/> must not swallow the text after it.
        assertEquals(
            listOf("Part One", "The boats left before sunrise.", "By nine the fog had lifted."),
            Html.readable(body).paragraphs,
        )
        assertTrue(body.contains("<a id=\"n1\"></a>"))
        assertTrue(body.contains("src=\"../images/the%20cover.jpg\""))
    }

    // --- EPUB 2 ------------------------------------------------------------------

    private fun epub2(withNcx: Boolean = true) = epub(text(
        "META-INF/container.xml" to container("content.opf"),
        "content.opf" to """<?xml version="1.0"?>
            <opf:package xmlns:opf="http://www.idpf.org/2007/opf" version="2.0">
              <opf:metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>  Cien años  </dc:title>
                <dc:creator opf:role="aut">Autora Uno</dc:creator>
                <dc:language>es</dc:language>
                <opf:meta name="cover" content="cover-img"/>
              </opf:metadata>
              <opf:manifest>
                <opf:item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                <opf:item id="cover-img" href="img/portada.png" media-type="image/png"/>
                <opf:item id="a" href="a.html" media-type="application/xhtml+xml"/>
                <opf:item id="b" href="b.html" media-type="application/xhtml+xml"/>
              </opf:manifest>
              <opf:spine ${if (withNcx) "toc=\"ncx\"" else ""}>
                <opf:itemref idref="a"/><opf:itemref idref="b"/>
              </opf:spine>
            </opf:package>""",
        "a.html" to chapter("A", "<h2>Capítulo uno</h2><p>Había una vez…</p>"),
        "b.html" to chapter("B", "<p>Fin.</p>"),
    ) + (if (withNcx) text("toc.ncx" to """<?xml version="1.0"?>
            <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><navMap>
              <navPoint id="p1"><navLabel><text>Capítulo uno</text></navLabel><content src="a.html"/>
                <navPoint id="p2"><navLabel><text>Sección</text></navLabel><content src="a.html#sec"/></navPoint>
              </navPoint>
              <navPoint id="p3"><navLabel><text>Capítulo dos</text></navLabel><content src="b.html"/></navPoint>
            </navMap></ncx>""") else emptyMap()))

    @Test
    fun readsEpub2WithPrefixedTagsAndNcx() = EpubReader(epub2()).use { r ->
        val b = r.book
        assertEquals("Cien años", b.title)
        assertEquals(listOf("Autora Uno"), b.authors)
        assertEquals("es", b.language)
        assertEquals("img/portada.png", b.coverPath)
        assertEquals(listOf("Capítulo uno", "Sección", "Capítulo dos"), b.toc.map { it.title })
        assertEquals(listOf(0, 1, 0), b.toc.map { it.level })
        assertEquals(listOf("Capítulo uno", "Capítulo dos"), b.chapters.map { it.title })
    }

    @Test
    fun withoutTocChaptersHaveNoTitles() = EpubReader(epub2(withNcx = false)).use { r ->
        assertTrue(r.book.toc.isEmpty())
        assertEquals(listOf(null, null), r.book.chapters.map { it.title })
    }

    @Test
    fun honoursDeclaredEncoding() {
        val latin1 = Charset.forName("ISO-8859-1")
        val file = epub(text(
            "META-INF/container.xml" to container("book.opf"),
            "book.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf">
                <metadata><title>T</title></metadata>
                <manifest><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/></manifest>
                <spine><itemref idref="a"/></spine></package>""",
        ) + mapOf("a.xhtml" to """<?xml version="1.0" encoding="ISO-8859-1"?>
            <html xmlns="http://www.w3.org/1999/xhtml"><body><p>Mañana será otro día.</p></body></html>"""
            .toByteArray(latin1)))
        EpubReader(file).use { r ->
            assertEquals(listOf("Mañana será otro día."), Html.readable(r.chapterBody(0)).paragraphs)
            assertNull(r.book.language)
        }
    }

    // --- Several chapters in one file ----------------------------------------------

    /** Like books converted from one long file: chapters start at anchors inside files. */
    private fun packed() = epub(text(
        "META-INF/container.xml" to container("content.opf"),
        "content.opf" to """<package xmlns="http://www.idpf.org/2007/opf" version="2.0">
            <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Packed</dc:title></metadata>
            <manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
              <item id="t" href="title.xhtml" media-type="application/xhtml+xml"/>
              <item id="a" href="a.html" media-type="application/xhtml+xml"/>
              <item id="b" href="b.html" media-type="application/xhtml+xml"/></manifest>
            <spine toc="ncx"><itemref idref="t"/><itemref idref="a"/><itemref idref="b"/></spine></package>""",
        "toc.ncx" to """<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/"><navMap>
            <navPoint><navLabel><text>ONE</text></navLabel><content src="a.html#c1"/></navPoint>
            <navPoint><navLabel><text>TWO</text></navLabel><content src="a.html#c2"/></navPoint>
            <navPoint><navLabel><text>THREE</text></navLabel><content src="b.html"/>
              <navPoint><navLabel><text>A section</text></navLabel><content src="b.html#sub"/></navPoint></navPoint>
            <navPoint><navLabel><text>FOUR</text></navLabel><content src="b.html#c4"/></navPoint>
            </navMap></ncx>""",
        "title.xhtml" to chapter("Title", "<h1>Packed</h1>"),
        "a.html" to chapter("A", """<p>Preface text.</p><h2><a id="c1"/>ONE</h2><p>a1</p>
            <div><p><a id="c2"></a></p><h2>TWO</h2><p>b1</p></div><p>b2</p>"""),
        "b.html" to chapter("B", """<h2>THREE</h2><p>c1</p><p id="sub">c2</p><h2 id="c4">FOUR</h2><p>d1</p>"""),
    ))

    @Test
    fun splitsFilesAtContentsAnchors() = EpubReader(packed()).use { r ->
        val c = r.book.chapters
        assertEquals(listOf(null, null, "ONE", "TWO", "THREE", "FOUR"), c.map { it.title })
        assertEquals(listOf(0, 1, 2, 3, 4, 5), c.map { it.index })
        assertEquals(listOf(null, null, "c1", "c2", null, "c4"), c.map { it.startId })
        fun text(i: Int) = Html.readable(r.chapterBody(i)).paragraphs
        assertEquals(listOf("Preface text."), text(1))
        assertEquals(listOf("ONE", "a1"), text(2))
        assertEquals(listOf("TWO", "b1", "b2"), text(3))
        // The sub-section (a deeper contents entry) stays inside THREE.
        assertEquals(listOf("THREE", "c1", "c2"), text(4))
        assertEquals(listOf("FOUR", "d1"), text(5))
    }

    @Test
    fun linksLandInTheChapterHoldingTheirTarget() = EpubReader(packed()).use { r ->
        assertEquals(3, r.chapterFor("a.html", "c2"))
        assertEquals(1, r.chapterFor("a.html", null))
        assertEquals(4, r.chapterFor("b.html", "sub"))
        assertEquals(5, r.chapterFor("b.html", "c4"))
        assertEquals(0, r.chapterFor("title.xhtml", null))
        assertNull(r.chapterFor("missing.html", null))
    }

    @Test
    fun filesWithOneChapterAreNotSplit() = EpubReader(epub3()).use { r ->
        // "The bridge" (#s2) is a deeper entry: one.xhtml stays whole.
        assertEquals(3, r.book.chapters.size)
        assertTrue(r.book.chapters.all { it.startId == null && it.endId == null })
    }

    // --- Errors ------------------------------------------------------------------

    @Test
    fun refusesDrm() {
        val file = epub(text(
            "META-INF/container.xml" to container("c.opf"),
            "META-INF/encryption.xml" to """<encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container"
                xmlns:enc="http://www.w3.org/2001/04/xmlenc#"><enc:EncryptedData>
                <enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/>
                </enc:EncryptedData></encryption>""",
        ))
        try {
            EpubReader(file).close()
            fail("DRM book opened")
        } catch (e: EpubException.Drm) {
            assertTrue(e.message!!.contains("DRM"))
        }
    }

    @Test
    fun acceptsFontObfuscation() {
        val obfuscated = epub2().let { f ->
            // Same book plus an encryption.xml that only obfuscates a font.
            val entries = java.util.zip.ZipFile(f).use { z ->
                z.entries().asSequence().filter { it.name != "mimetype" }
                    .associate { it.name to z.getInputStream(it).readBytes() }
            }
            epub(entries + text("META-INF/encryption.xml" to """<encryption
                xmlns:enc="http://www.w3.org/2001/04/xmlenc#"><enc:EncryptedData>
                <enc:EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/>
                </enc:EncryptedData></encryption>"""))
        }
        EpubReader(obfuscated).use { assertEquals("Cien años", it.book.title) }
    }

    @Test
    fun refusesFilesThatAreNotEpubs() {
        val notZip = File.createTempFile("test", ".epub").also { files += it; it.writeText("hello") }
        assertNotEpub(notZip)
        assertNotEpub(epub(text("hello.txt" to "no container")))
        assertNotEpub(epub(text(
            "META-INF/container.xml" to container("c.opf"),
            "c.opf" to """<package><metadata/><manifest/><spine/></package>""",
        )))
    }

    private fun assertNotEpub(file: File) {
        try {
            EpubReader(file).close()
            fail("opened ${file.name}")
        } catch (e: EpubException.NotEpub) {
            assertFalse(e.message.isNullOrBlank())
        }
    }

    // --- Paths -------------------------------------------------------------------

    @Test
    fun resolvesRelativeEncodedPaths() {
        assertEquals("OEBPS/images/a b.png", EpubPaths.resolve("OEBPS/text/c.xhtml", "../images/a%20b.png"))
        assertEquals("OEBPS/text/c.xhtml", EpubPaths.resolve("OEBPS/text/c.xhtml", "#note"))
        assertEquals("x.html", EpubPaths.resolve("content.opf", "./x.html#top"))
        assertEquals("a.html", EpubPaths.resolve("OEBPS/c.opf", "../../../a.html"))
        assertEquals("a+b.html", EpubPaths.resolve("c.opf", "a+b.html"))
    }
}
