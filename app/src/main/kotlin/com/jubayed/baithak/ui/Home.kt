package com.jubayed.baithak.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.App
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.Share
import com.jubayed.baithak.core.brain.Fuller
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.data.Apps
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.CallLine
import com.jubayed.baithak.data.Job
import com.jubayed.baithak.data.Models
import com.jubayed.baithak.data.Stage as Come
import com.jubayed.baithak.setup.Helper
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.work.Live
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** The first page, in three parts: every call, everything still to do, and everyone the owner talks to. */
class Home(act: MainActivity, first: Int = 0) : Page(act) {
    private lateinit var calls: Flow; private lateinit var jobs: Flow; private lateinit var folk: Flow; private lateinit var pager: Pager; private lateinit var hood: Hood; private lateinit var bar: LinearLayout; private lateinit var names: List<TextView>; private lateinit var dock: Dock; private lateinit var plus: View; private lateinit var whose: Pills; private lateinit var fog: View
    private val lists get() = listOf(calls, jobs, folk)
    val tab get() = if (::pager.isInitialized) pager.at else start
    private val start = first; private var side = 0
    /** Only calls from this app. */
    private var from: String? = null
    override val address get() = "home:$tab"

    override fun build(): View = Glass(act).apply {
        calls = Flow(act).apply { rises = true }; jobs = Flow(act); folk = Flow(act); pager = lay(Pager(act, lists) { turned() })
        // What passes under the bar at the foot fades out below it.
        fog = lay(View(act).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(look.ground.at(0f), look.ground.at(.82f), look.ground)) }, FILL, 120, Gravity.BOTTOM)
        hood = lay(Hood(act), FILL, FIT); bar = hood.lay(act.line(24, 0, 8, 0) {
            put(act.box { clipChildren = false; names = listOf(R.string.tab_calls, R.string.tab_todo, R.string.tab_people).map { id -> lay(act.words(s(id), Type.HERO, lines = 1).heading().apply { gravity = Gravity.CENTER_VERTICAL; pivotX = 0f }, FIT, FILL) } }, 0, 60, 1f)
            put(act.icon(R.drawable.ic_search, R.string.search) { act.go(SearchPage(act)) }); put(act.icon(R.drawable.ic_gear, R.string.settings) { act.go(SettingsPage(act)) }, r = 4)
        }, FILL, FIT)
        plus = act.icon(R.drawable.ic_add, R.string.add, Look.INK) { add() }.apply { press(round(Look.GOLD, px(24)), 24, Look.INK, give = .09f); elevation = px(8); outlineAmbientShadowColor = 0x50141416; outlineSpotShadowColor = 0x50141416 }
        dock = lay(Dock(act, listOf(R.drawable.ic_calls to s(R.string.tab_calls), R.drawable.ic_todo to s(R.string.tab_todo), R.drawable.ic_people to s(R.string.tab_people)), start, plus) { i -> if (i == pager.at) lists[i].top() else { dock.tick(); pager.go(i) } }, FILL, 60, Gravity.BOTTOM)
        pager.leans = { v -> if (!warm && v != 0f) others(); dock.lean(v); lift() }; lists.forEach { f -> f.moved = { lift() }; f.went = { d -> went(f, d) } }
        whose = Pills(act, listOf(s(R.string.todo_yours), s(R.string.todo_others), s(R.string.tasks_done)), 0) { side = it; refresh() }
        if (start != 0) pager.go(start, still = true); lift()
    }
    fun turn(to: Int) { view; pager.go(to) }
    private fun turned() { act.catchBack(); dock.shy(false); far = 0; lift() }
    /** Down the list the bar draws in; a little way up, and it is back. */
    private fun went(f: Flow, d: Int) { if (f !== lists[pager.at]) return; far = if (far != 0 && (far < 0) != (d < 0)) d else far + d; if (far < -dp(36) && f.gone() > dp(40)) dock.shy(true) else if (far > dp(14) || f.gone() <= dp(8)) dock.shy(false) }
    private var far = 0
    /** The large name grows small as the list goes up under it, and the names change places with the parts. */
    private fun lift() {
        val f = lists[pager.at]; val up = f.gone(); val t = if (up <= 0) 0f else (up / px(46)).coerceIn(0f, 1f); val near = pager.place
        names.forEachIndexed { i, v -> val d = kotlin.math.abs(near - i); v.alpha = (1 - d * 1.8f).coerceIn(0f, 1f); v.visibility = if (v.alpha > 0f) View.VISIBLE else View.INVISIBLE; v.translationX = (i - near) * px(40); val k = 1f - .3f * t; v.pivotY = v.height / 2f; v.scaleX = k; v.scaleY = k }
        hood.plain = f === jobs; hood.show(if (up <= 0) 0f else (up / px(20)).coerceIn(0f, 1f))
        // There is nobody to add by hand: people come from calls.
        dock.with = (2 - near).coerceIn(0f, 1f)
    }
    private fun px(v: Number) = act.px(v)

    override fun edges(e: Edges) {
        bar.setPadding(e.left + dp(24), e.top + dp(6), e.right + dp(8), dp(2))
        val low = maxOf(e.bottom, dp(10)) + dp(6); (dock.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = low; leftMargin = e.left; rightMargin = e.right }; dock.requestLayout(); (fog.layoutParams as FrameLayout.LayoutParams).height = low + dp(74); fog.requestLayout()
        for (f in lists) { f.setPadding(e.left, e.top + dp(68), e.right, low + dp(60 + 26)); f.stickAt = e.top + dp(62) }
    }
    override fun back(): Boolean { if (pager.at != 0) { pager.go(0); return true }; if (from != null) { from = null; refresh(); return true }; return false }

    /** What to begin with: a call begins by itself. */
    private fun add() { if (pager.at == 1) { newTask(act); return }; Live.call?.let { act.go(LivePage(act)); return }
        Sheet.show(stage, plus) { title(s(R.string.add)); row(R.drawable.ic_mic, s(R.string.add_mic), s(R.string.add_mic_why)) { act.mic() }; row(R.drawable.ic_file, s(R.string.add_file), s(R.string.add_file_why)) { act.pickSound() }; row(R.drawable.ic_todo, s(R.string.task_new)) { newTask(act) }; gap(6); text(s(R.string.add_calls)) }
    }

    // What is shown

    /** How it stands with the next call. */
    private enum class State { LIVE, FETCH, STOPPED, MODEL, REFUSED, OFF, READY, ASKS, DOING, DOWN, SETUP, NONE, ASKING, AGAIN, BETTER }
    private val calm = setOf(State.READY, State.ASKS, State.NONE, State.DOWN, State.OFF, State.REFUSED, State.LIVE)
    private class Person(val name: String, val calls: Int, val last: Long, val mine: Int, val theirs: Int) { override fun equals(other: Any?) = other is Person && other.name == name && other.calls == calls && other.last == last && other.mine == mine && other.theirs == theirs; override fun hashCode() = name.hashCode() }
    private class Read(val lines: List<CallLine>, val open: List<Job>, val done: List<Job>, val people: List<Person>, val apps: List<String>, val state: State, val words: String?, val stages: Map<Long, String?>, val anew: Map<Long, String>, val live: Call?, /** The topics that are there of the latest call while its notes are being written. */ val sofar: String?)

    /** The two other parts are filled a moment after the first one is on the screen, or as soon as a finger goes there. */
    private var warm = false; private var read: Read? = null
    private fun others() { val r = read ?: return; warm = true; showJobs(r); showPeople(r) }
    override fun refresh() = load({
        val b = app.bench; val lines = app.store.lines(); val h = app.helper; val m = b.models; val live = Live.call?.let(app.store::call); val has = SpeechModel.entries.any(m::has); val open = app.store.open()
        val state = when {
            live != null -> State.LIVE; Live.again != null -> State.AGAIN; Live.asking != null -> State.ASKING; m.fetch is Models.Fetch.Going -> State.FETCH; (m.fetch as? Models.Fetch.Stopped)?.let { it.fuller || !has } == true -> State.STOPPED
            m.has(SpeechModel.SMALL) && !m.has(SpeechModel.BEST) && app.prefs.speech != SpeechModel.BOTH -> State.BETTER
            h.step == Helper.Step.READY && !has -> State.MODEL; h.step == Helper.Step.READY && h.ear?.trouble != null -> State.REFUSED; h.step == Helper.Step.READY && app.prefs.auto == "off" -> State.OFF
            h.step == Helper.Step.READY -> if (app.prefs.auto == "ask") State.ASKS else State.READY; h.looking -> State.NONE; h.doing != null -> State.DOING; h.step == Helper.Step.START -> State.DOWN; h.step == Helper.Step.OLD_ANDROID && has -> State.NONE; else -> State.SETUP
        }
        val by = open.groupBy { it.name }; val apps = lines.mapNotNull { it.call.app }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }; apps.forEach { Apps.icon(app, it) }
        Read(lines, open, app.store.finished(), app.store.people().map { (n, k, at) -> val l = by[n].orEmpty(); Person(n, k, at, l.count { Tell.mine(it.task) }, l.count { !Tell.mine(it.task) }) }, apps, state, if (state == State.DOING) h.doing?.let { s(it) } else if (state == State.DOWN) h.wrong else (m.fetch as? Models.Fetch.Stopped)?.why, lines.associate { it.call.id to Tell.stage(act, it.call, b) }, lines.filter { it.call.renewed }.associate { it.call.id to Tell.anew(act, it.call, b)!! }, live, lines.firstOrNull()?.call?.takeIf { it.stage == Come.NOTES && it.title == null }?.let { c -> app.store.notes(c.id)?.topics?.takeIf { it.isNotEmpty() }?.let { l -> s(R.string.stage_sofar, l.joinToString(", ") { it.title }) } })
    }) { r -> read = r; showCalls(r); if (warm || pager.place != 0f) others() else view.postDelayed({ others() }, 400); val today = LocalDate.now(); dock.count(1, r.open.count { Tell.mine(it.task) && it.task.due != null && it.task.due!!.date <= today }); act.arrived() }

    private fun showCalls(r: Read) {
        val today = LocalDate.now(); val out = ArrayList<Cell>(); if (from != null && from !in r.apps) from = null
        val lines = r.lines.filter { it.call.id != r.live?.id && (from == null || it.call.app == from) }; state(r)?.let { out += it }
        if (r.apps.size > 1) out += Cell("apps", "apps", listOf(r.apps, from), make = { Strip(it).apply { pad(0, 8, 0, 4) } }) { v -> apps(v as Strip, r.apps) }
        // The latest call stands first, with what it came to; the others are rows.
        val top = lines.firstOrNull(); if (top != null) { val stage = r.stages[top.call.id]; val under = r.anew[top.call.id] ?: r.sofar.takeIf { stage != null }; out += Cell("latest", "latest", listOf(top, stage, today, under), make = { HeroCard(it) }) { v -> (v as HeroCard).show(top, stage, under); v.card.tap { act.go(CallPage(act, top.call.id).apply { paper = look.dye(Hue.of(top.call)) }, v.card) }; v.card.hold { callSheet(act, top.call) } } }
        offer(r)?.let { out += it }
        var month: YearMonth? = null
        for (l in lines.drop(1)) { val c = l.call; val stage = r.stages[c.id]; val anew = r.anew[c.id]
            // The last days need no heading: each row says its day. Before that, a month.
            if (ChronoUnit.DAYS.between(c.day, today) > 6) { val m = YearMonth.from(c.day); if (m != month) { month = m; val t = m.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, java.util.Locale.getDefault()) + if (m.year != today.year) " ${m.year}" else ""; out += Cell("day", m, t, make = { Head(it) }) { (it as Head).show(t, top = 26) } } }
            out += Cell("call", c.id, listOf(l, stage, anew, today), make = { CallRow(it) }) { v -> (v as CallRow).show(l, stage, anew); v.tap { act.go(CallPage(act, c.id), v) }; v.hold { callSheet(act, c) } }
        }
        val week = r.lines.filter { ChronoUnit.DAYS.between(it.call.day, today) < 7 }
        if (from == null && week.size > 2) { val sum = s(R.string.home_week, act.resources.getQuantityString(R.plurals.calls, week.size, week.size), Said.long(week.sumOf { it.call.ms })); out += Cell("sum", "sum", sum, make = { it.words("", Type.SMALL, look.soft).pad(24, 24, 24, 8) }) { (it as TextView).say(sum) } }
        if (r.lines.isEmpty()) out += Cell("empty", "empty", 1, make = { c -> c.nothing(s(R.string.empty_title), s(R.string.empty_text)) })
        calls.show(out)
    }
    private fun apps(v: Strip, all: List<String>) {
        val row = v.row; while (row.childCount > all.size + 1) row.removeViewAt(row.childCount - 1); while (row.childCount < all.size + 1) row.put(Chip(act), r = 8)
        fun pick(a: String?) { if (a == from) return; v.tick(); from = a; refresh(); calls.top() }
        (row.getChildAt(0) as Chip).apply { show(s(R.string.app_all), on = from == null); tap("Tab") { pick(null) } }; all.forEachIndexed { i, a -> (row.getChildAt(i + 1) as Chip).apply { app(a, Apps.label(act, a), from == a); tap("Tab") { pick(if (from == a) null else a) } } }
    }
    /** The model that writes fuller summaries: offered once there is a call to see it on, and out of the way after an answer. */
    private fun offer(r: Read): Cell? {
        val m = app.bench.models; if (from != null || app.prefs.fullerNo || !m.offers || m.fetch != null || r.state !in calm || SpeechModel.entries.none(m::has) || r.lines.none { it.call.stage == Come.READY }) return null
        val old = m.older; return Cell("ask", "fuller", old, make = { AskCard(it) }) { v -> (v as AskCard).show(R.drawable.ic_spark, s(if (old) m.why.first else R.string.set_brain), s(if (old) m.why.second else R.string.fuller_text, Tell.gb(m.offered.bytes)), s(R.string.fuller_get), s(R.string.fuller_no) to { app.prefs.fullerNo = true; App.changed() }) { getFuller(act) } }
    }

    private fun task(j: Job, today: LocalDate, where: String, block: Place?, day: Boolean, last: Boolean = false) = Cell(if (block != null) "gold" else "task", where to j.id, listOf(j, today, block, day), joined = block != null, make = { TaskRow(it, gold = block != null) }) { v -> (v as TaskRow).apply { if (block != null) stand(block); show(j, today, who = !Tell.mine(j.task), with = true, day = day); ticked = { x, on -> tickTask(act, x, on) }; open = { taskSheet(act, it) }; held = { taskSheet(act, it) } } }

    private fun showJobs(r: Read) {
        val today = LocalDate.now(); val mine = r.open.filter { Tell.mine(it.task) }; val theirs = r.open.filterNot { Tell.mine(it.task) }; val out = ArrayList<Cell>(); val list = when (side) { 0 -> mine; 1 -> theirs; else -> r.done }
        fun count(s: String, n: Int) = if (n == 0) s else s(R.string.count, s, n)
        whose.name(0, count(s(R.string.todo_yours), mine.size)); whose.name(1, count(s(R.string.todo_others), theirs.size))
        out += Cell("whose", "whose", 0, sticks = true, make = { c -> c.box { setBackgroundColor(look.ground); pad(24, 4, 24, 8); (whose.parent as? ViewGroup)?.removeView(whose); lay(whose, FIT, FIT) } })
        // Today is one block: what is still to be done, and under it what was done today, so that the day is seen to get shorter.
        if (side == 0) { val now = mine.filter { it.task.due?.date == today }; val did = r.done.filter { j -> Tell.mine(j.task) && j.doneAt != null && java.time.Instant.ofEpochMilli(j.doneAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == today }; val all = now + did
            if (now.isNotEmpty()) { val sum = if (did.isEmpty()) "" else s(R.string.todo_did, did.size, all.size); out += Cell("today", "today", listOf(sum, now.size), make = { TodayHead(it) }) { v -> (v as TodayHead).show(s(R.string.due_today), sum) }; all.forEachIndexed { i, j -> out += task(j, today, "today", Place(false, i == all.size - 1), false) } } }
        fun group(j: Job): Any { if (side == 2) return R.string.due_done; val d = j.task.due?.date; return when { d == null -> R.string.due_none; d < today -> R.string.due_late; d == today -> R.string.due_today; d == today.plusDays(1) -> R.string.due_tomorrow; d < today.plusDays(7) -> d.dayOfWeek; else -> R.string.due_later } }
        for ((g, all) in list.groupBy(::group)) { if (side == 0 && g == R.string.due_today) continue
            if (side != 2) { val t = if (g is Int) s(g) else (g as java.time.DayOfWeek).getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, java.util.Locale.getDefault()); out += Cell("day", "g$g", t, make = { Head(it) }) { (it as Head).show(t, top = 26) } }
            all.forEach { j -> out += task(j, today, "all", null, day = g == R.string.due_late || g == R.string.due_later || side == 2) } }
        if (list.isEmpty()) out += Cell("none$side", "none$side", 1, make = { c -> c.nothing(s(when (side) { 0 -> R.string.tasks_none; 1 -> R.string.tasks_none_theirs; else -> R.string.tasks_none_done }), s(when (side) { 0 -> R.string.tasks_none_why; 1 -> R.string.tasks_none_theirs_why; else -> R.string.tasks_none_done_why })) })
        jobs.show(out)
    }

    private fun showPeople(r: Read) {
        val today = LocalDate.now(); val out = ArrayList<Cell>()
        for (p in r.people) { val under = act.resources.getQuantityString(R.plurals.calls, p.calls, p.calls) + ", " + Said.day(java.time.Instant.ofEpochMilli(p.last).atZone(java.time.ZoneId.systemDefault()).toLocalDate(), today); out += Cell("person", p.name, listOf(p, under), make = { PersonLine(it) }) { v -> (v as PersonLine).show(p.name, under, p.mine); v.tap("Button") { act.go(PersonPage(act, p.name), v) } } }
        if (r.people.isEmpty()) out += Cell("none", "none", 1, make = { c -> c.nothing(s(R.string.people_none), s(R.string.people_none_why)) })
        folk.show(out)
    }

    /** One line when all is well, and a block with the one step to take when it is not. */
    private fun state(r: Read): Cell? = when (r.state) {
        State.NONE -> null
        State.LIVE -> Cell("live", "state", listOf(r.live!!.id, r.live.name, Live.paused), make = { LiveCard(act) }) { v -> (v as LiveCard).show(r.live); v.card.tap { act.go(LivePage(act).apply { paper = 0xFF0F0F11.toInt() }, v.card) } }
        State.FETCH -> Cell("fetch", "state", 1, make = { FetchCard(act) })
        State.READY, State.ASKS -> { val asks = r.state == State.ASKS; Cell("calm", "state", asks, make = { c -> c.line(24, 0, 24, 2) { minimumHeight = dp(40); gravity = Gravity.CENTER_VERTICAL; put(View(c).apply { background = round(look.thread(3), px(4)) }, 8, 8, r = 9, t = 1); put(c.words("", Type.SMALL, look.soft), 0, FIT, 1f); press() } }) { v -> ((v as LinearLayout).getChildAt(1) as TextView).say(s(if (asks) R.string.state_ready_ask else R.string.state_ready)); v.tap { readySheet() } } }
        else -> {
            val name = Live.asking?.let { Apps.label(act, it) } ?: ""
            val (title, text, go) = when (r.state) {
                State.AGAIN -> Triple(s(R.string.again_title), s(R.string.again_text), R.string.again_yes); State.ASKING -> if (Live.fresh) Triple(s(R.string.ask_new_title, name), s(R.string.ask_new_text, name), R.string.ask_yes) else Triple(s(R.string.ask_title), s(R.string.ask_text, name), R.string.ask_yes)
                State.BETTER -> Triple(s(R.string.better_title), s(R.string.better_text, (SpeechModel.BEST.pack.bytes / 1_000_000).toInt()), R.string.better_go)
                State.STOPPED -> Triple(s(R.string.fetch_stopped), r.words, R.string.fetch_again); State.MODEL -> Triple(s(R.string.state_model), s(R.string.state_model_text), R.string.state_choose); State.REFUSED -> Triple(s(R.string.state_refused), s(R.string.state_refused_text), R.string.state_see)
                State.OFF -> Triple(s(R.string.state_off), s(R.string.state_off_text), R.string.state_turn_on); State.DOING -> Triple(s(R.string.state_working), r.words, 0); State.DOWN -> Triple(s(R.string.state_down), r.words ?: s(R.string.state_down_text), R.string.state_start); else -> Triple(s(R.string.state_setup), s(R.string.state_setup_text), R.string.state_begin)
            }
            val does = { when (r.state) { State.AGAIN, State.ASKING -> CallService.start(act, CallService.YES); State.OFF -> app.helper.auto("on"); State.DOWN -> app.helper.start(); State.BETTER -> act.go(SetupPage(act, choose = true)); State.STOPPED -> if ((app.bench.models.fetch as? Models.Fetch.Stopped)?.fuller == true) getFuller(act) else act.go(SetupPage(act)); else -> act.go(SetupPage(act)) } }
            // Loud only for what cannot wait: the first steps, and a call that is going on now.
            if (r.state == State.SETUP || r.state == State.AGAIN || r.state == State.ASKING) { val no = if (r.state == State.ASKING) s(if (Live.fresh) R.string.ask_never else R.string.ask_no) to { CallService.start(act, if (Live.fresh) CallService.NEVER else CallService.NO) } else null; Cell("state", "state", listOf(r.state, title, text), make = { StateCard(it) }) { v -> (v as StateCard).show(title, text ?: "", if (go == 0) null else s(go), if (r.state == State.SETUP) 0 else 1, no, does) } }
            else { val icon = when (r.state) { State.BETTER, State.MODEL -> R.drawable.ic_quote; State.STOPPED -> R.drawable.ic_get; State.OFF -> R.drawable.ic_phone; State.REFUSED -> R.drawable.ic_warn; else -> R.drawable.ic_wave }
                Cell("ask", "state", listOf(r.state, text), make = { AskCard(it) }) { v -> (v as AskCard).show(icon, title, text ?: "", if (go == 0) null else s(go), does = does) } }
        }
    }
    private fun readySheet() = Sheet.show(stage) {
        title(s(R.string.state_ready)); text(s(R.string.ready_how)); val now = app.prefs.auto
        for ((k, t, u) in listOf(Triple("on", R.string.set_auto_on, R.string.set_auto_on_why), Triple("ask", R.string.set_auto_ask, R.string.set_auto_ask_why), Triple("off", R.string.set_auto_off, R.string.set_auto_off_why))) row(0, s(t), s(u), on = now == k) { app.helper.auto(k) }
        row(R.drawable.ic_calls, s(R.string.set_apps), s(R.string.set_apps_go)) { act.go(AppsPage(act)) }
    }
}

