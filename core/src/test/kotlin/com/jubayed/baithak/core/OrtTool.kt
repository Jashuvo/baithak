package com.jubayed.baithak.core

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File

/** What is in a model file, and what its session holds in memory with some options: OrtTool model [options] */
fun main(a: Array<String>) {
    fun mem(k: String) = File("/proc/self/status").readLines().first { it.startsWith(k) }.filter(Char::isDigit).toLong() / 1024
    val env = OrtEnvironment.getEnvironment(); println("ort " + env.version); repeat(2) { System.gc(); Thread.sleep(50) }; val base = mem("VmRSS"); val t = System.nanoTime()
    val o = OrtSession.SessionOptions(); o.setIntraOpNumThreads(2); o.addConfigEntry("mlas.disable_kleidiai", "1")
    for (k in a.drop(1)) when { k == "noarena" -> o.setCPUArenaAllocator(false); k == "nopattern" -> o.setMemoryPatternOptimization(false); k == "noopt" -> o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT); k == "ext" -> o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.EXTENDED_OPT); k.startsWith("save=") -> o.setOptimizedModelFilePath(k.drop(5)); "=" in k -> o.addConfigEntry(k.substringBefore('='), k.substringAfter('=')) }
    val f = File(a[0]); val s = if ("mapped" in a) java.io.RandomAccessFile(f, "r").channel.use { c -> env.createSession(c.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, c.size()), o) } else env.createSession(f.path, o)
    println("open in ${(System.nanoTime() - t) / 1_000_000} ms, most ${mem("VmHWM") - base} MB, now ${mem("VmRSS") - base} MB, of that anonymous ${mem("RssAnon")} MB, from files ${mem("RssFile")} MB")
    if ("show" in a) { for ((k, v) in s.inputInfo) println("in  $k ${v.info}"); for ((k, v) in s.outputInfo) println("out $k ${v.info}"); println(s.metadata.customMetadata) }
}
