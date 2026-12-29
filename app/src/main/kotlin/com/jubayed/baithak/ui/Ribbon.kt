package com.jubayed.baithak.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.jubayed.baithak.R
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.Live
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A whole call from its first minute to its last: the others above, the owner below, a piece for every stretch that
 * someone talks, in their colour. It is the picture of who spoke when, and a finger on it goes to any moment.
 */
class Ribbon(context: Context, private val tall: Int = 38) : View(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lanes: ByteArray? = null; private var length = 0L; private var flat = false; private var marks: List<Long> = emptyList(); private var hues = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7)
    /** From, to and whose, in dots, one after the other. */
    private var from = FloatArray(0); private var to = FloatArray(0); private var whose = IntArray(0); private var n = 0; private var single = false
    var at = 0L; set(v) { if (field != v) { val a = x(field).toInt(); field = v; if (x(v).toInt() != a) invalidate() } }
    /** Only this person's part keeps its colour. */
    var only = -1; set(v) { if (field != v) { field = v; invalidate() } }
    var held = false; private set
    /** Told where the finger is, as a share of the whole, and whether it has let go. */
    var seek: ((Float, Boolean) -> Unit)? = null
    init { accessibilityDelegate = Role("SeekBar"); contentDescription = context.getString(R.string.play_where); isFocusable = true }

    fun show(l: ByteArray?, ms: Long, flat: Boolean, marks: List<Long>, hues: IntArray = this.hues) {
        if (l.contentEquals(lanes) && ms == length && flat == this.flat && marks == this.marks && hues.contentEquals(this.hues)) return
        this.hues = hues; lanes = l; length = ms; this.flat = flat; this.marks = marks; cut(); invalidate()
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), dp(tall))
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = cut()
    private fun x(ms: Long) = px(2) + (width - px(4)) * (if (length > 0) (ms.toFloat() / length).coerceIn(0f, 1f) else 0f)

    /** The stretches, joined where one goes on after a breath, and none so short that it cannot be seen. */
    private fun cut() {
        n = 0; val l = lanes ?: return; val s = Bench.SLICES; if (width == 0 || l.size < 2 * s) return; val named = l.size > 2 * s; single = flat || (0 until s).none { l[it] != 0.toByte() }
        from = FloatArray(s * 2); to = FloatArray(s * 2); whose = IntArray(s * 2); val step = width / s.toFloat(); val gap = px(2)
        for (side in 0..1) { var who = -1; var a = 0; var last = -9
            fun end() { if (who >= 0) { from[n] = a * step; to[n] = max((last + 1) * step - gap, from[n] + px(4)); whose[n] = who; n++ } }
            for (k in 0 until s) { val v = l[side * s + k].toInt() and 255; val w = if (v < 14) -1 else if (side == 0) 0 else if (named) l[2 * s + k].toInt().coerceAtLeast(1) else 1
                if (w < 0) { if (who >= 0 && k - last > 2) { end(); who = -1 } } else { if (w != who) { end(); who = w; a = k }; last = k } }
            end()
        }
    }
    override fun onDraw(c: Canvas) {
        val up = if (marks.isEmpty()) 0f else px(7); val h = (height - up - px(3)) / 2; val x = x(at)
        fun all(strong: Float) { for (i in 0 until n) { val who = whose[i]; val y = up + if (single) (h + px(3)) / 2 else if (who == 0) h + px(3) else 0f; val tone = if (flat) look.soft else look.dye(if (who == 0) 0 else hues.getOrElse(who) { who }); p.color = tone.at(if (only >= 0 && who != only) strong * .28f else strong); val r = min(h / 2, px(4)); c.drawRoundRect(from[i], y, to[i], y + h, r, r, p) } }
        if (n == 0) { p.color = look.sunk; c.drawRoundRect(0f, height / 2f - px(3), width.toFloat(), height / 2f + px(3), px(3), px(3), p) } else { all(if (look.dark) .36f else .42f); if (at > 0) { c.save(); c.clipRect(0f, 0f, x, height.toFloat()); all(1f); c.restore() } }
        p.color = look.ink; if (length > 0) for (m in marks) c.drawCircle(x(m).coerceIn(px(3), width - px(3)), px(3), px(2.6f), p)
        val w = px(if (held) 2.3f else 1.6f); p.color = look.ground; c.drawRoundRect(x - w - px(2), 0f, x + w + px(2), height.toFloat(), px(4), px(4), p); p.color = look.ink; c.drawRoundRect(x - w, 0f, x + w, height.toFloat(), w, w, p)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val go = seek ?: return false; val v = ((e.x - px(2)) / (width - px(4))).coerceIn(0f, 1f)
        when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { held = true; parent?.requestDisallowInterceptTouchEvent(true); tick(); go(v, false) }; MotionEvent.ACTION_MOVE -> go(v, false); MotionEvent.ACTION_UP -> { held = false; go(v, true) }; MotionEvent.ACTION_CANCEL -> held = false }; invalidate(); return true
    }
    override fun performAccessibilityAction(a: Int, b: android.os.Bundle?): Boolean { val d = when (a) { AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 15_000; AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -15_000; else -> return super.performAccessibilityAction(a, b) }; if (length > 0) seek?.invoke(((at + d).toFloat() / length).coerceIn(0f, 1f), true); return true }
    override fun onInitializeAccessibilityNodeInfo(i: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(i); i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD) }
}

/**
 * How loud one side of a running call has been in the last few seconds. It is drawn again only when something new was
 * heard, ten times a second at most, and not at all while nobody talks: this page may stay open for an hour.
 */
class Meter(context: Context, private val mine: Boolean, private val tall: Int = 40) : View(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var seen = -1L; private var quiet = false
    var tone = 0; set(v) { if (field != v) { field = v; invalidate() } }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    /** To be called now and then; it knows by itself whether there is anything to draw. */
    fun look() { val b = Live.beat; if (b == seen) return; seen = b; val v = if (mine) Live.mine else Live.theirs; val now = (0 until min(v.size, count)).all { at(v, b - 1 - it) < .02f }; if (now && quiet) return; quiet = now; invalidate() }
    private val count get() = (width / px(8.2f)).toInt().coerceIn(1, Live.mine.size)
    private fun at(v: FloatArray, b: Long) = if (b < 0) 0f else v[(b % v.size).toInt()]
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), dp(tall))
    override fun onDraw(c: Canvas) { val v = if (mine) Live.mine else Live.theirs; val n = count; val step = width / n.toFloat(); val wide = px(4.4f); val y = height / 2f; val beat = Live.beat
        for (i in 0 until n) { val k = at(v, beat - n + i); val h = max(wide, height * sqrt(k.coerceIn(0f, 1f))) / 2; p.color = if (k < .02f) tone.at(.5f) else tone; val x = step * i + (step - wide) / 2; c.drawRoundRect(x, y - h, x + wide, y + h, wide / 2, wide / 2, p) } }
}

/** A fixed unevenness, for examples. */
fun wobble(i: Int): Float { var x = i * 374761393 + 668265263; x = (x xor (x ushr 13)) * 1274126177; return ((x xor (x ushr 16)) and 0xffff) / 65535f }
