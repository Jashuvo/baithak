package com.jubayed.baithak.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import java.io.File
import kotlin.math.roundToInt

/**
 * What the app's work costs this phone: how fast, how much memory, how much battery. Figures only. Nothing about a
 * call is kept with them, not even which one it was, so that they can be shown to anybody.
 */
class Pace(private val context: Context) {
    private val p by lazy { context.getSharedPreferences("pace", Context.MODE_PRIVATE) }

    enum class Of { /** From the tap to the first picture, ms. */ OPEN, /** Speech written per time taken, hundredths. */ FAST, /** Of the battery, in hundredths of a percent, during a call. */ BATTERY, /** Minutes of that call. */ MINUTES, /** Of the battery, tenths of a degree. */ WARM, /** The app's memory in MB. */ REST, CALL, WORDS, BRAIN, /** Seconds that a fuller summary took. */ TOLD, /** Pieces of words that the notes model reads and writes in a second. */ READS, WRITES }

    private fun all(k: Of) = p.getString(k.name, null).orEmpty().split(',').mapNotNull(String::toIntOrNull)
    /** Keeps the last few of each. */
    fun add(k: Of, v: Int) { if (v > 0) p.edit().putString(k.name, (all(k) + v).takeLast(if (k == Of.OPEN) 9 else 5).joinToString(",")).apply() }
    fun last(k: Of): Int? = all(k).lastOrNull()
    fun most(k: Of): Int? = all(k).maxOrNull()
    /** The middle one, so that one odd day does not count. */
    fun usual(k: Of): Int? = all(k).sorted().let { it.getOrNull(it.size / 2) }

    // How smoothly it moves: pictures drawn, those that came too late, and the slowest.
    private var frames = 0; private var late = 0; private var slow = 0
    fun frame(ms: Float, inTime: Boolean) { frames++; if (!inTime) late++; if (ms > slow && ms < 3_000) slow = ms.roundToInt() }
    /** Called when the app leaves the screen. A long past does not hide what the app is like now, so old counts fade. */
    fun keepFrames() { if (frames < 60) return; val n = p.getInt("frames", 0); val l = p.getInt("late", 0); val old = if (n > 20_000) 2 else 1; p.edit().putInt("frames", n / old + frames).putInt("late", l / old + late).putInt("slow", if (n > 20_000) slow else maxOf(slow, p.getInt("slow", 0))).apply(); frames = 0; late = 0; slow = 0 }
    /** The share of pictures that came in time, of those drawn so far, and the slowest in ms; null before there are enough. */
    fun smooth(): Pair<Float, Int>? { val n = p.getInt("frames", 0) + frames; if (n < 200) return null; return (1f - (p.getInt("late", 0) + late) / n.toFloat()) to maxOf(slow, p.getInt("slow", 0)) }

    /** The memory that this app holds now, with the programs it runs, in MB. Takes some milliseconds: not on the main thread. */
    fun memory(also: Int = 0): Int = (((Debug.getPss() + (if (also > 0) resident(also) else 0)) / 1024).toInt())
    private fun resident(pid: Int): Long = runCatching { File("/proc/$pid/status").useLines { l -> l.first { it.startsWith("VmRSS") }.filter(Char::isDigit).toLong() } }.getOrDefault(0)

    /** Sentences written so far since the last time it was told: how much speech, in how much time. */
    private var spoken = 0L; private var worked = 0L
    fun wrote(speech: Long, took: Long) { spoken += speech; worked += took }
    fun written() { if (spoken > 20_000 && worked > 0) { add(Of.FAST, (spoken * 100 / worked).toInt()); add(Of.WORDS, memory()) }; spoken = 0; worked = 0 }

    // A call, from its beginning to its end.
    private var full = 0f; private var since = 0L; private var hot = 0; private var held = 0
    private fun battery(): Intent? = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
    /** How full the battery is, in percent, finer than what the phone shows, or null while it is being charged. */
    private fun charge(): Float? { val i = battery() ?: return null; if (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) return null; val whole = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100f / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1); val left = context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER); if (whole <= 0) return null
        // The counter gives the charge that is left in finer steps; what a full battery holds is reckoned once from both.
        if (left <= 0) return whole; if (whole != seen || each <= 0f) { if (each <= 0f) each = left / whole; seen = whole }; return left / each }
    private var each = 0f; private var seen = 0f
    fun callBegins() { each = 0f; full = charge() ?: 0f; since = SystemClock.elapsedRealtime(); hot = 0; held = 0 }
    /** Now and then during a call. */
    fun callGoes() { if (since == 0L) return; hot = maxOf(hot, battery()?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0); held = maxOf(held, memory()) }
    fun callEnds() { if (since == 0L) return; callGoes(); val min = ((SystemClock.elapsedRealtime() - since) / 60_000).toInt(); since = 0; if (min < 2) return; add(Of.WARM, hot); add(Of.CALL, held); val now = charge(); if (now != null && full > 0) { add(Of.BATTERY, ((full - now) * 100).roundToInt().coerceAtLeast(1)); add(Of.MINUTES, min) } }

    /** What the app keeps on this phone, in MB: its models and the calls. */
    private fun size(f: File): Long = if (f.isDirectory) f.listFiles().orEmpty().sumOf(::size) else f.length()
    fun room(): Pair<Int, Int> { val models = size(File(context.filesDir, "models")); return (models / 1_000_000).toInt() to ((size(context.filesDir) - models + size(context.getDatabasePath("x").parentFile ?: context.filesDir)) / 1_000_000).toInt() }

    /** The last thing that went wrong, as the program names it: what kind and where in the code, nothing of a call. */
    fun trouble(e: Throwable) { val root = generateSequence(e) { it.cause }.last(); val at = (root.stackTrace.asSequence() + e.stackTrace).firstOrNull { it.className.startsWith("com.jubayed.") || it.className.length < 6 }; p.edit().putString("trouble", "${root.javaClass.simpleName}${at?.let { " in ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: ""}, ${java.time.LocalDate.now()}").apply() }
    val trouble: String? get() = p.getString("trouble", null)

    /** What wrote the last notes: gpu, cpu or llama. */
    var engine: String? get() = p.getString("engine", null); set(v) { p.edit().putString("engine", v).apply() }

    val phone: String get() = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"
}
