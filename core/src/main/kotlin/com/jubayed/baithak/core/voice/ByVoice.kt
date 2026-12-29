package com.jubayed.baithak.core.voice

import com.jubayed.baithak.core.speech.WordTimes
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Gives every word to the voice that was talking when it was said, and cuts a stretch of speech where the voice changes. */
class ByVoice(turns: List<Turn>) {
    class Piece(val from: Long, val to: Long, val voice: Int, val text: String, val starts: IntArray)

    private val turns = turns.sortedBy { it.from }
    val voices = turns.map { it.voice }.distinct().sorted()

    /** [starts] are the words' times counted from [from]; without them they are guessed. */
    fun cut(from: Long, to: Long, text: String, starts: IntArray): List<Piece> {
        val words = WordTimes.split(text); if (words.isEmpty()) return emptyList()
        val at = if (starts.size == words.size) starts else WordTimes.guess(text, (to - from).toInt())
        val near = turns.filter { it.from < to + 1_500 && it.to > from - 1_500 }
        if (near.isEmpty()) return listOf(Piece(from, to, voices.firstOrNull() ?: 0, text, at))
        if (near.all { it.voice == near[0].voice }) return listOf(Piece(from, to, near[0].voice, text, at))
        val voice = IntArray(words.size)
        for (i in words.indices) {
            val a = from + at[i]; val b = min(a + 600, max(a + 120, if (i + 1 < words.size) from + at[i + 1] else to))
            val score = HashMap<Int, Float>()
            for (t in near) { val over = min(b, t.to) - max(a, t.from); if (over > 0) score.merge(t.voice, over.toFloat(), Float::plus) }
            // Two at once: whoever has been talking goes on.
            if (i > 0) score[voice[i - 1]]?.let { score[voice[i - 1]] = it * 1.15f }
            voice[i] = score.maxByOrNull { it.value }?.key ?: near.minByOrNull { if (a < it.from) it.from - a else a - it.to }!!.voice
        }
        smooth(voice, words, at); whole(voice, words, at, (to - from).toInt())
        val out = ArrayList<Piece>(); var s = 0
        for (i in 1..words.size) if (i == words.size || voice[i] != voice[s]) {
            val a = if (s == 0) from else from + at[s]; val b = if (i == words.size) to else from + at[i]
            out += Piece(a, max(b, a + 1), voice[s], words.subList(s, i).joinToString(" "), IntArray(i - s) { at[s + it] - (a - from).toInt() }); s = i
        }
        return out
    }

    private fun smooth(v: IntArray, words: List<String>, at: IntArray) {
        // One or two words in the middle of someone else's sentence are a slip of the clock, unless they stand as a sentence of their own.
        var s = 0
        while (s < v.size) {
            var e = s; while (e < v.size && v[e] == v[s]) e++
            val alone = (s == 0 || ends(words[s - 1])) && ends(words[e - 1])
            if (s > 0 && e < v.size && v[s - 1] == v[e] && e - s <= 2 && at[e] - at[s] < 900 && !alone) for (i in s until e) v[i] = v[e]
            s = e
        }
        // A voice changes between sentences far more often than inside one: a change close to a full stop belongs there.
        var i = 1
        while (i < v.size) {
            if (v[i] != v[i - 1] && !ends(words[i - 1])) {
                val best = (max(1, i - 3)..min(v.size - 1, i + 3)).filter { k -> ends(words[k - 1]) && abs(at[k] - at[i]) < 1_000 && (min(k, i) until max(k, i)).all { v[it] == v[if (k < i) i - 1 else i] } }.minByOrNull { abs(it - i) }
                if (best != null && best < i) { for (k in best until i) v[k] = v[i] } else if (best != null) { val old = v[i - 1]; for (k in i until best) v[k] = old; i = best }
            }
            i++
        }
    }
    /**
     * A sentence is nearly always one person's. Inside one, a change of voice is believed only when both parts are long
     * enough to be heard as somebody: on a loudspeaker the clock of the voices slips, and short parts are that slip.
     */
    private fun whole(v: IntArray, words: List<String>, at: IntArray, length: Int) {
        var s = 0
        while (s < v.size) {
            var e = s + 1; while (e < v.size && !ends(words[e - 1]) && at[e] - at[e - 1] < PAUSE) e++
            while (true) {
                val runs = ArrayList<IntArray>(); var a = s; for (i in s + 1..e) if (i == e || v[i] != v[a]) { runs += intArrayOf(a, i); a = i }
                if (runs.size < 2) break
                fun ms(r: IntArray) = (if (r[1] < v.size) at[r[1]] else length) - at[r[0]]
                val i = runs.indices.minByOrNull { ms(runs[it]) }!!; val r = runs[i]; if (ms(r) >= PART && r[1] - r[0] >= 4) break
                val by = listOfNotNull(runs.getOrNull(i - 1), runs.getOrNull(i + 1)).maxByOrNull(::ms)!!; for (k in r[0] until r[1]) v[k] = v[by[0]]
            }
            s = e
        }
    }
    private fun ends(w: String) = w.trimEnd('"', '\'', ')', '”').lastOrNull()?.let { it in ".?!।" } ?: false

    private companion object { const val PAUSE = 1_300; const val PART = 1_800 }
}
