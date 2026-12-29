package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.Leveler
import com.jubayed.baithak.core.speech.SpeechModel
import java.io.File
import java.lang.management.ManagementFactory

/** Writes down recordings whose stretches of speech are known (file.wav.heard.tsv), and how long it took: WerTool models-folder threads out-folder file.wav... */
fun main(a: Array<String>) {
    val bean = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean; val out = File(a[2]).apply { mkdirs() }
    fun mem(k: String) = File("/proc/self/status").readLines().first { it.startsWith(k) }.filter(Char::isDigit).toLong() / 1024
    fun now(s: String) { System.gc(); println("process $s: ${mem("RssAnon")} MB of its own, ${mem("RssFile")} MB from files, heap ${Runtime.getRuntime().totalMemory() shr 20}") }
    now("empty"); SpeechModel.BEST.open(File(a[0]), a[1].toInt()).use { m -> now("open")
        for (p in a.drop(3)) {
            val x = CallTool.wav(File(p)).let { s -> FloatArray(s.size) { s[it] / 32768f } }; Leveler().on(x); val c = bean.processCpuTime; var said = 0L
            val text = File("$p.heard.tsv").readLines().map { it.split('\t') }.joinToString("\n") { (f, t) -> said += t.toLong() - f.toLong(); "$f\t" + m.words(x.copyOfRange(f.toInt(), minOf(t.toInt(), x.size))).text }
            File(out, File(p).name + ".tsv").writeText(text); fun mem(k: String) = File("/proc/self/status").readLines().first { it.startsWith(k) }.filter(Char::isDigit).toLong() / 1024
            println("${File(p).name} ${"%.2f".format((bean.processCpuTime - c) / 1e9 / (said / 960_000.0))} s of processor per minute of speech; most ${mem("VmHWM")} MB, now ${mem("RssAnon")} MB of its own and ${mem("RssFile")} MB from files"); now("then")
        }
    }
}
