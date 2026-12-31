package com.jubayed.baithak.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Spannable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Fixes
import com.jubayed.baithak.core.Line
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.Share
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.speech.WordTimes
import com.jubayed.baithak.data.Apps
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Job
import com.jubayed.baithak.data.Row
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.work.Live
import java.time.LocalDate

/** One call: what came of it on one side, every word that was said on the other, and its sound at the foot. */
class CallPage(act: MainActivity, private val cid: Long, first: Int = 0, private var row: Long? = null, private var said: Int? = null, private var find: String? = null) : Page(act) {
    override val address get() = "call:$cid:$tab"
    private var tab = if (row != null || said != null) 1 else first
    /** The one person whose part is shown, or -1 for everybody. */
    private var only = -1
    private lateinit var flow: Flow; private lateinit var bar: FrameLayout; private lateinit var plain: LinearLayout; private lateinit var slim: LinearLayout; private lateinit var small: TextView; private lateinit var sides: Pills; private lateinit var lens: View; private lateinit var seekBar: LinearLayout; private lateinit var field: EditText; private lateinit var count: TextView
    private lateinit var dock: Raft; private lateinit var play: ImageView; private lateinit var ribbon: Ribbon; private lateinit var clock: TextView; private lateinit var rest: TextView; private lateinit var part: TextView; private lateinit var pace: TextView; private lateinit var now: TextView
    private var crown: Crown? = null; private val barGround = android.graphics.drawable.GradientDrawable()
    /** The call's own colour is light by day and by night, so what stands on it is always black. */
    override val darkTop get() = false
    /** The colour of each voice, the same that person has in every other call. */
    private var hues = intArrayOf(0, 1)
    private fun hue(voice: Int) = if (voice < 0) -1 else hues.getOrElse(voice) { voice }
    private val player = Player(app, app.store.sound(cid)) { act.runOnUiThread { sound() } }.apply { held = { stage.say(s(R.string.play_busy)) } }

    /** All that the page shows, read in one go. */
    private class Read(val call: Call, val notes: CallNotes?, val jobs: List<Job>, val before: List<Job>, val rows: List<Row>, val lanes: ByteArray?, val marks: List<Long>, val jots: String, val stage: String?, val anew: String?, val by: String?, val share: Float?, val sound: Boolean, val others: Int, val inIt: List<String>)
    private var r: Read? = null
    private val rows get() = r?.rows ?: emptyList()

    override fun build(): View = Glass(act).apply {
        flow = lay(Flow(act)); flow.moved = { lift() }; flow.taken = { if (player.playing) { follows = false; beside() } }
        val ink = Look.INK
        bar = lay(act.box { background = barGround
            plain = lay(act.line(4, 4, 8, 4) { put(act.icon(R.drawable.ic_back, R.string.back, ink) { act.back() }); put(View(act), 0, 1, 1f); put(act.icon(R.drawable.ic_search, R.string.call_find, ink) { seek(true) }); put(act.icon(R.drawable.ic_share, R.string.share, ink) { share() }); put(act.icon(R.drawable.ic_more, R.string.more, ink) { menu() }) }, FILL, FIT)
            // What is left of the top once it has gone up: who it was, and the two sides.
            slim = lay(act.line(4, 4, 16, 4) { here = false; put(act.icon(R.drawable.ic_back, R.string.back, ink) { act.back() }); small = put(act.words("", Type.NAME, ink, 1).apply { minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL; tap("Button") { flow.top() } }, 0, FIT, 1f, l = 2, r = 6); lens = put(act.icon(R.drawable.ic_search, R.string.call_find, ink) { seek(true) }, r = 2); sides = put(Pills(act, listOf(s(R.string.side_notes), s(R.string.side_words)), tab, block = true, tall = 36) { i -> from = -1; if (i != tab) turn(i) }) }, FILL, FIT)
            seekBar = lay(act.line(4, 4, 8, 4) {
                here = false; put(act.icon(R.drawable.ic_back, R.string.back, ink) { act.back() }); field = put(act.field(s(R.string.call_find)).apply { background = null; setTextColor(ink); setHintTextColor(ink.at(.6f)); highlightColor = ink.at(.2f); pad(4, 0); minHeight = dp(48); imeOptions = EditorInfo.IME_ACTION_SEARCH; typed { look4() }; setOnEditorActionListener { _, _, _ -> hop(1); stage.keysAway(); true } }, 0, 48, 1f)
                count = put(act.words("", Type.SMALL, ink.at(.75f)), l = 4, r = 4); put(act.icon(R.drawable.ic_down, R.string.find_before, ink) { hop(-1) }.apply { rotation = 180f }); put(act.icon(R.drawable.ic_down, R.string.find_next, ink) { hop(1) })
            }, FILL, FIT)
        }, FILL, FIT)
        now = lay(act.words(s(R.string.play_follow), Type.LABEL, look.ground).apply { gravity = Gravity.CENTER; minHeight = dp(44); pad(18, 0); press(round(look.ink, px(15)), 15, look.ground, give = .04f); here = false; tap("Button") { follows = true; beside(); lit = -1L; sound() } }, FIT, 44, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        dock = lay(Raft(act).apply {
            pad(12, 10, 8, 10)
            play = put(act.icon(R.drawable.ic_play, R.string.play, look.ground) { it.tick(); if (!player.playing) follows = true; player.toggle() }.apply { press(round(look.ink, px(18)), 18, look.ground, give = .08f) }, 52, 52, r = 14)
            put(act.column { ribbon = put(Ribbon(act).apply { seek = { v, done -> val to = (v * (r?.call?.ms ?: 0)).toLong(); at = to; time(to); if (done) { if (player.playing) { follows = true; player.play(to) } else { player.seek(to); place(to) } } } }, FILL)
                put(act.line { clock = put(act.words("", Type.TINY, look.soft)); part = put(act.words("", Type.TINY, look.soft, 1).apply { gravity = Gravity.CENTER; typeface = Letters.of(context, 600) }, 0, FIT, 1f, l = 8, r = 8); rest = put(act.words("", Type.TINY, look.soft)) }, FILL, t = 5) }, 0, FIT, 1f, r = 2)
            pace = put(act.words("1×", Type.LABEL).apply { gravity = Gravity.CENTER; minWidth = dp(50); minHeight = dp(48); press(null, 16, give = .06f); contentDescription = s(R.string.play_speed); tap("Button") { speeds() } })
        }, FILL, FIT, Gravity.BOTTOM); dock.here = false
    }
    private fun View.px(v: Number) = act.px(v)
    private var edge = Edges()
    override fun edges(e: Edges) { edge = e; bar.setPadding(e.left, e.top, e.right, dp(4)); flow.stickAt = e.top + dp(60); val wide = maxOf(0, (stage.width - dp(680)) / 2); val low = maxOf(e.bottom, dp(10)) + dp(6); (dock.layoutParams as FrameLayout.LayoutParams).apply { leftMargin = e.left + dp(12) + wide; rightMargin = e.right + dp(12) + wide; bottomMargin = low }; dock.requestLayout(); (now.layoutParams as FrameLayout.LayoutParams).bottomMargin = low + dp(88); foot() }
    /** With the keyboard up there is no room for the player. */
    private fun foot() { val on = r?.let { it.sound && it.rows.isNotEmpty() } == true && edge.keys == 0; dock.here = on; flow.setPadding(edge.left, 0, edge.right, if (edge.keys > 0) edge.keys + dp(16) else edge.bottom + dp(if (on) 116 else 32)) }
    /** The block of colour goes up with the list until a bar of it is left, with the name and the two sides on it. */
    private fun lift() {
        val v = crown; val up = flow.gone(); val room = ((v?.height ?: 0) - flow.stickAt).toFloat(); val t = if (room <= 0) 0f else ((up - room + dp(64)) / act.px(48)).coerceIn(0f, 1f); val find = seekBar.here
        slim.here = !find && t > .02f; slim.alpha = ((t - .4f) / .6f).coerceIn(0f, 1f); plain.here = !find && t < .98f; plain.alpha = 1 - (t / .6f).coerceIn(0f, 1f); lens.here = tab == 1 && !bar.large; small.alpha = if (bar.large) 0f else 1f
        val dye = look.dye(tone); val whole = find || up >= room; barGround.setColor(dye); val k = if (whole) px(24) else 0f; barGround.cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, k, k, k, k); if (up in 0..(v?.height ?: 0)) v?.slide(up.toFloat(), room)
    }
    private fun px(v: Number) = act.px(v)
    private var tone = 1

    override fun shown() { Desk.does { app.store.seen(cid) }; act.getSystemService(android.app.NotificationManager::class.java).cancel(1_000 + (cid % 100_000).toInt()); beat.run() }
    override fun hidden() { player.pause(); view.removeCallbacks(beat) }
    override fun gone() = player.close()
    override fun back(): Boolean { if (seekBar.here) { seek(false); return true }; if (from >= 0) { val t = from; from = -1; turn(t); return true }; if (only != -1) { person(-1); return true }; return false }
    /** The side a tap on a line of the notes left from. */
    private var from = -1

