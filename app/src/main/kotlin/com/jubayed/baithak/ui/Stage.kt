package com.jubayed.baithak.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Insets
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.widget.FrameLayout
import android.widget.TextView
import com.jubayed.baithak.App
import com.jubayed.baithak.app
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** The room that the phone's own bars take from each side, and what the keyboard takes from below, in pixels. */
data class Edges(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0, val keys: Int = 0) { val low get() = maxOf(bottom, keys) }

/** Reading for the screen happens here and never on the thread that draws. */
object Desk {
    private val hand = Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY); r.run() }, "desk") }
    private val open = AtomicInteger()
    val busy get() = open.get() > 0
    fun <T> read(read: () -> T, show: (T) -> Unit) { open.incrementAndGet(); hand.execute { val x = runCatching(read).onFailure { android.util.Log.e("Baithak", "desk", it) }; App.main.post { try { x.onSuccess(show) } finally { open.decrementAndGet() } } } }
    fun does(work: () -> Unit) = read(work) {}
}

/** One page of the app. It is made once, and told when something has changed. */
abstract class Page(val act: MainActivity, val at: Context = act) {
    val app get() = act.app
    val stage get() = act.stage
    val look = at.look
    val view: View by lazy { build().also { edges(stage.edges) } }
    /** Enough to open the same page again after Android has thrown the window away; null for one that is not worth it. */
    open val address: String? = null
    protected abstract fun build(): View
    open fun edges(e: Edges) = Unit
    open fun shown() = Unit
    open fun hidden() = Unit
    open fun gone() = Unit
    /** The colour of the sheet while the page grows out of a card: that of the card, where it is a block of colour. */
    var paper = look.ground
    /** Whether the phone's clock stands on something dark at the top of the page. */
    open val darkTop: Boolean get() = look.dark
    /** True when the page has taken the step back itself. */
    open fun back() = false
    /** What the page reads, away from the screen, and how it shows it. */
    abstract fun refresh()
    /** Set once the page has something to show: it is not brought on empty. */
    var ready = false; private set

    private var reading = false; private var again = false; private var over = false
    /** Reads and shows, one at a time. Whatever changes meanwhile is read once more at the end, not once for each change. */
    protected fun <T> load(read: () -> T, show: (T) -> Unit) {
        if (reading) { again = true; return }; reading = true
        Desk.read({ runCatching(read) }) { x -> reading = false; if (over) return@read; x.onSuccess { show(it) }; ready = true; stage.ready(this); if (again) { again = false; refresh() } }
    }
    internal fun end() { over = true; gone() }
    protected fun s(id: Int, vararg a: Any?): String = act.getString(id, *a)
    protected fun dp(v: Number) = act.dp(v)
}

/**
 * Where pages come and go. Every page is opaque, so none is ever seen through another. A page either slides in from
 * the side or grows out of the card that was tapped, and goes back the same way; Android's back gesture moves it
 * along with the finger, and lets go of it again when the finger turns round.
 */
