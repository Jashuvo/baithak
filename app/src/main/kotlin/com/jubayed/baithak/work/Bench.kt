package com.jubayed.baithak.work

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.BatteryManager
import android.os.Process
import android.util.Log
import com.jubayed.baithak.App
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Fixes
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.Echo
import com.jubayed.baithak.core.brain.LlamaServer
import com.jubayed.baithak.core.brain.Scribe
import com.jubayed.baithak.core.speech.Heard
import com.jubayed.baithak.core.speech.Known
import com.jubayed.baithak.core.speech.Recognizer
import com.jubayed.baithak.core.speech.Sherpa
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.speech.WordTimes
import com.jubayed.baithak.core.voice.ByVoice
import com.jubayed.baithak.core.voice.VoiceModels
import com.jubayed.baithak.core.voice.WhoIsWho
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Models
import com.jubayed.baithak.data.Row
import com.jubayed.baithak.data.Stage
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Where calls are turned into notes: one thing at a time, on one thread, always taking up whatever is waiting in
 * the database. So nothing is lost when the app is stopped: the next start finds the same work and goes on.
 */
class Bench(private val app: App) {
    val models by lazy { Models(app) }
    private val hand = Executors.newSingleThreadScheduledExecutor { r -> Thread({ Process.setThreadPriority(PACE); r.run() }, "bench") }
    private var recognizer: Recognizer? = null; private var opened = ""
    private var brain: LlamaServer? = null
    private var tidyUp: ScheduledFuture<*>? = null
    @Volatile private var cancel = false
    /** The language model is at work on the notes, which takes some minutes. */
    @Volatile var fuller = false; private set
    /** A call goes on that was stopped: whatever is waiting makes room for it. */
    @Volatile private var urgent = false
    /** Calls whose fuller summary waits for the end of the call that is going on: the phone has enough to do, and its owner too. */
    private val later = HashSet<Long>()

    /** What it is doing, for whoever looks: which call, and how far. */
    data class Doing(val call: Long, val what: What, val share: Float)
    enum class What { WORDS, VOICES, NOTES }
    @Volatile var doing: Doing? = null; private set
    val busy get() = doing != null
    private var idle: List<() -> Unit> = emptyList()

    /** Looks for work. Cheap when there is none. */
    fun wake() { hand.execute { runCatching { while (!urgent && step()) Unit }.onFailure { Log.e("Baithak", "bench", it); doing = null }; doing = null; if (!Live.on && !urgent && !models.busy) slim(); App.changed(); tidyUp?.cancel(false); tidyUp = hand.schedule({ close() }, 45, TimeUnit.SECONDS); val i = synchronized(this) { idle.also { idle = emptyList() } }; i.forEach { it() } } }
    /** The speech model of an earlier version is packed smaller when there is nothing else to do. It is closed for that: both would not fit beside it. */
    private fun slim() { if (!SpeechModel.BEST.canSlim(models.root)) return; close(); models.slim { if (urgent || Live.on) throw CancellationException() } }
    /** Calls [then] once everything that is waiting now has been done. */
    fun whenIdle(then: () -> Unit) { synchronized(this) { idle = idle + then }; wake() }
    /** The phone is short of memory, or nobody needs the models: they go, and come back when wanted. */
    fun rest() { hand.execute { if (!busy) close() } }
    private fun close() { recognizer?.close(); recognizer = null; opened = ""; brain?.close(); brain = null }

    private fun step(): Boolean {
        val s = app.store; val live = app.prefs.live && !weak()
        for (c in s.calls("stage IN ('LIVE','WORDS','NOTES')")) {
            if (c.stage == Stage.LIVE && !live) continue
            if (c.stage != Stage.NOTES) {
                val row = s.nextWordless(c.id)
                if (row != null) { if (words(c, row)) return true; continue }
                if (c.stage == Stage.LIVE) continue
                app.pace.written(); s.stage(c.id, Stage.NOTES); return true
            }
            if (c.id in later) { if (Live.on) continue; later -= c.id }
            notes(c); return true
        }
        return false
    }

    /** Little battery and no charger: the words can wait until the call is over. */
    private fun weak(): Boolean = app.getSystemService(BatteryManager::class.java).run { !isCharging && getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..15 }

