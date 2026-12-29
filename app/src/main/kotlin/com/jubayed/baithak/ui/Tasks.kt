package com.jubayed.baithak.ui

import android.content.Context
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.When
import com.jubayed.baithak.data.Job
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** Where a row stands in a block that several rows share: the first and the last have the round corners. */
data class Place(val first: Boolean, val last: Boolean) { companion object { fun of(i: Int, n: Int) = Place(i == 0, i == n - 1) } }

/** One of several rows that make up a block of the owner's gold. */
open class GoldRow(c: Context) : LinearLayout(c) {
    private var place: Place? = null
    open fun stand(p: Place) { if (p == place) return; place = p; val r = px(BLOCK); val a = if (p.first) r else 0f; val b = if (p.last) r else 0f; val corners = floatArrayOf(a, a, a, a, b, b, b, b)
        fun g(color: Int) = android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadii = corners }
        // A background with insets takes the row's own padding away, which is given back here.
        val room = intArrayOf(paddingLeft, paddingTop, paddingRight, paddingBottom)
        background = android.graphics.drawable.InsetDrawable(android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Look.INK.at(.1f)), g(Look.GOLD), g(WHITE)), dp(12), 0, dp(12), 0); setPadding(room[0], room[1], room[2], room[3]) }
}
/** The top of that block: its name, and how far the day has come. */
class TodayHead(c: Context) : GoldRow(c) {
    private val name = put(c.words("", Type.HEAD, Look.INK).heading(), 0, FIT, 1f); private val sum = put(c.words("", Type.LABEL, Look.INK.at(.7f)))
    init { gravity = Gravity.CENTER_VERTICAL; pad(32, 18, 32, 4); stand(Place(true, false)) }
    fun show(s: String, more: String) { name.say(s); sum.say(more) }
}

/** A task as a row: tick, what, and by when. [gold]: it is one of today's, and stands on gold. */
class TaskRow(c: Context, private val gold: Boolean = false) : GoldRow(c) {
    private val look = c.look; private val tick = Tick(c); private lateinit var text: TextView; private lateinit var under: TextView; private var job: Job? = null; private val ink = if (gold) Look.INK else look.ink; private val soft = if (gold) Look.INK.at(.7f) else look.soft
    var ticked: ((Job, Boolean) -> Unit)? = null; var open: ((Job) -> Unit)? = null; var held: ((Job) -> Unit)? = null
    init {
        gravity = Gravity.TOP; if (gold) pad(20, 0, 32, 0) else { pad(12, 0, 24, 0); press() }; put(tick); put(c.column { text = put(c.words("", if (gold) Type.STRONG else Type.BODY, ink), FILL); under = put(c.words("", Type.SMALL, soft), FILL, t = 1) }, 0, FIT, 1f, l = 4, t = 12, b = 9)
        tick.tap("CheckBox") { val j = job ?: return@tap; val on = !tick.on; tick.show(on, tone, moves = true, ground = mark); strike(on); if (on) tick.thud() else tick.tick(); ticked?.invoke(j, on) }; tick.accessibilityDelegate = Role("CheckBox") { it.isCheckable = true; it.isChecked = tick.on }
        tap { job?.let { open?.invoke(it) } }; hold { job?.let { held?.invoke(it) } }
    }
    private var tone = ink; private val mark = if (gold) Look.GOLD else if (look.dark) Look.INK else WHITE
    override fun stand(p: Place) { super.stand(p); val b = dp(if (p.last) 10 else 0); if (paddingBottom != b) setPadding(paddingLeft, paddingTop, paddingRight, b) }
    private fun strike(on: Boolean) { text.setTextColor(if (on) soft else ink); text.paintFlags = if (on) text.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else text.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv() }
    fun show(j: Job, today: LocalDate, hue: Int = Tell.hue(j), who: Boolean = true, with: Boolean = false, day: Boolean = true) {
        val same = job?.id == j.id; job = j; tone = if (gold) Look.INK else if (hue < 0) look.soft else look.thread(hue); tick.show(j.task.done, tone, moves = same, ground = mark); text.say(j.task.text.trimEnd('.')); strike(j.task.done)
        val u = Tell.under(context, j, today, who, with, day); val late = !gold && !j.task.done && j.task.due?.date?.let { it <= today } == true && day; under.say(u); under.here = u.isNotEmpty(); under.setTextColor(if (late) look.bad else soft)
    }
}

