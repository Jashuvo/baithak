package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.CallInfo
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Chapter
import com.jubayed.baithak.core.Dates
import com.jubayed.baithak.core.Line
import com.jubayed.baithak.core.Numbers
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.Text.capital
import com.jubayed.baithak.core.Topic
import com.jubayed.baithak.core.Typed
import com.jubayed.baithak.core.Utterance

/**
 * Notes written by the language model, with the rules' notes ([draft]) as its judge.
 *
 * The whole call is read at once where it fits, and in parts where it does not; what the parts brought is then sorted
 * into the main subjects of the call, wherever in it they came up. Every line that the model writes must
 * name the lines of the transcript it comes from, and is checked against them: a figure, a name or a job that was
 * never said there is thrown out. The to-dos that the rules have found are put to the model, which drops what is none,
 * says the others clearly and adds what is missing. So it can put things better than the rules do, find what they missed
 * and drop what they misread, but it cannot make things up unnoticed.
 */
class Scribe(private val brain: Brain, private val info: CallInfo, private val transcript: List<Utterance>, private val draft: CallNotes, private val jots: List<String> = emptyList()) {
    private val bangla = Text.isBangla(transcript.joinToString(" ") { it.text })
    private val dates = Dates(info.began)
    internal val check = Check(transcript, info, jots)
    private val place = transcript.withIndex().associate { it.value.id to it.index }

    /** A stretch of the call on one subject, as one reading found it, and how long they were at it. */
    private class Section(val title: String, val result: String, val points: List<Line>, val ms: Long = 0, val shown: Boolean = false, val at: IntRange = IntRange.EMPTY)
    private class Part(val sections: List<Section>, val decisions: List<Line>, val tasks: List<Task>, val questions: List<Line>)
    /** Where somebody shows how something is done, that is written up as instructions, over all parts of the call. */
    private var part = emptySet<Int>()
    private val guide by lazy { Guide(talk.map { typed(it.text) }, { t, share -> check.holds(t, null, share) }, { t -> listOfNotNull(check.place(t, part)) }, ::finish) }
    private val nothing = Part(emptyList(), emptyList(), emptyList(), emptyList())

    /** What one person said in one go, which the model reads as one line under the first [ids]. */
    class Go(val ids: List<Int>, val voice: Int, val text: String) { val id get() = ids[0] }
    /** The talk without what only says "I am listening", and with what belongs together in one line: a third less to read, and nothing lost. */
    internal val talk: List<Go> = ArrayList<Go>().also { out ->
        var end = 0L; var asked = false
        for (u in transcript) {
            val t = Text.clean(u.text); val nod = NOD.matches(t); if (t.isEmpty() || nod && !asked) continue
            val last = out.lastOrNull()
            if (last != null && last.voice == u.voice && u.startMs - end < 15_000 && last.text.length + t.length < 420) out[out.lastIndex] = Go(last.ids + u.id, u.voice, last.text + " " + t) else out += Go(listOf(u.id), u.voice, t)
            end = u.endMs; asked = t.endsWith('?')
        }
        if (out.isEmpty()) transcript.mapTo(out) { Go(listOf(it.id), it.voice, it.text) }
    }
    private val goOf = HashMap<Int, Go>().also { m -> for (g in talk) for (i in g.ids) m[i] = g }

    /**
     * [step] hears how far it is, 0 to 1, and can stop the work by returning false; then the draft stands. [soon] gets
     * what is there after every part of a long call, so that its owner has something to read while the rest is written.
     */
    fun write(name: String, soon: (CallNotes) -> Unit = {}, step: (Float) -> Boolean = { true }): CallNotes {
        val parts = split(); val read = ArrayList<Part>(); val free = brain.free; val long = parts.size > 1; val all = parts.size + if (long) 1.1f else .45f
        for ((i, p) in parts.withIndex()) {
            if (!step(i / all)) return draft
            chat.clear(); part = p.flatMap { it.ids }.toSet(); shows = !bangla && Guide.shown(p.map { it.text })
            val x = if (shows) shown(p) { share -> step((i + share * .8f) / all) } else part(p) { share -> step((i + share * .7f) / all) }; if (over) return draft
            read += Part(x.sections, x.decisions, todos(p) { share -> step((i + .8f + share * .18f) / all) }, x.questions); if (over) return draft
            if (long && i < parts.lastIndex) sections(read.flatMap { it.sections }).let { l -> if (l.isNotEmpty()) soon(guided(draft.copy(title = "", overview = emptyList(), tasks = emptyList(), decisions = emptyList(), questions = emptyList(), facts = emptyList(), risks = emptyList(), people = emptyList(), by = name, chapters = chapters(l), points = emptyList(), topics = plain(l)))) }
        }
        if (long) { chat.clear(); shows = false }; val steps = guide.steps.toList()
        if (!step(parts.size / all)) return draft
        val sections = sections(read.flatMap { it.sections }); if (sections.isEmpty()) return draft
        val talked = sections.filter { !it.shown }; val topics = if (talked.size > (if (steps.isEmpty()) 1 else 6) && long) sorted(talked) { step((parts.size + it * .65f) / all) } else plain(talked); if (over) return draft
        val points = topics.flatMap { it.points }
        val decisions = one(read.flatMap { it.decisions }); val tasks = read.flatMap { it.tasks }.let { l -> val out = ArrayList<Task>(); for (t in l) if (out.none { it.owner == t.owner && same(it.text, it.from, t.text, t.from) }) out += t; out.sortedBy { it.from.firstOrNull() ?: 0 } }; val questions = one(read.flatMap { it.questions }).filter { it.text.endsWith("?") }.takeLast(6)
        val (title, told) = whole(if (long) null else parts[0], topics, decisions, tasks) { step((parts.size + (if (long) .65f else 0f) + it * .4f) / all) }; if (over) return draft
        step(1f)
        // Where there are topics, they are what the reader came for: the summary stays short enough to show them on the first screen.
        val overview = brief(worth(told.flatMap(::thoughts), title), tasks).ifEmpty { points.take(4) }.take(if (topics.size > 2) 3 else 6)
        // A model that says next to nothing about a call of which there is much to say does not take the place of the rules.
        if (overview.size + points.size + steps.sumOf { it.does.size } < 3 && draft.overview.size > 1) return draft
        // What the rules picked out as worth keeping stands in the topics by now, in clearer words.
        return guided(draft.copy(facts = emptyList(), title = title ?: draft.title, overview = overview, tasks = tasks.map(::undated), decisions = decisions, questions = questions, by = name, chapters = chapters(sections).ifEmpty { draft.chapters }, points = emptyList(), risks = emptyList(), topics = topics))
    }
    private fun guided(n: CallNotes) = n.copy(steps = guide.steps.toList(), needs = guide.needs.toList(), tools = guide.places(), troubles = guide.troubles.toList())

