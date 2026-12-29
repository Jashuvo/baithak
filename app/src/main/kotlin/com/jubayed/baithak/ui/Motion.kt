package com.jubayed.baithak.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.Choreographer
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.abs

/** How things speed up and come to rest. */
object Ease {
    /** For what arrives or changes place: off at once, then a long, soft landing. */
    val OUT: TimeInterpolator = PathInterpolator(.05f, .7f, .1f, 1f)
    /** For what leaves. */
    val IN: TimeInterpolator = PathInterpolator(.4f, 0f, .9f, .6f)
    /** For what turns from one thing into another in place. */
    val BOTH: TimeInterpolator = PathInterpolator(.3f, 0f, .1f, 1f)
    /** Someone who has switched animations off in Android's settings gets the end of each at once. */
    val on get() = ValueAnimator.areAnimatorsEnabled()
}

/** Runs [step] from 0 to 1, and [end] once, whether it got there or was stopped. */
fun play(ms: Long, ease: TimeInterpolator = Ease.OUT, wait: Long = 0, end: () -> Unit = {}, step: (Float) -> Unit): Animator? {
    if (!Ease.on) { step(1f); end(); return null }
    return ValueAnimator.ofFloat(0f, 1f).apply { duration = ms; startDelay = wait; interpolator = ease; addUpdateListener { step(it.animatedValue as Float) }; addListener(object : AnimatorListenerAdapter() { private var over = false; override fun onAnimationEnd(a: Animator) { if (!over) { over = true; end() } } }); start() }
}

/**
 * A value on a spring. It can be sent somewhere else at any moment and keeps its speed, so a page that is caught in
 * the middle of its way follows the finger without a jump.
 */
class Spring(start: Float, private val stiff: Float = 520f, private val damp: Float = 1f, private val told: (Float) -> Unit) : Choreographer.FrameCallback {
    var at = start; private set
    var speed = 0f; private set
    private var to = start; private var last = 0L; private var running = false; private var rest: (() -> Unit)? = null
    /** How close is close enough: a page counts in pixels, an opacity in hundredths. */
    var fine = .5f

    fun jump(v: Float) { stop(); at = v; to = v; speed = 0f; told(v) }
    fun stop() { if (running) { running = false; Choreographer.getInstance().removeFrameCallback(this) }; rest = null }
    fun go(target: Float, from: Float = speed, then: (() -> Unit)? = null) {
        rest = null; to = target; speed = from
        if (!Ease.on) { jump(target); then?.invoke(); return }
        rest = then; if (!running) { running = true; last = 0; Choreographer.getInstance().postFrameCallback(this) }
    }
    override fun doFrame(now: Long) {
        if (!running) return
        var left = if (last == 0L) .008f else ((now - last) / 1e9f).coerceIn(0f, .064f); last = now; val c = 2 * damp * kotlin.math.sqrt(stiff)
        // Small steps keep a stiff spring steady when a frame was late.
        while (left > 0) { val d = minOf(left, .004f); speed += (stiff * (to - at) - c * speed) * d; at += speed * d; left -= d }
        if (abs(to - at) < fine && abs(speed) < fine * 12) { at = to; speed = 0f; running = false; told(at); rest.also { rest = null }?.invoke() } else { told(at); Choreographer.getInstance().postFrameCallback(this) }
    }
}

/** Lets [this] come in: up a little and into view. */
fun View.arrive(wait: Long = 0, rise: Float = 14f) { if (!Ease.on) return; alpha = 0f; translationY = px(rise); animate().alpha(1f).translationY(0f).setStartDelay(wait).setDuration(420).setInterpolator(Ease.OUT) }
