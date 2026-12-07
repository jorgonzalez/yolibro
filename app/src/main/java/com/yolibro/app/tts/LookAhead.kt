package com.yolibro.app.tts

/**
 * How far ahead of the piece being heard the speech engine should work.
 *
 * Counting pieces alone wasn't enough: a piece never spans two paragraphs, so in
 * dialogue or word lists ("Ja," sagte er.) two pieces ahead could be only a couple of
 * seconds of speech. The engine then fell behind, the track ran dry just before a
 * paragraph, and its first word was sometimes clipped. So it works at least
 * [minPieces] ahead, and further until [minChars] characters after the current piece
 * are on their way.
 */
internal object LookAhead {

    /**
     * The number of pieces (from the start of [lengths]) that should have been asked
     * for while piece [current] is heard (-1: none yet). [lengths] are the pieces'
     * text lengths.
     */
    fun wanted(lengths: List<Int>, current: Int, minPieces: Int, minChars: Int): Int {
        val heard = current.coerceAtLeast(0)
        var end = (heard + minPieces + 1).coerceAtMost(lengths.size)
        var ahead = 0
        for (k in heard + 1 until end) ahead += lengths[k]
        while (end < lengths.size && ahead < minChars) ahead += lengths[end++]
        return end
    }
}