    /** False when it cannot be done now: no speech model is on the phone. */
    private fun words(c: Call, row: Row): Boolean {
        val m = app.prefs.speech?.takeIf(models::has) ?: SpeechModel.entries.firstOrNull(models::has)
        if (m == null) { if (c.stage != Stage.LIVE && c.trouble != NO_MODEL) app.store.stage(c.id, c.stage, NO_MODEL); return false }
        val raw = app.store.raw(c.id); if (!raw.exists()) { app.store.words(row.id, ""); return true }
        val total = maxOf(1L, c.ms); doing = Doing(c.id, What.WORDS, (row.from.toFloat() / total).coerceIn(0f, 1f)); App.changed()
        val terms = app.store.terms(); val key = m.id + terms.hashCode()
        if (opened != key) { recognizer?.close(); recognizer = null; recognizer = m.open(models.root, THREADS, terms.take(40), if (m == SpeechModel.BOTH) Sherpa.BANGLA else null); opened = key }
        val sound = CallAudio(raw).use { it.read(row.who, row.from * 16, row.to * 16) }
        val t = android.os.SystemClock.elapsedRealtime(); val said = try { recognizer!!.words(sound).also { if (!Live.on) app.pace.wrote(row.to - row.from, android.os.SystemClock.elapsedRealtime() - t) } } catch (e: Exception) { Log.w("Baithak", "words: $e"); Heard.NOTHING }
        // Spelt the way the owner spells it; every word keeps the moment it was said.
        val put = known(terms).on(Fixes(app.store.fixes()).on(said.text)); val length = (row.to - row.from).toInt()
        app.store.words(row.id, put, WordTimes.write(if (put == said.text) said.starts else WordTimes.fit(WordTimes.split(said.text), said.starts, put, length))); return true
    }

    private var spelling: Pair<List<String>, Known>? = null
    private fun known(terms: List<String>): Known = spelling?.takeIf { it.first == terms }?.second ?: Known(terms).also { spelling = terms to it }

    /**
     * Tells the others apart by their voices, once everything is written down. In a call with one person it takes
     * more to believe in a second one: someone who sits in for a word or two changes nothing.
     */
    private fun voices(c: Call) {
        val s = app.store; val raw = s.raw(c.id)
        if (c.voices > 0 || !app.prefs.apart || !raw.exists() || !VoiceModels.pack.isIn(models.root)) return
        val rows = s.rows(c.id).filter { it.who == Who.THEM && !it.text.isNullOrBlank() }; val talk = rows.sumOf { it.to - it.from }; if (talk < 6_000) return
        doing = Doing(c.id, What.VOICES, 0f); App.changed(); cancel = false
        recognizer?.close(); recognizer = null; opened = ""
        val there = s.inIt(c.id); val two = !c.flat && !c.group && c.name != null; val least = if (two) maxOf(15_000L, talk / 12) else 2_500L
        try {
            val turns = CallAudio(raw).use { a -> val even = com.jubayed.baithak.core.audio.Evened(a.frames, { x, y -> a.read(Who.THEM, x, y) }) { !cancel }; VoiceModels.sort(models.root, THREADS, a.frames, rows.map { it.from to it.to }, least, even::read, most = there.size.takeIf { it > 0 } ?: Int.MAX_VALUE) { p -> doing = Doing(c.id, What.VOICES, p); App.changed(); !cancel } } ?: return
            val by = ByVoice(turns); val n = by.voices.size
            if (n > 1) { for (r in rows) s.cut(c.id, r, by.cut(r.from, r.to, r.text!!, WordTimes.read(r.starts)), first = 1); if (c.flat) s.flat(c.id, false) }
            s.voices(c.id, maxOf(1, n))
            if (n > 1) { s.forgetGuesses(c.id); WhoIsWho.guess(s.transcript(c.id), s.call(c.id)!!.people).forEach { (v, name) -> s.call(c.id, v, spell(name, there), sure = false) }; last(c.id, n, there) }
        } catch (e: Throwable) {
            // The call is not lost over this: it has its words, and "the others" stay one.
            Log.w("Baithak", "voices of call ${c.id}: $e"); if (e is VirtualMachineError && e !is OutOfMemoryError) throw e; s.voices(c.id, 1)
        }
    }
    /** Everyone who was there has a voice but one, and one voice has no name: that is who it is, most likely. */
    private fun last(call: Long, n: Int, there: List<String>) { if (there.size != n) return; val named = app.store.call(call)?.people ?: return; val open = (1..n).filter { named[it] == null }; val left = there.filter { t -> named.values.none { it.equals(t, true) } }; if (open.size == 1 && left.size == 1) app.store.call(call, open[0], left[0], sure = false) }
    /** A first name heard in the talk, written out in full when only one person the owner knows has it. */
    private fun spell(name: String, there: List<String> = emptyList()): String { there.singleOrNull { it.equals(name, true) || it.substringBefore(' ').equals(name, true) }?.let { return it }; val k = Known(app.store.terms()).on(name); return if (' ' in k) k else app.store.terms().filter { it.substringBefore(' ').equals(k, true) && ' ' in it }.distinct().singleOrNull() ?: k }

