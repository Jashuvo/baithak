package com.jubayed.baithak.core.speech

/** When each word of a text was said. The model times its own pieces of words; corrections change the words, and the times follow. */
object WordTimes {
    /** [tokens] are pieces of words, a new word beginning with a space or a "▁". Starts in milliseconds, one for each word of [text], or none if the model gave no times. */
    fun of(text: String, tokens: Array<String>, seconds: FloatArray, length: Int): IntArray {
        if (seconds.isEmpty() || seconds.size != tokens.size || text.isBlank()) return IntArray(0)
        val words = ArrayList<String>(); val at = ArrayList<Int>()
        for ((i, t) in tokens.withIndex()) {
            val fresh = t.startsWith(' ') || t.startsWith('▁'); val piece = t.trimStart(' ', '▁')
            if (fresh || words.isEmpty()) { if (piece.isEmpty() && !fresh) continue; words += piece; at += (seconds[i] * 1000).toInt() } else words[words.lastIndex] = words.last() + piece
        }
        return fit(words, at.toIntArray(), text, length)
    }

    /** The times of [from]'s words carried over to the words of [to]: the same words keep theirs, changed ones share the room between. */
    fun fit(from: List<String>, starts: IntArray, to: String, length: Int): IntArray {
        val b = split(to); if (starts.isEmpty() || b.isEmpty()) return IntArray(0)
        if (from.size == b.size) return IntArray(b.size) { starts[it] }
        fun bare(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
        val x = from.map(::bare); val y = b.map(::bare); val n = x.size; val m = y.size
        val l = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) l[i][j] = if (x[i] == y[j]) l[i + 1][j + 1] + 1 else maxOf(l[i + 1][j], l[i][j + 1])
        val out = IntArray(m) { -1 }; var i = 0; var j = 0
        while (i < n && j < m) if (x[i] == y[j]) out[j++] = starts[i++] else if (l[i + 1][j] >= l[i][j + 1]) i++ else j++
        // A changed word stands between two known ones.
        var k = 0
        while (k < m) {
            if (out[k] >= 0) { k++; continue }
            var e = k; while (e < m && out[e] < 0) e++
            val a = if (k > 0) out[k - 1] else starts[0]; val z = if (e < m) out[e] else maxOf(length, a)
            for (q in k until e) out[q] = a + ((z - a).toLong() * (q - k + 1) / (e - k + 1)).toInt()
            k = e
        }
        return out
    }

    fun split(text: String): List<String> = text.trim().split(SPACE).filter { it.isNotEmpty() }
    private val SPACE = Regex("\\s+")

    /** Times for a model that gives none: spread over the stretch by the length of the words. */
    fun guess(text: String, length: Int): IntArray {
        val w = split(text); val all = w.sumOf { it.length + 1 }.coerceAtLeast(1); var at = 0
        return IntArray(w.size) { i -> (at.toLong() * length / all).toInt().also { at += w[i].length + 1 } }
    }

    fun write(starts: IntArray): String = starts.joinToString(",") { (it / 10).toString() }
    fun read(s: String?): IntArray = if (s.isNullOrEmpty()) IntArray(0) else s.split(',').let { p -> IntArray(p.size) { (p[it].toIntOrNull() ?: 0) * 10 } }
}