/** One tap for the model that writes fuller summaries: it comes by itself, is checked, and is put to use. */
fun getFuller(act: MainActivity) { val m = act.app.bench.models; fun go() { act.app.prefs.fuller = true; act.app.prefs.fullerNo = false; CallService.fetch(act.app, m.packs(m.offered.id)) }
    if (m.onMobileData) Sheet.ask(act.stage, act.getString(R.string.model_mobile_title), act.getString(R.string.fuller_mobile, Tell.gb(m.offered.bytes)), act.getString(R.string.model_anyway), bad = false) { go() } else go() }

/** What to do with a call from outside its own page. */
fun callSheet(act: MainActivity, c: Call) = Sheet.show(act.stage) {
    val s = act.app.store; title(Tell.name(act, c)); text(Tell.up(Said.day(c.day, LocalDate.now())) + ", " + Tell.time(act, c.info.began.toLocalTime()) + (c.title?.let { ". $it" } ?: ""))
    if (c.title != null) row(R.drawable.ic_share, act.getString(R.string.share_notes)) { Desk.read({ s.notes(c.id)?.let { Share.text(c.info, it) } }) { t -> if (t != null) act.send(t) } }
    if (c.name != null) row(R.drawable.ic_person, act.getString(R.string.all_with, c.name)) { act.go(PersonPage(act, c.name)) }
    row(R.drawable.ic_edit, act.getString(if (c.name == null) R.string.call_name_add else R.string.call_name)) { Sheet.type(act.stage, act.getString(R.string.call_name), c.name ?: "") { n -> Desk.does { s.name(c.id, n, c.group) } } }
    row(R.drawable.ic_bin, act.getString(R.string.call_delete), bad = true) { dropCall(act, c.id) }
}
/** Deletes a call, and brings it back if that was a slip. */
fun dropCall(act: MainActivity, id: Long) { val s = act.app.store; Desk.does { s.hide(id, true) }; act.stage.say(act.getString(R.string.call_deleted), act.getString(R.string.undo), gone = { Desk.does { s.forget(id) } }) { Desk.does { s.hide(id, false) } } }

