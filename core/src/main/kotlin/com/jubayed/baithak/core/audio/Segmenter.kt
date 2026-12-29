package com.jubayed.baithak.core.audio

import com.jubayed.baithak.core.Who

/** How likely one 32 ms window (512 samples at 16 kHz) is speech, 0 to 1. Keeps its own memory from window to window. */
interface SpeechMeter {
    fun chance(window: FloatArray): Float
    /** How many windows ago what [chance] speaks of was said, for a meter that needs to hear a little further first. */
    val lag: Int get() = 0
    /** What was not told yet when the call ends: the last [lag] windows. */
    fun rest(): FloatArray = FloatArray(0)
    fun close() {}
}

/** Speech by one side, in samples from the start of the call. */
data class Span(val who: Who, val from: Long, val to: Long) {
    val seconds get() = (to - from) / RATE.toFloat()

    companion object { const val RATE = 16_000 }
}

/**
 * Cuts one side of the call into stretches a recognizer takes well: it waits out short pauses, gives each
 * stretch a little air before and after, and cuts a long one at its quietest place, never through a word.
 */
class Segmenter(private val who: Who, private val meter: SpeechMeter, private val found: (Span) -> Unit) {
    private val window = FloatArray(WINDOW); private var fill = 0
    /** Windows heard so far. */
    private var count = 0L
    private var start = -1L
    private var lastSpeech = 0L
    private var run = 0
    /** Where the last stretch ended, so two never overlap. */
    private var floor = 0L
    private val chances = ArrayList<Float>()

    fun feed(x: FloatArray, n: Int) {
        for (i in 0 until n) { window[fill++] = x[i]; if (fill == WINDOW) { fill = 0; step(meter.chance(window)) } }
    }

    private fun step(chance: Float) {
        val at = count++
        val speaking = chance >= (if (start < 0) ON else OFF)
        if (start < 0) {
            run = if (speaking) run + 1 else 0
            if (run >= 2) { start = at - 1; lastSpeech = at; chances.clear(); chances += chance; chances += chance }
            return
        }
        chances += chance
        if (speaking) lastSpeech = at
        val length = at - start + 1; val silence = at - lastSpeech
        // The longer someone has talked, the shorter a pause is taken for the end.
        val patience = when { length < 6 * PER_SECOND -> 20; length < 12 * PER_SECOND -> 14; else -> 8 }
        if (silence >= patience) { emit(start, lastSpeech + 1); start = -1; run = 0; return }
        if (length >= MAX) {
            // Cut at the quietest window of the last half.
            var best = chances.size - 1
            for (i in chances.size / 2 until chances.size) if (chances[i] < chances[best]) best = i
            val cut = start + best
            emit(start, cut); val rest = chances.subList(best, chances.size).toList()
            chances.clear(); chances += rest; start = cut
        }
    }

    private fun emit(a: Long, b: Long) {
        if (b - a < 6) return // under 0.2 s: a click, a breath
        val from = maxOf(floor, (a - meter.lag - PAD) * WINDOW); val to = (b - meter.lag + PAD) * WINDOW
        floor = (b - meter.lag) * WINDOW
        if (to > 0) found(Span(who, maxOf(0, from), to))
    }

    /** The call is over: whatever was being said ends here. */
    fun end() { for (c in meter.rest()) step(c); if (start >= 0) emit(start, lastSpeech + 1); start = -1; meter.close() }

    companion object {
        const val WINDOW = 512
        private const val PER_SECOND = 31
        private const val ON = .5f
        private const val OFF = .35f
        private const val PAD = 6
        private const val MAX = 20L * PER_SECOND
    }
}
