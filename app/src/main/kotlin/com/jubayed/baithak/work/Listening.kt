package com.jubayed.baithak.work

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import com.jubayed.baithak.App
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.CallListener
import com.jubayed.baithak.core.audio.EchoRemover
import com.jubayed.baithak.core.wire.EarLine
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import kotlin.concurrent.thread

/** The call being noted now, for the screen and the notification to show. One at a time. */
object Live {
    @Volatile var call: Long? = null
    @Volatile var ear: String? = null
    @Volatile var source = Source.CALL
    @Volatile var ms = 0L
    @Volatile var paused = false
    /** The microphone is not ours: only the other side is heard. */
    @Volatile var theirsAlone = false
    @Volatile var full = false
    /** The last six seconds of loudness, mine and theirs, a tenth of a second each. */
    val mine = FloatArray(64); val theirs = FloatArray(64)
    @Volatile var beat = 0L
    /** An app called and the owner wants to be asked first. */
    @Volatile var asking: String? = null
    /** A call that was stopped and is still going on: it can be noted again, in the same place. */
    @Volatile var again: Long? = null
    /** It asks about an app that the owner has not said anything about yet. */
    @Volatile var fresh = false
    /** The calling app keeps its sound to itself: the microphone is all there is. */
    @Volatile var refused = false
    val on get() = call != null
    fun level(m: Float, t: Float) { mine[(beat % mine.size).toInt()] = m; theirs[(beat % theirs.size).toInt()] = t; beat++ }
}

/** Takes a call's sound from wherever it comes and keeps it, cut into stretches of speech, for [Bench] to write down. */
class Listening(private val app: App) {
    private val line get() = EarLine(app.prefs.port, app.prefs.secret)
    @Volatile private var mic: Thread? = null
    @Volatile private var micOn = false

    /** Opens the listener for [call], going on from what an earlier start of the app left on disk. */
    private inner class Keep(val call: Call) {
        val audio = CallAudio(app.store.raw(call.id))
        private val ends = app.store.rows(call.id).groupBy { it.who }.mapValues { (_, r) -> r.maxOf { it.to } * 16 }
        private val listener = CallListener(audio, app.bench.models.meter(NEAR), app.bench.models.meter(), ends) { s -> app.store.add(call.id, s.who, s.from / 16, s.to / 16); if (app.prefs.live) app.bench.wake() }
        /** The frame of the helper's sound that comes next. */
        val next = maxOf(0L, audio.frames - app.store.base(call.id) - EchoRemover.DELAY - CallListener.CHUNK)
        private var told = 0L; private var count = 0; private var turn = 0

        fun sound(s: ShortArray, n: Int) {
            listener.feed(s, n); count += n
            if (count >= 1_600) { count = 0; Live.level(listener.meLevel, listener.themLevel); Live.ms = audio.frames / 16; val t = SystemClock.elapsedRealtime(); if (t - told > 1_000) { told = t; app.store.length(call.id, Live.ms); if (turn++ % 45 == 20) app.pace.callGoes() } }
        }
        fun end() {
            listener.end(); val ms = audio.frames / 16; audio.close(); app.store.length(call.id, ms); app.store.lanes(call.id, Bench.lanes(app.store.rows(call.id), ms)); app.store.stage(call.id, Stage.WORDS); if (app.bench.held) app.bench.held = false else app.bench.wake()
        }
    }

    private fun live(c: Call, ear: String?) { Live.call = c.id; Live.ear = ear; Live.source = c.source; Live.paused = false; Live.full = false; Live.theirsAlone = false; Live.refused = c.refused; Live.mine.fill(0f); Live.theirs.fill(0f); Live.beat = 0; app.pace.callBegins(); App.changed() }
    private fun over() { Live.call = null; Live.ear = null; Live.paused = false; app.pace.callEnds(); App.changed() }

