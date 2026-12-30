package com.jubayed.baithak.core.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.jubayed.baithak.core.speech.Archive
import com.jubayed.baithak.core.speech.Pack
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** The two models that tell voices apart, 145 MB on the phone. They run once, after a call, one after the other. */
object VoiceModels {
    private const val TALK = "nemotron-3-diarization.int8.onnx"; private const val PRINT = "nemo_en_titanet_small.onnx"
    private const val RELEASES = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
    const val LICENCE = "NVIDIA Nemotron 3 Diarization, OpenMDW 1.1; NVIDIA TitaNet Small, Apache 2.0"
    val pack = Pack("voices", 145, listOf(
        Archive("$RELEASES/speaker-segmentation-models/sherpa-onnx-nemotron-3-diarization-int8-2026-12-21.tar.bz2", 67_813_246L, "cbc655c4bead88b20d4b229b84db6084631a1699170d3c8c5ea38bfa3e5ccf53", "sherpa-onnx-nemotron-3-diarization-int8-2026-12-21", listOf(TALK)),
        Archive("$RELEASES/speaker-recongition-models/nemo_en_titanet_small.onnx", 40_257_283L, "ad4a1802485d8b34c722d2a9d04249662f2ece5d28a7a039063ca22f515a789e", null, listOf(PRINT)),
    ))

    fun talk(root: File, threads: Int): TalkNet = OrtTalk(File(root, "${pack.id}/$TALK"), threads)
    fun print(root: File, threads: Int): VoicePrint = SherpaPrint(File(root, "${pack.id}/$PRINT"), threads)

    /** Who talks when in a recording of [length] samples, voices numbered from 0; null when [step] stopped it. [spoken] is where words were heard, in ms. A voice heard for less than [least] ms in all counts as a slip and goes to the nearest other. */
    fun sort(root: File, threads: Int, length: Long, spoken: List<Pair<Long, Long>>, least: Long, read: (Long, Long) -> FloatArray, most: Int = Int.MAX_VALUE, kept: File? = null, step: (Float) -> Boolean = { true }): List<Turn>? {
        // The longer half of the work is written down, so that it is not done twice when the phone stops the app in between.
        val had = kept?.takeIf { it.exists() }?.let { f -> runCatching { f.readLines().filter(String::isNotEmpty).map { l -> val (a, b, v) = l.split(' '); Turn(a.toLong(), b.toLong(), v.toInt()) } }.getOrNull() }
        val turns = had ?: talk(root, threads).use { Talkers(it).turns(length, read) { p -> step(p * .7f) } }?.also { l -> kept?.let { f -> f.parentFile?.mkdirs(); val part = File(f.path + ".part"); part.writeText(l.joinToString("\n") { t -> "${t.from} ${t.to} ${t.voice}" }); part.renameTo(f) } } ?: return null
        return print(root, threads).use { Voices.sort(turns, spoken, it, least, read, most) { p -> step(.7f + p * .3f) } }
    }
}

private class OrtTalk(model: File, threads: Int) : TalkNet {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { o -> o.setIntraOpNumThreads(threads); o.addConfigEntry("mlas.disable_kleidiai", "1"); env.createSession(model.path, o) }

    private fun tensor(x: FloatArray, n: Int, vararg shape: Long): OnnxTensor {
        val b = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); b.put(x, 0, n); b.rewind(); return OnnxTensor.createTensor(env, b, shape)
    }
    private fun floats(t: OnnxTensor): FloatArray { val b: FloatBuffer = t.floatBuffer; return FloatArray(b.remaining()).also { b.get(it) } }

    override fun run(audio: FloatArray, valid: Int, context: FloatArray, rows: Int): TalkNet.Answer {
        val given = mapOf(
            "frontend/preemphasized" to tensor(audio, audio.size, 1, audio.size.toLong()), "chunk_mel_length" to OnnxTensor.createTensor(env, valid.toLong()),
            "context_embeds" to tensor(context, rows * TalkNet.HIDDEN, 1, rows.toLong(), TalkNet.HIDDEN.toLong()), "context_length" to OnnxTensor.createTensor(env, rows.toLong()),
        )
        try { session.run(given).use { r -> return TalkNet.Answer(floats(r.get("logits").get() as OnnxTensor), floats(r.get("embeds").get() as OnnxTensor), floats(r.get("silence").get() as OnnxTensor)) } } finally { given.values.forEach { it.close() } }
    }
    override fun close() = session.close()
}

private class SherpaPrint(model: File, threads: Int) : VoicePrint {
    private val net = SpeakerEmbeddingExtractor(config = SpeakerEmbeddingExtractorConfig(model = model.path, numThreads = threads, debug = false, provider = "cpu"))
    override fun of(samples: FloatArray): FloatArray? {
        val s = net.createStream()
        try { s.acceptWaveform(samples, 16_000); s.inputFinished(); return if (net.isReady(s)) net.compute(s) else null } finally { s.release() }
    }
    override fun close() = net.release()
}
