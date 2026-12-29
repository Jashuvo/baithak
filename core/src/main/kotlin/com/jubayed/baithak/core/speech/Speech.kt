package com.jubayed.baithak.core.speech

import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.audio.FloatRing
import com.jubayed.baithak.core.audio.Leveler
import com.jubayed.baithak.core.audio.SpeechMeter
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiserConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/** Turns a stretch of speech (16 kHz mono) into words. One at a time; not for two threads at once. */
interface Recognizer : AutoCloseable {
    fun words(samples: FloatArray): Heard
}

/** What was heard: the text, and for each of its words (parted by spaces) when it began, in milliseconds. No times when the model gives none. */
class Heard(val text: String, val starts: IntArray = IntArray(0), /** How sure the model was, 0 to 1; 1 when it does not say. */ val sure: Float = 1f) {
    companion object { val NOTHING = Heard("") }
}

/** One file to fetch: where it is, how long it is, and its SHA-256, so a wrong or cut file is never used. Without a [folder] it is no archive but the one file in [keep]. */
data class Archive(val url: String, val bytes: Long, val sha256: String, val folder: String?, val keep: List<String>) {
    /** Where a path inside the archive belongs, under the model's own folder, or null for a file that is not needed. */
    fun wanted(path: String): String? = path.removePrefix("./").removePrefix("$folder/").takeIf { it in keep }
}

/** Files that belong together and are fetched together, in a folder named [id]. */
class Pack(val id: String, val diskMb: Int, val archives: List<Archive>) {
    val bytes = archives.sumOf { it.bytes }
    val files = archives.flatMap { it.keep }
    /** Whether every file of it is in [root]. */
    fun isIn(root: File): Boolean = files.all { File(root, "$id/$it").length() > 0 }
}

