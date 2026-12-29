package com.jubayed.baithak.work

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import com.jubayed.baithak.core.audio.Resampler
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteOrder
import kotlin.math.abs

/** Sound in and out of files, with the phone's own codecs. */
object Sound {
    private const val RATE = 16_000

    /** Packs a call's raw sound to about 14 MB an hour, both sides still apart. */
    fun pack(raw: File, to: File): Boolean {
        val tmp = File(to.path + ".part")
        for (kind in listOf(MediaFormat.MIMETYPE_AUDIO_OPUS, MediaFormat.MIMETYPE_AUDIO_AAC)) try { encode(raw, tmp, kind); if (tmp.length() > 0) { to.delete(); if (tmp.renameTo(to)) return true } } catch (e: Exception) { android.util.Log.w("Baithak", "packing as $kind: $e"); tmp.delete() }
        return false
    }

    private fun encode(raw: File, to: File, kind: String) {
        val opus = kind == MediaFormat.MIMETYPE_AUDIO_OPUS
        val f = MediaFormat.createAudioFormat(kind, RATE, 2).apply { setInteger(MediaFormat.KEY_BIT_RATE, if (opus) 32_000 else 48_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384); if (!opus) setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC) }
        val codec = MediaCodec.createEncoderByType(kind); var muxer: MediaMuxer? = null
        try {
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start()
            muxer = MediaMuxer(to.path, if (opus) MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var track = -1
            RandomAccessFile(raw, "r").use { r ->
                val total = r.length() / 4 * 4; var at = 0L; var fed = false; val info = MediaCodec.BufferInfo(); val b = ByteArray(16_384)
                while (true) {
                    if (!fed) { val i = codec.dequeueInputBuffer(5_000); if (i >= 0) { val buf = codec.getInputBuffer(i)!!; val n = minOf(total - at, buf.remaining().toLong() / 4 * 4, b.size.toLong()).toInt(); r.readFully(b, 0, n); buf.put(b, 0, n); codec.queueInputBuffer(i, 0, n, at / 4 * 1_000_000 / RATE, if (n == 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0); at += n; if (n == 0) fed = true } }
                    val o = codec.dequeueOutputBuffer(info, 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                    else if (o >= 0) { if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && track >= 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info); codec.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
                }
            }
            muxer.stop()
        } finally { runCatching { codec.stop() }; codec.release(); runCatching { muxer?.release() } }
    }

    /** What was found in a recording: whether its two channels are two people, as call recorders write them. */
    class Heard(val apart: Boolean, val ms: Long)

    /**
     * Reads any recording the phone can play and hands it on at 16 kHz, two channels: apart when they are two sides
     * of a call, and otherwise everyone on the right. [apart] says so beforehand, for a call this app packed. [sound] returns false to stop.
     */
    fun read(context: Context, from: Uri, apart: Boolean? = null, sound: (ShortArray, Int, Boolean, Float) -> Boolean): Heard {
        val x = MediaExtractor()
        try {
            x.setDataSource(context, from, null)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: throw IOException("There is no sound in that file")
            val f = x.getTrackFormat(track); x.selectTrack(track); val long = if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) else 0L
            val codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(f, null, null, 0); codec.start(); val info = MediaCodec.BufferInfo(); var fed = false
                var ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var float = false
                var left: Resampler? = null; var right: Resampler? = null; var two = apart ?: false; var frames = 0L
                // The first half minute is held back until it is clear whether the two channels are two people.
                val held = ArrayList<Pair<FloatArray, FloatArray>>(); var known = ch < 2 || apart != null; var same = 0.0; var both = 0.0; var heldFrames = 0
                fun out(l: FloatArray, r: FloatArray): Boolean {
                    val n = minOf(l.size, r.size); val s = ShortArray(n * 2)
                    for (i in 0 until n) { val a = if (two) l[i] else 0f; val b = if (two) r[i] else if (ch > 1) (l[i] + r[i]) / 2 else l[i]; s[i * 2] = pcm(a); s[i * 2 + 1] = pcm(b) }
                    frames += n; return sound(s, n, two, if (long > 0) (frames * 1_000_000f / RATE / long).coerceAtMost(1f) else 0f)
                }
                fun settle(): Boolean { known = true; two = both > 0 && same / both > .6; return held.all { out(it.first, it.second) }.also { held.clear() } }
                loop@ while (true) {
                    if (!fed) { val i = codec.dequeueInputBuffer(5_000); if (i >= 0) { val n = x.readSampleData(codec.getInputBuffer(i)!!, 0); if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() } } }
                    val o = codec.dequeueOutputBuffer(info, 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val g = codec.outputFormat; ch = g.getInteger(MediaFormat.KEY_CHANNEL_COUNT); rate = g.getInteger(MediaFormat.KEY_SAMPLE_RATE); float = g.containsKey(MediaFormat.KEY_PCM_ENCODING) && g.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT }
                    if (o < 0) continue
                    val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); buf.position(info.offset); buf.limit(info.offset + info.size)
                    val n = info.size / (if (float) 4 else 2) / ch; val l = FloatArray(n); val r = FloatArray(n)
                    if (float) { val b = buf.asFloatBuffer(); for (i in 0 until n) { l[i] = b.get(i * ch); r[i] = if (ch > 1) b.get(i * ch + 1) else l[i] } } else { val b = buf.asShortBuffer(); for (i in 0 until n) { l[i] = b.get(i * ch) / 32768f; r[i] = if (ch > 1) b.get(i * ch + 1) / 32768f else l[i] } }
                    codec.releaseOutputBuffer(o, false)
                    if (left == null) { left = Resampler(rate); right = Resampler(rate) }
                    val a = left.add(l, n); val b = right!!.add(r, n)
                    if (!known) {
                        // Two people take turns: most of the time only one channel is loud.
                        var i = 0; while (i + 320 <= minOf(a.size, b.size)) { var p = 0f; var q = 0f; for (k in i until i + 320) { p += abs(a[k]); q += abs(b[k]) }; if (p + q > 320 * .01f) { both += 1; if (minOf(p, q) < maxOf(p, q) * .3f) same += 1 }; i += 320 }
                        held += a to b; heldFrames += a.size; if (heldFrames > 30 * RATE && !settle()) break
                    } else if (!out(a, b)) break
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break@loop
                }
                if (!known) settle()
                return Heard(two, frames * 1000 / RATE)
            } finally { runCatching { codec.stop() }; codec.release() }
        } finally { x.release() }
    }

    private fun pcm(v: Float) = (v * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    val packsSmall get() = Build.VERSION.SDK_INT >= 29
}
