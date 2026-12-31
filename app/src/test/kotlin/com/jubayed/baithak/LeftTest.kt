package com.jubayed.baithak

import android.app.job.JobScheduler
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.ui.Tell
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.Live
import com.jubayed.baithak.work.WorkJob
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Calls whose notes were never finished: the app takes them up when it is opened again, and none of them stays without notes. */
@RunWith(RobolectricTestRunner::class)
class LeftTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    @Before fun clean() { app.store.forgetEverything(); Live.call = null; app.prefs.ran = 0 }

    /** A call that is written down, and waits for its notes. The talk is said over and over until it is [min] minutes long. */
    private fun left(file: String, min: Int, group: Boolean = false): Long {
        val s = app.store; val c = s.begin(System.currentTimeMillis() - min * 60_000L - 3_600_000, Source.CALL, app = "com.whatsapp", name = null, group = group, flat = false); val lines = File(System.getProperty("baithak.root")!!, "testdata/meetings/$file").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }; var t = 1_000L; var k = 0
        s.writableDatabase.beginTransaction()
        while (k < lines.size || t < min * 60_000L) { val (who, said) = lines[k++ % lines.size]; val len = 400L + said.length * 65; s.writableDatabase.execSQL("INSERT INTO row(call, who, a, b, text, voice) VALUES(?,?,?,?,?,?)", arrayOf<Any?>(c.id, if (who == "me") Who.ME.ordinal else Who.THEM.ordinal, t, t + len, said.removePrefix("+") + if (k > lines.size) " That was round ${k / lines.size}." else "", if (who == "me") 0 else 1 + k % if (group) 4 else 1)); t += len + 700 }
        s.writableDatabase.setTransactionSuccessful(); s.writableDatabase.endTransaction(); s.length(c.id, t); s.voices(c.id, if (group) 4 else 1); s.stage(c.id, Stage.NOTES); return c.id
    }
    private fun wait(what: String, until: () -> Boolean) { val t = System.nanoTime(); while (!until()) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20); assertTrue(System.nanoTime() - t < 60_000_000_000L, "waited too long for: $what (${app.bench.doing})") } }

    /** Two calls of a group, one of two and a half hours, as an older version left them. */
    @Test fun whatWaitedIsFinished() {
        val long = left("planning-call.tsv", 150, group = true); val short = left("release-call.tsv", 3, group = true); assertEquals(2, app.store.waiting()); val began = System.nanoTime()
        WorkJob.resume(app); wait("the service being asked for") { shadowOf(app).nextStartedService?.action?.endsWith(".work") == true }; app.bench.wake()
        wait("both notes") { app.store.waiting() == 0 && !app.bench.busy }; println("${app.store.rows(long).size} stretches of talk, both calls done in ${(System.nanoTime() - began) / 1_000_000} ms")
        for (id in listOf(long, short)) { val c = app.store.call(id)!!; assertEquals(Stage.READY, c.stage); assertNull(c.trouble); assertNotNull(c.title); assertTrue(app.store.notes(id)!!.overview.isNotEmpty(), "nothing in the notes of $id") }
        wait("nobody comes back for nothing") { app.getSystemService(JobScheduler::class.java).getPendingJob(5) == null }
    }

    /** Notes that go wrong, in whatever way, hold up nobody: the call can be read and says so, the next one is done, and a new version tries again. */
    @Test fun oneThatFailsHoldsUpNobody() {
        val bad = left("release-call.tsv", 3); val good = left("client-call.tsv", 3); val rules = app.bench.rules
        app.bench.rules = { c, said, jots -> if (c.id == bad) throw ExceptionInInitializerError(java.util.regex.PatternSyntaxException("a rule that this phone does not take", "\\b?", 2)) else rules(c, said, jots) }
        app.bench.wake(); wait("both") { app.store.waiting() == 0 && !app.bench.busy }
        assertEquals(Stage.READY, app.store.call(bad)!!.stage); assertEquals(Bench.FAILED, app.store.call(bad)!!.trouble); assertNotNull(app.store.notes(bad)); assertNull(app.store.call(good)!!.trouble); assertTrue(app.store.notes(good)!!.overview.isNotEmpty())
        val told = app.pace.trouble!!; println(told); assertTrue("PatternSyntaxException" in told && "phone" !in told, "what went wrong is told without a word of any call")
        app.bench.rules = rules; WorkJob.resume(app); wait("another try") { app.store.waiting() > 0 }; app.bench.wake(); wait("its notes") { app.store.waiting() == 0 && !app.bench.busy }; assertNull(app.store.call(bad)!!.trouble); assertTrue(app.store.notes(bad)!!.overview.isNotEmpty())
        assertTrue(app.store.notes(bad)!!.tasks.isNotEmpty() || app.store.tasks(bad).isNotEmpty())
        // The same version does not try again and again.
        app.store.stage(bad, Stage.READY, Bench.FAILED); WorkJob.resume(app); Thread.sleep(400); assertEquals(Stage.READY, app.store.call(bad)!!.stage)
    }

    /** A speech model that does not open: the call that needs it says so, the one behind it gets its notes, and the next opening of the app tries again. */
    @Test fun wordsThatFailHoldUpNobody() {
        val m = SpeechModel.BEST; val at = File(app.bench.models.root, m.id); m.pack.files.forEach { File(at, it).apply { parentFile!!.mkdirs() }.writeText("not a model") }; app.prefs.speech = m; assertTrue(app.bench.models.has(m))
        val s = app.store; val bad = s.begin(System.currentTimeMillis() - 7_200_000, Source.CALL, app = "com.whatsapp", name = "Nadia", group = false, flat = false).id; s.raw(bad).apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(16_000 * 4 * 30))
        for (k in 0..4) s.writableDatabase.execSQL("INSERT INTO row(call, who, a, b) VALUES(?,?,?,?)", arrayOf<Any?>(bad, k % 2, k * 5_000L, k * 5_000L + 4_000)); s.length(bad, 30_000); s.stage(bad, Stage.WORDS); val good = left("client-call.tsv", 3)
        try {
            app.bench.wake(); wait("the good one") { s.call(good)!!.stage == Stage.READY && !app.bench.busy }; val c = s.call(bad)!!; assertEquals(Stage.WORDS, c.stage); assertEquals(Bench.NO_WORDS, c.trouble); println("${Tell.stage(app, c, app.bench)} / ${app.pace.trouble}")
            assertTrue(s.rows(bad).none { it.text != null }, "nothing is thrown away"); assertEquals(0, s.waiting()); assertNotNull(app.pace.trouble); assertTrue(s.notes(good)!!.overview.isNotEmpty())
            WorkJob.resume(app); wait("another try") { s.waiting() == 1 }
        } finally { at.deleteRecursively() }
    }

    /** The job that Android calls after a while takes up what waits, and says when there is no more. */
    @Test fun androidComesBackForIt() {
        val id = left("release-call.tsv", 3); WorkJob.plan(app, true); assertNotNull(app.getSystemService(JobScheduler::class.java).getPendingJob(5)); val job = Robolectric.buildService(WorkJob::class.java).create().get()
        assertTrue(job.onStartJob(null)); wait("the notes") { app.store.call(id)!!.stage == Stage.READY && !app.bench.busy }; wait("the job going") { app.getSystemService(JobScheduler::class.java).getPendingJob(5) == null }
    }
}
