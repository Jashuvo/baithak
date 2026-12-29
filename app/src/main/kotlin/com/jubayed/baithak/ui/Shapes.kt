package com.jubayed.baithak.ui

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import com.jubayed.baithak.R
import com.jubayed.baithak.core.wire.Callers
import com.jubayed.baithak.data.Apps
import com.jubayed.baithak.data.Call

/**
 * Whose colour is whose. Someone with a name has the same colour in every call, on every page; the owner's is always
 * gold. A new name takes the colour that fewest others have, so that the people one talks to most look different, and
 * two people of one call never share one as long as there are enough of them.
 */
object Hue {
    private const val N = 7
    /** Names and their colours, as they are kept. */
    private val given = java.util.concurrent.ConcurrentHashMap<String, Int>(); private var keep: android.content.SharedPreferences? = null
    fun open(c: Context) { val p = c.getSharedPreferences("hues", Context.MODE_PRIVATE); given.clear(); p.all.forEach { (k, v) -> if (v is Int) given[k] = v }; keep = p }
    fun of(name: String?, id: Long = 0): Int {
        val n = name?.trim()?.lowercase()?.substringBefore(' '); val h = if (n.isNullOrEmpty()) (id * 2_654_435_761L).toInt() ushr 3 else n.fold(17) { a, c -> a * 31 + c.code }; val own = 1 + (h xor (h ushr 11)).mod(N); if (n.isNullOrEmpty()) return own
        return given[n] ?: synchronized(this) { given[n] ?: run { val much = IntArray(N + 1); for (g in given.values) much[g]++; val least = (1..N).minOf { much[it] }; val take = (0 until N).map { (own - 1 + it) % N + 1 }.first { much[it] == least }; given[n] = take; keep?.edit()?.putInt(n, take)?.apply(); take } }
    }
    /** The colour of each voice of [c], the owner first. */
    fun all(c: Call): IntArray {
        val n = maxOf(1, c.voices); val out = IntArray(n + 1); val used = HashSet<Int>()
        fun take(v: Int, want: Int) { var h = want; if (used.size < N) while (h in used) h = h % N + 1; used += h; out[v] = h }
        val named = (1..n).filter { c.people[it] != null || n == 1 && c.name != null }; for (v in named) take(v, of(c.people[v] ?: c.name)); for (v in 1..n) if (v !in named) take(v, of(null, c.id * 5 + v)); return out
    }
    /** The colour of the call itself, in lists and on its own page. */
    fun of(c: Call): Int = of(c.name, c.id)
}

/** Between a square and a circle, as the icons of apps are: no side is quite straight, and no corner shows. */
object Squircle {
    private const val K = .8f
    fun into(p: Path, l: Float, t: Float, s: Float) { val h = s / 2; val x = l + h; val y = t + h; val k = h * K; p.rewind(); p.moveTo(x, t); p.cubicTo(x + k, t, x + h, y - k, x + h, y); p.cubicTo(x + h, y + k, x + k, y + h, x, y + h); p.cubicTo(x - k, y + h, l, y + k, l, y); p.cubicTo(l, y - k, x - k, t, x, t); p.close() }
}

/** Draws the icon of an app, or its first letter where the phone no longer has the app. */
class Stamp(private val context: Context) {
    private var app: String? = null; private var letter = ""; private var tone = 0; private var fit: BitmapShader? = null; private val m = Matrix(); private var wide = 1
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val shape = Path(); private val t by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Letters.of(context, 700); color = Look.INK } }; private var glyph: android.graphics.drawable.Drawable? = null
    val here get() = app != null
    companion object { /** Stand for calls that no app brought: a table with people round it, and a recording. */ const val MIC = "mic"; const val FILE = "file" }
    /** True when it now shows something else. */
    fun show(a: String?): Boolean {
        if (a == app) return false; app = a; if (a == null) return true
        val b = Apps.icon(context, a); fit = b?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }; wide = b?.width ?: 1; glyph = null
        if (b == null) { val n = Apps.label(context, a); tone = context.look.dye(Hue.of(null, n.hashCode().toLong())); letter = n.take(1).uppercase(); val pic = when (a) { Callers.PHONE -> R.drawable.ic_call; MIC -> R.drawable.ic_mic; FILE -> R.drawable.ic_file; else -> 0 }; if (pic != 0) { tone = Look.INK; glyph = context.getDrawable(pic)!!.mutate().apply { setTint(WHITE) } } }
        return true
    }
    fun draw(c: Canvas, l: Float, top: Float, s: Float) {
        Squircle.into(shape, l, top, s); val f = fit; if (f != null) { m.setScale(s / wide, s / wide); m.postTranslate(l, top); f.setLocalMatrix(m) }; p.shader = f; p.color = if (f == null) tone else WHITE; c.drawPath(shape, p); if (f != null) return
        val g = glyph; if (g != null) { val k = s * .22f; g.setBounds((l + k).toInt(), (top + k).toInt(), (l + s - k).toInt(), (top + s - k).toInt()); g.draw(c) } else { t.textSize = s * .56f; c.drawText(letter, l + s / 2, top + s / 2 - (t.descent() + t.ascent()) / 2, t) }
    }
}

