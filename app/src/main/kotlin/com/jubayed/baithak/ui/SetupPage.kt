package com.jubayed.baithak.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.jubayed.baithak.App
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.brain.Fuller
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.data.Models
import com.jubayed.baithak.setup.Helper
import com.jubayed.baithak.setup.Maker
import com.jubayed.baithak.work.CallService

/**
 * Getting ready, one step to a page. The page looks for itself how far things are, in Android's settings too, and
 * goes on by itself when a step is done; a download runs along the top meanwhile.
 */
class SetupPage(act: MainActivity, private val choose: Boolean = false) : Page(act) {
    override val address get() = "setup"
    private enum class At(val share: Float) { WORDS(.12f), OLD(.6f), NOTIFY(.3f), DEVELOPER(.42f), PAIR(.58f), START(.7f), REFUSED(.8f), MAKER(.85f), DONE(1f) }
    private lateinit var seam: Seam; private lateinit var room: FrameLayout; private lateinit var foot: LinearLayout; private lateinit var go: TextView; private lateinit var later: TextView; private lateinit var load: View; private lateinit var crown: LinearLayout; private lateinit var wrong: TextView; private lateinit var loadText: TextView; private lateinit var loadSeam: Seam
    private var now: At? = null; private var pick = SpeechModel.BEST; private var chosen = false; private var extra: View? = null; private var fuller = app.bench.models.let { it.canFuller && it.brain == null && !it.onMobileData && it.root.usableSpace > 6_000_000_000L }; private var rows: List<ModelCard> = emptyList()

    override fun build(): View = act.column {
        crown = put(act.column(4, 4, 4, 0) {
            put(act.line { put(act.icon(R.drawable.ic_back, R.string.back) { act.back() }); seam = put(Seam(act), 0, 14, 1f, l = 8, r = 28) }, FILL)
            load = put(act.line(20, 0, 8, 0) { minimumHeight = dp(48); put(act.picture(R.drawable.ic_get, look.soft), 20, 20, r = 10); put(act.column { loadText = put(act.words("", Type.LABEL), FILL, b = 2); loadSeam = put(Seam(act), FILL) }, 0, FIT, 1f); put(act.icon(R.drawable.ic_close, R.string.cancel, look.soft) { app.prefs.getting = null; app.bench.models.cancel() }) }, FILL, t = 4).apply { here = false }
        }, FILL)
        room = put(act.box(), FILL, 0, 1f)
        foot = put(act.column(24, 8, 24, 16) { wrong = put(act.words("", Type.SMALL, look.bad), FILL, b = 12); go = put(act.button("") {}, FILL); later = put(act.button("", Kind.BARE) {}, FILL, t = 6) }, FILL)
    }
    override fun edges(e: Edges) { crown.setPadding(e.left + dp(4), e.top + dp(4), e.right + dp(4), 0); val wide = maxOf(0, (stage.width - dp(560)) / 2); room.setPadding(e.left + wide, 0, e.right + wide, 0); foot.setPadding(e.left + wide + dp(24), dp(8), e.right + wide + dp(24), e.bottom + dp(12)) }
    override fun shown() { app.helper.look(start = true); beat.run() }
    override fun hidden() { view.removeCallbacks(beat) }
    /** Settings change outside this app, and nobody tells it. */
    private val beat = object : Runnable { override fun run() { view.removeCallbacks(this); refresh(); view.postDelayed(this, 700) } }

    private fun at(): At {
        val m = app.bench.models; val h = app.helper; val going = m.fetch is Models.Fetch.Going
        if (choose || !going && SpeechModel.entries.none(m::has)) return At.WORDS
        return when (h.step) {
            Helper.Step.OLD_ANDROID -> At.OLD; Helper.Step.NOTIFICATIONS -> At.NOTIFY; Helper.Step.DEVELOPER -> At.DEVELOPER; Helper.Step.WIRELESS, Helper.Step.PAIR -> At.PAIR; Helper.Step.START -> At.START
            Helper.Step.READY -> if (h.ear?.trouble != null) At.REFUSED else if (Maker.screen(act) != null && !app.prefs.makerDone) At.MAKER else At.DONE
        }
    }
    override fun refresh() {
        view; val h = app.helper; val m = app.bench.models; val f = m.fetch; val x = at(); if (x != now) { val first = now == null; now = x; bring(x, first); seam.show(x.share) }
        val g = f as? Models.Fetch.Going; load.here = g != null; if (g != null) { loadText.say(s(if (g.waits != 0) g.waits else if (g.unpacking) R.string.fetch_unpack else if (g.fuller) R.string.fetch_fuller else R.string.fetch_going) + "  ${(g.share * 100).toInt()}%"); loadSeam.show(g.share) }
        val bad = if (x == At.WORDS) (f as? Models.Fetch.Stopped)?.why else if (h.doing == null) h.wrong else null; wrong.say(bad ?: ""); wrong.here = bad != null
        if (x == At.WORDS) words() else { val busy = h.doing; go.can(busy == null); go.say(if (busy != null) s(busy) else names(x).first); later.here = names(x).second != null && busy == null; later.say(names(x).second ?: "") }
        load({}) {}
    }