    /**
     * Fetches every call the helper still holds: the one going on, and any that ended while the app was not
     * running. Returns when none is left.
     */
    fun drain() {
        while (true) {
            val state = line.state() ?: return
            val again = state.again?.let(app.store::byEar)?.id; if (Live.asking != state.asking || Live.again != again) { Live.asking = state.asking; Live.again = again; Live.fresh = state.fresh; App.changed() }
            // A part that came after a stop waits until the part before it is here.
            val e = (state.calls.minByOrNull { if (it.ended) 1 else 0 } ?: return).let { x -> state.calls.firstOrNull { it.id == x.after } ?: x }
            val c = app.store.byEar(e.id) ?: e.after?.let(app.store::byEar)?.takeIf { app.bench.goOn(it.id, e.id) }?.let { app.store.call(it.id) } ?: app.store.begin(e.began, Source.CALL, e.id, e.app, Names.now(e.began, e.app)?.name, Names.now(e.began, e.app)?.group == true, flat = e.flat)
            if (c.stage != Stage.LIVE) { line.ask("drop ${e.id}"); continue }; c.name?.let { there(c.id, it) }
            val going = !e.ended; val keep = Keep(c); if (going) live(c, e.id)
            var lost = 0; var at = keep.next
            while (true) {
                val end = line.follow(e.id, at) { s, n -> if (n > 0) { keep.sound(s, n); at += n; lost = 0 }; if (going) { if (app.store.call(c.id)?.name == null) named(c); about(e.id, c.id) } }
                if (end == EarLine.End.LOST && ++lost < 5) { Thread.sleep(400L * lost); continue }
                break
            }
            line.state()?.calls?.firstOrNull { it.id == e.id }?.let { how(it, c.id) }
            if (going) { named(c); over() }
            keep.end(); line.ask("drop ${e.id}")
        }
    }

    /** One channel for everyone, and why, as the helper sees it. */
    private fun how(e: EarLine.Call, id: Long) { val c = app.store.call(id) ?: return; if (e.flat && !c.flat && c.voices == 0) app.store.flat(id, true); if (e.refused && !c.refused) { app.store.refused(id); if (Live.call == id) Live.refused = true; App.changed() } }
    private var looked = 0L
    /** Every few seconds of a running call. */
    private fun about(ear: String, id: Long) { val t = SystemClock.elapsedRealtime(); if (t - looked < 4_000) return; looked = t; line.state()?.calls?.firstOrNull { it.id == ear }?.let { how(it, id) } }

    private var asked = 0L
    /** The calling app's notification may name the caller a moment after the call has begun. */
    private fun named(c: Call) { val t = SystemClock.elapsedRealtime(); if (t - asked < 1_000) return; asked = t; Names.now(c.began, c.app)?.let { app.store.name(c.id, it.name, it.group); there(c.id, it.name); App.changed() } }
    /** A call that is named after the people in it says who is there. */
    private fun there(id: Long, name: String) { val all = Names.people(name); if (all.size > 1 && app.store.inIt(id).isEmpty()) app.store.inIt(id, all) }

    /** Calls that were cut off with nobody left to give the rest: what is on disk is all there will be. */
    fun recover() {
        for (c in app.store.calls("stage='LIVE'")) if (c.id != Live.call && !(c.source == Source.MIC && micOn)) {
            if (c.source == Source.CALL && line.state()?.calls?.any { it.id == c.ear } == true) continue
            if (app.store.raw(c.id).length() == 0L) app.store.forget(c.id) else Keep(c).end()
        }
    }

    /** The other way in: the phone's own microphone, for a call on loudspeaker or people around a table. */
    @SuppressLint("MissingPermission")
    fun startMic(into: Long? = null, done: () -> Unit): Boolean {
        if (micOn || Live.on) return false
        val rec = try { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 64_000) } catch (e: Exception) { return false }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        micOn = true
        mic = thread(name = "mic") {
            val c = into?.takeIf { app.bench.goOn(it, null) }?.let(app.store::call) ?: app.store.begin(System.currentTimeMillis(), Source.MIC, flat = true); live(c, null)
            val keep = Keep(c); val b = ShortArray(1_600); val s = ShortArray(3_200); var turn = 0
            try {
                rec.startRecording()
                while (micOn) { val n = rec.read(b, 0, b.size); if (n <= 0) break; for (i in 0 until n) { s[i * 2] = 0; s[i * 2 + 1] = if (Live.paused) 0 else b[i] }; if (turn++ % 10 == 0) Live.theirsAlone = runCatching { rec.activeRecordingConfiguration?.isClientSilenced == true }.getOrDefault(false); keep.sound(s, n) }
            } catch (e: Exception) { Log.w("Baithak", "mic: $e") } finally { runCatching { rec.stop() }; rec.release(); micOn = false; over(); keep.end(); done() }
        }
        return true
    }

    fun pause(on: Boolean) { if (Live.ear != null) line.ask(if (on) "pause" else "resume"); Live.paused = on; App.changed() }
    /** Stops noting. The rest of the call is left alone. */
    fun stop() { val e = Live.ear; if (e != null) line.ask("stop $e") else micOn = false }
    fun no() { line.ask("no"); App.changed() }
    fun yes() { line.ask("yes"); Live.asking = null; Live.again = null; App.changed() }

    companion object {
        /** The owner's own side is turned up less: they sit at the phone, and what is faint there is an echo or the room. */
        const val NEAR = 24f
    }
}
