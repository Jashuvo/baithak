package com.jubayed.baithak

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.adb.AdbKey
import com.jubayed.baithak.core.adb.PlayedPhone
import com.jubayed.baithak.core.adb.Tls
import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.CallListener
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.wire.EarDesk
import com.jubayed.baithak.core.wire.EarWire
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.setup.Helper
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.work.Live
import com.jubayed.baithak.work.Names
import org.conscrypt.Conscrypt
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A made call goes the whole way, from the helper's side to the notification, through the app's own service, database and speech model. */
@RunWith(RobolectricTestRunner::class)
class WholeCallTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val models = File(System.getProperty("baithak.models") ?: "${System.getProperty("baithak.root")}/local/models"); private val calls = File(System.getProperty("baithak.calls") ?: "${System.getProperty("baithak.root")}/local/calls")
    private class Phone : EarDesk.Phone { override val trouble: String? = null; override val hasMic = true; override fun quit() = Unit }
    private lateinit var desk: EarDesk; private lateinit var door: EarWire.Door
    private val spool = kotlin.io.path.createTempDirectory("spool").toFile()

    @Before fun start() {
        assumeTrue(File(models, "quick-en").exists() && File(calls, "release.wav").exists())
        Live.call = null; app.store.forgetEverything(); app.prefs.speech = SpeechModel.QUICK; val to = File(app.bench.models.root, "quick-en"); if (!to.exists()) Files.createSymbolicLink(to.toPath(), File(models, "quick-en").toPath())
        desk = EarDesk(spool, Phone()); door = EarWire.Door(app.prefs.port, app.prefs.secret, desk::answer); thread(isDaemon = true) { door.serve() }; Names.set(null)
    }
    @After fun stop() { if (::door.isInitialized) door.close(); spool.deleteRecursively() }

    private fun wav(name: String): ShortArray = RandomAccessFile(File(calls, name), "r").use { f -> val b = ByteArray(f.length().toInt() - 44); f.seek(44); f.readFully(b); ShortArray(b.size / 2) { ((b[it * 2].toInt() and 0xff) or (b[it * 2 + 1].toInt() shl 8)).toShort() } }
    private fun play(all: ShortArray, from: Int = 0, to: Int = all.size / 2) { val s = ShortArray(640); var at = from; while (at < to) { val n = minOf(320, to - at); System.arraycopy(all, at * 2, s, 0, n * 2); desk.sound(s, n); at += n; if (at % 16_000 == 0) Thread.sleep(3) } }
    private fun until(seconds: Int, what: String, t: () -> Boolean) { val end = System.nanoTime() + seconds * 1_000_000_000L; while (!t()) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20); check(System.nanoTime() < end) { "$what did not happen in $seconds s; ${app.store.calls()} ${app.bench.doing}" } } }
    private fun service(action: String) = Robolectric.buildService(CallService::class.java, Intent(action)).create().startCommand(0, 1)

    @Test fun aCallBecomesNotes() {
        val c = desk.begin("com.whatsapp", System.currentTimeMillis()); Names.set(Names.Seen("Leo Martin", false, System.currentTimeMillis()))
        val s = service(CallService.CALL); val talk = thread { play(wav("release.wav")); desk.finish() }
        until(20, "the live page") { Live.call != null && app.store.call(Live.call!!)?.name == "Leo Martin" }
        val on = shadowOf(s.get()).lastForegroundNotification.extras.getString(Notification.EXTRA_TITLE); println("while it goes on: $on")
        until(70, "the notes") { app.store.calls().singleOrNull()?.stage == Stage.READY }; talk.join()
        val call = app.store.calls().single(); val notes = app.store.notes(call.id)!!; println(com.jubayed.baithak.core.Share.text(call.info, notes))
        assertEquals("Leo Martin", call.name); assertTrue(call.ms in 145_000..156_000, "${call.ms}")
        assertTrue(notes.tasks.any { it.owner == Owner.ME && "runbook" in it.text.lowercase().replace(" ", "") }); assertTrue(notes.tasks.any { it.owner == Owner.THEM && "approval" in it.text.lowercase() }); assertTrue(notes.decisions.isNotEmpty())
        until(5, "the helper letting go") { spool.listFiles()!!.isEmpty() }; until(10, "the notification") { shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.any { it.channelId == App.NOTES } }
        println(shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.first { it.channelId == App.NOTES }.extras.run { getString(Notification.EXTRA_TITLE) + "\n" + getCharSequence(Notification.EXTRA_BIG_TEXT) })
        until(5, "the end of the service") { shadowOf(s.get()).isStoppedBySelf }
    }

    /** The app was killed a minute into the call. It comes back while the call goes on, and nothing is missing. */
    @Test fun aKilledAppPicksTheCallUpAgain() {
        val all = wav("release.wav"); val c = desk.begin("com.whatsapp", System.currentTimeMillis()); val cut = 63 * 16_000; play(all, 0, cut)
        val was = app.store.begin(c.began, Source.CALL, c.id, "com.whatsapp", "Leo Martin")
        CallAudio(app.store.raw(was.id)).use { a -> val m = app.bench.models; CallListener(a, m.meter(24f), m.meter()) { x -> app.store.add(was.id, x.who, x.from / 16, x.to / 16) }.feed(all.copyOf(cut * 2), cut) }
        c.drop(cut.toLong()); val before = app.store.rows(was.id).size; assertTrue(before > 8)
        val s = service(CallService.OVER); val talk = thread { play(all, cut); desk.finish() }
        until(70, "the notes") { app.store.calls().singleOrNull()?.stage == Stage.READY }; talk.join()
        val rows = app.store.rows(was.id); println("$before stretches before, ${rows.size} after; ${rows.joinToString(" ") { it.text ?: "" }.split(' ').size} words"); assertTrue(rows.size in 35..42); assertTrue(rows.groupBy { it.who }.values.all { r -> r.zipWithNext().all { (a, b) -> b.from >= a.to - 1 } })
        assertTrue(rows.joinToString(" ") { it.text ?: "" }.split(' ').size > 330); s.destroy()
    }

    /** Stopping in the middle keeps what was heard, and leaves the rest of the call alone. */
    @Test fun stoppingKeepsWhatWasHeard() {
        val all = wav("release.wav"); desk.begin("com.whatsapp", System.currentTimeMillis()); val s = service(CallService.CALL); play(all, 0, 50 * 16_000); until(20, "hearing it") { Live.ms > 45_000 }
        s.get().onStartCommand(Intent(CallService.MARK), 0, 2); s.get().onStartCommand(Intent(CallService.STOP), 0, 3); until(10, "the stop") { desk.now == null }; play(all, 50 * 16_000, 60 * 16_000)
        until(60, "the notes") { app.store.calls().singleOrNull()?.stage == Stage.READY }; val c = app.store.calls().single(); assertTrue(c.ms in 48_000..52_500, "${c.ms}"); assertEquals(1, app.store.marks(c.id).size); assertFalse(Live.on)
    }

    /** Stopped by mistake and started again while the call goes on: one note, with both parts in it. */
    @Test fun stoppedAndStartedAgainIsOneNote() {
        val all = wav("release.wav"); val first = desk.begin("com.whatsapp", System.currentTimeMillis()); val s = service(CallService.CALL); play(all, 0, 50 * 16_000); until(20, "hearing it") { Live.ms > 45_000 }
        s.get().onStartCommand(Intent(CallService.STOP), 0, 2); until(10, "the stop") { desk.now == null && !Live.on }; val was = app.store.calls().single().id
        // What the helper does then: see LookoutTest.
        desk.asking = EarDesk.Asked("com.whatsapp", System.currentTimeMillis(), first.id); s.get().onStartCommand(Intent(CallService.ASK), 0, 3); until(10, "the offer to go on") { Live.again == was }
        s.get().onStartCommand(Intent(CallService.YES), 0, 4); until(5, "the yes") { desk.asking!!.yes }; val after = desk.asking!!.after; desk.asking = null; desk.begin("com.whatsapp", System.currentTimeMillis(), after); s.get().onStartCommand(Intent(CallService.CALL), 0, 5)
        until(20, "the same call again") { Live.call == was }; val base = app.store.base(was); assertTrue(base in 48L * 16_000..53L * 16_000, "$base"); play(all, 60 * 16_000); desk.finish()
        until(70, "the notes") { !Live.on && app.store.calls().single().stage == Stage.READY }; val c = app.store.calls().single(); val rows = app.store.rows(was)
        println("${rows.size} stretches, ${c.ms} ms, joined at ${base / 16}"); assertEquals(was, c.id); assertTrue(c.ms in 136_000..146_000, "${c.ms}"); assertTrue(rows.any { it.to < base / 16 } && rows.any { it.from > base / 16 + 60_000 }); assertTrue(rows.groupBy { it.who }.values.all { r -> r.zipWithNext().all { (a, b) -> b.from >= a.to - 1 } }); assertTrue(rows.all { it.text != null })
        until(5, "the helper letting go") { spool.listFiles()!!.isEmpty() }
    }

    /** An app that nobody has spoken about yet: asked once, and its calls carry its name from then on. It keeps its sound to itself, and the notes say so. */
    @Test fun aCallFromAnyApp() {
        val pm = shadowOf(app.packageManager); pm.installPackage(android.content.pm.PackageInfo().apply { packageName = "com.discord"; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.discord"; nonLocalizedLabel = "Discord" } })
        app.prefs.rules = emptyMap(); desk.asking = EarDesk.Asked("com.discord", System.currentTimeMillis(), fresh = true); val s = service(CallService.ASK); until(10, "the ask") { Live.asking == "com.discord" && Live.fresh }
        val notes = shadowOf(app.getSystemService(NotificationManager::class.java)); until(5, "its notification") { notes.allNotifications.any { "Discord" in it.extras.getString(Notification.EXTRA_TITLE).orEmpty() } }; val n = notes.allNotifications.first { "Discord" in it.extras.getString(Notification.EXTRA_TITLE).orEmpty() }; println(n.actions.map { it.title }); assertTrue(n.actions.size in 2..3)
        s.get().onStartCommand(Intent(CallService.ALWAYS), 0, 2); until(5, "the yes") { desk.asking!!.yes }; until(5, "the rule at the helper") { desk.rules["com.discord"] == "on" }; assertEquals("on", app.prefs.rules["com.discord"]); desk.asking = null
        val call = desk.begin("com.discord", System.currentTimeMillis()); call.refused = true; Names.set(Names.Seen("Leo, Priya & Tanvir", true, System.currentTimeMillis(), "com.discord")); s.get().onStartCommand(Intent(CallService.CALL), 0, 3); val all = wav("release.wav"); val talk = thread { play(all, 0, 40 * 16_000); desk.finish() }
        until(20, "the live page") { Live.call != null && app.store.call(Live.call!!)?.name != null }; until(70, "the notes") { app.store.calls().singleOrNull()?.stage == Stage.READY }; talk.join()
        val c = app.store.calls().single(); assertEquals("com.discord", c.app); assertEquals("Discord", com.jubayed.baithak.data.Apps.label(app, c.app!!)); assertTrue(c.refused); assertTrue(c.group); assertEquals(listOf("Leo", "Priya", "Tanvir"), app.store.inIt(c.id)); assertEquals(listOf("com.discord" to 1), app.store.apps())
        // Asked twice about a new app without an answer, it is left alone from then on.
        for (i in 1..2) { desk.asking = EarDesk.Asked("com.some.game", System.currentTimeMillis(), fresh = true); s.get().onStartCommand(Intent(CallService.ASK), 0, 4 + i); until(10, "ask $i") { Live.asking == "com.some.game" }; desk.asking = null; s.get().onStartCommand(Intent(CallService.OVER), 0, 6 + i); until(10, "its end $i") { Live.asking == null } }
        assertEquals("off", app.prefs.rules["com.some.game"]); app.prefs.rules = emptyMap(); s.destroy()
    }

    private object Own : Tls { private val p = Conscrypt.newProvider(); override fun context() = javax.net.ssl.SSLContext.getInstance("TLSv1.3", p); override fun export(s: javax.net.ssl.SSLSocket, label: String, length: Int): ByteArray = Conscrypt.exportKeyingMaterial(s, label, null, length) }

    /** The helper is started the way a phone's owner would, against a played phone that records what it is told. */
    @Test fun theHelperIsStartedOnThePhoneItself() {
        door.close(); val bin = kotlin.io.path.createTempDirectory("bin").toFile(); val told = File(bin, "told")
        for (n in listOf("pm", "cmd", "settings", "setsid")) File(bin, n).apply { writeText("#!/bin/sh\necho \"$n $*\" >> $told\n[ \"$n $1\" = \"pm path\" ] && echo package:/data/app/x/base.apk\n[ \"$n $1\" = \"settings get\" ] && echo 1\n[ $n = setsid ] && { cat /data/local/tmp/baithak/secret > $bin/started; echo \$CLASSPATH >> $told; }\nexit 0\n"); setExecutable(true) }
        val key = AdbKey.loadOrMake(File(app.filesDir, "adbkey")); val port = 41_000 + (Math.random() * 900).toInt()
        PlayedPhone(Own, AdbKey.loadOrMake(File(bin, "phone")), key, port = port, setting = mapOf("PATH" to "$bin:/usr/bin:/bin")).use {
            Settings.Global.putInt(app.contentResolver, "adb_wifi_enabled", 1); Settings.Global.putInt(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1); app.prefs.paired = true
            shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS); assertEquals(Helper.Step.START, app.helper.step)
            // A helper from before the update is up: it still counts as ready, and gives way to the new one.
            val before = EarWire.Door(app.prefs.port, app.prefs.secret, { t -> val w = t.hear(); t.say(if (w == "state") """{"v":1,"trouble":null,"mic":true,"auto":"on","paused":false,"full":false,"now":null,"asking":null,"calls":[]}""" else "ok") }); thread(isDaemon = true) { before.serve() }
            app.helper.look(); until(5, "the old helper") { app.helper.ear?.version == 1 }; assertEquals(Helper.Step.READY, app.helper.step)
            thread(isDaemon = true) { while (!File(bin, "started").exists()) Thread.sleep(50); Thread.sleep(700); before.close(); door = EarWire.Door(app.prefs.port, app.prefs.secret, desk::answer); door.serve() }
            app.helper.look(start = true); until(25, "the helper") { app.helper.ear?.version == EarWire.VERSION }; until(5, "calm") { app.helper.doing == null }
            assertEquals(EarWire.VERSION, app.helper.ear!!.version); assertEquals(Helper.Step.READY, app.helper.step); println(told.readText()); assertTrue("app_process / com.jubayed.baithak.ear.Ear ${app.prefs.port}" in told.readText()); assertNotNull(File(bin, "started").readText().takeIf { it.length == 64 })
        }
        File("/data/local/tmp/baithak").deleteRecursively()
    }
}
