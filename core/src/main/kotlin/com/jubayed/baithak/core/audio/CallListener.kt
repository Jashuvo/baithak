package com.jubayed.baithak.core.audio

import com.jubayed.baithak.core.Who
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * The sound of one call on disk while it is worked on: 16 kHz, two channels, the owner on the left with the
 * echo already taken out. It outlives the app being killed, so a call that was cut off is picked up again.
 */
class CallAudio(val file: File) : Closeable {
    private val f = RandomAccessFile(file, "rw")
    /** Frames written so far. A frame cut in half by a kill is dropped. */
    @Volatile var frames: Long = f.length() / 4; private set

    @Synchronized fun append(stereo: ShortArray, n: Int) {
        val b = ByteArray(n * 4); var j = 0
        for (i in 0 until n * 2) { val v = stereo[i].toInt(); b[j++] = v.toByte(); b[j++] = (v shr 8).toByte() }
        f.seek(frames * 4); f.write(b); frames += n
    }

    /** One side from [from] to [to], as the recognizer wants it. */
    @Synchronized fun read(who: Who, from: Long, to: Long): FloatArray {
        val a = from.coerceIn(0, frames); val n = (to.coerceIn(a, frames) - a).toInt(); val b = ByteArray(n * 4)
        f.seek(a * 4); f.readFully(b)
        val off = if (who == Who.ME) 0 else 2
        return FloatArray(n) { val k = it * 4 + off; ((b[k].toInt() and 0xff) or (b[k + 1].toInt() shl 8)).toShort() / 32768f }
    }

    @Synchronized override fun close() = f.close()
}

/**
 * Hears a call as it comes: takes both sides, removes the echo, writes the result to [audio], and reports
 * each stretch of speech. Recognition is left to someone else, so a slow model never holds the sound up.
 */
class CallListener(private val audio: CallAudio, me: SpeechMeter, them: SpeechMeter, private val known: Map<Who, Long> = emptyMap(), private val found: (Span) -> Unit) {
    private val echo = EchoRemover()
    /** After a stop in the middle of a call, the last [BACK] of what is on disk is gone through again, since someone may have been talking. [known] is how far each side was already reported. */
    private val start = maxOf(0, audio.frames - BACK)
    private val late = FloatRing(EchoRemover.DELAY + CHUNK * 2).apply { push(FloatArray(EchoRemover.DELAY), EchoRemover.DELAY) }
    private val mine = Segmenter(Who.ME, me) { keep(it) }
    private val theirs = Segmenter(Who.THEM, them) { keep(it) }
    private val near = FloatArray(CHUNK); private val far = FloatArray(CHUNK); private val clean = FloatArray(CHUNK); private val farLate = FloatArray(CHUNK)
    private val both = ShortArray(CHUNK * 2); private var fill = 0

    /** Loudness of each side over the last tenth of a second, 0 to 1, for the picture on the screen. */
    @Volatile var meLevel = 0f; private set
    @Volatile var themLevel = 0f; private set

    init {
        val until = audio.frames; var at = start
        while (at < until) { val to = minOf(at + CHUNK, until); val n = (to - at).toInt(); mine.feed(audio.read(Who.ME, at, to), n); theirs.feed(audio.read(Who.THEM, at, to), n); at = to }
    }

    private fun keep(s: Span) {
        val from = maxOf(start + s.from, known[s.who] ?: 0); val to = minOf(start + s.to, audio.frames)
        if (to - from < Span.RATE / 5) return
        if (s.who == Who.ME && mostlyEcho(audio, from, to)) return
        found(Span(s.who, from, to))
    }

    /** [n] frames of left (owner) and right (caller), interleaved, 16-bit. */
    fun feed(stereo: ShortArray, n: Int) {
        for (i in 0 until n) {
            near[fill] = stereo[i * 2] / 32768f; far[fill] = stereo[i * 2 + 1] / 32768f
            if (++fill == CHUNK) { fill = 0; chunk() }
        }
    }

    private fun chunk() {
        echo.process(near, far, CHUNK, clean)
        late.push(far, CHUNK); late.pull(farLate, CHUNK)
        var a = 0f; var b = 0f
        for (i in 0 until CHUNK) {
            both[i * 2] = (clean[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort(); both[i * 2 + 1] = (farLate[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            a += clean[i] * clean[i]; b += farLate[i] * farLate[i]
        }
        meLevel = level(a); themLevel = level(b)
        audio.append(both, CHUNK)
        mine.feed(clean, CHUNK); theirs.feed(farLate, CHUNK)
    }

    private fun level(sum: Float): Float = (Math.sqrt((sum / CHUNK).toDouble()).toFloat() * 6f).coerceIn(0f, 1f)

    /** The call is over: the delay is emptied and the last words are reported. */
    fun end() {
        if (fill > 0) { near.fill(0f, fill); far.fill(0f, fill); fill = 0; chunk() }
        near.fill(0f); far.fill(0f)
        repeat(EchoRemover.DELAY / CHUNK + 1) { chunk() }
        mine.end(); theirs.end()
        meLevel = 0f; themLevel = 0f
    }

    companion object {
        const val CHUNK = 512; private const val BACK = 25L * Span.RATE

        /** Whether a stretch on the owner's side is only the other person coming through again: theirs is far louder all along. */
        private fun mostlyEcho(audio: CallAudio, from: Long, to: Long): Boolean {
            val m = audio.read(Who.ME, from, to); val t = audio.read(Who.THEM, from, to)
            var under = 0; var loud = 0; var i = 0
            while (i + 1600 <= m.size) {
                var a = 1e-9f; var b = 1e-9f
                for (k in i until i + 1600) { a += m[k] * m[k]; b += t[k] * t[k] }
                if (a > 1600 * 1e-8f) { loud++; if (b > a * 60) under++ }
                i += 1600
            }
            return loud == 0 || under > loud * .7
        }

        /** Goes through a call that is already on disk from its start, and reports every stretch of speech in it. [step] hears how far it is, and stops the work with false. */
        fun again(audio: CallAudio, me: SpeechMeter, them: SpeechMeter, step: (Float) -> Boolean = { true }, found: (Span) -> Unit): Boolean {
            fun keep(s: Span) { val to = minOf(s.to, audio.frames); if (to - s.from >= Span.RATE / 5 && !(s.who == Who.ME && mostlyEcho(audio, s.from, to))) found(Span(s.who, s.from, to)) }
            val mine = Segmenter(Who.ME, me, ::keep); val theirs = Segmenter(Who.THEM, them, ::keep)
            try {
                var at = 0L; while (at < audio.frames) { if (at % (CHUNK * 64) == 0L && !step(at.toFloat() / audio.frames)) return false; val to = minOf(at + CHUNK, audio.frames); val n = (to - at).toInt(); mine.feed(audio.read(Who.ME, at, to), n); theirs.feed(audio.read(Who.THEM, at, to), n); at = to }
                return true
            } finally { mine.end(); theirs.end() }
        }
    }
}
