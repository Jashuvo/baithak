package com.jubayed.baithak.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.jubayed.baithak.R
import kotlin.math.abs
import kotlin.math.roundToInt

/** Something that floats over a page and lets it through, softly: where its glass is, and how round. */
interface Pane { val glass: RectF; val round: Float; /** How much of it is there, 0 to 1. */ val clear: Float get() = 1f }

/**
 * A page with things floating over it. What lies under one of them is seen through it as through milky glass, and it moves there
 * as the page moves. The graphics chip does this from what it has drawn already: nothing is drawn or measured a second time,
 * and while nothing moves it costs nothing. A phone that saves its battery gets plain sheets
 * instead, and so does everyone while the notes model is at work: then the chip has better things to do.
 */
class Glass(context: Context) : FrameLayout(context) {
    private val look = context.look; private val behind = RenderNode("page"); private val soft = HashMap<View, RenderNode>(); private val path = Path()
    private val milk: RenderEffect by lazy { val r = px(20); RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) }), RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)) }
    /** Whether the glass is one now. */
    private val thin get() = !saves(context)
    init { clipChildren = false }

    override fun dispatchDraw(c: Canvas) {
        val panes = (0 until childCount).map(::getChildAt).filter { it is Pane }; if (!c.isHardwareAccelerated || panes.isEmpty() || width == 0) { super.dispatchDraw(c); return }
        behind.setPosition(0, 0, width, height); val r = behind.beginRecording(width, height)
        try { r.drawColor(look.ground); r.enableZ(); for (i in 0 until childCount) { val v = getChildAt(i); if (v !is Pane && v.visibility == VISIBLE) drawChild(r, v, drawingTime) }; r.disableZ() } finally { behind.endRecording() }
        c.drawRenderNode(behind)
        for (v in panes) { if (v.visibility != VISIBLE) continue; val p = v as Pane
            if (thin && p.clear > .01f && !p.glass.isEmpty) {
                val g = p.glass; val x = v.left + v.translationX + g.left; val y = v.top + v.translationY + g.top; val w = g.width().roundToInt(); val h = g.height().roundToInt()
                if (w > 0 && h > 0) { val n = soft.getOrPut(v) { RenderNode("glass").apply { setRenderEffect(milk) } }; n.setPosition(0, 0, w, h); val k = n.beginRecording(w, h); try { k.translate(-x, -y); k.drawRenderNode(behind) } finally { n.endRecording() }
                    n.alpha = p.clear; val s = c.save(); path.rewind(); path.addRoundRect(x, y, x + w, y + h, p.round, p.round, Path.Direction.CW); c.clipPath(path); c.translate(x, y); c.drawRenderNode(n); c.restoreToCount(s) }
            }
            c.enableZ(); drawChild(c, v, drawingTime); c.disableZ()
        }
    }

    companion object {
        /** Asked at most once a second: it is wanted for every picture that is drawn. */
        private var asked = 0L; private var saving = false
        /** The notes model is at work on the chip that draws all this: nothing moves by itself, and the glass is plain. */
        var calm = false
        fun saves(c: Context): Boolean { val t = android.os.SystemClock.uptimeMillis(); if (t - asked > 1_000 || asked == 0L) { asked = t; saving = c.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true }; return saving || calm }
        /** The colour of the glass itself, over what shines through; [c] tells whether anything can. */
        fun tint(c: Canvas, v: View): Int { val l = v.context.look; val on = c.isHardwareAccelerated && !saves(v.context); return if (l.dark) l.sunk.at(if (on) .62f else .98f) else WHITE.at(if (on) .68f else .98f) }
    }
}

/** The top of a page: the list goes under it, and shows through once it has. */
class Hood(context: Context) : FrameLayout(context), Pane {
    override val glass = RectF(); override val round = 0f; override var clear = 0f; private set
    private val p = Paint(); private var fade: Shader? = null; private var tall = 0
    /** Something of the list rests right under it, and both are one. */
    var plain = false; set(v) { if (field != v) { field = v; invalidate() } }
    init { setWillNotDraw(false) }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); glass.set(0f, 0f, width.toFloat(), height.toFloat()) }
    /** [v]: how much the list has gone under it. */
    fun show(v: Float) { val a = v.coerceIn(0f, 1f); if (a == clear) return; clear = a; invalidate(); (parent as? View)?.invalidate() }
    override fun onDraw(c: Canvas) { if (clear <= 0f) return; val l = context.look; val thin = !plain && c.isHardwareAccelerated && !Glass.saves(context); if (thin) { if (fade == null || tall != height) { tall = height; fade = android.graphics.LinearGradient(0f, 0f, 0f, height.toFloat(), l.ground.at(.97f), l.ground.at(.72f), Shader.TileMode.CLAMP) }; p.shader = fade; p.alpha = (255 * clear).toInt() } else { p.shader = null; p.color = l.ground.at(clear) }; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p); p.shader = null; if (plain) return; p.color = l.hair.at(.8f * clear); c.drawRect(0f, height - maxOf(1f, px(.7f)), width.toFloat(), height.toFloat(), p) }
}

