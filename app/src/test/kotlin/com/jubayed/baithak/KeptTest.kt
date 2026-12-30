package com.jubayed.baithak

import android.app.Notification
import android.app.NotificationManager
import android.database.sqlite.SQLiteDatabase
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.When
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.audio.Span
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.data.Store
import com.jubayed.baithak.ui.Paper
import com.jubayed.baithak.work.Morning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What the owner has said, ticked, changed and thrown away stays that way, through an update and through notes that are made again. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [36])
class KeptTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    @Before fun clean() = app.store.forgetEverything()

    private fun call(file: String = "release-call.tsv", name: String? = "Leo Martin"): Call {
        val s = app.store; val c = s.begin(System.currentTimeMillis() - 3_600_000, Source.CALL, ear = "e1", app = "com.whatsapp", name = name); var t = 1_000L
        File(System.getProperty("baithak.root"), "testdata/meetings/$file").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { l -> val (who, said) = l.split('\t'); s.add(c.id, if (who == "me") Who.ME else Who.THEM, t, t + 2_000); s.words(s.nextWordless(c.id)!!.id, said.removePrefix("+")); t += 2_400 }
        s.length(c.id, t); again(c.id); return s.call(c.id)!!
    }
    private fun again(id: Long) = app.store.run { notes(id, Engine(call(id)!!.info).notes(transcript(id), marks(id))) }

    /** A file as version 1.1 left it, opened by this one. */
    @Test fun whatVersionOnePointOneKeptIsStillHere() {
        val f = File(app.cacheDir, "old.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL("CREATE TABLE call(id INTEGER PRIMARY KEY AUTOINCREMENT, ear TEXT, app TEXT, name TEXT, grp INTEGER NOT NULL DEFAULT 0, began INTEGER NOT NULL, ms INTEGER NOT NULL DEFAULT 0, source TEXT NOT NULL, flat INTEGER NOT NULL DEFAULT 0, stage TEXT NOT NULL, title TEXT, short TEXT, notes TEXT, jots TEXT, seen INTEGER NOT NULL DEFAULT 0, trouble TEXT, lanes BLOB, voices INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE row(id INTEGER PRIMARY KEY, call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, who INTEGER NOT NULL, a INTEGER NOT NULL, b INTEGER NOT NULL, text TEXT, n INTEGER, voice INTEGER, at TEXT)"); db.execSQL("CREATE INDEX row_call ON row(call, a)")
            db.execSQL("CREATE TABLE mark(call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE task(id INTEGER PRIMARY KEY, call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, owner TEXT NOT NULL, owner_name TEXT, text TEXT NOT NULL, due TEXT, agreed INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0, frm TEXT NOT NULL)"); db.execSQL("CREATE INDEX task_open ON task(done, call)")
            db.execSQL("CREATE TABLE fix(heard TEXT PRIMARY KEY, put TEXT NOT NULL)"); db.execSQL("CREATE TABLE name(name TEXT PRIMARY KEY)"); db.execSQL("CREATE TABLE voice(call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, n INTEGER NOT NULL, name TEXT NOT NULL, sure INTEGER NOT NULL, PRIMARY KEY(call, n))")
            db.execSQL("INSERT INTO call(id, ear, name, began, ms, source, stage, title, voices) VALUES(7, 'x', 'Leo', 1766900000000, 60000, 'CALL', 'READY', 'The release', 2)"); db.execSQL("INSERT INTO row(call, who, a, b, text, voice) VALUES(7, 1, 0, 2000, 'We ship on Friday.', 2)")
            db.execSQL("INSERT INTO task(call, owner, text, due, agreed, done, frm) VALUES(7, 'ME', 'Write the runbook', '2026-12-30', 1, 0, '0')"); db.execSQL("INSERT INTO task(call, owner, text, agreed, done, frm) VALUES(7, 'THEM', 'Send the approval', 1, 1, '0')"); db.execSQL("INSERT INTO voice VALUES(7, 2, 'Priya', 1)"); db.version = 2
        }
        val moved = object : android.content.ContextWrapper(app) { override fun getDatabasePath(name: String) = f }
        Store(moved).use { s ->
            val c = s.calls().single(); assertEquals("The release", c.title); assertEquals(mapOf(2 to "Priya"), c.people); assertEquals("We ship on Friday.", s.rows(7).single().text)
            assertEquals(listOf("Write the runbook"), s.open().map { it.task.text }); assertEquals(LocalDate.of(2026, 12, 30), s.open()[0].task.due?.date); assertEquals(listOf("Send the approval"), s.finished().map { it.task.text }); assertEquals(0L, s.base(7))
            s.add(null, Task(Owner.ME, "Call the bank", emptyList())); assertEquals(2, s.open().size); s.hide(7, true); assertTrue(s.calls().isEmpty()); assertEquals(1, s.open().size)
        }
    }

    @Test fun whatTheOwnerDidToTheTasksOutlivesNewNotes() {
        val c = call(); val s = app.store; val all = s.tasks(c.id); assertTrue(all.size >= 4)
        s.done(all[0].id, true); s.change(all[1].id, "Write it all down for Maria"); s.drop(all[2].id); s.add(c.id, Task(Owner.ME, "Bring the badge", emptyList())); again(c.id); again(c.id)
        val now = s.tasks(c.id); val texts = now.map { it.task.text }
        assertTrue(now.single { it.task.text == all[0].task.text }.task.done); assertEquals(1, texts.count { it == "Write it all down for Maria" }); assertFalse(all[1].task.text in texts); assertFalse("a task that was removed came back", all[2].task.text in texts); assertEquals(1, texts.count { it == "Bring the badge" }); assertEquals(all.size, now.size)
    }

    /** Another writer words things its own way, or leaves them out: a tick is neither lost nor shown twice. */
    @Test fun aTickOutlivesOtherWords() {
        val c = call(); val s = app.store; val all = s.tasks(c.id); val a = all[0]; val b = all[1]; s.done(a.id, true); s.done(b.id, true); val n = s.notes(c.id)!!
        s.notes(c.id, n.copy(tasks = listOf(a.task.copy(text = "Make sure that ${a.task.text.replaceFirstChar(Char::lowercase)}", done = false), Task(Owner.THEM, "Bring the badge", listOf(9999)))))
        val now = s.tasks(c.id); assertEquals(now.toString(), listOf(a.task.text, b.task.text, "Bring the badge"), now.map { it.task.text }); assertEquals(listOf(true, true, false), now.map { it.task.done })
    }

    /** Heard again from the sound, a call has new words and keeps what is the owner's. */
    @Test fun aCallHeardAgainStartsWithNewStretches() {
        val c = call(); val s = app.store; s.mark(c.id, 5_000); s.jots(c.id, "ask about the badge"); s.add(c.id, Task(Owner.ME, "Bring the badge", emptyList())); s.heardAgain(c.id, listOf(Span(Who.THEM, 16_000, 48_000), Span(Who.ME, 50_000, 90_000)))
        assertEquals(listOf(1_000L, 3_125L), s.rows(c.id).map { it.from }); assertTrue(s.rows(c.id).all { it.text == null }); assertEquals(Stage.WORDS, s.call(c.id)!!.stage)
        s.rows(c.id).forEach { s.words(it.id, "We will send the list on Monday.") }; again(c.id); assertTrue(s.tasks(c.id).any { it.task.text == "Bring the badge" }); assertEquals("ask about the badge", s.jots(c.id)); assertEquals(1, s.marks(c.id).size)
    }

    @Test fun theMorningTellsWhatIsDue() {
        val s = app.store; val n = shadowOf(app.getSystemService(NotificationManager::class.java)); val today = LocalDate.of(2026, 12, 29)
        Morning.show(app, today); assertNull(n.allNotifications.firstOrNull { it.channelId == App.DUE })
        s.add(null, Task(Owner.ME, "Pay the generator bill", emptyList(), due = When(today))); s.add(null, Task(Owner.ME, "Call the bank", emptyList(), due = When(today.minusDays(2)))); s.add(null, Task(Owner.ME, "Far away", emptyList(), due = When(today.plusDays(3)))); s.add(null, Task(Owner.THEM, "Not mine", emptyList(), due = When(today)))
        Morning.show(app, today); val x = n.allNotifications.single { it.channelId == App.DUE }; println(x.extras.getString(Notification.EXTRA_TITLE) + " | " + x.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString(" / ")); assertEquals(2, x.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.size)
        app.prefs.morning = 9 * 60; Morning.plan(app, today.atTime(8, 0)); val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)); val at = { java.time.Instant.ofEpochMilli(alarms.scheduledAlarms.single().triggerAtMs).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime() }
        assertEquals(LocalDateTime.of(today, LocalTime.of(9, 0)), at()); Morning.plan(app, today.atTime(9, 1)); assertEquals(LocalDateTime.of(today.plusDays(1), LocalTime.of(9, 0)), at()); app.prefs.morning = -1; Morning.plan(app); assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun theRecordingAndThePaperCanBeHandedOn() {
        val c = call(); val s = app.store; s.sound(c.id).writeBytes("OggS".toByteArray() + ByteArray(5_000)); val f = Paper.sound(app, s.call(c.id)!!, s.sound(c.id)); assertTrue(f.name, f.name.endsWith(".ogg")); assertEquals(5_004L, f.length()); assertEquals("audio/ogg", Paper.kind(f.name)); assertTrue(s.sound(c.id).exists())
        val u = android.net.Uri.parse("content://${app.packageName}.paper/" + android.net.Uri.encode(f.name)); app.contentResolver.openInputStream(u).use { assertEquals('O'.code, it!!.read()) }
        // Robolectric has no PDF of its own: the pages are drawn on pictures instead.
        val sheets = ArrayList<android.graphics.Bitmap>(); val on = object : Paper.Press { override fun page(number: Int): android.graphics.Canvas { val b = android.graphics.Bitmap.createBitmap(Paper.W * 2, Paper.H * 2, android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(-1); sheets += b; return android.graphics.Canvas(b).apply { scale(2f, 2f) } }; override fun write(to: java.io.OutputStream) = to.write("%PDF".toByteArray()) }
        val p = Paper.make(app, s.call(c.id)!!, s.notes(c.id)!!, s.tasks(c.id), on); assertTrue(p.name, p.name.endsWith(".pdf")); assertFalse("only one waits at a time", f.exists()); assertTrue(sheets.size in 1..3)
        // Kept in the phone's Downloads, where every app finds it; what was only half written there goes again.
        class Shelf : android.content.ContentProvider() {
            var put: android.content.ContentValues? = null; var ready = false; var gone = false; var full = false; val file = File(app.cacheDir, "kept.pdf")
            override fun onCreate() = true
            override fun insert(u: android.net.Uri, v: android.content.ContentValues?): android.net.Uri { put = v; return android.net.Uri.withAppendedPath(u, "7") }
            override fun openFile(u: android.net.Uri, mode: String): android.os.ParcelFileDescriptor { if (full) throw java.io.FileNotFoundException("no room"); return android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.parseMode("rwt") or android.os.ParcelFileDescriptor.MODE_CREATE) }
            override fun update(u: android.net.Uri, v: android.content.ContentValues?, a: String?, b: Array<out String>?): Int { ready = v!!.getAsInteger("is_pending") == 0; return 1 }
            override fun delete(u: android.net.Uri, a: String?, b: Array<out String>?): Int { gone = true; return 1 }
            override fun getType(u: android.net.Uri) = "application/pdf"; override fun query(u: android.net.Uri, a: Array<out String>?, b: String?, c: Array<out String>?, d: String?): android.database.Cursor? = null
        }
        val shelf = Shelf(); shelf.attachInfo(app, android.content.pm.ProviderInfo().apply { authority = "media"; grantUriPermissions = true; exported = true }); org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media", shelf); val at = Paper.keep(app, p); assertTrue("$at", at.toString().startsWith("content://media/")); assertTrue(shelf.ready); assertEquals("%PDF", shelf.file.readText())
        assertEquals(p.name, shelf.put!!.getAsString("_display_name")); assertEquals("Download/Baithak", shelf.put!!.getAsString("relative_path")); assertEquals("application/pdf", shelf.put!!.getAsString("mime_type"))
        shelf.full = true; assertTrue(runCatching { Paper.keep(app, p) }.isFailure); assertTrue("what is half there goes", shelf.gone)
        sheets.forEachIndexed { i, b -> File(System.getProperty("shots"), "paper-$i.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
}
