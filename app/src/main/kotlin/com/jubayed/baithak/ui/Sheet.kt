package com.jubayed.baithak.ui

import android.annotation.SuppressLint
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.jubayed.baithak.R
import kotlin.math.abs

/**
 * What comes up from the bottom to ask, to offer or to be typed into. It takes the place of every menu and dialog, so
 * all of them look and move the same on every maker's phone, stand where the thumb is, and go away with one swipe.
 */
@SuppressLint("ViewConstructor")
class Sheet private constructor(private val stage: Stage) : FrameLayout(stage.context) {
    private val c = context.look
    val body: LinearLayout = context.column(0, 0, 0, 12)
    private val scroll = object : ScrollView(context) {
        /** The most a sheet may take, so that the page behind it stays in sight. */
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(h), MeasureSpec.AT_MOST))
    }.apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; isFillViewport = false; addView(body) }
    private val panel = context.column(0, 0, 0, 0) {
        background = GradientDrawable().apply { setColor(c.raised); val r = px(BLOCK); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }; isClickable = true
        put(View(context).apply { background = round(c.faint, px(2)) }, 36, 4, t = 10, b = 6, at = Gravity.CENTER_HORIZONTAL); put(scroll, FILL, FIT, 1f)
    }
    private val shade = View(context).apply { setBackgroundColor(c.shade); alpha = 0f; tap { close() }; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val y = Spring(1f, 460f, 1f) { draw(it) }.apply { fine = .001f }
    private var closing = false; private var after: (() -> Unit)? = null; private var edges = Edges()
    /** Told when the sheet goes away without anything having been chosen. */
    var dropped: (() -> Unit)? = null

    init { addView(shade, LayoutParams(FILL, FILL)); addView(panel, LayoutParams(FILL, FIT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)); panel.visibility = INVISIBLE }
    private fun draw(v: Float) { panel.translationY = panel.height * v.coerceAtLeast(-.02f); shade.alpha = (1 - v).coerceIn(0f, 1f) }
    internal fun edges(e: Edges) { edges = e; panel.setPadding(e.left, 0, e.right, e.low); (panel.layoutParams as LayoutParams).apply { topMargin = e.top + dp(24); if (stage.width > dp(640)) width = dp(600) }; panel.requestLayout() }
    internal fun come() { stage.keysAway(); stage.raise(this); post { panel.visibility = VISIBLE; y.jump(1f); y.go(0f) }; panel.announceForAccessibility((body.getChildAt(0) as? TextView)?.text ?: "") }
    /** Goes away, and then does [then]. */
    fun close(then: (() -> Unit)? = null) { if (closing) return; closing = true; after = then; if (then == null) dropped?.invoke(); stage.keysAway(); y.go(1f, y.speed) { stage.lower(this); after?.invoke() } }
    internal fun peek(share: Float) { if (closing) return; if (share == 0f) y.go(0f) else y.jump(share * .25f) }

    // Pulled down

    private val slop = ViewConfiguration.get(context).scaledTouchSlop; private var downX = 0f; private var downY = 0f; private var last = 0f; private var drags = false; private var speed: VelocityTracker? = null
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; last = e.y; drags = false; speed?.recycle(); speed = VelocityTracker.obtain().apply { addMovement(e) } }
            MotionEvent.ACTION_MOVE -> { speed?.addMovement(e); val d = e.y - downY; if (!drags && d > slop && d > abs(e.x - downX) && !scroll.canScrollVertically(-1) && downY > height - panel.height) { drags = true; last = e.y } }
        }
        return drags
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!drags) return false; speed?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> { val h = panel.height.coerceAtLeast(1); y.jump((y.at + (e.y - last) / h).coerceAtLeast(0f)); last = e.y }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { speed?.computeCurrentVelocity(1000); val v = (speed?.yVelocity ?: 0f) / panel.height.coerceAtLeast(1); drags = false; if (e.actionMasked == MotionEvent.ACTION_UP && (v > 1.6f || y.at > .4f && v > -.5f)) { y.go(y.at, v); close() } else y.go(0f, v) }
        }
        return true
    }

    // What stands in it

    fun title(s: CharSequence) = body.put(context.words(s, Type.HEAD).heading(), FILL, l = 24, r = 24, t = 8, b = 6)
    fun text(s: CharSequence, color: Int = c.soft) = body.put(context.words(s, Type.BODY, color), FILL, l = 24, r = 24, b = 10)
    /** One thing to do. The sheet goes first, and then it is done. */
    fun row(icon: Int, s: CharSequence, under: CharSequence? = null, bad: Boolean = false, stays: Boolean = false, on: Boolean? = null, does: () -> Unit): View = body.put(context.line(24, 8, 20, 8) {
        minimumHeight = dp(56); press(); val tone = if (bad) c.bad else c.ink
        if (icon != 0) put(context.picture(icon, if (bad) c.bad else c.soft), 24, 24, r = 18)
        put(context.column { put(context.words(s, Type.BODY, tone), FILL); if (under != null) put(context.words(under, Type.SMALL, c.soft), FILL, t = 1) }, 0, FIT, 1f)
        if (on != null) put(context.picture(R.drawable.ic_check, c.ink).apply { visibility = if (on) VISIBLE else INVISIBLE }, 24, 24, l = 12)
        tap("Button") { if (stays) does() else close(does) }; if (on != null) isSelected = on
    }, FILL)
    fun gap(h: Int = 8) = body.put(View(context), FILL, h)
    /** The buttons at the foot, side by side: what is asked for is on the right. */
    fun feet(yes: CharSequence, no: CharSequence? = context.getString(R.string.cancel), bad: Boolean = false, does: () -> Boolean) = body.put(context.line { if (no != null) put(context.button(no, Kind.SOFT) { close() }, 0, FIT, 1f, r = 10); put(context.button(yes, if (bad) Kind.BAD else Kind.FULL) { if (does()) Unit }, 0, FIT, 1f) }, FILL, l = 20, r = 20, t = 14, b = 8)

    fun field(hint: CharSequence, text: CharSequence = "", many: Boolean = false, done: ((String) -> Unit)? = null): EditText = body.put(context.field(hint, text, many), FILL, l = 20, r = 20, t = 6, b = 4).apply {
        if (!many && done != null) { imeOptions = EditorInfo.IME_ACTION_DONE; setOnEditorActionListener { _, _, _ -> done(this.text.toString().trim()); true } }
    }

    companion object {
        fun show(stage: Stage, make: Sheet.() -> Unit): Sheet = Sheet(stage).apply { make(); come() }
        /** Asks before something that cannot be taken back. */
        fun ask(stage: Stage, title: CharSequence, text: CharSequence, yes: CharSequence, no: CharSequence = stage.context.getString(R.string.cancel), bad: Boolean = true, does: () -> Unit) = show(stage) { title(title); text(text); feet(yes, no, bad) { close(does); true } }
        /** One thing to type. */
        fun type(stage: Stage, title: CharSequence, text: CharSequence = "", hint: CharSequence = "", many: Boolean = false, why: CharSequence? = null, done: (String) -> Unit) = show(stage) {
            title(title); if (why != null) text(why); fun take(s: String) = close { done(s) }
            val f = field(hint, text, many) { take(it) }; f.setSelection(f.text.length); feet(context.getString(R.string.save)) { take(f.text.toString().trim()); true }; postDelayed({ stage.keysFor(f) }, 220)
        }
    }
}

/** A place to type in. */
fun android.content.Context.field(hint: CharSequence, text: CharSequence = "", many: Boolean = false) = EditText(this).apply {
    this.hint = hint; setText(text); type(Type.BODY); setTextColor(look.ink); setHintTextColor(look.soft); background = round(look.low, px(ROUND)); pad(18, 14); minHeight = dp(54); highlightColor = look.ink.at(.18f)
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or if (many) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0; if (many) { gravity = Gravity.TOP or Gravity.START; minLines = 2; maxLines = 9 } else isSingleLine = true
    typeface = Letters.of(context, Type.BODY.weight)
}
fun EditText.typed(does: (String) -> Unit) = addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit; override fun afterTextChanged(e: Editable?) = does(e?.toString() ?: "") })