    // Reading

    override fun refresh() = load({
        val s = app.store; val c = s.call(cid); if (c == null) null else {
            val b = app.bench; val rows = s.rows(cid).filter { !it.text.isNullOrBlank() }; val sound = s.sound(cid).exists(); if (r == null && sound) player.warm()
            val n = if (c.title != null || c.stage == com.jubayed.baithak.data.Stage.NOTES) s.notes(cid) else null
            Read(c, n, s.tasks(cid), s.before(c), rows, s.lanes(cid), s.marks(cid), s.jots(cid), Tell.stage(act, c, b), Tell.anew(act, c, b), n?.takeIf { c.title != null }?.let { Tell.by(act, it, b) }, b.doing?.takeIf { it.call == cid }?.share, sound, c.name?.let { n -> s.count(n) - 1 } ?: 0, s.inIt(cid))
        }
    }) { x -> if (x == null) { if (stage.top === this) act.back() } else { val fresh = r == null; r = x; hues = Hue.all(x.call); tone = Hue.of(x.call); if (only > 0 && x.rows.none { it.voice == only }) only = -1; foot(); gaps(x); draw(); if (fresh) begin() } }
    private fun gaps(x: Read) { val g = ArrayList<LongRange>(); var end = 0L; for (w in x.rows) { if (w.from - end > 1_500) g += end + 350..w.from - 250; end = maxOf(end, w.to) }; player.gaps = g }
    /** The place that was asked for when the page was opened. */
    private fun begin() { val to = row ?: said?.let { rows.getOrNull(it)?.id }; find?.let { q -> find = null; seekBar.here = true; lift(); field.setText(q); field.setSelection(q.length) }; if (to != null) { flow.index("r$to").let { i -> if (i >= 0) flow.jump(i, edge.top + dp(150)) }; rows.firstOrNull { it.id == to }?.let { cue(it.from); flow.each { c, v -> if (c.id == "r$to") (v as SaidRow).flash() } } }; row = null; said = null }

    private fun label(voice: Int) = r?.call?.let { Tell.label(act, it, voice) }
    /** Whose a task is. */
    private fun voice(t: Task): Int = when (t.owner) { Owner.ME, Owner.BOTH -> 0; else -> r!!.call.people.entries.firstOrNull { e -> t.ownerName != null && (e.value == t.ownerName || e.value.substringBefore(' ') == t.ownerName!!.substringBefore(' ')) }?.key ?: if (r!!.call.voices > 1) -1 else 1 }
    private fun by(l: Line): Int = l.from.firstNotNullOfOrNull { rows.getOrNull(it) }?.voice?.takeIf { r?.call?.flat != true } ?: -1
    /** When it was said, for the end of a line. */
    private fun at(l: Line): String? = l.from.firstNotNullOfOrNull { rows.getOrNull(it) }?.let { Said.clock(it.from) }

    // Drawing

    private fun draw() {
        val x = r ?: return; val c = x.call; val out = ArrayList<Cell>(); val name = Tell.name(act, c); small.say(name); sides.choose(tab)
        val under = listOf(Tell.up(Said.day(c.day, LocalDate.now())) + ", " + Tell.time(act, c.info.began.toLocalTime()), Said.long(c.ms)).joinToString("  ·  "); val has = x.notes != null || x.rows.isNotEmpty(); val gist = c.gist ?: c.title ?: x.notes?.takeIf { it.told }?.title?.takeIf { it.isNotBlank() } ?: name
        out += Cell("top", "top", listOf(gist, name, under, c.app, tone, has, tab, edge.top), make = { Crown(it, listOf(s(R.string.side_notes), s(R.string.side_words))) { i -> from = -1; if (i != tab) turn(i) } }) { v -> v as Crown; crown = v; v.show(edge.top + dp(56), look.dye(tone), c.app, name, under, gist); v.sides.here = has; v.sides.choose(tab); v.gist.tap { rename() }; v.who.tap { if (c.name != null) act.go(PersonPage(act, c.name)) else who(1) }; v.post { lift() } }
        if (Live.again == cid) out += Cell("again", "again", 0, make = { StateCard(it).apply { pad(12, 14, 12, 0) } }) { v -> (v as StateCard).show(s(R.string.again_title), s(R.string.again_text), s(R.string.again_yes)) { CallService.start(act, CallService.YES) } }
        x.stage?.let { t -> out += stageCell(t, x) }; x.anew?.let { t -> out += Cell("anew", "anew", listOf(t, x.share, hold(x)?.first), make = { AnewCard(it) }) { v -> (v as AnewCard).show(t, x.share, hold(x)) } }
        if (c.trouble == Bench.FAILED || c.trouble == Bench.NO_ROOM) out += Cell("ask", "again-notes", c.trouble, make = { AskCard(it).apply { pad(12, 18, 12, 0) } }) { v -> (v as AskCard).show(R.drawable.ic_again, s(R.string.set_brain), s(if (c.trouble == Bench.FAILED) R.string.notes_failed else R.string.notes_room), s(R.string.notes_again)) { again() } }
        if (c.refused) out += Cell("say", "refused", 0, make = { v -> v.line(24, 20, 24, 0) { gravity = Gravity.TOP; put(v.picture(R.drawable.ic_warn, look.soft), 22, 22, r = 12); put(v.words(s(R.string.call_refused, Apps.label(act, c.app ?: "")), Type.SMALL, look.soft), 0, FIT, 1f) } })
        if (tab == 0) notes(out, x) else words(out, x)
        flow.show(out); sound()
    }
    private fun person(v: Int) { only = v; ribbon.only = v; draw() }

    private fun stageCell(t: String, x: Read): Cell { val stuck = x.call.trouble == Bench.NO_MODEL || x.call.trouble == Bench.NO_WORDS; val h = hold(x); return Cell("stage", "stage", listOf(t, x.share, stuck, h?.first), make = { v -> v.column(24, 22, 24, 4) { put(v.words("", Type.STRONG), FILL); put(Seam(v), FILL, t = 8); put(v.button(s(R.string.state_choose)) { act.go(SetupPage(act)) }, t = 14); put(v.button("", Kind.SOFT) {}, t = 14) } }) { v -> v as LinearLayout
        (v.getChildAt(0) as TextView).say(t); (v.getChildAt(1) as Seam).apply { here = x.share != null; show(x.share ?: 0f) }; v.getChildAt(2).here = stuck; held(v.getChildAt(3) as TextView, h) } }
    /** What the owner can do about the work on this call: put it on hold, let it go on, or not wait for the charger. */
    private fun hold(x: Read): Pair<Int, () -> Unit>? { val b = app.bench; val c = x.call; if (c.id == Live.call || c.stage == com.jubayed.baithak.data.Stage.LIVE || x.stage == null && x.anew == null || c.trouble != null) return null
        return if (b.held) R.string.act_resume to { CallService.start(act, CallService.GO) } else if (b.doing?.call == cid) R.string.act_pause to { b.held = true } else if (b.waits(c)) R.string.anew_now to { again() } else null }

    // What came of it

