package com.jubayed.baithak.ear

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.util.Log
import com.jubayed.baithak.core.wire.EarDesk
import com.jubayed.baithak.core.wire.EarWire
import com.jubayed.baithak.core.wire.Lookout
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * The helper. It is this same app's code, but started by the phone's own shell, because only the shell may copy the
 * other side of a call. It waits for a call from an app that the owner chose, writes down both sides, wakes the app, and hands the sound
 * over. It never opens anything but 127.0.0.1.
 */
object Ear {
    const val TAG = "BaithakEar"
    const val HOME = "/data/local/tmp/baithak"
    private const val APP = "com.jubayed.baithak"

    @JvmStatic fun main(args: Array<String>) {
        try {
            Os.umask(0b111_111)
            val port = args[0].toInt(); val home = File(HOME).apply { mkdirs() }
            val secret = File(home, "secret").readText().trim().let { h -> ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }
            takeOver(home)
            val main = Thread.currentThread()
            Thread.setDefaultUncaughtExceptionHandler { t, e -> Log.e(TAG, "on ${t.name}", e); System.err.println(e.stackTraceToString()); if (t === main) exitProcess(1) }
            Shell.ready()
            Watch(Shell.context, File(home, "calls").apply { mkdirs() }).open(port, secret)
            Looper.loop()
        } catch (e: Throwable) { Log.e(TAG, "could not start", e); System.err.println(e.stackTraceToString()); exitProcess(1) }
    }

    /** One helper at a time: an older one is asked to go by its number, once that number is seen to be a helper's. */
    private fun takeOver(home: File) {
        val f = File(home, "pid"); val old = runCatching { f.readText().trim().toInt() }.getOrNull()
        if (old != null && old != Process.myPid() && runCatching { File("/proc/$old/cmdline").readText().contains("baithak") }.getOrDefault(false)) { Process.killProcess(old); SystemClock.sleep(400) }
        f.writeText("${Process.myPid()}")
    }

    /** The part of [Lookout] that is Android. Android says when something changes; only while a call may be up is anything looked at again and again. */
    @SuppressLint("DiscouragedPrivateApi")
    private class Watch(private val context: Context, root: File) : EarDesk.Phone, Lookout.Io {
        private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        private val hand = Handler(Looper.getMainLooper())
        private val desk = EarDesk(root, this); private val lookout = Lookout(desk, this)
        private var copy: CallCopy? = null
        @Volatile override var trouble: String? = null
        @Volatile override var phoneTrouble: String? = null
        @Volatile private var sides: Ears? = null

        fun open(port: Int, secret: ByteArray) {
            try { copy = CallCopy.arm(context) } catch (e: Throwable) { val why = e.cause ?: e; trouble = why.message ?: "$why"; Log.e(TAG, "cannot copy calls", e) }
            val door = EarWire.Door(port, secret, desk::answer); thread(isDaemon = true, name = "door") { door.serve() }
            audio.addOnModeChangedListener({ hand.post(it) }) { soon() }
            audio.registerAudioPlaybackCallback(object : AudioManager.AudioPlaybackCallback() { override fun onPlaybackConfigChanged(c: MutableList<AudioPlaybackConfiguration>?) = soon() }, hand)
            audio.registerAudioRecordingCallback(object : AudioManager.AudioRecordingCallback() { override fun onRecordingConfigChanged(c: MutableList<AudioRecordingConfiguration>?) = soon() }, hand)
            println("listening on ${door.port}" + (trouble?.let { ", but: $it" } ?: "")); Log.i(TAG, "up, version ${EarWire.VERSION}, trouble=$trouble")
            hand.post(look); hand.postDelayed(chores, 60_000)
        }

        private val look = object : Runnable { override fun run() { hand.removeCallbacks(this); val more = try { lookout.look(); lookout.busy } catch (e: Exception) { Log.w(TAG, "look", e); true }; if (more) hand.postDelayed(this, 500) } }
        private fun soon() { hand.removeCallbacks(look); hand.post(look) }