/** Letters made so large that a line holds only a few words. */
val View.large get() = resources.configuration.fontScale > 1.25f

/** The latest call, large and in that person's colour: who it was with, what it came to, and how much is left to do. */
class HeroCard(c: Context) : FrameLayout(c) {
    private val face = Face(c, 46, badge = true); private lateinit var name: TextView; private lateinit var time: TextView; private lateinit var gist: TextView; private lateinit var mine: TextView; private lateinit var theirs: TextView; private lateinit var foot: View; private val seam = Seam(c, Look.INK, Look.INK.at(.14f)); private lateinit var dot: View; private lateinit var soon: TextView
    val card: LinearLayout = c.column(20, 20, 20, 20) {
        put(c.line { put(face, r = 11); put(c.column { put(c.line { name = put(c.words("", Type.NAME, Look.INK, 1), 0, FIT, 1f); dot = put(View(c).apply { background = round(Look.INK, px(4)) }, 8, 8, l = 8, r = 4) }, FILL); time = put(c.words("", Type.SMALL, Look.INK.at(.72f), 1), FILL) }, 0, FIT, 1f) }, FILL)
        gist = put(c.words("", Type.TITLE, Look.INK, 5), FILL, t = 18); put(seam, FILL, t = 14); soon = put(c.words("", Type.SMALL, Look.INK.at(.78f), 4), FILL, t = 12)
        foot = put(c.line { fun pill(ink: Int, g: Int) = put(c.words("", Type.LABEL, ink, 1).apply { gravity = Gravity.CENTER; minHeight = dp(38); pad(15, 0); background = round(g, px(13)) }, r = 8)
            mine = pill(WHITE, Look.INK); theirs = pill(Look.INK, Look.INK.at(.11f)) }, FILL, t = 18)
    }
    init { pad(12, 10, 12, 10); lay(card, FILL, FIT) }
    /** [under]: the topics that are there while the rest is written, or how far newer notes are. */
    fun show(l: CallLine, stage: String?, under: String? = null) {
        val c = l.call; val hue = Hue.of(c); soon.here = under != null; soon.say(under ?: ""); val dye = context.look.dye(hue); if (card.tag != dye) { card.tag = dye; card.press(round(dye, px(BLOCK)), BLOCK, Look.INK, give = .018f) }
        face.under = dye; face.show(c.name, hue, app = c.app, turned = true, many = c.group || c.voices > 1); name.say(Tell.name(context, c)); dot.here = !c.seen && c.stage == Come.READY; dot.contentDescription = context.getString(R.string.fresh)
        time.say(listOfNotNull(Tell.up(Said.day(c.day, LocalDate.now())) + ", " + Tell.time(context, c.info.began.toLocalTime()), Said.long(c.ms).takeUnless { large }).joinToString("  ·  "))
        gist.say(stage ?: c.gist ?: c.title ?: ""); gist.type(if (stage != null) Type.HEAD else if (gist.text.length > 100 || large) Type.LESS else Type.TITLE); seam.here = stage != null && c.stage != Come.EMPTY; seam.show(Tell.share(context, c) ?: 0f)
        val one = !c.group && c.voices <= 1 && c.name != null; foot.here = stage == null && l.open + l.done > 0; mine.here = l.mine > 0 || l.open == 0; mine.say(if (l.open == 0) context.getString(R.string.all_done) else context.getString(R.string.for_you_n, l.mine)); theirs.here = l.open > l.mine; theirs.say(if (one) context.getString(R.string.for_them_n, l.open - l.mine, c.info.themShort) else context.getString(R.string.for_others_n, l.open - l.mine))
    }
}