    private fun head(out: ArrayList<Cell>, id: Any, title: String, n: Int = 0, at: Line? = null) { out += Cell("head", id, title to n, make = { Head(it) }) { v -> (v as Head).show(title, n); if (at != null) v.tap("Button") { hear(at) } else v.untap() } }
    private fun notes(out: ArrayList<Cell>, x: Read) {
        val n = x.notes; val c = x.call; val today = LocalDate.now(); val all = only == -1
        if (n != null) {
            // The first sentence stands large at the top already.
            if (all) (if (n.told) n.overview.filter { it.text.trim() != c.gist }.take(6).let { l -> if (l.isEmpty()) l else listOf(l[0].copy(text = l.joinToString(" ") { it.text })) } else n.overview.filter { it.text.trim() != c.gist }.take(3)).forEachIndexed { i, l -> val v = if (n.told) -1 else by(l); val name = if (v > 0 && !c.info.many) null else if (v >= 0) Tell.short(act, c, v) else null; out += Cell("lead", "o$i", listOf(l, name, i), make = { LeadRow(it) }) { w -> (w as LeadRow).show(l.text, name, i == 0); w.tap { hear(l) } } }
            val need = all && !n.told && x.stage == null && app.bench.models.let { m -> m.brain == null && m.offers && m.fetch == null } && !app.prefs.fullerNo
            val offer = { t: Int -> out += Cell("fuller", "fuller", t, make = { AskCard(it) }) { v -> (v as AskCard).apply { pad(12, t, 12, 0) }.show(R.drawable.ic_spark, s(R.string.set_brain), s(R.string.fuller_text, Tell.gb(app.bench.models.offered.bytes)), s(R.string.fuller_get)) { getFuller(act) } }; Unit }
            // Rules can follow a short call. A long one they only skim, so the way to better notes comes first there.
            if (need && c.ms > 480_000) offer(18)
            if (all) { guide(out, n); topics(out, n, x) }
            if (all) lines(out, R.string.call_decided, "d", n.decisions.filter { it.text.trim() != c.gist }, x)
            val jobs = x.jobs.filter { all || voice(it.task) == only || only == 0 && it.task.owner == Owner.BOTH }; val mine = jobs.filter { Tell.mine(it.task) }; val theirs = jobs.filterNot { Tell.mine(it.task) }
            val room = x.stage == null || jobs.isNotEmpty(); val last = mine.isEmpty() && theirs.isNotEmpty()
            val plus = { out += Cell("plus", "plus", 0, make = { v -> v.line(12, 0, 24, 0) { minimumHeight = dp(50); press(); put(v.box { lay(v.picture(R.drawable.ic_add, look.soft), 22, 22, Gravity.CENTER) }, 48, 48); put(v.words(s(R.string.task_add), Type.BODY, look.soft), 0, FIT, 1f, l = 4) } }) { v -> v.tap("Button") { addTask() } }; Unit }
            if (room && (all || only == 0) && !last) { head(out, "h-mine", s(R.string.for_you), mine.count { !it.task.done }); tasks(out, mine, "task", today, false); if (all) plus() }
            if (theirs.isNotEmpty()) { val one = theirs.map { voice(it.task) to Tell.owner(act, it) }.distinct().size == 1 && theirs[0].task.owner != Owner.OTHER; head(out, "h-theirs", if (one) s(R.string.for_them, Tell.owner(act, theirs[0])) else s(R.string.todo_others), theirs.count { !it.task.done }); tasks(out, theirs, "task", today, false, who = !one); if (last && all) plus() }
            if (!all) lines(out, R.string.call_decided, "d", n.decisions, x)
            val facts = n.facts.filter { all || by(it) == only }; val big = if (n.steps.isNotEmpty()) emptyList() else facts.mapNotNull { l -> Figure.of(l.text)?.let { l to it } }.take(8).let { l -> if (l.size < 2) emptyList() else l }; val plainer = facts.filter { l -> big.none { it.first === l } }
            if (facts.isNotEmpty()) { head(out, "h-f", s(if (n.steps.isNotEmpty()) R.string.call_good else R.string.call_facts))
                if (big.isNotEmpty()) out += Cell("tiles", "tiles", big.map { it.first to by(it.first) }, make = { v -> Strip(v).apply { row.pad(12, 0, 4, 0); pad(0, 6, 0, 6) } }) { v -> v as Strip; v.row.removeAllViews(); for ((l, f) in big) v.row.put(FactTile(act).apply { show(f, l.text); tap("Button") { hear(l) } }, 176, FILL, r = 8) }
                plainer.forEachIndexed { i, l -> out += note(l, "f$i", x) } }
            if (all && (n.topics.isNotEmpty() || n.steps.isNotEmpty() || n.chapters.any { it.points.isNotEmpty() })) Unit
            else if (all && n.points.isNotEmpty()) { head(out, "h-points", s(R.string.call_topics)); n.points.forEachIndexed { i, l -> out += note(l, "k$i", x) } }
            else if (!all) { val l = n.people.firstOrNull { it.voice == only }?.points.orEmpty(); if (l.isNotEmpty()) head(out, "h-said", s(R.string.call_said)); l.forEachIndexed { i, a -> out += note(a, "p$only-$i", x) } }
            lines(out, R.string.call_open, "q", n.questions, x); lines(out, R.string.call_risks, "w", n.risks.take(4), x)
            if (need && c.ms <= 480_000) offer(28)
            if (all && x.before.isNotEmpty()) { head(out, "h-before", s(R.string.call_before), x.before.size); tasks(out, x.before.take(5), "before", today, true) }
        }
        if (all && (n != null || x.jots.isNotBlank())) { head(out, "h-jots", s(R.string.call_jots)); out += Cell("jots", "jots", x.jots, make = { v -> v.words("", Type.BODY).apply { pad(24, 8, 24, 8); minHeight = dp(48); press() } }) { w -> (w as TextView).say(x.jots.ifBlank { s(R.string.call_jots_add) }); w.setTextColor(if (x.jots.isBlank()) look.soft else look.ink); w.tap { Sheet.type(stage, s(R.string.call_jots), x.jots, s(R.string.live_jot), many = true) { t -> Desk.does { app.store.jots(cid, t) } } } } }
        if (all && n != null) { val by = x.by; if (by != null) out += Cell("by", "by", listOf(by, x.anew != null), make = { ByRow(it) }) { v -> (v as ByRow).show(by, x.anew == null) { Desk.does { again() } } }; out += Cell("foot", "foot", 0, make = { v -> v.words(s(R.string.notes_foot), Type.SMALL, look.soft).pad(24, 14, 24, 12) }) }
        if (n == null && x.stage == null) out += Cell("foot", "none", 0, make = { v -> v.words(s(R.string.stage_empty), Type.BODY, look.soft).pad(24, 28, 24, 8) })
    }
    /** How something is done, as it was shown in the call: a document to work from, so all of it stands open, in the order somebody needs it. */
    private fun guide(out: ArrayList<Cell>, n: CallNotes) {
        if (n.tools.isNotEmpty()) { head(out, "h-tools", s(R.string.call_tools)); out += Cell("tools", "tools", n.tools, make = { ToolCard(it) }) { v -> (v as ToolCard).show(n.tools, { hear(it.from) }) { act.copy(it) } } }
        if (n.needs.isNotEmpty()) { head(out, "h-needs", s(R.string.call_needs)); n.needs.forEachIndexed { i, l -> out += Cell("needs", "n$i", l, make = { PlainRow(it) }) { v -> (v as PlainRow).show(l.text); v.tap { hear(l) } } } }
        if (n.steps.isNotEmpty()) {
            head(out, "h-steps", s(R.string.call_steps), n.steps.size)
            // The whole on one look first: what there is to do, in order. A tap goes to that step.
            if (n.steps.size > 4) out += Cell("plan", "plan", n.steps.map { it.title }, make = { PlanCard(it) }) { v -> (v as PlanCard).show(n.steps.map { it.title }) { i -> val k = flow.index("s$i"); if (k >= 0) flow.bring(k, flow.stickAt + dp(60)) } }
            for ((k, t) in n.steps.withIndex()) out += Cell("step", "s$k", listOf(t, k), make = { StepCard(it) }) { v -> (v as StepCard).show(k + 1, t, ::hear) { act.copy(it) } }
        }
        if (n.troubles.isNotEmpty()) { head(out, "h-troubles", s(R.string.call_troubles)); n.troubles.forEachIndexed { i, t -> out += Cell("trouble", "x$i", t, make = { TroubleCard(it) }) { v -> (v as TroubleCard).show(t) { hear(t.from) } } } }
    }
    private fun lines(out: ArrayList<Cell>, title: Int, id: String, of: List<Line>, x: Read) { val l = of.filter { only == -1 || by(it) == only }; if (l.isEmpty()) return; head(out, "h-$id", s(title)); l.forEachIndexed { i, a -> out += note(a, "$id$i", x) } }
    /** Which topics show their points. A short list stands open; of a long one the results come first, and a tap opens the rest. */
    private var open: Set<Int>? = null
    /** The main things, each with what came of it. This is what most calls are opened for, so it stands above everything that was only picked out. */
    private fun topics(out: ArrayList<Cell>, n: CallNotes, x: Read) {
        val l = n.topics.ifEmpty { if (n.steps.isNotEmpty()) emptyList() else n.chapters.filter { it.points.isNotEmpty() }.map { com.jubayed.baithak.core.Topic(it.title, "", it.points, it.toMs - it.fromMs) } }; if (l.isEmpty()) return
        val wide = l.all { it.result.isEmpty() } || l.size <= 3 || n.steps.isNotEmpty(); val on = open ?: if (wide) l.indices.toSet() else emptySet(); val any = on.size == l.size
        out += Cell("topics", "h-topics", listOf(l.size, x.stage != null, any), make = { v -> v.line(0, 0, 12, 0) { gravity = Gravity.BOTTOM; if (large) orientation = LinearLayout.VERTICAL; if (large) put(Head(v), FILL) else put(Head(v), 0, FIT, 1f); put(v.words("", Type.LABEL, look.soft).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = dp(44); pad(12, 0); press(null, 14, give = .04f) }, l = if (large) 12 else 0) } }) { v -> v as LinearLayout; (v.getChildAt(0) as Head).show(s(if (x.stage != null) R.string.call_main_sofar else if (n.steps.isNotEmpty()) R.string.call_also else R.string.call_main), l.size); (v.getChildAt(1) as TextView).apply { say(s(if (any) R.string.topics_shut else R.string.topics_open)); tap("Button") { open = if (any) emptySet() else l.indices.toSet(); draw() } } }
        for ((k, t) in l.withIndex()) out += Cell("topic", "t$k", listOf(t, k in on, k), make = { TopicCard(it) }) { v -> (v as TopicCard).show(k + 1, t, k in on, { open = if (k in on) on - k else on + k; draw() }) { hear(it) } }
    }
    private fun tasks(out: ArrayList<Cell>, jobs: List<Job>, kind: String, today: LocalDate, old: Boolean, who: Boolean = old) = jobs.forEach { j -> val v = if (old) Tell.hue(j) else hue(voice(j.task)); out += Cell("job", kind to j.id, listOf(j, today, v, who), make = { TaskRow(it) }) { w -> (w as TaskRow).apply { show(j, today, v, who = who && !Tell.mine(j.task)); ticked = { a, on -> tickTask(act, a, on) }; val sheet = { a: Job -> taskSheet(act, a, if (old || a.task.from.isEmpty()) null else ({ hear(a.task.from) })) }; open = { sheet(it) }; held = { sheet(it) } } } }
    /** One line of the notes: whoever said it in front, and when at the end. */
    /** What the rules picked stands in the words of whoever said it. What the model wrote is nobody's sentence, so no name stands in front of it. */
    private fun note(l: Line, id: String, x: Read): Cell { val v = by(l); val name = if (v >= 0 && only == -1 && x.notes?.told != true) Tell.short(act, x.call, v) else null; val day = l.on?.let { Tell.up(Tell.day(act, it, null)) }; val at = at(l); return Cell("note", id, listOf(l, name, day, at, hue(v)), make = { NoteRow(it) }) { w -> (w as NoteRow).show(l.text, name, day ?: "", at, hue(v)); w.tap { hear(l) } } }
    private fun addTask() = Sheet.type(stage, s(R.string.task_new), hint = s(R.string.task_new_hint)) { t -> if (t.isNotEmpty()) { val due = com.jubayed.baithak.core.Dates(java.time.LocalDateTime.now()).first(t); Desk.does { app.store.add(cid, Task(Owner.ME, t, emptyList(), due)) } } }

    // What was said

    private fun words(out: ArrayList<Cell>, x: Read) {
        val c = x.call; val parts = x.notes?.chapters.orEmpty().takeIf { it.size > 1 }.orEmpty(); var part = 0; var last: Row? = null; val q = if (seekBar.here) field.text.toString().trim() else ""
        out += Cell("room", "room", 0, make = { View(it).apply { layoutParams = ViewGroup.LayoutParams(FILL, dp(10)) } })
        for ((i, w) in x.rows.withIndex()) {
            if (part < parts.size && i >= parts[part].first) { val p = parts[part]; if (only == -1) { out += Cell("chapter", "c$part", p.title, make = { v -> v.box { pad(24, 20, 24, 8); lay(v.words("", Type.LABEL).heading().apply { gravity = Gravity.CENTER; pad(14, 7); background = round(look.card, act.px(12)) }, FIT, FIT, Gravity.CENTER) } }) { ((it as FrameLayout).getChildAt(0) as TextView).say(p.title) }; last = null }; part++ }
            if (only != -1 && w.voice != only) { continue }
            // A name stands where the voice changes, and again after a while of the same one.
            val fresh = last == null || last.voice != w.voice || w.from - last.to > 20_000; last = w; val name = label(w.voice); val ends = x.rows.getOrNull(i + 1).let { it == null || it.voice != w.voice || it.from - w.to > 20_000 }
            out += Cell("said", "r${w.id}", listOf(w, fresh, ends, name, w.voice in c.guessed, q, hue(w.voice)), make = { SaidRow(it) }) { v -> (v as SaidRow).show(w, if (w.voice in c.guessed) "$name?" else name, hue(w.voice), fresh, ends, q); v.lit(lit == w.id, word); v.hear = { ms -> tapped(w, ms) }; v.hold { rowSheet(c, w) }; v.over.apply { if (w.voice != 0 && !c.flat) tap("Button") { who(w.voice) } else untap() } }
        }
        if (x.rows.isEmpty()) out += Cell("foot", "quiet", 0, make = { v -> v.words(s(R.string.words_none), Type.BODY, look.soft).pad(24, 28, 24, 8) })
    }

    private val places = arrayOfNulls<Pair<Any, Int>>(2)
    private fun turn(to: Int, still: Boolean = false) {
        if (to == tab) return; val high = flow.gone() > (crown?.height ?: 0) - flow.stickAt; places[tab] = flow.place(); tab = to; draw(); lift(); if (still || !high) return
        val p = places[to]?.takeIf { flow.index(it.first) > 0 }; if (p != null) flow.jump(flow.index(p.first), p.second) else flow.jump(1, flow.stickAt)
    }

    /** From a line of the notes to where it was said. The sound waits there; it does not begin by itself. */
    private fun hear(l: Line) = hear(l.from)
    private fun hear(of: List<Int>) { of.firstNotNullOfOrNull { rows.getOrNull(it) }?.let(::jump) }
    private fun jump(w: Row) { if (only != -1 && w.voice != only) { only = -1; ribbon.only = -1 }; val side = tab; turn(1, still = true); if (side == 0) from = 0; draw(); val i = flow.index("r${w.id}"); if (i < 0) return; flow.jump(i, flow.stickAt + dp(110)); (flow.view("r${w.id}") as? SaidRow)?.flash(); cue(w.from) }
    private fun cue(ms: Long) { if (!player.playing && r?.sound == true) { player.seek(ms); ribbon.at = ms; time(ms) } }
    /** Where the finger let go of the ribbon: the words of that moment, when it is the words that are in view. */
    private fun place(ms: Long) { if (tab == 1) rows.getOrNull(maxOf(0, rows.indexOfLast { it.from <= ms }))?.let(::jump) }
    private fun tapped(w: Row, ms: Long) { stage.keysAway(); if (r?.sound != true) return; if (player.playing && lit == w.id && ms <= w.from) { player.pause(); return }; follows = true; player.play(maxOf(0, ms - 60)) }

    // The sound

    private var follows = true; private var lit = -1L; private var word = -1
    private val beat = object : Runnable { override fun run() { view.removeCallbacks(this); if (player.playing) { player.follow(); sound() }; view.postDelayed(this, if (player.playing) 40 else 250) } }
    private fun time(ms: Long) { val all = r?.call?.ms ?: 0; clock.say(Said.clock(ms.coerceIn(0, all))); rest.say(Said.clock(all)); part.say(r?.notes?.chapters?.takeIf { it.size > 1 }?.lastOrNull { it.fromMs <= ms }?.title ?: "") }
    /** Everything that goes with the sound: the needle, the clock, and the word that is being said. */
    private fun sound() {
        val x = r ?: return; val on = player.playing; val at = player.at; ribbon.show(x.lanes, x.call.ms, x.call.flat && x.call.voices < 2, x.marks, hues); if (!ribbon.held) { ribbon.at = maxOf(0, at); time(maxOf(0, at)) }
        if (play.tag != on) { play.tag = on; play.setImageResource(if (on) R.drawable.ic_pause else R.drawable.ic_play); play.contentDescription = s(if (on) R.string.pause else R.string.play); view.keepScreenOn = on; beside() }
        val w = if (on) x.rows.lastOrNull { it.from <= at + 120 }?.takeIf { at < it.to + 1_500 } else null; val k = w?.let { a -> starts(a).let { l -> if (l.isEmpty()) -1 else l.indexOfLast { a.from + it <= at + 60 }.coerceAtLeast(0) } } ?: -1
        val was = lit; val now = w?.id ?: -1L; if (now == was && k == word) return; lit = now; word = k
        if (now != was) (flow.view("r$was") as? SaidRow)?.lit(false, -1); (flow.view("r$now") as? SaidRow)?.lit(true, k)
        if (now != was && now != -1L && follows && tab == 1) { val i = flow.index("r$now"); val v = flow.view("r$now"); val low = flow.height - flow.paddingBottom; if (i >= 0 && (v == null || v.bottom > low - dp(40) || v.top < flow.stickAt + dp(60))) flow.bring(i, flow.stickAt + dp(120)) }
    }
    private val read = HashMap<Long, IntArray>()
    private fun starts(w: Row): IntArray = read.getOrPut(w.id) { WordTimes.read(w.starts) }
    /** The way back to what is being said, once the reader has gone elsewhere. */
    private fun beside() { val on = player.playing && !follows && tab == 1; if (now.here != on) { now.here = on; if (on) now.arrive(rise = 10f) } }
    private fun speeds() = Sheet.show(stage) {
        title(s(R.string.play_speed)); val all = listOf(.8f, 1f, 1.25f, 1.5f, 2f); body.put(Pick(act, all.map(::times), all.indexOf(player.speed)) { i -> player.pace(all[i]); pace.say(times(all[i])) }, FILL, l = 20, r = 20, t = 8, b = 12)
        body.put(act.line(24, 4, 18, 4) { put(act.column { put(act.words(s(R.string.play_skip)), FILL); put(act.words(s(R.string.play_skip_why), Type.SMALL, act.look.soft), FILL, t = 2) }, 0, FIT, 1f, r = 12); val sw = put(Switch(act, player.skips) { player.skips = it }); tap { sw.flip() } }, FILL)
    }
    private fun times(v: Float) = (if (v % 1 == 0f) "${v.toInt()}" else "$v") + "×"

    // Finding a word in this call

    private var hits: List<Long> = emptyList(); private var hit = -1
    private fun seek(on: Boolean) { seekBar.here = on; lift(); if (on) { if (tab == 0) turn(1); stage.keysFor(field) } else { stage.keysAway(); field.setText(""); hits = emptyList(); draw() } }
    private fun look4() { val q = field.text.toString().trim(); hits = if (q.isEmpty()) emptyList() else rows.filter { (only == -1 || it.voice == only) && it.text!!.contains(q, true) }.map { it.id }; hit = -1; count.say(if (q.isEmpty()) "" else if (hits.isEmpty()) s(R.string.find_none) else "${hits.size}"); if (tab == 0 && q.isNotEmpty()) turn(1); draw(); if (hits.isNotEmpty()) { val here = flow.place()?.let { flow.index(it.first) } ?: 0; hit = hits.indexOfFirst { flow.index("r$it") >= here }.coerceAtLeast(0) - 1; hop(1) } }
    private fun hop(by: Int) { if (hits.isEmpty()) return; hit = (hit + by).mod(hits.size); count.say(s(R.string.find_at, hit + 1, hits.size)); val i = flow.index("r${hits[hit]}"); if (i >= 0) flow.bring(i, flow.stickAt + dp(110)) { (flow.view("r${hits.getOrNull(hit)}") as? SaidRow)?.flash() } }

    // Who it was

    /** Gives a voice its name: one met before with a tap, or a new one typed. A piece of what they said, and their voice, help to know them. */
    private fun who(voice: Int) = Desk.read({ r?.call?.let { app.store.met(it) } ?: emptyList() }) { met ->
        val x = r ?: return@read; val c = x.call; val old = c.people[voice] ?: ""; val guess = voice in c.guessed; val several = c.voices > 1
        fun take(name: String) { Desk.does { if (several) app.store.call(cid, voice, name) else app.store.name(cid, name, c.group); again() }; if (name.isNotBlank()) stage.say(s(R.string.who_named, name.trim())) }
        val taken = c.people.filterKeys { it != voice && it !in c.guessed }.values; val names = (listOfNotNull(old.takeIf { guess }) + taken + met).distinctBy { it.lowercase() }.filter { guess || !it.equals(old, true) }.take(8)
        val sample = x.rows.filter { it.voice == voice }.maxByOrNull { minOf(it.text!!.length, 160) * 10L - it.from / 60_000 }
        Sheet.show(stage) {
            title(s(R.string.who_title)); if (sample != null) { val t = sample.text!!; text("“" + (if (t.length > 130) t.take(130).substringBeforeLast(' ') + "…" else t) + "”"); if (x.sound) row(R.drawable.ic_play, s(R.string.who_hear), stays = true) { follows = false; player.play(sample.from) } }
            if (names.isNotEmpty()) body.put(Strip(act) { for (n in names) put(Chip(act, low = true).apply { show(n, hue = Hue.of(n)); tap("Button") { close { take(n) } } }, r = 8) }, FILL, t = 6, b = 8)
            val f = field(s(R.string.who_hint), if (guess) "" else old.ifEmpty { if (several) "" else c.name ?: "" }) { t -> close { take(t) } }
            if (several) text(s(R.string.who_same)); if (several && x.rows.none { it.voice == 0 }) row(R.drawable.ic_person, s(R.string.who_me)) { Desk.does { app.store.mine(cid, voice); again() } }
            feet(s(R.string.save)) { val t = f.text.toString().trim(); close { take(t) }; true }; dropped = { player.pause() }
        }
    }
    /** One stretch that went to the wrong person. */
    private fun other(c: Call, w: Row) = Sheet.show(stage) {
        val known = rows.map { it.voice }.distinct().sorted(); val fresh = maxOf(1, known.max()) + 1; title(s(R.string.said_who)); text(s(R.string.said_who_why))
        for (v in (listOf(0) + known).distinct().filter { it != w.voice } + fresh) row(0, if (v == fresh) s(R.string.who_new) else Tell.label(act, c, v) ?: s(R.string.speaker_n, v)) { Desk.read({ app.store.give(w.id, v); app.store.flat(cid, false); if (v == fresh || c.voices < 2) app.store.voices(cid, maxOf(c.voices, if (v == fresh) fresh else 1, known.max())); again() }) { refresh(); if (v == fresh) who(fresh) } }
    }
    private fun rowSheet(c: Call, w: Row) = Sheet.show(stage) {
        val t = w.text!!; text("“" + (if (t.length > 160) t.take(160).substringBeforeLast(' ') + "…" else t) + "”", act.look.ink)
        row(R.drawable.ic_edit, s(R.string.said_fix), s(R.string.said_fix_why)) { Sheet.type(stage, s(R.string.said_fix), t, many = true) { n -> if (n.isNotEmpty() && n != t) Desk.does { app.store.learn(Fixes.learn(t, n)); app.store.words(w.id, n, WordTimes.write(WordTimes.fit(WordTimes.split(t), WordTimes.read(w.starts), n, (w.to - w.from).toInt()))); again() } } }
        row(R.drawable.ic_todo, s(R.string.said_task)) { Desk.does { app.store.add(cid, Task(if (w.voice == 0) Owner.ME else if (c.flat) Owner.OTHER else Owner.THEM, t, listOf(rows.indexOfFirst { it.id == w.id }), com.jubayed.baithak.core.Dates(c.info.began).first(t), ownerName = if (c.voices > 1 && w.voice > 0) c.info.name(w.voice) else null)) }; stage.say(s(R.string.said_task_done)) }
        if (!c.flat || c.voices > 1) row(R.drawable.ic_swap, s(R.string.said_who)) { other(c, w) }
        row(R.drawable.ic_copy, s(R.string.copy)) { act.copy(t) }
    }

    /** Who was in this call: with their names known, every voice that is told apart gets one of them to choose from. */
    private fun whoIsIn() = whoSheet(act, cid) { if (r?.call?.stage == com.jubayed.baithak.data.Stage.READY) again() }

    // What can be done with the whole

    private fun again() { com.jubayed.baithak.App.main.post { com.jubayed.baithak.App.changed() }; app.bench.again(cid, false); CallService.start(act, CallService.WORK) }
    private fun rename() { val c = r?.call ?: return; if (c.title == null) { who(1); return }; Sheet.type(stage, s(R.string.call_title), c.title) { t -> if (t.isNotEmpty()) Desk.does { app.store.title(cid, t) } } }
    private fun menu() {
        val x = r ?: return; val c = x.call; val s = app.store; val done = c.stage == com.jubayed.baithak.data.Stage.READY
        Sheet.show(stage) {
            row(R.drawable.ic_person, s(if (c.name == null) R.string.call_name_add else R.string.call_name)) { Sheet.type(stage, s(R.string.call_name), c.name ?: "", s(R.string.who_hint)) { n -> Desk.does { s.name(cid, n, c.group); if (done) again() } } }
            if (app.prefs.apart && (c.group || c.voices > 1)) row(R.drawable.ic_people, s(R.string.who_in), if (x.inIt.isEmpty()) s(R.string.who_in_why) else x.inIt.joinToString(", ")) { whoIsIn() }
            if (c.name != null && x.others > 0) row(R.drawable.ic_calls, s(R.string.all_with, c.name)) { act.go(PersonPage(act, c.name)) }
            if (c.title != null) row(R.drawable.ic_edit, s(R.string.call_title)) { rename() }
            if (x.sound && x.stage == null && app.bench.models.let { m -> com.jubayed.baithak.core.speech.SpeechModel.entries.any(m::has) }) row(R.drawable.ic_again, s(R.string.call_hear), s(R.string.call_hear_why)) { player.pause(); app.bench.hearAgain(cid); CallService.start(act, CallService.WORK) }
            else if (done) row(R.drawable.ic_again, s(R.string.call_again), s(R.string.call_again_why)) { Desk.does { again() } }
            if (done && x.sound && app.bench.models.hasVoices && app.prefs.apart) row(R.drawable.ic_people, s(R.string.call_voices), s(R.string.call_voices_why)) { app.bench.voicesAgain(cid); CallService.start(act, CallService.WORK) }
            if (c.source == com.jubayed.baithak.data.Source.MIC && !Live.on && x.stage == null) row(R.drawable.ic_mic, s(R.string.again_mic), s(R.string.again_mic_why)) { act.mic(cid) }
            if (x.sound && done) row(R.drawable.ic_mic, s(R.string.call_no_sound), s(R.string.call_no_sound_why)) { Sheet.ask(stage, s(R.string.call_no_sound), s(R.string.call_no_sound_why), s(R.string.delete)) { player.close(); Desk.does { s.sound(cid).delete(); com.jubayed.baithak.App.changed() } } }
            row(R.drawable.ic_bin, s(R.string.call_delete), bad = true) { player.pause(); from = -1; only = -1; if (stage.top === this@CallPage) act.back(); dropCall(act, cid) }
        }
    }
    private fun share() {
        val x = r ?: return; val c = x.call; val n = x.notes; if (n == null && x.rows.isEmpty()) return
        Sheet.show(stage) {
            title(s(R.string.share)); fun <T> make(make: () -> T, then: (T) -> Unit) = Desk.read(make, then)
            val said = { app.store.transcript(cid) }
            if (n != null) {
                val whole = x.stage == null; if (!whole) text(s(R.string.share_part)); fun pdf() = Paper.make(act, c, n, x.jobs, whole = whole)
                row(R.drawable.ic_get, s(R.string.save_pdf), s(R.string.save_pdf_why)) { make({ runCatching { Paper.keep(act, pdf()) }.getOrNull() }) { u -> if (u == null) stage.say(s(R.string.share_failed)) else stage.say(s(R.string.saved_pdf), s(R.string.saved_open)) { if (!Paper.open(act, u, "application/pdf")) stage.say(s(R.string.saved_none)) } } }
                row(R.drawable.ic_page, s(R.string.share_pdf), s(R.string.share_pdf_why)) { make({ runCatching { pdf() }.getOrNull() }) { f -> if (f == null) stage.say(s(R.string.share_failed)) else Paper.send(act, f) } }
                row(R.drawable.ic_share, s(R.string.share_notes)) { make({ Share.text(c.info, n) }) { act.send(it) } }
                row(R.drawable.ic_file, s(R.string.share_with)) { make({ Share.text(c.info, n, said()) }) { act.send(it) } }; row(R.drawable.ic_copy, s(R.string.share_copy)) { make({ Share.text(c.info, n) }) { act.copy(it) } } }
            if (x.rows.isNotEmpty()) row(R.drawable.ic_quote, s(R.string.share_all)) { act.send(x.rows.joinToString("\n") { "[${Said.clock(it.from)}] " + (label(it.voice)?.let { n -> "$n: " } ?: "") + it.text }) }
            if (x.sound) row(R.drawable.ic_mic, s(R.string.share_sound), s(R.string.share_sound_why)) { make({ runCatching { Paper.sound(act, c, app.store.sound(cid)) }.getOrNull() }) { f -> if (f == null) stage.say(s(R.string.share_failed)) else Paper.send(act, f) } }
        }
    }
}

