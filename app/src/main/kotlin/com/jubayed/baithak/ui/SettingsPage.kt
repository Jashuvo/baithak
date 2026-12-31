package com.jubayed.baithak.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.jubayed.baithak.App
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.wire.Callers
import com.jubayed.baithak.data.Apps
import com.jubayed.baithak.data.Pace
import com.jubayed.baithak.core.brain.Fuller
import com.jubayed.baithak.core.voice.VoiceModels
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.data.Models
import com.jubayed.baithak.setup.Helper
import com.jubayed.baithak.work.LiveUpdate
import com.jubayed.baithak.work.Morning
import java.time.LocalTime

/** What the owner can choose. Every line says how it is set now. */
class SettingsPage(act: MainActivity) : ListPage(act) {
    override val address get() = "settings"; override val title get() = s(R.string.settings)
    private var brain = -1f

    private class Read(val names: Int, val fixes: List<Pair<String, String>>)
    override fun refresh() = load({ Read(app.store.listen.size, app.store.fixes()) }) { r -> show(r) }

    private inner class Lines(val out: ArrayList<Cell>) {
        fun head(id: Int) { out += Cell("head", id, id, make = { Head(it) }) { (it as Head).show(s(id)) } }
        /** One thing that is set: its name, how it is now or what it does, and a switch or nothing at the end. */
        fun row(id: Any, icon: Int, title: String, under: String?, on: Boolean? = null, share: Float? = null, bad: Boolean = false, does: () -> Unit) { out += Cell("set", id, listOf(title, under, on, share, bad), make = { SetRow(it) }) { v -> (v as SetRow).show(icon, title, under, on, share, bad, does) } }
        fun say(id: String, t: String) { out += Cell("say", id, t, make = { it.words("", Type.SMALL, look.soft).pad(24, 8, 24, 0) }) { (it as TextView).say(t) } }
    }

    private fun show(r: Read) {
        val p = app.prefs; val m = app.bench.models; val h = app.helper; val out = ArrayList<Cell>(); out += hero(s(R.string.settings)); val rules = p.rules
        Lines(out).apply {
            head(R.string.set_auto); row("auto", R.drawable.ic_note, s(R.string.set_auto_text), s(when (p.auto) { "on" -> R.string.set_auto_on; "ask" -> R.string.set_auto_ask; else -> R.string.set_auto_off })) { choice(R.string.set_auto_text, listOf("on" to R.string.set_auto_on, "ask" to R.string.set_auto_ask, "off" to R.string.set_auto_off), p.auto) { h.auto(it) } }
            if (h.step != Helper.Step.OLD_ANDROID) { val own = rules.keys.filter { it != Callers.PHONE }; row("apps", R.drawable.ic_calls, s(R.string.set_apps), if (own.isEmpty()) s(R.string.set_apps_go) else own.take(4).joinToString(", ") { Apps.label(act, it) }) { act.go(AppsPage(act)) }
                val sim = rules[Callers.PHONE] ?: "off"; row("sim", R.drawable.ic_call, s(R.string.set_phone), h.ear?.phone?.takeIf { sim != "off" }?.let { s(R.string.set_phone_no, it) } ?: s(howIs(sim))) { ruleSheet(act, Callers.PHONE) { refresh() } } }
            row("helper", R.drawable.ic_get, s(R.string.set_helper), s(when { h.step == Helper.Step.OLD_ANDROID -> R.string.set_helper_old; h.step == Helper.Step.READY && h.ear?.trouble == null -> R.string.helper_ready; h.step == Helper.Step.READY -> R.string.state_refused; h.doing != null -> h.doing!!; else -> R.string.set_helper_off })) { act.go(SetupPage(act)) }
            val up = LiveUpdate.allowed(act).takeIf { it == true || LiveUpdate.known(act) }; row("now", R.drawable.ic_wave, s(R.string.set_now), s(when (up) { null -> R.string.set_now_old; true -> R.string.set_now_on; else -> R.string.set_now_off })) { if (up != null) runCatching { act.startActivity(LiveUpdate.page(act)) }.onFailure { runCatching { act.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, act.packageName)) } } }

