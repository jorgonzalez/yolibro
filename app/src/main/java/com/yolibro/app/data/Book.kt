package com.yolibro.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A book in the library. The EPUB itself is the app's own copy, `books/<fileName>` in
 * the app's files; its cover, if any, is `covers/<coverFileName>`.
 *
 * The reading position (chapter, paragraph, character) is saved by the reader;
 * [progress] (0..1) is derived from it for the library list.
 */
@Entity(tableName = "books", indices = [Index(value = ["sha256"], unique = true)])
data class Book(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Authors joined with ", " (as shown). */
    val authors: String,
    val language: String?,
    val fileName: String,
    val coverFileName: String?,
    /** Of the whole file: the same book imported twice is found and not added again. */
    val sha256: String,
    /** Chapters read in order (the spine's linear items). */
    val chapterCount: Int,
    val addedAt: Long,
    val lastOpenedAt: Long? = null,
    /** Where reading stopped: spine index, paragraph in that chapter, character in that paragraph. */
    val chapterIndex: Int = 0,
    val paragraph: Int = 0,
    val charOffset: Int = 0,
    val progress: Float = 0f,
    /** The one bookmark: chapter and the paragraph at the top of the bookmarked page; null when none. */
    val bookmarkChapter: Int? = null,
    val bookmarkParagraph: Int? = null,
    /** The same file on the user's Kobo, from its top folder, when linked to it; null otherwise. */
    val koboPath: String? = null,
    /** When the place last moved (epoch ms): reading here, or taken from the Kobo; null if never. */
    val positionAt: Long? = null,
)