/** A call in the list: who, from which app, what it came to, and what is left to do. */
class CallRow(c: Context) : LinearLayout(c) {
    private val look = c.look; private val face = put(Face(c, 50, badge = true), r = 11, t = 2); private lateinit var name: TextView; private lateinit var gist: TextView; private lateinit var time: TextView; private val count = Left(c); private lateinit var dot: View; private lateinit var anew: TextView
    init {
        gravity = Gravity.TOP; pad(24, 11, 24, 11); press()
        put(c.column { put(c.line { name = put(c.words("", Type.NAME, lines = 1), FIT, FIT); dot = put(View(c).apply { background = round(Look.GOLD, px(4)) }, 8, 8, l = 7); put(android.widget.Space(c), 0, 1, 1f); time = put(c.words("", Type.TINY, look.soft, 1), l = 8) }, FILL)
            put(c.line { gravity = Gravity.TOP; gist = put(c.words("", Type.SMALL, look.soft, if (this@CallRow.large) 3 else 2), 0, FIT, 1f); put(count, l = 14, t = 1) }, FILL, t = 2); anew = put(c.words("", Type.TINY, look.name(0), 1), FILL, t = 4) }, 0, FIT, 1f)
    }
    /** A long name gives way, never the time beside it. */
    override fun onMeasure(w: Int, h: Int) { val room = MeasureSpec.getSize(w) - dp(24 + 55 + 11 + 24 + 8 + 15) - time.paint.measureText(time.text.toString()).toInt() - dp(4); if (name.maxWidth != room && room > 0) name.maxWidth = room; super.onMeasure(w, h) }
    /** [person]: the list is all about them, so the day stands in for the name. */
    fun show(l: CallLine, stage: String?, soon: String? = null) {
        anew.here = soon != null; anew.say(soon ?: "")
        val c = l.call; val today = LocalDate.now(); face.show(c.name, Hue.of(c), app = c.app, many = c.group || c.voices > 1); name.say(Tell.name(context, c)); dot.here = !c.seen && c.stage == Come.READY; dot.contentDescription = context.getString(R.string.fresh)
        time.say(Tell.ago(context, c, today)); gist.say(stage ?: c.gist ?: c.title ?: Said.long(c.ms)); gist.setTextColor(if (c.trouble == Bench.NO_MODEL || c.trouble == Bench.NO_WORDS) look.bad else look.soft); count.show(if (stage == null) l.mine else 0, look.thread(0))
        contentDescription = listOfNotNull(name.text, time.text, c.app?.let { Apps.label(context, it) }, gist.text, soon, if (l.mine > 0 && stage == null) context.getString(R.string.for_you_n, l.mine) else null).joinToString(", ")
    }
}