    /** The two buttons of a step: what comes next, and the way round it. */
    private fun names(x: At): Pair<String, String?> = when (x) {
        At.WORDS -> "" to null; At.OLD, At.REFUSED, At.DONE -> s(R.string.setup_done) to null; At.NOTIFY -> s(R.string.helper_notify_do) to s(R.string.setup_later); At.DEVELOPER -> s(R.string.helper_developer_do) to s(R.string.setup_later)
        At.PAIR -> s(R.string.helper_settings) to s(R.string.setup_later); At.START -> s(R.string.state_start) to s(R.string.helper_pair_again); At.MAKER -> s(R.string.setup_maker_open) to s(R.string.setup_maker_skip)
    }
    private fun open(i: Intent) { runCatching { act.startActivity(i) }.onFailure { runCatching { act.startActivity(Intent(Settings.ACTION_SETTINGS)) } } }
    private fun developer() = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).putExtra(":settings:fragment_args_key", "toggle_adb_wireless").putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", "toggle_adb_wireless") }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    private fun does(x: At, second: Boolean) { val h = app.helper; when (x) {
        At.WORDS -> Unit; At.OLD, At.REFUSED, At.DONE -> act.back(); At.NOTIFY -> if (second) act.back() else if (Build.VERSION.SDK_INT >= 33) act.askFor(android.Manifest.permission.POST_NOTIFICATIONS)
        At.DEVELOPER -> if (second) act.back() else open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)); At.PAIR -> if (second) act.back() else { h.waitForCode(); open(developer()) }
        At.START -> if (second) { app.prefs.paired = false; h.waitForCode(); open(developer()) } else h.start(); At.MAKER -> { app.prefs.makerDone = true; if (!second) Maker.screen(act)?.let(::open); refresh() }
    } }

    private fun bring(x: At, first: Boolean) {
        val old = room.getChildAt(room.childCount - 1); val page = ScrollView(act).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS; addView(step(x)) }
        go.tap("Button") { does(x, false) }; later.tap("Button") { does(x, true) }; room.addView(page, FrameLayout.LayoutParams(FILL, FILL)); if (first || !Ease.on) { old?.let(room::removeView); return }
        page.alpha = 0f; page.translationX = act.px(36); page.animate().alpha(1f).translationX(0f).setStartDelay(90).setDuration(380).setInterpolator(Ease.OUT).start(); old?.animate()?.alpha(0f)?.translationX(-act.px(28))?.setDuration(150)?.setInterpolator(Ease.IN)?.withEndAction { room.removeView(old) }?.start()
    }
    private fun step(x: At): View = act.column(24, 12, 24, 24) {
        fun words(title: Int, text: Int?) { put(act.words(s(title), Type.HERO).heading(), FILL); if (text != null) put(act.words(s(text), Type.LEAD, look.soft), FILL, t = 10) }
        fun numbered(vararg l: Int) = l.forEachIndexed { i, id -> put(act.line { gravity = Gravity.TOP; put(act.words("${i + 1}", Type.LABEL).apply { gravity = Gravity.CENTER; background = round(look.ink, act.px(10)); setTextColor(look.ground) }, 28, 28, r = 14); put(act.words(s(id), Type.BODY), 0, FIT, 1f, t = 2) }, FILL, t = if (i == 0) 18 else 14) }
        val xiaomi = Maker.isXiaomi
        when (x) {
            At.WORDS -> { words(R.string.setup_words, R.string.setup_words_text); val m = app.bench.models; rows = SpeechModel.entries.filter { it != SpeechModel.SMALL || m.has(it) }.sortedBy { listOf(SpeechModel.BEST, SpeechModel.BOTH, SpeechModel.SMALL, SpeechModel.QUICK).indexOf(it) }.map { k -> ModelCard(act, k).apply { tap("RadioButton") { it.tick(); pick = k; chosen = true; words() } } }; rows.forEachIndexed { i, v -> put(v, FILL, t = if (i == 0) 20 else 10) }; extra = if (m.brain == null && m.canFuller) put(FullerCard(act).apply { show(fuller) { fuller = it; words() } }, FILL, t = 22) else null; if (!chosen) pick = app.prefs.speech?.takeIf { m.has(it) && it != SpeechModel.SMALL } ?: SpeechModel.BEST }
            At.OLD -> { put(big(5, R.drawable.ic_phone), FILL, 190, t = 4, b = 28); words(R.string.old_title, R.string.helper_old) }
            At.NOTIFY -> { put(shown(1) { note(s(R.string.app_name), s(R.string.pair_type), s(R.string.pair_enter)) }, FILL, t = 4, b = 26); words(R.string.notify_title, R.string.helper_notify) }
            At.DEVELOPER -> { put(shown(5) { row(s(R.string.show_model), Build.MODEL ?: ""); row(s(R.string.show_android), Build.VERSION.RELEASE ?: ""); row(s(if (xiaomi) R.string.show_os else R.string.show_build), "", tap = true, times = "7×") }, FILL, t = 4, b = 26); words(R.string.developer_title, if (xiaomi) R.string.helper_developer_xiaomi else R.string.helper_developer); put(act.words(s(R.string.developer_safe), Type.SMALL, look.soft), FILL, t = 14) }
            At.PAIR -> { put(shown(6) { switch(s(R.string.show_wireless), tap = true); row(s(R.string.show_pair), s(R.string.show_pair_why)); note(s(R.string.app_name), s(R.string.pair_type), s(R.string.pair_enter)) }, FILL, t = 4, b = 26); words(R.string.pair_step_title, null); if (app.prefs.paired) put(act.words(s(R.string.helper_wireless_again), Type.BODY, look.soft), FILL, t = 10) else { numbered(R.string.pair_1, R.string.pair_2, R.string.pair_3); if (xiaomi) put(act.words(s(R.string.helper_xiaomi), Type.SMALL, look.soft), FILL, t = 18) } }
            At.START -> { put(big(6, R.drawable.ic_wave), FILL, 190, t = 4, b = 28); words(R.string.start_title, R.string.helper_start) }
            At.REFUSED -> { put(big(4, R.drawable.ic_warn), FILL, 190, t = 4, b = 28); words(R.string.state_refused, R.string.helper_refused) }
            At.MAKER -> { put(shown(2) { switch("WhatsApp", on = true); switch(s(R.string.app_name), tap = true) }, FILL, t = 4, b = 26); words(R.string.setup_maker, if (xiaomi) R.string.setup_maker_xiaomi else R.string.setup_maker_text) }
            At.DONE -> { put(big(3, R.drawable.ic_check), FILL, 190, t = 4, b = 28); words(R.string.done_title, R.string.done_text)
                put(act.column(20, 18, 20, 18) { background = round(look.card, act.px(28)); put(act.words(s(R.string.tell_title), Type.NAME), FILL); put(act.words(s(R.string.setup_others), Type.SMALL, look.soft), FILL, t = 4) }, FILL, t = 24)
                put(act.column(20, 18, 12, 8) { background = round(look.card, act.px(28)); put(act.words(s(R.string.set_names), Type.NAME), FILL); put(act.words(s(R.string.set_names_why), Type.SMALL, look.soft), FILL, t = 4); put(act.button(s(R.string.set_names_add), Kind.BARE, R.drawable.ic_add) { namesSheet(act) }, l = -12, t = 4) }, FILL, t = 12) }
        }
    }
    /** A block of colour with what the step is about, cut out as the icons of apps are. */
    private fun big(hue: Int, icon: Int): View { val dye = look.dye(hue); return act.box { background = round(dye, act.px(BLOCK)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; lay(Glyph(act, icon, dye).apply { arrive(120, 26f) }, 104, 104, Gravity.CENTER) } }
    /** A piece of the phone's settings, lying on a colour. */
    private fun shown(hue: Int, make: Phone.() -> Unit) = act.box { background = round(look.dye(hue), act.px(BLOCK)); lay(Phone(act, make).apply { arrive(120, 26f) }, FILL, FIT, Gravity.CENTER, l = 18, t = 24, r = 18, b = 24) }

    /** The state of the three models and of the button under them, set in place. */
    private fun words() {
        val m = app.bench.models; val going = m.fetch as? Models.Fetch.Going; for (r in rows) r.show(r.model == pick, m.has(r.model), r.model == app.prefs.speech && m.has(r.model), (m.parts(r.model, app.prefs.apart).sumOf { it.bytes } / 1_000_000).toInt(), m.memoryMb)
        val need = m.parts(pick, app.prefs.apart) + if (extra != null && fuller && m.brain == null) listOf(m.offered) else emptyList(); val size = (need.sumOf { it.bytes } / 1_000_000).toInt(); val inUse = m.has(pick) && (app.prefs.speech == null || app.prefs.speech == pick) && need.isEmpty(); go.can(going == null)
        go.say(when { going != null -> s(R.string.fetch_going); inUse -> s(R.string.done); need.isEmpty() -> s(R.string.model_use); size >= 1_000 -> s(R.string.model_get_gb, "%.1f".format(size / 1000f)); else -> s(R.string.model_get, size) }); later.here = choose && going == null && m.has(pick) && !inUse && need.isEmpty() || !choose && going == null; later.say(s(if (choose) R.string.model_remove else R.string.setup_later))
        go.tap("Button") { when { inUse -> act.back(); need.isEmpty() -> { app.prefs.speech = pick; App.changed(); act.back() }; else -> fetch(need, size) } }
        later.tap("Button") { if (choose) { m.remove(pick.pack); refresh() } else act.back() }
    }
    private fun fetch(need: List<com.jubayed.baithak.core.speech.Pack>, size: Int) { val m = app.bench.models; val x = pick; fun go() { app.prefs.speech = x; if (m.offered in need) app.prefs.fuller = true; CallService.fetch(app, need); if (choose && m.has(x)) act.back() }
        if (m.onMobileData) Sheet.ask(stage, s(R.string.model_mobile_title), s(R.string.model_mobile, size), s(R.string.model_anyway), bad = false) { go() } else go() }
}

