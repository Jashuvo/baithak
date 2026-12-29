package com.jubayed.baithak.core

import com.jubayed.baithak.core.audio.Segmenter
import com.jubayed.baithak.core.audio.Span
import com.jubayed.baithak.core.speech.Silero
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.voice.ByVoice
import com.jubayed.baithak.core.voice.VoiceModels
import java.io.File
import java.io.PrintStream

/** One track with several people in it, through the words and the voices, as the app does it. Prints a line for each stretch: from, to, voice, words. Args: model least file… */
fun main(args: Array<String>) {
    System.setOut(PrintStream(System.out, true, "UTF-8")); val model = SpeechModel.of(args[0])!!; val least = args[1].toLong()
    System.getenv("ALIKE")?.let { com.jubayed.baithak.core.voice.Voices.ALIKE = it.toFloat() }; System.getenv("HINT")?.let { com.jubayed.baithak.core.voice.Voices.HINT = it.toFloat() }
    (if (System.getenv("KEEP") != null) object : com.jubayed.baithak.core.speech.Recognizer { override fun words(samples: FloatArray) = error("no words kept"); override fun close() = Unit } else model.open(CallTool.models, 1)).use { r ->
        for (path in args.drop(2)) {
            val x = CallTool.wav(File(path)).let { s -> FloatArray(s.size) { s[it] / 32768f } }; fun read(a: Long, b: Long) = x.copyOfRange(a.toInt(), minOf(b.toInt(), x.size))
            val prep = System.getenv("PREP") ?: "raw"; val tag = System.getenv("TAG") ?: ""
            fun clean(y: FloatArray): FloatArray { val d = com.k2fsa.sherpa.onnx.OnlineSpeechDenoiser(config = com.k2fsa.sherpa.onnx.OnlineSpeechDenoiserConfig(com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig(gtcrn = com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig(File(CallTool.native, "gtcrn.onnx").path), numThreads = 1))); val o = d.run(y, 16_000).samples + d.flush().samples; d.release(); return o.copyOf(y.size) }
            val even = x.copyOf().also { com.jubayed.baithak.core.audio.Leveler().on(it) }; val quiet by lazy { clean(even) }
            val heardAs = when (prep) { "raw", "app" -> x; "level" -> even; "den" -> quiet; "mix" -> FloatArray(x.size) { even[it] * .4f + quiet[it] * .6f }; else -> error(prep) }; fun hear(a: Long, b: Long) = heardAs.copyOfRange(a.toInt(), minOf(b.toInt(), x.size))
            val spans = ArrayList<Span>(); val seg = Segmenter(Who.THEM, Silero(File(CallTool.native, "silero_vad.onnx"), File(CallTool.native, "gtcrn.onnx"))) { spans += it }; if (!File("$path.heard.tsv").exists()) seg.feed(x, x.size); seg.end()
            val t0 = System.nanoTime(); val kept = File("$path.heard.tsv"); val heard = if (kept.exists()) kept.readLines().map { l -> val (a, b, t, w) = l.split('\t'); Span(Who.THEM, a.toLong(), b.toLong()) to com.jubayed.baithak.core.speech.Heard(w, com.jubayed.baithak.core.speech.WordTimes.read(t)) } else spans.map { it to r.words(read(it.from, it.to)) }.also { all -> kept.writeText(all.joinToString("\n") { (s, h) -> "${s.from}\t${s.to}\t${com.jubayed.baithak.core.speech.WordTimes.write(h.starts)}\t${h.text}" }) }; val t1 = System.nanoTime()
            val had = File("$path$tag.turns.tsv").takeIf { System.getenv("KEEP") != null && it.exists() }?.readLines()?.map { l -> val (a, b, v) = l.split('\t'); com.jubayed.baithak.core.voice.Turn(a.toLong(), b.toLong(), v.toInt()) }
            val turns = had ?: VoiceModels.sort(CallTool.models, 1, x.size.toLong(), heard.filter { it.second.text.isNotBlank() }.map { it.first.from / 16 to it.first.to / 16 }, least, if (prep == "app") com.jubayed.baithak.core.audio.Evened(x.size.toLong(), ::read)::read else ::hear)!!; val t2 = System.nanoTime(); val by = ByVoice(turns); val s = x.size / 16_000f
            File("$path$tag.turns.tsv").writeText(turns.joinToString("\n") { "${it.from}\t${it.to}\t${it.voice}" })
            File("$path.said$tag${System.getenv("OUTTAG") ?: ""}.tsv").writeText(heard.flatMap { (span, h) -> by.cut(span.from / 16, span.to / 16, h.text, h.starts) }.joinToString("\n") { "${it.from}\t${it.to}\t${it.voice}\t${it.text}" })
            println("${File(path).name}: ${by.voices.size} voices, words ${"%.3f".format((t1 - t0) / 1e9 / s)} of real time, voices ${"%.3f".format((t2 - t1) / 1e9 / s)}")
        }
    }
}
