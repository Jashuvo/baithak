package com.jubayed.baithak.core.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.jubayed.baithak.core.audio.Fft
import com.jubayed.baithak.core.io.Slim
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cohere Transcribe 2 Nano: an encoder that listens to a whole stretch and a decoder that writes it down piece by piece.
 * It is told that the speech is English, so it can't slip into another language when the sound is poor, which is
 * what the model before it did. Written after sherpa-onnx's export of the model (Apache-2.0).
 */
class Cohere internal constructor(private val dir: File, threads: Int, language: String = "en") : Recognizer {
    private val env = OrtEnvironment.getEnvironment()
    /**
     * Memory goes back to the phone after each stretch and isn't kept for the next one, and a thread that has nothing to do
     * sleeps: both cost a twentieth of the time and save a fifth of the memory and a quarter of the battery.
     */
    private fun open(name: String, threads: Int): OrtSession = OrtSession.SessionOptions().use { o -> o.setIntraOpNumThreads(threads); o.addConfigEntry(PLAIN, "1"); o.addConfigEntry("session.intra_op.allow_spinning", "0"); o.setCPUArenaAllocator(false); o.setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR); env.createSession(File(dir, name).path, o) }
    private val encoder = open(ENCODER, threads); private val decoder = open(DECODER, min(threads, 2))
    private val pieces: Array<String>; private val prompt: LongArray; private val mel = Mel()
    /** Where in the sound the decoder looks while it writes: there when the model file has been given [Looks]. */
    private val looks = Looks.NAMES.filter { it in decoder.outputNames }
    private val wanted = setOf("logits", "out_n_layer_self_k_cache", "out_n_layer_self_v_cache") + looks

    init {
        val ids = HashMap<String, Int>(40_000); File(dir, "tokens.txt").forEachLine { l -> val i = l.lastIndexOf(' '); if (i >= 0) ids[l.substring(0, i)] = l.substring(i + 1).trim().toInt() }
        pieces = Array(ids.size) { "" }; for ((t, i) in ids) pieces[i] = t
        prompt = listOf("▁", "<|startofcontext|>", "<|startoftranscript|>", "<|pnc|>", "<|clean|>", "<|$language|>").map { ids.getValue(it).toLong() }.toLongArray()
    }

    private fun floats(x: FloatArray, vararg shape: Long): OnnxTensor { val b = ByteBuffer.allocateDirect(x.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); b.put(x); b.rewind(); return OnnxTensor.createTensor(env, b, shape) }
    private fun longs(x: LongArray): OnnxTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(x), longArrayOf(1, x.size.toLong()))
    /** What the decoder remembers of what it has written: as long as its file says. */
    private val room = (decoder.inputInfo.getValue("in_n_layer_self_k_cache").info as TensorInfo).shape.also { it[1] = 1 }
    private val silence = FloatArray(room.reduce(Long::times).toInt())

    override fun words(samples: FloatArray): Heard {
        if (samples.size < 1_600) return Heard.NOTHING
        val frames = samples.size / Mel.HOP; val x = mel.of(Sherpa.louder(samples, 200f), frames)
        val out = ArrayList<Int>(); val where = ArrayList<FloatArray>(); var sure = 0.0; var count = 0
        floats(x, 1, Mel.BANDS.toLong(), frames.toLong()).use { m -> encoder.run(mapOf("mel" to m)).use { heard ->
            val k = heard.get("n_layer_cross_k").get() as OnnxTensor; val v = heard.get("n_layer_cross_v").get() as OnnxTensor
            val none = listOf(floats(silence, *room), floats(silence, *room)); var keys = none[0]; var values = none[1]; var before = AutoCloseable { none.forEach { it.close() } }
            var next = prompt; var at = 0L; val most = min(room[3].toInt() - prompt.size, max(32, frames * 12 / 100))
            try {
                while (count <= most) {
                    val t = longs(next); val o = OnnxTensor.createTensor(env, at)
                    val r = try { decoder.run(mapOf("tokens" to t, "in_n_layer_self_k_cache" to keys, "in_n_layer_self_v_cache" to values, "n_layer_cross_k" to k, "n_layer_cross_v" to v, "offset" to o), wanted) } finally { t.close(); o.close() }
                    before.close(); before = r
                    keys = r.get("out_n_layer_self_k_cache").get() as OnnxTensor; values = r.get("out_n_layer_self_v_cache").get() as OnnxTensor
                    val l = (r.get("logits").get() as OnnxTensor).floatBuffer; val n = l.remaining() / next.size; val row = l.position() + (next.size - 1) * n
                    var best = 0; var top = Float.NEGATIVE_INFINITY; for (i in 0 until n) { val a = l.get(row + i); if (a > top) { top = a; best = i } }
                    var sum = 0.0; for (i in 0 until n) sum += exp((l.get(row + i) - top).toDouble()); sure -= ln(sum); count++
                    if (best == END) break
                    if (looks.isNotEmpty()) where += look(r, next.size)
                    out += best; at += next.size; next = longArrayOf(best.toLong())
                }
            } finally { before.close() }
        } }
        val conf = exp(sure / max(1, count)).toFloat()
        val (words, first) = join(out); val text = Sherpa.tidy(words.joinToString(" "), samples.size / 16_000f)
        if (text.isEmpty() || conf < UNSURE) return Heard("", sure = conf)
        val starts = if (where.size != out.size || where.isEmpty()) IntArray(0) else { val path = Looks.path(where); IntArray(words.size) { min(samples.size / 16, path[first[it]] * STEP) } }
        return Heard(text, WordTimes.fit(words, starts, text, samples.size / 16), conf)
    }

    /** What the decoder's best listeners look at as it chooses the next piece: one row over the sound, 80 ms a step. */
    private fun look(r: OrtSession.Result, tokens: Int): FloatArray {
        var sum: FloatArray? = null
        for ((layer, head) in Looks.HEADS) {
            val t = r.get(Looks.NAMES[layer]).orElse(null) as? OnnxTensor ?: continue; val shape = t.info.shape; val long = shape[3].toInt(); val b: FloatBuffer = t.floatBuffer
            val at = b.position() + (head * tokens + tokens - 1) * long; val s = sum ?: FloatArray(long).also { sum = it }; for (i in 0 until long) s[i] += b.get(at + i)
        }
        return sum ?: FloatArray(1)
    }

    /** The pieces put together into words, and which piece each word begins with. Letters outside the alphabet come as single bytes. */
    private fun join(ids: List<Int>): Pair<List<String>, List<Int>> {
        val words = ArrayList<java.io.ByteArrayOutputStream>(); val first = ArrayList<Int>()
        for ((i, id) in ids.withIndex()) {
            val p = pieces[id]; if (p.startsWith("<|") && p.endsWith("|>")) continue
            val byte = if (p.length == 6 && p.startsWith("<0x")) p.substring(3, 5).toIntOrNull(16) else null
            if (byte != null) { if (words.isEmpty()) { words += java.io.ByteArrayOutputStream(); first += i }; words.last().write(byte); continue }
            for ((j, part) in p.split('▁').withIndex()) { if (j > 0 || words.isEmpty()) { if (words.isNotEmpty() && words.last().size() == 0) first[first.lastIndex] = i else { words += java.io.ByteArrayOutputStream(); first += i } }; words.last().write(part.toByteArray()) }
        }
        val keep = words.indices.filter { words[it].size() > 0 }; return keep.map { words[it].toByteArray().decodeToString() } to keep.map { first[it] }
    }

    override fun close() { encoder.close(); decoder.close() }

    /** What it makes of a made-up sound: numbers to hold two builds of the model against each other. */
    private fun probe(): List<FloatArray> {
        val x = FloatArray(24_000) { i -> val t = i / 16_000.0; val pitch = 140 + 40 * sin(5 * t); var v = 0.0; for (h in 1..12) v += sin(2 * PI * pitch * h * t) / h * (1 + sin(9 * t + h)); (v * .05 * (1 + sin(14 * t))).toFloat() }
        val frames = x.size / Mel.HOP; fun all(v: OnnxTensor) = v.floatBuffer.let { b -> FloatArray(b.remaining()).also(b::get) }
        return floats(mel.of(x, frames), 1, Mel.BANDS.toLong(), frames.toLong()).use { m -> encoder.run(mapOf("mel" to m)).use { heard ->
            val k = heard.get("n_layer_cross_k").get() as OnnxTensor; val v = heard.get("n_layer_cross_v").get() as OnnxTensor; val a = floats(silence, *room); val b = floats(silence, *room); val t = longs(prompt); val o = OnnxTensor.createTensor(env, 0L)
            try { decoder.run(mapOf("tokens" to t, "in_n_layer_self_k_cache" to a, "in_n_layer_self_v_cache" to b, "n_layer_cross_k" to k, "n_layer_cross_v" to v, "offset" to o), setOf("logits")).use { r -> listOf(all(k), all(v), all(r.get("logits").get() as OnnxTensor)) } } finally { listOf(a, b, t, o).forEach { it.close() } }
        } }
    }

    companion object {
        /** A model file longer than this still is as it was published. */
        private const val LUMP = 50L shl 20
        private const val SPACE = 700L shl 20
        /** What tells that the packed model did not agree with the published one on this phone. */
        private const val KEPT = "as-published"
        /** How alike the two have to be; on three kinds of processor they came to .998 or more. */
        private const val ALIKE = .985
        /** Whether this processor can multiply bytes four at a time. Without it the packed model would be slower. */
        private val quick: Boolean get() = runCatching { File("/proc/cpuinfo").readText().let { "Features" !in it || "asimddp" in it } }.getOrDefault(false)

        /** Whether the model in [dir] could still be packed smaller. */
        fun canSlim(dir: File) = File(dir, ENCODER).length() > LUMP && !File(dir, KEPT).exists() && dir.usableSpace > SPACE && quick

        /**
         * Packs the model in [dir] smaller (see [Slim]), and puts it in the place of the published one once both have given
         * the same answer to the same sound on this very phone. Takes some seconds. True when it is now the small one.
         */
        fun slim(dir: File, on: (Float) -> Unit = {}): Boolean {
            if (!canSlim(dir)) return false
            val to = File(dir, "small"); to.deleteRecursively(); to.mkdirs()
            try {
                Slim.pack(File(dir, ENCODER), File(to, ENCODER), File(to, "$ENCODER.weights")) { on(it * .5f) }; Slim.pack(File(dir, DECODER), File(to, DECODER), File(to, "$DECODER.weights"), 1024 to ROOM) { on(.5f + it * .2f) }
                File(dir, "tokens.txt").copyTo(File(to, "tokens.txt"), true)
                val a = Cohere(dir, 2).use { it.probe() }; on(.85f); val b = Cohere(to, 2).use { it.probe() }; on(1f)
                if (a.indices.any { alike(a[it], b[it]) < ALIKE }) { File(dir, KEPT).writeText("${a.indices.map { alike(a[it], b[it]) }}"); return false }
                // The weights go first: until the descriptions follow, the published files are whole.
                for (n in listOf("$ENCODER.weights", "$DECODER.weights", DECODER, ENCODER)) Files.move(File(to, n).toPath(), File(dir, n).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                return true
            } finally { to.deleteRecursively() }
        }

        internal fun alike(a: FloatArray, b: FloatArray): Double { if (a.size != b.size) return 0.0; var x = 0.0; var y = 0.0; var z = 0.0; for (i in a.indices) { x += a[i].toDouble() * b[i]; y += a[i].toDouble() * a[i]; z += b[i].toDouble() * b[i] }; return x / sqrt(max(1e-30, y * z)) }

        /** Room for what is written of one stretch: the longest one, of twenty seconds, holds at most 240 pieces of words. */
        private const val ROOM = 256
        /** ONNX Runtime's newest path for ARM (KleidiAI) gave a wrong result for this model on an imitated processor with SME, and the older one a right result. Same as in voice/Engines. */
        const val PLAIN = "mlas.disable_kleidiai"
        const val ENCODER = "cohere-encoder.int8.onnx"; const val DECODER = "cohere-decoder.int8.onnx"
        private const val END = 3
        /** One step of what the encoder gives, in milliseconds. */
        private const val STEP = 80
        /** Below this it was guessing at noise. */
        private const val UNSURE = .42f
    }
}

