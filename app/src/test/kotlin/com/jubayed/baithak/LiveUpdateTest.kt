package com.jubayed.baithak

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Line
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.work.Live
import com.jubayed.baithak.work.LiveUpdate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The running call and the notes after it, as Android 16 and newer shows them beside the clock and on the lock screen. */
@RunWith(RobolectricTestRunner::class)
class LiveUpdateTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val list get() = app.getSystemService(NotificationManager::class.java)
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun now(): Notification { App.changed(); shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(60)); return shadowOf(list).getNotification(1) }
    private fun Notification.t(k: String) = extras.getCharSequence(k)?.toString()
    private val Notification.asks get() = extras.getBoolean("android.requestPromotedOngoing")
    /** Whether Android takes it for a Live Update: the first Android 16 by its own word, and every later one by the rule that stands in Android 17. */
    private val Notification.taken get() = LiveUpdate.built(Notification.Builder.recoverBuilder(app, clone()), true).hasPromotableCharacteristics() &&
        asks && flags and Notification.FLAG_ONGOING_EVENT != 0 && !t(Notification.EXTRA_TITLE).isNullOrEmpty() && t(Notification.EXTRA_TEMPLATE).let { s -> s == null || listOf("BigTextStyle", "CallStyle", "ProgressStyle", "MetricStyle").any { s.endsWith("$$it") } } && flags and Notification.FLAG_GROUP_SUMMARY == 0 && contentView == null && bigContentView == null && headsUpContentView == null && !extras.getBoolean(Notification.EXTRA_COLORIZED)
    private lateinit var service: CallService

    @Before fun start() { app.store.forgetEverything(); Live.call = null; Live.paused = false; Live.ms = 0; service = Robolectric.buildService(CallService::class.java).create().get() }
    @After fun stop() { doing(null); Live.call = null; Live.paused = false; Live.ms = 0 }
    /** The bench as it is in the middle of a step. */
    private fun doing(d: Bench.Doing?) { Bench::class.java.getDeclaredField("doing").apply { isAccessible = true }.set(app.bench, d) }

    /** What the list shows of it, as a picture to look at: -Dbaithak.shots=folder. */
    private fun shoot(n: Notification, name: String) = runCatching {
        val to = System.getProperty("baithak.shots") ?: return@runCatching; val v = Notification.Builder.recoverBuilder(app, n.clone()).createBigContentView().apply(app, FrameLayout(app)); val w = (app.resources.displayMetrics.density * 380).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, w, v.measuredHeight); val b = Bitmap.createBitmap(w, maxOf(1, v.measuredHeight), Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(android.graphics.Color.WHITE); v.draw(this) }; File(to, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.onFailure { println("no picture of $name: $it") }

    @Test fun aRunningCall() {
        val s = app.store; val before = s.begin(System.currentTimeMillis() - 86_400_000, Source.CALL, app = "com.whatsapp", name = "Leo Martin"); s.add(before.id, Who.ME, 0, 900); s.length(before.id, 60_000)
        s.notes(before.id, CallNotes("Lease", listOf(Line("The lease is ready.", listOf(1))), listOf(Task(Owner.ME, "Send the signed lease to the landlord", listOf(1), null, true)), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())); s.stage(before.id, Stage.READY)
        val c = s.begin(System.currentTimeMillis() - 600_000, Source.CALL, app = "com.whatsapp", name = "Leo Martin"); Live.call = c.id; Live.ms = 540_000; service.onStartCommand(Intent(CallService.CALL), 0, 1); val n = now()
        assertTrue(n.asks && n.taken, "Android would not take it: $n"); assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0); assertEquals("Taking notes with Leo Martin", n.t(Notification.EXTRA_TITLE))
        // The clock beside the clock runs by itself, over what has been noted, without the minute of break.
        assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)); assertNull(n.shortCriticalText); assertEquals(540_000.0, (System.currentTimeMillis() - n.`when`).toDouble(), 4_000.0); assertEquals(listOf("Mark", "Pause", "Stop"), n.actions.map { it.title.toString() })
        // Nobody who looks at the phone reads what is still to be done, and on a lock screen that keeps things private not even with whom.
        assertEquals("One thing open from last time", n.t(Notification.EXTRA_TEXT)); assertTrue(listOf(n.t(Notification.EXTRA_BIG_TEXT), n.t(Notification.EXTRA_TEXT)).none { "lease" in it.orEmpty() })
        val out = n.publicVersion!!; assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility); assertTrue(out.asks && out.taken); assertTrue(out.extras.keySet().none { k -> "Leo" in out.extras.get(k).toString() || "open" in out.extras.get(k).toString() }, out.extras.toString()); shoot(n, "now-1-call")
        // It neither sounds nor shakes, and does not pop up.
        val ch = list.getNotificationChannel(n.channelId); assertEquals(NotificationManager.IMPORTANCE_LOW, ch.importance); assertNull(ch.sound); assertFalse(ch.shouldVibrate())
        Live.paused = true; val p = now(); assertEquals("Paused", p.shortCriticalText); assertFalse(p.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)); assertEquals(listOf("Mark", "Go on", "Stop"), p.actions.map { it.title.toString() }); assertTrue(p.taken); shoot(p, "now-2-paused")
    }

    @Test fun theNotesAfterIt() {
        val s = app.store; val c = s.begin(System.currentTimeMillis() - 600_000, Source.CALL, app = "com.whatsapp", name = "Leo Martin"); s.length(c.id, 600_000)
        val parts = listOf(30, 70); doing(Bench.Doing(c.id, Bench.What.WORDS, .2f, 4, parts)); var n = now()
        assertTrue(n.asks && n.taken, "$n"); assertEquals("20%", n.shortCriticalText); assertEquals("Writing down what was said", n.t(Notification.EXTRA_TITLE)); assertEquals("Leo Martin  ·  About 4 min left", n.t(Notification.EXTRA_TEXT)); assertEquals("20%", n.t(Notification.EXTRA_SUB_TEXT))
        val b = Notification.Builder.recoverBuilder(app, n).style as Notification.ProgressStyle; assertEquals(20, b.progress); assertEquals(parts, b.progressSegments.map { it.length }); assertEquals(100, b.progressMax); shoot(n, "now-3-words"); assertEquals(listOf("Pause"), n.actions.map { it.title.toString() })
        // The app says the same as the notification, word for word where it counts.
        s.stage(c.id, Stage.NOTES); doing(Bench.Doing(c.id, Bench.What.NOTES, .7f, 1, parts)); n = now(); assertEquals("70%", n.shortCriticalText); assertEquals("Making the notes", n.t(Notification.EXTRA_TITLE)); assertEquals("Leo Martin  ·  Less than a minute left", n.t(Notification.EXTRA_TEXT)); shoot(n, "now-4-notes"); assertEquals(.7f, com.jubayed.baithak.ui.Tell.share(app, s.call(c.id)!!))
        doing(Bench.Doing(c.id, Bench.What.NOTES, .7049f, null, parts)); assertEquals(70, now().extras.getInt(Notification.EXTRA_PROGRESS)); doing(Bench.Doing(c.id, Bench.What.NOTES, 1f, null, parts)); assertEquals("99%", now().shortCriticalText, "it is not over before it is")
        // Its owner wants it quiet, and lets it go on: both from here.
        doing(Bench.Doing(c.id, Bench.What.NOTES, .75f, 2, parts)); app.bench.held = true; n = now(); assertEquals("Notes paused", n.t(Notification.EXTRA_TITLE)); assertEquals("Leo Martin  ·  Tap Go on to finish them", n.t(Notification.EXTRA_TEXT)); assertEquals("Paused", n.shortCriticalText); assertEquals(listOf("Go on"), n.actions.map { it.title.toString() }); shoot(n, "now-5-paused")
        app.prefs.held = false; n = now(); assertEquals("75%", n.shortCriticalText); assertEquals(listOf("Pause"), n.actions.map { it.title.toString() })
        // Between two calls there is nothing to follow, and nothing is claimed that isn't so.
        doing(null); n = now(); assertFalse(n.asks); assertEquals("Getting ready", n.t(Notification.EXTRA_TITLE)); assertEquals(0, n.actions?.size ?: 0)
    }

    /** Most of the words were written down while the call went on. That says nothing about the notes, which only begin when it is over. */
    @Test fun afterTheCall() {
        val s = app.store; val c = s.begin(System.currentTimeMillis() - 600_000, Source.CALL, app = "com.whatsapp", name = "Leo Martin"); for (k in 0..9) { s.add(c.id, Who.THEM, k * 50_000L, k * 50_000L + 40_000); if (k < 9) s.words(s.nextWordless(c.id)!!.id, "We talk about the lease and what it costs. ".repeat(12)) }; s.length(c.id, 600_000)
        val at = Bench::class.java.getDeclaredMethod("at", Long::class.java, Bench.What::class.java, Float::class.java).apply { isAccessible = true }; fun go(w: Bench.What, x: Float): Float { at.invoke(app.bench, c.id, w, x); Bench::class.java.getDeclaredMethod("tell", Long::class.java, Bench.What::class.java).apply { isAccessible = true }.invoke(app.bench, c.id, w); return app.bench.doing!!.share }
        Live.call = c.id; assertTrue(go(Bench.What.WORDS, .2f) < .3f); assertTrue(go(Bench.What.WORDS, .9f) > .8f); Live.call = null; val f = go(Bench.What.WORDS, .92f); assertTrue(f < .3f, "at $f with everything still to come"); assertTrue(go(Bench.What.NOTES, 0f) >= f); assertTrue(go(Bench.What.NOTES, .9f) > .8f)
    }

    /** A change that is told while the next one comes, for as long as you like, is told all the same, and not each one by itself. */
    @Test fun aStreamOfChanges() {
        idle(); var told = 0; val w = { told++; Unit }; App.watch(w); try { repeat(100) { App.changed(); shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(10)) } } finally { App.unwatch(w) }; assertTrue(told in 15..26, "told $told times in a second")
    }

    /** Only what runs right now stands beside the clock: neither the question at the start of a call, nor notes that are done. */
    @Test fun nothingElse() {
        val s = app.store; val c = s.begin(System.currentTimeMillis() - 600_000, Source.CALL, app = "com.whatsapp", name = "Leo Martin"); s.length(c.id, 600_000); s.notes(c.id, CallNotes("Lease", listOf(Line("The lease is ready.", listOf(1))), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())); s.stage(c.id, Stage.READY)
        CallService.ready(app, c.id); Live.asking = "com.whatsapp"; service.onStartCommand(Intent(CallService.ASK), 0, 1); Thread.sleep(300); idle(); Live.asking = null
        assertTrue(shadowOf(list).allNotifications.isNotEmpty()); assertTrue(shadowOf(list).allNotifications.none { it.asks }, shadowOf(list).allNotifications.joinToString { it.t(Notification.EXTRA_TITLE).orEmpty() })
    }
}
