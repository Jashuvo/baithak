package com.jubayed.baithak.core.io

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A model file as it is published is one lump: a short description of a network with hundreds of megabytes of weights
 * in between, and whoever opens it copies all of that into memory. Two thirds of the speech model's weights are also
 * still written as numbers of four bytes. [pack] writes the same model again as two files: the description, and the
 * weights beside it, where the big ones are single bytes and each begins where a processor likes it to. ONNX Runtime
 * then multiplies bytes, which is quicker, and reads what is left from the disk, which Android can take back at any time.
 * On ten real calls it writes the same share of words right as before.
 */
object Slim {
    /** Smaller ones stay in the description. */
    private const val SMALL = 1 shl 12
    /** Weights are squeezed in runs of this many, each with a scale of its own. */
    private const val RUN = 32
    /** Fewer weights than this are not worth it. */
    private const val MANY = 1 shl 16
    private const val PAGE = 4096L
    private const val FLOAT = 1; private const val EXTERNAL = 1L; private const val MICROSOFT = "com.microsoft"

    /** Reads what a protobuf message is made of, field by field, without taking it into memory. */
    private class Reader(private val f: RandomAccessFile) {
        private val buf = ByteArray(1 shl 16); private var from = 0L; private var n = 0
        var at = 0L
        private fun byte(): Int { if (at < from || at >= from + n) { from = at; f.seek(at); n = f.read(buf); if (n <= 0) throw IOException("the model file is cut short") }; return buf[(at++ - from).toInt()].toInt() and 0xff }
        fun varint(): Long { var v = 0L; var s = 0; while (true) { val b = byte(); v = v or ((b and 127).toLong() shl s); if (b < 128) return v; s += 7; if (s > 63) throw IOException("not a model file") } }
        fun bytes(p: Long, len: Int): ByteArray = ByteArray(len).also { f.seek(p); f.readFully(it) }
        /** Calls [on] with the number of each field between here and [end], where its value lies, and the value when it is a number, or -1. */
        inline fun each(start: Long, end: Long, on: (field: Int, from: Long, to: Long, number: Long, begin: Long) -> Unit) {
            at = start
            while (at < end) {
                val begin = at; val tag = varint(); var number = 0L; val a: Long
                when ((tag and 7).toInt()) { 0 -> { a = at; number = varint() }; 1 -> { a = at; at += 8 }; 2 -> { number = -1; val len = varint(); a = at; at += len }; 5 -> { a = at; at += 4 }; else -> throw IOException("not a model file") }
                val next = at; on((tag ushr 3).toInt(), a, next, number, begin); at = next
            }
        }
        fun text(a: Long, b: Long) = String(bytes(a, (b - a).toInt()))
    }

    private class Message : ByteArrayOutputStream(256) {
        fun varint(v: Long) { var x = v; while (x and 127L.inv() != 0L) { write((x and 127 or 128).toInt()); x = x ushr 7 }; write(x.toInt()) }
        fun put(field: Int, v: Long) = apply { varint((field shl 3).toLong()); varint(v) }
        fun put(field: Int, b: ByteArray) = apply { varint((field shl 3 or 2).toLong()); varint(b.size.toLong()); write(b) }
        fun put(field: Int, s: String) = put(field, s.toByteArray())
        fun put(field: Int, m: Message) = put(field, m.toByteArray())
    }

    private class Weight(val name: String, val kind: Int, val dims: List<Long>, val from: Long, val to: Long, val begin: Long, val end: Long) { var uses = 0; val size get() = to - from }
    private class Node(val op: String, val name: String, val ins: List<String>, val outs: List<String>, val groups: Long, val begin: Long, val end: Long)

    private fun number(name: String, v: Long) = Message().put(1, name).put(3, v).put(20, 2)
    private fun numbers(name: String, vararg v: Long) = Message().put(1, name).also { m -> v.forEach { m.put(8, it) } }.put(20, 7)
    private fun node(op: String, name: String, ins: List<String>, out: String, attributes: List<Message>, domain: String? = null) =
        Message().also { m -> ins.forEach { m.put(1, it) } }.put(2, out).put(3, name).put(4, op).also { m -> attributes.forEach { m.put(5, it) }; if (domain != null) m.put(7, domain) }

