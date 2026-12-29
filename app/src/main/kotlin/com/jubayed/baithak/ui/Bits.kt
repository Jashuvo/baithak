package com.jubayed.baithak.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.R
import kotlin.math.abs

/** How round the corners of small things are, of buttons, and of the large blocks of colour. */
const val SMALL = 14; const val ROUND = 19; const val BLOCK = 32

/** The box of a task in its owner's colour: it fills from the middle when it is done, and the tick is drawn into it. */
class Tick(context: Context) : View(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }; private val path = Path(); private var color = look.ink; private var ground = Look.INK
    private val full = Spring(0f, 420f, .6f) { invalidate() }.apply { fine = .004f }
    var on = false; private set
    init { accessibilityDelegate = Role("CheckBox") { it.isCheckable = true; it.isChecked = on } }
    /** [ground] is the colour of the tick itself. */
    fun show(on: Boolean, color: Int, moves: Boolean = false, ground: Int = Look.INK) { this.color = color; this.ground = ground; val to = if (on) 1f else 0f; val same = this.on == on; this.on = on; contentDescription = context.getString(if (on) R.string.task_done else R.string.task_open); if (moves && !same) full.go(to, if (on) 9f else 0f) else if (!moves) full.jump(to); invalidate() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(48), dp(48))
    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val f = full.at; val line = px(2.1f); val h = px(11.8f) - line / 2; val r = px(7.6f)
        p.style = Paint.Style.STROKE; p.strokeWidth = line; p.color = color; c.drawRoundRect(x - h, y - h, x + h, y + h, r, r, p); if (f <= .01f) return
        val s = px(11.8f) * f.coerceIn(0f, 1.16f); val k = px(8) * f.coerceIn(0f, 1.16f); p.style = Paint.Style.FILL; c.drawRoundRect(x - s, y - s, x + s, y + s, k, k, p)
        val u = px(1); val at = ((f - .35f) / .65f).coerceIn(0f, 1f); if (at <= 0f) return; p.style = Paint.Style.STROKE; p.color = ground; p.strokeWidth = px(2.5f); path.rewind(); path.moveTo(x - 5 * u, y + .3f * u); val a = (at / .38f).coerceAtMost(1f); path.lineTo(x - (5 - 3.4f * a) * u, y + (.3f + 3.5f * a) * u); if (at > .38f) { val b = (at - .38f) / .62f; path.lineTo(x + (-1.6f + 6.9f * b) * u, y + (3.8f - 7.4f * b) * u) }; c.drawPath(path, p)
    }
}

/**
 * A few ways to look at the same thing, side by side. The black one is where the reader is; it slides to the next when that is chosen.
 * [block]: they stand on a colour and not on paper.
 */
@SuppressLint("ViewConstructor")
class Pills(context: Context, names: List<CharSequence>, at: Int = 0, private val block: Boolean = false, private val tall: Int = 42, private val pick: (Int) -> Unit) : LinearLayout(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val place: Spring = Spring(at.toFloat(), 520f, .86f) { moved() }.apply { fine = .002f }
    var chosen = at; private set
    private val on = if (block) Look.INK else look.ink; private val onText = if (block) WHITE else look.ground; private val off = if (block) Look.INK.at(.11f) else look.card; private val offText = if (block) Look.INK else look.ink
    private val words = names.mapIndexed { i, n -> put(context.words(n, Type.LABEL, lines = 1).apply { gravity = Gravity.CENTER; minHeight = dp(48); pad(if (tall < 40) 13 else 17, 0); tap("Tab") { choose(i, true) } }, r = if (i == names.size - 1) 0 else 8) }
    init { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setWillNotDraw(false); paint() }
    private fun moved() { paint(); invalidate() }
    private fun paint(): Unit = words.forEachIndexed { i, v -> v.setTextColor(mix(offText, onText, (1 - abs(place.at - i) * 1.6f).coerceIn(0f, 1f))); v.isSelected = i == chosen }
    fun name(i: Int, s: CharSequence) = words[i].say(s)
    fun choose(i: Int, tell: Boolean = false) { if (i != chosen) { chosen = i; if (isShown) place.go(i.toFloat()) else place.jump(i.toFloat()); if (tell) tick() }; paint(); if (tell) pick(i) }
    override fun dispatchDraw(c: Canvas) {
        val h = px(tall) / 2; val y = height / 2f; val r = px(if (tall < 40) 12.5f else 14.5f); p.color = off; for (v in words) c.drawRoundRect(v.left.toFloat(), y - h, v.right.toFloat(), y + h, r, r, p)
        val a = words[place.at.toInt().coerceIn(0, words.size - 1)]; val b = words[(place.at.toInt() + 1).coerceIn(0, words.size - 1)]; val t = (place.at - place.at.toInt()).coerceIn(-.05f, 1f); p.color = on; c.drawRoundRect(a.left + (b.left - a.left) * t, y - h, a.right + (b.right - a.right) * t, y + h, r, r, p); super.dispatchDraw(c)
    }
}