            head(R.string.set_speech); row("model", R.drawable.ic_quote, s(R.string.set_model), p.speech?.takeIf(m::has)?.let { s(nameOf(it)) } ?: s(R.string.state_model)) { act.go(SetupPage(act, choose = true)) }
            row("names", R.drawable.ic_edit, s(R.string.set_names), if (r.names == 0) s(R.string.set_names_why) else act.resources.getQuantityString(R.plurals.words, r.names, r.names)) { namesSheet(act) }
            if (r.fixes.isNotEmpty()) row("fixes", R.drawable.ic_check, s(R.string.set_fixes), r.fixes.take(3).joinToString(", ") { it.second }) { fixes(r.fixes) }
            row("apart", R.drawable.ic_people, s(R.string.set_voices), s(R.string.set_voices_text), p.apart) { p.apart = !p.apart; App.changed() }
            if (p.apart && !m.hasVoices) { val f = (m.fetch as? Models.Fetch.Going)?.takeIf { m.fetching(VoiceModels.pack) }; row("voices", R.drawable.ic_get, s(R.string.set_voices_get, (VoiceModels.pack.bytes / 1_000_000).toInt()), if (f != null) "${(f.share * 100).toInt()}%" else null, share = f?.share) { if (m.fetch !is Models.Fetch.Going) CallService.fetch(app, listOf(VoiceModels.pack)) } }
            row("live", R.drawable.ic_wave, s(R.string.set_live), s(R.string.set_live_text), p.live) { p.live = !p.live; App.changed() }

            head(R.string.set_notes); row("morning", R.drawable.ic_bell, s(R.string.set_morning), if (p.morning < 0) s(R.string.off) else s(R.string.set_morning_at, Tell.time(act, LocalTime.of(p.morning / 60, p.morning % 60)))) { morning() }
            row("brain", R.drawable.ic_spark, s(R.string.set_brain), if (brain >= 0) s(R.string.set_brain_copy, (brain * 100).toInt()) else (m.fetch as? Models.Fetch.Going)?.takeIf { it.fuller }?.let { s(R.string.fuller_going, (it.share * 100).toInt()) } ?: if (m.brain == null) s(R.string.set_brain_none) else if (!p.fuller) s(R.string.fuller_off) else s(R.string.fuller_on, m.brainName), share = brain.takeIf { it >= 0 } ?: (m.fetch as? Models.Fetch.Going)?.takeIf { it.fuller }?.share) { if (brain < 0) brainSheet() }

            head(R.string.set_private); row("keep", R.drawable.ic_mic, s(R.string.set_keep), s(when (p.keepDays) { 0 -> R.string.set_keep_none; 7 -> R.string.set_keep_week; 30 -> R.string.set_keep_month; else -> R.string.set_keep_all })) { choice(R.string.set_keep, listOf(0 to R.string.set_keep_none, 7 to R.string.set_keep_week, 30 to R.string.set_keep_month, -1 to R.string.set_keep_all), p.keepDays, R.string.set_keep_text) { p.keepDays = it; app.bench.sweep(); App.changed() } }
            row("tell", R.drawable.ic_share, s(R.string.set_tell), "“" + p.tell.ifEmpty { s(R.string.tell_text) } + "”") { tell() }
            row("delete", R.drawable.ic_bin, s(R.string.set_delete), null, bad = true) { Sheet.ask(stage, s(R.string.set_delete_ask), s(R.string.set_delete_text), s(R.string.delete)) { Desk.does { app.store.forgetEverything() }; stage.say(s(R.string.set_deleted)) } }
            say("private", s(R.string.set_private_text))