    /**
     * Writes [model] again as [to] and [weights], which have to stay side by side. A memory of [room] = (from, to) steps is
     * made shorter: the speech model comes with room for a thousand pieces of words, and copies all of it for each piece.
     * [on] hears how far it is. Returns how many weights were squeezed.
     */
    fun pack(model: File, to: File, weights: File, room: Pair<Int, Int>? = null, on: (Float) -> Unit = {}): Int {
        var squeezed = 0
        RandomAccessFile(model, "r").use { f ->
            val r = Reader(f); var known = false
            RandomAccessFile(weights, "rw").use { w ->
                w.setLength(0); val whole = f.length(); to.outputStream().buffered(1 shl 16).use { out ->
                    r.each(0, whole) { field, a, b, _, begin ->
                        if (field == 7) { val g = Graph(f, r, w, weights.name, room) { on(it / whole.toFloat()) }; val m = g.write(a, b); squeezed += g.squeezed; out.write(Message().put(7, m).toByteArray()) }
                        else { if (field == 8) r.each(a, b) { k, x, y, _, _ -> if (k == 1 && r.text(x, y) == MICROSOFT) known = true }; copy(f, begin, b, out) }
                    }
                    if (!known) out.write(Message().put(8, Message().put(1, MICROSOFT).put(2, 1)).toByteArray())
                }
                w.fd.sync()
            }
        }
        return squeezed
    }

    private fun copy(f: RandomAccessFile, a: Long, b: Long, o: OutputStream) { val x = ByteArray(1 shl 16); f.seek(a); var k = b - a; while (k > 0) { val n = f.read(x, 0, minOf(k, x.size.toLong()).toInt()); if (n < 0) throw IOException("the model file is cut short"); o.write(x, 0, n); k -= n } }

    private class Graph(val f: RandomAccessFile, val r: Reader, val w: RandomAccessFile, val beside: String, val room: Pair<Int, Int>?, val on: (Long) -> Unit) {
        var squeezed = 0; private var done = 0L
        private val held = LinkedHashMap<String, Weight>(); private val nodes = ArrayList<Node>()

        fun write(from: Long, to: Long): Message {
            val m = Message(); val ends = HashSet<String>()
            r.each(from, to) { field, a, b, _, begin -> when (field) { 1 -> nodes += node(a, b, begin); 5 -> weight(a, b, begin).let { held[it.name] = it }; 12 -> r.each(a, b) { k, x, y, _, _ -> if (k == 1) ends += r.text(x, y) } } }
            for (n in nodes) for (i in n.ins) held[i]?.let { it.uses++ }
            val turned = nodes.associateWith { n -> held[n.ins.getOrNull(1)]?.takeIf { it.uses == 1 && it.name !in ends && it.kind == FLOAT && it.size == it.dims.fold(4L, Long::times) && it.size > MANY * 4L && fits(n, it) } }
            for (n in nodes) { val x = turned[n]; if (x == null) m.write(r.bytes(n.begin, (n.end - n.begin).toInt())) else bytes(n, x, m) }
            val gone = turned.values.filterNotNull().toSet()
            for (x in held.values) if (x !in gone) { if (x.size < SMALL) m.write(r.bytes(x.begin, (x.end - x.begin).toInt())) else { val at = begin(); copy(f, x.from, x.to, Channel(w)); m.put(5, tensor(x.name, x.kind, x.dims, at, x.size)); done += x.size; on(done) } }
            // Notes on the shapes in between are left out when the memory gets shorter: they would no longer be true, and nobody needs them.
            r.each(from, to) { field, a, b, _, begin -> if (field != 1 && field != 5) { val x = r.bytes(a, (b - a).toInt()); if (field == 11 || field == 12) m.put(field, shorter(x)) else if (field != 13 || room == null) m.write(r.bytes(begin, (b - begin).toInt())) } }
            return m
        }

        private fun node(a: Long, b: Long, begin: Long): Node {
            var op = ""; var name = ""; val ins = ArrayList<String>(); val outs = ArrayList<String>(); var groups = 1L
            r.each(a, b) { k, x, y, _, _ -> when (k) { 1 -> ins += r.text(x, y); 2 -> outs += r.text(x, y); 3 -> name = r.text(x, y); 4 -> op = r.text(x, y); 5 -> { var key = ""; var v = 1L; r.each(x, y) { j, p, q, z, _ -> if (j == 1) key = r.text(p, q) else if (j == 3) v = z }; if (key == "group") groups = v } } }
            return Node(op, name, ins, outs, groups, begin, b)
        }

        private fun weight(a: Long, b: Long, begin: Long): Weight {
            var name = ""; var kind = 0; val dims = ArrayList<Long>(); var p = 0L; var q = 0L
            r.each(a, b) { k, x, y, v, _ -> when (k) { 1 -> if (v < 0) { r.at = x; while (r.at < y) dims += r.varint() } else dims += v; 2 -> kind = v.toInt(); 8 -> name = r.text(x, y); 9 -> { p = x; q = y } } }
            return Weight(name, kind, dims, p, q, begin, b)
        }

