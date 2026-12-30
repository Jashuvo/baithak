package com.jubayed.baithak.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.data.Apps
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Job
import com.jubayed.baithak.data.Row
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.work.Live
import java.time.LocalDate

/**
 * The call that is going on. Always dark: it is looked at in the middle of a talk, and should not light up the room.
 * One look says that both sides are heard. Nothing here speaks to the others, and nothing here sounds or shakes.
 */
class LivePage(act: MainActivity) : Page(act, act.night) {
    override val address get() = "live"
    private val cid = Live.call ?: -1
    private lateinit var face: Face; private lateinit var name: TextView; private lateinit var clock: TextView; private lateinit var under: TextView; private lateinit var flow: Flow; private lateinit var words: Faded; private lateinit var jot: EditText; private lateinit var foot: LinearLayout; private lateinit var does: LinearLayout; private lateinit var head: LinearLayout
    private lateinit var card: LinearLayout; private lateinit var them: Meter; private lateinit var me: Meter; private lateinit var theirs: TextView; private lateinit var say: TextView; private lateinit var before: Line; private lateinit var there: Line
    private lateinit var pause: ImageView; private lateinit var mark: Mark; private lateinit var send: View

    /** One thing to look at or to do, on a quiet block of its own. */
    private inner class Line(icon: Int, does: () -> Unit) : LinearLayout(at) { val text: TextView; init { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(50); pad(18, 0, 14, 0); press(round(look.card, act.px(ROUND)), ROUND, WHITE, give = .02f); put(at.picture(icon, Look.GOLD), 22, 22, r = 12); text = put(at.words("", Type.LABEL, WHITE, 1), 0, FIT, 1f); put(at.picture(R.drawable.ic_forward, look.soft), 18, 18); here = false; tap("Button") { does() } } }

