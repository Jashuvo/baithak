package com.jubayed.baithak.work

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.BatteryManager
import android.os.Process
import android.util.Log
import com.jubayed.baithak.App
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Ease
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Fixes
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.Way
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.Echo
import com.jubayed.baithak.core.brain.Brain
import com.jubayed.baithak.core.brain.Fuller
import com.jubayed.baithak.core.brain.Kept
import com.jubayed.baithak.core.brain.Mend
import com.jubayed.baithak.core.brain.LlamaServer
import com.jubayed.baithak.core.brain.Writer
import com.jubayed.baithak.core.speech.Heard
import com.jubayed.baithak.core.speech.Known
import com.jubayed.baithak.core.speech.Recognizer
import com.jubayed.baithak.core.speech.Sherpa
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.speech.Together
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
 * the database. So nothing is lost when the app is stopped: the next start finds the same work and goes on where it
 * was. And whatever goes wrong with a call, it ends with something its owner can read, and the next one gets its turn.
 */
class Bench(private val app: App) {
    val models by lazy { Models(app) }
    private val hand = Executors.newSingleThreadScheduledExecutor { r -> Thread({ Process.setThreadPriority(PACE); r.run() }, "bench") }
    private var recognizer: Recognizer? = null; private var opened = ""
    private var brain: Brain? = null
    /** The file that [brain] was opened with: a better model may come while the one before it is still at work. */
    private var brainOf: File? = null
    private var tidyUp: ScheduledFuture<*>? = null
    @Volatile private var cancel = false
    /** The language model is at work on the notes, which takes some minutes. */
    @Volatile var fuller = false; private set
    /** The phone is warm, and the notes wait a little for it. */
    @Volatile var cooling = false; private set
    /** A call goes on that was stopped: whatever is waiting makes room for it. */
    @Volatile private var urgent = false
    /** Calls whose fuller summary waits for the end of the call that is going on: the phone has enough to do, and its owner too. */
    private val later = HashSet<Long>()

    /** What it is doing, for whoever looks: which call, and how far that is on its whole way to the notes. */
    data class Doing(val call: Long, val what: What, val share: Float, /** How many minutes it will take from here, as far as that can be told. */ val left: Int? = null, /** The parts of the way that its steps are, in percent. */ val parts: List<Int> = listOf(100))
    enum class What { WORDS, VOICES, NOTES }
    @Volatile var doing: Doing? = null; private set
    /** The way of the call that is being worked on, whether that call is still going on, which has a way of its own, its clock, which stands while the work rests, and since when it has been under way. */
    private var way: Way? = null; private var whose = 0L; private var live = false; @Volatile private var stood = 0L; private var begun = 0L
    private fun clock() = ticks() - stood
    /** Time that counts only while the phone is awake: asleep, nothing gets done. */
    private fun ticks() = System.nanoTime() / 1_000_000
    /** Says how far a step is. Whoever looks hears of a new step at once, and of the rest from [pulse], every few seconds: every word that is drawn costs the chip that writes the notes. */
    private fun at(call: Long, what: What, share: Float) {
        val d = doing; val t = clock()
        synchronized(this) { if (way == null || whose != call || live != (call == Live.call) || way?.leadsTo(what.name) != true) { live = call == Live.call; way = plan(call, what); whose = call; begun = t }; way!!.go(what.name, share, t) }
        if (d == null || d.call != call || d.what != what) { tell(call, what); App.changed(); beat() }
    }
    private fun tell(call: Long, what: What) = synchronized(this) { val w = way ?: return; val t = clock(); val m = w.minutes(t).takeIf { t - begun > 6_000 }; doing = Doing(call, what, w.far(t), m, w.parts) }
    /** The steps that are ahead of a call, and how long each will take on this phone, going by the last ones. */
    private fun plan(call: Long, from: What): Way {
        val s = app.store; val p = app.pace; val c = s.call(call); val steps = ArrayList<Way.Step>(); fun step(w: What, ms: Double) { steps += Way.Step(w.name, ms.toLong().coerceAtLeast(500)) }
        val rows = s.rows(call); val fast = (p.usual(com.jubayed.baithak.data.Pace.Of.FAST) ?: 500) / 100.0
        if (from == What.WORDS) step(What.WORDS, rows.filter { it.text == null }.sumOf { it.to - it.from } / fast)
        if (call == Live.call) return Way(steps)
        if (from == What.VOICES || from == What.WORDS && app.prefs.apart && (c?.voices ?: 1) == 0 && VoiceModels.pack.isIn(models.root)) step(What.VOICES, (c?.ms ?: 0) / 30.0)
        val f = models.brain?.takeIf { app.prefs.fuller }; if (f == null) { step(What.NOTES, 1_500.0); return Way(steps) }
        // What is not written down yet is guessed at some fourteen letters a second of speech.
        val talk = rows.sumOf { it.text?.length?.plus(8) ?: ((it.to - it.from) * 14 / 1_000).toInt() }.coerceAtLeast(1); val n = Writer.parts(talk); val reads = (p.usual(com.jubayed.baithak.data.Pace.Of.READS) ?: 400).coerceAtLeast(20).toDouble(); val writes = (p.usual(com.jubayed.baithak.data.Pace.Of.WRITES) ?: 120).coerceAtLeast(5) / 10.0
        val mends = f.name == Fuller.better.files.single() && app.prefs.tries("mended:$call") == 0; val written = n * Writer.likely(talk / n) + if (n > 1) 5_000 else 0
        step(What.NOTES, 1_000 * (5 + (talk * (if (mends) 2.1 else 1.1) + 9_000 * n) / 3.8 / reads + (written * 1.08 + if (mends) (talk / 11_000 + 1) * 350 else 0) / 3.6 / writes)); return Way(steps)
    }

