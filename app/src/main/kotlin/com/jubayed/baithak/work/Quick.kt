package com.jubayed.baithak.work

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.jubayed.baithak.core.Ease
import com.jubayed.baithak.core.brain.Brain
import com.jubayed.baithak.core.brain.LiteLm
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Google's engine for language models, in a process of its own. A slip in the driver of the graphics chip, or a lack of
 * memory, ends that process and not the app, which may be in the middle of a call. Only the app itself can reach it.
 */
class QuickService : Service() {
    private var lm: LiteLm? = null
    override fun onBind(i: Intent): IBinder = desk
    override fun onUnbind(i: Intent): Boolean { gone(); return false }
    /** The process goes with its work: what a driver keeps for itself is given back only then. */
    private fun gone() { Thread { runCatching { lm?.close() }; Process.killProcess(Process.myPid()) }.start() }

    private val desk = object : Binder() {
        override fun onTransact(code: Int, p: Parcel, r: Parcel?, flags: Int): Boolean {
            if (code !in HELLO..HALT) return super.onTransact(code, p, r, flags); if (getCallingUid() != Process.myUid()) return false
            // These two come while an answer is being written, and nobody waits for them.
            if (code == EASE) { val e = Ease(p.readInt(), p.readInt(), p.readInt() == 1); now = e; lm?.ease(e); return true }; if (code == HALT) { lm?.halt(); return true }; if (r == null) return false
            try { when (code) {
                HELLO -> { r.writeString(null); r.writeInt(Process.myPid()) }
                OPEN -> { val model = File(p.readString()!!); val cache = File(p.readString()!!); lm?.close(); if (!loaded) { System.loadLibrary("baithak_lm"); loaded = true }; Process.setThreadPriority(PACE)
                    lm = LiteLm(model, cache, p.readInt() == 1, p.readInt(), p.readInt()) { Log.i("Baithak", "notes engine: $it") }.also { it.ease(now); it.open(); it.ease(now) }; r.writeString(null) }
                ASK -> { val system = p.readString()!!; val user = p.readString()!!; val most = p.readInt(); val past = ArrayList<String>().also(p::readStringList); val ear = p.readStrongBinder(); var told = 0; val b = lm ?: throw IOException("not open"); Process.setThreadPriority(PACE)
                    val a = b.answer(system, user, null, most, past) { t -> val more = t.substring(told); told = t.length; hears(ear, more) }
                    r.writeString(null); r.writeString(a); b.pace.let { r.writeInt(it?.read ?: 0); r.writeFloat(it?.reads ?: 0f); r.writeInt(it?.wrote ?: 0); r.writeFloat(it?.writes ?: 0f) }; r.writeLong(b.eased) }
            } } catch (e: Throwable) { Log.w("Baithak", "notes engine: $e"); r.setDataSize(0); r.setDataPosition(0); r.writeString(e.message ?: e.javaClass.simpleName) }
            return true
        }
    }
    private var loaded = false
    /** How hard it may work, also before the model is there. */
    @Volatile private var now = Ease(8, 10)
    private fun hears(ear: IBinder, more: String): Boolean { val p = Parcel.obtain(); val r = Parcel.obtain(); try { p.writeString(more); ear.transact(IBinder.FIRST_CALL_TRANSACTION, p, r, 0); return r.readInt() == 1 } catch (e: Exception) { return false } finally { p.recycle(); r.recycle() } }

    companion object { const val HELLO = IBinder.FIRST_CALL_TRANSACTION; const val OPEN = HELLO + 1; const val ASK = HELLO + 2; const val EASE = HELLO + 3; const val HALT = HELLO + 4; private const val PACE = 6 * Process.THREAD_PRIORITY_LESS_FAVORABLE }
}

/** The app's side of [QuickService]: a [Brain] like any other, on the graphics chip or, with [gpu] false, on the processor. */
class Quick(private val app: Context, private val model: File, override val gpu: Boolean, private val threads: Int, override val context: Int) : Chip {
    override val free get() = true
    override fun count(text: String) = text.length / 3
    private var desk: IBinder? = null; override var pid = 0; private set
    override var pace: LiteLm.Pace? = null; private set
    @Volatile private var alive = 0L
    @Volatile private var now = Ease(8, 10); @Volatile private var halted = false; override var eased = 0L; private set
    /** Said at once, also in the middle of an answer. */
    override fun ease(e: Ease) { if (e == now) return; now = e; say(QuickService.EASE) { it.writeInt(e.rest); it.writeInt(e.piece); it.writeInt(if (e.slow) 1 else 0) } }
    override fun halt() { halted = true; say(QuickService.HALT) {} }
    private fun say(code: Int, put: (Parcel) -> Unit) { val d = desk ?: return; val p = Parcel.obtain(); try { put(p); d.transact(code, p, null, IBinder.FLAG_ONEWAY) } catch (e: android.os.RemoteException) { Log.w("Baithak", "notes engine: $e") } finally { p.recycle() } }
    private inner class Line : ServiceConnection {
        val there = CountDownLatch(1)
        override fun onServiceConnected(n: ComponentName, b: IBinder) { desk = b; there.countDown() }
        override fun onServiceDisconnected(n: ComponentName) { desk = null }
        override fun onNullBinding(n: ComponentName) { there.countDown() }
    }
    private var line: Line? = null