    override fun build(): View = act.box {
        words = lay(Faded(at)); flow = Flow(at).apply { follows = true }; words.addView(flow, FrameLayout.LayoutParams(FILL, FILL))
        head = lay(at.column {
            put(at.line(6, 6, 20, 0) { put(at.icon(R.drawable.ic_down, R.string.back, WHITE) { act.back() }); put(at.line { press(null, 16, WHITE); minimumHeight = dp(52); face = put(Face(at, 44, badge = true), r = 10, l = 2); put(at.column { name = put(at.words("", Type.NAME, WHITE, 1), FILL); under = put(at.words("", Type.SMALL, look.soft, 1), FILL) }, 0, FIT, 1f); tap("Button") { rename() } }, 0, FIT, 1f); clock = put(at.words("0:00", Type.CLOCK, WHITE), l = 12) }, FILL)
            card = put(at.column(20, 14, 20, 14) { background = round(look.card, act.px(28))
                fun row(mine: Boolean): Pair<TextView, Meter> { lateinit var t: TextView; lateinit var m: Meter; put(at.line { t = put(at.words("", Type.LABEL, WHITE, 1), 62, FIT, r = 10); m = put(Meter(at, mine), 0, 40, 1f) }, FILL); return t to m }
                row(false).let { (t, m) -> theirs = t; them = m }; row(true).let { (t, m) -> t.say(s(R.string.owner_me)); t.setTextColor(Look.GOLD); me = m.apply { tone = Look.GOLD } } }, FILL, l = 16, r = 16, t = 16)
            say = put(at.words("", Type.SMALL, 0xffffb4a8.toInt()), FILL, l = 28, r = 28, t = 12)
            before = put(Line(R.drawable.ic_todo) { left() }, FILL, l = 16, r = 16, t = 10); there = put(Line(R.drawable.ic_people) { whoSheet(act, cid) {} }, FILL, l = 16, r = 16, t = 8)
        }, FILL, FIT)
        foot = lay(at.column(16, 8, 16, 12) {
            put(at.line { background = round(look.card, act.px(ROUND)); jot = put(at.field(s(R.string.live_jot)).apply { background = null; pad(20, 0, 8, 0); minHeight = dp(54); isSingleLine = true; setTextColor(WHITE); setHintTextColor(look.soft); highlightColor = WHITE.at(.3f); imeOptions = EditorInfo.IME_ACTION_SEND; setOnEditorActionListener { _, _, _ -> write(); true }; typed { send.here = it.isNotBlank() } }, 0, 54, 1f)
                send = put(at.icon(R.drawable.ic_forward, R.string.save, Look.GOLD) { write() }.apply { here = false }, r = 3) }, FILL)
            does = put(at.line {
                pause = put(big(R.drawable.ic_pause, look.sunk, WHITE) { CallService.start(act, CallService.PAUSE) }, 0, 72, 1f, r = 10); mark = put(Mark(at) { mark.beat(); CallService.start(act, CallService.MARK) }, 0, 72, 2.4f, r = 10); put(big(R.drawable.ic_stop, 0xffe5483d.toInt(), WHITE) { stop() }.apply { contentDescription = s(R.string.act_stop) }, 0, 72, 1f)
            }, FILL, t = 12)
        }, FILL, FIT, Gravity.BOTTOM)
        val fit = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> words.post { (words.layoutParams as FrameLayout.LayoutParams).let { val t = head.height; val b = foot.height; if (it.topMargin != t || it.bottomMargin != b) { it.topMargin = t; it.bottomMargin = b; words.requestLayout() } } } }
        head.addOnLayoutChangeListener(fit); foot.addOnLayoutChangeListener(fit)
    }
    private fun big(icon: Int, ground: Int, ink: Int, does: () -> Unit) = ImageView(at).apply { setImageResource(icon); this.ink = ink; scaleType = ImageView.ScaleType.CENTER; press(round(ground, act.px(26)), 26, ink, give = .05f); tap("Button") { does() } }
    override fun edges(e: Edges) {
        head.setPadding(e.left, e.top, e.right, 0); val wide = maxOf(0, (stage.width - dp(560)) / 2); foot.setPadding(e.left + dp(16) + wide, dp(8), e.right + dp(16) + wide, e.low + dp(14)); flow.setPadding(e.left, dp(12), e.right, dp(12))
        // While typing, only what is being typed and the last words said stay.
        typing = e.keys > 0; does.here = !typing; lines()
    }
    private var typing = false
    /** On a small screen, or with large letters, the words said come before everything else. */
    private val tight get() = stage.height < dp(720) || act.resources.configuration.fontScale > 1.3f
    private fun lines() { val x = r; val room = !typing && !(tight && x?.rows?.isNotEmpty() == true); card.here = !typing; before.here = room && x != null && x.before.isNotEmpty(); there.here = room && app.prefs.apart && x != null && (x.call.group || x.inIt.isNotEmpty()) }
    override fun shown() { act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); beat.run() }
    override fun hidden() { act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (::jot.isInitialized) write(); view.removeCallbacks(beat) }
    private var left = false; private var turn = 0
    private val beat = object : Runnable { override fun run() { view.removeCallbacks(this); if (Live.call != cid) { if (!left && stage.top === this@LivePage) { left = true; stage.swap(CallPage(act, cid)) }; return }; if (turn++ % 3 == 0) clock.say(Said.clock(Live.ms)); them.look(); me.look(); view.postDelayed(this, 100) } }

    private fun write() { val t = jot.text.toString().trim(); if (t.isEmpty()) return; jot.setText(""); Desk.does { app.store.jots(cid, (app.store.jots(cid) + "\n" + t).trim()) } }
    private fun stop() = Sheet.ask(stage, s(R.string.stop_ask), s(if (Live.ear != null) R.string.stop_text_call else R.string.stop_text_mic), s(R.string.act_stop), s(R.string.stop_no), bad = false) { CallService.start(act, CallService.STOP) }
    private fun rename() = Desk.read({ app.store.call(cid)?.let { it to app.store.met(it) } }) { x -> val c = x?.first ?: return@read; Sheet.show(stage) {
        title(s(R.string.live_who)); fun take(n: String) = close { Desk.does { app.store.name(cid, n, c.group) } }
        val met = x.second.filter { it != c.name }.take(8); if (met.isNotEmpty()) body.put(Strip(act) { for (n in met) put(Chip(act, low = true).apply { show(n, hue = Hue.of(n)); tap("Button") { take(n) } }, r = 8) }, FILL, t = 6, b = 8)
        val f = field(s(R.string.who_hint), c.name ?: "") { take(it) }; feet(s(R.string.save)) { take(f.text.toString().trim()); true }
    } }
    /** What is still open from the calls before this one. */
    private fun left() { val l = r?.before ?: return; val today = LocalDate.now(); Sheet.show(stage) { title(s(R.string.call_before)); l.take(8).forEach { j -> body.put(TaskRow(act).apply { show(j, today); ticked = { a, on -> tickTask(act, a, on) }; open = { close { taskSheet(act, it) } } }, FILL) } } }

    private class Read(val call: Call, val rows: List<Row>, val before: List<Job>, val marks: Int, val jots: List<String>, val model: Boolean, val inIt: List<String>)
    private var r: Read? = null
    override fun refresh() = load({ val s = app.store; s.call(cid)?.let { c -> Read(c, s.rows(cid).filter { !it.text.isNullOrBlank() }.takeLast(300), s.before(c), s.marks(cid).size, s.jots(cid).lines().filter(String::isNotBlank), SpeechModel.entries.any(app.bench.models::has), s.inIt(cid)) } }) { x -> if (x != null) { r = x; show(x) } }

    private fun show(r: Read) {
        val c = r.call; val hues = Hue.all(c); val dye = look.dye(Hue.of(c)); face.show(c.name, Hue.of(c), app = c.app, many = c.group); name.say(c.name ?: if (c.source == Source.MIC) s(R.string.name_mic) else Tell.name(act, c)); under.say(s(if (Live.paused) R.string.live_paused else R.string.live_card)); under.here = !view.large || Live.paused
        them.tone = dye; theirs.setTextColor(dye); theirs.say(if (c.source == Source.MIC) s(R.string.live_all) else c.info.themShort.let { if (c.name == null || c.group) s(if (c.group) R.string.live_others else R.string.owner_them) else it }); (me.parent as View).here = c.source != Source.MIC; card.alpha = if (Live.paused) .45f else 1f; clock.alpha = if (Live.paused) .5f else 1f
        pause.setImageResource(if (Live.paused) R.drawable.ic_play else R.drawable.ic_pause); pause.contentDescription = s(if (Live.paused) R.string.act_resume else R.string.act_pause); mark.count(r.marks)
        val bad = when { Live.full -> s(R.string.live_full); Live.refused || c.refused -> s(R.string.live_refused, Apps.label(act, c.app ?: "")); Live.theirsAlone && c.source == Source.MIC -> s(R.string.live_silenced); !r.model -> s(R.string.live_no_model); Live.paused -> s(R.string.live_paused_text); else -> null }
        say.here = bad != null; say.say(bad ?: ""); say.setTextColor(if (Live.paused || !r.model) look.soft else 0xffffb4a8.toInt())
        before.text.say(s(R.string.live_open, r.before.size)); there.text.say(if (r.inIt.isEmpty()) s(R.string.who_in) else r.inIt.joinToString(", ")); lines()
        val out = ArrayList<Cell>(); var last: Row? = null
        for (w in r.rows) { val fresh = last == null || last.voice != w.voice || w.from - last.to > 20_000; last = w; val n = if (c.flat) null else if (w.voice == 0) s(R.string.owner_me) else c.info.themShort.let { if (c.name == null || c.group) s(if (c.group) R.string.live_others else R.string.owner_them) else it }; val h = if (w.voice == 1) Hue.of(c) else hues.getOrElse(w.voice) { w.voice }; out += Cell("said", "r${w.id}", listOf(w.text, fresh, n, h), make = { Caption(it) }) { v -> (v as Caption).show(w.text!!, n.takeIf { fresh }, h, fresh) } }
        if (r.rows.isEmpty()) out += Cell("wait", "wait", app.prefs.live, make = { v -> v.words(s(if (app.prefs.live && r.model) R.string.live_wait else R.string.live_wait_later), Type.BODY, look.soft).pad(24, 14, 24, 14) })
        r.jots.takeLast(3).forEachIndexed { i, t -> out += Cell("jot", "n$i", t, make = { v -> v.line(24, 12, 24, 0) { gravity = Gravity.TOP; put(v.picture(R.drawable.ic_edit, look.soft), 18, 18, r = 10, t = 3); put(v.words("", Type.BODY, look.soft), 0, FIT, 1f) } }) { v -> ((v as LinearLayout).getChildAt(1) as TextView).say(t) } }
        flow.show(out)
    }
}

