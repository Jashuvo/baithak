package com.jubayed.baithak.core.wire

import com.jubayed.baithak.core.audio.Third
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WireTest {
    private val root = kotlin.io.path.createTempDirectory("ear").toFile()
    private val secret = ByteArray(32) { it.toByte() }
    private class Phone : EarDesk.Phone { override val trouble: String? = null; override val hasMic = true; @Volatile var quit = false; override fun quit() { quit = true } }
    private fun desk(d: File = root) = EarDesk(d, Phone())
    private fun open(desk: EarDesk, port: Int = 31_000 + (Math.random() * 20_000).toInt()) = EarWire.Door(port, secret, desk::answer).also { thread(isDaemon = true) { it.serve() } }
    /** Frame k is (k, -k), so a lost, doubled or swapped frame shows. */
    private fun frames(from: Long, n: Int) = ShortArray(n * 2) { i -> val v = ((from + i / 2) % 30_000).toInt(); (if (i % 2 == 0) v else -v).toShort() }

    @Test fun aCallArrivesWholeAsItHappens() {
        val desk = desk(); open(desk).use { door ->
            val line = EarLine(door.port, secret); val call = desk.begin("com.whatsapp", 1_700_000_000_000)
            assertEquals(call.id, line.state()!!.now)
            val talk = thread { var at = 0L; repeat(400) { desk.sound(frames(at, 1_600), 1_600); at += 1_600; if (it % 20 == 0) Thread.sleep(5) }; desk.finish() }
            var got = 0L
            assertEquals(EarLine.End.OVER, line.follow(call.id, 0) { s, n -> for (i in 0 until n) { check(s[i * 2].toInt() == ((got + i) % 30_000).toInt() && s[i * 2 + 1].toInt() == -((got + i) % 30_000).toInt()) }; got += n })
            talk.join(); assertEquals(640_000, got)
            assertEquals("ok", line.ask("drop ${call.id}")); assertTrue(root.listFiles()!!.isEmpty()); assertTrue(line.state()!!.calls.isEmpty())
        }
    }

    @Test fun theAppDiesAndComesBack() {
        val desk = desk(); open(desk).use { door ->
            val line = EarLine(door.port, secret); val call = desk.begin("com.whatsapp", 1); var at = 0L
            repeat(500) { desk.sound(frames(at, 1_600), 1_600); at += 1_600 }
            var got = 0L
            val first = runCatching { line.follow(call.id, 0) { s, n -> if (got > 550_000) error("killed"); check(n == 0 || s[0].toInt() == (got % 30_000).toInt()); got += n } }
            assertTrue(first.isFailure); Thread.sleep(200)
            assertEquals(480_000, call.first, "what was written down is let go, the rest is kept")
            repeat(100) { desk.sound(frames(at, 1_600), 1_600); at += 1_600 }; desk.finish()
            assertEquals(EarLine.End.OVER, line.follow(call.id, got) { s, n -> check(n == 0 || s[0].toInt() == (got % 30_000).toInt()); got += n })
            assertEquals(960_000, got)
        }
    }

    @Test fun theHelperDiesToo() {
        val a = desk(); val call = a.begin("com.whatsapp.w4b", 5); a.sound(frames(0, 8_000), 8_000)
        val b = desk(); open(b).use { door ->
            val line = EarLine(door.port, secret); val left = line.state()!!.calls.single(); assertTrue(left.ended); assertEquals(8_000, left.frames); assertEquals("com.whatsapp.w4b", left.app); assertEquals(call.id, left.id)
            var got = 0; assertEquals(EarLine.End.OVER, line.follow(left.id, 0) { _, n -> got += n }); assertEquals(8_000, got)
            assertEquals(EarLine.End.GONE, line.follow("nothing", 0) { _, _ -> })
        }
    }

    @Test fun pausedMeansNothingIsKept() {
        val desk = desk(); open(desk).use { door ->
            val line = EarLine(door.port, secret); val call = desk.begin("com.whatsapp", 9)
            desk.sound(frames(1, 4_000), 4_000); line.ask("pause"); desk.sound(frames(1, 4_000), 4_000); line.ask("resume"); desk.sound(frames(1, 4_000), 4_000); desk.finish()
            val all = ArrayList<Short>(); line.follow(call.id, 0) { s, n -> for (i in 0 until n * 2) all += s[i] }
            assertEquals(12_000 * 2, all.size); assertTrue(all.subList(8_000, 16_000).all { it.toInt() == 0 }); assertTrue(all.subList(0, 8_000).any { it.toInt() != 0 } && all.subList(16_000, 24_000).any { it.toInt() != 0 })
        }
    }

    @Test fun aStrangerIsTurnedAway() {
        val desk = desk(); open(desk).use { door ->
            assertNull(EarLine(door.port, ByteArray(32)).state()); assertNotNull(EarLine(door.port, secret).state())
            // The door's number was taken: the helper moved on to the next, and the app finds it there.
            open(desk, door.port).use { second -> assertEquals(door.port + 1, second.port); assertNotNull(EarLine(second.port - 1, secret).state()) }
        }
    }

    @Test fun soundIsBroughtDownCleanly() {
        fun level(hz: Double): Double {
            val t = Third(2); val out = FloatArray(400); var sum = 0.0; var n = 0; var at = 0
            repeat(100) { r -> val x = ShortArray(960 * 2) { (sin(2 * PI * hz * (at + it / 2) / 48_000) * 16_000).toInt().toShort() }; at += 960; val k = t.down(x, 960, out); assertEquals(320, k); if (r > 2) for (i in 0 until k) { sum += out[i] * out[i]; n++ } }
            return sqrt(sum / n) / (16_000 / 32768.0 / sqrt(2.0))
        }
        assertEquals(1.0, level(1_000.0), .01); assertEquals(1.0, level(5_500.0), .06); assertTrue(level(9_500.0) < .01, "${level(9_500.0)}"); assertTrue(level(14_000.0) < .001)
    }

    @Test fun anyRateBecomesSixteenThousand() {
        for (rate in listOf(8_000, 22_050, 44_100, 48_000)) for (hz in listOf(440.0, 3_000.0)) {
            val r = com.jubayed.baithak.core.audio.Resampler(rate); val x = FloatArray(rate * 2) { sin(2 * PI * hz * it / rate).toFloat() }; val out = ArrayList<Float>()
            var i = 0; while (i < x.size) { val n = minOf(1_111, x.size - i); r.add(x.copyOfRange(i, i + n), n).forEach { out += it }; i += n }
            assertEquals(32_000.0, out.size.toDouble(), 40.0, "$rate")
            val mid = out.subList(4_000, 28_000); val level = sqrt(mid.sumOf { (it * it).toDouble() } / mid.size) * sqrt(2.0); assertEquals(1.0, level, .06, "$rate $hz")
            // The pitch stays: zero crossings are counted.
            assertEquals(hz * 1.5, mid.zipWithNext().count { (a, b) -> a < 0 && b >= 0 }.toDouble(), 2.0, "$rate $hz")
        }
    }
}
