package com.yolibro.app.epub

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Small EPUB files built in code, for tests outside the epub package. */
object TestEpubs {
    /** A zip with the stored mimetype first, then [entries]. */
    fun zip(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            val mime = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                crc = CRC32().apply { update(mime) }.value
            })
            zip.write(mime)
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
            }
        }
        return bytes.toByteArray()
    }

    /** An EPUB 3 book with [chapters] chapters, and a PNG-named cover if [cover] is given. */
    fun book(title: String, author: String = "Someone", chapters: Int = 2, cover: ByteArray? = null): ByteArray {
        val items = (1..chapters).joinToString("") {
            """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>"""
        }
        val coverItem = if (cover != null) """<item id="cv" href="cover.png" media-type="image/png" properties="cover-image"/>""" else ""
        val spine = (1..chapters).joinToString("") { """<itemref idref="c$it"/>""" }
        val entries = mutableMapOf(
            "META-INF/container.xml" to """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
                <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray(),
            "content.opf" to """<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>$title</dc:title>
                <dc:creator>$author</dc:creator><dc:language>en</dc:language></metadata>
                <manifest>$items$coverItem</manifest><spine>$spine</spine></package>""".toByteArray(),
        )
        for (i in 1..chapters) {
            entries["c$i.xhtml"] = """<html xmlns="http://www.w3.org/1999/xhtml"><body><p>Chapter $i.</p></body></html>""".toByteArray()
        }
        if (cover != null) entries["cover.png"] = cover
        return zip(entries)
    }
}
