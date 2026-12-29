package com.jubayed.baithak

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.ui.CallPage
import com.jubayed.baithak.ui.Desk
import com.jubayed.baithak.ui.Flow
import com.jubayed.baithak.ui.LivePage
import com.jubayed.baithak.ui.MainActivity
import com.jubayed.baithak.ui.wobble
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.Live
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.lang.management.ManagementFactory
import java.time.Duration

/**
 * How much work the screens are: the time and the memory that one opening and one frame of a scroll take, with three
 * hundred calls and a two-hour meeting on the phone. An ordinary computer is no phone, so only the comparison of two
 * versions of the app says something. -Dbaithak.pace=1
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-420dpi")
class PaceTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val looper get() = shadowOf(Looper.getMainLooper())
    private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun taken() = threads.getThreadAllocatedBytes(Thread.currentThread().id)

    private fun fill(): Long {
        val s = app.store; val lines = File(System.getProperty("baithak.root")!!, "testdata/meetings/release-call.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val names = listOf("Leo Martin", "Nadia Islam", "Priya Sen", "Farhan Ali", null, "Tanvir Hasan", "Launch team"); val day = 86_400_000L; val now = System.currentTimeMillis(); val db = s.writableDatabase
        fun talk(began: Long, name: String?, times: Int): Long {
            val id = db.insertOrThrow("call", null, ContentValues().apply { put("app", "com.whatsapp"); put("name", name); put("began", began); put("source", Source.CALL.name); put("stage", Stage.WORDS.name); put("seen", 1) }); var t = 1_000L
            repeat(times) { for ((who, said) in lines) { val len = 400L + said.length * 65; db.insert("row", null, ContentValues().apply { put("call", id); put("who", if (who == "me") 0 else 1); put("a", t); put("b", t + len); put("text", said) }); t += len + 700 } }
            db.update("call", ContentValues().apply { put("ms", t); put("lanes", Bench.lanes(s.rows(id), t)) }, "id=$id", null); return id
        }
        db.beginTransaction(); val long: Long
        try { val first = talk(now - 3_600_000, "Leo Martin", 1); s.notes(first, Engine(s.call(first)!!.info).notes(s.transcript(first))); long = talk(now - 7_200_000, "Launch team", 34); s.notes(long, Engine(s.call(long)!!.info).notes(s.transcript(long).take(400)))
            val notes = db.rawQuery("SELECT notes, title, short, lanes, ms FROM call WHERE id=$first", null).use { it.moveToFirst(); listOf(it.getString(0), it.getString(1), it.getString(2), it.getBlob(3), it.getLong(4)) }
            for (i in 0 until 298) { val id = db.insertOrThrow("call", null, ContentValues().apply { put("app", "com.whatsapp"); put("name", names[i % names.size]); put("began", now - (i + 3) * day / 5); put("source", Source.CALL.name); put("stage", Stage.READY.name); put("seen", 1); put("notes", notes[0] as String); put("title", notes[1] as String); put("short", notes[2] as String); put("lanes", notes[3] as ByteArray); put("ms", notes[4] as Long) }); if (i % 2 == 0) db.execSQL("INSERT INTO task(call, owner, owner_name, text, due, agreed, done, own, gone, frm) SELECT $id, owner, owner_name, text, due, agreed, ${if (i % 4 == 0) 1 else 0}, own, gone, frm FROM task WHERE call=$first") }
            db.setTransactionSuccessful() } finally { db.endTransaction() }
        return long
    }

    private fun settle(ms: Long = 900) { repeat(4) { looper.idleFor(Duration.ofMillis(30)); while (Desk.busy) { Thread.sleep(1); looper.idleFor(Duration.ofMillis(1)) } }; looper.idleFor(Duration.ofMillis(ms)); while (Desk.busy) { Thread.sleep(1); looper.idle() } }
    private fun find(v: View, t: (View) -> Boolean): View? = if (t(v)) v else (v as? ViewGroup)?.let { g -> (g.childCount - 1 downTo 0).firstNotNullOfOrNull { find(g.getChildAt(it), t) } }
    private fun count(v: View): Int = 1 + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).sumOf { count(g.getChildAt(it)) } } ?: 0)
    private fun flow(a: MainActivity) = find(a.stage.top.view) { it is Flow && it.isShown && it.translationX == 0f } as Flow
    private lateinit var paper: Canvas
    private fun draw(a: MainActivity) { val v = a.window.decorView; if (!::paper.isInitialized) paper = Canvas(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)); v.draw(paper) }

    /** Flings the list up again and again, as a thumb does, and gives milliseconds and kilobytes for each frame. */
    private fun scroll(a: MainActivity, frames: Int): Pair<DoubleArray, Double> {
        val f = flow(a); val out = DoubleArray(frames); var n = 0; val at = IntArray(2); f.getLocationInWindow(at); val x = at[0] + f.width / 2f; val low = at[1] + f.height * .8f; val had = taken(); var skip = 0L
        while (n < frames) {
            val down = SystemClock.uptimeMillis()
            fun touch(what: Int, y: Float) { val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), what, x, y, 0); a.stage.dispatchTouchEvent(e); e.recycle() }
            for (k in 0..45) { if (n >= frames) break; val t = System.nanoTime(); when { k == 0 -> touch(MotionEvent.ACTION_DOWN, low); k < 9 -> touch(MotionEvent.ACTION_MOVE, low - k * f.height * .07f); k == 9 -> touch(MotionEvent.ACTION_UP, low - 8 * f.height * .07f) }; looper.idleFor(Duration.ofMillis(8)); draw(a); out[n++] = (System.nanoTime() - t) / 1e6 }
        }
        return out to (taken() - had - skip) / 1024.0 / frames
    }
    private fun say(what: String, x: Pair<DoubleArray, Double>) { val s = x.first.sorted(); println("PACE $what: %.2f ms a frame in the middle, %.2f for the slowest in twenty, %.1f KB a frame".format(s[s.size / 2], s[s.size * 19 / 20], x.second)) }

    @Test fun pace() {
        Assume.assumeTrue(System.getProperty("baithak.pace") != null); app.store.forgetEverything(); val long = fill(); System.gc()
        val times = ArrayList<Double>(); val bytes = ArrayList<Double>(); var views = 0
        lateinit var a: MainActivity
        repeat(9) { val had = taken(); val t = System.nanoTime(); val w = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN)).setup(); repeat(6) { looper.idleFor(Duration.ofMillis(8)); while (Desk.busy) { Thread.sleep(0, 200_000); looper.idle() } }; a = w.get(); draw(a); times += (System.nanoTime() - t) / 1e6; bytes += (taken() - had) / 1024.0; views = count(a.window.decorView); if (it < 8) w.pause().stop().destroy() }
        println("PACE opening: %.1f ms, %.0f KB, %d views (first time %.0f ms)".format(times.drop(3).sorted()[3], bytes.drop(3).sorted()[3], views, times[0]))
        settle(); scroll(a, 200); say("the list of calls", scroll(a, 500))
        a.stage.home(); settle()
        val open = ArrayList<Double>(); val took = ArrayList<Double>(); repeat(6) { val had = taken(); val t = System.nanoTime(); a.go(CallPage(a, long)); repeat(6) { looper.idleFor(Duration.ofMillis(8)); while (Desk.busy) { Thread.sleep(0, 200_000); looper.idle() } }; settle(700); draw(a); open += (System.nanoTime() - t) / 1e6; took += (taken() - had) / 1024.0; if (it < 5) { a.back(); settle() } }
        println("PACE opening a two-hour call: %.1f ms, %.0f KB".format(open.drop(2).sorted()[1], took.drop(2).sorted()[1]))
        val t = find(a.stage.top.view) { it is android.widget.TextView && it.isShown && it.text.toString() == "Transcript" }; if (t != null) { var x: View? = t; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; val had = taken(); val s = System.nanoTime(); x!!.performClick(); settle(); draw(a); println("PACE turning to its transcript: %.1f ms, %.0f KB".format((System.nanoTime() - s) / 1e6, (taken() - had) / 1024.0)); scroll(a, 200); say("its transcript", scroll(a, 500)) }
        a.back(); settle()
        // The page of a running call, for ten seconds in which nobody touches it.
        val s = app.store; val c = s.begin(System.currentTimeMillis() - 600_000, Source.CALL, "x", "com.whatsapp", "Leo Martin"); s.stage(c.id, Stage.LIVE); for (i in 0 until 40) { s.add(c.id, if (i % 3 == 0) Who.ME else Who.THEM, i * 9_000L, i * 9_000L + 8_000); s.words(s.nextWordless(c.id)!!.id, "We should look at the numbers before we decide anything about the release of this week.") }
        Live.call = c.id; Live.ear = "x"; Live.ms = 600_000; a.go(LivePage(a)); settle(); var drawn = 0; var spent = 0L; val had = taken(); var asked = false; a.window.decorView.viewTreeObserver.addOnPreDrawListener { asked = true; true }
        repeat(1250) { i -> if (i % 13 == 0) { Live.level(wobble(i), wobble(i * 3)); Live.ms += 100 }; val n = System.nanoTime(); looper.idleFor(Duration.ofMillis(8)); if (asked) { asked = false; draw(a); drawn++ }; spent += System.nanoTime() - n }
        println("PACE a running call, ten seconds: %d frames drawn, %.0f ms of work, %.0f KB".format(drawn, spent / 1e6, (taken() - had) / 1024.0)); Live.call = null; a.stage.home(); settle()
        System.gc(); Thread.sleep(200); System.gc(); println("PACE memory of Java with the list open: %.1f MB".format((Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1e6))
    }
}