/** A speech model the app can use. */
enum class SpeechModel(
    val id: String, val title: String, val hears: String, diskMb: Int, val ramMb: Int, val licence: String, archive: Archive,
) {
    /**
     * Cohere's Transcribe 2 Nano, 450 million parameters. It knows that it hears English. On ten real calls made to
     * sound as if they came from a loudspeaker across a room it made a third fewer mistakes than [SMALL].
     */
    BEST(
        "clear-en", "English", "English", 911, 900, "Cohere Transcribe 2 Nano, Apache 2.0",
        Archive(
            "$RELEASES/sherpa-onnx-cohere-transcribe-2.0-nano-int8.tar.bz2", CLEAR_BYTES, CLEAR_SHA,
            "sherpa-onnx-cohere-transcribe-2.0-nano-int8", listOf(Cohere.ENCODER, Cohere.DECODER, "tokens.txt"),
        ),
    ),
    /**
     * Parakeet TDT with 600 million parameters, squeezed by Moondream to about one and a half bits each. On ten real
     * company calls with mixed accents it made 30% fewer mistakes than [QUICK]. But it knows 25 languages, and slips into
     * others when the sound is poor.
     */
    SMALL(
        "best-en", "English, smaller", "English", 380, 750, "Moondream Parakeet Redux, after NVIDIA Parakeet TDT 0.6B v3, CC BY 4.0",
        Archive(
            "$RELEASES/sherpa-onnx-nemo-parakeet-tdt-0.6b-redux-int4.tar.bz2", BEST_BYTES, BEST_SHA,
            "sherpa-onnx-nemo-parakeet-tdt-0.6b-redux-int4", listOf("encoder.int4.onnx", "encoder.int4.weights", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"),
        ),
    ),
    /** NVIDIA's Parakeet TDT, 110 million parameters. Small, quick, writes its own commas and capitals. English alone. */
    QUICK(
        "quick-en", "English, for an older phone", "English", 131, 320, "NVIDIA Parakeet TDT 110M, CC BY 4.0",
        Archive(
            "$RELEASES/sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8.tar.bz2", QUICK_BYTES, QUICK_SHA,
            "sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8", listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"),
        ),
    ),
    /** Reson8's Rumble-2-Flash, half a billion parameters. Bangla and English in one call, with commas and full stops. */
    BOTH(
        "bangla-en", "Bangla and English", "Bangla, English and 40 more", 629, 1_250, "Reson8 Rumble-2-Flash, Apache 2.0",
        Archive(
            "$RELEASES/sherpa-onnx-rumble-2-flash-int8-2026-12-04.tar.bz2", BOTH_BYTES, BOTH_SHA,
            "sherpa-onnx-rumble-2-flash-int8-2026-12-04", listOf("conv_frontend.onnx", "encoder.int8.onnx", "decoder.int8.onnx", "tokenizer/vocab.json", "tokenizer/merges.txt", "tokenizer/tokenizer_config.json", "tokenizer/added_tokens.json"),
        ),
    );

    val pack = Pack(id, diskMb, listOf(archive))
    fun isIn(root: File): Boolean = pack.isIn(root)

    /** [names] are words the caller hopes to see spelt right; the larger model listens for them. */
    fun open(root: File, threads: Int, names: List<String> = emptyList(), language: String? = null): Recognizer = if (this == BEST) Cohere(File(root, id), threads) else Sherpa(this, File(root, id), threads, names, language)

    /** Whether this one could take less of the phone, and less work: see [Cohere.slim]. */
    fun canSlim(root: File) = this == BEST && Cohere.canSlim(File(root, id))
    fun slim(root: File, on: (Float) -> Unit = {}) = this == BEST && Cohere.slim(File(root, id), on)

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

private const val RELEASES = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"
private const val CLEAR_BYTES = 515_904_224L
private const val CLEAR_SHA = "9ebcb7a6e2717f685111d515e39e872bc54e9c2bd45c2b16a52e8b619b9cafb3"
private const val BEST_BYTES = 182_245_740L
private const val BEST_SHA = "0cc7fa4710d239af90ef0970e36e7fb3c217b5d9191e3592459121e4e2ef5bfe"
private const val QUICK_BYTES = 108_035_095L
private const val QUICK_SHA = "f628312e9fdf8686374cb01a69425c41732529d540860311f16f37cbc32cfe9b"
private const val BOTH_BYTES = 559_668_201L
private const val BOTH_SHA = "c79f486d5a042af4c1ab7b53e481422fa7692a02a5f3bc8985e2c984439d1c41"

internal class Sherpa(private val model: SpeechModel, dir: File, threads: Int, names: List<String>, private val language: String?) : Recognizer {
    private fun f(dir: File, n: String) = File(dir, n).path

    private val engine = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = if (model == SpeechModel.QUICK) 80 else 128),
            modelConfig = when (model) {
                SpeechModel.BEST, SpeechModel.SMALL, SpeechModel.QUICK -> OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(f(dir, if (model == SpeechModel.SMALL) "encoder.int4.onnx" else "encoder.int8.onnx"), f(dir, "decoder.int8.onnx"), f(dir, "joiner.int8.onnx")),
                    tokens = f(dir, "tokens.txt"), modelType = "nemo_transducer", numThreads = threads,
                )
                SpeechModel.BOTH -> OfflineModelConfig(
                    qwen3Asr = OfflineQwen3AsrModelConfig(
                        convFrontend = f(dir, "conv_frontend.onnx"), encoder = f(dir, "encoder.int8.onnx"), decoder = f(dir, "decoder.int8.onnx"),
                        tokenizer = f(dir, "tokenizer"), maxNewTokens = 256, hotwords = names.filter { '<' !in it && '|' !in it }.joinToString(" "),
                    ),
                    numThreads = threads,
                )
            },
        ),
    )

    override fun words(samples: FloatArray): Heard {
        val stream = engine.createStream()
        try {
            if (language != null && model == SpeechModel.BOTH) stream.setOption("language", language)
            stream.acceptWaveform(louder(samples), 16_000)
            engine.decode(stream)
            val got = engine.getResult(stream); val text = tidy(got.text, samples.size / 16_000f).let { if (language == BANGLA) banglaScript(it) else it }
            return Heard(text, WordTimes.of(text, got.tokens, got.timestamps, samples.size / 16))
        } finally { stream.release() }
    }

    override fun close() = engine.release()

    companion object {
        /** A faint voice brought up to a normal loudness. A caller at a fiftieth of it cost [SpeechModel.SMALL] twice the mistakes before. */
        fun louder(x: FloatArray, most: Float = 200f): FloatArray {
            if (x.isEmpty()) return x
            // The loudness that all but the loudest half percent stay under, so that one click does not count.
            val steps = IntArray(1024); for (v in x) steps[(abs(v) * 1023).toInt().coerceAtMost(1023)]++
            var left = x.size / 200; var i = 1023; while (i > 0 && left >= steps[i]) { left -= steps[i]; i-- }
            val fine = if (i > 3) (i + 1) / 1023f else { var m = 0f; val cut = (i + 1) / 1023f; for (v in x) { val a = abs(v); if (a <= cut && a > m) m = a }; m }
            val gain = (.5f / (fine + 1e-6f)).coerceAtMost(most)
            return if (gain in .8f..1.25f) x else FloatArray(x.size) { (x[it] * gain).coerceIn(-1f, 1f) }
        }

        private val TAG = Regex("^\\s*language\\s+[A-Za-z]+[\\s।.,]*")
        /** What the larger model is told to expect. It still writes English speech in English, which makes this right for mixed calls. */
        const val BANGLA = "Bengali"

        /**
         * Now and then the model writes Bangla speech in Hindi letters. The two scripts sit side by side in Unicode
         * in the same order, so the letters can be moved across one by one.
         */
        fun banglaScript(s: String): String = if (s.none { it in '\u0900'..'\u0963' || it in '\u0966'..'\u097F' }) s else Text.nfc(buildString(s.length) {
            for (c in s) append(when (c) {
                '।', '॥' -> c
                'व' -> 'ব'; 'ळ' -> 'ল'; 'ॉ', 'ॊ' -> 'ো'; 'ऑ', 'ऒ' -> 'ও'; 'ॅ', 'ॆ' -> 'ে'; 'ऍ', 'ऎ' -> 'এ'; 'ऩ' -> 'ন'; 'ऱ' -> 'র'; 'ऽ' -> '\''; 'ॐ' -> 'ও'
                in '\u0900'..'\u097F' -> c + 0x80
                else -> c
            })
        })

        private val SPECIAL = Regex("<\\|?[^>|]{1,24}\\|?>")

        /** The language tag taken off, and a run of the same words cut: a sign of a model that lost its way in noise. */
        fun tidy(raw: String, seconds: Float): String {
            val text = Text.nfc(raw).replace(TAG, "").replace(SPECIAL, "").trim()
            val words = text.split(' ')
            for (n in 1..6) {
                var i = 0
                while (i + n * 4 <= words.size) {
                    val unit = words.subList(i, i + n)
                    if ((1..3).all { words.subList(i + n * it, i + n * (it + 1)) == unit }) return words.subList(0, i + n).joinToString(" ")
                    i++
                }
            }
            // Nobody says nine words in a second.
            return if (words.size > 9 * seconds + 6) "" else text
        }
    }
}