/** The top of a call: a block of that person's colour with who it was, what it came to in one sentence, and the two sides to look at. */
@SuppressLint("ViewConstructor")
class Crown(c: Context, names: List<String>, turn: (Int) -> Unit) : LinearLayout(c), Broad {
    private val app = AppIcon(c, 24); private lateinit var name: TextView; private lateinit var under: TextView; val gist: TextView; val sides = Pills(c, names, 0, block = true, pick = turn); val who: LinearLayout; private val shape = android.graphics.drawable.GradientDrawable().apply { val r = c.px(BLOCK); cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r) }
    /** Whatever stands above the sentence. */
    init {
        orientation = VERTICAL; background = shape
        who = put(c.line(16, 6, 16, 6) { press(null, SMALL, Look.INK); put(app, r = 10); name = put(c.words("", Type.STRONG, Look.INK, 1), FIT, FIT); if (!this@Crown.large) under = put(c.words("", Type.SMALL, Look.INK.at(.72f), 1), 0, FIT, 1f, l = 10) }, FILL, l = 8, r = 8)
        if (large) under = put(c.words("", Type.SMALL, Look.INK.at(.72f)), FILL, l = 24, r = 24, b = 6)
        gist = put(c.words("", Type.HERO, Look.INK).heading(), FILL, l = 24, r = 24, t = 6); put(sides, l = 24, r = 24, t = 13, b = 14)
    }
    fun show(top: Int, dye: Int, a: String?, n: String, s: String, g: String) { shape.setColor(dye); app.show(a); name.say(n); under.say(s); gist.say(g); gist.type(if (g.length > 105) Type.LESS else if (g.length > 40 || large) Type.TITLE else Type.HERO); val wide = maxOf(0, (resources.displayMetrics.widthPixels - dp(680)) / 2); if (paddingTop != top || paddingLeft != wide) setPadding(wide, top, wide, 0) }
    /** A long name gives way, never the day beside it. */
    override fun onMeasure(w: Int, h: Int) { val room = MeasureSpec.getSize(w) - dp(16 + 32 + 34 + 10) - (if (large) 0 else under.paint.measureText(under.text.toString()).toInt()) - dp(4); val m = maxOf(room, dp(96)); if (name.maxWidth != m) name.maxWidth = m; super.onMeasure(w, h) }
    /** What stands on it fades before the bar takes its place. */
    fun slide(up: Float, room: Float) { val a = if (room <= 0) 1f else (1 - (up - room * .35f) / (room * .5f)).coerceIn(0f, 1f); gist.alpha = a; who.alpha = (1 - up / (room * .4f)).coerceIn(0f, 1f); sides.alpha = (1 - (up - room + px(70)) / px(40)).coerceIn(0f, 1f) }
}