/**
 * The parts of the app, floating at the foot of its first page beside the button that begins something. The mark flows from
 * one part to the next: its front runs ahead, its end comes after. A finger can also slide along it. While the reader
 * goes down a list the whole draws in, so that more of the list is seen.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Dock(context: Context, items: List<Pair<Int, CharSequence>>, at: Int, private val plus: View, private val pick: (Int) -> Unit) : ViewGroup(context), Pane {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val k = resources.configuration.fontScale.coerceIn(.9f, 1.3f)
    override val glass = RectF(); override val round get() = px(26)
    private val spots = items.map { (icon, s) -> Spot(icon, s).also { addView(it) } }
    private var place = at.toFloat(); private var chosen = -1; private val mark = RectF()
    /** 1 while the bar is drawn in. */
    private val small = Spring(0f, 380f, .9f) { arrange() }.apply { fine = .003f }
    /** How much of the button is there, 0 to 1. */
    var with = 1f; set(v) { if (field != v) { field = v; arrange() } }

    init {
        clipChildren = false; clipToPadding = false; setWillNotDraw(false); addView(plus); choose(at); elevation = px(9); outlineAmbientShadowColor = 0x50141416; outlineSpotShadowColor = 0x50141416
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(glass.left.toInt(), glass.top.toInt(), glass.right.toInt(), glass.bottom.toInt(), round) }
    }

    /** One part: its picture, and its name once it is the one that is shown. */
    private inner class Spot(icon: Int, private val name: CharSequence) : View(context) {
        private val pic: Drawable = context.getDrawable(icon)!!.mutate(); private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letters.of(context, 650); textSize = px(15f * k) }; private val long = t.measureText(name, 0, name.length); private val aside get() = if (n > 0) px(9) else 0f; val says get() = long + aside
        /** How much it is the chosen one, and a hop when it becomes it. */
        var near = 0f; val hop = Spring(0f, 520f, .42f) { invalidate() }.apply { fine = .004f }; var n = 0
        init { contentDescription = name; tap("Tab") { pick(spots.indexOf(this)) } }
        override fun onDraw(c: Canvas) {
            val y = height / 2f; val s = px(24) * (1 + hop.at * .16f); val open = near * (1 - small.at.coerceIn(0f, 1f)); val x = width / 2f + (px(17 + 12) - width / 2f) * open; val ink = mix(look.soft, look.ground, near)
            pic.setTint(ink); val h = s / 2; c.save(); c.translate(x, y); c.rotate(hop.at * -7f); pic.setBounds(-h.toInt(), -h.toInt(), h.toInt(), h.toInt()); pic.draw(c); c.restore()
            if (open > .35f) { t.color = ink.at(((open - .35f) / .65f).coerceIn(0f, 1f)); t.textAlign = Paint.Align.LEFT; c.drawText(name, 0, name.length, px(17 + 24 + 8) + aside + px(6) * (1 - open), y - (t.descent() + t.ascent()) / 2, t) }
            if (n > 0) { val f = "${minOf(n, 99)}"; t.textAlign = Paint.Align.CENTER; val was = t.textSize; t.textSize = px(11); val w = maxOf(px(8.5f), t.measureText(f) / 2 + px(4.8f)); val bx = x + px(12); val by = y - px(11); p.color = Look.GOLD; c.drawRoundRect(bx - w, by - px(8.5f), bx + w, by + px(8.5f), px(8.5f), px(8.5f), p); t.color = Look.INK; c.drawText(f, bx, by - (t.descent() + t.ascent()) / 2, t); t.textSize = was }
        }
    }

    private fun choose(i: Int) { if (i == chosen) return; val first = chosen < 0; chosen = i; spots.forEachIndexed { j, s -> s.isSelected = j == i }; if (!first && isShown) spots[i].hop.go(0f, 9f) }
    fun count(i: Int, n: Int) { val s = spots[i]; if (s.n == n) return; s.n = n; arrange(); s.contentDescription = "${s.contentDescription}".substringBefore(',') + if (n > 0) ", $n" else ""; s.invalidate() }
    /** Where the page is on its way from one part to the next. */
    fun lean(to: Float) { place = to; choose(to.roundToInt().coerceIn(0, spots.size - 1)); arrange() }
    /** The list goes down: the bar draws in. It comes back as soon as the list goes up. */
    fun shy(on: Boolean) { val to = if (on) 1f else 0f; if (aim != to) { aim = to; if (isShown) small.go(to) else small.jump(to) } }
    private var aim = 0f

    override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.makeMeasureSpec(dp(60), MeasureSpec.EXACTLY); plus.measure(s, s); setMeasuredDimension(MeasureSpec.getSize(w), dp(60)) }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = arrange()
    private fun ease(x: Float): Float { val v = x.coerceIn(0f, 1f); return v * v * (3 - 2 * v) }

    /** Puts everything where it belongs just now. Nothing is measured, so this may happen for every picture of a movement. */
    private fun arrange() {
        if (width == 0) return; val s = small.at.coerceIn(0f, 1.05f); val tall = px(60) - px(8) * s; val gap = px(10); val y = (height - tall) / 2; val rest = px(56) - px(6) * s
        val wide = FloatArray(spots.size) { i -> val near = ease(1 - abs(place - i)); spots[i].near = near; rest + near * (px(17 + 24 + 8 + 18) + spots[i].says - px(56)) * (1 - s).coerceAtLeast(0f) }
        val whole = wide.sum() + px(12); val b = px(60) - px(8) * s; val all = whole + (gap + b) * with; var x = (width - all) / 2
        glass.set(x, y, x + whole, y + tall); x += px(6); spots.forEachIndexed { i, v -> v.layout(x.roundToInt(), y.toInt(), (x + wide[i]).roundToInt(), (y + tall).toInt()); v.invalidate(); x += wide[i] }
        // The front of the mark is ahead of its end, most of all half way.
        val i = place.toInt().coerceIn(0, spots.size - 1); val j = (i + 1).coerceAtMost(spots.size - 1); val t = (place - i).coerceIn(0f, 1f); val inn = px(6); val a = spots[i]; val z = spots[j]; val front = ease(t * 1.45f); val end = ease((t - .31f) * 1.45f); val squeeze = px(3.5f) * (1 - abs(t * 2 - 1))
        mark.set(a.left + (z.left - a.left) * end, y + inn + squeeze, a.right + (z.right - a.right) * front, y + tall - inn - squeeze)
        val half = plus.measuredWidth / 2f; val cx = glass.right + gap + b / 2; plus.layout((cx - half).roundToInt(), (height / 2f - half).roundToInt(), (cx + half).roundToInt(), (height / 2f + half).roundToInt()); val f = with * b / px(60); if (plus.tag != "gone") { plus.scaleX = f; plus.scaleY = f }; plus.visibility = if (with > .02f) VISIBLE else INVISIBLE
        invalidateOutline(); invalidate(); (parent as? View)?.invalidate()
    }
    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL; p.color = Glass.tint(c, this); c.drawRoundRect(glass, round, round, p); p.style = Paint.Style.STROKE; val w = maxOf(1f, px(.8f)); p.strokeWidth = w; p.color = if (look.dark) WHITE.at(.09f) else Look.INK.at(.07f); c.drawRoundRect(glass.left + w / 2, glass.top + w / 2, glass.right - w / 2, glass.bottom - w / 2, round, round, p)
        p.style = Paint.Style.FILL; p.color = look.ink; c.drawRoundRect(mark, px(20), px(20), p)
    }

    // A finger that slides along it

    private val slop = ViewConfiguration.get(context).scaledTouchSlop; private var down = 0f; private var slides = false
    private fun under(x: Float) = spots.indices.minByOrNull { val s = spots[it]; if (x < s.left) s.left - x else if (x > s.right) x - s.right else 0f } ?: 0
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean { when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { down = e.x; slides = false }; MotionEvent.ACTION_MOVE -> if (!slides && abs(e.x - down) > slop && down < glass.right) { slides = true; parent?.requestDisallowInterceptTouchEvent(true) } }; return slides }
    override fun onTouchEvent(e: MotionEvent): Boolean { if (!slides) return glass.contains(e.x, e.y); when (e.actionMasked) { MotionEvent.ACTION_MOVE -> { val i = under(e.x); if (i != chosen) pick(i) }; MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> slides = false }; return true }
}

/** A row of things that floats over the foot of a page, like the player of a call. */
class Raft(context: Context) : android.widget.LinearLayout(context), Pane {
    override val glass = RectF(); override val round get() = px(30); private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val look = context.look
    init { gravity = android.view.Gravity.CENTER_VERTICAL; setWillNotDraw(false); isClickable = true; elevation = px(9); outlineAmbientShadowColor = 0x50141416; outlineSpotShadowColor = 0x50141416; outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, round) } }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); glass.set(0f, 0f, width.toFloat(), height.toFloat()); (parent as? View)?.invalidate() }
    override fun setTranslationY(y: Float) { super.setTranslationY(y); (parent as? View)?.invalidate() }
    override fun onDraw(c: Canvas) { p.style = Paint.Style.FILL; p.color = Glass.tint(c, this); c.drawRoundRect(glass, round, round, p); p.style = Paint.Style.STROKE; val w = maxOf(1f, px(.8f)); p.strokeWidth = w; p.color = if (look.dark) WHITE.at(.09f) else Look.INK.at(.07f); c.drawRoundRect(w / 2, w / 2, width - w / 2, height - w / 2, round, round, p) }
}