        private fun fits(n: Node, x: Weight) = n.op == "MatMul" && x.dims.size == 2 || n.op == "Conv" && x.dims.size == 3 && x.dims[2] == 1L && n.groups == 1L

        /** Where the next weight begins. */
        private fun begin(): Long { val at = (w.length() + PAGE - 1) / PAGE * PAGE; w.setLength(at); w.seek(at); return at }

        private fun tensor(name: String, kind: Int, dims: List<Long>, at: Long, size: Long): Message {
            fun entry(k: String, v: String) = Message().put(1, k).put(2, v)
            return Message().also { m -> dims.forEach { m.put(1, it) } }.put(2, kind.toLong()).put(8, name).put(13, entry("location", beside)).put(13, entry("offset", "$at")).put(13, entry("length", "$size")).put(14, EXTERNAL)
        }

        /** The same multiplication with weights of one byte. A convolution that looks at one step at a time is one too, once the sound lies on its side. */
        private fun bytes(n: Node, x: Weight, m: Message) {
            val conv = n.op == "Conv"; val ins = (if (conv) x.dims[1] else x.dims[0]).toInt(); val outs = (if (conv) x.dims[0] else x.dims[1]).toInt()
            val v = ByteBuffer.wrap(r.bytes(x.from, x.size.toInt())).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); val all = FloatArray(ins * outs).also(v::get)
            val runs = (ins + RUN - 1) / RUN; val small = ByteArray(outs * runs * RUN) { 128.toByte() }; val scales = ByteBuffer.allocate(outs * runs * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (o in 0 until outs) for (k in 0 until runs) {
                val a = k * RUN; val b = minOf(ins, a + RUN); val step = if (conv) 1 else outs; val base = if (conv) o * ins else o; var top = 0f
                for (i in a until b) { val y = all[base + i * step]; if (abs(y) > abs(top)) top = y }
                val s = top / -128f; scales.putFloat(s); if (s == 0f) continue; val back = 1f / s; val at = o * runs * RUN + a
                for (i in a until b) small[at + i - a] = ((all[base + i * step] * back).roundToInt() + 128).coerceIn(0, 255).toByte()
            }
            val q = x.name + "_bytes"; val s = x.name + "_scales"; var at = begin(); w.write(small); m.put(5, tensor(q, 2, listOf(outs.toLong(), runs.toLong(), RUN.toLong()), at, small.size.toLong()))
            at = begin(); w.write(scales.array()); m.put(5, tensor(s, FLOAT, listOf(outs.toLong(), runs.toLong()), at, scales.capacity().toLong()))
            val how = listOf(number("K", ins.toLong()), number("N", outs.toLong()), number("bits", 8), number("block_size", RUN.toLong()), number("accuracy_level", 4)); val out = n.outs.single()
            if (!conv) m.put(1, node("MatMulNBits", n.name + "_bytes", listOf(n.ins[0], q, s), out, how, MICROSOFT)) else {
                val side = numbers("perm", 0, 2, 1); val more = n.ins.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { listOf("", "", it) }.orEmpty()
                m.put(1, node("Transpose", n.name + "_a", listOf(n.ins[0]), out + "_a", listOf(side)))
                m.put(1, node("MatMulNBits", n.name + "_b", listOf(out + "_a", q, s) + more, out + "_b", how, MICROSOFT))
                m.put(1, node("Transpose", n.name + "_c", listOf(out + "_b"), out, listOf(side)))
            }
            squeezed++; done += x.size; on(done)
        }

        /** An input or output that holds what has been written so far, with less room. Both numbers take two bytes. */
        private fun shorter(b: ByteArray): ByteArray {
            val (from, to) = room ?: return b; if (!String(b, Charsets.ISO_8859_1).contains("_self_")) return b
            fun dim(n: Int) = Message().put(1, Message().put(1, n.toLong())).toByteArray()
            val x = dim(from); val y = dim(to); if (x.size != y.size) throw IOException("not a size it can have")
            for (i in 0..b.size - x.size) if (x.indices.all { b[i + it] == x[it] }) return b.copyOf().also { y.copyInto(it, i) }
            return b
        }
    }

    private class Channel(private val w: RandomAccessFile) : OutputStream() { override fun write(b: Int) = w.write(b); override fun write(b: ByteArray, off: Int, len: Int) = w.write(b, off, len) }
}