/** What stands between now and the next call being noted, with the step that takes it away. */
class StateCard(c: Context) : FrameLayout(c) {
    private lateinit var title: TextView; private lateinit var text: TextView; private lateinit var go: TextView; private lateinit var no: TextView; private lateinit var body: View; private var does: () -> Unit = {}
    init {
        pad(12, 6, 12, 10)
        body = lay(c.column(22, 22, 22, 20) { title = put(c.words("", Type.TITLE, Look.INK).heading(), FILL); text = put(c.words("", Type.BODY, Look.INK.at(.78f)), FILL, t = 8)
            put(c.line { go = put(c.button("", Kind.FULL) { does() }.apply { setTextColor(WHITE); press(round(Look.INK, px(ROUND)), ROUND, WHITE, give = .03f) }, r = 4); no = put(c.button("", Kind.BARE) {}.apply { setTextColor(Look.INK); press(null, ROUND, Look.INK) }) }, FILL, t = 20) }, FILL, FIT)
    }
    /** [hue]: whose colour it wears; it has nothing to do with anybody here. */
    fun show(t: String, s: String, g: String?, hue: Int = 0, not: Pair<String, () -> Unit>? = null, does: () -> Unit) { body.background = round(context.look.dye(hue), px(BLOCK)); title.say(t); text.say(s); text.here = s.isNotEmpty(); go.here = g != null; go.say(g ?: ""); no.here = not != null; if (not != null) { no.say(not.first); no.tap("Button") { not.second() } }; this.does = does }
}

