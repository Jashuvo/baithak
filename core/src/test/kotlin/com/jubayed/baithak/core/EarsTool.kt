package com.jubayed.baithak.core
import com.jubayed.baithak.core.speech.Silero
import java.io.File
/** For each window of 32 ms how likely it is speech, one a line, and how much of the time the sound had to be cleaned for it. EarsTool out file.wav... */
fun main(a: Array<String>) {
    val vad = File(CallTool.native, "silero_vad.onnx"); val gt = File(CallTool.native, "gtcrn.onnx")
    for (p in a.drop(1)) {
        val x = CallTool.wav(File(p)).let { s -> FloatArray(s.size) { s[it] / 32768f } }; val m = Silero(vad, gt); val t = System.nanoTime(); val c = ArrayList<Float>()
        for (i in 0 until x.size / 512) c += m.chance(x.copyOfRange(i * 512, i * 512 + 512)); c += m.rest().toList()
        println("EARS ${File(p).name} ${"%.2f".format((System.nanoTime() - t) / 1e9 / (x.size / 960_000.0))} s a minute, cleaned ${100 * m.worked / (x.size / 512)}%"); m.close(); File(a[0], File(p).name + ".new").writeText(c.drop(m.lag).joinToString("\n") { "%.3f".format(it) })
    }
}
