package com.jubayed.baithak.core.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Brings 48 kHz down to the 16 kHz that speech recognition listens at, with what lies above 8 kHz filtered out first so that it cannot fold back in as noise. */
class Third(private val channels: Int = 1) {
    private val tail = FloatArray(TAPS + 2_880); private var have = TAPS - 1

    /** [n] frames of [x] at 48 kHz (its channels mixed), into [out] at 16 kHz; how many came out. */
    fun down(x: ShortArray, n: Int, out: FloatArray): Int {
        var k = 0; var used = 0
        while (used < n) {
            val take = minOf(n - used, tail.size - have)
            for (i in 0 until take) { var s = 0; for (c in 0 until channels) s += x[(used + i) * channels + c]; tail[have + i] = s / (32768f * channels) }
            have += take; used += take
            var at = 0
            while (at + TAPS <= have) { var s = 0f; for (j in 0 until TAPS) s += tail[at + j] * H[j]; out[k++] = s; at += 3 }
            System.arraycopy(tail, at, tail, 0, have - at); have -= at
        }
        return k
    }

    companion object {
        private const val TAPS = 72
        private val H = FloatArray(TAPS).also { h ->
            val cut = 7_300.0 / 48_000; var sum = 0.0
            for (i in h.indices) { val t = i - (TAPS - 1) / 2.0; val w = .42 - .5 * cos(2 * PI * i / (TAPS - 1)) + .08 * cos(4 * PI * i / (TAPS - 1)); val v = sin(2 * PI * cut * t) / (PI * t) * w; h[i] = v.toFloat(); sum += v }
            for (i in h.indices) h[i] = (h[i] / sum).toFloat()
        }
    }
}

/** Brings a recording at any rate to 16 kHz, one channel at a time. */
class Resampler(from: Int, to: Int = Span.RATE) {
    private val step = from.toDouble() / to
    private val half = kotlin.math.ceil(ZEROS * maxOf(1.0, step)).toInt()
    private val table = Array(PHASES + 1) { p ->
        val cut = minOf(1.0, 1 / step) * .92; var sum = 0.0
        val h = DoubleArray(half * 2) { i -> val t = i - half + 1 - p / PHASES.toDouble(); val x = PI * t * cut; val w = cos(PI * t / (2.0 * half)).let { it * it }; ((if (t == 0.0) 1.0 else sin(x) / x) * w).also { sum += it } }
        FloatArray(half * 2) { (h[it] / sum).toFloat() }
    }
    private var keep = FloatArray(half) ; private var at = 0.0

    /** What [n] more samples of [x] bring. */
    fun add(x: FloatArray, n: Int): FloatArray {
        val all = keep.copyOf(keep.size + n); System.arraycopy(x, 0, all, keep.size, n)
        val out = FloatArray(((all.size - half - at) / step).toInt().coerceAtLeast(0) + 2); var k = 0
        while (at.toInt() + 2 * half <= all.size) {
            val i = at.toInt(); val h = table[((at - i) * PHASES + .5).toInt()]; var s = 0f
            for (j in h.indices) s += all[i + j] * h[j]
            out[k++] = s; at += step
        }
        val used = minOf(at.toInt(), all.size); keep = all.copyOfRange(used, all.size); at -= used
        return out.copyOf(k)
    }

    private companion object { const val ZEROS = 12; const val PHASES = 128 }
}
