package com.yolibro.app.data

import com.yolibro.app.epub.EpubException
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

    suspend fun remove(book: Book) = withContext(Dispatchers.IO) {
        dao.delete(book.id)
        files.remove(book.fileName, book.coverFileName)
    }

    companion object {
        /** One line saying what happened to the files picked together. */
        fun summary(results: List<AddResult>): String {
            if (results.size == 1) {
                return when (val r = results.single()) {
                    is AddResult.Added -> "Added “${r.book.title}”"
                    is AddResult.AlreadyThere -> "“${r.book.title}” is already in the library"
                    is AddResult.Failed -> "Couldn't add ${r.name}: ${r.message}"
                }
            }
            val added = results.count { it is AddResult.Added }
            val there = results.count { it is AddResult.AlreadyThere }
            val failed = results.filterIsInstance<AddResult.Failed>()
            return listOfNotNull(
                added.takeIf { it > 0 }?.let { if (it == 1) "1 book added" else "$it books added" },
                there.takeIf { it > 0 }?.let { "$it already in the library" },
                failed.takeIf { it.isNotEmpty() }?.let { f -> "couldn't add " + f.joinToString(", ") { it.name } },
            ).joinToString("; ").replaceFirstChar { it.uppercase() }
        }
    }
}