/** A sentence of the summary beyond the first. */
class LeadRow(c: Context) : TextView(c) {
    init { type(Type.LEAD); setTextColor(c.look.ink); press() }
    fun show(s: String, who: String?, first: Boolean) { pad(24, if (first) 24 else 6, 24, 6); text = named(context, who, s) }
}
/** A button that stands there only while there is something to do with it. */
private fun held(b: TextView, does: Pair<Int, () -> Unit>?) { b.here = does != null; if (does != null) { b.say(b.context.getString(does.first)); b.setOnClickListener { it.tick(); does.second() } } }
/** How far newer notes are, above the ones that can be read until then. */
class AnewCard(c: Context) : FrameLayout(c) {
    private lateinit var text: TextView; private lateinit var go: TextView; private val seam = Seam(c)
    init { pad(12, 16, 12, 0); lay(c.column(20, 16, 20, 14) { background = round(c.look.card, px(26)); text = put(c.words("", Type.STRONG), FILL); put(seam, FILL, t = 8); put(c.words(c.getString(R.string.anew_text), Type.SMALL, c.look.soft), FILL, t = 6); go = put(c.button("", Kind.SOFT) {}, t = 12) }, FILL, FIT) }
    fun show(s: String, share: Float?, does: Pair<Int, () -> Unit>?) { text.say(s); seam.here = share != null; seam.show(share ?: 0f); held(go, does) }
}
/** Who wrote these notes and when, with the way to have them written again. */
class ByRow(c: Context) : LinearLayout(c) {
    private val text = c.words("", Type.SMALL, c.look.ink); private val again = c.icon(R.drawable.ic_again, R.string.call_again) {}
    init { gravity = Gravity.CENTER_VERTICAL; pad(24, 34, 16, 0); put(c.tile(R.drawable.ic_spark), r = 14); put(text, 0, FIT, 1f, r = 8); put(again) }
    fun show(s: String, can: Boolean, does: () -> Unit) { text.say(s); again.visibility = if (can) View.VISIBLE else View.INVISIBLE; again.setOnClickListener { it.tick(); does() } }
}
/** One main topic: its name, what came of it, and once it is opened the points, each of which leads to where it was said. */
class TopicCard(c: Context) : FrameLayout(c) {
    private val look = c.look; private lateinit var number: TextView; private lateinit var title: TextView; private lateinit var time: TextView; private lateinit var result: TextView; private lateinit var turn: ImageView; private lateinit var points: LinearLayout
    private val card: LinearLayout = c.column(18, 16, 14, 16) { background = round(look.card, px(24))
        put(c.line { gravity = Gravity.TOP; number = put(c.words("", Type.NAME, look.soft).apply { minWidth = dp(22) }, r = 6); title = put(c.words("", Type.NAME).heading(), 0, FIT, 1f, r = 8); time = put(c.words("", Type.TINY, look.soft, 1), t = 2, r = 4); turn = put(c.picture(R.drawable.ic_down, look.soft), 20, 20, t = 2) }, FILL)
        result = put(c.words("", Type.BODY), FILL, l = 28, r = 10, t = 6); points = put(c.column { }, FILL, l = 18, t = 4) }
    init { pad(12, 5, 12, 5); lay(card, FILL, FIT) }
    fun show(n: Int, t: com.jubayed.baithak.core.Topic, open: Boolean, flip: () -> Unit, hear: (Line) -> Unit) {
        number.say("$n"); title.say(t.title); time.here = t.ms >= 60_000; time.say(Said.long(t.ms)); result.here = t.result.isNotEmpty(); result.say(t.result); turn.rotation = if (open) 180f else 0f
        points.here = open; points.removeAllViews(); val bare = t.result.isEmpty()
        if (open) for (l in t.points) points.put(context.line { gravity = Gravity.TOP; pad(10, 7, 10, 7); press(null, 12, give = .01f); put(View(context).apply { background = round(look.soft, px(3)) }, 5, 5, t = 9, r = 12); put(context.words("", if (bare) Type.BODY else Type.SMALL, if (bare) look.ink else look.ink.at(.82f)).apply { text = coded(context, l.text) }, 0, FIT, 1f); tap("Button") { hear(l) } }, FILL)
        card.press(round(look.card, px(24)), 24, give = .012f); card.tap("Button") { flip() }; card.contentDescription = listOf("$n", t.title, t.result).filter { it.isNotEmpty() }.joinToString(". ")
    }
}
/** What was between ` marks stands in typewriter letters, so that a command or an address can be told letter by letter, and what was between ** marks in heavier ones. */
fun coded(c: Context, s: String): CharSequence {
    if ('`' !in s && "**" !in s) return s; val out = android.text.SpannableStringBuilder(); var at = 0
    for (m in MARKED.findAll(s)) { out.append(s, at, m.range.first); val a = out.length; val code = m.groupValues[1].isNotEmpty(); out.append(m.groupValues[if (code) 1 else 2].replace("`", "")); out.setSpan(if (code) Typed(c.look.ink.at(.07f)) else Bold(c, 650), a, out.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE); at = m.range.last + 1 }
    return out.append(s.substring(at).replace("**", "").replace("`", ""))
}
private val MARKED = Regex("`([^`]+)`|\\*\\*(.+?)\\*\\*")
/** Typewriter letters on a faint ground, in the size that sits well beside the others. */
class Typed(private val ground: Int) : android.text.style.MetricAffectingSpan() {
    override fun updateDrawState(p: android.text.TextPaint) { updateMeasureState(p); p.bgColor = ground }
    override fun updateMeasureState(p: android.text.TextPaint) { p.typeface = android.graphics.Typeface.MONOSPACE; p.textSize *= .9f; p.letterSpacing = 0f }
}
/** The first thing between ` marks, to be copied with a long press. */
private val TICKED = Regex("`([^`]+)`")
fun typedIn(s: String): String? = TICKED.findAll(s).map { it.groupValues[1] }.maxByOrNull { it.length }

