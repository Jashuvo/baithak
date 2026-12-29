package com.jubayed.baithak.core.audio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Takes the other person's voice out of the owner's microphone.
 *
 * On speakerphone the microphone hears both people, and without this every word of theirs would be
 * written down twice, the second time as the owner's. WhatsApp's copy of their voice is exact, so what
 * the room makes of it can be learnt and subtracted: a frequency-domain Kalman filter over [PARTS]
 * blocks, which holds still by itself while both talk at once (Enzner and Vary, 2006), then a gentle
 * cut where what is left is still mostly echo.
 *
 * Works on 16 kHz mono, any chunk size, one [BLOCK] of delay plus [LEAD] so an echo that arrives before
 * the copy does is covered too.
 */
class EchoRemover {
    private val fft = Fft(SIZE)
    private val farRe = Array(PARTS) { FloatArray(SIZE) }
    private val farIm = Array(PARTS) { FloatArray(SIZE) }
    private val wRe = Array(PARTS) { FloatArray(SIZE) }
    private val wIm = Array(PARTS) { FloatArray(SIZE) }
    private val p = Array(PARTS) { FloatArray(BINS) { 1f } }
    private val noise = FloatArray(BINS) { 1e-3f }
    private val errPow = FloatArray(BINS)
    private val echoPow = FloatArray(BINS)
    private val gain = FloatArray(BINS) { 1f }
    private var newest = 0
    private var turn = 0