fun nameOf(m: SpeechModel) = when (m) { SpeechModel.BEST -> R.string.model_best_name; SpeechModel.SMALL -> R.string.model_small_name; SpeechModel.BOTH -> R.string.model_both_name; SpeechModel.QUICK -> R.string.model_quick_name }

/** The summary model, to be taken along with the one for the words. */
class FullerCard(act: MainActivity) : LinearLayout(act) {
    private val look = act.look; private var told: (Boolean) -> Unit = {}; private val sw = Switch(act) { told(it) }
    init { gravity = Gravity.CENTER_VERTICAL; pad(18, 16, 14, 16); press(round(look.card, px(24)), 24, give = .015f); put(act.picture(R.drawable.ic_spark), 24, 24, r = 14); put(act.column { put(act.words(act.getString(R.string.fuller_setup), Type.NAME), FILL); put(act.words(act.getString(R.string.fuller_setup_why, Tell.gb(act.app.bench.models.offered.bytes)), Type.SMALL, look.soft), FILL, t = 3) }, 0, FIT, 1f); put(sw, l = 8); sw.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; tap("Switch") { sw.flip() }; accessibilityDelegate = Role("Switch") { it.isCheckable = true; it.isChecked = sw.on } }
    fun show(on: Boolean, told: (Boolean) -> Unit) { sw.show(on); this.told = told }
}

