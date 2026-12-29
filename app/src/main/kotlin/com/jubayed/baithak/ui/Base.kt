package com.jubayed.baithak.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.app
import kotlin.math.roundToInt

/* The small things every page is put together from. No library is behind them, which is most of why the app opens at once. */

const val FILL = ViewGroup.LayoutParams.MATCH_PARENT; const val FIT = ViewGroup.LayoutParams.WRAP_CONTENT
fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()
fun View.dp(v: Number): Int = context.dp(v)
fun Context.px(v: Number): Float = v.toFloat() * resources.displayMetrics.density
fun View.px(v: Number): Float = context.px(v)

fun Context.column(l: Int = 0, t: Int = l, r: Int = l, b: Int = t, make: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; pad(l, t, r, b); make() }
fun Context.line(l: Int = 0, t: Int = 0, r: Int = l, b: Int = t, make: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; pad(l, t, r, b); make() }
fun Context.box(make: FrameLayout.() -> Unit = {}) = FrameLayout(this).apply(make)
fun <V : View> V.pad(l: Int, t: Int, r: Int = l, b: Int = t): V = apply { setPaddingRelative(dp(l), dp(t), dp(r), dp(b)) }

/** Adds [v] with its size and the room around it, all in dp. */
fun <V : View> LinearLayout.put(v: V, w: Int = FIT, h: Int = FIT, share: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0, at: Int = -1): V {
    addView(v, LinearLayout.LayoutParams(size(w), size(h), share).apply { marginStart = dp(l); topMargin = dp(t); marginEnd = dp(r); bottomMargin = dp(b); if (at != -1) gravity = at }); return v
}
fun <V : View> FrameLayout.lay(v: V, w: Int = FILL, h: Int = FILL, at: Int = Gravity.TOP or Gravity.START, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): V {
    addView(v, FrameLayout.LayoutParams(size(w), size(h), at).apply { marginStart = dp(l); topMargin = dp(t); marginEnd = dp(r); bottomMargin = dp(b) }); return v
}
private fun View.size(v: Int) = if (v == FILL || v == FIT) v else dp(v)

fun Context.words(s: CharSequence = "", t: Type = Type.BODY, color: Int = look.ink, lines: Int = 0) = TextView(this).apply { type(t); setTextColor(color); text = s; if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END } }
fun <V : TextView> V.heading(): V = apply { isAccessibilityHeading = true }

/** Shows or hides without taking the view apart. */
var View.here: Boolean get() = visibility == View.VISIBLE; set(v) { val to = if (v) View.VISIBLE else View.GONE; if (visibility != to) visibility = to }
/** Sets the words only when they are others: a view that is told the same again does not measure itself anew. */
fun TextView.say(s: CharSequence) { if (s is android.text.Spanned || !TextUtils.equals(text, s)) text = s }

fun round(color: Int, radius: Float, edge: Int = 0, width: Int = 0) = GradientDrawable().apply { setColor(color); cornerRadius = radius; if (width > 0) setStroke(width, edge) }

/**
 * What a finger feels: the surface darkens where it is touched and gives way a little. [ground] is what is drawn
 * underneath, [give] how far it gives.
 */