    /** Each section as a topic of its own, with the time that was spent on it. */
    private fun plain(l: List<Section>): List<Topic> = l.filter { !it.shown }.map { Topic(it.title, it.result, it.points, it.ms) }

    /**
     * The main subjects of a long call: a handful that someone can take in, each put together from the small ones that
     * the parts brought. Which belong together is told by the words of the talk ([Subjects]); the model names each and
     * says where it ended. What it writes is held against the talk like everything else.
     */
    private fun sorted(l: List<Section>, step: (Float) -> Boolean): List<Topic> {
        val said = l.map { x -> transcript.slice(x.at).flatMap { Text.content(it.text) } + Text.content(x.title) }
        val all = Subjects.divide(said); return all.mapIndexed { n, range ->
            val of = l.slice(range); val ms = of.sumOf { it.ms }; if (of.size == 1) return@mapIndexed Topic(of[0].title, of[0].result, of[0].points, ms)
            val points = of.flatMap { it.points }; var k = 0
            val told = buildString { appendLine("Notes of one stretch of a call with ${others()}, in the order it went:"); of.forEach { x -> appendLine("${x.title}:"); x.points.forEach { appendLine("${++k}. ${it.text}") }; if (x.result.isNotEmpty()) appendLine("In the end: ${x.result}") }; appendLine() }
            val m = ask(null, told + JOIN, JOINED, 320, 700f) { step((n + it) / all.size) } ?: emptyMap<String, Any>(); if (over) return emptyList()
            // What the model holds to be weightiest, and something of every stretch that it passed over.
            val keep = numbers(m["keep"]).mapNotNull { points.getOrNull(it - 1) }; val most = maxOf(4, minOf(8, of.size + 1))
            val shown = worth(keep + together(of.map { x -> if (x.points.any { it in keep }) emptyList() else x.points.take(1) }) + together(of.map { it.points })).take(most).sortedBy { it.from.first() }
            val longest = of.maxByOrNull { it.ms }!!; Topic(title(m) ?: longest.title, result(m, null) ?: longest.result.ifEmpty { of.last().result }, shown, ms)
        }
    }
    /** The points of the stretches that belong to one subject: from each its first, then its next, until there are enough, in the order they were said. */
    private fun together(l: List<List<Line>>): List<Line> {
        val out = ArrayList<Line>(); for (k in 0 until (l.maxOfOrNull { it.size } ?: 0)) for (p in l) { val x = p.getOrNull(k) ?: continue; if (out.size < 8 && out.none { alikeText(it.text, x.text) }) out += x }
        return out.sortedBy { it.from.first() }
    }
    private fun alikeText(a: String, b: String) = Text.overlap(Text.content(a), Text.content(b)) >= .75

    /** The day stands under a to-do, so its words need not say it again: "Ask Farhan and let you know tomorrow", tomorrow. "The slides for Monday" are another matter. */
    private fun undated(t: Task): Task {
        val w = dates.all(t.text).lastOrNull { it.date == t.due?.date && it.time == null && !it.range.isEmpty() } ?: return t
        val before = t.text.substring(0, w.range.first).trimEnd(); val after = t.text.substring(w.range.last + 1)
        if (after.startsWith("'") || after.startsWith("’") || OF_THAT_DAY.containsMatchIn(before)) return t
        val rest = (before.replace(BY, "") + " " + after.trim()).trim().trimEnd(','); return if (Text.words(rest).size < 3) t else t.copy(text = rest)
    }
    /** The to-dos stand right below the summary, so where it is long, what only says one of them again goes first. */
    private fun brief(l: List<Line>, tasks: List<Task>): List<Line> {
        val out = l.toMutableList(); val jobs = tasks.map { Text.content(it.text) }
        for (x in l.drop(1)) if (out.size > 4 && Text.content(x.text).let { c -> jobs.any { it.size > 2 && Text.overlap(c, it) >= .55 } }) out -= x
        return out.take(6)
    }
    /** "The budget was approved. The rollback test is on Thursday." is two thoughts, and each gets its line. A short line, or one that leans on the sentence before it, stays whole. */
    private fun thoughts(l: Line): List<Line> {
        if (l.text.length < 110) return listOf(l)
        val out = ArrayList<String>(); for (p in l.text.split(ENDS)) if (out.isNotEmpty() && (p.length < 25 || LEANS.containsMatchIn(p))) out[out.lastIndex] += " $p" else out += p
        return out.map { l.copy(text = it) }
    }
    /** Lines that say something, and not what another one, or the [title], has said already. */
    private fun worth(l: List<Line>, title: String? = null): List<Line> { val out = ArrayList<Line>(); val head = title?.let(Text::content).orEmpty(); val names = (listOfNotNull(info.name) + info.people.values + "the call").flatMap(Text::content).toSet(); for (x in l) { val c = Text.content(x.text); if ((c.toSet() - names).size < 2 || head.isNotEmpty() && head.containsAll(c) || out.any { Text.overlap(c, Text.content(it.text)) >= .8 }) continue; out += x }; return out }
    /** Without the sentences that only say again what stands above them. */
    private fun fresh(l: List<Line>): List<Line> { val seen = ArrayList<List<String>>(); return l.mapNotNull { x -> val left = x.text.split(Regex("(?<=[.!?।])\\s+")).filter { s -> val c = Text.content(s); (seen.none { Text.overlap(c, it) >= .72 }).also { if (it) seen += c } }; if (left.isEmpty()) null else x.copy(text = left.joinToString(" ")) } }
    private fun one(l: List<Line>): List<Line> { val out = ArrayList<Line>(); for (x in l) if (out.none { same(it.text, it.from, x.text, x.from) }) out += x; return out.sortedBy { it.from.first() }.take(12) }
    /** What was talked about, in order. A subject that goes on in the next part is one. */
    private fun sections(found: List<Section>): List<Section> {
        val l = (found.map { t -> Section(t.title, t.result, worth(t.points), t.ms) } + guide.steps.mapNotNull { s -> val p = (s.does + s.mind).filter { it.from.isNotEmpty() }; if (p.isEmpty()) null else Section(s.title, "", p, shown = true) }).filter { it.points.isNotEmpty() }.sortedBy { start(it) }.let { all -> val c = chapters(all); all.mapIndexed { i, t -> Section(t.title, t.result, t.points, c[i].toMs - c[i].fromMs, t.shown) } }
        val out = ArrayList<Section>(); val seen = ArrayList<Line>()
        for (t in l) {
            if (t.shown) { out += t; continue }
            val p = t.points.filter { x -> seen.none { Text.overlap(Text.content(it.text), Text.content(x.text)) >= .8 } }; seen += p
            val i = out.indexOfLast { if (it.shown) return@indexOfLast false; val a = Text.content(it.title); val b = Text.content(t.title); a.isNotEmpty() && Text.overlap(a, b) >= .6 }
            if (i >= 0 && (i >= out.size - 3 || p.isEmpty() || guide.steps.isNotEmpty())) out[i] = Section(out[i].title, t.result.ifEmpty { out[i].result }, (out[i].points + p).take(8), out[i].ms + t.ms) else if (p.isNotEmpty()) out += Section(t.title, t.result, p, t.ms)
        }
        out.sortBy(::start); val c = chapters(out)
        return out.mapIndexed { i, t -> Section(t.title, t.result, t.points, t.ms, t.shown, (if (i == 0) 0 else c[i].first)..c[i].last) }
    }
    private fun start(t: Section) = t.points.minOf { it.from.first() }
    private fun chapters(l: List<Section>): List<Chapter> { val starts = l.map { t -> place[t.points.minOf { it.from.first() }] ?: 0 }; return l.mapIndexed { i, t -> val last = (starts.getOrNull(i + 1)?.minus(1) ?: transcript.lastIndex).coerceAtLeast(starts[i]); Chapter(t.title, transcript[starts[i]].startMs, transcript[last].endMs, t.points, starts[i], last) } }
    private fun minutes() = (transcript.last().endMs - transcript.first().startMs) / 60_000 + 1