    /** Listens for the voices of an older call again, from the sound that was kept. */
    fun voicesAgain(call: Long) {
        hand.execute {
            val s = app.store; val raw = s.raw(call)
            try {
                unpack(call)
                s.voices(call, 0); s.stage(call, Stage.NOTES)
            } catch (e: Exception) { Log.w("Baithak", "voices again: $e") }
        }
        wake()
    }

    /** The raw sound of a call again, from the packed one, for work that needs it. */
    private fun unpack(call: Long): Boolean {
        val s = app.store; val raw = s.raw(call); if (raw.exists()) return true; if (!s.sound(call).exists()) return false
        val part = File(raw.path + ".part"); part.delete(); CallAudio(part).use { a -> Sound.read(app, android.net.Uri.fromFile(s.sound(call)), apart = true) { x, n, _, _ -> a.append(x, n); true } }; return part.renameTo(raw)
    }

    /** Opens a call that was stopped so that more can be added to it, once whatever is being done with it is over. False when its sound is no longer here. */
    fun goOn(call: Long, ear: String?): Boolean {
        cancel = true; urgent = true
        return hand.submit(java.util.concurrent.Callable { try { val s = app.store; val c = s.call(call); if (c == null || c.stage == Stage.LIVE || !unpack(call)) false else { s.goOn(call, ear, s.raw(call).length() / 4); true } } catch (e: Exception) { Log.w("Baithak", "going on with call $call: $e"); false } finally { urgent = false } }).get().also { wake() }
    }

    /** On loudspeaker, the others' words that came back through the owner's microphone are taken out. */
    private fun echoes(c: Call) {
        val rows = app.store.rows(c.id).filter { !it.text.isNullOrBlank() }; val (mine, theirs) = rows.partition { it.who == Who.ME }; if (mine.isEmpty() || theirs.isEmpty()) return
        fun said(r: Row) = Echo.Said(r.from, r.to, r.text!!)
        for (i in Echo.of(mine.map(::said), theirs.map(::said))) app.store.words(mine[i].id, "")
    }

    /** The language model has come: the latest calls get their summaries from it too. What was ticked, moved or written by hand stays. */
    fun fullerNow(most: Int = 6) { hand.execute { val s = app.store; val by = models.brain?.name?.removeSuffix(".gguf") ?: return@execute; s.calls("stage='READY' AND began>?", System.currentTimeMillis() - 30L * 86_400_000).take(most).filter { c -> s.notes(c.id)?.let { it.by != by } == true }.forEach { s.stage(it.id, Stage.NOTES) } }; wake() }

    private fun notes(call: Call) {
        echoes(call); voices(call); val c = app.store.call(call.id) ?: return
        val s = app.store; doing = Doing(c.id, What.NOTES, 0f); App.changed(); cancel = false
        val said = s.transcript(c.id); s.lanes(c.id, lanes(s.rows(c.id), c.ms))
        if (said.sumOf { it.text.length } < 12) { s.stage(c.id, Stage.EMPTY); s.raw(c.id).let { if (it.exists()) { Sound.pack(it, s.sound(c.id)); it.delete() } }; return }
        val jots = s.jots(c.id).lines().map(String::trim).filter(String::isNotEmpty)
        val draft = Engine(c.info).notes(said, s.marks(c.id), jots)
        val f = models.brain?.takeIf { app.prefs.fuller }; var best = draft
        if (f != null) {
            // The rules' notes can be read at once; the fuller ones take their place when they are done.
            if (c.title == null) { s.notes(c.id, draft); s.stage(c.id, Stage.NOTES) }; if (Live.on) { later += c.id; return }
            fuller = true; try { think(c, f) { b -> Scribe(b, c.info, said, draft, jots).write(f.name.removeSuffix(".gguf")) { p -> look(p); doing = Doing(c.id, What.NOTES, p); App.changed(); !cancel && !Live.on } }?.let { best = it } } finally { fuller = false }
            if (Live.on && !best.told) { later += c.id; return }
        }
        s.notes(c.id, best)
        val raw = s.raw(c.id); if (raw.exists()) { if (app.prefs.keepDays == 0 || Sound.pack(raw, s.sound(c.id))) raw.delete() }
        CallService.ready(app, c.id)
    }

