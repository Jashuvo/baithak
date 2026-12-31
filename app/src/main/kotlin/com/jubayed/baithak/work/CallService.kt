package com.jubayed.baithak.work

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import com.jubayed.baithak.App
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.Share
import com.jubayed.baithak.data.Models
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.ui.MainActivity
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the app awake while a call is noted and while notes are written, and shows it all that time. The helper
 * starts it when a call begins; nobody but the helper and this app may.
 */
class CallService : Service() {
    private val hand = Executors.newSingleThreadExecutor()
    private val jobs = AtomicInteger()
    private var held = 0L
    /** While there is work the phone stays awake for it, however long it takes. */
    private val watch = { show(); val t = android.os.SystemClock.elapsedRealtime(); if (app.bench.held && !Live.on) { if (awake.isHeld) awake.release() } else if (app.bench.busy && (!awake.isHeld || t - held > 20 * 60_000L)) { held = t; awake.acquire(3 * 3_600_000L) } }
    /** The call itself keeps the phone awake; writing the notes after it, with the screen off, needs this. */
    private val awake by lazy { getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "baithak:notes").apply { setReferenceCounted(false) } }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); App.watch(watch) }
    override fun onDestroy() { App.unwatch(watch); hand.shutdown(); if (awake.isHeld) awake.release(); super.onDestroy() }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        front(mic = i?.action == MIC || (Live.on && Live.source == Source.MIC))
        awake.acquire(3 * 3_600_000L)
        when (i?.action) {
            ASK -> job { app.listening.drain(); if (Live.asking != null) ask() }
            CALL, OVER, null -> { if (i?.action == OVER) ignored(); unask(); job { app.listening.drain(); app.listening.recover() }; if (i == null) resume() }
            FETCH -> resume()
            YES -> { unask(); job(own = true) { app.listening.yes() } }
            ALWAYS -> { Live.asking?.let { app.helper.rule(it, "on") }; unask(); job(own = true) { app.listening.yes() } }
            NEVER -> { Live.asking?.let { app.helper.rule(it, "off") }; unask(); job(own = true) { app.listening.no() } }
            NO -> { unask(); job(own = true) { app.listening.no() } }
            MIC -> { jobs.incrementAndGet(); if (!app.listening.startMic(i.getLongExtra("into", 0).takeIf { it > 0 }) { done() }) done() }
            FILE -> { val from = i.data; if (from != null) job { Importer.take(app, from, i.getStringExtra("name")) } }
            MARK -> { Live.call?.let { app.store.mark(it, Live.ms) }; job(own = true) {} }
            PAUSE -> job(own = true) { app.listening.pause(!Live.paused) }
            STOP -> job(own = true) { app.listening.stop() }
            HOLD -> { app.bench.held = true; job(own = true) {} }
            GO -> { app.bench.held = false; job {} }
            WORK -> job {}
        }
        return START_STICKY
    }

    /** Downloads what is wanted, for as long as it takes, and puts it to use. */
    private fun resume() {
        val m = app.bench.models; val p = app.prefs.getting?.let(m::packs); if (p.isNullOrEmpty() || m.fetch is Models.Fetch.Going) { job(own = true) {}; return }
        job(own = true) { val now = m.hasFuller; awake.acquire(3 * 3_600_000L); val ok = m.fetch(p); if (ok || m.fetch == null) app.prefs.getting = null; if (ok && !now && m.hasFuller) app.bench.fullerNow() }
    }

    /** Runs [work], then waits for the notes; the service ends when nothing is left. [own]: beside a call that is being followed. */
    private fun job(own: Boolean = false, work: () -> Unit) {
        jobs.incrementAndGet()
        val run = Runnable { try { work() } catch (e: Exception) { android.util.Log.e("Baithak", "service", e) } finally { done() } }
        if (own) Thread(run, "service").start() else hand.execute(run)
    }
    private fun done() { app.bench.whenIdle { App.main.post { if (jobs.decrementAndGet() <= 0 && !Live.on) { app.bench.sweep(); if (app.bench.held && app.store.waiting() > 0) { show(); stopForeground(STOP_FOREGROUND_DETACH) } else stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } else show() } } }

    private fun front(mic: Boolean) {
        val type = when { Build.VERSION.SDK_INT < 34 -> if (mic && Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0; mic -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE; else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE }
        try { if (type == 0) startForeground(ID, note()) else startForeground(ID, note(), type) } catch (e: Exception) { android.util.Log.w("Baithak", "front: $e"); if (type != 0) runCatching { startForeground(ID, note()) } }
        shown = ""
    }

    /** A new app that was asked about twice without an answer is left alone from then on. Settings still list it. */
    private fun ignored() { val a = Live.asking?.takeIf { Live.fresh } ?: return; val n = app.prefs.unanswered(a) + 1; if (n >= 2) app.helper.rule(a, "off") else app.prefs.unanswered(a, n) }

    private fun ask() {
        val again = Live.again != null; val name = com.jubayed.baithak.data.Apps.label(this, Live.asking ?: ""); val fresh = !again && Live.fresh
        fun act(label: Int, action: String) = Notification.Action.Builder(null, getString(label), send(this, action)).build()
        getSystemService(NotificationManager::class.java).notify(ASK_ID, Notification.Builder(this, if (again) App.CALL else App.SETUP).setSmallIcon(R.drawable.ic_note).setColor(getColor(R.color.thread_0)).setContentTitle(if (again) getString(R.string.again_title) else if (fresh) getString(R.string.ask_new_title, name) else getString(R.string.ask_title)).setContentText(if (again) getString(R.string.again_text) else getString(if (fresh) R.string.ask_new_text else R.string.ask_text, name)).setTimeoutAfter(20 * 60_000L).setAutoCancel(true).apply { if (fresh) { addAction(act(R.string.ask_always, ALWAYS)); addAction(act(R.string.ask_once, YES)); addAction(act(R.string.ask_never, NEVER)) } else { addAction(act(if (again) R.string.again_yes else R.string.ask_yes, YES)); addAction(act(if (again) R.string.again_no else R.string.ask_no, NO)) } }.build())
    }
    private fun unask() { Live.asking = null; Live.again = null; Live.fresh = false; getSystemService(NotificationManager::class.java).cancel(ASK_ID) }

    private var shown = ""; private var early = false
    /** Redrawn only when its words change: a call lasts long and every update costs. */
    private fun show() { if (early && (Live.on || app.bench.busy)) { front(Live.on && Live.source == Source.MIC); return }; val n = note(); val k = "${n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)}|${n.extras.getCharSequence(Notification.EXTRA_TITLE)}|${n.extras.getCharSequence(Notification.EXTRA_TEXT)}|${n.actions?.size}|${Live.paused}|${n.extras.getInt(Notification.EXTRA_PROGRESS)}"; if (k != shown) { shown = k; getSystemService(NotificationManager::class.java).notify(ID, n) } }

    private fun note(): Notification {
        val live = Live.call?.let(app.store::call)
        val b = Notification.Builder(this, if (live != null) App.CALL else App.QUIET).setSmallIcon(R.drawable.ic_note).setColor(getColor(R.color.thread_0)).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(this, live?.id)).setVisibility(Notification.VISIBILITY_PRIVATE)
        // Looking whether there is anything to do takes a moment and is nobody's concern: Android shows it only if it goes on.
        early = live == null && !app.bench.busy && !app.bench.held; b.setForegroundServiceBehavior(if (early) Notification.FOREGROUND_SERVICE_DEFERRED else Notification.FOREGROUND_SERVICE_IMMEDIATE)
        fun act(label: Int, action: String) { b.addAction(Notification.Action.Builder(null, getString(label), send(this, action)).build()) }
        when {
            live != null -> {
                val name = live.name
                b.setContentTitle(if (Live.paused) getString(R.string.live_paused) else if (name != null) getString(R.string.live_with, name) else getString(R.string.live_on))
                val left = if (name != null) app.store.before(live) else emptyList()
                val text = when { Live.full -> getString(R.string.live_full); Live.refused -> getString(R.string.live_refused, com.jubayed.baithak.data.Apps.label(this, live.app ?: "")); Live.theirsAlone && live.source == Source.MIC -> getString(R.string.live_silenced); left.isNotEmpty() -> resources.getQuantityString(R.plurals.live_before, left.size, left.size); else -> getString(R.string.live_text) }
                // What is noted runs beside the clock, without the breaks. Who it is with stays off a lock screen that keeps things private, and what is still open is only counted there.
                val since = if (Live.ms > 0) System.currentTimeMillis() - Live.ms else live.began
                b.setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setWhen(since).setShowWhen(!Live.paused).setUsesChronometer(!Live.paused)
                b.setPublicVersion(Notification.Builder(this, App.CALL).setSmallIcon(R.drawable.ic_note).setColor(getColor(R.color.thread_0)).setOngoing(true).setContentTitle(getString(if (Live.paused) R.string.live_paused else R.string.live_on)).setWhen(since).setShowWhen(!Live.paused).setUsesChronometer(!Live.paused).also { LiveUpdate.of(it, if (Live.paused) getString(R.string.live_paused) else null) }.let { LiveUpdate.built(it, LiveUpdate.allowed(this) == true) })
                live.app?.let { b.setSubText(com.jubayed.baithak.data.Apps.label(this, it)) }; LiveUpdate.of(b, if (Live.paused) getString(R.string.live_paused) else null)
                act(R.string.act_mark, MARK); act(if (Live.paused) R.string.act_resume else R.string.act_pause, PAUSE); act(R.string.act_stop, STOP)
            }
            app.bench.models.fetch is Models.Fetch.Going && !app.bench.busy -> { val f = app.bench.models.fetch as Models.Fetch.Going; b.setContentTitle(getString(if (f.fuller) R.string.fetch_fuller else R.string.fetch_going)).setContentText(getString(if (f.waits != 0) f.waits else R.string.fetch_goes_on)).setProgress(100, (f.share * 100).toInt(), false); b.setSubText("${(f.share * 100).toInt()}%") }
            else -> {
                val d = app.bench.doing; val c = d?.let { app.store.call(it.call) }; val hold = app.bench.held; val cool = app.bench.cooling
                // Whose notes these are: a name, or else what the call is about, once that is known.
                val name = c?.name ?: c?.title; val left = d?.left?.let { if (it > 1) getString(R.string.time_left, Said.long(it * 60_000L)) else getString(R.string.time_soon) }
                b.setContentTitle(getString(if (hold) R.string.work_held else when (d?.what) { null -> if (app.bench.packing) R.string.work_packing else R.string.work_ready; Bench.What.NOTES -> R.string.work_notes; Bench.What.VOICES -> R.string.work_voices; Bench.What.WORDS -> R.string.work_words }))
                b.setContentText(listOfNotNull(name, if (hold) getString(R.string.work_held_text) else if (cool) getString(R.string.stage_cooling) else left).joinToString("  ·  ")).setShowWhen(false)
                // Between two calls there is nothing to follow, and nothing stands beside the clock.
                if (d != null) { val far = (d.share * 100).toInt().coerceIn(0, 99); b.setSubText("$far%"); LiveUpdate.way(b, this, far, d.parts); LiveUpdate.of(b, if (hold) getString(R.string.live_paused) else "$far%") }
                if (hold) act(R.string.act_resume, GO) else if (d != null) act(R.string.act_pause, HOLD)
            }
        }
        return LiveUpdate.built(b, LiveUpdate.allowed(this) == true)
    }

    companion object {
        private const val P = "com.jubayed.baithak."; private const val ID = 1; private const val ASK_ID = 2
        const val CALL = P + "call"; const val ASK = P + "ask"; const val OVER = P + "over"; const val YES = P + "yes"; const val NO = P + "no"; const val ALWAYS = P + "always"; const val NEVER = P + "never"
        const val MIC = P + "mic"; const val FILE = P + "file"; const val MARK = P + "mark"; const val PAUSE = P + "pause"; const val STOP = P + "stop"; const val WORK = P + "work"; const val HOLD = P + "hold"; const val GO = P + "go"; const val FETCH = P + "fetch"

        /** Downloads [packs] in the background. It goes on when the app is closed, and after a break. */
        fun fetch(app: App, packs: List<com.jubayed.baithak.core.speech.Pack>) { if (packs.isEmpty()) return; app.prefs.getting = packs.joinToString(",") { it.id }; start(app, FETCH) }
        fun start(c: Context, action: String, data: Uri? = null, name: String? = null, into: Long = 0) { val i = Intent(c, CallService::class.java).setAction(action); if (data != null) i.setData(data).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); i.putExtra("name", name).putExtra("into", into); runCatching { c.startForegroundService(i) }.onFailure { android.util.Log.w("Baithak", "start: $it") } }
        private fun send(c: Context, action: String) = PendingIntent.getForegroundService(c, action.hashCode(), Intent(c, CallService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        private fun open(c: Context, call: Long?) = PendingIntent.getActivity(c, (call ?: 0).toInt(), Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("call", call ?: 0L).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** The notes of a call are done: said once, with what matters in them. */
        fun ready(app: App, id: Long) {
            val c = app.store.call(id) ?: return; if (c.stage != Stage.READY || c.seen) return
            val mine = app.store.tasks(id).filter { !it.task.done && it.task.owner != com.jubayed.baithak.core.Owner.OTHER }
            val lines = ArrayList<String>(); c.short?.takeIf { it.isNotBlank() }?.let { lines += it }
            mine.take(4).forEach { t -> lines += "• " + Share.owner(t.task, c.info) + t.task.text.trimEnd('.') + (t.task.due?.let { " (${Said.day(it.date, java.time.LocalDate.now())})" } ?: "") }
            val n = Notification.Builder(app, App.NOTES).setSmallIcon(R.drawable.ic_note).setColor(app.getColor(R.color.thread_0)).setContentTitle(c.name?.let { "$it: ${c.title}" } ?: c.title).setContentText(lines.firstOrNull() ?: "").setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n"))).setAutoCancel(true).setContentIntent(open(app, id)).setVisibility(Notification.VISIBILITY_PRIVATE).build()
            app.getSystemService(NotificationManager::class.java).notify(1_000 + (id % 100_000).toInt(), n)
        }
    }
}

/** Takes in a recording that was shared to the app or picked in it. */
object Importer {
    fun take(app: App, from: Uri, name: String?) {
        val c = app.store.begin(began(app, from), Source.FILE, name = name, flat = true)
        try {
            app.store.stage(c.id, Stage.LIVE, "reading")
            val audio = com.jubayed.baithak.core.audio.CallAudio(app.store.raw(c.id)); val m = app.bench.models
            val l = com.jubayed.baithak.core.audio.CallListener(audio, m.meter(), m.meter()) { s -> app.store.add(c.id, s.who, s.from / 16, s.to / 16) }
            var told = 0L
            val heard = Sound.read(app, from) { s, n, apart, _ -> l.feed(s, n); if (audio.frames - told > 160_000) { told = audio.frames; app.store.length(c.id, audio.frames / 16); if (apart) app.store.flat(c.id, false) }; true }
            l.end(); val ms = audio.frames / 16; audio.close(); app.store.length(c.id, ms); app.store.flat(c.id, !heard.apart); app.store.stage(c.id, Stage.WORDS)
        } catch (e: Exception) { android.util.Log.w("Baithak", "import: $e"); app.store.forget(c.id); App.main.post { android.widget.Toast.makeText(app, app.getString(R.string.file_bad, e.message ?: ""), android.widget.Toast.LENGTH_LONG).show() } }
    }

    /** When it was recorded, as far as the file says; "tomorrow" is counted from there. */
    private fun began(app: App, u: Uri): Long = runCatching {
        android.media.MediaMetadataRetriever().run { setDataSource(app, u); val d = extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DATE); release(); java.time.LocalDateTime.parse(d!!.take(15), java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).atOffset(java.time.ZoneOffset.UTC).toInstant().toEpochMilli().takeIf { it > 1_000_000_000_000 }!! }
    }.recoverCatching { app.contentResolver.query(u, arrayOf(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)!!.use { c -> c.moveToFirst(); c.getLong(0).takeIf { it > 1_000_000_000_000 }!! } }.getOrDefault(System.currentTimeMillis())
}
