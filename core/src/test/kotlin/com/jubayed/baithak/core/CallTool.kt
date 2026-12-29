package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.CallListener
import com.jubayed.baithak.core.audio.Span
import com.jubayed.baithak.core.speech.Silero
import com.jubayed.baithak.core.speech.SpeechModel
import java.io.File
import java.io.PrintStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs a recorded two-sided call through everything the phone does after the sound is in: echo removal, speech
 * cutting, recognition, notes. gradle :core:show -PcoreOnly -Pmain=com.jubayed.baithak.core.CallToolKt -Pargs=call.wav,quick-en
 */
object CallTool {
    /** Engines and models too big for the source: the folder "local" of the project, or where the variables point. */
    val local = generateSequence(File("").absoluteFile) { it.parentFile }.firstOrNull { File(it, "settings.gradle.kts").exists() }.let { File(it, "local") }
    val native = System.getenv("BAITHAK_NATIVE")?.let(::File) ?: File(local, "native")
    val models = System.getenv("BAITHAK_MODELS")?.let(::File) ?: File(local, "models")
    val ready get() = File(native, "silero_vad.onnx").exists()

    fun wav(f: File): ShortArray {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN); b.position(12)
        while (true) { val id = b.int; val n = b.int; if (id == 0x61746164) { val s = b.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); return ShortArray(minOf(n / 2, s.remaining())).also { s.get(it) } }; b.position(b.position() + n) }
    }

    class Heard(val spans: List<Span>, val transcript: List<Utterance>, val listenMs: Long, val wordsMs: Long, val seconds: Float)

    fun hear(stereo: ShortArray, model: SpeechModel, threads: Int = 2, language: String? = null, names: List<String> = emptyList()): Heard {
        val tmp = File.createTempFile("call", ".pcm").apply { delete(); deleteOnExit() }
        val spans = ArrayList<Span>()
        CallAudio(tmp).use { audio ->
            val vad = File(native, "silero_vad.onnx")
            val listener = CallListener(audio, Silero(vad, File(native, "gtcrn.onnx"), 24f), Silero(vad, File(native, "gtcrn.onnx"))) { spans += it }
            val t0 = System.nanoTime(); val part = ShortArray(3200 * 2); var i = 0
            while (i < stereo.size) { val n = minOf(part.size, stereo.size - i); System.arraycopy(stereo, i, part, 0, n); listener.feed(part, n / 2); i += n }
            listener.end()
            val t1 = System.nanoTime(); val out = ArrayList<Utterance>()
            model.open(models, threads, names, language).use { r ->
                for (s in spans.sortedBy { it.from }) { val w = r.words(audio.read(s.who, s.from, s.to)).text; if (w.isNotBlank()) out += Utterance(out.size, s.who, s.from / 16, s.to / 16, w) }
            }
            return Heard(spans, out, (t1 - t0) / 1_000_000, (System.nanoTime() - t1) / 1_000_000, stereo.size / 32_000f)
        }
    }

    /** Words wrong, missing and added, over the words said. */
    fun wer(said: List<String>, heard: List<String>): Double {
        var prev = IntArray(heard.size + 1) { it }
        for (i in said.indices) { val cur = IntArray(heard.size + 1); cur[0] = i + 1; for (j in heard.indices) cur[j + 1] = minOf(prev[j] + (if (said[i] == heard[j]) 0 else 1), prev[j + 1] + 1, cur[j] + 1); prev = cur }
        return prev.last().toDouble() / said.size
    }

    fun said(json: File, who: Who): List<String> = Regex("\"who\": \"(\\w+)\".*?\"text\": \"(.*?)\"", RegexOption.DOT_MATCHES_ALL).findAll(json.readText()).filter { (it.groupValues[1] == "me") == (who == Who.ME) }.flatMap { Text.words(it.groupValues[2]) }.toList()
}

fun main(args: Array<String>) {
    System.setOut(PrintStream(System.out, true, "UTF-8"))
    val f = File(args[0]); val model = SpeechModel.of(args.getOrElse(1) { "quick-en" })!!
    val h = CallTool.hear(CallTool.wav(f), model, args.getOrElse(2) { "2" }.toInt(), args.getOrNull(3))
    if ("-q" !in args) h.transcript.forEach { println("${"%6.1f".format(it.startMs / 1000f)} ${it.who.name.padEnd(4)} ${it.text}") }
    val json = File(f.path + ".json")
    if (json.exists()) for (w in Who.entries) println("$w WER %.1f%%".format(100 * CallTool.wer(CallTool.said(json, w), h.transcript.filter { it.who == w }.flatMap { Text.words(it.text) })))
    println("%.0f s of call: listening %.1f s, words %.1f s (%.3f of real time), %d stretches".format(h.seconds, h.listenMs / 1000f, h.wordsMs / 1000f, h.wordsMs / 1000f / h.seconds, h.spans.size))
    if ("-n" in args) println(Fixtures.show(Engine(CallInfo(Fixtures.tuesday, "Nadia Rahman")).notes(h.transcript)))
}
