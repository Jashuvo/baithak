package com.jubayed.baithak.core.audio

import com.jubayed.baithak.core.Text

/** On loudspeaker the owner's microphone hears the others too. What slips past [EchoRemover] is known by its words: the others were saying the same at that very moment. */
object Echo {
    /** Something said, from one moment to another, in milliseconds. */
    class Said(val from: Long, val to: Long, val text: String)

    /** Which of [mine] only repeat what [theirs] said at the same time. Someone who says a thing again after the other, to agree or to be sure, comes after them and is no echo. */
    fun of(mine: List<Said>, theirs: List<Said>): List<Int> = mine.indices.filter { i ->
        val m = mine[i]; val words = Text.words(m.text); if (words.isEmpty()) return@filter false
        val over = theirs.sumOf { maxOf(0L, minOf(m.to, it.to + SLACK) - maxOf(m.from, it.from - SLACK)) }; if (over < (m.to - m.from) * .6) return@filter false
        val near = theirs.filter { it.from < m.to + LATE && it.to > m.from - LATE }.flatMap { Text.words(it.text) }; if (near.isEmpty()) return@filter false
        // The longest run of words that both have in the same order.
        val row = IntArray(near.size + 1); for (w in words) { var corner = 0; for (j in near.indices) { val up = row[j + 1]; row[j + 1] = if (near[j] == w) corner + 1 else maxOf(up, row[j]); corner = up } }
        val same = row.last(); val short = words.size < 3
        // A single "yes" from both is two people agreeing.
        if (short) same == words.size && words.sumOf { it.length } >= 7 else same >= words.size * .6f
    }
    private const val LATE = 1_200L
    /** How far the edges of the same words may lie apart on the two sides. */
    private const val SLACK = 400L
}
