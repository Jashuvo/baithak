package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.CallListener
import com.jubayed.baithak.core.speech.Silero
import java.io.File
import java.io.RandomAccessFile

/** Plays one call over and over, as a meeting of [minutes], and watches what listening to it costs: LongTool call.wav,vad.onnx,minutes */
fun main(a: Array<String>) {
    val all = RandomAccessFile(a[0], "r").use { f -> val b = ByteArray(f.length().toInt() - 44); f.seek(44); f.readFully(b); ShortArray(b.size / 2) { ((b[it * 2].toInt() and 0xff) or (b[it * 2 + 1].toInt() shl 8)).toShort() } }
    val frames = a[2].toInt() * 60L * 16_000; val file = File.createTempFile("long", ".pcm"); var spans = 0; val s = ShortArray(3_200); var at = 0L; val began = System.nanoTime()
    fun rss() = File("/proc/self/status").readLines().first { it.startsWith("VmRSS") }.filter(Char::isDigit).toLong() / 1024
    CallAudio(file).use { audio ->
        val l = CallListener(audio, Silero(File(a[1])), Silero(File(a[1]))) { spans++ }
        while (at < frames) { for (i in 0 until 1_600) { val k = ((at + i) % (all.size / 2)).toInt(); s[i * 2] = all[k * 2]; s[i * 2 + 1] = all[k * 2 + 1] }; l.feed(s, 1_600); at += 1_600; if (at % (10 * 60 * 16_000) == 0L) { System.gc(); println("${at / 960_000} min: ${rss()} MB, heap ${(Runtime.getRuntime().run { totalMemory() - freeMemory() }) shr 20} MB, $spans stretches, ${(System.nanoTime() - began) / 1_000_000_000} s") } }
        l.end()
    }
    println("file ${file.length() shr 20} MB"); file.delete()
}
