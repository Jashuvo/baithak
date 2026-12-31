package com.jubayed.baithak.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WayTest {
    private fun way(vararg s: Pair<String, Long>) = Way(s.map { Way.Step(it.first, it.second) })

    /** Runs through steps that take [real] ms each and looks at it every two seconds. */
    private fun run(w: Way, real: List<Pair<String, Long>>, from: Float = 0f, look: (Long, Float, Long) -> Unit): Long {
        val all = real.sumOf { it.second }; var t = 0L
        for ((i, s) in real.withIndex()) { val start = t; while (t - start < s.second) { val x = (t - start) / s.second.toFloat(); w.go(s.first, if (i == 0) from + (1 - from) * x else x, t); look(t, w.far(t), all - t); t += 2_000 }; w.go(s.first, 1f, t) }
        return t
    }

    @Test fun stepsThatTakeWhatWasGuessed() {
        val w = way("words" to 60_000L, "notes" to 180_000L); assertEquals(listOf(25, 75), w.parts); var last = 0f
        run(w, listOf("words" to 60_000L, "notes" to 180_000L)) { t, f, left -> assertTrue(f >= last); last = f; assertEquals(t / 240_000f, f, .03f, "at $t"); assertTrue(abs(w.left(t) - left) < 12_000, "at $t: ${w.left(t)} for $left") }
        assertTrue(last > .97f)
    }

    /** Twice as slow as was thought: soon it says so, and it never goes back. */
    @Test fun slower() {
        val w = way("words" to 30_000L, "notes" to 60_000L); var last = 0f; var min = 0
        run(w, listOf("words" to 60_000L, "notes" to 120_000L)) { t, f, left -> assertTrue(f >= last, "back at $t"); last = f; if (t in 30_000..170_000) assertTrue(w.left(t) in left / 2..left * 3 / 2 + 5_000, "at $t: ${w.left(t)} for $left"); val m = w.minutes(t); assertTrue(m <= maxOf(min, 3)); min = m }
        assertEquals(1, min)
    }

    /** Most of the words were written down while the call went on. */
    @Test fun takenUpInTheMiddle() { val w = way("words" to 20_000L, "notes" to 80_000L); run(w, listOf("words" to 20_000L, "notes" to 80_000L), from = .9f) { t, f, _ -> assertEquals(t / 100_000f, f, .05f, "at $t") } }

    /** While the model only reads, nothing is reported: the clock carries it on, but not far. */
    @Test fun creeps() {
        val w = way("notes" to 100_000L); w.go("notes", 0f, 0); assertEquals(.05f, w.far(5_000), .005f); assertEquals(.08f, w.far(60_000), .001f); w.go("notes", .5f, 62_000); assertTrue(w.far(62_000) in .5f.. .51f); w.go("notes", .2f, 63_000); assertTrue(w.far(63_000) >= .5f)
        assertEquals("notes", w.name); assertTrue(w.leadsTo("notes")); assertTrue(!w.leadsTo("words"))
    }

    @Test fun growing() { var last = -1f; for (n in 0..30_000 step 100) { val g = Way.grown(n, 3_000); assertTrue(g > last || g > .999f); assertTrue(g <= 1f); last = g }; assertEquals(.5f, Way.grown(1_500, 3_000), .001f); assertTrue(Way.grown(3_000, 3_000) in .88f.. .93f) }

    /** The warmer the phone, the longer the rests; far too warm, nothing goes on until it is clearly cooler. */
    @Test fun ease() {
        fun e(warm: Int, stress: Int = 0, near: Float? = null, looked: Boolean = true, halted: Boolean = false) = Ease.of(warm, stress, near, looked, halted)
        for (looked in listOf(true, false)) { val l = (300..429 step 3).map { e(it, looked = looked).rest }; assertEquals(l.sorted(), l); assertTrue(l.first() < 16 && l.last() > 32) }
        assertTrue(e(320).rest > e(320, looked = false).rest); assertTrue(e(320).piece < 12 && e(320, looked = false).piece > 30); assertTrue(!e(320).slow && e(410).slow)
        assertTrue(e(430).waits && e(400, halted = true).waits && !e(390, halted = true).waits && !e(400).waits); assertTrue(e(0, 3).waits && e(300, near = 1.02f).waits && !e(0, 1).waits); assertTrue(e(300, 2).rest > e(300, 1).rest && e(300, 1).rest > e(300).rest); assertTrue(e(300, near = .96f).rest > e(300, near = .5f).rest)
    }
}
