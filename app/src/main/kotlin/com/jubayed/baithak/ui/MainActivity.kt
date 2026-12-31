package com.jubayed.baithak.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.WindowInsetsController
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.jubayed.baithak.App
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.data.Pace
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.work.Live

/** The one window. What is in it is up to the [Stage] and its pages; this speaks with Android. */
class MainActivity : Activity() {
    lateinit var stage: Stage; private set
    /** The same app after dark: the page of a call that is going on is always so. */
    val night: Context by lazy { ContextThemeWrapper(this, R.style.Baithak).apply { applyOverrideConfiguration(Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_YES or (this@MainActivity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) }) } }
    private val watch = { calm(); waiting(); stage.refresh() }
    /** While the notes model is at work, everything that is drawn is as plain as it can be. */
    private fun calm() { val c = app.bench.fuller; if (Glass.calm == c) return; Glass.calm = c; fun all(v: android.view.View) { v.invalidate(); if (v is android.view.ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i)) }; all(stage); quick() }

    override fun onCreate(old: Bundle?) {
        began = SystemClock.uptimeMillis(); super.onCreate(old); window.setDecorFitsSystemWindows(false); quick(true)
        stage = Stage(this); setContentView(stage)
        val were = old?.getStringArrayList("pages")
        if (were.isNullOrEmpty()) stage.open(Home(this)) else were.mapNotNull(::page).ifEmpty { listOf(Home(this)) }.forEach { stage.open(it, still = true) }
        if (old == null) take(intent); opened = old == null; cold = opened && began - app.born < 1_500; smooth()
        // Whatever an earlier run left undone is taken up again.
        Desk.read({ app.store.sweep(); app.store.calls("stage NOT IN ('READY','EMPTY')").isNotEmpty() }) { if (it || app.prefs.welcomed) CallService.start(this, CallService.OVER) }
        app.helper.look(start = true); com.jubayed.baithak.work.Morning.plan(this)
    }
    /**
     * While somebody touches it, and a moment longer, the screen may show as many pictures a second as it can: some makers keep apps they don't know at half
     * of that. The rest of the time it is left to the phone, which then needs less for the screen.
     */
    private fun quick(on: Boolean = false): Unit = runCatching { App.main.removeCallbacks(slow); if (on) App.main.postDelayed(slow, 2_500); val d = display ?: return@runCatching; val now = d.mode; val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return@runCatching; val id = if (on && !Glass.saves(this) && best.refreshRate > 61) best.modeId else 0; if (window.attributes.preferredDisplayModeId != id) window.attributes = window.attributes.apply { preferredDisplayModeId = id } }.let { }
    private val slow: Runnable = Runnable { quick() }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { if (e.actionMasked != android.view.MotionEvent.ACTION_MOVE) quick(true); return super.dispatchTouchEvent(e) }
    override fun onSaveInstanceState(b: Bundle) { super.onSaveInstanceState(b); b.putStringArrayList("pages", ArrayList(stage.pages.mapNotNull { it.address })) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); take(i) }
    override fun onStart() { super.onStart(); com.jubayed.baithak.work.WorkJob.resume(this); App.watch(watch); calm(); stage.refresh(); stage.top.shown() }
    /** Opened by a tap, and not only brought back; [cold] when there was nothing of the app in memory. */
    private var opened = false; private var cold = false; private var began = 0L
    /** The first page has something on it: how long that took since the tap. */
    fun arrived() { if (!opened) return; opened = false; if (!stage.isHardwareAccelerated) return
        // What Android needs to bring up an app that is still in memory, before this page is made, is not in it: it tells nobody.
        val from = if (!cold) began else if (Build.VERSION.SDK_INT >= 33) android.os.Process.getStartRequestedUptimeMillis() else android.os.Process.getStartUptimeMillis()
        stage.viewTreeObserver.registerFrameCommitCallback { val t = SystemClock.uptimeMillis() - from; if (t in 30..9_999) app.pace.add(Pace.Of.OPEN, t.toInt()) }; stage.postDelayed({ Desk.does { if (!app.bench.busy && !Live.on) app.pace.add(Pace.Of.REST, app.pace.memory()) } }, 4_000) }
    /** Counts the pictures that came too late, from what Android measures anyway. */
    private fun smooth() { if (Build.VERSION.SDK_INT < 31) return; window.addOnFrameMetricsAvailableListener({ _, m, _ -> if (m.getMetric(android.view.FrameMetrics.FIRST_DRAW_FRAME) == 0L) { val t = m.getMetric(android.view.FrameMetrics.TOTAL_DURATION); app.pace.frame(t / 1e6f, t <= m.getMetric(android.view.FrameMetrics.DEADLINE)) } }, App.main) }
    override fun onStop() { App.main.removeCallbacks(slow); app.pace.keepFrames(); App.unwatch(watch); stage.top.hidden(); super.onStop() }
    override fun onDestroy() { stage.end(); super.onDestroy() }

    // Pages

    private fun page(address: String): Page? { val (kind, rest) = address.substringBefore(':') to address.substringAfter(':', ""); return when (kind) {
        "home" -> Home(this, rest.toIntOrNull() ?: 0); "call" -> CallPage(this, rest.substringBefore(':').toLong(), rest.substringAfter(':', "0").toIntOrNull() ?: 0); "live" -> if (Live.on) LivePage(this) else null
        "person" -> PersonPage(this, rest); "settings" -> SettingsPage(this); "setup" -> SetupPage(this); "apps" -> AppsPage(this); "pace" -> PacePage(this); "search" -> SearchPage(this, rest); else -> null
    } }
    fun go(p: Page, from: android.view.View? = null) = stage.open(p, from)

    private fun take(i: Intent?) {
        when (i?.action) {
            Intent.ACTION_VIEW -> { val c = i.getLongExtra("call", 0); when {
                i.getBooleanExtra("setup", false) -> arrive(SetupPage(this)); i.getBooleanExtra("todo", false) -> { stage.home(); (stage.pages.first() as? Home)?.turn(1) }; i.getBooleanExtra("mic", false) -> mic()
                c != 0L && c == Live.call -> arrive(LivePage(this)); c != 0L -> Desk.read({ app.store.call(c) }) { if (it != null) arrive(CallPage(this, c)) }
            } }
            Intent.ACTION_SEND -> { @Suppress("DEPRECATION") val u = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM); if (u != null) bring(u) }
        }
        i?.action = null
    }
    /** A page that something outside asks for. It is not opened a second time over itself. */
    private fun arrive(p: Page) { val a = p.address?.split(':')?.take(2); if (stage.top.address?.split(':')?.take(2) == a) stage.refresh() else go(p) }

    /** Dark letters for the time and the battery on a light page, light ones on a dark page. */
    fun bars(p: Page) { val top = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS; val low = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; window.insetsController?.setSystemBarsAppearance((if (p.darkTop) 0 else top) or (if (p.look.dark) 0 else low), top or low) }

    // Going back

    fun back() { if (!stage.back()) finish() }
    private var catcher: OnBackInvokedCallback? = null
    /** Android's own back gesture leaves the app from the first page, with its own animation; everywhere else it is ours, and the page follows the finger. */
    fun catchBack() {
        if (Build.VERSION.SDK_INT < 33) return; val mine = stage.deep; val c = catcher
        if (mine && c == null) {
            val n = if (Build.VERSION.SDK_INT >= 34) object : OnBackAnimationCallback {
                override fun onBackProgressed(e: BackEvent) = stage.peek(e.progress)
                override fun onBackCancelled() = stage.unpeek()
                override fun onBackInvoked() = back()
            } else OnBackInvokedCallback { back() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, n); catcher = n
        } else if (!mine && c != null) { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(c); catcher = null }
    }
    @Deprecated("for phones before Android 13") override fun onBackPressed() = back()

    // Asking Android

    fun askFor(permission: String, code: Int = 1) = requestPermissions(arrayOf(permission), code)
    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(code, p, r); if (code == MIC) { if (r.firstOrNull() == 0) mic(into) else stage.say(getString(R.string.mic_denied)) } else stage.refresh() }

    /** Until when the page of a call that is just beginning is waited for. */
    private var live = 0L
    /** The call that what the microphone hears next is added to, or 0 for a new one. */
    private var into = 0L
    fun mic(call: Long = 0) {
        into = call
        if (Live.on) { arrive(LivePage(this)); return }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) { askFor(android.Manifest.permission.RECORD_AUDIO, MIC); return }
        live = SystemClock.uptimeMillis() + 5_000; CallService.start(this, CallService.MIC, into = call); stage.postDelayed({ if (live != 0L) { live = 0; if (!Live.on) stage.say(getString(R.string.mic_failed)) } }, 5_000)
    }
    private fun waiting() { if (live != 0L && Live.on) { live = 0; arrive(LivePage(this)) } }

    /** A recording from outside: the file is read by the service, which may outlive this window. */
    private fun bring(u: Uri) { runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; CallService.start(this, CallService.FILE, u); stage.say(getString(R.string.file_taken)) }
    fun pickSound() = pick("audio/*", FILE)
    fun pickBrain() = pick("*/*", BRAIN)
    private fun pick(type: String, code: Int) { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).apply { if (code == FILE) putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*", "application/ogg")) }, code) } }
    @Deprecated("the framework's own way, without a library")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); val u = data?.data ?: return; if (result == RESULT_OK) when (code) { FILE -> bring(u); BRAIN -> (stage.top as? SettingsPage)?.brain(u) } }

    companion object { private const val MIC = 2; private const val FILE = 3; private const val BRAIN = 4 }
}