    private fun who(g: Go) = if (g.voice == 0) "You" else info.short(g.voice).capital()
    /** The voice that goes by [name], if one does. */
    private fun voice(name: String): Int? = if (!info.many) null else (1..info.voices).firstOrNull { info.short(it).equals(name, true) || info.name(it).equals(name, true) }
    /** The transcript as the model reads it. It stands first in everything that is asked, so that it is read only once. */
    private fun heard(lines: List<Go>) = buildString { appendLine("Transcript:"); lines.forEach { appendLine((if (brain.free) "" else "[${it.id}] ") + "${who(it)}: ${typed(it.text)}") }; if (jots.isNotEmpty()) { appendLine(); appendLine("What you typed during the call:"); jots.forEach { appendLine("- $it") } }; appendLine() }

    /** Parts of the call small enough to read at once, about as long as each other, each beginning with the last lines of the one before. */
    internal fun split(): List<List<Go>> {
        // Bangla costs a small model several tokens a word, so it is counted by length and not guessed by words.
        fun cost(g: Go) = if (Text.isBangla(g.text)) g.text.length else (g.text.length / 3.7).toInt() + 9
        val room = minOf(brain.context - ANSWER - 900, AT_ONCE); val whole = talk.sumOf(::cost); val each = minOf(room, whole / maxOf(1, (whole + room - 1) / room) + 160)
        val out = ArrayList<List<Go>>(); var part = ArrayList<Go>(); var used = 0
        for (g in talk) {
            val c = cost(g)
            // A question at the end of a part goes with its answer, which the next part begins with.
            if (used + c > each && part.size > 4) { out += part.dropLastWhile { it.text.endsWith('?') && it.id > part[part.size - 3].id }; part = ArrayList(part.takeLast(2)); used = part.sumOf(::cost) }
            part += g; used += c
        }
        if (part.size > 3 || out.isEmpty()) out += part else out[out.lastIndex] = out.last() + part
        return out
    }

    private var over = false
    /** Whether somebody shows how something is done in the part at hand. */
    private var shows = false
    /** What was asked and answered about the part at hand, by turns: with it, the next question goes on from there and the talk is read only once. */
    private val chat = ArrayList<String>()
    private fun say(user: String, grammar: String?, most: Int, long: Float, step: (Float) -> Boolean): String {
        // What does not fit any more is left out: first what was asked in between, then everything but the talk itself.
        fun fits() = chat.sumOf(brain::count) + brain.count(user) + most < brain.context - 200
        if (!fits() && chat.size > 2) while (chat.size > 2) chat.removeAt(chat.lastIndex)
        if (!fits() && chat.isNotEmpty()) { val talk = chat[0].substringBefore("\n\n") + "\n\n"; chat.clear(); if (!user.startsWith(talk)) return say(talk + user, grammar, most, long, step) }
        val a = brain.answer(system(), user, grammar, most, chat.toList()) { t -> step((t.length / long).coerceAtMost(.97f)).also { if (!it) over = true } }
        if (!over) { chat += user; chat += a }; return a
    }
    /** Asks for JSON. An engine that holds the answer to its [grammar] reads [lines] first every time, which it knows by then; a free one goes on in the same talk. */
    private fun ask(lines: List<Go>?, what: String, grammar: String, most: Int, long: Float, step: (Float) -> Boolean): Map<*, *>? {
        if (brain.free && lines != null) return listed(Json.readLoose(say(if (chat.isEmpty()) heard(lines) + what else what, null, most, long, step)))
        val a = brain.answer(system(), lines?.let(::heard).orEmpty() + what, if (brain.free) null else grammar, most) { t -> step((t.length / long).coerceAtMost(.97f)).also { if (!it) over = true } }
        return listed(if (brain.free) Json.readLoose(a) else Json.readCut(a))
    }
    /** A list by itself is the to-dos: they are all that is asked for as one. */
    private fun listed(x: Any?): Map<*, *>? = x as? Map<*, *> ?: (x as? List<*>)?.let { mapOf("tasks" to it) }
    private fun Map<*, *>.items(k: String) = (this[k] as? List<*>).orEmpty().mapNotNull { if (it is String) mapOf("text" to it) else it as? Map<*, *> }

    /** What of [lines] comes after the last step that was written down, if somebody goes on showing there. */
    private fun left(lines: List<Go>): List<Go>? {
        val at = lines.withIndex().associate { it.value.id to it.index }; val last = guide.steps.flatMap { s -> s.does.flatMap { it.from } }.mapNotNull { at[goOf[it]?.id] }.maxOrNull() ?: return null
        return lines.drop(last + 1).takeIf { it.size > 2 && Guide.shown(it.map(Go::text)) }
    }

    /** A part in which somebody shows how something is done: first the work itself, then what it needs, then whatever else was said. */
    private fun shown(lines: List<Go>, step: (Float) -> Boolean): Part {
        val had = guide.others.size
        guide.steps(say(heard(lines) + guide.ask(), null, 1_600, 4_500f) { step(it * .6f) }); if (over) return nothing
        // A small model now and then stops after its first steps, or passes over the end.
        for (n in 1..2) { val rest = left(lines) ?: break; guide.steps(say(guide.goOn(who(rest[0]), typed(rest[0].text)), null, 1_300, 3_000f) { step(.6f) }); if (over) return nothing }
        guide.lists(say(Guide.LISTS, null, 700, 1_500f) { step(.6f + it * .2f) }); if (over) return nothing
        guide.others(say(Guide.OTHERS, null, 500, 900f) { step(.8f + it * .2f) }); if (over) return nothing
        return Part(guide.others.drop(had).map { t -> Section(check.plain(t.title), "", t.points.map { x -> if (x.from.isEmpty()) x.copy(from = listOf(lines[0].id)) else x }) }, emptyList(), emptyList(), emptyList())
    }
    private fun numbers(x: Any?) = (x as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }.distinct()
    private fun title(x: Map<*, *>): String? = (x["title"] as? String)?.trim()?.trim('.', '"')?.takeIf { it.length > 2 }?.let(check::plain)?.capital()
    /** What came of a subject, if it was really said, near the lines [from] or anywhere. */
    private fun result(x: Map<*, *>, from: List<Int>?): String? = (x["result"] as? String)?.trim()?.let(::uncut)?.takeIf { it.length > 12 && !EMPTY.containsMatchIn(it) && check.holds(it, null) }?.let(::finish)