/** Something to decide that does not press. */
class AskCard(c: Context) : FrameLayout(c) {
    private val look = c.look; private lateinit var icon: android.widget.ImageView; private lateinit var title: TextView; private lateinit var text: TextView; private lateinit var go: TextView; private lateinit var no: TextView; private lateinit var foot: LinearLayout
    init {
        pad(12, 6, 12, 10)
        lay(c.column(20, 20, 20, 16) { background = round(look.card, px(28))
            put(c.line { gravity = Gravity.TOP; icon = put(c.picture(R.drawable.ic_spark), 24, 24, r = 14, t = 1); put(c.column { title = put(c.words("", Type.NAME).heading(), FILL); text = put(c.words("", Type.SMALL, look.soft), FILL, t = 4) }, 0, FIT, 1f) }, FILL)
            foot = put(c.line { go = put(c.button("") {}.apply { minHeight = dp(46); pad(19, 8) }); no = put(c.button("", Kind.BARE) {}.apply { setTextColor(look.soft) }, l = 4) }, FILL, l = 38, t = 14) }, FILL, FIT)
    }
    fun show(pic: Int, t: String, s: String, g: String?, not: Pair<String, () -> Unit>? = null, does: () -> Unit) { icon.setImageResource(pic); title.say(t); text.say(s); text.here = s.isNotEmpty(); foot.here = g != null; go.say(g ?: ""); go.tap("Button") { does() }; no.here = not != null; if (not != null) { no.say(not.first); no.tap("Button") { not.second() } } }
}