/**
 * When a word was said can be read off where the decoder looks in the sound as it writes the word. The model file keeps
 * that to itself; naming those numbers as results, in [show], is a line put at the end of the file.
 */
object Looks {
    internal val NAMES = List(4) { "/layers.$it/Softmax_1_output_0" }
    /** The listeners that point most closely at the word being written, by layer: within 40 to 80 ms of another model's clock on six stretches of real calls. */
    internal val HEADS = listOf(3 to 6, 2 to 3, 2 to 2, 3 to 0)

    private fun field(n: Int, b: ByteArray): ByteArray { var out = byteArrayOf((n shl 3 or 2).toByte()); var x = b.size; while (x > 127) { out += (x and 127 or 128).toByte(); x = x ushr 7 }; return out + x.toByte() + b }
    /** ModelProto { graph { output { name } ... } }: a second "graph" in a file is added to the first one by whoever reads it. */
    private val line = field(7, NAMES.map { field(12, field(1, it.toByteArray())) }.reduce(ByteArray::plus))

    fun show(model: File) = RandomAccessFile(model, "rw").use { f ->
        val end = ByteArray(line.size); if (f.length() < end.size) return@use
        f.seek(f.length() - end.size); f.readFully(end); if (!end.contentEquals(line)) { f.seek(f.length()); f.write(line) }
    }