/** Something just said, large enough to be read from the table. */
class Caption(c: Context) : LinearLayout(c) {
    private val look = c.look; private val name = put(c.words("", Type.LABEL), FILL); private val text = put(c.words("", Type.FIRST, WHITE), FILL, t = 1)
    init { orientation = VERTICAL }
    fun show(s: String, who: String?, hue: Int, fresh: Boolean) { pad(24, if (fresh) 14 else 3, 24, 0); name.here = who != null; name.say(who ?: ""); name.setTextColor(look.dye(hue)); text.say(s) }
}

/** What goes up and out of sight fades. */
class Faded(c: Context) : FrameLayout(c) {
    private val p = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat().coerceAtLeast(1f), intArrayOf(0, 0x73ffffff, WHITE, WHITE, 0), floatArrayOf(0f, .28f, .62f, .965f, 1f), android.graphics.Shader.TileMode.CLAMP) }
    override fun dispatchDraw(c: android.graphics.Canvas) { val n = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null); super.dispatchDraw(c); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p); c.restoreToCount(n) }
}

/** The one button that is used in the middle of a talk: large, gold, and it is seen to have worked, since it may not be felt. */
@android.annotation.SuppressLint("ViewConstructor")
class Mark(c: Context, does: () -> Unit) : LinearLayout(c) {
    private val says = c.words(c.getString(R.string.act_mark), Type.NAME, Look.INK); private val count = c.words("", Type.TINY, Look.GOLD).apply { gravity = Gravity.CENTER; background = round(Look.INK, px(8)); minWidth = dp(24); minHeight = dp(22); pad(7, 0); here = false }; private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); private var wave = 0f
    init { gravity = Gravity.CENTER; press(round(Look.GOLD, px(26)), 26, Look.INK, give = .03f); put(c.picture(R.drawable.ic_mark, Look.INK), 24, 24, r = 9); put(says); put(count, l = 9); tap("Button") { does() } }
    fun count(n: Int) { count.here = n > 0; count.say("$n"); contentDescription = "${says.text}" + if (n > 0) ", $n" else "" }
    fun beat() { if (!Ease.on) return; play(560, Ease.OUT) { wave = it; invalidate() } }
    override fun dispatchDraw(c: android.graphics.Canvas) { if (wave > 0f && wave < 1f) { p.color = WHITE.at(.75f * (1 - wave)); c.save(); c.clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), px(26), px(26), android.graphics.Path.Direction.CW) }); c.drawCircle(width / 2f, height / 2f, width * .62f * wave, p); c.restore() }; super.dispatchDraw(c) }
}