            head(R.string.set_about); row("pace", R.drawable.ic_clock, s(R.string.set_phone_page), s(R.string.set_phone_page_why)) { act.go(PacePage(act)) }
            row("licences", R.drawable.ic_page, s(R.string.set_licences), null) { licences() }
            say("about", s(R.string.set_about_text, runCatching { act.packageManager.getPackageInfo(act.packageName, 0).versionName }.getOrNull() ?: ""))
        }
        flow.show(out)
    }

    private fun <T> choice(title: Int, all: List<Pair<T, Int>>, now: T, text: Int? = null, pick: (T) -> Unit) = Sheet.show(stage) { title(s(title)); if (text != null) text(s(text)); for ((v, n) in all) row(0, s(n), on = v == now) { pick(v) } }
    /** Words for the others, to be copied. The app itself never sends them. */
    private fun tell() = Sheet.show(stage) { val p = app.prefs; val t = p.tell.ifEmpty { s(R.string.tell_text) }; title(s(R.string.set_tell)); text(s(R.string.set_tell_text)); body.put(act.words(t).apply { pad(18, 16, 18, 16); background = round(look.sunk, act.px(18)); setTextIsSelectable(true) }, FILL, l = 20, r = 20, t = 4, b = 8); row(R.drawable.ic_copy, s(R.string.copy)) { act.copy(t) }; row(R.drawable.ic_edit, s(R.string.set_tell_edit)) { Sheet.type(stage, s(R.string.set_tell), t, many = true) { n -> p.tell = if (n == s(R.string.tell_text)) "" else n; App.changed() } } }
    private fun morning() = Sheet.show(stage) { title(s(R.string.set_morning)); text(s(R.string.set_morning_text)); val now = app.prefs.morning; fun set(v: Int) { app.prefs.morning = v; Morning.plan(app); App.changed() }; for (t in listOf(8 * 60, 9 * 60, 10 * 60)) row(0, Tell.time(act, LocalTime.of(t / 60, 0)), on = now == t) { set(t) }; row(0, s(R.string.off), on = now < 0) { set(-1) } }
    private fun fixes(all: List<Pair<String, String>>) = Sheet.show(stage) { title(s(R.string.set_fixes)); text(s(R.string.set_fixes_text)); for ((h, t) in all) body.put(act.line(24, 0, 12, 0) { val line = this; minimumHeight = dp(52); put(act.words("$h  →  $t"), 0, FIT, 1f, r = 8); put(act.icon(R.drawable.ic_close, R.string.delete, look.soft) { line.here = false; Desk.does { app.store.unlearn(h) } }) }, FILL) }
    /** Fuller summaries: one tap to get them, and what can be done with them after that. A file of one's own still works. */
    private fun brainSheet() = Sheet.show(stage) {
        val m = app.bench.models; val p = app.prefs; val going = (m.fetch as? Models.Fetch.Going)?.fuller == true; title(s(R.string.set_brain)); text(s(R.string.set_brain_text))
        if (going) row(R.drawable.ic_close, s(R.string.fuller_stop)) { p.getting = null; m.cancel() }
        else if (m.brain == null && m.canFuller) row(R.drawable.ic_get, s(R.string.fuller_link), s(R.string.fuller_link_why, Tell.gb(m.offered.bytes))) { getFuller(act) }
        else if (m.older && m.canFuller) row(R.drawable.ic_get, s(m.why.first), s(m.why.second, Tell.gb(m.offered.bytes))) { getFuller(act) }
        else if (m.brain == null) text(s(R.string.fuller_small), act.look.bad)
        if (m.brain != null) { row(R.drawable.ic_spark, s(R.string.fuller_use), on = p.fuller) { p.fuller = !p.fuller; App.changed() }; if (p.fuller) row(R.drawable.ic_again, s(R.string.fuller_again), s(R.string.fuller_again_why)) { app.bench.fullerNow(asked = true); CallService.start(act, CallService.WORK) } }
        if (!going) row(R.drawable.ic_file, s(if (m.own == null) R.string.set_brain_add else R.string.set_brain_other)) { act.pickBrain() }
        if (m.brain != null) row(R.drawable.ic_bin, s(R.string.set_brain_remove), m.brainName, bad = true) { app.bench.rest(); Desk.does { m.removeBrain() } }
    }
    private fun licences() = Desk.read({ runCatching { act.assets.open("NOTICE.txt").bufferedReader().readText() }.getOrDefault("") }) { t -> Sheet.show(stage) { title(s(R.string.set_licences)); body.put(act.words(t, Type.SMALL, look.soft), FILL, l = 24, r = 24, b = 16) } }

    /** Copies the language model that was picked into the app's own folder. */
    fun brain(u: Uri) {
        val (name, size) = act.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) (c.getString(0) ?: "model") to c.getLong(1) else null } ?: ("model" to 0L); brain = 0f; refresh()
        java.lang.Thread { var why: String? = null; var told = 0f; try { act.contentResolver.openInputStream(u)!!.use { i -> app.bench.models.addBrain(name, i, size) { if (it - told > .01f) { told = it; brain = it; App.changed() } } } } catch (e: Exception) { why = e.message ?: "$e" }; act.runOnUiThread { brain = -1f; refresh(); why?.let { stage.say(it) } } }.start()
    }
}

