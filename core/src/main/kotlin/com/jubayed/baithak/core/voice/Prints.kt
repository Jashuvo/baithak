package com.jubayed.baithak.core.voice

import kotlin.math.sqrt

/** What a voice sounds like, as a row of numbers that can be held against another. It is made for one call, used to sort that call, and never kept. */
interface VoicePrint : AutoCloseable { fun of(samples: FloatArray): FloatArray? }

/**
 * Sorts the turns of a call by voice. The network of [Talkers] knows well when one voice stops and the next begins, but
 * now and then takes two people for one, or one for two. Here every turn's voice print is held against all the
 * others, and turns that sound alike are put together; what the network thought counts as a hint.
 */
object Voices {
    private const val RATE = 16
    /** Turns shorter than this say too little about a voice to found a group. */
    private const val LONG = 1_500L
    /** How alike two groups must be to be one person: average likeness, the hint included. */
    internal var ALIKE = .6f
    internal var HINT = .2f

    /** [found] with their voices numbered from 0 in the order they are first heard. A voice heard for less than [least] ms in all is taken for a slip, and its turns go to the nearest other. [spoken] is where words were heard: now and then the network passes over someone's speech, and what it left out is sorted with the rest. [most]: how many people there were, where someone who was there has said so. */
    fun sort(found: List<Turn>, spoken: List<Pair<Long, Long>>, print: VoicePrint, least: Long, read: (Long, Long) -> FloatArray, most: Int = Int.MAX_VALUE, step: (Float) -> Boolean = { true }): List<Turn>? {
        val turns = found + missed(found, spoken); val all = close(turns); if (all.isEmpty()) return all
        val prints = arrayOfNulls<FloatArray>(all.size)
        for ((i, t) in all.withIndex()) {
            if (!step(i / all.size.toFloat())) return null
            val alone = alone(t, turns); if (alone.sumOf { it.second - it.first } < 300) continue
            val parts = ArrayList<FloatArray>(); var n = 0
            for ((a, b) in alone) { if (n >= 12_000 * RATE) break; val x = read(a * RATE, minOf(b, a + 12_000 - n / RATE) * RATE); parts += x; n += x.size }
            val x = FloatArray(n); var at = 0; for (p in parts) { p.copyInto(x, at); at += p.size }
            prints[i] = print.of(x)?.also(::unit)
        }
        val label = group(all, prints, least, most); val order = HashMap<Int, Int>()
        return all.mapIndexed { i, t -> t.copy(voice = order.getOrPut(label[i]) { order.size }) }
    }

    /** Where someone was heard and the network saw nobody. */
    internal fun missed(found: List<Turn>, spoken: List<Pair<Long, Long>>): List<Turn> {
        val busy = found.sortedBy { it.from }; val out = ArrayList<Turn>()
        for ((a, b) in spoken.sortedBy { it.first }) {
            var at = a
            fun gap(to: Long) { var x = at; while (to - x >= 600) { val y = if (to - x > 9_000) x + 6_000 else to; out += Turn(x, y, NOBODY); x = y } }
            for (t in busy) { if (t.to <= at) continue; if (t.from >= b) break; if (t.from > at) gap(t.from); at = maxOf(at, t.to) }
            if (at < b) gap(b)
        }
        return out
    }

    /** A voice's turns with short breaths between them closed, but in pieces of a few seconds: a longer one might hide two people that the network took for one. */
    internal fun close(turns: List<Turn>): List<Turn> {
        val out = ArrayList<Turn>()
        for ((v, own) in turns.groupBy { it.voice }) { if (v == NOBODY) { out += own; continue }; var cur: Turn? = null; for (t in own.sortedBy { it.from }) { val c = cur; cur = if (c != null && t.from - c.to < 400 && t.to - c.from <= PIECE) c.copy(to = maxOf(c.to, t.to)) else { c?.let(out::add); t } }; cur?.let(out::add) }
        return out.sortedWith(compareBy({ it.from }, { it.voice }))
    }

    /** Where in [t] nobody else is talking and the voice itself is. */
    private fun alone(t: Turn, turns: List<Turn>): List<Pair<Long, Long>> {
        val near = turns.filter { it.from < t.to && it.to > t.from }; val cuts = sortedSetOf(t.from, t.to); near.forEach { cuts += it.from.coerceIn(t.from, t.to); cuts += it.to.coerceIn(t.from, t.to) }
        return cuts.zipWithNext().filter { (a, b) -> near.count { it.from <= a && it.to >= b } == 1 && near.any { it.voice == t.voice && it.from <= a && it.to >= b } }
    }