/**
 * Finds speech, in poor sound too. Silero's meter alone hears nothing at all in a voice that is faint and comes with
 * the room around it, so the sound is first made even in loudness ([Leveler]) and then cleaned of noise by GTCRN, a
 * network of half a megabyte. On calls played from a phone's loudspeaker across a room it went from none of the speech
 * found to over 95%. Only the meter hears the cleaned sound: the speech models were trained on noise and do better
 * without. Both networks come inside the app. [most] is how many decibels a faint voice may be turned up.
 *
 * Cleaning is twenty times the work of the meter, and a clear line needs none. So it sleeps until there is sound that
 * the meter makes nothing of, then goes over the last moments again and stays awake while that goes on. On ten calls
 * taken from the line it is at work a sixth of the time, and finds the same speech but for two parts in a thousand.
 */
class Silero(model: File, cleaner: File? = null, most: Float = 45f) : SpeechMeter {
    private fun meter(m: File) = Vad(config = VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = m.path, windowSize = SIZE), sampleRate = 16_000, numThreads = 1))
    private val plain = meter(model)
    private val clean = cleaner?.let { OnlineSpeechDenoiser(config = OnlineSpeechDenoiserConfig(OfflineSpeechDenoiserModelConfig(gtcrn = OfflineSpeechDenoiserGtcrnModelConfig(it.path), numThreads = 1))) }
    private val after = if (clean == null) null else meter(model); private val level = Leveler(most)
    override val lag = if (clean == null) 0 else LAG
    /** The last windows, made even, and what is known of each so far. */
    private val heard = Array(if (clean == null) 0 else BACK) { FloatArray(SIZE) }; private val chance = FloatArray(BACK); private var n = 0L
    private val cleaned = FloatRing(8_192); private val out = FloatArray(SIZE)
    /** How many of the last [LONG] windows had each loudness, in decibels: the quiet tenth of them is what this line sounds like when nobody talks. */
    private val loud = IntArray(100); private val louds = IntArray(LONG); private var floor = 99; private var told = 0L
    private var doubts = 0; private var awake = 0; private var still = 0; private var closed = false
    /** How many windows were cleaned, of how many. */
    var worked = 0L; private set

    override fun chance(window: FloatArray): Float {
        if (clean == null) return plain.compute(window)
        val i = (n % BACK).toInt(); val x = heard[i]; window.copyInto(x)
        still = if (window.all { it < STILL && it > -STILL }) still + 1 else 0
        // Most of a call one side is still, and a line with nothing on it needs no ears.
        if (still > QUIET) { x.fill(0f); chance[i] = 0f; awake = 0; doubts = doubts shl 1 } else {
            level.on(x); chance[i] = plain.compute(x); var e = 1e-10f; for (v in x) e += v * v; val db = (-10 * log10(e / SIZE)).toInt().coerceIn(0, 99)
            val at = (told % LONG).toInt(); if (told >= LONG) loud[louds[at]]--; louds[at] = db; loud[db]++; told++
            if (told % 8 == 0L || told < 8) { var left = loud.sum() / 10; floor = 99; while (floor > 0 && left >= loud[floor]) left -= loud[floor--] }
            doubts = (doubts shl 1) or (if (chance[i] < SURE && db < floor - RISE && db < FAINT) 1 else 0)
            if (Integer.bitCount(doubts and RECENT) >= 3) { if (awake == 0) wake(); awake = HOLD }
            if (awake > 0) { clean(n); awake-- }
        }
        n++; return if (n > LAG) chance[((n - 1 - LAG) % BACK).toInt()] else 0f
    }

    /** Goes over the moments before this one, so that the beginning of what was faint is not lost. */
    private fun wake() { clean!!.reset(); after!!.reset(); cleaned.pull(FloatArray(cleaned.size), cleaned.size); for (k in maxOf(0, n - BACK + 1) until n) clean(k) }
    private fun clean(k: Long) {
        val y = clean!!.run(heard[(k % BACK).toInt()], 16_000).samples; cleaned.push(y, y.size); worked++; if (cleaned.size < SIZE) return
        // What comes out was said [BEHIND] windows ago. The meter that heard it plain may be the surer one.
        cleaned.pull(out, SIZE); val p = after!!.compute(out); val j = k - BEHIND; if (j >= 0 && j > n - BACK) { val at = (j % BACK).toInt(); chance[at] = max(chance[at], p) }
    }

    override fun rest(): FloatArray = if (clean == null) FloatArray(0) else FloatArray(minOf(LAG.toLong(), n).toInt()).also { r -> for (k in r.indices) r[k] = chance[((n - r.size + k) % BACK).toInt()] }
    override fun close() { if (closed) return; closed = true; plain.release(); after?.release(); clean?.release() }

    private companion object {
        const val SIZE = 512; const val LAG = 12; const val BACK = 32; const val BEHIND = 2; const val STILL = 1.5e-4f; const val QUIET = 12
        const val LONG = 300; const val SURE = .5f; const val RISE = 6; const val FAINT = 45; const val RECENT = 0x7ff; const val HOLD = 150
    }
}