/** One setting. */
class SetRow(c: Context) : LinearLayout(c) {
    private val look = c.look; private lateinit var title: TextView; private lateinit var under: TextView; private var does: () -> Unit = {}; private val sw = Switch(c) { does() }; private val seam = Seam(c); private val pic = c.picture(R.drawable.ic_gear)
    init { gravity = Gravity.CENTER_VERTICAL; pad(24, 10, 20, 10); minimumHeight = dp(64); press(); put(pic, 24, 24, r = 18); put(c.column { title = put(c.words("", Type.NAME), FILL); under = put(c.words("", Type.SMALL, look.soft, 3), FILL, t = 1); put(seam, FILL, t = 6) }, 0, FIT, 1f); put(sw, l = 12) }
    fun show(icon: Int, t: String, u: String?, on: Boolean?, share: Float?, bad: Boolean, go: () -> Unit) {
        pic.setImageResource(icon); pic.ink = if (bad) look.bad else look.ink; title.say(t); title.setTextColor(if (bad) look.bad else look.ink); under.say(u ?: ""); under.here = u != null; seam.here = share != null; if (share != null) seam.show(share); does = go; sw.here = on != null; if (on != null) sw.show(on); sw.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; sw.isClickable = false; sw.isFocusable = false
        tap(if (on != null) "Switch" else "Button") { if (on != null) sw.flip() else go() }; if (on != null) accessibilityDelegate = Role("Switch") { it.isCheckable = true; it.isChecked = sw.on }
    }
}

private fun howIs(rule: String?) = when (rule) { null -> R.string.set_app_as; "on" -> R.string.set_app_on; "ask" -> R.string.set_app_ask; else -> R.string.set_app_off }
/** What is done when a call begins in [pkg]. */
fun ruleSheet(act: MainActivity, pkg: String, then: () -> Unit) = Sheet.show(act.stage) { val phone = pkg == Callers.PHONE; val now = act.app.prefs.rules[pkg]; title(if (phone) act.getString(R.string.set_phone) else Apps.label(act, pkg)); if (phone) text(act.getString(R.string.set_phone_text))
    for (h in listOf(null, "on", "ask", "off")) { if (phone && h == null) continue; row(0, act.getString(howIs(h)), on = if (phone) (now ?: "off") == h else now == h) { act.app.helper.rule(pkg, h); then() } } }

/** Every app on this phone that people call with, and what is done when a call begins in it. */
class AppsPage(act: MainActivity) : ListPage(act) {
    override val address get() = "apps"; override val title get() = s(R.string.set_apps)
    override fun refresh() { val rules = app.prefs.rules; load({ Apps.here(act, rules).onEach { Apps.icon(act, it) } }) { l -> flow.show(listOf(hero(s(R.string.set_apps), s(R.string.set_apps_text))) + l.map { a -> val how = rules[a]; Cell("app", a, how, make = { AppLine(it) }) { v -> (v as AppLine).show(a, s(howIs(how)), how != null); v.tap("Button") { ruleSheet(act, a) { refresh() } } } }) } }
}
class AppLine(c: Context) : LinearLayout(c) {
    private val icon = AppIcon(c, 42); private lateinit var name: TextView; private lateinit var under: TextView
    init { gravity = Gravity.CENTER_VERTICAL; pad(24, 10, 24, 10); minimumHeight = dp(64); press(); put(icon, r = 16); put(c.column { name = put(c.words("", Type.NAME), FILL); under = put(c.words("", Type.SMALL, c.look.soft), FILL, t = 1) }, 0, FIT, 1f) }
    fun show(app: String, how: String, own: Boolean) { icon.show(app); name.say(Apps.label(context, app)); under.say(how); under.setTextColor(if (own) context.look.ink else context.look.soft) }
}