/** The icon of an app by itself. */
class AppIcon(context: Context, private val size: Int = 22) : View(context) {
    private val stamp = Stamp(context)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    fun show(app: String?) { here = app != null; if (stamp.show(app)) invalidate() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(size), dp(size))
    override fun onDraw(c: Canvas) = stamp.draw(c, 0f, 0f, width.toFloat())
}

/** A person: the first letters of the name on their colour, and the app that the call came from at the corner. */
class Face(context: Context, private val size: Int = 40, private val badge: Boolean = false) : View(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Letters.of(context, 700) }; private val shape = Path(); private var says = ""; private var hue = -2; private val stamp = Stamp(context); private var turned = false; private var glyph: android.graphics.drawable.Drawable? = null; private var many = false
    /** What lies behind it, for the ring round the app. */
    var under = look.ground; set(v) { if (field != v) { field = v; invalidate() } }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    /**
     * [hue] is the person's colour, or -1 when nobody knows whose words they are. [turned]: the letters are in the
     * colour and the face is black, for a face that stands on that same colour. [many]: a group.
     */
    fun show(name: String?, hue: Int, bare: Boolean = false, app: String? = null, turned: Boolean = false, many: Boolean = false) {
        val l = if (bare && name != null && name.any(Char::isDigit)) name.filter(Char::isDigit).take(2) else letters(name); val other = stamp.show(app)
        if (l == says && this.hue == hue && turned == this.turned && many == this.many && !other) return; says = l; this.hue = hue; this.turned = turned; this.many = many
        glyph = if (l.isEmpty()) context.getDrawable(if (many) R.drawable.ic_people else R.drawable.ic_person)!!.mutate() else null; invalidate()
    }
    private val over get() = if (badge) size * .1f else 0f
    override fun onMeasure(w: Int, h: Int) { val d = dp(size + over); setMeasuredDimension(d, d) }
    override fun onDraw(c: Canvas) {
        val s = px(size); val own = if (hue < 0) look.sunk else look.dye(hue); val ground = if (turned) Look.INK else own; val ink = if (turned) own else if (hue < 0) look.soft else Look.INK; Squircle.into(shape, 0f, 0f, s); p.color = ground; c.drawPath(shape, p); val r = s / 2
        val g = glyph; if (g != null) { val k = (s * .24f).toInt(); g.setTint(ink); g.setBounds(k, k, s.toInt() - k, s.toInt() - k); g.draw(c) }
        else { p.color = ink; p.textSize = s * if (says.length > 1) .37f else .45f; c.drawText(says, r, r - (p.descent() + p.ascent()) / 2, p) }
        if (badge && stamp.here) { val b = s * .44f; val at = width - b; val e = px(2.2f); Squircle.into(shape, at - e, at - e, b + 2 * e); p.color = under; c.drawPath(shape, p); stamp.draw(c, at, at, b) }
    }
    companion object {
        fun letters(name: String?): String = name?.trim()?.split(' ')?.filter { it.any(Char::isLetter) }.orEmpty().let { w -> if (w.isEmpty()) "" else first(w[0]) + if (w.size > 1) first(w.last()) else "" }.uppercase()
        /** The first letter as a reader sees it: in Bangla a sign may belong to it. */
        private fun first(w: String): String { val i = java.text.BreakIterator.getCharacterInstance().apply { setText(w.dropWhile { !it.isLetter() }) }; i.first(); val e = i.next(); return if (e <= 0) "" else w.dropWhile { !it.isLetter() }.substring(0, minOf(e, 4)) }
    }
}

/** A small empty box with a number: how many things are still to be done. */
class Left(context: Context) : View(context) {
    private val look = context.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letters.of(context, 600); textSize = context.px(13.5f) * context.resources.configuration.fontScale.coerceIn(.9f, 1.3f); fontFeatureSettings = "tnum" }; private var n = 0; private var tone = 0
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    fun show(n: Int, tone: Int) { here = n > 0; if (n == this.n && tone == this.tone) return; val wide = "$n".length != "${this.n}".length; this.n = n; this.tone = tone; if (wide) requestLayout(); invalidate() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((px(19) + p.measureText("$n")).toInt() + 1, dp(20))
    override fun onDraw(c: Canvas) { val y = height / 2f; val s = px(12.5f); p.style = Paint.Style.STROKE; p.strokeWidth = px(2.1f); p.color = tone; val e = p.strokeWidth / 2; c.drawRoundRect(e, y - s / 2 + e, s - e, y + s / 2 - e, px(3.6f), px(3.6f), p); p.style = Paint.Style.FILL; p.color = look.soft; c.drawText("$n", px(18), y - (p.descent() + p.ascent()) / 2, p) }
}
