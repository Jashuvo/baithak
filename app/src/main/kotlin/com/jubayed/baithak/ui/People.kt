package com.jubayed.baithak.ui

import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.data.CallLine
import com.jubayed.baithak.data.Job
import com.jubayed.baithak.data.Store
import java.time.LocalDate

/** A page with a line at the top and a list under it: back, a name that comes in when the large one has gone up. */
abstract class ListPage(act: MainActivity) : Page(act) {
    protected lateinit var flow: Flow; protected lateinit var bar: LinearLayout; protected lateinit var small: TextView
    protected open val title: CharSequence = ""
    protected open fun LinearLayout.tools() = Unit
    override fun build(): View = act.box {
        flow = lay(Flow(act)); flow.moved = { up -> lift(up) }
        bar = lay(act.line(4, 4, 8, 4) { put(act.icon(R.drawable.ic_back, R.string.back) { act.back() }); small = put(act.words(title, Type.NAME, lines = 1).apply { alpha = 0f; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, 0, FIT, 1f, l = 4); tools() }, FILL, FIT)
    }
    protected open fun lift(up: Int) { small.alpha = ((up - dp(24)) / act.px(36)).coerceIn(0f, 1f); bar.setBackgroundColor(look.ground.at(if (up <= 0) 0f else (up / act.px(24)).coerceIn(0f, 1f))) }
    override fun edges(e: Edges) { bar.setPadding(e.left + dp(4), e.top + dp(4), e.right + dp(8), dp(4)); flow.stickAt = e.top + dp(56); flow.setPadding(e.left, e.top + dp(56), e.right, e.low + dp(32)) }
    protected fun hero(s: CharSequence, under: CharSequence? = null) = Cell("hero", "hero", s to under, make = { c -> c.column(24, 4, 24, 14) { put(c.words("", Type.HERO).heading(), FILL); put(c.words("", Type.BODY, look.soft), FILL, t = 6) } }) { v -> v as LinearLayout; (v.getChildAt(0) as TextView).say(s); (v.getChildAt(1) as TextView).apply { say(under ?: ""); here = under != null } }
}

/** Finds any word said in any call. Before anything is typed, it shows the people. */
class SearchPage(act: MainActivity, private val first: String = "") : ListPage(act) {
    private lateinit var typed: EditText; private var once = false
    override val address: String get() = "search:" + (if (::typed.isInitialized) typed.text.toString() else first)
    override fun build(): View = super.build().also {
        small.here = false; typed = bar.put(act.field(s(R.string.search_hint), first).apply { background = null; pad(4, 0); minHeight = dp(48); imeOptions = EditorInfo.IME_ACTION_SEARCH; setOnEditorActionListener { _, _, _ -> stage.keysAway(); true } }, 0, 48, 1f)
        val clear = bar.put(act.icon(R.drawable.ic_close, R.string.search_clear, look.soft) { typed.setText(""); stage.keysFor(typed) }.apply { here = first.isNotEmpty() }); typed.typed { t -> clear.here = t.isNotEmpty(); view.removeCallbacks(later); view.postDelayed(later, 120) }; flow.taken = { stage.keysAway() }
    }
    private val later = Runnable { refresh() }
    override fun shown() { if (once) return; once = true; if (first.isEmpty()) typed.postDelayed({ if (stage.top === this) stage.keysFor(typed) }, 260) }

    private class Read(val words: String, val found: List<Store.Found>, val people: List<Triple<String, Int, Long>>)
    override fun refresh() { val q = typed.text.toString().trim(); load({ if (q.isEmpty()) Read(q, emptyList(), app.store.people()) else Read(q, app.store.find(q), app.store.people().filter { (n, _, _) -> n.contains(q, true) }) }) { r -> if (r.words == typed.text.toString().trim()) show(r) else refresh() } }

