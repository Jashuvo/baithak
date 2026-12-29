package com.jubayed.baithak.ear

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import com.jubayed.baithak.core.audio.Same
import com.jubayed.baithak.core.audio.Third
import kotlin.concurrent.thread

/**
 * Both sides of a call, each on its own channel.
 *
 * Theirs: Android's audio policy copies whatever a calling app plays into a stream that is read here, while the
 * call goes on playing in the owner's ear. It needs a permission that the phone's shell holds from Android 14 on.
 * An app that marks its sound as not to be captured stays silent here, and nothing tries to get round that.
 *
 * Ours: the microphone, opened as "not private", so that it never takes the microphone away from the call.
 *
 * The way in was worked out by JemRec (Apache License 2.0); see NOTICE.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi")
internal class CallCopy private constructor(private val policy: Any, private val mix: Any, private val policyClass: Class<*>, private val mixClass: Class<*>) {
    fun sink(): AudioRecord = policyClass.getMethod("createAudioRecordSink", mixClass).invoke(policy, mix) as AudioRecord

    companion object {
        /** Registered long before any call: a player that was opened earlier may never be copied. */
        fun arm(context: Context): CallCopy {
            val rule = Class.forName("android.media.audiopolicy.AudioMixingRule"); val ruleBuilder = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
            val rb = ruleBuilder.getConstructor().newInstance()
            ruleBuilder.getMethod("setTargetMixRole", Int::class.java).invoke(rb, rule.getField("MIX_ROLE_PLAYERS").getInt(null))
            ruleBuilder.getMethod("addMixRule", Int::class.java, Any::class.java).invoke(rb, rule.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
            ruleBuilder.getMethod("voiceCommunicationCaptureAllowed", Boolean::class.java).invoke(rb, true)
            val mix = Class.forName("android.media.audiopolicy.AudioMix"); val mixBuilder = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
            val mb = mixBuilder.getConstructor(rule).newInstance(ruleBuilder.getMethod("build").invoke(rb))
            mixBuilder.getMethod("setFormat", AudioFormat::class.java).invoke(mb, AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
            mixBuilder.getMethod("setRouteFlags", Int::class.java).invoke(mb, mix.getField("ROUTE_FLAG_LOOP_BACK_RENDER").getInt(null))
            val m = mixBuilder.getMethod("build").invoke(mb)!!
            val policy = Class.forName("android.media.audiopolicy.AudioPolicy"); val policyBuilder = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
            val pb = policyBuilder.getConstructor(Context::class.java).newInstance(context); policyBuilder.getMethod("addMix", mix).invoke(pb, m)
            val p = policyBuilder.getMethod("build").invoke(pb)!!
            val said = AudioManager::class.java.getDeclaredMethod("registerAudioPolicyStatic", policy).apply { isAccessible = true }.invoke(null, p) as Int
            check(said == 0) { "Android refused to copy call sound ($said)" }
            return CallCopy(p, m, policy, mix)
        }
        const val RATE = 48_000
    }
}

/** Something that hears a call. */
internal interface Ears {
    fun start()
    fun stop()
    val micOn: Boolean
    /** The calling app lost the microphone to us: it gets it back at once, for the rest of the call. */
    fun giveMicBack()
}

/** Reads both sides of one call, 20 ms at a time, and hands them on at 16 kHz: the owner left, the caller right. */
internal class Sides(private val context: Context, private val copy: CallCopy, private val sound: (ShortArray, Int) -> Unit) : Ears {
    @Volatile private var on = true
    @Volatile override var micOn = false; private set
    /** The microphone is all there is. It holds everyone, so it goes where the others are. */
    @Volatile var alone = false
    @Volatile private var micGiven = false
    private var worker: Thread? = null

    /** One recorder, read by its own thread into a short queue, so that neither side can hold the other up. */
    private inner class Pump(private val rec: AudioRecord, private val channels: Int, name: String) {
        private val q = ShortArray(CallCopy.RATE * channels); private var head = 0; private var size = 0; private val lock = Object()
        @Volatile var failed = false
        @Volatile private var open = true
        private val t = thread(name = name) {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val b = ShortArray(FRAMES * channels)
            while (open) {
                val n = rec.read(b, 0, b.size)
                if (n < 0) { failed = open; synchronized(lock) { lock.notifyAll() }; break }
                synchronized(lock) {
                    for (i in 0 until n) q[(head + size + i) % q.size] = b[i]
                    size += n; if (size > q.size) { head = (head + size - q.size) % q.size; size = q.size }
                    lock.notifyAll()
                }
            }
            runCatching { rec.stop() }; rec.release()
        }

        /** A full block, waiting for it up to [ms]; silence fills what does not come. */
        fun take(into: ShortArray, ms: Long): Boolean = synchronized(lock) {
            val end = SystemClock.elapsedRealtime() + ms
            while (size < into.size && !failed && open) { val left = end - SystemClock.elapsedRealtime(); if (left <= 0) break; lock.wait(left) }
            val n = minOf(size, into.size); for (i in 0 until n) into[i] = q[(head + i) % q.size]
            into.fill(0, n, into.size); head = (head + n) % q.size; size -= n; n > 0
        }
        /** Keeps at most [frames] waiting: the two clocks drift apart by a few milliseconds each minute. */
        fun trim(frames: Int) = synchronized(lock) { val over = size - frames * channels; if (over > 0) { head = (head + over) % q.size; size -= over } }
        fun close() { open = false; synchronized(lock) { lock.notifyAll() }; t.join(300) }
    }