/** A line of the notes with nothing beside it but its mark. */
class PlainRow(c: Context) : LinearLayout(c) {
    private val look = c.look; private val text = c.words("")
    init { gravity = Gravity.TOP; pad(24, 8, 24, 8); press(); put(View(c).apply { background = round(look.soft, px(3)) }, 5, 5, t = 10, r = 14); put(text, 0, FIT, 1f, t = 1) }
    fun show(s: String) { text.text = coded(context, s) }
}

/** One step of the work: its actions one below the other, and in another colour what to watch out for. */
class StepCard(c: Context) : FrameLayout(c) {
    private val look = c.look; private lateinit var number: TextView; private lateinit var title: TextView; private lateinit var does: LinearLayout
    private val card: LinearLayout = c.column(18, 18, 12, 14) { background = round(look.card, px(24))
        put(c.line { gravity = Gravity.TOP; number = put(c.words("", Type.LABEL, look.ground).apply { gravity = Gravity.CENTER; minWidth = dp(26); minHeight = dp(26); background = round(look.ink, px(13)); pad(6, 0, 6, 0) }, r = 12); title = put(c.words("", Type.NAME).heading(), 0, FIT, 1f, t = 2, r = 8) }, FILL)
        does = put(c.column { }, FILL, t = 8) }
    init { pad(12, 5, 12, 5); lay(card, FILL, FIT) }
    fun show(n: Int, t: com.jubayed.baithak.core.Step, hear: (Line) -> Unit, copy: (String) -> Unit) {
        number.say("$n"); number.contentDescription = context.getString(R.string.step_n, n); title.text = coded(context, t.title); does.removeAllViews()
        fun row(l: Line, mark: View, w: Int, warn: Boolean) = does.put(context.line { gravity = Gravity.TOP; pad(2, 6, 8, 6); press(null, 12, give = .01f); put(mark, w, FIT, t = if (warn) 2 else 0, r = 10); put(context.words("", Type.BODY, if (warn) look.ink.at(.86f) else look.ink).apply { text = coded(context, l.text) }, 0, FIT, 1f); tap("Button") { hear(l) }; typedIn(l.text)?.let { x -> hold { copy(x) } } }, FILL)
        fun warn(l: Line) = row(l, context.box { lay(context.picture(R.drawable.ic_warn, look.bad), 18, 18, Gravity.END or Gravity.TOP) }, 26, true)
        var i = 0; for (l in t.does) if (l.text.startsWith("\t! ")) warn(l.copy(text = l.text.substring(3))) else if (l.text.startsWith("\t")) row(l.copy(text = l.text.trim()), context.box { lay(View(context).apply { background = round(look.soft, px(3)) }, 4, 4, Gravity.END or Gravity.TOP).apply { (layoutParams as FrameLayout.LayoutParams).topMargin = dp(9) } }, 44, false) else row(l, context.words("${++i}", Type.TINY, look.soft).apply { gravity = Gravity.END; pad(0, 3, 0, 0) }, 26, false)
        t.mind.forEach(::warn)
    }
}