@SuppressLint("ViewConstructor")
class Stage(private val act: MainActivity) : FrameLayout(act) {
    private val look = act.look
    /** A page's own sheet of paper. While it moves, its corners are round and its size is that of the card it came from. */
    private inner class Leaf(val page: Page) : FrameLayout(act) {
        var l = 0f; var r = 0f; var b = 0f; var round = 0f
        init { setBackgroundColor(page.paper); isClickable = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(l.toInt(), 0, r.toInt(), b.toInt(), round) } }
        var still = false
        override fun onInterceptTouchEvent(e: MotionEvent) = still
    }
    private inner class Level(val page: Page, val from: View?) {
        val leaf = Leaf(page); val rect = FloatArray(4); var waits = true
        /** 1 while the page is away, 0 once it is there. */
        val out = Spring(1f, 430f, 1f) { draw(this, it) }.apply { fine = .001f }
    }
    private val levels = ArrayList<Level>(); private val sheets = ArrayList<Sheet>()
    private val veil = ColorDrawable(0xff000000.toInt())
    val top get() = levels.last().page
    val pages get() = levels.map { it.page }
    var edges = Edges(); private set

    init {
        setBackgroundColor(0xff000000.toInt()); clipChildren = false
        setOnApplyWindowInsetsListener { _, i -> val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); bars = b; if (!moving) take(b, i.getInsets(WindowInsets.Type.ime()).bottom); WindowInsets.CONSUMED }
        setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_STOP) {
            // The keyboard and what stands on it move as one.
            override fun onPrepare(a: WindowInsetsAnimation) { if (a.typeMask and WindowInsets.Type.ime() != 0) moving = true }
            override fun onProgress(i: WindowInsets, all: MutableList<WindowInsetsAnimation>): WindowInsets { if (moving) take(bars, i.getInsets(WindowInsets.Type.ime()).bottom); return i }
            override fun onEnd(a: WindowInsetsAnimation) { if (moving) { moving = false; rootWindowInsets?.let { take(bars, it.getInsets(WindowInsets.Type.ime()).bottom) } } }
        })
    }
    private var bars: Insets = Insets.NONE; private var moving = false
    private fun take(b: Insets, keys: Int) { val e = Edges(b.left, b.top, b.right, b.bottom, keys); if (e == edges) return; edges = e; levels.forEach { it.page.edges(e) }; sheets.forEach { it.edges(e) }; note?.let(::placeNote) }

    // Opening

    /** Opens [p]; [from] is the card it grows out of. */
    fun open(p: Page, from: View? = null, still: Boolean = false) {
        keysAway(); if (p.view.background == null) p.view.setBackgroundColor(p.look.ground); val under = levels.lastOrNull(); under?.page?.hidden(); val l = Level(p, from?.takeIf { it.isAttachedToWindow && it.width > 0 }); levels += l
        l.leaf.addView(p.view, LayoutParams(FILL, FILL)); addView(l.leaf, floor(), LayoutParams(FILL, FILL)); p.refresh(); p.shown(); act.catchBack()
        if (under == null || still) { l.waits = false; l.out.jump(0f); settle(); return }
        l.leaf.visibility = INVISIBLE; l.from?.let { v -> val at = IntArray(2); val me = IntArray(2); v.getLocationInWindow(at); getLocationInWindow(me); l.rect[0] = (at[0] - me[0]).toFloat(); l.rect[1] = (at[1] - me[1]).toFloat(); l.rect[2] = l.rect[0] + v.width; l.rect[3] = l.rect[1] + v.height }
        // A page comes on with what it has to say already on it. If reading takes long, it comes on without.
        if (p.ready) start(l) else postDelayed({ start(l) }, 140)
    }
    internal fun ready(p: Page) { levels.lastOrNull()?.takeIf { it.page === p && it.waits }?.let { l -> post { start(l) } } }
    private fun start(l: Level) { if (!l.waits || l !in levels) return; l.waits = false; draw(l, 1f); l.leaf.visibility = VISIBLE; under(l)?.leaf?.visibility = VISIBLE; act.bars(l.page); l.out.go(0f, 0f) { settle() } }
    private fun under(l: Level) = levels.getOrNull(levels.indexOf(l) - 1)
    private fun floor() = levels.size - 1

    /** Where everything is while [l] is [out] of the way. */
    private fun draw(l: Level, out: Float) {
        val w = width.toFloat().coerceAtLeast(1f); val h = height.toFloat(); val f = l.leaf; val x = out.coerceIn(0f, 1f)
        if (l.from != null) {
            val inn = 1 - x; if (f.background == null) f.setBackgroundColor(l.page.paper); f.l = l.rect[0] * x; f.r = l.rect[2] * x + w * inn; f.b = (l.rect[3] - l.rect[1]) * x + h * inn; f.round = px(BLOCK) * minOf(1f, x * 3f); f.translationX = 0f; f.translationY = l.rect[1] * x
            // The card's own words give way to the page's before the page is half open. The sheet keeps the card's colour meanwhile, so nothing flashes in between.
            l.page.view.alpha = ((inn - .05f) / .42f).coerceIn(0f, 1f)
            // Over its card it comes out of, and goes back into, nothing: the card may lie half under something else.
            f.alpha = (inn / .16f).coerceIn(0f, 1f)
        } else { f.l = 0f; f.r = w; f.b = h; f.round = px(28) * minOf(1f, x * 6f); f.translationX = w * x; f.translationY = 0f }
        f.clipToOutline = x > 0f; f.invalidateOutline()
        levels.getOrNull(levels.indexOf(l) - 1)?.leaf?.let { u -> val inn = 1 - x; if (l.from == null) u.translationX = -w * .16f * inn; val deep = if (l.from == null) .06f else .045f; u.scaleX = 1 - deep * inn; u.scaleY = 1 - deep * inn; u.l = 0f; u.r = w; u.b = h; u.round = px(34) * minOf(1f, inn * 5f); u.clipToOutline = inn > .001f; u.invalidateOutline(); u.foreground = veil; veil.alpha = (inn * if (look === Look.of(act) && act.isNight) 130f else 60f).toInt() }
    }
    /** At rest: only the page on top is drawn at all. */
    private fun settle() { levels.forEachIndexed { i, l -> val t = i == levels.size - 1; if (t) { l.leaf.visibility = VISIBLE; l.leaf.translationX = 0f; l.leaf.scaleX = 1f; l.leaf.scaleY = 1f; l.leaf.foreground = null; l.leaf.clipToOutline = false; l.leaf.background = null } else if (!levels[i + 1].waits) { l.leaf.visibility = INVISIBLE; l.leaf.foreground = null }; l.leaf.still = !t }; levels.lastOrNull()?.page?.let(act::bars) }

    /** How far the page has stepped back behind each sheet that lies over it. */
    private val behind = HashMap<Sheet, Float>(); private var fog = -1
    /** The page behind a sheet goes back a little and out of focus: what matters now is in front. */
    internal fun recede(s: Sheet, share: Float) {
        if (share <= 0f) behind.remove(s) else behind[s] = share; val t = (behind.values.maxOrNull() ?: 0f).coerceIn(0f, 1f); val f = levels.lastOrNull()?.leaf ?: return; val k = 1 - .05f * t
        f.scaleX = k; f.scaleY = k; f.l = 0f; f.r = width.toFloat(); f.b = height.toFloat(); f.round = px(34) * minOf(1f, t * 4f); f.clipToOutline = t > .001f; f.invalidateOutline()
        val b = if (t <= 0f || Glass.saves(context)) 0 else (t * 6).toInt(); if (b != fog) { fog = b; f.setRenderEffect(if (b == 0) null else px(b * 1.6f).let { android.graphics.RenderEffect.createBlurEffect(it, it, android.graphics.Shader.TileMode.CLAMP) }); f.setLayerType(if (b == 0) LAYER_TYPE_NONE else LAYER_TYPE_HARDWARE, null) }
    }

    // Going back

    private var leaving: Level? = null
    /** One step back: a sheet first, then the page itself, then the page before it. False when there is nothing left to go back to. */
    fun back(): Boolean {
        sheets.lastOrNull()?.let { it.close(); return true }
        if (levels.last().page.back()) return true; if (levels.size == 1) return false
        keysAway(); val l = levels.removeAt(levels.size - 1); val u = levels.last(); l.page.hidden(); l.leaf.still = true; u.leaf.visibility = VISIBLE; u.leaf.still = false; levels += l; l.out.stop()
        val end = { levels.remove(l); removeView(l.leaf); l.page.end(); l.from?.alpha = 1f; act.catchBack(); settle() }
        // The page underneath is told at once; the one that leaves only fades from sight.
        act.bars(u.page)
        u.page.refresh(); u.page.shown()
        if (l.from != null && (!l.from.isAttachedToWindow || l.waits)) { l.rect[1] += px(40); l.rect[3] = l.rect[1] + px(120) }
        if (l.waits || !Ease.on) end() else { going = true; l.out.go(1f, l.out.speed) { going = false; end() } }; return true
    }
    private var going = false
    /** The finger moves the page aside, by [share] of the whole way. */
    fun peek(share: Float) { val s = sheets.lastOrNull(); if (s != null) { s.peek(share); return }; if (going || levels.size < 2) return; val l = levels.last(); if (l.waits) return; under(l)?.leaf?.visibility = VISIBLE; l.out.jump(share * .16f) }
    fun unpeek() { sheets.lastOrNull()?.let { it.peek(0f); return }; if (going || levels.size < 2) return; levels.last().out.go(0f) { settle() } }
    /** Whether a step back is this app's to take, or leaves the app. */
    val deep get() = levels.size > 1 || sheets.isNotEmpty() || levels.lastOrNull()?.page?.let { it is Home && it.tab != 0 } == true

    /** Puts [p] in the place of the page on top. */
    fun swap(p: Page) { if (levels.size > 1) { val o = levels.removeAt(levels.size - 1); o.page.hidden(); o.page.end(); removeView(o.leaf); open(p, still = true) } else open(p) }
    /** Back to the first page, whatever is open. */
    fun home() { sheets.toList().forEach { it.close() }; while (levels.size > 2) { val l = levels.removeAt(levels.size - 2); l.page.end(); removeView(l.leaf) }; if (levels.size > 1) back() }
    fun refresh() { if (levels.isNotEmpty()) levels.last().page.refresh() }
    fun end() = levels.forEach { it.page.end() }

    // On top of the pages

    internal fun raise(s: Sheet) { note?.let { hush() }; sheets += s; addView(s, LayoutParams(FILL, FILL)); s.edges(edges); act.catchBack(); levels.last().leaf.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
    internal fun lower(s: Sheet) { sheets -= s; removeView(s); act.catchBack(); if (sheets.isEmpty()) levels.lastOrNull()?.leaf?.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    private var note: View? = null; private val hush = Runnable { hush() }
    /** One line at the bottom, with a way to take the last thing back. [gone] is told when it has left without that. */
    fun say(words: CharSequence, act: CharSequence? = null, gone: () -> Unit = {}, does: () -> Unit = {}) {
        hush(); var used = false; val c = look
        val v = context.line(20, 0, 8, 0) { background = round(c.ink, px(ROUND)); minimumHeight = dp(56); elevation = px(6)
            put(context.words(words, Type.LABEL, c.ground, 2), 0, FIT, 1f, t = 10, b = 10, r = 12); if (act != null) put(context.button(act, Kind.BARE) { used = true; does(); hush() }.apply { setTextColor(c.ground); press(null, 15, c.ground) }) }
        v.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE; v.tag = Runnable { if (!used) gone() }
        note = v; addView(v, LayoutParams(FILL, FIT, Gravity.BOTTOM)); placeNote(v); v.arrive(rise = 24f); postDelayed(hush, if (act != null) 5_500L else 2_800L)
    }
    private fun placeNote(v: View) { v.layoutParams = (v.layoutParams as LayoutParams).apply { val side = maxOf(dp(16), (width.coerceAtLeast(this@Stage.width) - dp(560)) / 2); setMargins(side + edges.left, 0, side + edges.right, edges.low + dp(if (edges.keys > 0) 12 else 92)) } }
    private fun hush() { removeCallbacks(hush); val v = note ?: return; note = null; (v.tag as Runnable).run(); if (Ease.on) v.animate().alpha(0f).translationY(px(16)).setStartDelay(0).setDuration(180).setInterpolator(Ease.IN).withEndAction { removeView(v) }.start() else removeView(v) }

    fun keysAway() { val f = findFocus() ?: return; f.clearFocus(); context.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0) }
    fun keysFor(f: TextView) { f.requestFocus(); f.postDelayed({ context.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(f, 0) }, 60) }
}