/** A download as it goes. It looks for itself how far it is, so that nothing else has to be drawn again. */
class FetchCard(private val act: MainActivity) : FrameLayout(act) {
    private lateinit var under: TextView; private var to = false; private val look = act.look; private lateinit var title: TextView; private lateinit var share: TextView; private val seam = Seam(act)
    init { pad(12, 6, 12, 10); lay(act.column(20, 18, 20, 16) { press(round(look.card, px(28)), 28, give = .015f); put(act.line { title = put(act.words("", Type.NAME), 0, FIT, 1f); share = put(act.words("", Type.LABEL).apply { fontFeatureSettings = "tnum" }) }, FILL); put(seam, FILL, t = 10); under = put(act.words(act.getString(R.string.fetch_goes_on), Type.SMALL, look.soft), FILL, t = 6); tap { act.go(if (to) SettingsPage(act) else SetupPage(act)) } }, FILL, FIT) }
    private val beat = object : Runnable { override fun run() { (act.app.bench.models.fetch as? Models.Fetch.Going)?.let { f -> title.say(act.getString(if (f.unpacking) R.string.fetch_unpack else if (f.fuller) R.string.fetch_fuller else R.string.fetch_going)); share.say("${(f.share * 100).toInt()}%"); seam.show(f.share); under.say(act.getString(if (f.waits != 0) f.waits else R.string.fetch_goes_on)); to = f.fuller }; postDelayed(this, 250) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); beat.run() }
    override fun onDetachedFromWindow() { removeCallbacks(beat); super.onDetachedFromWindow() }
}