    /** A line that the model wrote, tied to the place it speaks of: the one it names, or else the one it was plainly made from. */
    private fun line(x: Map<*, *>, ids: Set<Int>, wide: Boolean = false): Line? {
        val t = (x["text"] as? String)?.trim()?.let(::uncut)?.takeIf { it.length > 3 } ?: return null
        val from = numbers(x["lines"]).filter { it in ids }
        // One line that the model read can be several of the transcript: the one that says it best is where a tap goes.
        if (from.isNotEmpty() && check.holds(t, from.flatMap(::around))) return Line(finish(t), from.map { i -> around(i).let { l -> if (l.size > 1) check.place(t, l.toSet()) ?: i else i } }.distinct())
        check.place(t, ids.flatMap(::around).toSet())?.let { return Line(finish(t), listOf(it)) }
        // Put together from what several people said: it goes to the line that has most of it.
        if (!wide || !check.holds(t, null, .5)) return null; val c = Text.content(t).toSet()
        return transcript.maxByOrNull { u -> Text.content(u.text).toSet().let { d -> d.count { it in c } * 100 - d.size } }?.takeIf { u -> c.isNotEmpty() && Text.content(u.text).toSet().count { it in c } >= minOf(2, c.size) }?.let { Line(finish(t), listOf(it.id)) }
    }

    private fun around(id: Int): List<Int> = goOf[id]?.ids ?: listOf(id)

    private fun part(lines: List<Go>, step: (Float) -> Boolean): Part {
        val ids = lines.map { it.id }.toSet()
        // Left to itself a small model now and then stops after its first subject and passes over the rest. How much was said tells how many there are at least.
        val least = (lines.sumOf { Text.words(it.text).size } / 140).coerceIn(1, 4)
        val m = ask(lines, PART.replace("one to five", if (least > 1) "${COUNT[least]} to ${COUNT[least + 2]}" else "one to three"), GRAMMAR.replace("topic){0,5}", "topic){${least - 1},5}"), ANSWER, 4_200f, step) ?: return nothing
        return Part(
            m.items("topics").mapNotNull { t -> val name = title(t) ?: return@mapNotNull null; val p = t.items("points").mapNotNull { line(it, ids) }; if (p.isEmpty()) null else Section(name, result(t, p.flatMap { it.from }) ?: "", p) },
            m.items("decisions").mapNotNull { line(it, ids) }.map { it.copy(on = dates.first(it.text) ?: it.from.firstNotNullOfOrNull { id -> dates.first(said(id)) }) },
            emptyList(),
            m.items("questions").mapNotNull { line(it, ids) },
        )
    }

    /** One to-do as the model wrote it, or null when nobody in the call can be meant or the words were never said. */
    /** [asked]: the model had the whole call before it. */
    internal fun task(x: Map<*, *>, ids: Set<Int>, nobody: Boolean = false, asked: Boolean = false): Task? {
        val l = line(if (x["text"] == null) x + ("text" to (x["task"] ?: x["to-do"] ?: x["todo"])) else x, ids, asked) ?: return null; val due = (x["due"] as? String)?.takeIf { it.isNotBlank() }; val whose = (x["who"] as? String).orEmpty().trim(); val v = voice(whose)
        // A small model that did not understand copies whole lines of the talk. A to-do is short.
        if (Text.words(l.text).size > 24 || TALK.containsMatchIn(l.text) || !bangla && SPOKEN.containsMatchIn(l.text)) return null
        val o = when { nobody -> Owner.OTHER; whose.equals("me", true) || whose.equals("you", true) -> Owner.ME; v != null -> Owner.THEM; info.many && whose.equals("them", true) -> Owner.OTHER; whose.equals("both", true) -> Owner.BOTH; whose.equals("them", true) || whose.equals(info.themShort, true) || info.name?.contains(whose, true) == true -> Owner.THEM; else -> Owner.OTHER }
        if (o == Owner.OTHER && !whose.equals("them", true) && !check.named(whose)) return null
        // A day counts only if it was said in the lines the task comes from. Where the same was spoken of twice, the one with the day is meant.
        val want = due?.let(dates::first); var from = l.from; var day = from.flatMap { dates.all(said(it)) }.firstOrNull { it.date == want?.date } ?: want?.takeIf { check.holds(due!!, from) }
        if (day == null && want != null && numbers(x["lines"]).isEmpty()) { val c = Text.content(l.text).toSet(); transcript.filter { it.id in ids.flatMap(::around) && dates.all(it.text).any { d -> d.date == want.date } }.maxByOrNull { u -> Text.content(u.text).toSet().count { it in c } }?.takeIf { u -> Text.content(u.text).any { it in c } }?.let { from = listOf(it.id); day = want } }
        // "Then ask Omar tomorrow", said to somebody who has just offered to do it, is theirs, though a small model reads it as said to the reader.
        val to = if (o == Owner.ME && info.many) meant(from.last())?.takeIf { it in info.people } else null; if (to != null) return Task(Owner.THEM, l.text.trimEnd('.'), from, day, ownerName = info.name(to))
        return Task(o, l.text.trimEnd('.'), from, day, ownerName = if (v != null) info.name(v) else whose.takeIf { o == Owner.OTHER && !it.equals("them", true) })
    }

    /** Whom somebody other than the reader speaks to in the line [id]: who spoke of themselves right before it, unless the reader says yes to it. */
    private fun meant(id: Int): Int? {
        val g = goOf[id] ?: return null; val i = talk.indexOf(g); val b = talk.getOrNull(i - 1) ?: return null; val n = talk.getOrNull(i + 1)
        if (g.voice == 0 || b.voice == 0 || b.voice == g.voice || !SELF.containsMatchIn(b.text) || n != null && n.voice == 0 && YES.containsMatchIn(n.text)) return null
        return b.voice
    }