/** One of the speech models, to be picked. */
class ModelCard(act: MainActivity, val model: SpeechModel) : LinearLayout(act) {
    private val look = act.look; private lateinit var state: TextView; private lateinit var warn: TextView; private val ring = View(act); private var was: Boolean? = null
    init {
        gravity = Gravity.TOP; pad(20, 18, 20, 18); put(ring, 22, 22, r = 14, t = 2); put(act.column { put(act.line { put(act.words(act.getString(nameOf(model)), Type.NAME), 0, FIT, 1f); state = put(act.words("", Type.SMALL, look.soft), l = 10) }, FILL)
            put(act.words(act.getString(when (model) { SpeechModel.BEST -> R.string.model_best; SpeechModel.SMALL -> R.string.model_small; SpeechModel.BOTH -> R.string.model_both; SpeechModel.QUICK -> R.string.model_quick }), Type.SMALL, look.soft), FILL, t = 4); warn = put(act.words(act.getString(R.string.model_memory), Type.SMALL, look.bad), FILL, t = 6) }, 0, FIT, 1f)
    }
    fun show(on: Boolean, has: Boolean, used: Boolean, mb: Int, memory: Long) {
        if (was != on) { was = on; press(round(if (on) look.card else 0, px(24)), 24, give = .015f); ring.background = round(if (on) look.ink else 0, px(11), if (on) look.ink else look.faint, dp(2)); if (on) ring.foreground = android.graphics.drawable.InsetDrawable(round(look.card, px(4)), dp(7)) else ring.foreground = null; isSelected = on }
        state.say(if (used) context.getString(R.string.model_on) else if (has) context.getString(R.string.model_here) else "$mb MB"); val gb = memory / 1000f; warn.here = model == SpeechModel.BOTH && gb < 5.4f || model == SpeechModel.BEST && gb < 3.4f
    }
}

