package com.jubayed.baithak.core.brain

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Where one main subject of a long call ends and the next begins. People who talk about one thing use the same words,
 * so stretches that follow each other and share the words that are rare elsewhere belong together. A small language
 * model is good at naming a subject and poor at this: shown forty notes at once it sorts the first ten and forgets the
 * rest. Held against 27 meetings that people had divided into topics, this finds which stretches belong together with
 * an F1 of 0.53; cutting the call into equal lengths gives 0.39.
 */
internal object Subjects {
    /** How many main subjects a call of [n] small ones has: five in half an hour, nine in two hours. */
    fun many(n: Int) = (sqrt(n.toDouble()) * 1.5).roundToInt().coerceIn(4, 10)

    /** [said]: the words of each stretch that matter, in order. The answer: stretches that make one subject, each a range of them. */
    fun divide(said: List<List<String>>, most: Int = many(said.size)): List<IntRange> {
        val n = said.size; if (n <= most) return said.indices.map { it..it }
        val times = said.map { l -> l.groupingBy { it }.eachCount() }; val spread = HashMap<String, Int>().also { m -> times.forEach { t -> t.keys.forEach { m.merge(it, 1, Int::plus) } } }
        val weight = times.map { t -> val v = t.filterKeys { spread[it]!! <= maxOf(2.0, n * .6) }.mapValues { (w, k) -> (1 + ln(k.toDouble())) * ln(1.0 + n.toDouble() / spread[w]!!) }; val long = sqrt(v.values.sumOf { it.pow(2) }).takeIf { it > 0 } ?: 1.0; v.mapValues { it.value / long } }
        val like = Array(n) { i -> DoubleArray(n) { j -> val (a, b) = if (weight[i].size < weight[j].size) weight[i] to weight[j] else weight[j] to weight[i]; a.entries.sumOf { (w, x) -> x * (b[w] ?: 0.0) } } }
        var sum = 0.0; for (i in 0 until n) for (j in 0 until i) sum += like[i][j]; val usual = (sum / (n * (n - 1) / 2)).takeIf { it > 0 } ?: 1.0
        val out = said.indices.mapTo(ArrayList()) { it..it }
        // Alike or not, a stretch of a minute is no main subject, and one of an hour is several: what is short joins soon, two long ones hardly.
        val whole = said.sumOf { it.size }.coerceAtLeast(1).toDouble()
        val size = said.map { maxOf(1, it.size) / whole }
        fun near(a: IntRange, b: IntRange): Double { var s = 0.0; for (i in a) for (j in b) s += like[i][j] * size[i] * size[j]; val x = a.sumOf { size[it] }; val y = b.sumOf { size[it] }; return s / (x * y) / usual - 3 * x * y / (x + y) * most }
        fun join(i: Int) { out[i] = out[i].first..out[i + 1].last; out.removeAt(i + 1) }
        // First whatever is too short to stand alone goes to the neighbour that it is more like.
        while (out.size > most) { val i = out.indices.minByOrNull { k -> out[k].sumOf { size[it] } }!!; if (out[i].sumOf { size[it] } > .03) break; join(if (i == 0 || i < out.lastIndex && near(out[i], out[i + 1]) > near(out[i - 1], out[i])) i else i - 1) }
        while (out.size > most) join((0 until out.size - 1).maxByOrNull { near(out[it], out[it + 1]) }!!)
        return out
    }
}