/** What the app's work costs this phone. Everything here was measured on it, and nothing of a call is in it. */
class PacePage(act: MainActivity) : ListPage(act) {
    override val address get() = "pace"; override val title get() = s(R.string.pace_title)
    override fun LinearLayout.tools() { put(act.icon(R.drawable.ic_share, R.string.pace_share) { all?.let { act.send(told(it)) } }) }
    private class All(val open: Int?, val fast: Int?, val battery: Int?, val minutes: Int, val warm: Int?, val memory: List<Pair<Int, Int>>, val told: Int?, val smooth: Pair<Float, Int>?, val room: Pair<Int, Int>, val whole: Int, val trouble: String?, val engine: String?, val pace: Pair<Int, Int>?, val cost: Int?, val heat: Int?, val first: Boolean?, val rested: Int?)
    private var all: All? = null
    override fun refresh() = load({ val p = app.pace; All(p.usual(Pace.Of.OPEN), p.last(Pace.Of.FAST), p.last(Pace.Of.BATTERY), p.last(Pace.Of.MINUTES) ?: 0, p.last(Pace.Of.WARM), listOf(R.string.pace_rest to Pace.Of.REST, R.string.pace_call to Pace.Of.CALL, R.string.pace_words to Pace.Of.WORDS, R.string.pace_brain to Pace.Of.BRAIN).mapNotNull { (n, k) -> p.last(k)?.let { n to it } }, p.last(Pace.Of.TOLD), p.smooth(), p.room(), app.bench.models.memoryMb.toInt(), p.trouble, p.engine, p.usual(Pace.Of.WRITES)?.let { (p.usual(Pace.Of.READS) ?: 0) to it }, p.last(Pace.Of.COST), p.last(Pace.Of.HEAT), p.first, p.last(Pace.Of.RESTED)) }) { all = it; show(it) }

