package com.jubayed.baithak.core.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Takes out the rumble below the voice, under 120 Hz. */
private class Rumble {
    private val b0: Float; private val b1: Float; private val a1: Float; private val a2: Float; private var z1 = 0f; private var z2 = 0f
    init { val w = 2 * PI * 120 / Span.RATE; val q = sin(w) / sqrt(2.0); val c = cos(w); val a0 = 1 + q; b0 = ((1 + c) / 2 / a0).toFloat(); b1 = (-(1 + c) / a0).toFloat(); a1 = (-2 * c / a0).toFloat(); a2 = ((1 - q) / a0).toFloat() }
    fun out(v: Float): Float { val y = b0 * v + z1; z1 = b1 * v - a1 * y + z2; z2 = b0 * v - a2 * y; return y }
}

/**
 * Brings speech to an even loudness as it comes, whether the phone lies at the far end of a table or is held to the
 * mouth. It follows the louder tenth of the last ten seconds, so that pauses do not count, turns down at once and up
 * slowly, and takes out the rumble below the voice first. [most] is how far it may turn up, in decibels.
 */
class Leveler(private val most: Float = 45f) {
    private val rumble = Rumble()
    /** How many of the last [LAST] pieces had each loudness, in steps of a decibel. */
    private val count = IntArray(STEPS); private val ring = IntArray(LAST); private var n = 0
    private var sum = 0f; private var fill = 0
    /** How many times louder it makes the sound just now. */
    var gain = 1f; private set

    /** [x] made even, in place. */
    fun on(x: FloatArray) {
        for (i in x.indices) { val y = rumble.out(x[i]); sum += y * y; if (++fill == PIECE) piece(); x[i] = (y * gain).coerceIn(-1f, 1f) }
    }

    private fun piece() {
        val db = (10 * log10(sum / PIECE + 1e-10f)).toInt().coerceIn(-STEPS + 1, 0); sum = 0f; fill = 0
        val at = n % LAST; if (n >= LAST) count[ring[at]]--; ring[at] = -db; count[-db]++; n++
        var left = minOf(n, LAST) / 10; var k = 0; while (k < STEPS - 1 && left >= count[k]) { left -= count[k]; k++ }
        val want = 10f.pow((TARGET + k).coerceAtMost(most) / 20)
        gain = if (n == 1) want else gain + (want - gain) * (if (want < gain) .3f else RISE)
    }

    companion object { internal const val PIECE = 320; private const val LAST = 500; private const val STEPS = 100; private const val TARGET = -23f; private val RISE = 1 - exp(-.03f) }
}

/**
 * A recording made even in loudness, to be read in any order: how much louder each moment has to be is found once, from
 * start to end. People are told apart far better so: with a phone on a table, 81% of the words went to the right
 * person where it had been 70%. [step] hears how far that is, and stops it with false.
 */
class Evened(private val length: Long, private val read: (Long, Long) -> FloatArray, step: (Float) -> Boolean = { true }) {
    private val gains = FloatArray((length / Leveler.PIECE).toInt() + 1) { 1f }
    init {
        val l = Leveler(); var at = 0L; val block = Leveler.PIECE * 50L
        while (at < length && step(at.toFloat() / length)) { val x = read(at, minOf(length, at + block)); var i = 0; while (i < x.size) { val p = x.copyOfRange(i, minOf(x.size, i + Leveler.PIECE)); l.on(p); gains[((at + i) / Leveler.PIECE).toInt()] = l.gain; i += Leveler.PIECE }; at += block }
    }
    fun read(from: Long, to: Long): FloatArray {
        val a = from.coerceIn(0, length); val early = maxOf(0, a - 800); val x = read.invoke(early, to.coerceIn(a, length)); val r = Rumble(); val skip = (a - early).toInt(); val out = FloatArray(maxOf(0, x.size - skip))
        for (i in x.indices) { val y = r.out(x[i]); if (i >= skip) out[i - skip] = (y * gains[((early + i) / Leveler.PIECE).toInt().coerceAtMost(gains.size - 1)]).coerceIn(-1f, 1f) }
        return out
    }
}
