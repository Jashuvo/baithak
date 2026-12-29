package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.Same
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SameTest {
    private val x = java.util.Random(3)
    private fun noise(a: Int) = ShortArray(960) { (x.nextGaussian() * a).toInt().toShort() }
    private fun Same.over(s: Int, make: () -> Pair<ShortArray, ShortArray>): Boolean { var said = false; repeat(s * 50) { val (l, r) = make(); if (hears(l, r, 960)) said = true }; return said }

    @Test fun twoPeopleOnTwoChannels() = assertFalse(Same().over(120) { if (x.nextBoolean()) noise(2_000) to noise(20) else noise(20) to noise(2_000) })
    @Test fun oneMixOnBoth() = assertTrue(Same().over(6) { val a = noise(1_500); a to a.clone() })
    @Test fun oneChannelIsEmpty() { assertFalse(Same().over(20) { ShortArray(960) to noise(1_500) }); assertTrue(Same().over(40) { ShortArray(960) to noise(1_500) }) }
    @Test fun silenceSaysNothing() = assertFalse(Same().over(60) { noise(4) to noise(4) })
}
