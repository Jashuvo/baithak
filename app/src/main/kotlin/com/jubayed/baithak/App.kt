package com.jubayed.baithak

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jubayed.baithak.data.Prefs
import com.jubayed.baithak.data.Store
import com.jubayed.baithak.setup.Helper
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.Listening
import com.jubayed.baithak.work.Live
import java.util.concurrent.CopyOnWriteArraySet

/** What the whole app shares. Made on first use, so a wake for a call costs only what a call needs. */
class App : Application() {
    val prefs by lazy { Prefs(this) }
    val store by lazy { Store(this) }
    val bench by lazy { Bench(this) }
    val helper by lazy { Helper(this) }
    val pace by lazy { com.jubayed.baithak.data.Pace(this) }
    /** When this start of the app began, on the clock that starts with the phone. */
    val born = android.os.SystemClock.uptimeMillis()
    val listening by lazy { Listening(this) }

    /** This is not the app but the process beside it, in which only the notes engine lives. */
    private val aside by lazy { getProcessName().endsWith(":notes") }

    override fun onCreate() {
        super.onCreate(); if (aside) return
        com.jubayed.baithak.ui.Hue.open(this)
        // None of these sounds or shakes: a phone in a call would let the others hear it.
        val n = getSystemService(NotificationManager::class.java)
        n.createNotificationChannel(NotificationChannel(CALL, getString(R.string.channel_call), NotificationManager.IMPORTANCE_LOW).apply { description = getString(R.string.channel_call_why); setSound(null, null); enableVibration(false); lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE })
        n.createNotificationChannel(NotificationChannel(NOTES, getString(R.string.channel_notes), NotificationManager.IMPORTANCE_DEFAULT).apply { description = getString(R.string.channel_notes_why); setSound(null, null); enableVibration(false) })
        n.createNotificationChannel(NotificationChannel(SETUP, getString(R.string.channel_setup), NotificationManager.IMPORTANCE_HIGH).apply { description = getString(R.string.channel_setup_why); setSound(null, null); enableVibration(false) })
        n.createNotificationChannel(NotificationChannel(DUE, getString(R.string.channel_due), NotificationManager.IMPORTANCE_DEFAULT).apply { description = getString(R.string.channel_due_why); setSound(null, null); enableVibration(false) })
        n.createNotificationChannel(NotificationChannel(QUIET, getString(R.string.channel_quiet), NotificationManager.IMPORTANCE_LOW))
    }

    private val audio by lazy { getSystemService(android.media.AudioManager::class.java) }
    /** Whether the owner is in a call now, noted or not. What this phone plays or shakes then, the others may hear. */
    val talking: Boolean get() = Live.on || audio.mode.let { it == android.media.AudioManager.MODE_IN_CALL || it == android.media.AudioManager.MODE_IN_COMMUNICATION }

    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_BACKGROUND && !aside) bench.rest() }

    companion object {
        const val CALL = "call"; const val NOTES = "notes"; const val SETUP = "setup"; const val QUIET = "quiet"; const val DUE = "due"
        val main = Handler(Looper.getMainLooper())
        /** Told on the main thread whenever something a screen shows has changed. */
        private val watchers = CopyOnWriteArraySet<() -> Unit>()
        private val tell = Runnable { told.set(false); watchers.forEach { it() } }
        fun watch(w: () -> Unit) { watchers += w }
        fun unwatch(w: () -> Unit) { watchers -= w }
        /** Several changes in a row are told once; and one that never ends is still told. */
        fun changed() { if (told.compareAndSet(false, true)) main.postDelayed(tell, 40) }
        private val told = java.util.concurrent.atomic.AtomicBoolean()
    }
}

val Context.app: App get() = applicationContext as App