    private fun show(r: Read) {
        val today = LocalDate.now(); val out = ArrayList<Cell>()
        if (r.people.isNotEmpty()) { out += Cell("head", "people", 0, make = { Head(it) }) { (it as Head).show(s(R.string.search_people), top = 10) }; for ((n, k, at) in r.people.take(if (r.words.isEmpty()) 60 else 4)) out += Cell("person", "p$n", Triple(n, k, at), make = { PersonLine(it) }) { v -> (v as PersonLine).show(n, act.resources.getQuantityString(R.plurals.calls, k, k) + "  ·  " + Tell.up(Said.day(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate(), today))); v.tap("Button") { stage.keysAway(); act.go(PersonPage(act, n)) } } }
        for ((c, all) in r.found.groupBy { it.call }) {
            val hits = all.filter { it.row != null || it.job != null }; out += Cell("call", "c${c.id}", listOf(c, r.words), make = { v -> v.line(24, 22, 24, 6) { press(); put(Face(v, 44, badge = true), r = 11); put(v.column { put(v.words("", Type.NAME), FILL); put(v.words("", Type.SMALL, look.soft), FILL, t = 1) }, 0, FIT, 1f) } }) { w -> w as LinearLayout; (w.getChildAt(0) as Face).show(c.name, Hue.of(c), app = c.app, many = c.group || c.voices > 1); val v = w.getChildAt(1) as LinearLayout; (v.getChildAt(0) as TextView).text = lit(c.title ?: Tell.name(act, c), r.words); (v.getChildAt(1) as TextView).text = lit(Tell.name(act, c) + "  ·  " + Tell.up(Said.day(c.day, today)), r.words); w.tap("Button") { stage.keysAway(); act.go(CallPage(act, c.id)) } }
            for ((i, f) in hits.take(4).withIndex()) { val who = f.job?.let { s(R.string.search_task) } ?: Tell.short(act, c, f.voice); val hue = if (c.flat || f.job != null) -1 else Hue.all(c).getOrElse(f.voice) { f.voice }; out += Cell("hit", "c${c.id}-$i", listOf(f, r.words), make = { v -> v.column(79, 5, 24, 5) { press(); put(v.words("", Type.LABEL), FILL); put(v.words("", Type.BODY), FILL) } }) { v -> v as LinearLayout; (v.getChildAt(0) as TextView).apply { say(who ?: ""); here = who != null; setTextColor(if (hue < 0) look.soft else look.name(hue)) }; (v.getChildAt(1) as TextView).text = lit(around(f.text, r.words), r.words); v.tap("Button") { stage.keysAway(); act.go(if (f.row != null) CallPage(act, c.id, row = f.row, find = r.words) else CallPage(act, c.id)) } } }
            if (hits.size > 4) out += Cell("more", "c${c.id}+", hits.size, make = { v -> v.words("", Type.LABEL, look.soft).apply { minHeight = dp(46); gravity = android.view.Gravity.CENTER_VERTICAL; pad(79, 0, 24, 0); press() } }) { v -> (v as TextView).say(s(R.string.search_more, hits.size - 4)); v.tap("Button") { stage.keysAway(); act.go(CallPage(act, c.id, row = hits.firstOrNull { it.row != null }?.row, find = r.words)) } }
        }
        if (out.isEmpty()) out += Cell("none", "none", r.words, make = { v -> v.words("", Type.BODY, look.soft).pad(24, 24, 24, 24) }) { (it as TextView).say(if (r.words.isEmpty()) s(R.string.search_start) else s(R.string.search_none, r.words)) }
        flow.show(out, glide = false)
    }
    /** The part of a long line in which the words stand. */
    private fun around(t: String, words: String): String { if (t.length < 190) return t; val i = words.split(' ').filter { it.isNotEmpty() }.map { t.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: 0; if (i < 120) return t.take(190).substringBeforeLast(' ') + "…"; return "…" + t.substring(t.indexOf(' ', i - 70) + 1).let { if (it.length > 190) it.take(190).substringBeforeLast(' ') + "…" else it } }
    private fun lit(t: String, words: String): CharSequence = if (words.isEmpty()) t else android.text.SpannableString(t).apply { mark(words, Look.GOLD.at(if (look.dark) .38f else .55f)) }
}

/** Someone the owner has talked to, as a line, with what is open between the two. */
class PersonLine(c: android.content.Context) : LinearLayout(c) {
    private val face = Face(c, 50); private lateinit var name: TextView; private lateinit var under: TextView; private val left = Left(c)
    init { gravity = android.view.Gravity.CENTER_VERTICAL; pad(24, 11, 24, 11); press(); put(face, r = 14); put(c.column { name = put(c.words("", Type.NAME, lines = 1), FILL); under = put(c.words("", Type.SMALL, c.look.soft), FILL, t = 1) }, 0, FIT, 1f); put(left, l = 12) }
    fun show(n: String, s: String, mine: Int = 0) { face.show(n, Hue.of(n)); name.say(n); under.say(s); left.show(mine, c().look.thread(0)); contentDescription = listOfNotNull(n, s, if (mine > 0) context.getString(R.string.for_you_n, mine) else null).joinToString(", ") }
    private fun c() = context
}

/** A figure on a block, and what it counts. */
class Tile(c: android.content.Context) : LinearLayout(c) {
    private val look = c.look; private val big = put(c.words("", Type.FIGURE)); private val text = put(c.words("", Type.LABEL), FILL, t = 7); private var ground = 0
    init { orientation = VERTICAL; pad(18, 17, 14, 15) }
    /** [hue]: on that person's colour, or -1 for a plain block. [unit] stands small behind the figure. */
    fun show(n: String, unit: String?, s: String, hue: Int) {
        val g = if (hue < 0) look.card else look.dye(hue); val ink = if (hue < 0) look.ink else Look.INK; if (g != ground) { ground = g; press(round(g, px(28)), 28, ink, give = .03f) }; big.setTextColor(ink); text.setTextColor(if (hue < 0) look.soft else Look.INK)
        big.say(if (unit == null) n else android.text.SpannableStringBuilder(n).append(" $unit").apply { setSpan(android.text.style.RelativeSizeSpan(.52f), n.length, length, 0) }); text.say(s)
    }
}
/** Two of them side by side, as high as the higher one. */
class Tiles(c: android.content.Context) : LinearLayout(c) { val one = Tile(c); val two = Tile(c); init { pad(12, 5, 12, 5); gravity = android.view.Gravity.FILL_VERTICAL; put(one, 0, FILL, 1f, r = 10); put(two, 0, FILL, 1f) } }

/** The head of a person's page: all in their colour, with the face turned round on it. */
class PersonTop(c: android.content.Context) : LinearLayout(c), Broad {
    private val face = Face(c, 72); private lateinit var name: TextView; private lateinit var sum: TextView; private val shape = android.graphics.drawable.GradientDrawable().apply { val r = c.px(BLOCK); cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r) }; private val row: View
    init { orientation = VERTICAL; background = shape; row = put(c.line(24, 4, 24, 22) { put(face, r = 16); put(c.column { name = put(c.words("", Type.TITLE, Look.INK).heading(), FILL); sum = put(c.words("", Type.SMALL, Look.INK.at(.72f)), FILL, t = 3) }, 0, FIT, 1f) }, FILL) }
    fun show(top: Int, n: String, s: String) { shape.setColor(context.look.dye(Hue.of(n))); face.show(n, Hue.of(n), turned = true); name.say(n); sum.say(s); val wide = maxOf(0, (resources.displayMetrics.widthPixels - dp(680)) / 2); if (paddingTop != top || paddingLeft != wide) setPadding(wide, top, wide, 0) }
    fun slide(up: Float, room: Float) { row.alpha = if (room <= 0) 1f else (1 - up / (room * .7f)).coerceIn(0f, 1f) }
}

/** Everything with one person: what is still open between you, what to remember, and every call. Good to read just before the next one. */
class PersonPage(act: MainActivity, private val name: String) : ListPage(act) {
    override val address: String get() = "person:$name"; override val title: CharSequence get() = name
    init { paper = look.dye(Hue.of(name)) }
    private var crown: PersonTop? = null; private var top = 0; private var side = -1; private var all = false
    override fun build(): View = super.build().also { (bar.getChildAt(0) as android.widget.ImageView).ink = Look.INK; small.setTextColor(Look.INK) }
    override fun edges(e: Edges) { super.edges(e); top = e.top + dp(56); flow.setPadding(e.left, 0, e.right, e.low + dp(32)); r?.let(::show) }
    override fun lift(up: Int) { val v = crown; val room = ((v?.height ?: 0) - flow.stickAt).toFloat(); val t = if (room <= 0) 0f else ((up - room + dp(18)) / act.px(18)).coerceIn(0f, 1f); small.alpha = t; bar.setBackgroundColor(look.dye(Hue.of(name)).at(if (room > 0 && up >= room) 1f else 0f)); if (up in 0..(v?.height ?: 0)) v?.slide(up.toFloat(), room) }
    private class Read(val lines: List<CallLine>, val open: List<Job>, val facts: List<Pair<Long, com.jubayed.baithak.core.Line>>, val questions: List<Pair<Long, com.jubayed.baithak.core.Line>>)
    private var r: Read? = null
    override fun refresh() = load({ val l = app.store.lines(name); val n = l.take(6).mapNotNull { x -> app.store.notes(x.call.id)?.let { x.call.id to it } }; Read(l, app.store.openWith(name), n.flatMap { (id, a) -> a.facts.take(4).map { id to it } }.take(8), n.take(1).flatMap { (id, a) -> a.questions.map { id to it } }.take(5)) }) { r = it; show(it) }