/** All steps by name, to see the way before going it. */
class PlanCard(c: Context) : FrameLayout(c) {
    private val look = c.look; private val list: LinearLayout = c.column(8, 10, 8, 10) { background = round(look.card, px(24)) }
    init { pad(12, 5, 12, 5); lay(list, FILL, FIT) }
    fun show(l: List<String>, go: (Int) -> Unit) { list.removeAllViews(); l.forEachIndexed { i, t -> list.put(context.line { gravity = Gravity.TOP; pad(10, 7, 10, 7); press(null, 12, give = .01f); put(context.words("${i + 1}", Type.LABEL, look.soft).apply { minWidth = dp(26) }, r = 4, t = 1); put(context.words(t.replace("`", "")), 0, FIT, 1f); tap("Button") { go(i) } }, FILL) } }
}

/** What was used and where it is: the name, the address in typewriter letters, and what for. */
class ToolCard(c: Context) : FrameLayout(c) {
    private val look = c.look; private val list: LinearLayout = c.column(8, 8, 8, 8) { background = round(look.card, px(24)) }
    init { pad(12, 5, 12, 5); lay(list, FILL, FIT) }
    fun show(l: List<com.jubayed.baithak.core.Tool>, hear: (com.jubayed.baithak.core.Tool) -> Unit, copy: (String) -> Unit) {
        list.removeAllViews()
        for ((i, t) in l.withIndex()) {
            if (i > 0) list.put(View(context).apply { setBackgroundColor(look.ink.at(.08f)) }, FILL, 1, l = 12, r = 12)
            val typed = t.where.any { it == '.' || it == '/' } && ' ' !in t.where.trim('`'); val bare = '.' in t.name && ' ' !in t.name
            list.put(context.column(12, 10, 12, 10) { press(null, 14, give = .01f); put(context.words("", Type.STRONG).apply { text = if (bare) coded(context, "`${t.name}`") else t.name.replace("`", "") }, FILL)
                if (t.where.isNotEmpty()) put(context.words("", Type.BODY, look.ink.at(.86f)).apply { text = coded(context, if (typed) "`${t.where.trim('`')}`" else t.where) }, FILL, t = 3)
                if (t.use.isNotEmpty()) put(context.words("", Type.SMALL, look.soft).apply { text = coded(context, t.use) }, FILL, t = 3)
                tap("Button") { hear(t) }; val x = if (typed) t.where.trim('`') else typedIn(t.where) ?: if (bare) t.name else null; if (x != null) hold { copy(x) } }, FILL)
        }
    }
}

/** What can go wrong, and what to do then. */
class TroubleCard(c: Context) : FrameLayout(c) {
    private val look = c.look; private lateinit var sees: TextView; private lateinit var does: TextView
    private val card: LinearLayout = c.line(18, 16, 18, 16) { gravity = Gravity.TOP; put(c.picture(R.drawable.ic_warn, look.bad), 20, 20, t = 1, r = 12); put(c.column { sees = put(c.words("", Type.STRONG), FILL); does = put(c.words(""), FILL, t = 4) }, 0, FIT, 1f) }
    init { pad(12, 5, 12, 5); lay(card, FILL, FIT) }
    fun show(t: com.jubayed.baithak.core.Trouble, hear: () -> Unit) { sees.text = coded(context, t.sees); does.text = coded(context, t.does); card.press(round(look.card, px(24)), 24, give = .012f); card.tap("Button") { hear() } }
}

/** "Leo: the tests are green", with the name in heavier letters. */
fun named(c: Context, who: String?, s: CharSequence): CharSequence { if (who == null) return s; val t = android.text.SpannableStringBuilder("$who: ").append(s); t.setSpan(Bold(c), 0, who.length + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE); return t }

