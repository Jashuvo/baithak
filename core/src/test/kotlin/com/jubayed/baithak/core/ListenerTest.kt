package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.CallListener
import com.jubayed.baithak.core.audio.Span
import com.jubayed.baithak.core.audio.SpeechMeter
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ListenerTest {
    /** Loud is speech. */
    private class Loud : SpeechMeter { override fun chance(window: FloatArray) = if (window.sumOf { abs(it).toDouble() } / window.size > .02) 1f else 0f }
    private val rate = Span.RATE

    /** Me from 2 to 5 s and 30 to 41 s, them from 6 to 12 s and 28 to 45 s: both talk at once for a while. */
    private fun call(seconds: Int) = ShortArray(seconds * rate * 2) { i ->
        val t = (i / 2) / rate.toDouble(); val me = t in 2.0..5.0 || t in 30.0..41.0; val them = t in 6.0..12.0 || t in 28.0..45.0
        ((if (i % 2 == 0) if (me) sin(2 * PI * 300 * t) else 0.0 else if (them) sin(2 * PI * 500 * t) else 0.0) * 9_000).toInt().toShort()
    }
    private fun feed(l: CallListener, all: ShortArray, from: Int, to: Int) { var at = from; while (at < to) { val n = minOf(700, to - at); l.feed(all.copyOfRange(at * 2, (at + n) * 2), n); at += n } }
    private fun covered(spans: List<Span>, who: Who) = spans.filter { it.who == who }.sumOf { it.to - it.from } / rate.toDouble()

    @Test fun aKillInTheMiddleLosesNothing() {
        val all = call(50); val whole = ArrayList<Span>(); val f = File.createTempFile("call", ".pcm")
        CallAudio(f).use { a -> CallListener(a, Loud(), Loud()) { whole += it }.apply { feed(this, all, 0, 50 * rate); end() } }
        assertEquals(2, whole.count { it.who == Who.ME }); f.delete()
        // Killed at 36 s, while both were talking, and picked up again from what is on disk.
        val spans = ArrayList<Span>()
        CallAudio(f).use { a -> feed(CallListener(a, Loud(), Loud()) { spans += it }, all, 0, 36 * rate) }
        CallAudio(f).use { a ->
            val known = Who.entries.associateWith { w -> spans.filter { it.who == w }.maxOfOrNull { it.to } ?: 0L }; val at = (a.frames - 2_560).toInt()
            CallListener(a, Loud(), Loud(), known) { spans += it }.apply { feed(this, all, at, 50 * rate); end() }
        }
        for (w in Who.entries) { assertEquals(covered(whole, w), covered(spans, w), .5, "$w"); val s = spans.filter { it.who == w }.sortedBy { it.from }; assertTrue(s.zipWithNext().all { (x, y) -> y.from >= x.to }, "none twice: $s") }
    }

    @Test fun whatTheMicrophoneHeardOfTheOthersIsNotTheOwners() {
        fun said(from: Long, to: Long, t: String) = com.jubayed.baithak.core.audio.Echo.Said(from, to, t)
        val theirs = listOf(said(0, 4_000, "We can paint the two small rooms before the movers come."), said(9_000, 10_000, "Yes."), said(20_000, 22_000, "Is that right?"))
        val mine = listOf(said(500, 3_800, "can paint two small rooms before the movers come"), said(9_100, 9_800, "Yes."), said(12_000, 14_000, "Hold on, someone is at the door."), said(20_500, 23_000, "That is right, we start on Monday."))
        assertEquals(listOf(0), com.jubayed.baithak.core.audio.Echo.of(mine, theirs))
        // Said again right after the other, to be sure: that is the owner speaking.
        assertEquals(emptyList(), com.jubayed.baithak.core.audio.Echo.of(listOf(said(5_700, 9_300, "Tuesday at eleven, okay. I will prepare the demo data on Monday.")), listOf(said(0, 5_000, "They moved it to Tuesday at eleven. They want to see the new dashboard, so please prepare the demo data."))))
    }

    @Test fun aFaintVoiceComesUpAndALoudOneComesDown() {
        fun tone(level: Float) = FloatArray(16_000 * 12) { level * kotlin.math.sin(it * .2f) }
        fun loud(x: FloatArray) = kotlin.math.sqrt(x.takeLast(16_000).sumOf { (it * it).toDouble() } / 16_000)
        val faint = tone(.0015f).also { com.jubayed.baithak.core.audio.Leveler().on(it) }; val strong = tone(.9f).also { com.jubayed.baithak.core.audio.Leveler().on(it) }
        assertTrue(kotlin.math.abs(loud(faint) / loud(strong) - 1) < .15, "${loud(faint)} ${loud(strong)}")
        val x = tone(.0015f); val even = com.jubayed.baithak.core.audio.Evened(x.size.toLong(), { a, b -> x.copyOfRange(a.toInt(), b.toInt()) }); val part = even.read(150_000, 166_000); for (i in part.indices step 97) assertEquals(faint[150_000 + i], part[i], 2e-2f)
    }
}