    /** Runs the owner's language model, if there is room for it. The speech model steps aside first. */
    private fun think(c: Call, file: File, work: (LlamaServer) -> CallNotes): CallNotes? {
        recognizer?.close(); recognizer = null; opened = ""
        val dir = File(app.applicationInfo.nativeLibraryDir); val program = File(dir, "libllama_server.so"); if (!program.exists()) return null
        return try {
            val b = brain ?: LlamaServer(program, dir, file, File(app.cacheDir, "brain.sock"), THREADS, 6_144, { wire(it) }).also { brain = it }
            val t = android.os.SystemClock.elapsedRealtime(); var seen = false; look = { p -> if (!seen && p > .25f) { seen = true; app.pace.add(com.jubayed.baithak.data.Pace.Of.BRAIN, app.pace.memory(b.pid)) } }
            work(b).also { if (it.told) app.pace.add(com.jubayed.baithak.data.Pace.Of.TOLD, ((android.os.SystemClock.elapsedRealtime() - t) / 1000).toInt()) }
        } catch (e: Exception) { Log.w("Baithak", "the language model gave up on call ${c.id}: $e"); brain?.close(); brain = null; null }
    }

    /** Sees the model at work, once in every call, to know what it takes. */
    private var look: (Float) -> Unit = {}
    /** How the model's process is spoken to. */
    var wire: (File) -> LlamaServer.Wire = { socket ->
        val s = LocalSocket(); s.connect(LocalSocketAddress(socket.path, LocalSocketAddress.Namespace.FILESYSTEM))
        object : LlamaServer.Wire { override val input = s.inputStream; override val output = s.outputStream; override fun close() = s.close() }
    }

    /**
     * Listens to a call from its start again, and writes down every word anew: with another model, or with ears that
     * have become better since. What was there stays until the new stretches of speech are found.
     */
    fun hearAgain(call: Long) {
        hand.execute {
            val s = app.store
            try {
                if (unpack(call)) CallAudio(s.raw(call)).use { a ->
                    val spans = ArrayList<com.jubayed.baithak.core.audio.Span>(); cancel = false; doing = Doing(call, What.WORDS, 0f); App.changed()
                    if (com.jubayed.baithak.core.audio.CallListener.again(a, models.meter(Listening.NEAR), models.meter(), { p -> doing = Doing(call, What.WORDS, p * .2f); if ((p * 100).toInt() % 5 == 0) App.changed(); !cancel }, spans::add) && spans.isNotEmpty()) s.heardAgain(call, spans.sortedBy { it.from })
                }
            } catch (e: Exception) { Log.w("Baithak", "hearing call $call again: $e") }
        }
        wake()
    }

    /** Writes the notes again: after a correction, or with another model. */
    fun again(call: Long, words: Boolean) { hand.execute { if (words) app.store.forgetWords(call); app.store.stage(call, if (words) Stage.WORDS else Stage.NOTES) }; wake() }

    /** Sound older than the owner wants to keep goes; the words and the notes stay. */
    fun sweep() = hand.execute {
        val days = app.prefs.keepDays; if (days < 0) return@execute
        val limit = System.currentTimeMillis() - days * 86_400_000L
        app.store.calls("stage IN ('READY','EMPTY') AND began<?", limit).forEach { app.store.sound(it.id).delete(); app.store.raw(it.id).delete() }
    }

    companion object {
        const val NO_MODEL = "model"
        /** Behind whatever is on the screen, but not in Android's background group, which on many phones means the two slowest cores. */
        private const val PACE = Process.THREAD_PRIORITY_DEFAULT + 6 * Process.THREAD_PRIORITY_LESS_FAVORABLE
        private val THREADS = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        const val SLICES = 160

        /** Two rows of [SLICES] bytes, how much of each slice I talked and then they; when several others were told apart, a third says which of them it was. */
        fun lanes(rows: List<Row>, ms: Long): ByteArray {
            val out = FloatArray(SLICES * 2); val slice = maxOf(1f, ms / SLICES.toFloat())
            for (r in rows) { val at = if (r.who == Who.ME) 0 else SLICES; for (i in (r.from / slice).toInt().coerceIn(0, SLICES - 1)..(r.to / slice).toInt().coerceIn(0, SLICES - 1)) out[at + i] += (minOf(r.to.toFloat(), (i + 1) * slice) - maxOf(r.from.toFloat(), i * slice)).coerceAtLeast(0f) / slice }
            val two = ByteArray(out.size) { (out[it].coerceAtMost(1f) * 255).toInt().toByte() }; if (rows.none { it.voice > 1 }) return two
            val most = LongArray(SLICES); val whose = ByteArray(SLICES)
            for (r in rows) if (r.voice > 0) for (i in (r.from / slice).toInt().coerceIn(0, SLICES - 1)..(r.to / slice).toInt().coerceIn(0, SLICES - 1)) { val long = (minOf(r.to.toFloat(), (i + 1) * slice) - maxOf(r.from.toFloat(), i * slice)).toLong(); if (long > most[i]) { most[i] = long; whose[i] = r.voice.coerceAtMost(127).toByte() } }
            return two + whose
        }
    }
}