fun <V : View> V.press(ground: Drawable? = null, radius: Number = 0, tint: Int = context.look.ink, give: Float = 0f): V = apply {
    background = RippleDrawable(ColorStateList.valueOf(tint.at(.1f)), ground, round(Color.WHITE, px(radius)))
    stateListAnimator = if (give == 0f) null else StateListAnimator().apply {
        fun to(s: Float, ms: Long) = ObjectAnimator.ofPropertyValuesHolder(this@press, PropertyValuesHolder.ofFloat(View.SCALE_X, s), PropertyValuesHolder.ofFloat(View.SCALE_Y, s)).setDuration(ms).apply { interpolator = Ease.OUT }
        addState(intArrayOf(android.R.attr.state_pressed, android.R.attr.state_enabled), to(1 - give, 90)); addState(intArrayOf(), to(1f, 220))
    }
}
/** The same for something that a picture fills: the finger's light lies over it. */
fun <V : View> V.pressOver(radius: Number, give: Float = .015f, tint: Int = Color.WHITE): V = apply { val b = background; press(null, radius, tint, give); foreground = background; background = b }
fun <V : View> V.tap(role: String? = null, does: (V) -> Unit): V = apply { isClickable = true; isFocusable = true; isSoundEffectsEnabled = false; setOnClickListener { does(this) }; if (role != null) accessibilityDelegate = Role(role) }
fun <V : View> V.hold(does: (V) -> Unit): V = apply { isLongClickable = true; isHapticFeedbackEnabled = false; setOnLongClickListener { felt(HapticFeedbackConstants.LONG_PRESS); does(this); true } }
/** Takes a view out of reach again, when it is used for something that cannot be tapped. */
fun View.untap() { setOnClickListener(null); setOnLongClickListener(null); isClickable = false; isLongClickable = false; isFocusable = false }

/** Tells a screen reader what a drawn thing is. */
class Role(private val name: String, private val more: (AccessibilityNodeInfo) -> Unit = {}) : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(v: View, i: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, i); i.className = "android.widget.$name"; more(i) }
}
/** A small shake under the finger. Never during a call: on a table, or through the phone's own microphone, the others would hear it. */
@Suppress("DEPRECATION") private fun View.felt(what: Int) { if (!context.app.talking) performHapticFeedback(what, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING) }
fun View.tick() = felt(HapticFeedbackConstants.CLOCK_TICK)
fun View.thud() = felt(HapticFeedbackConstants.CONFIRM)

fun Context.picture(id: Int, color: Int = look.ink, size: Int = 24) = ImageView(this).apply { setImageResource(id); imageTintList = ColorStateList.valueOf(color); scaleType = ImageView.ScaleType.FIT_CENTER; minimumWidth = dp(size); minimumHeight = dp(size); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
var ImageView.ink: Int get() = imageTintList?.defaultColor ?: 0; set(v) { if (imageTintList?.defaultColor != v) imageTintList = ColorStateList.valueOf(v) }

/** A round picture to tap, 48 wide as fingers need, whatever the picture's own size. */
fun Context.icon(id: Int, says: Int, color: Int = look.ink, does: (ImageView) -> Unit) = ImageView(this).apply {
    setImageResource(id); imageTintList = ColorStateList.valueOf(color); scaleType = ImageView.ScaleType.CENTER; contentDescription = context.getString(says); minimumWidth = dp(48); minimumHeight = dp(48); press(null, 24, give = .08f); tap("Button", does)
}

enum class Kind { FULL, SOFT, BARE, BAD }
fun Context.button(s: CharSequence, kind: Kind = Kind.FULL, icon: Int = 0, does: (TextView) -> Unit): TextView {
    val c = look; val on = when (kind) { Kind.FULL -> c.ground; Kind.BAD -> c.bad; else -> c.ink }
    return words(s, Type.STRONG, on).apply {
        gravity = Gravity.CENTER; minHeight = dp(if (kind == Kind.BARE) 44 else 52); pad(if (kind == Kind.BARE) 14 else 22, 10)
        press(when (kind) { Kind.FULL -> round(c.ink, px(ROUND)); Kind.SOFT -> round(c.sunk, px(ROUND)); Kind.BAD -> round(c.bad.at(.12f), px(ROUND)); Kind.BARE -> null }, ROUND, on, give = .03f)
        if (icon != 0) mark(icon, on); tap("Button", does)
    }
}
/** Puts a small picture in front of the words. */
fun <V : TextView> V.mark(icon: Int, color: Int = currentTextColor, size: Int = 20, gap: Int = 8): V = apply { val d = context.getDrawable(icon)!!.mutate(); d.setTint(color); d.setBounds(0, 0, dp(size), dp(size)); setCompoundDrawablesRelative(d, null, null, null); compoundDrawablePadding = dp(gap) }
fun View.can(on: Boolean) { isEnabled = on; alpha = if (on) 1f else .45f }
