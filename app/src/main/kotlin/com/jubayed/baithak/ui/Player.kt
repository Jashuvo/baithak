package com.jubayed.baithak.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import com.jubayed.baithak.App
import java.io.File

/** Plays one call. [told] hears when it starts and stops. */
class Player(private val app: App, private val file: File, private val told: () -> Unit) : AutoCloseable {
    private var p: MediaPlayer? = null; private var over = false
    private val audio = app.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(SPEECH).setOnAudioFocusChangeListener { if (it <= 0) pause() }.build()
    /** The headphones were pulled out: the call is not for everyone around. */
    private val pulled = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = pause() }
    private var hears = false

    val can get() = file.exists()
    val playing get() = p?.isPlaying == true
    /** Where it is, or -1 when it has not been played yet. */
    val at: Long get() = p?.currentPosition?.toLong()?.takeIf { it > 0 || playing } ?: -1
    var speed = 1f; private set
    /** Goes over the pauses; [gaps] is where they are. */
    var skips = false; var gaps: List<LongRange> = emptyList()

    /** Opens the file, which on a slow phone is felt: not to be done while something moves. */
    @Synchronized fun warm(): MediaPlayer? = p ?: if (over || !can) null else runCatching { MediaPlayer().apply { setAudioAttributes(SPEECH); setDataSource(file.path); prepare(); setOnCompletionListener { rest(); told() } } }.getOrNull()?.also { p = it }

    /** Told when it stays silent because a call is going on: the others would hear it. */
    var held: (() -> Unit)? = null
    fun play(from: Long = -1) {
        if (app.talking) { held?.invoke(); return }
        val m = warm() ?: return; if (from >= 0) m.seekTo(from, MediaPlayer.SEEK_CLOSEST) else if (m.currentPosition >= m.duration - 200) m.seekTo(0L, MediaPlayer.SEEK_CLOSEST)
        if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { m.start(); pace(speed); if (!hears) { hears = true; app.registerReceiver(pulled, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) } }; told()
    }
    fun seek(to: Long) { warm()?.seekTo(to, MediaPlayer.SEEK_CLOSEST); told() }
    fun pause() { p?.takeIf { it.isPlaying }?.pause(); rest(); told() }
    fun toggle() = if (playing) pause() else play()
    private fun rest() { audio.abandonAudioFocusRequest(focus); if (hears) { hears = false; runCatching { app.unregisterReceiver(pulled) } } }
    /** Faster or slower, at the same pitch. */
    fun pace(v: Float) { speed = v; p?.takeIf { it.isPlaying }?.let { m -> runCatching { m.playbackParams = m.playbackParams.setSpeed(v) } } }
    /** To be called while it plays. */
    fun follow() { if (!skips || !playing) return; val t = at; val g = gaps.firstOrNull { t in it } ?: return; if (g.last - t > 500) p?.seekTo(g.last, MediaPlayer.SEEK_CLOSEST) }
    @Synchronized override fun close() { over = true; rest(); p?.release(); p = null }
    private companion object { val SPEECH: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build() }
}
