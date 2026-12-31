package com.jubayed.baithak.core.brain

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** The bridge to Google's LiteRT-LM, in app/src/main/c/lm.c. One model at a time, one answer at a time. All text goes over as UTF-8 that ends in a zero. */
object Lm {
    @JvmStatic external fun open(model: ByteArray, on: ByteArray, cache: ByteArray?, threads: Int, tokens: Int, ahead: Int): Int
    @JvmStatic external fun ask(system: ByteArray?, said: ByteArray?, message: ByteArray, most: Int, to: ByteBuffer): Int
    @JvmStatic external fun look(): Long
    @JvmStatic external fun stop()
    @JvmStatic external fun pace(to: DoubleArray)
    @JvmStatic external fun wrong(): String
    @JvmStatic external fun shut()
    @JvmStatic external fun ease(rests: Int, ms: Int, slow: Boolean)
    @JvmStatic external fun eased(): Long
}

/**
 * A model in Google's own form (.litertlm), run by Google's own engine: on the phone's graphics chip where [gpu] says
 * so, else on its processor. It writes ahead with a small helper model that comes in the same file, and checks what
 * that one guessed, which makes it up to twice as fast and changes nothing in the answer.
 *
 * Whoever makes one has loaded libbaithak_lm. There can be only one at a time in a process.
 */
class LiteLm(private val model: File, private val cache: File, val gpu: Boolean, private val threads: Int, override val context: Int, private val log: (String) -> Unit = {}) : Brain {
    private val out = ByteBuffer.allocateDirect(1 shl 19)
    @Volatile private var halted = false; private var open = false; private var system: String? = null; private val turns = ArrayList<String>()
    /** Tokens read and written by the last answer, and how many a second. */
    class Pace(val read: Int, val reads: Float, val wrote: Int, val writes: Float) { override fun toString() = "read %d at %.0f/s, wrote %d at %.1f/s".format(java.util.Locale.ROOT, read, reads, wrote, writes) }
    var pace: Pace? = null; private set

    private fun z(s: String) = (s + '\u0000').toByteArray()
    private fun failed(what: String): Nothing { val w = Lm.wrong(); close(); throw IOException("$what: ${w.take(300)}") }

    /** Brings the model into memory: a few seconds, and more the first time, when what the chip runs is put together. */
    @Synchronized fun open() {
        if (open) return
        cache.mkdirs(); open = true
        // The graphics chip and the helper model go well together; on the processor it is measured whether guessing ahead pays. Where the helper is in the way, it goes without.
        for (ahead in listOf(if (gpu) 1 else 2, 0)) if (Lm.open(z(model.path), z(if (gpu) "gpu" else "cpu"), z(cache.path), threads, context, ahead) == 0) return
        failed("The language model did not start")
    }

    /** Held to a grammar, this engine turns in circles or skips most of the talk. Left alone, the model keeps to what it is asked for. */
    override val free get() = true

    /** About right for English, and on the safe side: only the engine itself could tell exactly. */
    override fun count(text: String) = text.length / 3

    @Synchronized override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
        open(); halted = false
        // Nothing is read twice where the question goes on from the last one.
        val goesOn = past.isNotEmpty() && this.system == system && turns == past
        val said = if (goesOn || past.isEmpty()) null else z(Json.write(past.mapIndexed { i, t -> mapOf("role" to if (i % 2 == 0) "user" else "assistant", "content" to t) }))
        if (Lm.ask(if (goesOn) null else z(system), said, z(Json.write(mapOf("role" to "user", "content" to user))), maxTokens, out) != 0) failed("The language model did not answer")
        val text = StringBuilder(); var at = 0; var stopped = false; var rest = ByteArray(0); var state: Int
        while (true) {
            val l = Lm.look(); val there = (l and 0xffffffffL).toInt(); state = (l ushr 32).toInt()
            if (there > at) {
                val b = ByteArray(there - at); out.duplicate().apply { position(at) }.get(b); at = there; val all = rest + b; val end = all.lastIndexOf('\n'.code.toByte())
                val whole = if (end < 0) "" else all.copyOf(end).decodeToString(); rest = all.copyOfRange(end + 1, all.size)
                if (state != 2) for (line in whole.split('\n')) if (line.isNotEmpty()) piece(line)?.let(text::append)
                if (!stopped && state != 2 && !(onText(text.toString()) && !turning(text))) { stopped = true; Lm.stop() }
                if (state == 2 && !stopped && !halted) { val w = whole; if ("CANCEL" !in w && "Max number of tokens" !in w) { this.system = null; close(); throw IOException("The language model failed: ${w.take(300)}") } }
            }
            if (state != 0 && Lm.look() == l) break
            Thread.sleep(30)
        }
        val v = DoubleArray(4); Lm.pace(v); pace = Pace(v[0].toInt(), v[1].toFloat(), v[2].toInt(), v[3].toFloat()).also { log("$it") }
        // After a stop the engine's memory of the talk is not to be trusted.
        if (stopped || halted || state != 1) { this.system = null; turns.clear() } else { this.system = system; turns.clear(); turns += past; turns += user; turns += text.toString() }
        return text.toString()
    }

    /** From now on the work comes in pieces with rests between them, or stands still, as [e] says. Any thread may say so, at any time. */
    fun ease(e: com.jubayed.baithak.core.Ease) = Lm.ease(e.rest, e.piece, e.slow)
    /** Ends the answer that is being written, also one that stands still. */
    fun halt() { halted = true; Lm.stop() }
    /** Whether the screen comes first on the graphics chip, as the bridge tells it. */
    val eased: Long get() = Lm.eased()

    /** What a piece of the answer says. */
    private fun piece(line: String): String? {
        val m = runCatching { Json.read(line) }.getOrNull() as? Map<*, *> ?: return null
        return when (val c = m["content"]) { is String -> c; is List<*> -> c.joinToString("") { ((it as? Map<*, *>)?.get("text") as? String).orEmpty() }; else -> null }
    }

    /** A small model can get caught in a circle and say one line over and over, until its room is full. */
    private fun turning(t: CharSequence): Boolean {
        val l = t.takeLast(1_600).split('\n').dropLast(1).map(String::trim).filter { it.length > 12 }; val last = l.lastOrNull() ?: return false
        return l.count { it == last } >= 4
    }

    @Synchronized override fun close() { if (open) { open = false; system = null; turns.clear(); Lm.shut() } }
}