    private fun size(mb: Int) = if (mb >= 1000) "%.1f GB".format(mb / 1000f) else "$mb MB"
    private fun long(s: Int) = if (s < 100) "$s s" else Said.long(s * 1000L)
    private fun show(a: All) {
        val out = ArrayList<Cell>(); out += hero(s(R.string.pace_title), s(R.string.pace_text)); val no = s(R.string.pace_none)
        fun two(id: String, make: Tiles.() -> Unit) { out += Cell("two", id, listOf(a.open, a.fast, a.battery, a.warm), make = { Tiles(it) }) { v -> (v as Tiles).make() } }
        two("a") { one.show(a.open?.let { "%.1f".format(it / 1000f) } ?: "–", a.open?.let { "s" }, s(R.string.pace_open), 0); two.show(a.fast?.let { "%.1f".format(it / 100f) } ?: "–", a.fast?.let { "×" }, s(R.string.pace_fast), 5) }
        two("b") { one.show(a.battery?.let { if (it < 1000) "%.1f".format(it / 100f) else "${it / 100}" } ?: "–", a.battery?.let { "%" }, if (a.battery != null) s(R.string.pace_battery_n, a.minutes) else s(R.string.pace_battery), -1); two.show(a.warm?.let { "${Math.round(it / 10f)}" } ?: "–", a.warm?.let { "°C" }, s(R.string.pace_warm), -1) }
        fun line(id: String, n: String, v: String, share: Float? = null, under: String? = null) { out += Cell("line", id, listOf(n, v, share, under), make = { GaugeRow(it) }) { (it as GaugeRow).show(n, v, share, under) } }
        fun head(n: Int) { out += Cell("head", n, n, make = { Head(it) }) { (it as Head).show(s(n)) } }
        head(R.string.pace_memory); if (a.memory.isEmpty()) line("none", no, ""); val most = a.memory.maxOfOrNull { it.second } ?: 1; for ((n, v) in a.memory) line("m$n", s(n), size(v), v / maxOf(most, a.whole / 3).toFloat())
        head(R.string.pace_smooth); if (a.smooth == null) line("none2", no, "") else { line("frames", s(R.string.pace_frames), "%.1f%%".format(minOf(a.smooth.first, 1f) * 100)); line("slow", s(R.string.pace_slow), "${a.smooth.second} ms") }
        head(R.string.pace_room); line("models", s(R.string.pace_models), size(a.room.first)); line("calls", s(R.string.home_calls), size(a.room.second)); if (a.told != null) { head(R.string.set_brain); line("told", s(R.string.pace_summary), long(a.told)); for ((n, v) in quiet(a)) line(n, n, v); engine(a)?.let { line("engine", s(R.string.pace_engine), it) }; a.pace?.let { (r, w) -> line("writes", s(R.string.pace_writes), "%.0f".format(w / 10f)); line("reads", s(R.string.pace_reads), "$r") } }
        if (a.trouble != null) { head(R.string.pace_trouble); line("trouble", s(R.string.pace_trouble_last), "", under = a.trouble) }
        flow.show(out)
    }
    /** What the notes of the last call cost the phone, and whether they left the screen alone. */
    private fun quiet(a: All) = listOfNotNull(a.cost?.let { s(R.string.pace_cost) to "%.1f%%".format(it / 100f) }, a.heat?.let { s(R.string.pace_heat) to "%.1f °C".format(it / 10f) }, if (a.engine != "gpu" || a.first == null) null else s(R.string.pace_first) to s(if (a.first) R.string.pace_yes else R.string.pace_no), if (a.engine != "gpu") null else a.rested?.let { s(R.string.pace_rested) to "$it%" })
    private fun engine(a: All) = when (a.engine) { "gpu" -> s(R.string.pace_gpu); "cpu" -> s(R.string.pace_cpu); "llama" -> s(R.string.pace_llama); else -> null }
    /** The same figures as plain words, to be sent on. */
    private fun told(a: All) = buildString {
        appendLine("Baithak ${runCatching { act.packageManager.getPackageInfo(act.packageName, 0).versionName }.getOrNull()}, ${app.pace.phone}, ${size(a.whole)}")
        fun up(id: Int, vararg x: Any) = Tell.up(s(id, *x))
        a.open?.let { appendLine("${up(R.string.pace_open)}: ${"%.2f".format(it / 1000f)} s") }; a.fast?.let { appendLine("${up(R.string.pace_words)}: ${s(R.string.pace_fast_n, "%.1f".format(it / 100f))}") }; a.battery?.let { appendLine("${up(R.string.pace_battery_n, a.minutes)}: ${"%.1f".format(it / 100f)}%") }; a.warm?.let { appendLine("${up(R.string.pace_warm)}: ${it / 10f} °C") }
        for ((n, v) in a.memory) appendLine("${s(R.string.pace_memory)}, ${s(n).replaceFirstChar(Char::lowercase)}: ${size(v)}"); a.smooth?.let { appendLine("${s(R.string.pace_frames)}: ${"%.1f".format(it.first * 100)}%, ${s(R.string.pace_slow).replaceFirstChar(Char::lowercase)}: ${it.second} ms") }; a.told?.let { appendLine("${s(R.string.pace_summary)}: ${long(it)}") }; engine(a)?.let { appendLine("${s(R.string.pace_engine)}: $it") }; for ((n, v) in quiet(a)) appendLine("$n: $v"); a.pace?.let { (r, w) -> appendLine("${s(R.string.pace_writes)}: ${"%.1f".format(w / 10f)}, ${s(R.string.pace_reads).replaceFirstChar(Char::lowercase)}: $r") }; a.trouble?.let { appendLine("${s(R.string.pace_trouble)}: $it") }; append("${s(R.string.pace_room)}: ${s(R.string.pace_models).replaceFirstChar(Char::lowercase)} ${size(a.room.first)}, ${s(R.string.home_calls).replaceFirstChar(Char::lowercase)} ${size(a.room.second)}")
    }
}
/** A name, its figure, and how much of the most that is. */
class GaugeRow(c: Context) : LinearLayout(c) {
    private lateinit var name: TextView; private lateinit var value: TextView; private val seam = Seam(c, still = true); private val under = c.words("", Type.SMALL, c.look.soft)
    init { orientation = VERTICAL; pad(24, 8, 24, 8); put(c.line { name = put(c.words("", Type.BODY), 0, FIT, 1f, r = 12); value = put(c.words("", Type.STRONG).apply { fontFeatureSettings = "tnum" }) }, FILL); put(seam, FILL, t = 4); put(under, FILL, t = 2) }
    fun show(n: String, v: String, share: Float?, u: String?) { name.say(n); value.say(v); seam.here = share != null; if (share != null) seam.show(share); under.here = u != null; under.say(u ?: "") }
}