    // How hard the phone may work just now

    /** Looks every two seconds at how warm the phone is and whether anybody looks at it, for as long as there is work. */
    private val eye = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "pulse").apply { isDaemon = true } }
    private var beats: ScheduledFuture<*>? = null; private var beaten = 0L; private var heldFor = 0L
    @Volatile private var ease = Ease(8, 10)
    /** The model that is answering just now, where it can be told to rest. */
    @Volatile private var chipped: Chip? = null
    private fun beat() = synchronized(eye) { if (beats == null) { beaten = ticks(); beats = eye.scheduleWithFixedDelay({ runCatching { pulse() }.onFailure { Log.w("Baithak", "pulse: $it") } }, 0, 2, TimeUnit.SECONDS) } }
    private fun still() = synchronized(eye) { beats?.cancel(false); beats = null; if (cooling) { cooling = false }; heldFor = 0 }
    private fun pulse() {
        val d = doing ?: return; val now = ticks(); val since = now - beaten; beaten = now
        val e = app.pace.ease(cooling); val hot = e.waits && !Live.on; val hold = held && !Live.on; val was = cooling; cooling = hot && !hold; ease = if (hold) Ease.HALT else e
        if (cooling || hold) stood += since; heldFor = if (hold) heldFor + since else 0
        chipped?.let { b -> b.ease(ease); app.pace.brainHeat()
            // A call that begins goes first, and after a few minutes of a pause the model gives its memory back.
            if (heldFor > PATIENCE) cancel = true; if (Live.on || urgent || cancel) b.halt() }
        tell(d.call, d.what); val x = doing ?: return; if ((x.share * 100).toInt() != (d.share * 100).toInt() || x.left != d.left || was != cooling) App.changed()
    }
    /** A rest after [took] ms of work on the processor, which is spread over more parts of the phone than the graphics chip and needs half of it. A call that goes on is never kept waiting. */
    private fun breathe(took: Long) {
        if (Live.on || urgent) return; var left = took * maxOf(0, ease.rest) / 32
        while (!Live.on && !urgent && !cancel && (ease.waits && !held || left > 0)) { val n = if (ease.waits) 500L else minOf(left, 500L); Thread.sleep(n); if (!ease.waits) left -= n }
    }

    /** The owner wants it quiet now: everything that is not needed for a running call stands still until it is told to go on, or the next call is over. */
    var held: Boolean get() = app.prefs.held; set(v) { if (app.prefs.held == v) return; app.prefs.held = v; eye.execute { runCatching { pulse() } }; App.changed(); if (!v) wake() }
    /** Whether a call that has its notes already may get newer ones now: that is heavy work which nobody waits for, so it is done while the phone is on its charger, unless its owner asked for it. */
    private fun suits(c: Call) = !c.renewed || app.prefs.tries("now:${c.id}") > 0 || app.pace.plugged
    /** Whether anything waits that would be done now. */
    val due: Boolean get() = app.store.calls("stage IN ('WORDS','NOTES') AND IFNULL(trouble, '') NOT IN ('$NO_MODEL','$NO_WORDS')").any { !held && suits(it) }
    /** Whether newer notes wait for the charger. */
    fun waits(c: Call) = c.renewed && !suits(c)

    /** What a call that is half done needs to go on: the voices as far as they were sorted, and what the model has said. */
    private fun half(call: Long) = File(app.filesDir, "half/$call")
    val busy get() = doing != null
    /** The sound of a call whose notes are done is being made small. */
    @Volatile var packing = false; private set
    private var idle: List<() -> Unit> = emptyList()

    /** Looks for work. Cheap when there is none. */
    fun wake() { hand.execute { if (app.store.waiting() > 0) WorkJob.plan(app, due); runCatching { while (!urgent && step()) Unit }.onFailure { Log.e("Baithak", "bench", it); doing = null }; doing = null; way = null; still(); if (app.store.waiting() == 0) WorkJob.over(app); if (!Live.on && !urgent && !models.busy) slim(); App.changed(); tidyUp?.cancel(false); tidyUp = hand.schedule({ close() }, if (brain != null) 6 else 45, TimeUnit.SECONDS); lookAgain(); val i = synchronized(this) { idle.also { idle = emptyList() } }; i.forEach { it() } } }
    private var looks = 0; private var next: ScheduledFuture<*>? = null
    /** Something still waits though nothing keeps it from being done: whatever stopped it, it is looked at again, a few times and then not until somebody opens the app. */
    private fun lookAgain() { next?.cancel(false); if (Live.on || urgent || !due) { looks = 0; return }; if (looks++ < 6) next = hand.schedule({ wake() }, 20L * looks, TimeUnit.SECONDS) }
    /** The speech model of an earlier version is packed smaller when there is nothing else to do. It is closed for that: both would not fit beside it. */
    private fun slim() { if (!SpeechModel.BEST.canSlim(models.root)) return; close(); models.slim { if (urgent || Live.on) throw CancellationException() } }
    /** Calls [then] once everything that is waiting now has been done. */
    fun whenIdle(then: () -> Unit) { synchronized(this) { idle = idle + then }; wake() }
    /** The phone is short of memory, or nobody needs the models: they go, and come back when wanted. */
    fun rest() { hand.execute { if (!busy) close() } }
    private fun close() { recognizer?.close(); recognizer = null; opened = ""; brain?.close(); brain = null; brainOf = null }

    private fun step(): Boolean {
        val s = app.store; val live = app.prefs.live && !weak()
        for (c in s.calls("stage IN ('LIVE','WORDS','NOTES')")) {
            if (c.stage == Stage.LIVE && !live) continue; if (c.stage != Stage.LIVE && (held || !suits(c))) continue
            if (c.stage != Stage.NOTES) {
                val rows = next(c); val row = rows.firstOrNull()
                if (row != null) {
                    if (passed[c.id] == passing(c)) continue
                    if (try { val t = android.os.SystemClock.elapsedRealtime(); words(c, rows).also { if (it) stumbles.clear(); if (c.stage != Stage.LIVE) breathe(android.os.SystemClock.elapsedRealtime() - t) } } catch (e: CancellationException) { throw e } catch (e: Throwable) { stumbled(c, row, e); true }) return true
                    continue
                }
                if (c.stage == Stage.LIVE) continue
                app.pace.written(); s.stage(c.id, Stage.NOTES); return true
            }
            if (c.id in later) { if (Live.on) continue; later -= c.id }
            try { notes(c) } catch (e: CancellationException) { throw e } catch (e: Throwable) { failed(c, e) }
            return true
        }
        return false
    }

    /** The speech model that is used: the one that was chosen, or else the best that is here. */
    private fun speech(): SpeechModel? = app.prefs.speech?.takeIf(models::has) ?: SpeechModel.entries.firstOrNull(models::has)
    private var pause: ScheduledFuture<*>? = null
    /**
     * What is written down next: stretches of one side that follow each other closely, up to half a minute in all, because more is
     * understood that way (see [Together]). While the call goes on, a stretch waits a little for the ones that may follow it.
     */
    private fun next(c: Call): List<Row> {
        val all = app.store.wordless(c.id); if (all.isEmpty()) return all; if (speech() != SpeechModel.BEST) return all.take(1); val live = c.id == Live.call; var waits = false
        val ready = com.jubayed.baithak.core.Who.entries.mapNotNull { w -> val l = all.filter { it.who == w }; val (n, closed) = Together.first(l.map { it.from to it.to }); if (n == 0) null else if (live && !closed && Live.ms - l[n - 1].to < Together.GAP + 1_000) { waits = true; null } else l.take(n) }.minByOrNull { it[0].from }
        if (ready == null && waits) { pause?.cancel(false); pause = hand.schedule({ wake() }, 2, TimeUnit.SECONDS) }; return ready ?: emptyList()
    }

    /** Stretches that could not be written down, one after the other, and how often each was tried; and calls that are left alone until something changes. */
    private val stumbles = LinkedHashMap<Long, Int>(); private val passed = HashMap<Long, String>()
    private fun passing(c: Call) = "${c.stage} ${app.prefs.speech}"

    /**
     * Writing down a stretch went wrong in a way that nobody thought of. It gets a second try with the model opened anew. Then it is left out, and
     * the rest of the call goes on. If the model does not even open, or fails three stretches in a row, the call says so and holds up no other.
     */
    private fun stumbled(c: Call, row: Row, e: Throwable) {
        Log.e("Baithak", "words of call ${c.id}", e); app.pace.trouble(e); val open = recognizer != null; close(); val n = (stumbles[row.id] ?: 0) + 1; stumbles[row.id] = n; if (n < 2) return
        if (open && stumbles.size < 3) app.store.words(row.id, "") else { stumbles.clear(); passed[c.id] = passing(c); if (c.stage == Stage.WORDS) app.store.stage(c.id, c.stage, NO_WORDS) }
    }

    /** Something went wrong that nobody thought of. The call keeps its words, says so, and can be tried again; the others go on. */
    private fun failed(c: Call, e: Throwable) {
        Log.e("Baithak", "notes of call ${c.id}", e); app.pace.trouble(e); brain?.close(); brain = null; fuller = false
        val s = app.store; runCatching { if (s.notes(c.id) == null) s.notes(c.id, CallNotes(app.getString(com.jubayed.baithak.R.string.title_bare, Said.day(c.day, null)), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())) }.onFailure { Log.e("Baithak", "not even that", it) }
        s.stage(c.id, Stage.READY, FAILED)
    }

    /** Little battery and no charger: the words can wait until the call is over. */
    private fun weak(): Boolean = app.getSystemService(BatteryManager::class.java).run { !isCharging && getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..15 }

    /** False when it cannot be done now: no speech model is on the phone. */
    private fun words(c: Call, rows: List<Row>): Boolean {
        val m = speech(); val from = rows.first().from; val to = rows.last().to
        if (m == null) { if (c.stage != Stage.LIVE && c.trouble != NO_MODEL) app.store.stage(c.id, c.stage, NO_MODEL); return false }
        val raw = app.store.raw(c.id); if (!raw.exists()) { rows.forEach { app.store.words(it.id, "") }; return true }
        val total = maxOf(1L, c.ms); at(c.id, What.WORDS, (from.toFloat() / total).coerceIn(0f, 1f))
        val terms = app.store.terms(); val key = m.id + terms.hashCode()
        if (opened != key) { recognizer?.close(); recognizer = null; recognizer = m.open(models.root, THREADS, terms.take(40), if (m == SpeechModel.BOTH) Sherpa.BANGLA else null); opened = key }
        val sound = CallAudio(raw).use { it.read(rows[0].who, from * 16, to * 16) }
        val t = android.os.SystemClock.elapsedRealtime(); val said = try { recognizer!!.words(sound).also { if (!Live.on) app.pace.wrote(to - from, android.os.SystemClock.elapsedRealtime() - t) } } catch (e: Exception) { Log.w("Baithak", "words: $e"); Heard.NOTHING }
        // Spelt the way the owner spells it; every word keeps the moment it was said.
        val put = runCatching { known(terms).on(Fixes(app.store.fixes()).on(said.text)) }.getOrElse { app.pace.trouble(it); said.text }; val length = (to - from).toInt()
        val starts = runCatching { if (put == said.text) said.starts else WordTimes.fit(WordTimes.split(said.text), said.starts, put, length) }.getOrDefault(IntArray(0))
        Together.share(put, starts, rows.map { (it.from - from).toInt() to (it.to - from).toInt() }).forEachIndexed { i, (t, s) -> app.store.words(rows[i].id, t, WordTimes.write(s)) }; return true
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
        // A phone that stopped the app twice over this would do it a third time: the notes matter more than the names.
        val key = "voices:${c.id}"; val turns = File(half(c.id), "turns"); if (app.prefs.tries(key) >= 2 && !turns.exists() || app.prefs.tries(key) >= 4) { s.voices(c.id, 1); app.prefs.tries(key, 0); return }
        app.prefs.tries(key, app.prefs.tries(key) + 1); at(c.id, What.VOICES, 0f); cancel = false
        recognizer?.close(); recognizer = null; opened = ""
        val there = s.inIt(c.id); val two = !c.flat && !c.group && c.name != null; val least = if (two) maxOf(15_000L, talk / 12) else maxOf(2_500L, talk / 80)
        try {
            val sorted = CallAudio(raw).use { a -> val even = com.jubayed.baithak.core.audio.Evened(a.frames, { x, y -> a.read(Who.THEM, x, y) }) { !cancel }; VoiceModels.sort(models.root, THREADS, a.frames, rows.map { it.from to it.to }, least, even::read, most = there.size.takeIf { it > 0 } ?: Int.MAX_VALUE, kept = turns) { p -> at(c.id, What.VOICES, p); !cancel } } ?: return Unit.also { app.prefs.tries(key, 0) }
            val by = ByVoice(sorted); val n = by.voices.size
            if (n > 1) { for (r in rows) s.cut(c.id, r, by.cut(r.from, r.to, r.text!!, WordTimes.read(r.starts)), first = 1); if (c.flat) s.flat(c.id, false) }
            s.voices(c.id, maxOf(1, n))
            if (n > 1) { s.forgetGuesses(c.id); WhoIsWho.guess(s.transcript(c.id), s.call(c.id)!!.people).forEach { (v, name) -> s.call(c.id, v, spell(name, there), sure = false) }; last(c.id, n, there) }
        } catch (e: Throwable) {
            // The call is not lost over this: it has its words, and "the others" stay one.
            Log.w("Baithak", "voices of call ${c.id}: $e"); app.pace.trouble(e); s.voices(c.id, 1)
        }
        app.prefs.tries(key, 0)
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
                unpack(call); half(call).deleteRecursively()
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
        return hand.submit(java.util.concurrent.Callable { try { val s = app.store; val c = s.call(call); if (c == null || c.stage == Stage.LIVE || !unpack(call)) false else { app.prefs.tries("mended:$call", 0); s.goOn(call, ear, s.raw(call).length() / 4); true } } catch (e: Exception) { Log.w("Baithak", "going on with call $call: $e"); false } finally { urgent = false } }).get().also { wake() }
    }

    /** On loudspeaker, the others' words that came back through the owner's microphone are taken out. */
    private fun echoes(c: Call) {
        val rows = app.store.rows(c.id).filter { !it.text.isNullOrBlank() }; val (mine, theirs) = rows.partition { it.who == Who.ME }; if (mine.isEmpty() || theirs.isEmpty()) return
        fun said(r: Row) = Echo.Said(r.from, r.to, r.text!!)
        for (i in Echo.of(mine.map(::said), theirs.map(::said))) app.store.words(mine[i].id, "")
    }

    /** The language model has come: the latest calls get their notes from it too, at once where only the rules wrote them, and on the charger where a model did. What was ticked, moved or written by hand stays. */
    fun fullerNow(most: Int = 4, asked: Boolean = false) { if (asked) held = false; hand.execute { val s = app.store; val by = models.brain?.nameWithoutExtension ?: return@execute; s.calls("stage='READY' AND began>?", System.currentTimeMillis() - 30L * 86_400_000).take(most).filter { c -> s.notes(c.id)?.let { it.by != by } == true }.forEach { if (asked || s.notes(it.id)?.told == false) app.prefs.tries("now:${it.id}", 1); s.stage(it.id, Stage.NOTES) } }; wake() }

    private fun notes(call: Call) {
        if (app.store.call(call.id)?.stage == Stage.NOTES) at(call.id, What.NOTES, 0f)
        echoes(call); voices(call); if (urgent) return; val c = app.store.call(call.id) ?: return
        val s = app.store; if (doing?.let { it.call == c.id && it.what == What.NOTES } != true) at(c.id, What.NOTES, 0f); cancel = false
        var said = s.transcript(c.id); s.lanes(c.id, lanes(s.rows(c.id), c.ms))
        if (said.sumOf { it.text.length } < 12) { s.stage(c.id, Stage.EMPTY); s.raw(c.id).let { if (it.exists()) { Sound.pack(it, s.sound(c.id)); it.delete() } }; return }
        val jots = s.jots(c.id).lines().map(String::trim).filter(String::isNotEmpty)
        var draft = rules(c, said, jots)
        val first = models.brain?.takeIf { app.prefs.fuller }; val from = android.os.SystemClock.elapsedRealtime(); var best = draft; var stopped = false; var sofar: CallNotes? = null; val key = "brain:${c.id}"
        if (first != null) {
            var f: File = first
            if (Live.on) { later += c.id; return }
            // Stopped again and again without getting any further: this phone has no room for the model just now.
            var name = f.nameWithoutExtension; fun further() { val far = Kept(NoBrain, half(c.id), name).count; if (far > app.prefs.tries("$key:far")) { app.prefs.tries(key, 0); app.prefs.tries("$key:far", far) } }
            while (true) {
                if (Live.on || urgent || held) { app.prefs.tries(key, 0); if (Live.on) later += c.id; return }
                further()
                if (app.prefs.tries(key) >= 3) {
                    // There is a smaller one that writes them too: the bigger one is not asked again.
                    if (f.name == Fuller.better.files.single()) app.prefs.broken = f.name; val other = models.brain
                    if (other == null || other == f) { stopped = true; break }
                    brain?.close(); brain = null; f = other; name = f.nameWithoutExtension; app.prefs.tries(key, 0)
                }
                app.prefs.tries(key, app.prefs.tries(key) + 1)
                var got: CallNotes? = null; fuller = true; try { got = think(c, f) { b ->
                    val held = Kept(gently(b), half(c.id), name); fun on(p: Float): Boolean { at(c.id, What.NOTES, p); return !cancel && !urgent && !Live.on }
                    // First the words that were misheard, once for each call, where the graphics chip reads it all in seconds. The notes are then written from the better ones.
                    // Only the bigger model knows enough for it: the smaller one finds next to nothing, and turns in circles.
                    val first = if (f.name == Fuller.better.files.single() && (b as? Chip)?.gpu == true && app.prefs.tries("mended:${c.id}") == 0) .08f else 0f
                    if (first > 0) mended(c.id, held, said) { on(it * first) }?.let { if (it > 0) { said = s.transcript(c.id); draft = rules(c, said, jots) } }
                    Writer.write(held, c.info, said, draft, jots, name, soon = { n -> sofar = n; if (c.title == null) s.sofar(c.id, n) }) { p -> look(p); on(first + p * (1 - first)) }
                } } finally { fuller = false }
                // The model's program was stopped, not this app: what it has answered is kept, so it is started again for the rest.
                if (got == null) { Thread.sleep(3_000); continue }; best = got
                if (Live.on && !best.told) { app.prefs.tries(key, 0); later += c.id; return }; if ((cancel || urgent || held) && !best.told) { app.prefs.tries(key, 0); if (held) { brain?.close(); brain = null }; return }
                break
            }
            // The topics it did find are worth more than none, and "Try again" goes on from there.
            if (stopped) sofar?.let { best = it.copy(tasks = draft.tasks) }
            app.prefs.tries(key, 0); app.prefs.tries("$key:far", 0); if (best.told && f.parentFile?.name in listOf(Fuller.better.id, Fuller.pack.id)) models.settled(f)
        }
        best = best.copy(made = System.currentTimeMillis(), took = ((android.os.SystemClock.elapsedRealtime() - from) / 1000).toInt())
        s.notes(c.id, best); app.prefs.tries("now:${c.id}", 0); if (c.renewed && best.told) s.fresh(c.id); if (!stopped) half(c.id).deleteRecursively(); if (stopped && said.size > 12) s.stage(c.id, Stage.READY, NO_ROOM)
        if (!c.renewed) CallService.ready(app, c.id)
        // The notes are there. Packing a recording of hours takes minutes, and the notification says that and no longer "Making the notes, 99%".
        val raw = s.raw(c.id); if (raw.exists()) {
            doing = null; way = null; packing = true; App.changed()
            try { if (app.prefs.keepDays == 0 || Sound.pack(raw, s.sound(c.id))) raw.delete() } finally { packing = false }
        }
    }

    /** Has the notes model put right what the speech model misheard; every word keeps the moment it was said. How many lines changed, or null when it was stopped. */
    private fun mended(call: Long, b: Brain, said: List<com.jubayed.baithak.core.Utterance>, step: (Float) -> Boolean): Int? {
        var over = false; val fixes = Mend.find(b, said) { p -> step(p).also { if (!it) over = true } }; if (over) return null
        var n = 0
        if (fixes.isNotEmpty()) for (r in app.store.rows(call)) { val t = r.text ?: continue; val put = Mend.put(t, fixes); if (put == t) continue; n++
            app.store.words(r.id, put, WordTimes.write(runCatching { WordTimes.fit(WordTimes.split(t), WordTimes.read(r.starts), put, (r.to - r.from).toInt()) }.getOrDefault(IntArray(0)))) }
        app.prefs.tries("mended:$call", 1); return n
    }

    /** The notes that need no model, in a second or two. */
    internal var rules: (Call, List<com.jubayed.baithak.core.Utterance>, List<String>) -> CallNotes = { c, said, jots -> Engine(c.info).notes(said, app.store.marks(c.id), jots) }

    /** Runs the owner's language model, if there is room for it. The speech model steps aside first. */
    private fun think(c: Call, file: File, work: (Brain) -> CallNotes): CallNotes? {
        recognizer?.close(); recognizer = null; opened = ""
        return try {
            app.pace.brainBegins(); val b = ready(file); chipped = (b as? Chip)?.also { it.ease(ease) }
            val t = android.os.SystemClock.elapsedRealtime(); var seen = false; look = { p -> if (!seen && p > .25f) { seen = true; app.pace.add(com.jubayed.baithak.data.Pace.Of.BRAIN, app.pace.memory(when (b) { is Chip -> b.pid; is LlamaServer -> b.pid; else -> 0 })) } }
            work(b).also { if (it.told) { app.pace.add(com.jubayed.baithak.data.Pace.Of.TOLD, ((android.os.SystemClock.elapsedRealtime() - t) / 1000).toInt()); app.pace.brainOver((b as? Chip)?.eased ?: 0) } }
        } catch (e: Exception) { Log.w("Baithak", "the language model gave up on call ${c.id}: $e"); app.pace.trouble(e)
            // What went wrong on the graphics chip is done on the processor from now on; and if that cannot either, by the model that was here before.
            if ((brain as? Chip)?.gpu == true) app.prefs.chip = "$here cpu"; brain?.close(); brain = null; null } finally { chipped = null }
    }

    /** How a model in Google's form is run: the file, on the graphics chip or not, how many threads, and how much it can hold. */
    internal var chip: (File, Boolean, Int, Int) -> Chip = { f, gpu, threads, room -> Quick(app, f, gpu, threads, room) }
    private val phone by lazy { "${android.os.Build.FINGERPRINT} ${app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode}" }
    private var here = ""
    /**
     * Opens what writes the notes. The graphics chip gets the work once it has shown that it reckons right on this phone, else the processor. Until
     * then it counts as one that cannot: should the whole phone give in over it, the next try goes the other way.
     */
    private fun ready(file: File): Brain {
        brain?.let { if (brainOf == file) return it; it.close(); brain = null }; brainOf = file
        if (!file.name.endsWith(Fuller.CHIP)) { val dir = File(app.applicationInfo.nativeLibraryDir); app.pace.engine = "llama"; return LlamaServer(File(dir, "libllama_server.so"), dir, file, File(app.cacheDir, "brain.sock"), THREADS, 6_144, { wire(it) }).also { brain = it } }
        here = "$phone ${file.name}"; val how = app.prefs.chip.takeIf { it.startsWith("$here ") }?.substringAfterLast(' ')
        if (how == null || how == "gpu") {
            if (how == null) app.prefs.chip = "$here cpu"; val b = chip(file, true, THREADS, ROOM)
            val fine = try { b.open(); how == "gpu" || Chip.sane(b) } catch (e: Exception) { Log.w("Baithak", "the graphics chip: $e"); app.pace.trouble(e); false }
            if (fine) { app.prefs.chip = "$here gpu"; app.pace.engine = "gpu"; brain = b; return b }
            b.close(); app.prefs.chip = "$here cpu"
        }
        val b = chip(file, false, THREADS, ROOM); app.pace.engine = "cpu"
        try { b.open() } catch (e: Exception) { b.close(); if (how == "cpu") { app.prefs.chip = here + Models.NONE; app.prefs.broken = file.name }; throw e }
        brain = b; return b
    }
    /** A brain that notes how fast it is. How much it rests, and when it stands still, [pulse] tells it; one that cannot be told waits before the next question. */
    private fun gently(b: Brain): Brain = object : Brain by b {
        override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
            while ((ease.waits || held) && !cancel && !urgent && !Live.on) Thread.sleep(300)
            return b.answer(system, user, grammar, maxTokens, past, onText).also { (b as? Chip)?.pace?.let { p -> if (p.wrote > 40) { app.pace.add(com.jubayed.baithak.data.Pace.Of.READS, p.reads.toInt()); app.pace.add(com.jubayed.baithak.data.Pace.Of.WRITES, (p.writes * 10).toInt()) } } }
        }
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
        held = false; app.prefs.tries("now:$call", 1)
        hand.execute {
            val s = app.store
            try {
                if (unpack(call)) CallAudio(s.raw(call)).use { a ->
                    val spans = ArrayList<com.jubayed.baithak.core.audio.Span>(); cancel = false; at(call, What.WORDS, 0f)
                    if (com.jubayed.baithak.core.audio.CallListener.again(a, models.meter(Listening.NEAR), models.meter(), { p -> at(call, What.WORDS, p * .2f); !cancel }, spans::add) && spans.isNotEmpty()) { app.prefs.tries("mended:$call", 0); s.heardAgain(call, spans.sortedBy { it.from }) }
                }
            } catch (e: Exception) { Log.w("Baithak", "hearing call $call again: $e") }
        }
        wake()
    }

    /** Writes the notes again: after a correction, or with another model. */
    fun again(call: Long, words: Boolean) { held = false; app.prefs.tries("now:$call", 1); hand.execute { if (words) { app.prefs.tries("mended:$call", 0); app.store.forgetWords(call) }; app.store.stage(call, if (words) Stage.WORDS else Stage.NOTES) }; wake() }

    /** Sound older than the owner wants to keep goes; the words and the notes stay. */
    fun sweep() = hand.execute {
        val days = app.prefs.keepDays; if (days < 0) return@execute
        val limit = System.currentTimeMillis() - days * 86_400_000L
        app.store.calls("stage IN ('READY','EMPTY') AND began<?", limit).forEach { app.store.sound(it.id).delete(); app.store.raw(it.id).delete() }
    }

    private object NoBrain : com.jubayed.baithak.core.brain.Brain { override val context = 0; override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean) = ""; override fun count(text: String) = 0; override fun close() = Unit }

    companion object {
        const val NO_MODEL = "model"
        /** The speech model is there and does not work on this call. It is tried again when the app is opened, or when another model is chosen. */
        const val NO_WORDS = "words"
        /** The notes went wrong, and the owner can have them tried again. */
        const val FAILED = "failed"
        /** The language model was there, but this phone stopped it: the rules' notes stand in. */
        const val NO_ROOM = "room"
        /** Behind whatever is on the screen, but not in Android's background group, which on many phones means the two slowest cores. */
        private const val PACE = Process.THREAD_PRIORITY_DEFAULT + 6 * Process.THREAD_PRIORITY_LESS_FAVORABLE
        /** How much the notes model holds at once, in pieces of words. */
        private const val ROOM = 12_288
        /** How long a pause may be before the notes model gives its memory back. What it has not finished is written again. */
        private const val PATIENCE = 180_000L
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
