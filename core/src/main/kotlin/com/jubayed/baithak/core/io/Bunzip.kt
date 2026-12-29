package com.jubayed.baithak.core.io

import java.io.File
import java.io.IOException
import java.io.InputStream

/** Reads a .bz2 file. Android has no reader of its own for it, and the speech models come that way. */
class Bunzip(private val input: InputStream) : InputStream() {
    private val buf = ByteArray(1 shl 16); private var at = 0; private var end = 0
    private var bits = 0L; private var held = 0
    private var level = 0
    private var tt = IntArray(0)
    private var pos = 0; private var left = 0
    private var runByte = -1; private var runCount = 0; private var repeat = 0
    private var done = false
    private val one = ByteArray(1)

    init { if (bits(8) != 'B'.code || bits(8) != 'Z'.code || bits(8) != 'h'.code) throw IOException("not a bzip2 file"); level = bits(8) - '0'.code; if (level !in 1..9) throw IOException("not a bzip2 file"); tt = IntArray(level * 100_000) }

    private fun bits(n: Int): Int {
        while (held < n) {
            if (at == end) { end = input.read(buf); at = 0; if (end <= 0) throw IOException("the bzip2 file ends too soon") }
            bits = (bits shl 8) or (buf[at++].toLong() and 0xff); held += 8
        }
        held -= n
        return ((bits ushr held) and ((1L shl n) - 1)).toInt()
    }

    private val selectors = ByteArray(18_002)
    private val limit = Array(6) { IntArray(22) }; private val base = Array(6) { IntArray(22) }; private val perm = Array(6) { IntArray(258) }; private val minLen = IntArray(6)

    /** One block: Huffman, move to front, run lengths, then the Burrows-Wheeler order undone. */
    private fun block(): Boolean {
        val magic = (bits(24).toLong() shl 24) or bits(24).toLong()
        if (magic == 0x177245385090L) { bits(16); bits(16); return false }
        if (magic != 0x314159265359L) throw IOException("the bzip2 file is damaged")
        bits(16); bits(16)
        if (bits(1) != 0) throw IOException("an old kind of bzip2 file")
        val origin = bits(24)
        val used = bits(16); val symbols = IntArray(256); var n = 0
        for (i in 0 until 16) if (used and (1 shl (15 - i)) != 0) { val row = bits(16); for (j in 0 until 16) if (row and (1 shl (15 - j)) != 0) symbols[n++] = i * 16 + j }
        val groups = bits(3); val count = bits(15)
        if (n == 0 || groups !in 2..6 || count < 1) throw IOException("the bzip2 file is damaged")
        val order = IntArray(groups) { it }
        for (i in 0 until count) { var j = 0; while (bits(1) == 1) if (++j >= groups) throw IOException("the bzip2 file is damaged"); val v = order[j]; while (j > 0) { order[j] = order[j - 1]; j-- }; order[0] = v; if (i < selectors.size) selectors[i] = v.toByte() }
        val alpha = n + 2
        for (g in 0 until groups) {
            val len = IntArray(alpha); var l = bits(5)
            for (i in 0 until alpha) { while (true) { if (l !in 1..20) throw IOException("the bzip2 file is damaged"); if (bits(1) == 0) break; if (bits(1) == 0) l++ else l-- }; len[i] = l }
            val lo = len.min(); val hi = len.max(); var p = 0
            for (i in lo..hi) for (j in 0 until alpha) if (len[j] == i) perm[g][p++] = j
            val c = IntArray(23); for (x in len) c[x + 1]++
            for (i in 1..22) c[i] += c[i - 1]
            val b = base[g]; val m = limit[g]; b.fill(0); m.fill(Int.MAX_VALUE); var v = 0
            for (i in lo..hi) { v += c[i + 1] - c[i]; m[i] = v - 1; v = v shl 1 }
            for (i in lo + 1..hi) b[i] = ((m[i - 1] + 1) shl 1) - c[i]
            b[lo] = 0; minLen[g] = lo
        }
        val freq = IntArray(256); val front = IntArray(n) { symbols[it] }; val eob = n + 1
        var total = 0; var group = -1; var inGroup = 0; var g = 0; var run = 0; var weight = 1
        while (true) {
            if (inGroup == 0) { if (++group >= count) throw IOException("the bzip2 file is damaged"); inGroup = 50; g = selectors[group].toInt() }
            inGroup--
            var l = minLen[g]; var v = bits(l)
            while (v > limit[g][l]) { if (++l > 20) throw IOException("the bzip2 file is damaged"); v = (v shl 1) or bits(1) }
            val s = perm[g][v - base[g][l]]
            if (s <= 1) { run += weight shl s; weight = weight shl 1; continue }
            if (run > 0) { val b = front[0]; if (total + run > tt.size) throw IOException("the bzip2 file is damaged"); freq[b] += run; java.util.Arrays.fill(tt, total, total + run, b); total += run; run = 0; weight = 1 }
            if (s == eob) break
            val j = s - 1; val b = front[j]; System.arraycopy(front, 0, front, 1, j); front[0] = b
            if (total >= tt.size) throw IOException("the bzip2 file is damaged")
            freq[b]++; tt[total++] = b
        }
        if (origin >= total) throw IOException("the bzip2 file is damaged")
        val start = IntArray(256); var sum = 0
        for (i in 0 until 256) { start[i] = sum; sum += freq[i] }
        for (i in 0 until total) { val j = start[tt[i] and 0xff]++; tt[j] = (tt[j] and 0xff) or (i shl 8) }
        pos = tt[origin] ushr 8; left = total; runCount = 0; runByte = -1
        return true
    }