/** Everything that can be done with one task. */
fun taskSheet(act: MainActivity, j: Job, hear: (() -> Unit)? = null) {
    val s = act.app.store; val today = LocalDate.now()
    Sheet.show(act.stage) {
        title(j.task.text.trimEnd('.')); val from = Tell.under(act, j, today, !Tell.mine(j.task), true); if (from.isNotEmpty()) text(from, if (Tell.late(j.task, today)) act.look.bad else act.look.soft); gap(4)
        body.put(Strip(act) { val other = j.task.due?.date; val soon = listOf(R.string.due_today to today, R.string.due_tomorrow to today.plusDays(1), R.string.due_monday to today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)))
            // A day of its own stands first, where it is seen.
            fun own() = put(Chip(act, low = true).apply { val d = other?.takeIf { x -> soon.none { it.second == x } }; show(d?.let { com.jubayed.baithak.core.Said.day(it, null) } ?: act.getString(R.string.due_other), on = d != null); tap("Button") { close { daySheet(act, j.task.due?.date) { x -> Desk.does { s.due(j.id, x?.let { When(it, j.task.due?.time) }) } } } } }, r = 8)
            val first = other != null && soon.none { it.second == other }; if (first) own()
            for ((name, d) in soon) if (name != R.string.due_monday || d != today.plusDays(1)) put(Chip(act, low = true).apply { val on = j.task.due?.date == d; show(act.getString(name), on = on); tap("Button") { close { Desk.does { s.due(j.id, if (on) null else When(d, j.task.due?.time)) } } } }, r = 8)
            if (!first) own()
        }, FILL, t = 6, b = 8)
        if (hear != null) row(R.drawable.ic_quote, act.getString(R.string.task_hear)) { hear() } else if (j.call != null) row(R.drawable.ic_calls, act.getString(R.string.task_open_call), j.name) { act.go(CallPage(act, j.call, said = j.task.from.firstOrNull())) }
        row(R.drawable.ic_edit, act.getString(R.string.task_edit)) { Sheet.type(act.stage, act.getString(R.string.task_edit), j.task.text, many = true) { t -> if (t.isNotEmpty()) Desk.does { s.change(j.id, t) } } }
        row(R.drawable.ic_day, act.getString(R.string.task_calendar)) { act.calendar(j.task) }
        row(R.drawable.ic_share, act.getString(R.string.share)) { act.send(j.task.text.trimEnd('.') + (j.task.due?.let { " (" + Tell.day(act, it, today) + ")" } ?: "")) }
        row(R.drawable.ic_bin, act.getString(R.string.task_drop), bad = true) { dropTask(act, j) }
    }
}
fun dropTask(act: MainActivity, j: Job) { Desk.does { act.app.store.drop(j.id) }; act.stage.say(act.getString(R.string.task_dropped), act.getString(R.string.undo)) { Desk.does { act.app.store.drop(j.id, false) } } }
/** Marks it done, with a way back. */
fun tickTask(act: MainActivity, j: Job, on: Boolean) { Desk.does { act.app.store.done(j.id, on) }; if (on) act.stage.say(act.getString(R.string.task_ticked), act.getString(R.string.undo)) { Desk.does { act.app.store.done(j.id, false) } } }

/** A new task of the owner's own, by hand. */
fun newTask(act: MainActivity) = Sheet.type(act.stage, act.getString(R.string.task_new), hint = act.getString(R.string.task_new_hint)) { t ->
    if (t.isNotEmpty()) { val began = java.time.LocalDateTime.now(); val due = com.jubayed.baithak.core.Dates(began).first(t); Desk.does { act.app.store.add(null, com.jubayed.baithak.core.Task(Owner.ME, t, emptyList(), due)) } }
}

/** A month to pick a day from. */
fun daySheet(act: MainActivity, at: LocalDate?, pick: (LocalDate?) -> Unit) {
    val today = LocalDate.now(); var month = YearMonth.from(at ?: today); val c = act.look
    Sheet.show(act.stage) {
        val name = act.words("", Type.HEAD); val grid = act.column(); val sheet = this
        fun draw() {
            name.say(month.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, java.util.Locale.getDefault()) + " " + month.year); grid.removeAllViews(); val first = java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek
            grid.put(act.line { for (i in 0L..6L) put(act.words(first.plus(i).getDisplayName(java.time.format.TextStyle.NARROW_STANDALONE, java.util.Locale.getDefault()), Type.TINY, c.soft).apply { gravity = Gravity.CENTER }, 0, 28, 1f) }, FILL)
            var d = month.atDay(1).with(TemporalAdjusters.previousOrSame(first))
            repeat(6) { grid.put(act.line { repeat(7) { val x = d; d = d.plusDays(1); val inside = YearMonth.from(x) == month
                put(act.words(if (inside) "${x.dayOfMonth}" else "", Type.STRONG, if (x == at) c.ground else if (x < today) c.soft else c.ink).apply { gravity = Gravity.CENTER; fontFeatureSettings = "tnum"; if (inside) { press(if (x == at) round(c.ink, px(16)) else if (x == today) round(c.sunk, px(16)) else null, 16, give = .06f); contentDescription = com.jubayed.baithak.core.Said.day(x, today); tap("Button") { sheet.close { pick(x) } } } }, 0, 46, 1f) } }, FILL) }
        }
        body.put(act.line(24, 4, 12, 4) { put(name, 0, FIT, 1f); put(act.icon(R.drawable.ic_back, R.string.month_before) { month = month.minusMonths(1); draw() }.apply { scaleX = .8f }); put(act.icon(R.drawable.ic_forward, R.string.month_after) { month = month.plusMonths(1); draw() }) }, FILL)
        body.put(grid, FILL, l = 16, r = 16); draw(); if (at != null) body.put(act.button(act.getString(R.string.due_clear), Kind.BARE) { sheet.close { pick(null) } }, at = Gravity.CENTER_HORIZONTAL, t = 4)
    }
}
