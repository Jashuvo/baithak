package com.jubayed.baithak.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.When
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Job
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.Live
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Words that several pages say the same way. */
object Tell {
    /** More voices than this in one call were not told apart but mixed up: then only names that the owner gave are shown. */
    const val CROWD = 8
    fun name(c: Context, call: Call): String = call.name ?: call.people.toSortedMap().values.map { it.substringBefore(' ') }.takeIf { it.isNotEmpty() }?.let { it.take(3).joinToString(", ") } ?: c.getString(when (call.source) { Source.CALL -> R.string.name_call; Source.MIC -> R.string.name_mic; Source.FILE -> R.string.name_file })
    fun time(c: Context, t: LocalTime): String = if (android.text.format.DateFormat.is24HourFormat(c)) "%d:%02d".format(t.hour, t.minute) else Said.time(t)
    fun day(c: Context, w: When, today: LocalDate?): String = Said.day(w.date, today) + (w.time?.let { ", " + time(c, it) } ?: "")
    /** A size as shops say it: 2.5 */
    fun gb(bytes: Long): String = "%.1f".format(bytes / 1e9)
    fun up(s: String) = s.replaceFirstChar(Char::uppercase)

    /** When a call was, as short as it can be said in a list: the time today, a day's name this week, else the date. */
    fun ago(c: Context, call: Call, today: LocalDate): String { val d = call.day; val n = java.time.temporal.ChronoUnit.DAYS.between(d, today); return when { n <= 0L -> time(c, call.info.began.toLocalTime()); n == 1L -> up(Said.day(d, today)); n < 7 -> d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, java.util.Locale.getDefault()); else -> d.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) + " " + d.dayOfMonth } }
    /** How far the work on a call is, or null when nobody is at it just now. */
    fun share(c: Context, call: Call): Float? = (c.applicationContext as com.jubayed.baithak.App).bench.doing?.takeIf { it.call == call.id }?.share
    /** "Writing the notes, 34% · about 9 min left". Below two minutes nobody needs to know. */
    private fun left(c: Context, s: String, d: Bench.Doing) = d.left?.takeIf { it > 1 }?.let { c.getString(R.string.stage_left, s, Said.long(it * 60_000L)) } ?: s
    /** What keeps the work on a call that is under way from going on just now, or null when nothing does. */
    private fun rests(c: Context, b: Bench, d: Bench.Doing) = if (b.held) c.getString(R.string.stage_held, (d.share * 100).toInt()) else if (b.cooling) c.getString(R.string.stage_cooling) else null
    /** How much is done of what is under way: never all of it before it is. */
    private fun far(d: Bench.Doing) = (d.share * 100).toInt().coerceIn(0, 99)
    /** What is being done about newer notes for a call that has notes already, or null when nothing is. */
    fun anew(c: Context, call: Call, b: Bench): String? { if (!call.renewed) return null; val d = b.doing?.takeIf { it.call == call.id }; return if (d == null) c.getString(if (b.held) R.string.anew_held else if (b.waits(call)) R.string.anew_plug else R.string.anew_wait) else rests(c, b, d) ?: left(c, c.getString(if (d.what == Bench.What.WORDS) R.string.anew_words else R.string.anew_at, far(d)), d) }
    /** Who wrote the notes, when, and how long that took. */
    fun by(c: Context, n: com.jubayed.baithak.core.CallNotes, b: Bench): String {
        val who = if (!n.told) c.getString(R.string.by_rules) else c.getString(R.string.by_model, if (n.made == 0L) c.getString(R.string.by_before) else b.models.called(n.by) ?: n.by); if (n.made == 0L) return who
        val at = java.time.Instant.ofEpochMilli(n.made).atZone(ZoneId.systemDefault()).toLocalDateTime(); return c.getString(R.string.by_when, who, Said.day(at.toLocalDate(), LocalDate.now()), time(c, at.toLocalTime())) + if (n.told && n.took >= 60) c.getString(R.string.by_took, Said.long(n.took * 1000L)) else ""
    }
    /** What a call still waits for, or null when its notes are done or there are notes to read until then. */
    fun stage(c: Context, call: Call, b: Bench): String? { if (call.renewed) return null; val d = b.doing?.takeIf { it.call == call.id }; return when {
        call.trouble == Bench.NO_MODEL -> c.getString(R.string.stage_model)
        call.trouble == Bench.NO_WORDS -> c.getString(R.string.stage_stuck)
        call.stage == Stage.LIVE && call.id == Live.call -> c.getString(R.string.stage_live)
        call.stage == Stage.LIVE -> c.getString(R.string.stage_reading)
        call.stage == Stage.WORDS -> d?.let { rests(c, b, it) ?: left(c, c.getString(R.string.stage_words_at, far(it)), it) } ?: c.getString(if (b.held) R.string.stage_held_wait else R.string.stage_words)
        call.stage == Stage.NOTES -> if (d == null) c.getString(if (b.held) R.string.stage_held_wait else R.string.stage_notes_wait) else rests(c, b, d) ?: if (d.what == Bench.What.VOICES) left(c, c.getString(R.string.stage_voices, far(d)), d) else if (b.fuller) left(c, c.getString(R.string.stage_notes_at, far(d)), d) else c.getString(R.string.stage_notes)
        call.stage == Stage.EMPTY -> c.getString(R.string.stage_empty)
        else -> null
    } }
    /** What someone in a call is called there; null when nobody can know who is talking. */
    fun label(c: Context, call: Call, voice: Int): String? = when { call.flat -> null; voice == 0 -> c.getString(R.string.owner_me); call.people[voice] != null -> call.people[voice]; call.voices > CROWD -> null; call.voices > 1 -> c.getString(R.string.speaker_n, voice); else -> call.info.them }
    fun short(c: Context, call: Call, voice: Int): String? = label(c, call, voice)?.let { if (voice in call.people || call.voices <= 1 && voice == 1 && call.name != null) call.info.short(voice) else it }

    fun owner(c: Context, j: Job): String = when (j.task.owner) { Owner.ME -> c.getString(R.string.owner_me); Owner.THEM -> j.task.ownerName ?: j.name?.substringBefore(' ') ?: c.getString(R.string.owner_them); Owner.BOTH -> c.getString(R.string.owner_both); Owner.OTHER -> j.task.ownerName ?: c.getString(R.string.owner_someone) }
    /** The thread a task hangs on: the owner's, or that of whoever has to do it. */
    fun hue(j: Job): Int = if (mine(j.task)) 0 else Hue.of(j.task.ownerName ?: j.name, j.call ?: 0)
    /** By when if [day], whose it is if [who], and from which call if [with]. */
    fun under(c: Context, j: Job, today: LocalDate, who: Boolean = true, with: Boolean = false, day: Boolean = true): String = listOfNotNull(
        j.task.due?.let { if (day) up(day(c, it, today)) else it.time?.let { t -> time(c, t) } }, owner(c, j).takeIf { who },
        j.name?.takeIf { with && !(who && j.task.owner == Owner.THEM && j.task.ownerName == null) }, if (!j.task.agreed) c.getString(R.string.task_asked) else null,
    ).joinToString("  ·  ")
    fun late(t: Task, today: LocalDate) = !t.done && t.due != null && t.due!!.date < today
    fun mine(t: Task) = t.owner == Owner.ME || t.owner == Owner.BOTH
}

// What leaves the app, and only when it is asked to

fun MainActivity.copy(text: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Baithak", text)); if (android.os.Build.VERSION.SDK_INT < 33) stage.say(getString(R.string.copied)) }
fun MainActivity.send(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
fun MainActivity.calendar(t: Task) { runCatching { startActivity(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, t.text.trimEnd('.')).apply { t.due?.let { d -> if (d.time == null) putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true); putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, d.date.atTime(d.time ?: LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()) } }) }.onFailure { stage.say(getString(R.string.no_calendar)) } }
