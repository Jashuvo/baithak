package com.jubayed.baithak.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.InputDevice
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EdgeEffect
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One piece of a [Flow]. [id] says which piece it is and never changes; [data] is all that is drawn in it, so a piece
 * whose data is the same is left alone. [kind] says which views can stand in for each other.
 */
/** [joined]: one of several that make up a block of one color. A new one comes out from under the one above it, so that the block grows instead of coming apart. */
class Cell(val kind: String, val id: Any, val data: Any?, val sticks: Boolean = false, val joined: Boolean = false, val make: (Context) -> View, val bind: (View) -> Unit = {})

/** A piece that takes the whole width of the screen, on a tablet too. */
interface Broad

/**
 * A list that holds only what is on the screen, however long the meeting was. Pieces that are added, taken away or
 * moved glide to their places; nothing blinks, and nothing under the finger is ever swapped for something else.
 */
@SuppressLint("ViewConstructor")
class Flow(context: Context) : ViewGroup(context) {
    private class Held(val view: View, var cell: Cell) { var index = 0 }

    var cells: List<Cell> = emptyList(); private set
    private var places: Map<Any, Int> = emptyMap()
    private val held = LinkedHashMap<Any, Held>(); private val spare = HashMap<String, ArrayDeque<View>>()
    /** The piece the list hangs from, and where its top is. */
    private var anchor = 0; private var anchorTop = 0
    private val leaving = ArrayList<View>()
    /** Where a piece that sticks comes to rest, from the top. */
    var stickAt = 0; set(v) { if (field != v) { field = v; requestLayout() } }
    /** Told after every move: how far the first piece has gone up, or a large number once it is out of sight. */
    var moved: ((Int) -> Unit)? = null
    /** Told how far a finger, or its swing, has just moved the list: below 0 towards its end. */
    var went: ((Int) -> Unit)? = null
    /** Told when a finger takes hold. */
    var taken: (() -> Unit)? = null
    /** Stays at the end when something is added there, as long as the end is in sight. */
    var follows = false
    /** What is there first comes up one after the other, once. */
    var rises = false
    /** The widest a line gets. On a tablet the rest is margin. */
    var widest = dp(680)

    init { clipToPadding = false; isFocusable = false; setWillNotDraw(false); isChildrenDrawingOrderEnabled = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; descendantFocusability = FOCUS_AFTER_DESCENDANTS }

    // What is shown

    /** Shows [next]. [glide]: what stays moves to its new place, what is new comes into view. */
    fun show(next: List<Cell>, glide: Boolean = true) {
        val old = cells; val laid = height > 0 && held.isNotEmpty(); val atEnd = follows && laid && !canScrollVertically(1); val atTop = laid && !follows && glide && gone() <= 0
        if (old.size == next.size && next.indices.all { next[it].id == old[it].id && next[it].data == old[it].data && next[it].kind == old[it].kind }) { cells = next; held.values.forEach { h -> places[h.cell.id]?.let { h.cell = next[it] } }; return }
        val were = if (laid && glide && Ease.on && isShown) held.values.associate { it.cell.id to it.view.top + it.view.translationY } else null
        val to = HashMap<Any, Int>(next.size * 2); next.forEachIndexed { i, c -> check(to.put(c.id, i) == null) { "twice in one list: ${c.id}" } }
        // The list goes on hanging from what the reader is looking at, as long as that is still there.
        if (atTop) { anchor = 0; anchorTop = paddingTop } else if (laid) { val h = held.values.filter { !stuck(it) && it.view.bottom > paddingTop }.sortedBy { it.index }.firstOrNull { to.containsKey(it.cell.id) }; if (h != null) { anchor = to.getValue(h.cell.id); anchorTop = h.view.top } else { anchor = anchor.coerceIn(0, max(0, next.size - 1)) } }
        cells = next; places = to
        for (h in held.values.toList()) {
            val i = to[h.cell.id]; val c = i?.let(next::get)
            if (c == null || c.kind != h.cell.kind) { held.remove(h.cell.id); if (were != null && c == null && h.view.bottom > 0 && h.view.top < height) leave(h.view, h.cell.kind) else put(h.view, h.cell.kind) }
            else { val same = c.data == h.cell.data; h.cell = c; h.index = i; if (!same) c.bind(h.view) }
        }
        if (!laid) { if (follows && next.isNotEmpty()) aim = next.size - 1 to paddingTop; requestLayout(); return }
        if (atEnd) { fill(); while (canScrollVertically(1)) if (shift(-height) == 0) break }
        remeasure(); fill(); requestLayout(); invalidate(); moved?.invoke(gone())
        if (were != null) for (h in held.values) { val v = h.view; val was = were[h.cell.id]; v.animate().cancel()
            if (was != null) { val d = was - v.top; if (abs(d) > 1 && abs(d) < height) { v.translationY = d; v.animate().translationY(0f).setStartDelay(0).setDuration(340).setInterpolator(Ease.OUT) } else v.translationY = 0f; if (v.alpha != 1f) v.animate().alpha(1f) }
            else if (h.cell.joined) { v.alpha = 1f; v.translationZ = -1f; v.translationY = -v.height.toFloat(); v.animate().translationY(0f).setStartDelay(0).setDuration(340).setInterpolator(Ease.OUT).withEndAction { v.translationZ = 0f } }
            else { v.alpha = 0f; v.translationY = px(10); v.animate().alpha(1f).translationY(0f).setStartDelay(70).setDuration(320).setInterpolator(Ease.OUT) } }
    }
    private fun leave(v: View, kind: String) { leaving += v; v.isPressed = false; v.animate().cancel(); v.animate().alpha(0f).setStartDelay(0).setDuration(90).setInterpolator(Ease.OUT).withEndAction { leaving -= v; put(v, kind) } }
    private fun put(v: View, kind: String) { v.animate().cancel(); v.alpha = 1f; v.translationY = 0f; v.translationZ = 0f; v.scaleX = 1f; v.scaleY = 1f; v.isPressed = false; if (v.parent === this) removeViewInLayout(v); spare.getOrPut(kind) { ArrayDeque() }.let { if (it.size < 12) it.addLast(v) }; invalidate() }

