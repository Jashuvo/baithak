package com.jubayed.baithak.core.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A complex FFT of one power-of-two size, in place, with its tables made once. Enough for echo removal; nothing is allocated per call. */
class Fft(val n: Int) {
    private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
    private val rev = IntArray(n)

    init {
        require(n > 1 && n and (n - 1) == 0)
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) rev[i] = Integer.reverse(i) ushr (32 - bits)
    }

    fun forward(re: FloatArray, im: FloatArray) = run(re, im, -1f)

    fun inverse(re: FloatArray, im: FloatArray) {
        run(re, im, 1f)
        val k = 1f / n
        for (i in 0 until n) { re[i] *= k; im[i] *= k }
    }

    private fun run(re: FloatArray, im: FloatArray, sign: Float) {
        for (i in 0 until n) { val j = rev[i]; if (j > i) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b } }
        var len = 2
        while (len <= n) {
            val half = len / 2; val step = n / len
            var i = 0
            while (i < n) {
                var t = 0
                for (k in i until i + half) {
                    val wr = cosT[t]; val wi = sign * sinT[t]; val m = k + half
                    val xr = re[m] * wr - im[m] * wi; val xi = re[m] * wi + im[m] * wr
                    re[m] = re[k] - xr; im[m] = im[k] - xi; re[k] += xr; im[k] += xi
                    t += step
                }
                i += len
            }
            len *= 2
        }
    }
}