    /**
     * What is to be done. The model finds it and puts it so that it can be done from the note alone. The rules find
     * nearly everything that sounds like a promise, and much that is none: they say who was speaking and on what day it
     * is due, and what they are sure of is not lost. Shown their list, a small model copies it, sense or no sense.
     */
    private fun todos(lines: List<Go>, step: (Float) -> Boolean): List<Task> {
        val ids = lines.map { it.id }.toSet(); val within = lines.flatMap { it.ids }.toSet(); val rules = draft.tasks.filter { t -> t.from.any { it in within } }.take(14)
        val found = ask(lines, (if (shows) "The steps above are no to-dos by themselves. " else "") + TODO + (if (brain.free) TODO_SHAPE else ""), TASKS, 900, 1_400f, step)?.takeIf { it["tasks"] is List<*> }?.items("tasks")?.mapNotNull { task(it, ids) }
            // An answer that cannot be read leaves the rules' own judgement: a day that was named is a good sign.
            ?: return rules.filter { it.agreed && it.due != null }
        return settled(found, rules)
    }

    /** The to-dos that a model [found], with what the [rules] know of them for certain. [asked]: it had the whole call before it, and is believed without a word of promise near by. */
    internal fun settled(found: List<Task>, rules: List<Task>, asked: Boolean = false): List<Task> {
        val out = ArrayList<Task>()
        for (t in found) {
            // The rules know for certain who was speaking, so on whose task it is, and on the day, their word stands.
            val known = rules.maxByOrNull { alike(it.text, it.from, t.text, t.from) }?.takeIf { same(it.text, it.from, t.text, t.from) }
            // What everybody does every time is a step, not a to-do.
            if (known?.due == null && t.due == null && (t.owner == Owner.ME || t.owner == Owner.BOTH) && guide.steps.any { s -> s.does.any { Text.overlap(Text.content(it.text), Text.content(t.text)) >= .6 } }) continue
            if (!asked && known == null && t.due == null && !bangla && t.from.none { PLEDGE.containsMatchIn(said(it)) }) continue
            val x = if (known == null) t else t.copy(owner = known.owner, ownerName = known.ownerName, due = known.due ?: t.due, agreed = known.agreed, from = (known.from + t.from).distinct())
            if (out.none { it.owner == x.owner && same(it.text, it.from, x.text, x.from) }) out += x
        }
        // A promise with a day on it is not lost because the model passed over it, as long as it can be understood by itself.
        for (t in rules) if (t.agreed && t.due != null && !VAGUE.containsMatchIn(t.text) && out.none { same(it.text, it.from, t.text, t.from) }) out += t
        return out
    }

    /** The day that a line names, or that was named where it was said. */
    internal fun day(l: Line) = dates.first(l.text) ?: l.from.firstNotNullOfOrNull { id -> dates.first(said(id)) }

    private fun said(id: Int) = place[id]?.let { transcript[it].text }.orEmpty()
    /** The owner is "you" in what is written for them, whatever the model made of the name in the transcript. */
    private fun you(t: String) = t.replace(ME) { m -> val first = m.range.first == 0 || t.substring(0, m.range.first).trimEnd().last() in ".:!?"; (if (m.groupValues[1].isEmpty()) "you" else "your").let { if (first) it.capital() else it } }
    /** An answer that ran into its limit in the middle of a sentence ends with the one before. */
    private fun uncut(t: String): String = if (t.length < 250 || t.last() in ".!?।") t else t.lastIndexOfAny(charArrayOf('.', '!', '?', '।')).let { if (it > 60) t.take(it + 1) else t }
    /** "It was noted that the disk is full" is "The disk is full". Who wants something, or is against it, stays. */
    private fun bare(t: String): String { val m = SAID_THAT.find(t) ?: COVERED.find(t) ?: return t; val rest = t.substring(m.range.last + 1).trim(); return if (rest.length < 20 || LEANS.containsMatchIn(rest)) t else rest.capital() }
    /** What people were told not to do, in the words they were told: a small model now and then loses the "don't". */
    private val donts by lazy { transcript.flatMap { u -> DONT.findAll(Numbers.figures(u.text)).map { m -> m.groupValues.let { g -> listOf(m.value, g[1], if (g[2].length > 10) g[2] else g[2] + g[3]) } }.map { it[2] to if (it[1].startsWith("n", true)) "never" else "do not" } }.filter { it.first.length > 10 } }
    private fun denied(t: String): String {
        for ((what, no) in donts) { val i = t.indexOf(what, ignoreCase = true); if (i < 0 || NOT.containsMatchIn(t.substring(maxOf(0, i - 40), i))) continue; return (t.substring(0, i) + no + " " + t.substring(i).replaceFirstChar(Char::lowercase)).capital() }
        return t
    }
    internal fun finish(t: String) = denied(Numbers.figures(YOU_S.replace(you(bare(t))) { m -> m.groupValues[1] + VERBS.getValue(m.groupValues[2].lowercase()) })).capital().let { if (it.last() in ".?!।:") it else "$it." }
    private fun owner(t: Task) = when (t.owner) { Owner.ME -> "You"; Owner.THEM -> t.ownerName ?: info.themShort; Owner.BOTH -> "both"; Owner.OTHER -> t.ownerName ?: "someone else" }

    private fun alike(a: String, af: List<Int>, b: String, bf: List<Int>) = Text.overlap(Text.content(a), Text.content(b)) + if (af.any { x -> bf.any { kotlin.math.abs(it - x) <= 1 } }) .3 else 0.0
    private fun same(a: String, af: List<Int>, b: String, bf: List<Int>): Boolean {
        val words = Text.overlap(Text.content(a), Text.content(b))
        return words >= .7 || words >= .34 && af.any { x -> bf.any { kotlin.math.abs(it - x) <= 1 } }
    }

