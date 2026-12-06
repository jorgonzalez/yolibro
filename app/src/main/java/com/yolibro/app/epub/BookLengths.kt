package com.yolibro.app.epub

/**
 * Length in characters of each numbered paragraph (title first) of every chapter, by
 * spine index; chapters not read in order are empty. Book progress is measured in
 * characters with it, so a long chapter weighs more than a short one, the same way
 * the read-aloud bar and its time left count.
 */
class BookLengths(val paragraphs: Array<IntArray>) {
    private val chapterTotals = paragraphs.map { it.sum() }

    /** Characters in the whole book. */
    val total: Int = chapterTotals.sum()

    /** Characters in the chapters before [chapter]. */
    fun before(chapter: Int): Int = chapterTotals.take(chapter.coerceAtLeast(0)).sum()

    /** Characters before [paragraph] (and [offset] into it) of [chapter]. */
    fun charsAt(chapter: Int, paragraph: Int, offset: Int = 0): Int {
        val lens = paragraphs.getOrNull(chapter) ?: return before(chapter)
        val p = paragraph.coerceAtLeast(0)
        val inside = if (p < lens.size) offset.coerceIn(0, lens[p]) else 0
        return before(chapter) + lens.take(p).sum() + inside
    }

    /** How far through the book that place is, 0..1. */
    fun fraction(chapter: Int, paragraph: Int, offset: Int = 0): Float =
        if (total <= 0) 0f else (charsAt(chapter, paragraph, offset).toFloat() / total).coerceIn(0f, 1f)
}