/** Who is there, by name. It does not say who speaks; it gives the voices that are told apart after the call the right names to be chosen from. */
fun whoSheet(act: MainActivity, call: Long, then: () -> Unit) = Desk.read({ act.app.store.call(call)?.let { c -> Triple(c, act.app.store.inIt(call), act.app.store.met(c)) } }) { x -> val (c, now, met) = x ?: return@read; val picked = LinkedHashSet(now); val had = now.toSet()
    Sheet.show(act.stage) {
        title(act.getString(R.string.who_in)); text(act.getString(R.string.who_in_text)); val all = Wrap(act)
        fun add(n: String) { all.addView(Chip(act, low = true).apply { fun draw() = show(n, hue = Hue.of(n), on = n in picked)
            draw(); tap("CheckBox") { if (!picked.add(n)) picked.remove(n); it.tick(); draw() } }, 0) }
        (met + now).distinctBy { it.lowercase() }.filter { it != c.name || !c.group }.take(16).reversed().forEach(::add); body.put(all, FILL, l = 24, r = 24, t = 6, b = 10)
        val f = field(act.getString(R.string.who_in_add)); fun more() { val t = f.text.toString().trim(); if (t.isNotEmpty() && t !in picked) { picked += t; add(t) }; f.setText("") }; f.imeOptions = EditorInfo.IME_ACTION_DONE; f.setOnEditorActionListener { _, _, _ -> more(); true }
        feet(act.getString(R.string.save)) { more(); close { if (picked != had) Desk.read({ act.app.store.inIt(call, picked.toList()) }) { then() } }; true }
    }
}