/** The call that is being noted now: black, as its own page is, with both voices as they come. */
class LiveCard(private val act: MainActivity) : FrameLayout(act) {
    private val c = act.night; private val face = Face(c, 46, badge = true); private lateinit var name: TextView; private lateinit var clock: TextView; private lateinit var under: TextView; private val them = Meter(c, false, 30); private val me = Meter(c, true, 30)
    val card: LinearLayout = act.column(20, 20, 20, 16) { val ground = if (act.look.dark) c.look.card else Look.INK; face.under = ground; press(round(ground, px(BLOCK)), BLOCK, WHITE, give = .018f)
        put(act.line { put(face, r = 11); put(act.column { name = put(c.words("", Type.NAME, WHITE, 1), FILL); under = put(c.words("", Type.SMALL, c.look.soft, 1), FILL) }, 0, FIT, 1f); clock = put(c.words("", Type.LESS, WHITE).apply { fontFeatureSettings = "tnum" }, l = 10) }, FILL); put(them, FILL, t = 14); put(me.apply { tone = Look.GOLD }, FILL, t = 2) }
    init { pad(12, 6, 12, 10); lay(card, FILL, FIT) }
    fun show(l: Call) { val h = Hue.of(l); face.show(l.name, h, app = l.app, many = l.group); them.tone = c.look.dye(h); name.say(l.name ?: Tell.name(act, l)); under.say(act.getString(if (Live.paused) R.string.live_paused else R.string.live_on)) }
    private val beat = object : Runnable { override fun run() { clock.say(Said.clock(Live.ms)); them.look(); me.look(); postDelayed(this, 120) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); beat.run() }
    override fun onDetachedFromWindow() { removeCallbacks(beat); super.onDetachedFromWindow() }
}
