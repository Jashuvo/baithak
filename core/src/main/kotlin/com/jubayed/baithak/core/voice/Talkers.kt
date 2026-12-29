package com.jubayed.baithak.core.voice

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** A stretch in which one voice talks, in milliseconds from the start. Turns of two voices can lie over each other. */
data class Turn(val from: Long, val to: Long, val voice: Int) { val ms get() = to - from }

/** The network that says who is talking, 100 times a second, for up to eight voices at once. */
interface TalkNet : AutoCloseable {
    /** What it answers for [rows] rows of memory and the new sound behind them. */
    class Answer(val logits: FloatArray, val embeds: FloatArray, val silence: FloatArray)
    /** [audio] is prepared sound, of which [valid] frames count; [context] holds [rows] rows of [HIDDEN] numbers. */
    fun run(audio: FloatArray, valid: Int, context: FloatArray, rows: Int): Answer
    companion object { const val HIDDEN = 512; const val VOICES = 8 }
}

/**
 * Runs NVIDIA's Nemotron 3 Diarization over a whole recording in steps of 27 seconds. What makes it know a voice again after
 * ten minutes is its memory: the clearest moments of every voice so far, handed back in with each step.
 *
 * Written after sherpa-onnx's nemotron-diarization.cc (Apache-2.0, Xiaomi Corporation and Pingfeng Luo), with the
 * full-recording setting; the test holds its answers against that program's.
 */
class Talkers(private val net: TalkNet) {
    private var context = FloatArray(0); private var rows = 0; private var cached = 0; private var saved: Array<FloatArray> = emptyArray()

    /** [read] gives the sound from one sample to another; [length] is how many there are. [step] hears how far it is, and stops the work with false. */
    fun turns(length: Long, read: (Long, Long) -> FloatArray, step: (Float) -> Boolean = { true }): List<Turn>? {
        context = FloatArray(0); rows = 0; cached = 0; saved = emptyArray()
        val open = LongArray(VOICES) { -1 }; val out = ArrayList<Turn>(); var at = 0L; var frame = 0L
        fun mark(bits: Int) {
            for (v in 0 until VOICES) if (bits shr v and 1 == 1) { if (open[v] < 0) open[v] = frame } else if (open[v] >= 0) { out += Turn(open[v] * 10, frame * 10, v); open[v] = -1 }
            frame++
        }
        while (length - at >= HOP) {
            if (!step(at.toFloat() / length)) return null
            val have = min(length - at, WINDOW.toLong()).toInt(); val valid = have / HOP
            val frames = min(STEP, valid + 1); val commit = min(CHUNK * FACTOR, valid)
            val before = min(at, HISTORY.toLong()).toInt()
            val a = net.run(prepare(read(at - before, at + have), before / HOP, frames), valid, context, rows)
            val base = rows * FACTOR * VOICES
            for (f in 0 until commit) { var bits = 0; for (v in 0 until VOICES) if (a.logits[base + f * VOICES + v] > 0f) bits = bits or (1 shl v); mark(bits) }
            if (valid > commit) remember(a)
            at += commit * HOP
        }
        mark(0)
        return out.sortedWith(compareBy({ it.from }, { it.voice }))
    }

    /** The sound from frame [first] of [x] on, sharpened, with silence where there is none. */
    private fun prepare(x: FloatArray, first: Int, frames: Int): FloatArray {
        val start = first * HOP - FFT / 2; val out = FloatArray((frames - 1) * HOP + FFT)
        for (i in max(0, start) until min(x.size, start + out.size)) out[i - start] = x[i] - .97f * (if (i == 0) 0f else x[i - 1])
        return out
    }

