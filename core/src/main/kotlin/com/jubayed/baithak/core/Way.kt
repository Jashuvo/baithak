package com.jubayed.baithak.core

import kotlin.math.exp

/**
 * How far some work is that takes several steps one after the other, and how long it still takes. What a step will take is guessed
 * before it begins, from what this phone needed for the like. Once it is on its way, its own pace counts more and more. The share
 * never goes back, so a line on the screen can be believed, and between two reports it creeps on by the clock, but never far.
 *
 * [Step.takes] and every time that is given are in ms, on a clock that stands while the work rests.
 */
class Way(private val steps: List<Step>) {
    class Step(val name: String, val takes: Long)

    private val whole = steps.sumOf { maxOf(1L, it.takes) }.coerceAtLeast(1)
    /** The parts of the whole that the steps are, in percent, 100 in all. */
    val parts: List<Int> = steps.map { (maxOf(1L, it.takes) * 100 / whole).toInt().coerceAtLeast(1) }.let { l -> if (l.isEmpty()) l else { val most = l.indexOf(l.max()); l.mapIndexed { i, n -> if (i == most) n + 100 - l.sum() else n } } }
    private var at = -1; private var since = 0L; private var first = 0f; private var share = 0f; private var told = 0L
    /** How much longer the steps so far took than was guessed. */
    private var slower = 1.0; private var shown = 0f; private var said = 0
    val name: String? get() = steps.getOrNull(at)?.name

    /** Whether [name] is still to come or under way. */
    fun leadsTo(name: String) = steps.withIndex().any { (i, s) -> i >= at && s.name == name }

    /** The step [name] is [share] done, 0 to 1. A step that is taken up in its middle counts from there. */
    fun go(name: String, share: Float, now: Long) {
        val s = share.coerceIn(0f, 1f); val i = steps.withIndex().firstOrNull { (i, x) -> i >= maxOf(at, 0) && x.name == name }?.index ?: return
        if (i != at) {
            if (at >= 0) { val took = now - since; val guess = steps[at].takes * (1.0 - first); if (guess > 3_000 && took > 500) slower = (slower + (took / guess).coerceIn(.3, 4.0)) / 2 }
            at = i; since = now; first = s; this.share = s; told = now
        } else if (s > this.share) { this.share = s; told = now }
    }

    /** How long the whole step takes, from the guess and from its own pace. */
    private fun takes(): Double {
        val guess = steps[at].takes * slower; val done = share - first; if (done < .04f || told <= since) return guess.coerceAtLeast(1.0)
        val seen = (told - since) / done.toDouble(); val w = ((done - .04f) * 3.0).coerceIn(.0, 1.0); return (seen * w + guess * (1 - w)).coerceAtLeast(1.0)
    }
    /** How far the step is, reports and clock together. */
    private fun inside(now: Long): Double { val s = share + ((now - told).coerceAtLeast(0) / takes()).coerceAtMost(CREEP); return ((s - first) / (1.0 - first).coerceAtLeast(.001)).coerceIn(.0, if (share >= 1f) 1.0 else .99) }

    /** The share of the whole that is done, 0 to 1. */
    fun far(now: Long): Float {
        if (at < 0) return 0f; val before = steps.take(at).sumOf { maxOf(1L, it.takes) }; val f = ((before + inside(now) * maxOf(1L, steps[at].takes)) / whole).toFloat()
        shown = maxOf(shown, f.coerceIn(0f, 1f)); return shown
    }
    /** How many ms are left, as far as that can be told. */
    fun left(now: Long): Long = if (at < 0) (whole * slower).toLong() else ((1 - inside(now)) * (1 - first) * takes() + steps.drop(at + 1).sumOf { it.takes } * slower).toLong()
    /** The same in whole minutes, as one says it: it goes up only when it is clearly more than was said. */
    fun minutes(now: Long): Int { val l = left(now); val n = ((l + 59_999) / 60_000).toInt(); if (said == 0 || n < said || l > said * 60_000L + 30_000) said = n; return said }

    companion object {
        private const val CREEP = .08
        /** How far something is of which [there] is written and [likely] is to be expected. It may become more than that, so the end is never reached. */
        fun grown(there: Int, likely: Int): Float { val x = there / likely.coerceAtLeast(1).toFloat(); return if (x < .75f) x else 1f - .25f * exp(-(x - .75f) / .25f) }
    }
}
