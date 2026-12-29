package com.jubayed.baithak.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.util.SparseArray
import android.util.TypedValue
import android.widget.TextView
import com.jubayed.baithak.R
import kotlin.math.roundToInt

/**
 * How the app looks: white paper and black ink, and one flat colour for each person. Gold is the phone's owner, in what
 * they said and in what they have to do; everyone else has a colour of their own wherever they appear. The colours
 * are light, so that black letters stand on them by day and by night alike.
 */
class Look private constructor(c: Context) {
    val dark = c.isNight
    val ground = c.getColor(R.color.ground); val card = c.getColor(R.color.card); val sunk = c.getColor(R.color.sunk); val raised = c.getColor(R.color.raised)
    val ink = c.getColor(R.color.ink); val soft = c.getColor(R.color.soft); val faint = c.getColor(R.color.faint); val hair = c.getColor(R.color.hair)
    /** What lies on a sheet: at night a sheet is lighter than the page, and so is this. */
    val low = if (dark) sunk else card
    val bad = c.getColor(R.color.bad); val shade = c.getColor(R.color.shade)
    private val thread = THREADS.map(c::getColor).toIntArray(); private val said = SAID.map(c::getColor).toIntArray()

    /** The colour of a person as a thin line: 0 is the owner, 1 and up the others. */
    fun thread(who: Int) = thread[at(who)]
    /** The same person's colour, dark or light enough to be read as a word. */
    fun name(who: Int) = said[at(who)]
    /** The colour itself, for a surface with [INK] on it. */
    fun dye(who: Int) = DYES[at(who)]

    companion object {
        /** What is written on a person's colour, by day and by night. */
        const val INK = 0xFF141416.toInt()
        const val GOLD = 0xFFFFC02E.toInt()
        private fun at(who: Int) = if (who <= 0) 0 else 1 + (who - 1).mod(DYES.size - 1)
        private val THREADS = intArrayOf(R.color.thread_0, R.color.thread_1, R.color.thread_2, R.color.thread_3, R.color.thread_4, R.color.thread_5, R.color.thread_6, R.color.thread_7)
        private val SAID = intArrayOf(R.color.said_0, R.color.said_1, R.color.said_2, R.color.said_3, R.color.said_4, R.color.said_5, R.color.said_6, R.color.said_7)
        private val DYES = intArrayOf(GOLD, 0xFF8CCBFF.toInt(), 0xFFFFA8CF.toInt(), 0xFF7FE0B8.toInt(), 0xFFFF9F87.toInt(), 0xFFC9B3FF.toInt(), 0xFF7ADCE6.toInt(), 0xFFC6E96B.toInt())
        private var day: Look? = null; private var night: Look? = null
        fun of(c: Context): Look = if (c.isNight) night ?: Look(c).also { night = it } else day ?: Look(c).also { day = it }
    }
}
const val WHITE = 0xffffffff.toInt()

val Context.isNight get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
val Context.look: Look get() = Look.of(this)

/** [this] at [a] of its strength. */
fun Int.at(a: Float) = Color.argb((Color.alpha(this) * a).roundToInt().coerceIn(0, 255), Color.red(this), Color.green(this), Color.blue(this))
fun mix(a: Int, b: Int, t: Float): Int { fun m(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
    return Color.argb(m(Color.alpha(a), Color.alpha(b)), m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b))) }

/** The sizes of letters. [lead] is the height of a line against the size of its letters. */
enum class Type(val sp: Float, val weight: Int, val lead: Float, val track: Float = 0f, val even: Boolean = false) {
    CLOCK(32f, 600, 1f, -.025f, true), HERO(33f, 700, 1.1f, -.02f), TITLE(27f, 700, 1.17f, -.018f), LESS(23f, 700, 1.2f, -.014f), HEAD(20.5f, 700, 1.25f, -.01f), FIGURE(32f, 700, 1f, -.02f), NAME(17f, 600, 1.27f),
    FIRST(21f, 500, 1.36f, -.004f), LEAD(17f, 400, 1.4f), BODY(16.5f, 400, 1.38f), STRONG(16.5f, 600, 1.3f), LABEL(15f, 600, 1.25f), SMALL(14.5f, 400, 1.33f), TINY(13f, 500, 1.25f, 0f, true)
}

/** Google Sans: one family for Bangla and Latin letters, so that a mixed line looks like one. */
object Letters {
    private val made = SparseArray<Typeface>()
    fun of(c: Context, weight: Int): Typeface {
        // Someone who asked Android for bolder letters gets them here too.
        val extra = c.resources.configuration.fontWeightAdjustment.let { if (it == Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED) 0 else it }; val w = (weight + extra).coerceIn(400, 700)
        return made[w] ?: make(c.applicationContext, w).also { made.put(w, it) }
    }
    private fun make(c: Context, w: Int): Typeface = try {
        Typeface.CustomFallbackBuilder(FontFamily.Builder(Font.Builder(c.assets, "type/sans.ttf").setFontVariationSettings("'wght' $w").setWeight(w).build()).build()).setSystemFallback("sans-serif").build()
    } catch (e: Exception) { Typeface.create(Typeface.DEFAULT, w, false) }
}

fun <T : TextView> T.type(t: Type): T = apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, t.sp); typeface = Letters.of(context, t.weight); letterSpacing = t.track; includeFontPadding = false
    fontFeatureSettings = if (t.even) "tnum" else null
    // The file says that a line is 1.252 of the letter size.
    setLineSpacing(0f, t.lead / 1.252f)
}
