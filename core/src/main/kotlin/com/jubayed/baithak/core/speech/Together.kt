package com.jubayed.baithak.core.speech

/**
 * Stretches of speech by one side that follow each other closely are written down in one go. A model that hears half a minute
 * at once understands more than one that gets every sentence alone: with a phone on a table it got one word in six right that it had wrong
 * before, and it takes no longer. What it wrote is then given back to the stretches by the time of every word.
 */
object Together {
    /** The longest that is given to the model at once, how much is enough to begin while the call still goes on, and the pause that keeps two stretches apart, all in ms. */
    const val LONG = 28_000L; const val ENOUGH = 20_000L; const val GAP = 2_500L

    /** How many of the stretches, given as from and to in the order they were said, go together with the first, and whether no later one could join them. */
    fun first(all: List<Pair<Long, Long>>): Pair<Int, Boolean> {
        if (all.isEmpty()) return 0 to false; var n = 1
        while (n < all.size && all[n].second - all[0].first <= LONG && all[n].first - all[n - 1].second < GAP) n++
        return n to (n < all.size || all[n - 1].second - all[0].first >= ENOUGH)
    }

    /**
     * What each of [spans] gets of [text]: its words, and when each began, counted from the start of its stretch. [starts] and [spans] count from
     * the start of the first one. A sentence that runs over a pause by a word stays whole.
     */
    fun share(text: String, starts: IntArray, spans: List<Pair<Int, Int>>): List<Pair<String, IntArray>> {
        val words = WordTimes.split(text); if (spans.size == 1) return listOf(text to starts)
        val at = if (starts.size == words.size) starts else WordTimes.guess(text, spans.last().second)
        val of = IntArray(words.size); var low = 0
        for (i in words.indices) {
            val t = at[i]
            low = (low until spans.size).minByOrNull { k -> maxOf(spans[k].first - t, t - spans[k].second, 0) }!!
            of[i] = low
        }
        fun ends(i: Int) = words[i].last() in ".?!"
        for (i in words.indices) {
            // The last word of a sentence, alone beyond the pause, goes back to the others; its first word, alone before the pause, goes on to them.
            if (i > 0 && of[i] > of[i - 1] && ends(i) && !ends(i - 1)) of[i] = of[i - 1]
            if (i > 0 && i + 1 < words.size && of[i] < of[i + 1] && ends(i - 1) && !ends(i) && of[i] == of[i - 1]) of[i] = of[i + 1]
        }
        return spans.indices.map { k -> val mine = words.indices.filter { of[it] == k }; mine.joinToString(" ") { words[it] } to IntArray(mine.size) { (at[mine[it]] - spans[k].first).coerceAtLeast(0) } }
    }
}