    /** Puts the step just done into the memory, and once that is full keeps the moments that tell the voices apart best. */
    private fun remember(a: TalkNet.Answer) {
        val end = rows + CHUNK; val fifo = end - cached
        if (fifo <= FIFO) { context = context.copyOf(end * HIDDEN).also { a.embeds.copyInto(it, rows * HIDDEN, rows * HIDDEN, end * HIDDEN) }; rows = end; return }
        val popped = min(fifo, max(UPDATE, fifo - FIFO)); val candidates = cached + popped
        if (candidates <= CACHE) { context = a.embeds.copyOf(end * HIDDEN); rows = end; cached = candidates; return }
        val probs = Array(candidates) { f ->
            if (f < saved.size) saved[f].copyOf() else FloatArray(VOICES).also { p -> for (s in 0 until FACTOR) for (v in 0 until VOICES) { val x = a.logits[(f * FACTOR + s) * VOICES + v]; val e = exp(-abs(x)); p[v] += (if (x >= 0) 1f else e) / (1 + e) / FACTOR } }
        }
        val chosen = select(probs); val rest = end - candidates; val next = FloatArray((CACHE + rest) * HIDDEN)
        saved = Array(CACHE) { slot -> val f = chosen[slot]; if (f == candidates) { a.silence.copyInto(next, slot * HIDDEN, 0, HIDDEN); FloatArray(VOICES) } else { a.embeds.copyInto(next, slot * HIDDEN, f * HIDDEN, (f + 1) * HIDDEN); probs[f] } }
        a.embeds.copyInto(next, CACHE * HIDDEN, candidates * HIDDEN, end * HIDDEN)
        context = next; cached = CACHE; rows = CACHE + rest
    }

    companion object {
        private const val VOICES = TalkNet.VOICES; private const val HIDDEN = TalkNet.HIDDEN
        private const val FACTOR = 8; const val HOP = 160; private const val FFT = 512; private const val WIN = 400
        private const val CHUNK = 340; private const val AHEAD = 40; private const val CACHE = 264; private const val FIFO = 40; private const val UPDATE = 300
        private const val STEP = (CHUNK + AHEAD) * FACTOR
        private const val WINDOW = (STEP - 1) * HOP + WIN / 2
        private const val HISTORY = (FFT / 2 / HOP + 1) * HOP

        /** Which frames to keep, voice by voice. [probs].size stands for silence. */
        internal fun select(probs: Array<FloatArray>): IntArray {
            val n = probs.size; val stride = n + 1; val none = Float.NEGATIVE_INFINITY; val score = FloatArray(VOICES * stride) { none }; val boost = ln(2f); val budget = CACHE / VOICES - 1
            // A frame counts for a voice when that voice is heard there and the others are not.
            for (f in 0 until n) {
                val c = FloatArray(VOICES) { ln(max(.25f, 1 - probs[f][it])) }; var sum = 0f; for (x in c) sum += x
                for (v in 0 until VOICES) if (probs[f][v] > .5f) score[v * stride + f] = ln(probs[f][v]) - c[v] + sum + boost
            }
            val higher = Comparator<Int> { a, b -> if (score[a] == score[b]) a.compareTo(b) else score[b].compareTo(score[a]) }
            for (v in 0 until VOICES) {
                val base = v * stride; val good = (0 until n).count { score[base + it] > 0 }
                for (f in 0 until n) { val i = base + f; if (good >= budget / 2 && score[i] <= 0) score[i] = none else if (f >= CACHE) score[i] += .05f }
                val order = (base until base + n).sortedWith(higher); val weak = min(n, budget * 3 / 2)
                for (r in 0 until weak) { if (r < budget * 3 / 4) score[order[r]] += 2 * boost; score[order[r]] += boost }
                score[base + n] = Float.POSITIVE_INFINITY
            }
            val order = score.indices.sortedWith(higher).take(CACHE); val out = IntArray(CACHE) { score.size }
            for ((k, i) in order.withIndex()) out[k] = if (score[i] == none) score.size else i
            out.sort()
            return IntArray(CACHE) { if (out[it] == score.size) n else out[it] % stride }
        }
    }
}