    private fun show(r: Read) {
        val today = LocalDate.now(); val out = ArrayList<Cell>(); val hue = Hue.of(name); val said = name.trim().substringBefore(' '); val sum = s(R.string.home_total, act.resources.getQuantityString(R.plurals.calls, r.lines.size, r.lines.size), Said.long(r.lines.sumOf { it.call.ms }))
        out += Cell("top", "top", listOf(name, sum, top), make = { c -> PersonTop(c).also { crown = it } }) { v -> (v as PersonTop).show(top, name, sum); v.post { lift(flow.gone()) } }
        val (mine, theirs) = r.open.partition { Tell.mine(it.task) }
        if (r.open.isNotEmpty()) {
            val at = if (side >= 0) side else if (mine.isNotEmpty()) 0 else 1; val l = if (at == 0) mine else theirs; val most = if (all) l.size else 5
            out += Cell("tiles", "tiles", listOf(mine.size, theirs.size, at), make = { Tiles(it).apply { setPaddingRelative(paddingStart, dp(16), paddingEnd, dp(6)) } }) { v -> v as Tiles
                v.one.show("${mine.size}", null, s(R.string.person_owe, said), if (at == 0) 0 else -1); v.two.show("${theirs.size}", null, s(R.string.person_owes, said), if (at == 1) hue else -1)
                fun turn(i: Int, t: Tile) { t.isSelected = at == i; t.tap("Tab") { if (at != i) { v.tick(); side = i; all = false; show(this.r ?: r) } } }; turn(0, v.one); turn(1, v.two) }
            for (j in l.take(most)) out += Cell("task", j.id, listOf(j, today), make = { TaskRow(it) }) { v -> (v as TaskRow).apply { show(j, today, who = false); ticked = { x, on -> tickTask(act, x, on) }; open = { taskSheet(act, it) }; held = { taskSheet(act, it) } } }
            if (l.size > most) out += Cell("more", "more", l.size, make = { v -> v.words("", Type.LABEL, look.soft).apply { minHeight = dp(48); gravity = android.view.Gravity.CENTER_VERTICAL; pad(64, 0, 24, 0); press() } }) { v -> (v as TextView).say(s(R.string.more_n, l.size - most)); v.tap("Button") { all = true; show(this.r ?: r) } }
            if (l.isEmpty()) out += Cell("say", "clear", at, make = { it.words(s(R.string.person_clear), Type.BODY, look.soft).pad(24, 14, 24, 6) })
        }
        fun lines(id: String, title: Int, l: List<Pair<Long, com.jubayed.baithak.core.Line>>) { if (l.isEmpty()) return; out += Cell("head", id, title, make = { Head(it) }) { (it as Head).show(s(title)) }; l.forEachIndexed { i, (c, x) -> val day = x.on?.let { Tell.up(Tell.day(act, it, null)) } ?: ""; out += Cell("point", "$id$i", listOf(c, x), make = { NoteRow(it) }) { v -> (v as NoteRow).show(x.text, null, day, null, -1); v.tap { act.go(CallPage(act, c, said = x.from.firstOrNull())) } } } }
        lines("ask", R.string.person_ask, r.questions); lines("facts", R.string.call_facts, r.facts)
        out += Cell("head", "calls", r.lines.size, make = { Head(it) }) { (it as Head).show(s(R.string.home_calls), r.lines.size) }
        r.lines.forEach { l -> val stage = Tell.stage(act, l.call, app.bench); out += Cell("with", "c${l.call.id}", listOf(l, stage, today), make = { WithRow(it) }) { v -> (v as WithRow).show(l, stage, today); v.tap { act.go(CallPage(act, l.call.id), v) }; v.hold { callSheet(act, l.call) } } }
        flow.show(out)
    }
}

/** One of the calls with someone: the app it came from, what it came to, and when. */
class WithRow(c: android.content.Context) : LinearLayout(c) {
    private val look = c.look; private val icon = put(AppIcon(c, 26), r = 14, t = 2); private lateinit var gist: TextView; private lateinit var under: TextView; private val left = Left(c)
    init { gravity = android.view.Gravity.TOP; pad(24, 10, 24, 10); press(); put(c.column { gist = put(c.words("", Type.BODY, lines = 3), FILL); under = put(c.words("", Type.SMALL, look.soft), FILL, t = 2) }, 0, FIT, 1f); put(left, l = 14, t = 3) }
    fun show(l: CallLine, stage: String?, today: LocalDate) { val c = l.call; icon.show(c.app ?: if (c.source == com.jubayed.baithak.data.Source.FILE) Stamp.FILE else Stamp.MIC); gist.say(stage ?: c.gist ?: c.title ?: Said.long(c.ms)); under.say(Tell.up(Said.day(c.day, today)) + ", " + Said.long(c.ms)); left.show(if (stage == null) l.mine else 0, look.thread(0)); contentDescription = listOfNotNull(gist.text, under.text, c.app?.let { com.jubayed.baithak.data.Apps.label(context, it) }).joinToString(", ") }
}
