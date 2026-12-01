package com.yolibro.app.data

import com.yolibro.app.epub.EpubException
import com.yolibro.app.epub.EpubReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

/** Adding and removing books: the files ([BookFiles]) and their rows ([BookDao]) together. */
class Library(private val dao: BookDao, private val files: BookFiles) {

    val books = dao.all()

    sealed interface AddResult {
        data class Added(val book: Book) : AddResult
        data class AlreadyThere(val book: Book) : AddResult

        /** An earlier copy now uses the new file (place, bookmark and history kept). */
        data class Replaced(val book: Book) : AddResult
        data class Failed(val name: String, val message: String) : AddResult
    }

    /**
     * Adds one book from [open] (called once); [name] is the file's name, for messages.
     * [koboPath]: it comes from the Kobo, and stays linked to that file (also when it was
     * already in the library).
     */
    suspend fun add(
        name: String?,
        open: () -> InputStream?,
        now: Long = System.currentTimeMillis(),
        koboPath: String? = null,
    ): AddResult =
        withContext(Dispatchers.IO) {
            val label = name ?: "File"
            val copied = try {
                val input = open() ?: return@withContext AddResult.Failed(label, "It can't be opened.")
                input.use { files.copyIn(it, name) }
            } catch (e: EpubException) {
                return@withContext AddResult.Failed(label, e.message ?: "It isn't a readable EPUB book.")
            } catch (e: IOException) {
                return@withContext AddResult.Failed(label, "It couldn't be read (${e.message}).")
            } catch (e: SecurityException) {
                return@withContext AddResult.Failed(label, "yolibro wasn't allowed to read it.")
            }
            dao.bySha256(copied.sha256)?.let { existing ->
                files.remove(copied.fileName, copied.coverFileName)
                if (koboPath != null && existing.koboPath != koboPath) dao.linkKobo(existing.id, koboPath)
                return@withContext AddResult.AlreadyThere(existing.copy(koboPath = koboPath ?: existing.koboPath))
            }
            val book = Book(
                title = copied.title,
                authors = copied.authors,
                language = copied.language,
                fileName = copied.fileName,
                coverFileName = copied.coverFileName,
                sha256 = copied.sha256,
                chapterCount = copied.chapterCount,
                addedAt = now,
                koboPath = koboPath,
            )
            AddResult.Added(book.copy(id = dao.insert(book)))
        }

    /**
     * Makes [old] use the file from [open] (the Kobo's copy at [koboPath]) and links it:
     * the place and bookmark move to the same chapter in the new file (chapters are
     * matched by their file inside the book), the rest of [old] stays. If the new file is
     * already in the library as another book (added before as a second copy), that one
     * is removed: the two become one.
     */
    suspend fun replaceFile(old: Book, name: String?, open: () -> InputStream?, koboPath: String): AddResult =
        withContext(Dispatchers.IO) {
            val label = name ?: "File"
            val copied = try {
                val input = open() ?: return@withContext AddResult.Failed(label, "It can't be opened.")
                input.use { files.copyIn(it, name) }
            } catch (e: EpubException) {
                return@withContext AddResult.Failed(label, e.message ?: "It isn't a readable EPUB book.")
            } catch (e: IOException) {
                return@withContext AddResult.Failed(label, "It couldn't be read (${e.message}).")
            } catch (e: SecurityException) {
                return@withContext AddResult.Failed(label, "yolibro wasn't allowed to read it.")
            }
            val same = dao.bySha256(copied.sha256)
            if (same?.id == old.id) {
                files.remove(copied.fileName, copied.coverFileName)
                dao.linkKobo(old.id, koboPath)
                return@withContext AddResult.AlreadyThere(old.copy(koboPath = koboPath))
            }
            val lastChapter = (copied.chapterCount - 1).coerceAtLeast(0)
            val chapters: Pair<List<Pair<String, String?>>, List<Pair<String, String?>>>? = try {
                val before = EpubReader(files.bookFile(old)).use { r -> r.book.chapters.map { it.path to it.startId } }
                val after = EpubReader(files.bookFile(old.copy(fileName = copied.fileName))).use { r ->
                    r.book.chapters.map { it.path to it.startId }
                }
                before to after
            } catch (e: Exception) {
                null
            }
            fun chapter(i: Int): Int = chapters?.let { (before, after) -> sameChapter(before, after, i) } ?: i.coerceIn(0, lastChapter)
            // The second copy added before: its row goes, so the file can be this book's.
            same?.let {
                dao.delete(it.id)
                files.remove(it.fileName, it.coverFileName)
            }
            val updated = old.copy(
                fileName = copied.fileName,
                coverFileName = copied.coverFileName,
                sha256 = copied.sha256,
                chapterCount = copied.chapterCount,
                koboPath = koboPath,
                chapterIndex = chapter(old.chapterIndex),
                bookmarkChapter = old.bookmarkChapter?.let { chapter(it) },
            )
            dao.update(updated)
            files.remove(old.fileName, old.coverFileName)
            AddResult.Replaced(updated)
        }

    suspend fun remove(book: Book) = withContext(Dispatchers.IO) {
        dao.delete(book.id)
        files.remove(book.fileName, book.coverFileName)
    }

    companion object {
        /**
         * Chapter [index] of a book's old file, in its new file (another copy of the same
         * book): the chapter with the same file and start inside the book, else the same
         * file, else the same position (within the new file's chapters).
         */
        fun sameChapter(before: List<Pair<String, String?>>, after: List<Pair<String, String?>>, index: Int): Int {
            if (after.isEmpty()) return 0
            val was = before.getOrNull(index) ?: return index.coerceIn(0, after.lastIndex)
            after.indexOf(was).takeIf { it >= 0 }?.let { return it }
            after.indexOfFirst { it.first == was.first }.takeIf { it >= 0 }?.let { return it }
            return index.coerceIn(0, after.lastIndex)
        }

        /** One line saying what happened to the files picked together. */
        fun summary(results: List<AddResult>): String {
            if (results.size == 1) {
                return when (val r = results.single()) {
                    is AddResult.Added -> "Added “${r.book.title}”"
                    is AddResult.AlreadyThere -> "“${r.book.title}” is already in the library"
                    is AddResult.Replaced -> "“${r.book.title}” now uses the Kobo's copy; your place is kept"
                    is AddResult.Failed -> "Couldn't add ${r.name}: ${r.message}"
                }
            }
            val added = results.count { it is AddResult.Added }
            val there = results.count { it is AddResult.AlreadyThere }
            val replaced = results.count { it is AddResult.Replaced }
            val failed = results.filterIsInstance<AddResult.Failed>()
            return listOfNotNull(
                added.takeIf { it > 0 }?.let { if (it == 1) "1 book added" else "$it books added" },
                there.takeIf { it > 0 }?.let { "$it already in the library" },
                replaced.takeIf { it > 0 }?.let { if (it == 1) "1 copy replaced by the Kobo's" else "$it copies replaced by the Kobo's" },
                failed.takeIf { it.isNotEmpty() }?.let { f -> "couldn't add " + f.joinToString(", ") { it.name } },
            ).joinToString("; ").replaceFirstChar { it.uppercase() }
        }
    }
}