    override fun start() {
        val far = copy.sink().also { it.startRecording() }
        var farPump = Pump(far, 2, "them"); var nearPump = mic()
        worker = thread(name = "sides") {
            val mine = ShortArray(FRAMES); val theirs = ShortArray(FRAMES * 2); val out = ShortArray(FRAMES / 3 * 2)
            val a = FloatArray(FRAMES / 3 + 2); val b = FloatArray(FRAMES / 3 + 2); val downMine = Third(1); val downTheirs = Third(2)
            val began = System.nanoTime(); var blocks = 0L; var reopened = 0
            while (on) {
                val np = nearPump
                if (np == null || micGiven || np.failed) {
                    if (np != null) { np.close(); micOn = false; nearPump = if (!micGiven && reopened++ < 3) mic() else null }
                    mine.fill(0); pace(began, blocks)
                } else np.take(mine, 60)
                if (farPump.failed) {
                    // Android's sound service fell over. It comes back in a moment, with the policy.
                    farPump.close(); SystemClock.sleep(300)
                    val again = runCatching { copy.sink().also { it.startRecording() } }.getOrNull()
                    if (again != null && reopened++ < 20) farPump = Pump(again, 2, "them") else if (reopened > 20) break
                }
                farPump.trim(CallCopy.RATE / 5); farPump.take(theirs, 0)
                val n = downMine.down(mine, FRAMES, a); val m = downTheirs.down(theirs, FRAMES, b)
                val mic = alone; for (i in 0 until minOf(n, m)) { out[i * 2] = if (mic) 0 else pcm(a[i]); out[i * 2 + 1] = pcm(if (mic) a[i] else b[i]) }
                sound(out, minOf(n, m)); blocks++
            }
            farPump.close(); nearPump?.close(); micOn = false
        }
    }

    private fun pace(began: Long, blocks: Long) { val wait = (began + blocks * 20_000_000L - System.nanoTime()) / 1_000_000; if (wait > 0) SystemClock.sleep(minOf(wait, 40)) }
    private fun pcm(v: Float) = (v * 32767f).toInt().coerceIn(-32768, 32767).toShort()

    @SuppressLint("MissingPermission")
    private fun mic(): Pump? = try {
        val f = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(CallCopy.RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val r = AudioRecord.Builder().setContext(context).setAudioSource(MediaRecorder.AudioSource.MIC).setAudioFormat(f).setPrivacySensitive(false)
            .setBufferSizeInBytes(8 * AudioRecord.getMinBufferSize(CallCopy.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)).build()
        r.startRecording(); micOn = true; Pump(r, 1, "me")
    } catch (e: Exception) { Log.w(Ear.TAG, "no microphone, their side alone: $e"); null }

    override fun giveMicBack() { micGiven = true }

    override fun stop() { on = false; worker?.join(1_500) }

    private companion object { const val FRAMES = 960 }
}

/**
 * A call over the phone's own network. Android has a source for exactly this, which only the phone's shell and its
 * maker's apps may open: the owner on the left and the other person on the right. Some phones give both on one
 * channel instead. That is noticed by the two channels being the same, and then the voices are told apart by ear.
 */
internal class Line(private val context: Context, private val sound: (ShortArray, Int) -> Unit, private val mixed: () -> Unit) : Ears {
    @Volatile private var on = true
    private var worker: Thread? = null
    override val micOn get() = false
    override fun giveMicBack() = Unit

    @SuppressLint("MissingPermission")
    private fun open(channels: Int): AudioRecord {
        val mask = if (channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val r = AudioRecord.Builder().setContext(context).setAudioSource(MediaRecorder.AudioSource.VOICE_CALL).setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(CallCopy.RATE).setChannelMask(mask).build())
            .setBufferSizeInBytes(8 * AudioRecord.getMinBufferSize(CallCopy.RATE, mask, AudioFormat.ENCODING_PCM_16BIT)).build()
        r.startRecording(); check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Android did not give the call's sound" }; return r
    }

    override fun start() {
        var channels = 2; var rec = try { open(2) } catch (e: Exception) { Log.w(Ear.TAG, "no two channels: $e"); channels = 1; open(1) }
        worker = thread(name = "line") {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val same = Same(); var one = channels == 1; if (one) mixed()
            val b = ShortArray(FRAMES * 2); val out = ShortArray(FRAMES / 3 * 2); val f = FloatArray(FRAMES / 3 + 2); val g = FloatArray(FRAMES / 3 + 2); val l = ShortArray(FRAMES); val r = ShortArray(FRAMES); val downL = Third(1); val downR = Third(1); var again = 0
            while (on) {
                var n = 0; while (n < FRAMES * channels && on) { val x = rec.read(b, n, FRAMES * channels - n); if (x < 0) { n = x; break }; n += x }
                if (n < 0) { runCatching { rec.release() }; SystemClock.sleep(300); if (++again > 10) break; rec = try { open(channels) } catch (e: Exception) { Log.w(Ear.TAG, "line: $e"); break }; continue }
                if (n < FRAMES * channels) break
                for (i in 0 until FRAMES) if (channels == 2) { l[i] = b[i * 2]; r[i] = b[i * 2 + 1] } else { l[i] = 0; r[i] = b[i] }
                if (!one && same.hears(l, r, FRAMES)) { one = true; Log.i(Ear.TAG, "this phone mixes its calls"); mixed() }
                if (one && channels == 2) for (i in 0 until FRAMES) { if (r[i].toInt() == 0) r[i] = l[i]; l[i] = 0 }
                val a = downL.down(l, FRAMES, f); val c = downR.down(r, FRAMES, g); val m = minOf(a, c)
                for (i in 0 until m) { out[i * 2] = (f[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort(); out[i * 2 + 1] = (g[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort() }
                sound(out, m)
            }
            runCatching { rec.stop() }; runCatching { rec.release() }
        }
    }
    override fun stop() { on = false; worker?.join(1_500) }
    private companion object { const val FRAMES = 960 }
}