    /** The title, and the call in a few sentences, the first of which can stand alone. [lines]: the transcript, where it fits; else it is told from the notes. */
    private fun whole(lines: List<Go>?, topics: List<Topic>, decisions: List<Line>, tasks: List<Task>, step: (Float) -> Boolean): Pair<String?, List<Line>> {
        val from = if (lines != null) "" else buildString {
            appendLine("Notes of a call with ${others()}, ${minutes()} minutes:"); if (guide.steps.isNotEmpty()) { appendLine("It was shown how something is done, step by step:"); guide.steps.forEach { appendLine("- ${it.title}") }; guide.tools.filter { it.where.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { l -> appendLine("Used for it: " + l.joinToString { it.name + " (" + it.where.replace("`", "") + ")" }) } }; topics.forEach { t -> appendLine("${t.title}, ${t.ms / 60_000 + 1} min"); if (t.result.isNotEmpty()) appendLine("Result: ${t.result}"); t.points.forEach { appendLine("[${it.from.first()}] ${it.text}") } }
            if (decisions.isNotEmpty()) { appendLine("Decided:"); decisions.forEach { appendLine("[${it.from.first()}] ${it.text}") } }
            if (tasks.isNotEmpty()) { appendLine("To do:"); tasks.forEach { appendLine("[${it.from.first()}] ${owner(it)}: ${it.text}") } }; appendLine()
        }
        val shown = guide.steps.sumOf { it.does.size } >= 6
        val m = ask(lines, from + if (shown) ALL_SHOWN else if (lines == null) ALL_OF_IT else ALL, WHOLE, 600, 1_500f, step) ?: return null to emptyList()
        val title = (m["title"] as? String)?.trim()?.trim('.', '"')?.replace("`", "")?.replace(HOWTO, "")?.let(check::plain)?.takeIf { it.length in 4..70 && check.holds(it, null, if (shown) .0 else .5) }?.capital()
        val ids = place.keys; fun told(x: Map<*, *>): Line? { val t = (x["text"] as? String)?.trim()?.let(::uncut)?.let(::bare)?.takeIf { it.length > 8 && check.holds(it, null) && !(shown && x["first"] != true && SHOWED.containsMatchIn(it)) } ?: return null; val f = numbers(x["lines"]).filter { it in ids }.ifEmpty { listOfNotNull(check.place(t, ids)) }.ifEmpty { if (shown && x["first"] == true) listOf(ids.min()) else return null }; return Line(finish(t), f) }
        val gist = (m["gist"].let { if (it is String) mapOf("text" to it, "first" to true) else it } as? Map<*, *>)?.let(::told); return title to fresh(listOfNotNull(gist) + (m["summary"].let { s -> if (s is String) s.split(ENDS).map { mapOf("text" to it) } else m.items("summary") }).mapNotNull(::told)).take(7)
    }

    private fun others() = if (info.many) (1..info.voices).joinToString { info.name(it) } else info.them
    private fun system() = """You write the notes of a phone call for one of the people in it, who is called You in the transcript. ${if (info.many) "The others are" else "The other side is"} ${others()}.
The transcript was made by speech recognition, so some words are wrong: work out what was meant, and leave out what makes no sense.
Rules:
- Use only what was said in the call. Never guess and never add advice.
- Write whole, clear sentences in your own words that someone who was not there understands without the transcript. Do not copy spoken phrases.
- Speak to the reader: "you" is the person called You, and ${if (info.many) "everyone else goes by name, so that it is clear who said or wants what" else "the other side is ${info.themShort.capital()}"}. Never write "I", "me" or "the speaker", and never "he" or "she": use the name or "they".
${if (shows) Guide.TYPES else if (brain.free) "- Say everything once." else "- Name in \"lines\" the numbers of the transcript lines that each item comes from."}
- Leave out greetings, jokes, small talk and talk about the call itself.
- ${if (bangla) "Write in Bangla, in Bangla letters. Keep English product names as they are." else "Write in English."}"""

    /** Numbers as figures, and addresses and commands as they are typed. */
    internal fun typed(t: String) = Typed.on(Numbers.figures(t))

    companion object {
        private const val ALL_SHOWN = "Now sum up the whole call as JSON. Most of it showed how some work is done.\n- \"title\": that work, in three to eight words that were said in the call, with the thing it is done to and the system it is done in, like \"Booking freight in the harbour system\".\n- \"gist\": in one sentence of at most 25 words what is done, in which system, and what for.\n- \"summary\": two to four more sentences on the rest: how much of this work there is, who does what until when, what is not settled yet. Never begin with \"The call\" or \"The discussion\", and never write that something was discussed, covered or shown."
        private const val ANSWER = 1_500
        private val COUNT = listOf("no", "one", "two", "three", "four", "five", "six")
        /** How much of the talk is read at once, about a quarter of an hour of it. With twice as much a small model passes over whole subjects, and it is hardly quicker. */
        private const val AT_ONCE = 3_000
        private const val ITSELF = "State the thing itself, not that someone said it: write \"The search is slow because the index is rebuilt every night\", never \"Leo mentioned that the search is slow\". Name a person only where it matters who wants it, does it or is against it."
        private const val PART = "Write the minutes of this part as JSON:\n- \"topics\": the main things that were talked about, one to five, in order. Leave asides out. Each has\n  \"title\": two to six words that name the thing itself, like \"Price of the new servers\". Never \"Discussion\", \"Update\" or \"Next steps\".\n  \"points\": two to four things that someone who missed the call has to know: what is the case, what went wrong, what it costs, who wants what and why. One plain sentence each, with its figures and names.\n  \"result\": one sentence on where it ended: what was settled, who will do what, or what is still open.\n- \"decisions\": only what they agreed on.\n- \"questions\": what somebody asked and nobody could answer in the call, each as a question that ends in \"?\".\n$ITSELF Leave a list empty when there is nothing for it."
        private const val TODO = "Now the to-dos. Write them as JSON, \"tasks\" in the order they came up: only what someone in the call said they will do after it, or was asked to do after it and did not refuse. A to-do is a piece of work with an outcome, like sending, asking, fixing, writing or booking something. Leave out ideas, wishes, opinions, how something works in general, and what was done in the call itself. Many stretches of talk have no to-do at all: then the list is empty.\n- \"who\" is you, both, or the name of whoever does it.\n- \"text\" begins with a verb and says in one short sentence what to do, so clearly that someone who was not there could do it: name the thing itself, not \"it\", \"them\" or \"that\".\n- \"due\" is the day in the words used, or \"\"."
        private const val TODO_SHAPE = "\nIn this shape: {\"tasks\": [{\"who\": \"...\", \"text\": \"...\", \"due\": \"...\"}]}"
        private const val JOIN = "Put them together as one subject, as JSON:\n- \"title\": two to six words that name what most of it was about, so that someone who missed the call knows it from the title alone. Name the thing itself, never \"Discussion\", \"Analysis\" or \"Issues\".\n- \"keep\": the numbers of the three to six notes that someone who missed the call has to know, without two that say the same.\n- \"result\": one or two sentences on where it ended: what was settled, who will do what, with its figures and names, or what is still open. State the thing itself, not that it was discussed or noted."
        private const val ALL = "Now sum up the whole call as JSON:\n- \"title\": what it was about, at most seven words.\n- \"gist\": what came out of the call, in one sentence of at most 20 words for someone who has five seconds. Say the decision, result or problem itself, with its day or figure. Never write that they discussed, agreed on or went over things.\n- \"summary\": two to five more sentences on the rest, most important first, without saying the gist again."
        private const val ALL_OF_IT = "Now sum up the whole call as JSON:\n- \"title\": what most of it was about, at most seven words.\n- \"gist\": the weightiest thing that came out of the whole call, in one sentence of at most 25 words for someone who has five seconds. Go by what was decided and by the subjects that took longest, not by what came first. Say the decision, result or problem itself, with its day or figure.\n- \"summary\": two or three more sentences, each on another of the subjects above that matters, saying what came of it. Never write that something was discussed, noted or agreed on without saying what."
        private const val TEXT = "text ::= \"\\\"\" char{4,260} \"\\\"\"\nchar ::= [^\"\\\\\\x00-\\x1F]\nlines ::= \"[\" num (\", \" num){0,3} \"]\"\nnum ::= [0-9]{1,5}\n"
        private const val ITEM = "item ::= \"{\\\"text\\\": \" text \", \\\"lines\\\": \" lines \"}\"\n"
        /** One subject of a long call. */
        const val JOINED = "root ::= \"{\\\"title\\\": \\\"\" char{3,54} \"\\\", \\\"keep\\\": [\" few (\", \" few){1,5} \"], \\\"result\\\": \\\"\" char{8,380} \"\\\"}\"\nfew ::= [1-9] [0-9]?\nchar ::= [^\"\\\\\\x00-\\x1F]\n"
        const val GRAMMAR = "root ::= \"{\\\"topics\\\": [\" topic (\", \" topic){0,5} \"], \\\"decisions\\\": [\" (item (\", \" item){0,5})? \"], \\\"questions\\\": [\" (item (\", \" item){0,3})? \"]}\"\n" +
            "topic ::= \"{\\\"title\\\": \\\"\" char{3,54} \"\\\", \\\"points\\\": [\" item (\", \" item){1,3} \"], \\\"result\\\": \" text \"}\"\n" +
            ITEM + TEXT
        const val TASKS = "root ::= \"{\\\"tasks\\\": [\" (task (\", \" task){0,11})? \"]}\"\n" + "task ::= \"{\\\"who\\\": \\\"\" name \"\\\", \\\"text\\\": \" text \", \\\"due\\\": \\\"\" char{0,40} \"\\\", \\\"lines\\\": \" lines \"}\"\nname ::= \"you\" | \"both\" | [A-Z\\u0980-\\u09FF] [^\"\\\\\\x00-\\x1F]{1,24}\n" + TEXT
        const val WHOLE = "root ::= \"{\\\"title\\\": \\\"\" char{4,60} \"\\\", \\\"gist\\\": \" item \", \\\"summary\\\": [\" item (\", \" item){0,4} \"]}\"\n" + ITEM + TEXT
        /** Says no more than that someone is listening. */
        private val NOD = Regex("(?:(?:yeah|yes|yep|yup|okay|ok|right|sure|oh|no|nope|cool|great|good|nice|exactly|alright|all right|mhm|mm-hmm|uh-huh|huh|wow|perfect|thanks|thank you|bye|bye-bye|hello|hi|hey|i see|got it|of course|absolutely|definitely|true|fine|hmm|আচ্ছা|হ্যাঁ|জি|ঠিক আছে|ওকে|না|হুম)[ ,.!?।]*){1,5}", RegexOption.IGNORE_CASE)
        /** A result that is none. */
        private val EMPTY = Regex("^(?:the (?:participants|speakers|group|team|call|people)|they|you)(?: and [\\w ]+)? (?:discussed|talked about|went over|spoke about|had a discussion)\\b|\\b(?:was|were|is|are|being|been) (?:also |only )?(?:discussed|mentioned|talked about|brought up|considered)\\b(?! as)|^the (?:discussion|conversation|talk) (?:moved|turned|focused|went|centered)\\b", RegexOption.IGNORE_CASE)
        /** What is done by saying it, in the call itself. */
        private val TALK = Regex("^(?:agree|mention|acknowledge|greet|thank|introduce|present (?:yourself|self|oneself)|speak|talk about|outline|state |say |note that|ask (?:a|the) question|discuss|listen|express|explain|describe|confirm that|know|understand|think|experience|take (?:a|your|the) turn|be |have |suggest|propose|require|consider |hope|hesitate|wish|want |feel |pretend)", RegexOption.IGNORE_CASE)
        /** Words of the talk itself that have no place in a to-do. */
        private val SPOKEN = Regex("\\b(?:I|I'm|I've|I'll|we|we're|do do|for example,|or something|or whatever|my|you know|kind of|sort of|do that)\\b|\\b(?:well|no|so|uh|um),", RegexOption.IGNORE_CASE)
        /** Words with which something is promised, or asked for. A to-do that neither the rules found nor such a word backs is a small model's guess. */
        private val PLEDGE = Regex("\\b(?:i'?ll|we'?ll|you'?ll|he'?ll|she'?ll|they'?ll|will|going to|gonna|can you|could you|would you|please|need(?:s)? to|have to|has to|should|must|let me|make sure|don'?t forget|remember to|want you to|i can|i could|we can|on it|assigned?|responsible|in charge|your (?:job|task|part)|by (?:the|tomorrow|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday|next|end)|tomorrow|tonight|next (?:week|time|meeting|month))\\b", RegexOption.IGNORE_CASE)
        private val SAID_THAT = Regex("^(?:it (?:was|is|has been) (?:also |then )?(?:noted|established|determined|concluded|mentioned|stated|explained|pointed out|found|said|confirmed|clarified|identified|observed|decided|agreed|asked)|(?:you|the group|the team|they|everyone|both|[A-Z][\\w']*(?: [A-Z\\d][\\w']*)?) (?:also |then )?(?:stated|mentioned|noted|said|pointed out|explained|reported|clarified|confirmed|observed|added|described|indicated|decided|agreed)) that ", RegexOption.IGNORE_CASE)
        /** "The call detailed the step-by-step process for moving a shop" is "Moving a shop". */
        private val COVERED = Regex("^(?:the|this) (?:call|discussion|conversation|meeting|session|process) (?:also )?(?:detailed|details|covered|covers|explained|explains|described|describes|showed|shows|outlined|outlines|went over|walked through|focused on|involved|involves|was about|is about) (?:the |a |an |how to )?(?:(?:detailed |complete |full |whole |step-by-step )*(?:process|procedure|steps?|way|workflow) (?:for|of|to) )?", RegexOption.IGNORE_CASE)
        private val HOWTO = Regex("^(?:the )?(?:(?:step-by-step|detailed) )?(?:procedure|process|steps|instructions|guide|workflow|overview) (?:for|of|to|on) ", RegexOption.IGNORE_CASE)
        private val ENDS = Regex("(?<=[a-z\\d)%][.!?]) (?=\\p{Lu})|(?<=।) ")
        private val LEANS = Regex("^(?:it|that|this|they|these|those|then|so|but|and|he|she|his|her|their|its|both|also|however|therefore|otherwise)\\b", RegexOption.IGNORE_CASE)
        private val OF_THAT_DAY = Regex("\\b(?:for|from|of|about|since|the|this|that|and|or|to|until|till|between|after|before)$", RegexOption.IGNORE_CASE)
        private val BY = Regex(" (?:by|on|at|in)$", RegexOption.IGNORE_CASE)
        private val DONT = Regex("\\b(don['’]t|do not|never) (?!know|think|have|need|want|see|understand|remember|care|mind|worry|like|get|believe|even|really|you|we|they|i\\b)([a-z]+ [\\w']+ [\\w']+)((?: [\\w']+)?)", RegexOption.IGNORE_CASE)
        private val NOT = Regex("\\b(?:not|never|no|nobody|avoid|without|stop|cannot|\\w+n['’]t|less|instead of|rather than|if)\\b[^.;]*$", RegexOption.IGNORE_CASE)
        /** The reader goes by "You" as others go by a name, and a small model then writes "You needs". */
        private val VERBS = mapOf("needs" to "need", "has" to "have", "wants" to "want", "does" to "do", "gets" to "get", "goes" to "go", "takes" to "take", "asks" to "ask", "sends" to "send", "makes" to "make", "writes" to "write", "uses" to "use", "knows" to "know", "thinks" to "think", "handles" to "handle", "checks" to "check", "works" to "work", "plans" to "plan", "agrees" to "agree", "doesn't" to "don't", "hasn't" to "haven't", "is" to "are", "was" to "were")
        private val YOU_S = Regex("((?:^|[.;,] |\\b(?:and|that|because|if|when|but|while) )you )(${VERBS.keys.joinToString("|")})\\b", RegexOption.IGNORE_CASE)
        /** Says of a call full of instructions that it was one. */
        private val SHOWED = Regex("^(?:\\w+|the call) (?:also )?(?:explained|showed|described|detailed|outlined|demonstrated|went through|walked through|walked \\w+ through|covered) (?:the|how|every|all|each)\\b", RegexOption.IGNORE_CASE)
        private val SELF = Regex("\\bI(?:'m|'ll|'ve|'d)?\\b")
        private val YES = Regex("^(?:yes|yeah|yep|sure|ok|okay|will do|of course|no problem|fine|right|i'll|i will|i can|got it|absolutely)\\b", RegexOption.IGNORE_CASE)
        private val VAGUE = Regex("\\b(?:it|that|this|them|those|these|one)\\b", RegexOption.IGNORE_CASE)
        private val ME = Regex("\\b(?:Me|You)((?:'|’)s)?\\b")
    }
}

/** Whether what a model wrote was really said. */
class Check(private val transcript: List<Utterance>, private val info: CallInfo, jots: List<String> = emptyList()) {
    private val at = transcript.withIndex().associate { it.value.id to it.index }
    private val all = Pile(transcript.flatMap { u -> listOf(u.text, Typed.on(u.text)).distinct() } + jots + (listOfNotNull(info.name) + info.people.values))