/** The figure that a line is about: money, an amount or a day, to be read at a glance. */
object Figure {
    private const val N = "\\d+(?:[.,]\\d+)*"
    private val ALL = listOf(Regex("[$€£৳]\\s?$N\\s?(?:k|m|bn|million|billion|thousand|lakh|crore)?\\b", RegexOption.IGNORE_CASE), Regex("\\b$N\\s?(?:taka|dollars|euros|rupees|lakh|crore|million|billion|thousand)\\b", RegexOption.IGNORE_CASE), Regex("\\b$N\\s?(?:%|percent\\b|per cent\\b)", RegexOption.IGNORE_CASE),
        Regex("\\b(?:January|February|March|April|May|June|July|August|September|October|November|December|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sep|Oct|Nov|Dec) \\d{1,2}(?:st|nd|rd|th)?\\b"), Regex("\\b\\d{1,2}(?:st|nd|rd|th)? (?:of )?(?:January|February|March|April|May|June|July|August|September|October|November|December)\\b"),
        Regex("\\b\\d{1,2}(?::\\d{2})? ?(?:AM|PM|am|pm)\\b"), Regex("\\b$N\\s?(?:minutes?|mins?|hours?|days?|weeks?|months?|years?|GB|MB|TB|ms|km|kg|people|users|customers|servers|orders|tickets|seats|units|pages|calls)\\b", RegexOption.IGNORE_CASE))
    fun of(s: String): String? = ALL.firstNotNullOfOrNull { it.find(s)?.value?.trim() }?.takeIf { it.length <= 14 }
}
/** One thing worth keeping, with its figure large. */
class FactTile(c: Context) : LinearLayout(c) {
    private val look = c.look; private val big = c.words("", Type.FIGURE, lines = 1); private val text = c.words("", Type.SMALL, look.soft, 4)
    init { orientation = VERTICAL; pad(18, 18, 16, 18); minimumHeight = dp(132); press(round(look.card, px(26)), 26, give = .02f); put(big, FILL); put(text, FILL, t = 8) }
    fun show(f: String, s: String) { big.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, if (f.length > 10) 20f else if (f.length > 7) 24f else 30f); big.say(f); text.say(s) }
}

/** A line of the notes. */
class NoteRow(c: Context) : LinearLayout(c) {
    private val look = c.look; private val face = Face(c, 26); private lateinit var text: TextView; private lateinit var under: TextView; private val time = c.words("", Type.TINY, look.soft, 1)
    init { gravity = Gravity.TOP; pad(24, 8, 24, 8); press(); put(face, r = 14); put(c.column { text = put(c.words(""), FILL); under = put(c.words("", Type.SMALL, look.soft), FILL, t = 2) }, 0, FIT, 1f, t = 1); put(time, l = 14, t = 4) }
    fun words(s: CharSequence) { text.text = s }
    fun show(s: String, who: String?, more: String, at: String?, hue: Int) { face.here = who != null; if (who != null) face.show(who, hue, bare = who.any(Char::isDigit)); text.text = named(context, who, coded(context, s)); under.say(more); under.here = more.isNotEmpty(); time.here = at != null; time.say(at ?: "") }
}
/** Heavier letters of the same family inside a line. */
class Bold(c: Context, weight: Int = 600) : android.text.style.MetricAffectingSpan() { private val face = Letters.of(c, weight); override fun updateDrawState(p: android.text.TextPaint) { p.typeface = face }; override fun updateMeasureState(p: android.text.TextPaint) { p.typeface = face } }

/** A stretch of the talk: the owner's in gold on the right, the others' on the left under their face. */
@SuppressLint("ClickableViewAccessibility")
class SaidRow(c: Context) : LinearLayout(c) {
    private val look = c.look; private lateinit var text: TextView; private lateinit var name: TextView; private val face = Face(c, 24); val over: LinearLayout
    private var row: Row? = null; private var tone = 0; private var ground = 0; private var ink = 0; private var on = false; private var word = -2; private var wash = 0f; private var x = 0f; private var y = 0f; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val shape = android.graphics.Path(); private val box = android.graphics.RectF(); private var mine = false; private var begins = false; private var ends = false; private var said = 0
    /** Told which moment was tapped: that of the word under the finger. */
    var hear: ((Long) -> Unit)? = null
    init {
        orientation = VERTICAL; setWillNotDraw(false); clipChildren = false
        over = put(c.line { minimumHeight = dp(34); put(face, r = 8); name = put(c.words("", Type.LABEL, lines = 1)) }, FIT, FIT, b = 3); text = put(c.words("").apply { pad(15, 10, 15, 11) })
        isClickable = true; isFocusable = true; setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_UP) { x = e.x - text.left; y = e.y - text.top }; false }; tap { row?.let { w -> hear?.invoke(w.from + moment(w)) } }
    }
    private fun moment(w: Row): Long { val l = WordTimes.read(w.starts); if (l.isEmpty() || y < 0 || text.layout == null) return 0; val i = text.getOffsetForPosition(x, y); val n = w.text!!.substring(0, i.coerceIn(0, w.text.length)).count { it == ' ' }; return l[n.coerceIn(0, l.size - 1)].toLong() }
    override fun onMeasure(w: Int, h: Int) { val most = minOf(MeasureSpec.getSize(w) - dp(16 + 16 + 56), dp(520)); if (text.maxWidth != most) { text.maxWidth = most; name.maxWidth = most - dp(40) }; super.onMeasure(w, h) }
    /** [label] is null when nobody knows who is talking; [fresh] is whether to say it here, [last] whether someone else speaks after it. */
    fun show(w: Row, label: String?, hue: Int, fresh: Boolean, last: Boolean, find: String) {
        row = w; val known = label != null; mine = known && w.voice == 0; tone = if (known) look.dye(hue) else look.soft; ground = if (mine) Look.GOLD else look.card; ink = if (mine) Look.INK else look.ink; begins = fresh; ends = last; gravity = if (mine) Gravity.END else Gravity.START
        over.here = known && !mine && fresh; if (known) face.show(label, hue, bare = label!!.any(Char::isDigit)); name.say(label ?: ""); on = false; word = -2; said = w.text!!.length; text.setTextColor(ink)
        val at = Said.clock(w.from); text.setText(SpannableString(w.text + "\u2002" + at).apply { mark(find, ink.at(.2f)); val a = said + 1; setSpan(android.text.style.RelativeSizeSpan(.77f), a, length, 0); setSpan(ForegroundColorSpan(ink.at(if (mine) .62f else .55f)), a, length, 0) }, TextView.BufferType.SPANNABLE); pad(16, if (fresh) (if (mine) 14 else 10) else 4, 16, 0); invalidate()
    }
    /** While it is being said, the words still to come stand back. */
    fun lit(on: Boolean, word: Int) {
        if (on == this.on && word == this.word) return; this.on = on; this.word = word; val t = text.text as? Spannable ?: return; t.getSpans(0, t.length, ToCome::class.java).forEach(t::removeSpan)
        if (on && word >= 0) { var i = 0; repeat(word + 1) { i = t.indexOf(' ', i).let { if (it < 0 || it > said) said else it + 1 } }; if (i < said) t.setSpan(ToCome(ink.at(.42f)), i, said, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }; invalidate()
    }
    private class ToCome(c: Int) : ForegroundColorSpan(c)
    /** Shows where a jump has landed. */
    fun flash() { play(1_500, Ease.IN) { wash = 1 - it; invalidate() } }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onDraw(c: Canvas) {
        box.set(text.left.toFloat(), text.top.toFloat(), text.right.toFloat(), text.bottom.toFloat()); val r = px(20); val s = px(6)
        // A run by one person holds together: the corners between the pieces are small.
        val h = if (begins && mine) r else s; val l = if (ends) r else s; val radii = if (mine) floatArrayOf(r, r, h, h, l, l, r, r) else floatArrayOf(s, s, r, r, r, r, l, l); shape.rewind(); shape.addRoundRect(box, radii, android.graphics.Path.Direction.CW)
        val a = if (isPressed) .08f else 0f; p.style = Paint.Style.FILL; p.color = mix(mix(ground, if (mine) WHITE else tone, wash * .45f), ink, a); c.drawPath(shape, p); if (on) { p.style = Paint.Style.STROKE; p.strokeWidth = px(2); p.color = if (mine) Look.INK else tone; c.drawPath(shape, p) }; super.onDraw(c)
    }
}
/** Marks every place where one of [words] stands. */
fun Spannable.mark(words: String, color: Int) { val w = words.trim().split(' ').filter { it.isNotEmpty() }; if (w.isNotEmpty()) setSpan(Found(w, color), 0, length, 0) }
/** The ground behind the words that were looked for. */
class Found(private val words: List<String>, private val color: Int) : android.text.style.LineBackgroundSpan {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color }
    override fun drawBackground(c: Canvas, t: Paint, left: Int, right: Int, top: Int, base: Int, bottom: Int, s: CharSequence, from: Int, to: Int, n: Int) {
        val size = t.textSize; for (w in words) { var i = s.indexOf(w, 0, ignoreCase = true); while (i in 0 until to) { val a = maxOf(i, from); val e = minOf(i + w.length, to); if (a < e) { val x = left + t.measureText(s, from, a); c.drawRoundRect(x - size * .12f, base - size * .86f, x + t.measureText(s, a, e) + size * .12f, base + size * .28f, size * .22f, size * .22f, p) }; i = s.indexOf(w, i + w.length, ignoreCase = true) } }
    }
}
