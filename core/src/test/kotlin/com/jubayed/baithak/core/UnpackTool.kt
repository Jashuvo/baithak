package com.jubayed.baithak.core

import com.jubayed.baithak.core.io.Bunzip
import com.jubayed.baithak.core.io.Untar
import com.jubayed.baithak.core.speech.SpeechModel
import java.io.File

/** Unpacks a downloaded speech model the way the phone does, and compares it with what tar gave. Args: archive, model id, folder to compare with. */
fun main(a: Array<String>) {
    val m = SpeechModel.of(a[1])!!; val out = File(System.getProperty("java.io.tmpdir"), "unpack-${m.id}"); val t = System.nanoTime()
    Untar.files(Bunzip(File(a[0]).inputStream().buffered(1 shl 16)), { p -> m.pack.archives[0].wanted(p)?.let { File(out, it) } })
    val s = (System.nanoTime() - t) / 1e9
    println("${m.id}: ${"%.1f".format(s)} s, ${"%.1f".format(m.pack.archives[0].bytes / 1e6 / s)} MB of archive a second; " + m.pack.archives[0].keep.joinToString { k -> "$k ${if (File(out, k).readBytes().contentEquals(File(a[2], k).readBytes())) "same" else "DIFFERENT"}" })
    out.deleteRecursively()
}