    private class Pile(texts: List<String>) {
        val stems = texts.flatMap { Text.content(it) + Text.content(Numbers.figures(it)) }.toSet()
        val words = texts.flatMap { Text.words(it) }.toSet()
        val figures = texts.flatMap { figuresIn(it) + figuresIn(Numbers.figures(it)) }.toSet()
    }

    /** Words that are names wherever they stand: capitals inside a sentence of the talk. */
    private val proper = transcript.flatMap { u -> NAME.findAll(u.text).map { it.value.lowercase() } }.toSet() + (listOfNotNull(info.name) + info.people.values).flatMap(Text::words)
    /** A title As Newspapers Write It, as a sentence: only names keep their capitals. */
    fun plain(title: String): String = title.split(' ').mapIndexed { i, w -> if (i > 0 && w.length > 1 && w[0].isUpperCase() && w.drop(1).none(Char::isUpperCase) && w.lowercase().trim(',', ':') !in proper && w.lowercase() !in KNOWN) w.lowercase() else w }.joinToString(" ")

    fun named(name: String) = name.isNotBlank() && Text.words(name).all { it in all.words }

    /** [from] null: anywhere in the call will do, as for a title or the summary of the whole. */
    fun holds(line: String, from: List<Int>?, share: Double = if (from == null) .5 else .45): Boolean {
        val text = line.replace(Regex("\\bSpeaker \\d+"), "someone")
        val near = if (from == null) all else Pile(from.flatMap { id -> val i = at[id] ?: return@flatMap emptyList(); (i - 3..i + 3).mapNotNull { transcript.getOrNull(it)?.text } } + (listOfNotNull(info.name) + info.people.values))
        // A figure must have been said, there or, for a summary, anywhere.
        if (figuresIn(text).any { it !in near.figures && it !in all.figures && !inWords(it, all) }) return false
        if (from != null && figuresIn(text).any { it !in near.figures && !inWords(it, near) }) return false
        // So must a name: a capital inside a sentence.
        for (n in NAME.findAll(text)) { val w = n.value.lowercase(); if (w !in all.words && Text.stem(w) !in all.stems && w !in KNOWN && w !in Text.STOP) return false }
        val c = Text.content(text).toSet()
        if (c.isEmpty()) return from == null
        val known = c.count { s -> s in near.stems || near.stems.any { o -> o.length > 4 && s.length > 4 && (o.startsWith(s.take(5)) || s.startsWith(o.take(5))) } }
        return known >= c.size * share
    }