/** A choice of a few that share the whole width: the mark slides under the one that is chosen. */
@SuppressLint("ViewConstructor")
class Pick(context: Context, private val names: List<CharSequence>, at: Int = 0, private val pick: (Int) -> Unit) : LinearLayout(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val place = Spring(at.toFloat(), 560f, .88f) { invalidate() }.apply { fine = .002f }
    var chosen = at; private set
    private val words = names.mapIndexed { i, n -> put(context.words(n, Type.LABEL).apply { gravity = Gravity.CENTER; minHeight = dp(46); maxLines = 2; pad(6, 4); tap("RadioButton") { choose(i) } }, 0, FILL, 1f) }
    init { orientation = HORIZONTAL; background = round(look.card, px(ROUND)); pad(4, 4); setWillNotDraw(false); paint() }
    private fun paint() = words.forEachIndexed { i, v -> v.setTextColor(if (i == chosen) look.ground else look.ink); v.isSelected = i == chosen }
    private fun choose(i: Int) { if (i != chosen) { chosen = i; paint(); if (isShown) place.go(i.toFloat()) else place.jump(i.toFloat()); tick() }; pick(i) }
    override fun dispatchDraw(c: Canvas) { val w = (width - paddingLeft - paddingRight) / names.size.toFloat(); val at = if (layoutDirection == LAYOUT_DIRECTION_RTL) names.size - 1 - place.at else place.at; val x = paddingLeft + w * at; p.color = look.ink; c.drawRoundRect(x, paddingTop.toFloat(), x + w, height - paddingBottom.toFloat(), px(15), px(15), p); super.dispatchDraw(c) }
}

/** The parts of the app at the foot of its first page. The mark behind a picture grows out of it when the reader gets there. */
@SuppressLint("ViewConstructor")
class Foot(context: Context, private val items: List<Pair<Int, CharSequence>>, at: Int = 0, private val pick: (Int) -> Unit) : LinearLayout(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Letters.of(context, 700) }; private var place = at.toFloat(); private var chosen = -1; private val says = ArrayList<TextView>(); private val icons = ArrayList<android.widget.ImageView>(); private val counts = IntArray(items.size)
    init {
        orientation = HORIZONTAL; setWillNotDraw(false); setBackgroundColor(look.ground); val k = resources.configuration.fontScale.coerceIn(.9f, 1.25f)
        items.forEachIndexed { i, (icon, s) -> put(context.column(0, 11, 0, 9) { gravity = Gravity.CENTER_HORIZONTAL; icons += put(context.picture(icon, look.soft), 24, 24); says += put(context.words(s, Type.TINY, lines = 1).apply { setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12.5f * k); typeface = Letters.of(context, 600) }, t = 9); tap("Tab") { pick(i) } }, 0, FIT, 1f) }; mark(at)
    }
    private fun mark(i: Int) { if (i == chosen) return; chosen = i; items.indices.forEach { val on = it == i; icons[it].ink = if (on) look.ink else look.soft; says[it].setTextColor(if (on) look.ink else look.soft); getChildAt(it).isSelected = on } }
    fun count(i: Int, n: Int) { if (counts[i] == n) return; counts[i] = n; getChildAt(i).contentDescription = "${items[i].second}" + if (n > 0) ", $n" else ""; invalidate() }
    fun lean(to: Float) { place = to; mark(kotlin.math.round(to).toInt().coerceIn(0, items.size - 1)); invalidate() }
    override fun dispatchDraw(c: Canvas) {
        p.color = look.hair; c.drawRect(0f, 0f, width.toFloat(), maxOf(1f, px(.8f)), p)
        for (i in items.indices) { val v = getChildAt(i); val x = v.left + v.width / 2f; val near = (1 - abs(place - i)).coerceIn(0f, 1f); if (near > 0f) { val w = px(16 + 17 * near); p.color = look.sunk.at(near); c.drawRoundRect(x - w, px(7), x + w, px(39), px(16), px(16), p) } }
        super.dispatchDraw(c)
        for (i in items.indices) if (counts[i] > 0) { val v = getChildAt(i); val x = v.left + v.width / 2f + px(13); val y = px(11); val s = if (counts[i] > 99) "99" else "${counts[i]}"; p.textSize = px(11); val w = maxOf(px(8.5f), p.measureText(s) / 2 + px(4.8f)); val near = 1 - abs(place - i).coerceIn(0f, 1f); p.color = if (near > .5f) mix(look.ground, look.sunk, near) else look.ground; c.drawRoundRect(x - w - px(2), y - px(10.5f), x + w + px(2), y + px(10.5f), px(10.5f), px(10.5f), p); p.color = Look.GOLD; c.drawRoundRect(x - w, y - px(8.5f), x + w, y + px(8.5f), px(8.5f), px(8.5f), p); p.color = Look.INK; c.drawText(s, x, y - (p.descent() + p.ascent()) / 2, p) }
    }
}