    /** The steps in the sound that the pieces belong to, one for each, never going back: the way through [rows] that sees most. */
    internal fun path(rows: List<FloatArray>): IntArray {
        val n = rows.size; val w = rows[0].size; val from = Array(n) { ShortArray(w) }; var best = FloatArray(w)
        for (i in 0 until n) {
            val now = FloatArray(w); var top = Float.NEGATIVE_INFINITY; var at = 0
            for (t in 0 until w) { val b = if (i == 0) (if (t == 0) 0f else Float.NEGATIVE_INFINITY) else best[t]; val c = if (i == 0) 0f else b; if (c > top) { top = c; at = t }; now[t] = top + ln(rows[i][t] + 1e-4f); from[i][t] = at.toShort() }
            best = now
        }
        val out = IntArray(n); var t = best.indices.maxByOrNull { best[it] } ?: 0
        for (i in n - 1 downTo 0) { out[i] = t; t = from[i][t].toInt() }
        return out
    }
}

/** The picture of sound that the model was taught with: 128 bands, 100 columns a second, each band brought to the same spread. */
internal class Mel {
    private val fft = Fft(SIZE); private val window = FloatArray(SIZE).also { w -> val pad = (SIZE - WIN) / 2; for (i in 0 until WIN) w[pad + i] = (.5 - .5 * cos(2 * PI * i / (WIN - 1))).toFloat() }
    private val first = IntArray(BANDS); private val weights: Array<FloatArray>