    /** "After four in the afternoon" is "after 4 PM", though a small number by itself is left as the word it was said in. */
    private fun inWords(f: String, p: Pile) = SMALL.getOrNull(f.toIntOrNull() ?: -1)?.let { it in p.words } == true

    /** The line of [ids] that [text] was plainly made from, or null when it could be any or none. */
    fun place(text: String, ids: Set<Int>): Int? {
        if (!holds(text, null)) return null; fun signs(s: String) = (Text.content(s) + figuresIn(Numbers.figures(s))).toSet()
        val want = signs(text); if (want.size < 3) return null
        fun like(a: String, b: String) = a == b || a.length > 4 && b.length > 4 && (a.startsWith(b.take(5)) || b.startsWith(a.take(5)))
        val own = (transcript.indices).associateWith { i -> if (transcript[i].id in ids) signs(transcript[i].text) else emptySet() }; fun at(i: Int) = own[i].orEmpty()
        val best = transcript.indices.filter { transcript[it].id in ids }.maxByOrNull { i -> want.sumOf { w -> if (at(i).any { like(it, w) }) 1.0 else if (at(i - 1).any { like(it, w) } || at(i + 1).any { like(it, w) }) .4 else 0.0 } } ?: return null
        val got = want.count { w -> (best - 1..best + 1).any { i -> at(i).any { like(it, w) } } }
        return transcript[best].id.takeIf { got >= 2 && got >= want.size * .3 }
    }

    companion object {
        private val NAME = Regex("(?<=[a-z,;] )[A-Z][a-z]{2,}")
        private val KNOWN = setOf("whatsapp", "english", "bangla", "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        private val SMALL = "zero one two three four five six seven eight nine ten eleven twelve".split(' ')
        private val FIGURE = Regex("\\d[\\d,]*(?:\\.\\d+)?")
        fun figuresIn(s: String): List<String> = FIGURE.findAll(Text.asciiDigits(s)).map { it.value.replace(",", "").trimEnd('.') }.toList()
    }
}