/** On or off. */
class Switch(context: Context, on: Boolean = false, private val told: (Boolean) -> Unit) : View(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val at = Spring(if (on) 1f else 0f, 560f, .8f) { invalidate() }.apply { fine = .004f }
    var on = on; private set
    init { tap("Switch") { flip() }; accessibilityDelegate = Role("Switch") { it.isCheckable = true; it.isChecked = this.on } }
    fun flip() { on = !on; at.go(if (on) 1f else 0f); tick(); told(on) }
    fun show(on: Boolean) { if (on == this.on) return; this.on = on; if (isShown) at.go(if (on) 1f else 0f) else at.jump(if (on) 1f else 0f) }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(52), dp(48))
    override fun onDraw(c: Canvas) { val a = at.at.coerceIn(-.1f, 1.1f); val y = height / 2f; val h = px(30); val w = px(50); val l = (width - w) / 2; val r = px(11); p.color = mix(look.faint, look.ink, a.coerceIn(0f, 1f)); c.drawRoundRect(l, y - h / 2, l + w, y + h / 2, r, r, p); p.color = mix(WHITE, look.ground, a.coerceIn(0f, 1f)); val s = px(11); val x = l + h / 2 + (w - h) * a; val wide = px(3) * (1 - abs(a * 2 - 1)).coerceIn(0f, 1f); c.drawRoundRect(x - s - wide, y - s, x + s + wide, y + s, px(7.5f), px(7.5f), p) }
}

/** How far something has come. */
class Seam(context: Context, private val color: Int = Look.GOLD, private val under: Int = context.look.sunk) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val share = Spring(0f, 60f, 1f) { invalidate() }.apply { fine = .0008f }
    fun show(v: Float) { if (isShown) share.go(v.coerceIn(0f, 1f)) else share.jump(v.coerceIn(0f, 1f)) }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), dp(14))
    override fun onDraw(c: Canvas) { val y = height / 2f; val r = px(4); p.color = under; c.drawRoundRect(0f, y - r, width.toFloat(), y + r, r, r, p); val w = width * share.at; if (w > 1) { p.color = color; c.drawRoundRect(0f, y - r, maxOf(w, 2 * r), y + r, r, r, p) } }
}

/** A row that goes on past the edge of the screen. */
class Strip(context: Context, make: LinearLayout.() -> Unit = {}) : HorizontalScrollView(context) {
    val row = context.line(24, 0, 24, 0, make)
    init { isHorizontalScrollBarEnabled = false; clipToPadding = false; overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS; addView(row) }
}

/** Things side by side that go on in the next line when there is no more room, as words do. */
class Wrap(context: Context, private val gap: Int = 8) : android.view.ViewGroup(context) {
    private fun go(w: Int, put: (View, Int, Int) -> Unit): Int { var x = 0; var y = 0; var tall = 0; val g = dp(gap); for (i in 0 until childCount) { val v = getChildAt(i); if (v.visibility == GONE) continue; if (x > 0 && x + v.measuredWidth > w) { x = 0; y += tall + g; tall = 0 }; put(v, x, y); x += v.measuredWidth + g; tall = maxOf(tall, v.measuredHeight) }; return y + tall }
    override fun onMeasure(w: Int, h: Int) { val wide = MeasureSpec.getSize(w); for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); setMeasuredDimension(wide, go(wide) { _, _, _ -> }) }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { val rtl = layoutDirection == LAYOUT_DIRECTION_RTL; go(r - l) { v, x, y -> val a = if (rtl) r - l - x - v.measuredWidth else x; v.layout(a, y, a + v.measuredWidth, y + v.measuredHeight) } }
}