    private val farPast = FloatArray(BLOCK)
    private val tail = FloatArray(BLOCK)
    private val window = FloatArray(SIZE) { sqrt(0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * (it + .5) / SIZE)).toFloat() }
    private val errPast = FloatArray(BLOCK)
    private val a = FloatArray(SIZE); private val b = FloatArray(SIZE)
    private val yr = FloatArray(SIZE); private val yi = FloatArray(SIZE)

    /** The microphone waits this long, so the filter also reaches a little into the future of the copy. */
    private val wait = FloatRing(LEAD + BLOCK * 4)
    private val nearIn = FloatRing(BLOCK * 64)
    private val farIn = FloatRing(BLOCK * 64)
    private val out = FloatRing(BLOCK * 64)
    private val nb = FloatArray(BLOCK); private val fb = FloatArray(BLOCK)

    /** How much of the last block's microphone was the other side's echo, 0 to 1. */
    var echoShare = 0f; private set

    init { wait.push(FloatArray(LEAD), LEAD) }

    /** [near] cleaned of [far], [n] samples of each; the result lies [DELAY] samples behind what went in. */
    fun process(near: FloatArray, far: FloatArray, n: Int, into: FloatArray) {
        require(n <= BLOCK * 32)
        wait.push(near, n); val moved = FloatArray(n); wait.pull(moved, n)
        nearIn.push(moved, n); farIn.push(far, n)
        while (nearIn.size >= BLOCK) { nearIn.pull(nb, BLOCK); farIn.pull(fb, BLOCK); block(nb, fb) }
        val lack = n - out.size
        if (lack > 0) { java.util.Arrays.fill(into, 0, lack, 0f); val rest = FloatArray(n - lack); out.pull(rest, rest.size); System.arraycopy(rest, 0, into, lack, rest.size); owed += lack } else out.pull(into, n)
    }
    private var owed = 0

    private fun block(near: FloatArray, far: FloatArray) {
        newest = (newest + PARTS - 1) % PARTS
        val xr = farRe[newest]; val xi = farIm[newest]
        System.arraycopy(farPast, 0, xr, 0, BLOCK); System.arraycopy(far, 0, xr, BLOCK, BLOCK); xi.fill(0f)
        System.arraycopy(far, 0, farPast, 0, BLOCK)
        fft.forward(xr, xi)

        // What the room should make of it.
        yr.fill(0f); yi.fill(0f)
        for (k in 0 until PARTS) {
            val r = farRe[(newest + k) % PARTS]; val i = farIm[(newest + k) % PARTS]; val cr = wRe[k]; val ci = wIm[k]
            for (f in 0 until SIZE) { yr[f] += r[f] * cr[f] - i[f] * ci[f]; yi[f] += r[f] * ci[f] + i[f] * cr[f] }
        }
        a.fill(0f); System.arraycopy(yr, 0, a, 0, SIZE); System.arraycopy(yi, 0, b, 0, SIZE)
        fft.inverse(a, b)
        val err = FloatArray(BLOCK); var en = 1e-9f; var ey = 0f
        for (t in 0 until BLOCK) { val y = a[BLOCK + t]; err[t] = near[t] - y; en += near[t] * near[t]; ey += y * y }
        // A filter gone wrong must never add sound: then the microphone passes as it came and the filter starts again.
        var ee = 0f; for (e in err) ee += e * e
        val bad = ee > en * 1.6f && en > 1e-4f
        if (bad) { System.arraycopy(near, 0, err, 0, BLOCK); if (++strikes > 12) { reset(); strikes = 0 } } else strikes = max(0, strikes - 1)
        echoShare = .6f * echoShare + .4f * min(1f, ey / en)

        // Learn from what was left.
        val er = FloatArray(SIZE); val ei = FloatArray(SIZE)
        System.arraycopy(err, 0, er, BLOCK, BLOCK); fft.forward(er, ei)
        var farPow = 0f; for (v in far) farPow += v * v
        if (!bad) {
            for (f in 0 until BINS) {
                val e2 = er[f] * er[f] + ei[f] * ei[f]
                noise[f] = .9f * noise[f] + .1f * e2
                var s = 0f
                for (k in 0 until PARTS) { val j = (newest + k) % PARTS; s += p[k][f] * (farRe[j][f] * farRe[j][f] + farIm[j][f] * farIm[j][f]) }
                val d = 1f / (.5f * s + noise[f] + 1e-7f)
                for (k in 0 until PARTS) {
                    val j = (newest + k) % PARTS; val fr = farRe[j][f]; val fi = farIm[j][f]; val g = p[k][f] * d
                    val dr = g * (fr * er[f] + fi * ei[f]); val di = g * (fr * ei[f] - fi * er[f])
                    wRe[k][f] += dr; wIm[k][f] += di
                    val m = SIZE - f
                    if (f in 1 until BLOCK) { wRe[k][m] = wRe[k][f]; wIm[k][m] = -wIm[k][f] }
                    val x2 = fr * fr + fi * fi
                    p[k][f] = KEEP * (1f - .5f * g * x2).coerceIn(0f, 1f) * p[k][f] + (1 - KEEP) * (wRe[k][f] * wRe[k][f] + wIm[k][f] * wIm[k][f]) + 1e-9f
                }
            }
            // Each block's filter must stay one block long; two are put right each time, all of them in turn.
            repeat(2) {
                val k = turn; turn = (turn + 1) % PARTS
                System.arraycopy(wRe[k], 0, a, 0, SIZE); System.arraycopy(wIm[k], 0, b, 0, SIZE)
                fft.inverse(a, b); java.util.Arrays.fill(a, BLOCK, SIZE, 0f); b.fill(0f); fft.forward(a, b)
                System.arraycopy(a, 0, wRe[k], 0, SIZE); System.arraycopy(b, 0, wIm[k], 0, SIZE)
            }
        }
        quiet(err, farPow > 1e-4f)
    }

    private var strikes = 0
    private var sinceFar = 1000

    /** The last of the echo turned down, bin by bin, where the echo the filter knows of outweighs what is left. */
    private fun quiet(err: FloatArray, farTalks: Boolean) {
        sinceFar = if (farTalks) 0 else sinceFar + 1
        System.arraycopy(errPast, 0, a, 0, BLOCK); System.arraycopy(err, 0, a, BLOCK, BLOCK); System.arraycopy(err, 0, errPast, 0, BLOCK)
        for (t in 0 until SIZE) a[t] *= window[t]
        b.fill(0f); fft.forward(a, b)
        for (f in 0 until BINS) {
            val e2 = a[f] * a[f] + b[f] * b[f]; val y2 = .5f * (yr[f] * yr[f] + yi[f] * yi[f])
            errPow[f] = .5f * errPow[f] + .5f * e2; echoPow[f] = .5f * echoPow[f] + .5f * y2
            val want = if (sinceFar > 8) 1f else max(.05f, 1f - LEAK * echoPow[f] / (errPow[f] + 1e-9f))
            gain[f] = if (want < gain[f]) .4f * gain[f] + .6f * want else .7f * gain[f] + .3f * want
        }
        for (f in 0 until BINS) { a[f] *= gain[f]; b[f] *= gain[f]; if (f in 1 until BLOCK) { a[SIZE - f] = a[f]; b[SIZE - f] = -b[f] } }
        fft.inverse(a, b)
        val o = FloatArray(BLOCK)
        for (t in 0 until BLOCK) { o[t] = tail[t] + a[t] * window[t]; tail[t] = a[BLOCK + t] * window[BLOCK + t] }
        out.push(o, BLOCK)
    }

    private fun reset() {
        for (k in 0 until PARTS) { wRe[k].fill(0f); wIm[k].fill(0f); p[k].fill(1f) }
        noise.fill(1e-3f)
    }

    companion object {
        const val BLOCK = 512
        private const val SIZE = BLOCK * 2
        private const val BINS = BLOCK + 1
        /** 8 blocks of 32 ms: rooms and the phone's own sound path fit in a quarter of a second. */
        private const val PARTS = 8
        const val LEAD = 1024
        /** Samples the cleaned sound lies behind the microphone's. */
        const val DELAY = LEAD + BLOCK * 2
        private const val KEEP = .9998f
        private const val LEAK = .45f
    }
}

/** A queue of samples. Holds what fits and says so loudly when more is pushed. */
class FloatRing(capacity: Int) {
    private var buf = FloatArray(capacity); private var head = 0
    var size = 0; private set

    fun push(x: FloatArray, n: Int, from: Int = 0) {
        if (size + n > buf.size) { val bigger = FloatArray(max(buf.size * 2, size + n)); for (i in 0 until size) bigger[i] = buf[(head + i) % buf.size]; buf = bigger; head = 0 }
        var at = (head + size) % buf.size
        for (i in from until from + n) { buf[at] = x[i]; if (++at == buf.size) at = 0 }
        size += n
    }

    fun pull(into: FloatArray, n: Int) {
        check(n <= size) { "asked for $n of $size samples" }
        for (i in 0 until n) { into[i] = buf[head]; if (++head == buf.size) head = 0 }
        size -= n
    }
}
