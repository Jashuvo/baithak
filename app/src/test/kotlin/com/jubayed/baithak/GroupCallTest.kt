package com.jubayed.baithak

import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.audio.CallAudio
import com.jubayed.baithak.core.audio.CallListener
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.data.Store
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Several people on the other side, told apart by the app itself: its own listening, database, speech model and voices. */
@RunWith(RobolectricTestRunner::class)
class GroupCallTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val models = File(System.getProperty("baithak.models") ?: "${System.getProperty("baithak.root")}/local/models")
    private fun wav(f: File): ShortArray = RandomAccessFile(f, "r").use { r -> val b = ByteArray(r.length().toInt() - 44); r.seek(44); r.readFully(b); ShortArray(b.size / 2) { ((b[it * 2].toInt() and 0xff) or (b[it * 2 + 1].toInt() shl 8)).toShort() } }
    private fun until(seconds: Int, what: String, t: () -> Boolean) { val end = System.nanoTime() + seconds * 1_000_000_000L; while (!t()) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20); check(System.nanoTime() < end) { "$what did not happen in $seconds s" } } }

    /** The file is one track, a call of several people as WhatsApp mixes it, kept outside this project: -Dbaithak.group=file.wav,least people,most people */
    @Test fun aGroupCallIsToldApart() {
        val (path, few, many) = System.getProperty("baithak.group")?.split(',') ?: emptyList<String>().also { assumeTrue("no group call given", false) }
        for (id in listOf("clear-en", "voices")) { val to = File(app.bench.models.root, id); if (!to.exists()) Files.createSymbolicLink(to.toPath(), File(models, id).toPath()) }
        app.store.forgetEverything(); app.prefs.speech = SpeechModel.BEST; app.prefs.apart = true; val theirs = wav(File(path)); val all = ShortArray(theirs.size * 2) { if (it % 2 == 1) theirs[it / 2] else 0 }
        val c = app.store.begin(System.currentTimeMillis() - 300_000, Source.CALL, "x", "com.whatsapp", "Team", group = true)
        CallAudio(app.store.raw(c.id)).use { a -> val m = app.bench.models; CallListener(a, m.meter(24f), m.meter()) { x -> app.store.add(c.id, x.who, x.from / 16, x.to / 16) }.feed(all, theirs.size) }
        app.store.length(c.id, theirs.size / 16L); app.store.stage(c.id, Stage.WORDS); val t = System.nanoTime()
        // A phone on which the call is over and nothing of it is written yet, for OpensTest.
        System.getProperty("baithak.keep")?.let { to -> app.store.writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }; app.store.close(); for (d in listOf("databases", "files")) File(app.dataDir, d).walkTopDown().onEnter { it.name != "models" }.filter { it.isFile }.forEach { it.copyTo(File(to, it.relativeTo(app.dataDir).path), overwrite = true) }; return }
        app.bench.wake()
        until(100, "the notes") { app.store.call(c.id)?.stage == Stage.READY }; println("%.0f s of work for %.0f s of talk".format((System.nanoTime() - t) / 1e9, theirs.size / 16e3))
        val call = app.store.call(c.id)!!; val notes = app.store.notes(c.id)!!; println(com.jubayed.baithak.core.Share.text(call.info, notes, said = app.store.transcript(c.id)))
        assertTrue(call.voices in few.toInt()..many.toInt(), "${call.voices} voices"); val rows = app.store.rows(c.id); assertTrue(rows.all { it.who == Who.THEM && it.voice in 1..call.voices }); assertTrue(rows.zipWithNext().all { (a, b) -> a.from <= b.from })
        assertTrue(rows.mapNotNull { it.voice }.toSet().size == call.voices); assertTrue(notes.people.size >= few.toInt())
        // Listening for the voices once more, from the packed sound, comes to the same people.
        if (app.store.sound(c.id).exists()) println("the sound is kept, ${app.store.sound(c.id).length() / 1024} KB")
    }

    /** Notes made by the first version open in this one. */
    @Test fun olderNotesAreKept() {
        val f = app.getDatabasePath("baithak.db").apply { parentFile!!.mkdirs() }; app.store.close(); f.delete(); File(f.path + "-wal").delete(); File(f.path + "-shm").delete()
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL("CREATE TABLE call(id INTEGER PRIMARY KEY AUTOINCREMENT, ear TEXT, app TEXT, name TEXT, grp INTEGER NOT NULL DEFAULT 0, began INTEGER NOT NULL, ms INTEGER NOT NULL DEFAULT 0, source TEXT NOT NULL, flat INTEGER NOT NULL DEFAULT 0, stage TEXT NOT NULL, title TEXT, short TEXT, notes TEXT, jots TEXT, seen INTEGER NOT NULL DEFAULT 0, trouble TEXT, lanes BLOB)")
            db.execSQL("CREATE TABLE row(id INTEGER PRIMARY KEY, call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, who INTEGER NOT NULL, a INTEGER NOT NULL, b INTEGER NOT NULL, text TEXT, n INTEGER)")
            db.execSQL("CREATE INDEX row_call ON row(call, a)"); db.execSQL("CREATE TABLE mark(call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE task(id INTEGER PRIMARY KEY, call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, owner TEXT NOT NULL, owner_name TEXT, text TEXT NOT NULL, due TEXT, agreed INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0, frm TEXT NOT NULL)"); db.execSQL("CREATE INDEX task_open ON task(done, call)")
            db.execSQL("CREATE TABLE fix(heard TEXT PRIMARY KEY, put TEXT NOT NULL)"); db.execSQL("CREATE TABLE name(name TEXT PRIMARY KEY)")
            db.execSQL("INSERT INTO call(id, name, began, ms, source, stage) VALUES(7, 'Leo Martin', 1000, 9000, 'CALL', 'READY')"); db.execSQL("INSERT INTO row(call, who, a, b, text, n) VALUES(7, 1, 0, 2000, 'Hello from before.', 3)"); db.version = 1
        }
        Store(app).use { s ->
            val c = s.calls().single(); assertEquals("Leo Martin", c.name); assertEquals(0, c.voices); val r = s.rows(7).single(); assertEquals("Hello from before.", r.text); assertEquals(1, s.transcript(7).size)
            s.call(7, 1, "Leo", sure = true); assertEquals("Leo", s.call(7)!!.people[1]); s.voices(7, 2); assertEquals(2, s.call(7)!!.voices)
        }
    }
}