/** Pages side by side: a finger moves them, and they come to rest one at a time. */
@SuppressLint("ViewConstructor")
class Pager(context: Context, private val sheets: List<View>, private val told: (Int) -> Unit) : FrameLayout(context) {
    var at = 0; private set
    /** Where it is on its way from one to the other. */
    val place get() = x.at
    /** Told while it moves, for whatever shows which page this is. */
    var leans: ((Float) -> Unit)? = null
    private val x = Spring(0f, 420f, 1f) { v -> place(v); leans?.invoke(v) }.apply { fine = .0008f }
    init { sheets.forEach { addView(it, LayoutParams(FILL, FILL)) }; place(0f) }
    private fun place(v: Float) = sheets.forEachIndexed { i, s -> val d = i - v; s.translationX = d * width; s.visibility = if (abs(d) < .999f) VISIBLE else INVISIBLE }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); place(x.at) }
    fun go(i: Int, still: Boolean = false) { val same = i == at; at = i; if (still) x.jump(i.toFloat()) else x.go(i.toFloat()); if (!same) told(i) }

    private val slop = ViewConfiguration.get(context).scaledPagingTouchSlop; private var downX = 0f; private var downY = 0f; private var from = 0f; private var drags = false; private var speed: android.view.VelocityTracker? = null
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; drags = false; speed?.recycle(); speed = android.view.VelocityTracker.obtain().apply { addMovement(e) } }
            MotionEvent.ACTION_MOVE -> { speed?.addMovement(e); val dx = e.x - downX; if (!drags && abs(dx) > slop && abs(dx) > abs(e.y - downY) * 1.6f && !(at == 0 && dx > 0) && !(at == sheets.size - 1 && dx < 0)) { drags = true; downX = e.x; from = x.at; parent?.requestDisallowInterceptTouchEvent(true) } }
        }
        return drags
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!drags) return super.onTouchEvent(e); speed?.addMovement(e); val w = width.coerceAtLeast(1)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> x.jump((from - (e.x - downX) / w).coerceIn(0f, sheets.size - 1f))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { drags = false; speed?.computeCurrentVelocity(1000); val v = -(speed?.xVelocity ?: 0f) / w; val to = (if (abs(v) > .7f) (if (v > 0) kotlin.math.floor(x.at) + 1 else kotlin.math.ceil(x.at) - 1) else kotlin.math.round(x.at)).toInt().coerceIn(0, sheets.size - 1); val same = to == at; at = to; x.go(to.toFloat(), v); if (!same) { tick(); told(to) } }
        }
        return true
    }
}

/** Something small that can be chosen: a name, a day, a person's part. */
class Chip(context: Context, private val low: Boolean = false) : LinearLayout(context) {
    private val look = context.look; private val face = put(Face(context, 24), r = 8); private val icon = put(AppIcon(context, 22)); val name: TextView = put(context.words("", Type.LABEL, lines = 1)); val more: TextView = put(context.words("", Type.LABEL, look.soft, 1).apply { fontFeatureSettings = "tnum" }, l = 6)
    init { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(42); face.here = false; icon.here = false }
    private fun ground(on: Boolean) { press(round(if (on) look.ink else if (low) look.low else look.card, px(14.5f)), 14.5f, if (on) look.ground else look.ink, give = .04f); name.setTextColor(if (on) look.ground else look.ink); more.setTextColor(if (on) look.ground.at(.7f) else look.soft); isSelected = on }
    /** [hue]: whose face stands in front, or -1. */
    fun show(s: CharSequence, under: CharSequence? = null, hue: Int = -1, on: Boolean = false, dim: Boolean = false) { name.say(s); name.here = true; more.say(under ?: ""); more.here = under != null; face.here = hue >= 0; if (hue >= 0) face.show("$s", hue, bare = s.any(Char::isDigit)); pad(if (hue >= 0) 9 else 16, 0, 16, 0); ground(on); alpha = if (dim) .5f else 1f }
    /** An app: its icon, and its name once it is chosen. */
    fun app(a: String, s: String, on: Boolean) { icon.show(a); name.say(s); name.here = on; more.here = false; (name.layoutParams as LayoutParams).marginStart = dp(8); pad(11, 0, if (on) 15 else 11, 0); ground(on); contentDescription = s }
}

/** A picture in its own small tile, in front of what it stands for. */
fun Context.tile(icon: Int, size: Int = 34, color: Int = look.ink, ground: Int = look.sunk): android.widget.ImageView = picture(icon, color, 10).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; val k = (size * .24f).toInt(); pad(k, k); background = round(ground, px(size * .36f)) }

/** A heading in a list, with the number of things under it. */
class Head(c: Context) : LinearLayout(c) {
    private val name = put(c.words("", Type.HEAD).heading()); private val count = put(c.words("", Type.STRONG, c.look.soft), l = 8)
    init { gravity = Gravity.BOTTOM; pad(24, 30, 24, 6) }
    fun show(s: CharSequence, n: Int = 0, top: Int = 30) { name.say(s); count.here = n > 0; count.say("$n"); pad(24, top, 24, 6) }
}
/** Sentence for sentence what a list may say when it has nothing: a line, and why. */
fun Context.nothing(s: String, why: String) = column(24, 44, 24, 0) { put(words(s, Type.TITLE), FILL); put(words(why, Type.BODY, look.soft), FILL, t = 8) }
