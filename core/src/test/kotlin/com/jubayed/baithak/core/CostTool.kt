package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.CallListener
import com.jubayed.baithak.core.audio.Evened
import com.jubayed.baithak.core.audio.Span
import com.jubayed.baithak.core.speech.Silero
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.voice.VoiceModels
import java.io.File
import java.lang.management.ManagementFactory

/**
 * What a call costs the phone, part by part: seconds of processor time for each minute of talk, and how much memory is
 * held. CostTool call.wav [threads] [parts: ears words voices]; a mono recording counts as the others' side.
 */
fun main(a: Array<String>) {
    val x = CallTool.wav(File(a[0])).let { w -> val head = File(a[0]).readBytes().copyOfRange(22, 23)[0].toInt(); if (head == 2) w else ShortArray(w.size * 2) { if (it % 2 == 1) w[it / 2] else 0 } }
    val threads = a.getOrElse(1) { "2" }.toInt(); val parts = (a.getOrNull(2) ?: "ears,words,voices").split(',')
    val bean = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean; val minutes = x.size / 2 / 960_000.0
    fun mem(k: String) = File("/proc/self/status").readLines().first { it.startsWith(k) }.filter(Char::isDigit).toLong() / 1024
    fun calm() { repeat(3) { System.gc(); Thread.sleep(60) } }
    fun clear() = runCatching { File("/proc/self/clear_refs").writeText("5") }
    calm(); val base = mem("VmRSS")
    fun part(name: String, work: () -> String) { calm(); clear(); val c = bean.processCpuTime; val t = System.nanoTime(); val said = work(); val cpu = (bean.processCpuTime - c) / 1e9; val s = (System.nanoTime() - t) / 1e9; println("COST %-7s %6.2f s of processor and %6.2f s of waiting per minute of call; at most %4d MB; %s".format(name, cpu / minutes, s / minutes, mem("VmHWM") - base, said)) }
    val tmp = File.createTempFile("cost", ".pcm").apply { delete(); deleteOnExit() }; val spans = ArrayList<Span>()
    CallAudio(tmp).use { audio ->
        val vad = File(CallTool.native, "silero_vad.onnx"); val gt = File(CallTool.native, "gtcrn.onnx")
        part("ears") { val l = CallListener(audio, Silero(vad, gt, 24f), Silero(vad, gt)) { spans += it }; val b = ShortArray(3_200); var i = 0; while (i < x.size) { val n = minOf(b.size, x.size - i); System.arraycopy(x, i, b, 0, n); l.feed(b, n / 2); i += n }; l.end(); calm(); "${spans.size} stretches, ${mem("VmRSS") - base} MB at the end" }
        if ("words" in parts) part("words") { SpeechModel.BEST.open(CallTool.models, threads, emptyList(), null).use { r -> calm(); val up = mem("VmRSS") - base; var n = 0; for (s in spans.sortedBy { it.from }) n += Text.words(r.words(audio.read(s.who, s.from, s.to)).text).size; calm(); "$n words, $up MB once open, ${mem("VmRSS") - base} MB at the end" } }
        if ("voices" in parts) part("voices") { val rows = spans.filter { it.who == Who.THEM }.sortedBy { it.from }.map { it.from / 16 to it.to / 16 }; val even = Evened(audio.frames, { p, q -> audio.read(Who.THEM, p, q) }); val t = VoiceModels.sort(CallTool.models, threads, audio.frames, rows, 2_500, even::read)!!; "${t.map { it.voice }.distinct().size} voices" }
        calm(); println("COST after everything is closed: ${mem("VmRSS") - base} MB")
    }
}