    init {
        fun mel(hz: Double) = if (hz < 1000) hz * 3 / 200 else 15 + ln(hz / 1000) * 27 / ln(6.4)
        fun hz(mel: Double) = if (mel < 15) mel * 200 / 3 else 1000 * exp((mel - 15) * ln(6.4) / 27)
        val step = mel(8000.0) / (BANDS + 1)
        weights = Array(BANDS) { b ->
            val l = hz(b * step); val c = hz((b + 1) * step); val r = hz((b + 2) * step)
            val all = FloatArray(SIZE / 2 + 1) { val f = it * 16_000.0 / SIZE; (max(0.0, min((f - l) / (c - l), (r - f) / (r - c))) * 2 / (r - l)).toFloat() }
            val a = all.indexOfFirst { it > 0 }; if (a < 0) FloatArray(0) else { first[b] = a; all.copyOfRange(a, all.indexOfLast { it > 0 } + 1) }
        }
    }

    /** Log loudness in each band, [frames] columns, row by row: before they are brought to the same spread. */
    fun raw(x: FloatArray, frames: Int): FloatArray {
        val out = FloatArray(BANDS * frames); val re = FloatArray(SIZE); val im = FloatArray(SIZE); val power = FloatArray(SIZE / 2 + 1)
        fun at(i: Int) = if (i < 0 || i >= x.size) 0f else if (i == 0) x[0] else x[i] - .97f * x[i - 1]
        for (t in 0 until frames) {
            val from = t * HOP - SIZE / 2; for (i in 0 until SIZE) { re[i] = if (window[i] == 0f) 0f else at(from + i) * window[i]; im[i] = 0f }
            fft.forward(re, im); for (i in power.indices) power[i] = re[i] * re[i] + im[i] * im[i]
            for (b in 0 until BANDS) { val w = weights[b]; var s = 0f; for (i in w.indices) s += w[i] * power[first[b] + i]; out[b * frames + t] = ln(s + GUARD) }
        }
        return out
    }

    fun of(x: FloatArray, frames: Int): FloatArray {
        val m = raw(x, frames)
        for (b in 0 until BANDS) { val at = b * frames; var sum = 0.0; for (t in 0 until frames) sum += m[at + t]; val mean = sum / frames; var v = 0.0; for (t in 0 until frames) { val d = m[at + t] - mean; v += d * d }; val k = 1 / (sqrt(v / max(1, frames - 1)) + 1e-5); for (t in 0 until frames) m[at + t] = ((m[at + t] - mean) * k).toFloat() }
        return m
    }

    companion object { const val BANDS = 128; const val HOP = 160; private const val SIZE = 512; private const val WIN = 400; private const val GUARD = 1f / (1 shl 24) }
}