        override val talking get() = audio.mode == AudioManager.MODE_IN_COMMUNICATION
        override val phoning get() = audio.mode == AudioManager.MODE_IN_CALL
        override fun calling(): Set<Int> {
            val playing = audio.activePlaybackConfigurations.filter { it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION }.mapNotNull(::uidOf).toSet()
            return audio.activeRecordingConfigurations.mapNotNull(::uidOf).filter { it != Process.myUid() && it in playing }.toSet()
        }
        override fun packages(uid: Int): List<String> = context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        @Suppress("DEPRECATION")
        override fun game(app: String) = runCatching { context.packageManager.getApplicationInfo(app, 0).let { it.category == ApplicationInfo.CATEGORY_GAME || it.flags and ApplicationInfo.FLAG_IS_GAME != 0 } }.getOrDefault(false)
        /** An app may say that nobody is to copy its sound. Android then leaves it out of every copy, and this only reads that wish. */
        override fun refuses(uid: Int) = audio.activePlaybackConfigurations.any { uidOf(it) == uid && it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION && it.audioAttributes.allowedCapturePolicy == AudioAttributes.ALLOW_CAPTURE_BY_NONE }
        override fun micAlone() { Log.i(TAG, "the app keeps its sound to itself; the microphone is all there is"); (sides as? Sides)?.alone = true }
        override fun silenced(uid: Int) = audio.activeRecordingConfigurations.any { uidOf(it) == uid && it.isClientSilenced }
        private fun uidOf(c: Any): Int? = runCatching { c.javaClass.getMethod("getClientUid").invoke(c) as Int }.getOrNull()?.takeIf { it > 0 }
        override val hasMic get() = sides?.micOn == true
        override fun giveMicBack() { Log.w(TAG, "the call was silenced; giving the microphone back"); sides?.giveMicBack() }
        override fun hear(phone: Boolean): Boolean = try {
            sides = (if (phone) Line(context, desk::sound) { desk.now?.flat = true } else Sides(context, copy!!, desk::sound)).also { it.start() }
            if (phone) phoneTrouble = null; Log.i(TAG, "hearing a call"); true
        } catch (e: Throwable) { val why = e.message ?: "$e"; if (phone) phoneTrouble = why else trouble = why; Log.e(TAG, "could not listen", e); sides = null; false }
        override fun stopHearing() { sides?.stop(); sides = null; Log.i(TAG, "stopped hearing") }
        override fun clock() = SystemClock.elapsedRealtime()
        override fun time() = System.currentTimeMillis()

        /** Starts the app's service. Only the shell and the app itself may. */
        override fun wake(what: String, id: String) {
            thread(isDaemon = true, name = "wake") {
                repeat(3) {
                    val (code, said) = Shell.run("/system/bin/cmd", "activity", "start-foreground-service", "-n", "$APP/.work.CallService", "-a", "$APP.$what", "--es", "id", id)
                    if (code == 0 && "Error" !in said) return@thread
                    Log.w(TAG, "waking the app: $code $said"); SystemClock.sleep(1_500)
                }
            }
        }

        /** Now and then: when the app has been removed, this goes too, and takes its folder along. */
        private val chores = object : Runnable {
            override fun run() {
                hand.postDelayed(this, if (File(HOME, "ahead").exists()) 60 * 60_000L else 10 * 60_000L); if (lookout.busy) return
                thread(isDaemon = true, name = "chores") {
                    val (code, said) = Shell.run("/system/bin/cmd", "package", "path", APP)
                    if (code == 0 && said.startsWith("package:")) ahead(said.lineSequence().first())
                    if (code >= 0 && !said.startsWith("package:")) { SystemClock.sleep(20_000); if (!Shell.run("/system/bin/cmd", "package", "path", APP).second.startsWith("package:")) { Log.i(TAG, "the app is gone, so this goes too"); File(HOME).deleteRecursively(); exitProcess(0) } }
                }
            }
        }

        /**
         * After an install Android runs an app's code half by interpreting it, for days, until it has seen what is used and the phone
         * lies on its charger at night. This asks it once for each version to translate all of it, so that the first tap is as quick
         * as the hundredth. It takes a minute of hard work, so it waits until the screen is off and no call is on. [where] is the place of the package, new with each install.
         */
        private fun ahead(where: String) {
            val done = File(HOME, "ahead"); if (runCatching { done.readText() }.getOrNull() == where || lookout.busy) return
            if (Shell.run("/system/bin/cmd", "deviceidle", "get", "screen").second.trim() == "true") return
            val (code, said) = Shell.run("/system/bin/cmd", "package", "compile", "-m", "speed", "-f", APP, seconds = 180)
            Log.i(TAG, "translated ahead: $code ${said.take(80)}"); if (code == 0) done.writeText(where)
        }

        override fun quit() { thread { SystemClock.sleep(200); sides?.stop(); desk.finish(); exitProcess(0) } }
    }
}
