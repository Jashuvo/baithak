package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.Segmenter
import com.jubayed.baithak.core.audio.Span
import com.jubayed.baithak.core.speech.Silero
import java.io.File

/** How much speech is found in poor copies of a call, held against what is found in the good one. gradle :core:show -PcoreOnly -Pmain=com.jubayed.baithak.core.HearToolKt -Pargs=folder,seconds,name... */
fun main(args: Array<String>) {
    val dir = File(args[0]); val long = args[1].toInt() * 16_000; val vad = File(CallTool.native, "silero_vad.onnx"); val gt = File(CallTool.native, "gtcrn.onnx")
    fun spans(x: ShortArray, clean: Boolean): List<Span> { val out = ArrayList<Span>(); val m = Silero(vad, gt.takeIf { clean }); val s = Segmenter(Who.THEM, m) { out += it }; val f = FloatArray(512); var i = 0; while (i + 512 <= x.size) { for (k in 0 until 512) f[k] = x[i + k] / 32768f; s.feed(f, 512); i += 512 }; s.end(); return out }
    fun mask(s: List<Span>, n: Int) = BooleanArray(n / 160 + 1).also { m -> for (p in s) for (i in (p.from / 160).toInt()..(p.to / 160).toInt()) if (i < m.size) m[i] = true }
    val sum = HashMap<String, FloatArray>()
    for (name in args.drop(2)) {
        fun read(k: String) = CallTool.wav(File(dir, "$name.$k.wav")).let { it.copyOf(minOf(it.size, long)) }
        val good = read("call"); val truth = mask(spans(good, false), good.size)
        for (k in listOf("call", "desk", "far", "bad")) for (c in listOf(false, true)) { val x = read(k); val t0 = System.nanoTime(); val m = mask(spans(x, c), x.size); val t = (System.nanoTime() - t0) / 1e9f; val a = sum.getOrPut("$k ${if (c) "new" else "old"}") { FloatArray(6) }
            for (i in m.indices) if (truth[i]) { a[1]++; if (m[i]) a[0]++ } else { a[3]++; if (m[i]) a[2]++ }; a[4] += t; a[5] += x.size / 16_000f }
    }
    for ((k, a) in sum.toSortedMap()) println("%-9s speech found %3.0f%%, silence taken for speech %3.0f%%, %.4f of real time".format(k, 100 * a[0] / a[1], 100 * a[2] / a[3], a[4] / a[5]))
}
