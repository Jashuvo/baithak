package com.jubayed.baithak.core.wire

import java.io.File
import java.io.RandomAccessFile

/**
 * The sound of one call on the helper's side until the app has it: 16 kHz, 16-bit, the owner left and the caller
 * right, in half-minute files. Each file goes as soon as the app says it has written it down, so the sound of a
 * long meeting is never kept twice, and none of it is lost when the app is killed in the middle.
 */
class Spool private constructor(private val dir: File, val id: String, val app: String, val began: Long, private var written: Long, ended: Boolean, /** The part before this one, when noting was stopped and started again in one call. */ val after: String? = null) {
    /** The first frame still here, and the one after the last. */
    @Volatile var first = 0L; private set
    val frames: Long get() = written
    @Volatile var ended = ended; private set
    /** Everyone is on the one right channel: a microphone, or a phone that mixes its calls. */
    var flat = File(dir, "flat").exists(); set(v) { if (v != field) { field = v; File(dir, "flat").run { if (v) writeText("") else delete() } } }
    /** The calling app marks its sound as not to be captured. */
    var refused = File(dir, "refused").exists(); set(v) { if (v != field) { field = v; File(dir, "refused").run { if (v) writeText("") else delete() } } }
    private val lock = Object()
    private var out: RandomAccessFile? = null

    private fun part(n: Long) = File(dir, "%06d.pcm".format(n))

    /** Adds [n] frames, or says no when the phone has no room left for them. */
    fun append(stereo: ShortArray, n: Int): Boolean {
        if (dir.usableSpace < FLOOR) return false
        val b = ByteArray(n * 4); var j = 0
        for (i in 0 until n * 2) { val v = stereo[i].toInt(); b[j++] = v.toByte(); b[j++] = (v shr 8).toByte() }
        synchronized(lock) {
            if (ended) return false
            var off = 0
            while (off < b.size) {
                val at = written % PART
                if (at == 0L || out == null) { out?.close(); out = RandomAccessFile(part(written / PART), "rw").apply { seek(at * 4) } }
                val take = minOf((PART - at) * 4, (b.size - off).toLong()).toInt()
                out!!.write(b, off, take); off += take; written += take / 4
            }
            lock.notifyAll()
        }
        return true
    }

    fun end() = synchronized(lock) { if (!ended) { ended = true; out?.close(); out = null; File(dir, END).writeText("$written"); lock.notifyAll() } }

    /**
     * What there is from [from] on, up to [into]'s size: the number of frames, 0 when nothing came for [waitMs], or -1 past the end.
     */
    fun read(from: Long, into: ByteArray, waitMs: Long): Int {
        synchronized(lock) {
            if (from >= written && !ended) lock.wait(waitMs)
            if (from >= written) return if (ended) -1 else 0
        }
        val at = from % PART; val n = minOf(into.size / 4L, PART - at, written - from).toInt()
        RandomAccessFile(part(from / PART), "r").use { it.seek(at * 4); it.readFully(into, 0, n * 4) }
        return n
    }

    /** The app has everything before [frame]. */
    fun drop(frame: Long) {
        for (n in first / PART until minOf(frame, written) / PART) part(n).delete()
        first = maxOf(first, minOf(frame, written) / PART * PART)
    }

    fun delete() { end(); dir.deleteRecursively() }

    companion object {
        const val PART = 30L * 16_000
        private const val FLOOR = 300L shl 20
        private const val END = "end"

        fun start(root: File, id: String, app: String, began: Long, after: String? = null): Spool {
            val dir = File(root, id).apply { mkdirs() }
            File(dir, "call").writeText("$app\n$began" + (after?.let { "\n$it" } ?: "")); return Spool(dir, id, app, began, 0, false, after)
        }

        /** The calls a helper before this one left behind. Whatever was going on then is over now. */
        fun left(root: File): List<Spool> = root.listFiles { f -> f.isDirectory && File(f, "call").exists() }.orEmpty().sorted().mapNotNull { d ->
            runCatching {
                val said = File(d, "call").readLines(); val (app, began) = said; val parts = d.listFiles { f -> f.name.endsWith(".pcm") }.orEmpty().sortedBy { it.name }
                val last = parts.lastOrNull()
                val n = File(d, END).takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: last?.let { it.name.substringBefore('.').toLong() * PART + it.length() / 4 } ?: 0
                Spool(d, d.name, app, began.toLong(), n, true, said.getOrNull(2)).also { it.first = parts.firstOrNull()?.name?.substringBefore('.')?.toLong()?.times(PART) ?: n }
            }.getOrNull()
        }
    }
}
