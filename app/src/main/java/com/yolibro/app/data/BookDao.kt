package com.yolibro.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    /** Most recently read first, then most recently added. */
    @Query("SELECT * FROM books ORDER BY COALESCE(lastOpenedAt, 0) DESC, addedAt DESC")
    fun all(): Flow<List<Book>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun byId(id: Long): Book?

    @Query("SELECT * FROM books WHERE sha256 = :sha256")
    suspend fun bySha256(sha256: String): Book?

    @Query("UPDATE books SET lastOpenedAt = :at WHERE id = :id")
    suspend fun markOpened(id: Long, at: Long)

    @Query(
        "UPDATE books SET chapterIndex = :chapter, paragraph = :paragraph, charOffset = :charOffset, " +
            "progress = :progress WHERE id = :id",
    )
    suspend fun savePosition(id: Long, chapter: Int, paragraph: Int, charOffset: Int, progress: Float)

    /** Sets the book's only bookmark (nulls remove it). */
    @Query("UPDATE books SET bookmarkChapter = :chapter, bookmarkParagraph = :paragraph WHERE id = :id")
    suspend fun setBookmark(id: Long, chapter: Int?, paragraph: Int?)

    /** Links the book to its file on the Kobo ([path] from the Kobo's top folder), or unlinks it (null). */
    @Query("UPDATE books SET koboPath = :path WHERE id = :id")
    suspend fun linkKobo(id: Long, path: String?)

    @Insert
    suspend fun insert(book: Book): Long

    @Update
    suspend fun update(book: Book)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: Long)
}