/** A piece of Android's settings as it looks on the phone, and where to tap in it. */
class Phone(c: Context, make: Phone.() -> Unit) : LinearLayout(c) {
    private val look = c.look
    init { orientation = VERTICAL; background = round(look.ground, px(24)); pad(8, 8); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; make() }
    private fun LinearLayout.finger(times: String?) { put(Finger(context, times), 44, 40, l = 4) }
    fun row(title: String, under: String, tap: Boolean = false, times: String? = null) { put(context.line(16, 10, 10, 10) { minimumHeight = dp(56); background = round(if (tap) look.card else 0, px(17)); put(context.column { put(context.words(title, Type.LABEL, if (tap) look.ink else look.soft), FILL); if (under.isNotEmpty()) put(context.words(under, Type.TINY, look.soft), FILL, t = 1) }, 0, FIT, 1f); if (tap) finger(times) }, FILL) }
    fun switch(title: String, on: Boolean = false, tap: Boolean = false) { put(context.line(16, 8, 10, 8) { minimumHeight = dp(56); background = round(if (tap) look.card else 0, px(17)); put(context.words(title, Type.LABEL, if (tap) look.ink else look.soft), 0, FIT, 1f); if (tap) finger(null) else put(Switch(context, on) {}.apply { untap(); alpha = .5f }) }, FILL) }
    fun note(app: String, text: String, go: String) { put(context.column(16, 12, 16, 12) { background = round(look.card, px(17)); put(context.line { put(context.box { background = round(Look.INK, px(7)); lay(context.picture(R.drawable.ic_note, Look.GOLD), 13, 13, Gravity.CENTER) }, 18, 18, r = 8); put(context.words(app, Type.TINY, look.soft)) }, FILL); put(context.words(text, Type.LABEL), FILL, t = 5); put(context.words(go, Type.LABEL, look.ink).apply { paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG }, t = 8) }, FILL, t = 6) }
    /** Where the finger goes: a ring that beats. */
    private class Finger(c: Context, private val times: String?) : View(c) {
        private val look = c.look; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Letters.of(c, 700) }; private var t = 0f; private var beat: android.animation.Animator? = null
        override fun onAttachedToWindow() { super.onAttachedToWindow(); if (Ease.on) beat = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = 1_500; repeatCount = -1; addUpdateListener { t = it.animatedValue as Float; if (isShown) invalidate() }; start() } }
        override fun onDetachedFromWindow() { beat?.cancel(); super.onDetachedFromWindow() }
        override fun onDraw(c: Canvas) { val x = width / 2f; val y = height / 2f; val k = Ease.OUT.getInterpolation(t); p.color = Look.GOLD.at(.6f * (1 - k)); c.drawCircle(x, y, px(9) + px(11) * k, p); p.color = Look.GOLD; c.drawCircle(x, y, px(if (times != null) 12.5f else 8.5f), p); if (times != null) { p.color = Look.INK; p.textSize = px(12); c.drawText(times, x, y + px(4.2f), p) } }
    }
}

/** A glyph in the colour behind it, on a black shape. */
class Glyph(c: Context, icon: Int, dye: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.INK }; private val shape = android.graphics.Path(); private val d = c.getDrawable(icon)!!.mutate().apply { setTint(dye) }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { Squircle.into(shape, 0f, 0f, w.toFloat()); val k = (w * .27f).toInt(); d.setBounds(k, k, w - k, h - k) }
    override fun onDraw(c: Canvas) { c.drawPath(shape, p); d.draw(c) }
}

fun namesSheet(act: MainActivity) = Desk.read({ act.app.store.listen }) { l -> Sheet.type(act.stage, act.getString(R.string.set_names), l.joinToString("\n"), act.getString(R.string.set_names_hint), many = true, why = act.getString(R.string.set_names_text)) { t -> Desk.does { act.app.store.listen = t.lines(); App.changed() } } }
