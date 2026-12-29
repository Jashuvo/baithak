package com.jubayed.baithak.core.audio

import kotlin.math.abs

/** Notices that two channels carry the same sound, or that one of them never carries any while the other talks on. */
class Same(private val rate: Int = 48_000) {
    private var apart = 0.0; private var all = 0.0; private var left = 0.0; private var right = 0.0; private var loud = 0L; private var said = false
    /** True once, when enough has been heard to be sure of it. A caller who talks alone for a while is not taken for a mix: the other channel then has at least the noise of a line. */
    fun hears(l: ShortArray, r: ShortArray, n: Int): Boolean {
        if (said) return false
        var d = 0.0; var a = 0.0; var b = 0.0
        for (i in 0 until n) { d += abs(l[i] - r[i]); a += abs(l[i].toInt()); b += abs(r[i].toInt()) }
        if ((a + b) / n < 200) return false
        apart += d; all += a + b; left += a; right += b; loud += n
        val one = loud > 3L * rate && apart < all * .04; val empty = loud > 25L * rate && (left == 0.0 || right == 0.0)
        if (one || empty) said = true
        return said
    }
}
