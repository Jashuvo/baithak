package com.jubayed.baithak.core.io

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Marks every "MatMulNBits" step of an ONNX model as one that may be reckoned in whole numbers (accuracy level 4).
 * The model file does not say, and the runtime then reckons in fractions. The words came out the same on the test calls,
 * in a third less time.
 */
object Tune {
    private const val OP = "MatMulNBits"
    /** AttributeProto { name: "accuracy_level", i: 4, type: INT } as field 5 of a NodeProto. */
    private val MARK = byteArrayOf(0x2A, 21, 0x0A, 14) + "accuracy_level".toByteArray() + byteArrayOf(0x18, 4, 0xA0.toByte(), 1, 2)

    private class Field(val number: Int, val start: Int, val body: Int, val end: Int)
    private fun fields(b: ByteBuffer, from: Int, to: Int): List<Field> {
        val out = ArrayList<Field>(); var p = from
        fun varint(): Long { var v = 0L; var s = 0; while (true) { val x = b.get(p++).toInt(); v = v or ((x and 0x7f).toLong() shl s); if (x >= 0) return v; s += 7 } }
        while (p < to) { val a = p; val tag = varint().toInt(); var body = p; val end = when (tag and 7) { 0 -> { varint(); p } 1 -> p + 8; 2 -> { val n = varint().toInt(); body = p; p + n } 5 -> p + 4; else -> error("not a model") }; require(end in p..to) { "not a model" }; p = end; out += Field(tag ushr 3, a, body, end) }
        return out
    }
    private fun size(v: Int): Int { var n = 1; var x = v ushr 7; while (x != 0) { n++; x = x ushr 7 }; return n }
    private fun OutputStream.varint(v: Int) { var x = v; while (x and 0x7f.inv() != 0) { write(x and 0x7f or 0x80); x = x ushr 7 }; write(x) }

    /** Writes [from] to [to] with the marks in place. Gives how many steps were marked. */
    fun quick(from: File, to: File): Int = RandomAccessFile(from, "r").use { f ->
        // As a plain ByteBuffer: the mapped one got a duplicate() of its own only in newer versions of Java.
        val b: java.nio.ByteBuffer = f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()); val whole = fields(b, 0, b.limit())
        val graph = whole.first { it.number == 7 }; val inner = fields(b, graph.body, graph.end); val marked = HashSet<Int>()
        for ((i, n) in inner.withIndex()) if (n.number == 1) {
            val parts = fields(b, n.body, n.end); fun text(x: Field, at: Int = x.body) = ByteArray(x.end - at) { b.get(at + it) }.decodeToString()
            if (parts.any { it.number == 4 && it.end - it.body == OP.length && text(it) == OP } && parts.none { it.number == 5 && it.end - it.body < 64 && "accuracy_level" in text(it) }) marked += i
        }
        fun long(i: Int) = inner[i].let { it.end - it.body + MARK.size }
        val length = inner.withIndex().sumOf { (i, n) -> if (i in marked) 1 + size(long(i)) + long(i) else n.end - n.start }
        to.outputStream().buffered(1 shl 16).use { o ->
            val part = ByteArray(1 shl 16); val v = b.duplicate()
            fun copy(a: Int, z: Int) { v.position(a); var left = z - a; while (left > 0) { val n = minOf(left, part.size); v.get(part, 0, n); o.write(part, 0, n); left -= n } }
            for (w in whole) if (w !== graph) copy(w.start, w.end) else {
                o.write(0x3A); o.varint(length)
                for ((i, n) in inner.withIndex()) if (i in marked) { o.write(0x0A); o.varint(long(i)); copy(n.body, n.end); o.write(MARK) } else copy(n.start, n.end)
            }
        }
        marked.size
    }
}
