package com.yolibro.app.kobo

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import java.io.File
import java.io.InputStream

/**
 * A Kobo plugged into the phone (it shows up as a USB drive once "Connect" is tapped
 * on it), reached through the folder the user allowed once ([tree], its top folder).
 * Nothing is installed on the Kobo and, here, nothing on it is changed: its database
 * is copied and read.
 */
class KoboDevice(context: Context, private val tree: () -> Uri?) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    /** Keeps access to the folder [uri] picked by the user, across restarts and replugs. */
    fun remember(uri: Uri) {
        resolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    /** Lets go of the folder's access (another one was chosen). */
    fun forget(uri: Uri) {
        try {
            resolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (e: SecurityException) {
            // Not held.
        }
    }

    /** Whether [uri] (or the remembered folder) is a Kobo's top folder, and it's plugged in. */
    fun isKobo(uri: Uri? = tree()): Boolean = uri != null && open(KoboPaths.DATABASE, uri)?.use { true } == true

    /** The file at [path] from the Kobo's top folder, or null if it isn't there (or the Kobo isn't). */
    fun open(path: String, uri: Uri? = tree()): InputStream? {
        uri ?: return null
        return try {
            resolver.openInputStream(documentUri(uri, path))
        } catch (e: Exception) {
            // Unplugged, not there, or the access was taken back.
            null
        }
    }

    /**
     * Copies [file] onto the Kobo, into its `yolibro` folder (made if needed), as [name]:
     * over [replacing] (a path from the top folder, sent before) or an empty file left by a
     * send that didn't finish, else under another name if that one is taken. Returns its
     * path from the top folder once the whole file is really on the Kobo (written through
     * to it, and its size checked), or null. The Kobo adds it to its library when unplugged.
     */
    fun send(file: File, name: String, replacing: String? = null): String? {
        val tree = tree() ?: return null
        return try {
            val root = DocumentsContract.getTreeDocumentId(tree)
            val folder = documentUri(tree, FOLDER).takeIf { exists(it) }
                ?: DocumentsContract.createDocument(
                    resolver,
                    DocumentsContract.buildDocumentUriUsingTree(tree, root),
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    FOLDER,
                )
                ?: return null
            val again = replacing?.let { documentUri(tree, it) }?.takeIf { exists(it) }
            val doc = again ?: run {
                val names = generateSequence(1) { it + 1 }.map { n -> if (n == 1) name else name.replace(KEPUB, " ($n)$KEPUB") }
                val reuse = names.take(20).map { documentUri(tree, "$FOLDER/$it") }.firstOrNull { exists(it) && size(it) == 0L }
                reuse ?: DocumentsContract.createDocument(
                    resolver,
                    folder,
                    "application/epub+zip",
                    names.first { !exists(documentUri(tree, "$FOLDER/$it")) },
                )
            } ?: return null
            // Written through to the Kobo before saying it's there: Android keeps what's
            // written to a USB drive in memory for a while, and unplugging then left an
            // empty file.
            val pfd = resolver.openFileDescriptor(doc, "wt") ?: return null
            pfd.use {
                java.io.FileOutputStream(it.fileDescriptor).let { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                    out.flush()
                    out.fd.sync()
                }
            }
            if (size(doc) != file.length()) {
                Log.w(TAG, "${file.name}: ${size(doc)} bytes on the Kobo, ${file.length()} sent")
                return null
            }
            "$FOLDER/" + (displayName(doc) ?: name)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't send ${file.name} to the Kobo", e)
            null
        }
    }

    /** The file's size as the Kobo's drive reports it; null if unknown. */
    private fun size(uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun exists(uri: Uri): Boolean = try {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } == true
    } catch (e: Exception) {
        false
    }

    private fun displayName(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** The books copied onto the Kobo that yolibro can open, most recently read first; null if it can't be read. */
    fun books(): List<KoboBook>? {
        val copy = File(appContext.cacheDir, "kobo/KoboReader.sqlite")
        copy.parentFile?.mkdirs()
        try {
            val input = open(KoboPaths.DATABASE) ?: return null
            input.use { i -> copy.outputStream().use { i.copyTo(it) } }
            val db = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY)
            return db.use { read(it) }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the Kobo's database", e)
            return null
        } finally {
            copy.delete()
        }
    }

    private fun read(db: SQLiteDatabase): List<KoboBook> {
        val out = ArrayList<KoboBook>()
        // ContentType 6: a book (the rest are its chapters). Columns vary with the firmware, so
        // they're looked up by name.
        db.rawQuery(
            "SELECT * FROM content WHERE ContentType = 6 AND ContentID LIKE ?",
            arrayOf(KoboPaths.ON_BOARD + "%"),
        ).use { c ->
            while (c.moveToNext()) {
                val mime = c.string("MimeType")
                if (!KoboPaths.isEpub(mime)) continue
                val path = KoboPaths.relative(c.string("ContentID") ?: continue) ?: continue
                out += KoboBook(
                    path = path,
                    title = c.string("Title")?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/').substringBefore('.'),
                    author = c.string("Attribution").orEmpty(),
                    kepub = mime == "application/x-kobo-epub+zip" || path.endsWith(".kepub.epub", ignoreCase = true),
                    percentRead = c.int("___PercentRead") ?: 0,
                    bookmark = c.string("ChapterIDBookmarked"),
                    chapterProgress = c.double("CurrentChapterProgress"),
                    lastRead = KoboPaths.time(c.string("DateLastRead")),
                    finished = c.int("ReadStatus") == 2,
                )
            }
        }
        return out.sortedWith(compareByDescending<KoboBook> { it.lastRead ?: 0L }.thenBy { it.title.lowercase() })
    }

    /** [path] inside the picked folder: on Android's storage provider, the folder's id plus the path. */
    private fun documentUri(tree: Uri, path: String): Uri {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val id = if (root.endsWith(":") || root.endsWith("/")) root + path else "$root/$path"
        return DocumentsContract.buildDocumentUriUsingTree(tree, id)
    }

    private fun Cursor.string(column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let { getString(it) }

    private fun Cursor.int(column: String): Int? =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let { getInt(it) }

    private fun Cursor.double(column: String): Double? =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let { getDouble(it) }

    companion object {
        private const val TAG = "KoboDevice"
        /** Where books sent from yolibro go on the Kobo. */
        const val FOLDER = "yolibro"
        const val KEPUB = ".kepub.epub"

        /** A file name for a book on the Kobo: "Author - Title.kepub.epub", without characters drives refuse. */
        fun fileName(title: String, authors: String): String {
            val base = listOf(authors.trim(), title.trim()).filter { it.isNotEmpty() }.joinToString(" - ")
            val clean = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").replace(Regex("\\s+"), " ").trim('.', ' ').take(100)
            return (clean.ifEmpty { "Book" }) + KEPUB
        }
    }
}