    /** Android may still be clearing away the process that was here a moment ago, so a second and a third try are fair. */
    private fun reach() {
        for (n in 1..3) {
            val l = Line(); line = l
            try { if (app.bindService(Intent(app, QuickService::class.java), Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT, Runnable::run, l) && l.there.await(20, TimeUnit.SECONDS) && desk != null) { pid = send(QuickService.HELLO, 20_000, {}) { it.readInt() }; return } } catch (e: IOException) { Log.w("Baithak", "notes engine, try $n: $e") }
            close(); Thread.sleep(700L * n)
        }
        throw IOException("The notes engine did not start")
    }
    @Synchronized override fun open() {
        if (desk != null) return; if (line != null) throw IOException("The notes engine is gone"); reach()
        // The first time on the graphics chip, what it runs is put together for this very chip.
        send(QuickService.OPEN, 300_000, { it.writeString(model.path); it.writeString(File(model.parentFile, "ready").path); it.writeInt(if (gpu) 1 else 0); it.writeInt(threads); it.writeInt(context) }) {}
        val e = now; say(QuickService.EASE) { it.writeInt(e.rest); it.writeInt(e.piece); it.writeInt(if (e.slow) 1 else 0) }
    }

    /** One question to the other side. When nothing has been heard from there for [patience], it hangs, and is ended. */
    private fun <T> send(code: Int, patience: Long, put: (Parcel) -> Unit, get: (Parcel) -> T): T {
        val p = Parcel.obtain(); val r = Parcel.obtain(); alive = SystemClock.elapsedRealtime()
        val watch = Thread { try { while (true) { Thread.sleep(2_000); if (now.waits) alive = SystemClock.elapsedRealtime(); if (SystemClock.elapsedRealtime() - alive > patience * (16 + maxOf(0, now.rest)) / 16 && pid > 0) { Log.w("Baithak", "the notes engine hangs"); Process.killProcess(pid); break } } } catch (e: InterruptedException) { } }.apply { isDaemon = true; start() }
        try { put(p); val d = desk ?: throw IOException("The notes engine is gone"); if (!d.transact(code, p, r, 0)) throw IOException("The notes engine did not understand"); r.readString()?.let { throw IOException(it) }; return get(r) }
        catch (e: android.os.RemoteException) { desk = null; throw IOException("The notes engine stopped", e) } finally { watch.interrupt(); p.recycle(); r.recycle() }
    }

    override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
        open(); halted = false; val text = StringBuilder()
        val ear = object : Binder() { override fun onTransact(code: Int, p: Parcel, r: Parcel?, flags: Int): Boolean { if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, p, r, flags); alive = SystemClock.elapsedRealtime(); text.append(p.readString()); r?.writeInt(if (onText(text.toString())) 1 else 0); return true } }
        return send(QuickService.ASK, 240_000, { it.writeString(system); it.writeString(user); it.writeInt(maxTokens); it.writeStringList(past); it.writeStrongBinder(ear) }) { r -> r.readString()!!.also { pace = LiteLm.Pace(r.readInt(), r.readFloat(), r.readInt(), r.readFloat()); eased = r.readLong(); if (halted) onText(it) } }
    }

    /** The other process goes, and is seen to be gone before anybody asks for a new one. */
    @Synchronized override fun close() {
        desk = null; line?.let { l -> runCatching { app.unbindService(l) } }; line = null; val p = pid; pid = 0
        if (p > 0 && p != Process.myPid()) { Process.killProcess(p); var n = 0; while (File("/proc/$p").exists() && n++ < 40) Thread.sleep(50) }
    }
}

/** A language model on one of the phone's chips, that says how fast it was. */
interface Chip : Brain {
    val gpu: Boolean; val pid: Int; val pace: LiteLm.Pace?
    fun open()
    /** How hard it may work from now on, also in the middle of an answer. */
    fun ease(e: Ease) = Unit
    /** Ends the answer that is being written, also one that stands still. Whoever waits for it is asked once more whether to go on. */
    fun halt() = Unit
    /** How that went: see [com.jubayed.baithak.core.brain.Lm.eased]. */
    val eased: Long get() = 0

    companion object {
        private const val TALK = "Transcript:\nMara: Did the parcel for the school come?\nYou: Yes, on Tuesday. 48 books and 12 maps, all of them dry.\nMara: Good. Then I'll put them on the shelves on Thursday, and on Friday at 9 we open the library.\nYou: The key is in the blue box by the door.\n\n"
        /**
         * Some graphics chips reckon wrongly with some drivers, and say so to nobody. So before the first call is trusted to one, it answers what anybody
         * can check: true when it has read the talk and writes sense.
         */
        fun sane(b: Chip): Boolean {
            val a = b.answer("You answer in one short sentence, from the transcript only.", TALK + "How many books came, and where is the key?", null, 60)
            val c = b.answer("You answer in one short sentence, from the transcript only.", "On which day does the library open?", null, 40, listOf(TALK + "How many books came, and where is the key?", a))
            return ("48" in a || "forty-eight" in a.lowercase()) && "blue" in a.lowercase() && "friday" in c.lowercase()
        }
    }
}