    /** The view that shows [id] now, if it is on the screen. */
    fun view(id: Any): View? = held[id]?.view
    fun each(does: (Cell, View) -> Unit) = held.values.forEach { does(it.cell, it.view) }
    fun index(id: Any) = places[id] ?: -1

    // Laying out

    private val side get() = max(paddingLeft, (width - widest) / 2)
    private fun hold(i: Int): Held {
        val c = cells[i]; held[c.id]?.let { it.index = i; return it }
        val v = spare[c.kind]?.removeLastOrNull() ?: c.make(context); c.bind(v); val h = Held(v, c); h.index = i; held[c.id] = h
        addViewInLayout(v, -1, v.layoutParams ?: LayoutParams(FILL, FIT), true); measure(v); return h
    }
    private fun measure(v: View) { val w = if (v is Broad) width else min(width - paddingLeft - paddingRight, widest); val p = v.layoutParams; v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), if (p != null && p.height > 0) MeasureSpec.makeMeasureSpec(p.height, MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)) }
    private fun remeasure() = held.values.forEach { measure(it.view) }
    private fun place(h: Held, top: Int) { val v = h.view; val x = if (v is Broad) 0 else side; v.layout(x, top, x + v.measuredWidth, top + v.measuredHeight) }

    /** When the room at the top changes, the list goes along, instead of slipping under what now stands there. */
    override fun setPadding(l: Int, t: Int, r: Int, b: Int) { val d = t - paddingTop; if (l == paddingLeft && r == paddingRight && b == paddingBottom && d == 0) return; super.setPadding(l, t, r, b); if (d != 0 && height > 0 && held.isNotEmpty()) { anchorTop += d; requestLayout() } }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { if (width == 0 || height == 0) return; if (held.isEmpty() && anchor == 0) anchorTop = paddingTop; if (changed && follows && ended && aim == null && cells.isNotEmpty()) aim = cells.size - 1 to paddingTop; if (aim != null) aim!!.let { (i, y) -> aim = null; anchor = i.coerceIn(0, max(0, cells.size - 1)); anchorTop = y }; remeasure(); fill(); moved?.invoke(gone()); if (rises && held.isNotEmpty()) rise() }
    private fun rise() { rises = false; if (!Ease.on) return; held.values.sortedBy { it.index }.take(14).forEachIndexed { k, h -> h.view.apply { alpha = 0f; translationY = px(30); scaleX = .97f; scaleY = .97f; animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(k * 34L).setDuration(520).setInterpolator(Ease.OUT) } } }
    private var aim: Pair<Int, Int>? = null

    /** Puts pieces from the anchor down and up until the screen is full, and takes in what has left it. */
    private fun fill() {
        if (cells.isEmpty()) { held.values.toList().forEach { held.remove(it.cell.id); put(it.view, it.cell.kind) }; return }
        anchor = anchor.coerceIn(0, cells.size - 1); val seen = HashSet<Any>(); val low = height; val high = 0
        fun down(from: Int, y: Int): Pair<Int, Int> { var i = from; var top = y; while (i < cells.size && top < low) { val h = hold(i); place(h, top); seen += h.cell.id; top += h.view.measuredHeight; i++ }; return i to top }
        fun up(from: Int, y: Int): Pair<Int, Int> { var i = from; var end = y; while (i > 0 && end > high) { i--; val h = hold(i); end -= h.view.measuredHeight; place(h, end); seen += h.cell.id }; return i to end }
        var (last, bottom) = down(anchor, anchorTop); var (first, top) = up(anchor, anchorTop)
        // Not past the end, and then not past the beginning.
        if (last == cells.size && bottom < height - paddingBottom) { val d = height - paddingBottom - bottom; held.values.forEach { if (it.cell.id in seen) it.view.offsetTopAndBottom(d) }; anchorTop += d; val u = up(first, top + d); first = u.first; top = u.second }
        if (first == 0 && top > paddingTop) { val d = paddingTop - top; held.values.forEach { if (it.cell.id in seen) it.view.offsetTopAndBottom(d) }; anchorTop += d; last = down(last, if (last > 0) bottomOf(last - 1) else paddingTop).first }
        // The one that sticks: the last of its kind that has gone past its resting place.
        val s = (last - 1 downTo 0).firstOrNull { cells[it].sticks && (held[cells[it].id]?.takeIf { h -> h.cell.id in seen }?.let { h -> h.view.top <= stickAt } ?: (it < first)) }
        for (h in held.values.toList()) if (h.cell.id !in seen && h.index != s) { held.remove(h.cell.id); put(h.view, h.cell.kind) }
        stuckIndex = -1; stuckView = null
        if (s != null) { val h = hold(s); val next = (s + 1 until last).firstOrNull { cells[it].sticks }?.let { held[cells[it].id]?.view?.top }; val y = if (next != null) min(stickAt, next - h.view.measuredHeight) else stickAt; if (h.cell.id !in seen || h.view.top < y) { place(h, y); stuckIndex = s; stuckView = h.view } }
        // The list hangs from what is topmost in sight, so that heights changing above do not push it about.
        held.values.filter { !stuck(it) && it.view.bottom > paddingTop }.minByOrNull { it.index }?.let { anchor = it.index; anchorTop = it.view.top }
        awakenScrollBars(); ended = follows && !canScrollVertically(1)
    }
    /** The end was in sight after the last move: it stays so when the room for the list changes. */
    private var ended = false
    private fun bottomOf(i: Int) = held[cells[i].id]?.view?.bottom ?: 0
    private var stuckIndex = -1; private var stuckView: View? = null
    private fun stuck(h: Held) = h.index == stuckIndex
    /** Whether the piece that sticks is at rest there now, over the others. */
    val stuck get() = stuckIndex >= 0
    /** What sticks is drawn, and touched, over the rest; what is leaving, under it. */
    override fun getChildDrawingOrder(n: Int, i: Int): Int {
        val s = stuckView?.let(::indexOfChild) ?: -1; val gone = leaving.size
        if (gone == 0) return if (s < 0) i else if (i == n - 1) s else if (i >= s) i + 1 else i
        val order = (0 until n).sortedBy { val v = getChildAt(it); if (v === stuckView) 2 else if (v in leaving) 0 else 1 }; return order[i]
    }

    /** How far the list has been moved from its beginning; a large number once the first piece is out of sight. */
    fun gone(): Int = held[cells.firstOrNull()?.id ?: return 0]?.takeIf { !stuck(it) }?.let { paddingTop - it.view.top } ?: Int.MAX_VALUE

    /** Moves everything by [dy] and gives back how much of it there was room for. */
    private fun shift(dy: Int): Int {
        if (dy == 0 || held.isEmpty()) return 0
        val step = dy.coerceIn(-height, height); val a = held[cells[anchor].id]; val b = held.values.filter { !stuck(it) }.maxByOrNull { it.index }; val wasA = a?.view?.top ?: 0; val wasB = b?.view?.top ?: 0; anchorTop += step; fill()
        fun still(h: Held?) = h != null && held[h.cell.id] === h && !stuck(h)
        val done = if (still(a)) a!!.view.top - wasA else if (still(b)) b!!.view.top - wasB else step
        if (done != 0) { moved?.invoke(gone()); went?.invoke(done); invalidate() }; return done
    }

    // Moving by hand

    private val slop = ViewConfiguration.get(context).scaledTouchSlop; private val slowest = ViewConfiguration.get(context).scaledMinimumFlingVelocity; private val fastest = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private val roll = OverScroller(context); private var rollAt = 0; private var speed: VelocityTracker? = null; private var pointer = -1; private var downX = 0f; private var downY = 0f; private var lastY = 0f; private var drags = false
    private val above = EdgeEffect(context); private val below = EdgeEffect(context)

    override fun shouldDelayChildPressedState() = true
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { val rolling = !roll.isFinished || glide != null; halt(); pointer = e.getPointerId(0); downX = e.x; downY = e.y; lastY = e.y; drags = rolling || above.distance > 0 || below.distance > 0; speed?.recycle(); speed = VelocityTracker.obtain().apply { addMovement(e) }; if (drags) taken?.invoke() }
            MotionEvent.ACTION_MOVE -> if (!drags) { val i = e.findPointerIndex(pointer); if (i >= 0) { val dx = e.getX(i) - downX; val dy = e.getY(i) - downY; speed?.addMovement(e); if (abs(dy) > slop && abs(dy) > abs(dx) * 1.2f) grab(e.getY(i), dy) } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drags = false
        }
        return drags
    }
    private fun grab(y: Float, dy: Float) { drags = true; lastY = downY + if (dy > 0) slop else -slop; parent?.requestDisallowInterceptTouchEvent(true); taken?.invoke() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        speed?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return cells.isNotEmpty()
            MotionEvent.ACTION_POINTER_DOWN -> { val i = e.actionIndex; pointer = e.getPointerId(i); lastY = e.getY(i) }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) { val i = if (e.actionIndex == 0) 1 else 0; pointer = e.getPointerId(i); lastY = e.getY(i) }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pointer); if (i < 0) return true; val y = e.getY(i)
                if (!drags && abs(y - downY) > slop) grab(y, y - downY)
                if (drags) { var dy = y - lastY; lastY = y; dy -= letGo(dy, e.getX(i)); val whole = dy.toInt(); lastY -= dy - whole; val left = whole - shift(whole); if (left != 0) pull(left, e.getX(i)) }
            }
            MotionEvent.ACTION_UP -> { if (drags) { speed?.computeCurrentVelocity(1000, fastest.toFloat()); val v = speed?.getYVelocity(pointer) ?: 0f; if (above.distance > 0 || below.distance > 0) { above.onRelease(); below.onRelease(); postInvalidateOnAnimation() } else if (abs(v) > slowest) fling(v.toInt()) }; done() }
            MotionEvent.ACTION_CANCEL -> { above.onRelease(); below.onRelease(); postInvalidateOnAnimation(); done() }
        }
        return true
    }
    private fun done() { drags = false; pointer = -1; speed?.recycle(); speed = null }
    /** A stretched edge first goes back before the list moves again. */
    private fun letGo(dy: Float, x: Float): Float { val s = x / width; var used = 0f
        if (above.distance > 0 && dy < 0) { used = above.onPullDistance(dy / height, s) * height; postInvalidateOnAnimation() } else if (below.distance > 0 && dy > 0) { used = -below.onPullDistance(-dy / height, 1 - s) * height; postInvalidateOnAnimation() }; return used }
    private fun pull(left: Int, x: Float) { if (overScrollMode == OVER_SCROLL_NEVER) return; val s = x / width; if (left > 0) above.onPullDistance(left.toFloat() / height, s) else below.onPullDistance(-left.toFloat() / height, 1 - s); postInvalidateOnAnimation() }

    fun fling(v: Int) { rollAt = 0; roll.fling(0, 0, 0, v, 0, 0, Int.MIN_VALUE, Int.MAX_VALUE); postInvalidateOnAnimation() }
    private fun halt() { roll.forceFinished(true); glide?.cancel(); glide = null }
    override fun computeScroll() {
        if (!roll.computeScrollOffset()) return
        val d = roll.currY - rollAt; rollAt = roll.currY; val left = d - shift(d)
        if (left != 0) { val v = roll.currVelocity.toInt(); roll.forceFinished(true); if (left > 0) above.onAbsorb(v) else below.onAbsorb(v) }
        postInvalidateOnAnimation()
    }
    override fun draw(c: Canvas) {
        super.draw(c)
        fun edge(e: EdgeEffect, turned: Boolean) { if (e.isFinished) return; val n = c.save(); if (turned) { c.translate(0f, height.toFloat()); c.rotate(180f, width / 2f, 0f) }; e.setSize(width, height); if (e.draw(c)) postInvalidateOnAnimation(); c.restoreToCount(n) }
        edge(above, false); edge(below, true)
    }
    override fun onGenericMotionEvent(e: MotionEvent): Boolean { if (e.isFromSource(InputDevice.SOURCE_CLASS_POINTER) && e.action == MotionEvent.ACTION_SCROLL) { val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL); if (v != 0f) { halt(); return shift((v * ViewConfiguration.get(context).scaledVerticalScrollFactor).toInt()) != 0 } }; return super.onGenericMotionEvent(e) }

    // Moving by itself

    private var glide: android.animation.Animator? = null
    /** Puts piece [i] with its top at [y], at once. */
    fun jump(i: Int, y: Int = paddingTop) { halt(); if (height == 0 || cells.isEmpty()) { aim = i to y; return }; anchor = i.coerceIn(0, cells.size - 1); anchorTop = y; fill(); moved?.invoke(gone()); invalidate() }
    /** Brings piece [i] with its top to [y]. What is far away is brought near first, so that the way is never longer than a screen. */
    fun bring(i: Int, y: Int = paddingTop, then: () -> Unit = {}) {
        if (i !in cells.indices) return; if (height == 0 || !Ease.on) { jump(i, y); then(); return }
        halt(); val far = height * 5 / 4; var h = held[cells[i].id]?.takeIf { !stuck(it) }
        if (h == null) { val under = i > anchor; anchor = i; anchorTop = if (under) y + far else y - far; fill(); h = held[cells[i].id] }
        val d = y - (h?.view?.top ?: anchorTop); if (d == 0) { then(); return }
        var gone = 0; glide = play((260 + 220 * min(1f, abs(d) / height.toFloat())).toLong(), Ease.BOTH, end = { glide = null; then() }) { t -> val to = (d * t).toInt(); val step = to - gone; if (step != 0) { gone = to; shift(step) } }
    }
    /** What the reader is looking at, to come back to it later with [jump]: the piece and where its top stands. */
    fun place(): Pair<Any, Int>? = cells.getOrNull(anchor)?.let { it.id to anchorTop }
    fun top() { if (gone() > height * 2) jump(min(cells.size - 1, 6)); bring(0) }

    override fun requestChildRectangleOnScreen(child: View, r: Rect, now: Boolean): Boolean { val top = child.top + r.top; val end = child.top + r.bottom; val low = height - paddingBottom - dp(12); val high = max(paddingTop, stickAt) + dp(12); val d = if (end > low) max(low - end, high - top) else if (top < high) high - top else 0; return d != 0 && shift(d) != 0 }

    // For the screen reader, the keyboard and the scroll bar

    override fun canScrollVertically(way: Int): Boolean { if (held.isEmpty()) return false; val f = held[cells.first().id]; val l = held[cells.last().id]; return if (way < 0) f == null || stuck(f) || f.view.top < paddingTop else l == null || l.view.bottom > height - paddingBottom }
    override fun computeVerticalScrollRange() = max(1, cells.size) * 100
    override fun computeVerticalScrollExtent() = max(1, held.size) * 100
    override fun computeVerticalScrollOffset() = anchor * 100
    override fun getAccessibilityClassName(): CharSequence = "android.widget.ListView"
    override fun onInitializeAccessibilityNodeInfo(i: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(i); i.isScrollable = canScrollVertically(1) || canScrollVertically(-1); i.collectionInfo = AccessibilityNodeInfo.CollectionInfo.obtain(cells.size, 1, false)
        if (canScrollVertically(1)) { i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN) }
        if (canScrollVertically(-1)) { i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD); i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP) }
    }
    override fun performAccessibilityAction(a: Int, x: Bundle?): Boolean {
        val page = height - paddingTop - paddingBottom - dp(48)
        return when (a) { AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, android.R.id.accessibilityActionScrollDown -> shift(-page) != 0; AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, android.R.id.accessibilityActionScrollUp -> shift(page) != 0; else -> super.performAccessibilityAction(a, x) }.also { if (it) sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED) }
    }
    override fun generateDefaultLayoutParams() = LayoutParams(FILL, FIT)
    override fun onDetachedFromWindow() { halt(); super.onDetachedFromWindow() }
}