    private fun unit(x: FloatArray) { var s = 0f; for (v in x) s += v * v; val k = 1 / sqrt(s + 1e-9f); for (i in x.indices) x[i] *= k }
    private fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }

    /** A group's number for every turn. Joins the two most alike groups of long turns until none are alike enough; then each short turn goes to the nearest. */
    internal fun group(turns: List<Turn>, prints: Array<FloatArray?>, least: Long = 0, most: Int = Int.MAX_VALUE): IntArray {
        val long = turns.indices.filter { prints[it] != null && turns[it].ms >= LONG }
        // Nobody spoke at length: the network's word is all there is.
        if (long.isEmpty()) return IntArray(turns.size) { turns[it].voice }
        // A very long call has more turns than can be compared pair by pair: the longest found the groups, the rest join them.
        val seed = if (long.size <= MOST) long else long.sortedByDescending { turns[it].ms }.take(MOST).sorted()
        val n = seed.size; val w = FloatArray(n) { minOf(turns[seed[it]].ms, 10_000L) / 1000f }
        val sum = Array(n) { a -> FloatArray(n) { b -> w[a] * w[b] * (dot(prints[seed[a]]!!, prints[seed[b]]!!) + if (turns[seed[a]].voice == turns[seed[b]].voice && turns[seed[a]].voice != NOBODY) HINT else 0f) } }
        val mass = w.copyOf(); val live = (0 until n).toMutableList(); val of = Array(n) { mutableListOf(it) }
        fun join(from: Float): Boolean {
            var best = from; var x = -1; var y = -1
            for (i in live.indices) for (j in i + 1 until live.size) { val a = live[i]; val b = live[j]; val s = sum[a][b] / (mass[a] * mass[b]); if (s >= best) { best = s; x = a; y = b } }
            if (x < 0) return false
            for (k in live) { sum[x][k] += sum[y][k] }; for (k in live) sum[k][x] = sum[x][k]
            mass[x] += mass[y]; of[x] += of[y]; live.remove(y); return true
        }
        while (live.size > 1 && join(ALIKE)) Unit
        // A handful of words is no person of their own, unless nobody said more.
        val told = live.associateWith { g -> of[g].sumOf { turns[seed[it]].ms } }; if (told.values.max() >= least) live.removeAll { told.getValue(it) < least }
        // More voices than people: the two most alike are one person, sounding different at times.
        while (live.size > maxOf(1, most) && join(Float.NEGATIVE_INFINITY)) Unit
        val dim = prints[seed[0]]!!.size
        val centre = live.map { g -> FloatArray(dim).also { c -> for (m in of[g]) { val p = prints[seed[m]]!!; for (d in c.indices) c[d] += p[d] * w[m] }; unit(c) } }
        val label = IntArray(turns.size) { -1 }; live.forEachIndexed { g, a -> for (m in of[a]) label[seed[m]] = g }
        val sure = turns.indices.filter { label[it] >= 0 }
        for (i in turns.indices) if (label[i] < 0) {
            val t = turns[i]; val s = FloatArray(live.size); prints[i]?.let { p -> for (g in s.indices) s[g] = dot(centre[g], p) }
            // Which group the network's own voice mostly went to, near turns before far ones.
            val share = FloatArray(live.size); if (t.voice != NOBODY) for (j in sure) if (turns[j].voice == t.voice) share[label[j]] += turns[j].ms / 1000f / (1 + kotlin.math.abs(turns[j].from - t.from) / 60_000f)
            val total = share.sum(); if (total > 0) for (g in s.indices) s[g] += .5f * share[g] / total
            // Nothing to go by: whoever talks just before or after.
            if (prints[i] == null && total == 0f) sure.minByOrNull { minOf(kotlin.math.abs(turns[it].to - t.from), kotlin.math.abs(turns[it].from - t.to)) }?.let { s[label[it]] = 1f }
            label[i] = s.indices.maxByOrNull { s[it] }!!
        }
        return label
    }
    private const val PIECE = 8_000L
    private const val MOST = 700
    /** Speech that the network gave to nobody. */
    internal const val NOBODY = -1
}