    override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var n = 0
        while (n < len) {
            if (repeat > 0) { val k = minOf(repeat, len - n); java.util.Arrays.fill(b, off + n, off + n + k, runByte.toByte()); repeat -= k; n += k; if (repeat == 0) { runCount = 0; runByte = -1 }; continue }
            if (left == 0) { if (done || !block()) { done = true; break }; continue }
            val e = tt[pos]; val c = e and 0xff; pos = e ushr 8; left--
            // Four of the same are followed by how many more.
            if (runCount == 4) { repeat = c; if (repeat == 0) { runCount = 0; runByte = -1 }; continue }
            if (c == runByte) runCount++ else { runByte = c; runCount = 1 }
            b[off + n++] = c.toByte()
        }
        return if (n == 0 && done) -1 else n
    }

    override fun close() = input.close()
}

/** Takes the wanted files out of a tar stream. */
object Untar {
    /** [want] gives the place for a path in the archive, or null to pass over it. Nothing is written outside what it gives. */
    fun files(input: InputStream, want: (String) -> File?, step: (Long) -> Unit = {}) {
        val h = ByteArray(512); var long: String? = null; var seen = 0L
        while (true) {
            if (!full(input, h) || h.all { it.toInt() == 0 }) return
            fun text(a: Int, n: Int) = String(h, a, n, Charsets.UTF_8).substringBefore('\u0000').trim()
            val size = text(124, 12).ifEmpty { "0" }.toLong(8); val type = h[156].toInt().toChar()
            val prefix = if (text(257, 5) == "ustar") text(345, 155) else ""
            val name = long ?: (if (prefix.isEmpty()) text(0, 100) else prefix + "/" + text(0, 100)); long = null
            if (type == 'L') { val b = ByteArray(size.toInt()); if (!full(input, b)) return; long = b.decodeToString().substringBefore('\u0000'); skip(input, pad(size)); continue }
            val to = if (type == '0' || h[156].toInt() == 0) want(name) else null
            var left = size
            if (to != null) {
                to.parentFile?.mkdirs(); val b = ByteArray(1 shl 16)
                to.outputStream().use { o -> while (left > 0) { val k = input.read(b, 0, minOf(b.size.toLong(), left).toInt()); if (k < 0) throw IOException("the archive ends too soon"); o.write(b, 0, k); left -= k; seen += k; step(seen) } }
            } else { skip(input, left); seen += left; step(seen) }
            skip(input, pad(size))
        }
    }

    private fun pad(n: Long) = (512 - n % 512) % 512
    private fun full(i: InputStream, b: ByteArray): Boolean { var n = 0; while (n < b.size) { val k = i.read(b, n, b.size - n); if (k < 0) return false; n += k }; return true }
    private fun skip(i: InputStream, n: Long) { var left = n; val b = ByteArray(1 shl 14); while (left > 0) { val k = i.read(b, 0, minOf(b.size.toLong(), left).toInt()); if (k < 0) throw IOException("the archive ends too soon"); left -= k } }
}
