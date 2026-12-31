package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.CallInfo
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Chapter
import com.jubayed.baithak.core.Line
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Step
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.Text.capital
import com.jubayed.baithak.core.Topic
import com.jubayed.baithak.core.Trouble
import com.jubayed.baithak.core.Utterance
import com.jubayed.baithak.core.Way

/**
 * Notes written as one document, the way a careful colleague would: what it is about, the tools, what is needed first,
 * the steps in the order the work is done, what to do when something fails, and what is left to do. A call in which
 * nobody shows any work comes out as its main topics, with what was decided about them.
 *
 * Asked for a whole document with the whole talk before it, a small model writes far better than when it is asked for one
 * list after another about a quarter of an hour at a time: it sees what belongs together, and says everything once.
 * So the talk is read in as few parts as the model can hold, and where there are several, the notes of the parts are put
 * together in a last step. Who spoke is told to it only by name: a "Speaker 11" helps nobody, and it would write about
 * the people instead of the work. Every line is then held against the talk as [Check] and [Guide] do it, so a
 * command, a name or a figure that nobody said does not get into the notes.
 */
class Writer(private val brain: Brain, private val info: CallInfo, private val transcript: List<Utterance>, private val draft: CallNotes, private val jots: List<String> = emptyList()) {
    private val scribe = Scribe(brain, info, transcript, draft, jots)
    private val check = scribe.check
    private val guide = Guide(scribe.talk.map { scribe.typed(it.text) }, { t, share -> check.holds(t, null, share) }, { t -> listOfNotNull(check.place(t, ids)) }, scribe::finish)
    private val ids by lazy { transcript.map { it.id }.toSet() }
    private var over = false

    /** The talk as the model reads it: a name only where somebody has one, else a dash where another person begins. */
    private fun label(voice: Int): String? = when { voice == 0 -> "You"; info.flat -> null; info.many -> info.people[voice]?.trim()?.takeIf { it.isNotEmpty() }?.let { info.short(voice) }; info.group && info.people[voice] == null -> null; else -> info.short(voice).capital() }
    internal val lines: List<Pair<Scribe.Go, String>> = ArrayList<Pair<Scribe.Go, String>>().also { out ->
        var last: Int? = null
        for (g in scribe.talk) { val t = scribe.typed(g.text); val who = label(g.voice); out += g to if (last == g.voice) t else if (who == null) "- $t" else "$who: $t"; last = g.voice }
    }
    /** Whether somebody shows how some work is done, for a good part of the call. */
    internal val shows: Boolean by lazy {
        val runs = ArrayList<ArrayList<String>>(); var n = 0
        for ((g, _) in lines) { if (runs.isEmpty() || n > 500) { runs += ArrayList<String>(); n = 0 }; runs.last() += g.text; n += Text.words(g.text).size }
        val yes = runs.count(Guide::shown); yes >= 3 && yes * 4 >= runs.size || yes * 5 >= runs.size * 2
    }

    private fun cost(s: String) = s.length / 4 + 3
    /** The talk in as few parts as can be, about as long as each other, each beginning with the last lines of the one before. */
    internal fun split(): List<List<String>> {
        val all = lines.map { it.second }; val room = minOf(AT_ONCE, brain.context - MOST - 2_000); val whole = all.sumOf(::cost); if (whole <= room * 1.12 && whole < brain.context - MOST - 900) return listOf(all)
        val each = whole / ((whole + room - 1) / room) + 60; val out = ArrayList<List<String>>(); var part = ArrayList<String>(); var used = 0
        for (l in all) { if (used + cost(l) > each && part.size > 3) { out += part; part = ArrayList(part.takeLast(2)); used = part.sumOf(::cost) }; part += l; used += cost(l) }
        if (part.size > 4 || out.isEmpty()) out += part else out[out.lastIndex] = out.last() + part.drop(2); return out
    }

    /**
     * One question, and on from there where the answer ran into its limit or began to go round in a circle, which small models
     * do in long lists: what they said twice goes, and they are asked for what comes after it. [step] hears how far it is.
     */
    private fun ask(user: String, grows: (String) -> Unit = {}, step: (Float) -> Boolean): Written {
        var said = ""; val got = ArrayList<Written>(); var left = MOST * 3 / 2; val likely = likely(user.length)
        for (turn in 0..3) {
            var round = -1; val most = if (turn == 0) MOST else minOf(left, MOST)
            val a = brain.answer(system(), if (turn == 0) user else GO_ON, null, most, if (turn == 0) emptyList() else listOf(user, said)) { t ->
                round = circle(t); if (!step(READ + (1 - READ) * Way.grown(said.length + t.length, likely))) over = true; if (!over && round < 0) grows(said + t); !over && round < 0
            }
            if (over) return Written()
            if (round < 0) round = circle(a); val b = if (round >= 0) a.take(round) else a; val more = round >= 0 || cut(a, most)
            // What follows begins inside a part, so the heading it stands under goes before it.
            val under = said.lines().lastOrNull { it.startsWith("## ") }.orEmpty(); val at = said.lines().lastOrNull { it.startsWith("#") }?.takeIf { it.startsWith("### ") }.orEmpty()
            got += Written.read((if (turn == 0 || b.trimStart().startsWith("#")) "" else "$under\n$at\n") + b, more && round < 0); left -= a.length / 4
            // Twice nothing new is the end of it.
            if (!more || left < 300 || turn > 0 && got.last().size == 0) break
            said = said.trimEnd() + (if (said.isEmpty()) "" else "\n") + (if (round >= 0) b else b.substringBeforeLast('\n', b)).trimEnd() + "\n"
        }
        return if (got.size == 1) got[0] else Written.together(got)
    }
    /**
     * Asked for the whole at once, a small model passes over some of the warnings and checks. With its own document before
     * it, it finds most of them again. Each goes to its step, to the place where it was said.
     */
    private fun lacking(user: String, w: Written, step: (Float) -> Boolean) {
        val a = brain.answer(system(), if (shows) LACKS else LACKS_TOPICS, null, 420, listOf(user, w.toString())) { t -> step(MAIN + (1 - MAIN) * Way.grown(t.length, 600)).also { if (!it) over = true } }; if (over) return
        var n0 = 0
        for (raw in a.lines()) {
            val c = raw.trim().trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }; if (c.size < 2 || c[1].length !in 9..190 || Written.idle(c[1]) || c.drop(1).any { SPOKEN.containsMatchIn(it) || UNSAID.containsMatchIn(it) || it.trim('>', ' ', '.') in EXAMPLES } || ++n0 > 10) continue
            val to = c[0].replace("**", "").trim(); val t = c[1].trimStart('>', '!', ' '); val n = STEP_N.find(to)?.groupValues?.get(1)?.toInt()
            if (w.says(t, .7) || twin(w, t)) continue
            if (n != null) { val s = home(w, t, n) ?: continue; val l = guide.said(t) ?: continue; if (c[1].startsWith(">") || c[1].startsWith("!") || MINDS.containsMatchIn(t) || RULED.containsMatchIn(t)) s.mind += l else { val at = guide.line(l)?.from?.firstOrNull(); var k = s.does.size; if (at != null) { val i = s.does.indexOfLast { d -> (guide.line(d.trim())?.from?.firstOrNull() ?: Int.MAX_VALUE) <= at }; if (i >= 0) { k = i + 1; while (k < s.does.size && s.does[k].startsWith(Written.UNDER)) k++ } }; s.does.add(k, l) } }
            else Written.add(w, to, c.drop(1))
        }
    }
    /** Whether what must never be done is there already, as "never move that file" for "never move the original file": the one that says more stays. */
    private fun twin(w: Written, t: String): Boolean {
        val verb = NEVER.find(t)?.groupValues?.get(1)?.lowercase() ?: return false; val c = Text.content(t).toSet()
        for (s in w.steps) for ((i, m) in s.mind.withIndex()) { if (NEVER.find(m)?.groupValues?.get(1)?.lowercase() != verb) continue; val d = Text.content(m).toSet(); if (d.count { it in c } < 2) continue; if (VAGUE.containsMatchIn(m) && c.size > d.size) guide.said(t)?.let { l -> s.mind[i] = l; s.at.remove(m)?.let { s.at[l] = it } }; return true }
        return false
    }
    /** The step that a remark belongs to. A small model counts badly: where the words of another step fit it clearly better, it goes there. */
    private fun home(w: Written, t: String, n: Int): Written.Step? {
        val c = Text.content(t).toSet(); fun fits(s: Written.Step): Double { val best = s.does.maxOfOrNull { d -> Text.content(d).toSet().count { it in c } } ?: 0; return best + Text.content(s.title).count { it in c } + s.does.sumOf { d -> Text.content(d).toSet().count { it in c } } * .1 }
        val told = w.steps.getOrNull(n - 1); val best = w.steps.maxByOrNull(::fits) ?: return null; return if (told == null || fits(best) > fits(told) + 1) best else told
    }
    /** Whether an answer of [most] tokens at most ran into that. */
    private fun cut(a: String, most: Int): Boolean { val l = a.trimEnd().substringAfterLast('\n'); return a.length > most * 2.9 && (l.lastOrNull()?.let { it !in ".!?|`)*>" } == true || l.windowed(2).count { it == "**" } % 2 == 1 || l.count { it == '`' } % 2 == 1) }

    /**
     * [step] hears how far it is, 0 to 1, and can stop the work by returning false; then the draft stands. [soon] gets
     * what is there after every part of a long call, so that its owner has something to read while the rest is written.
     */
    fun write(name: String, soon: (CallNotes) -> Unit = {}, step: (Float) -> Boolean = { true }): CallNotes {
        val parts = split(); val got = ArrayList<Written>(); var last = System.nanoTime(); var took = 0L
        // While the first answers come in, their owner sees them grow: every line that is whole and holds against the talk. The
        // more there is, the longer that takes, and the more seldom it is done: never more than a twelfth of the time goes into it.
        fun grows(t: String) { val now = System.nanoTime(); if (now - last < maxOf(SOON, took * 12)) return; val x = held(Written.read(t.substringBeforeLast('\n', ""), false)); if (x.size > 0 && x.title.isNotEmpty()) soon(notes(Written.together(got.map(::copy) + x), name)); last = System.nanoTime(); took = last - now }
        val all = parts.size + if (parts.size > 1) .9f else 0f
        for ((i, p) in parts.withIndex()) {
            if (!step(i / all)) return draft
            val q = talk(p) + (if (parts.size > 1) PART.format(i + 1, parts.size) else "") + shape(); val w = held(ask(q, ::grows) { step((i + it * MAIN) / all) }); if (over) return draft
            lacking(q, w) { step((i + it) / all) }; if (over) return draft; got += held(w)
            if (i < parts.lastIndex) soon(notes(Written.together(got.map(::copy)), name))
        }
        var l: List<Written> = got; val whole = Written.together(got.map(::copy))
        // A very long call has more notes than can be read at once: they are put together by threes first.
        while (l.size > 1) l = l.chunked(if (l.size <= 4 && l.sumOf { cost(it.toString()) } < brain.context - MOST - 1_300) 4 else 3).let { groups -> groups.mapIndexed { k, g -> if (g.size == 1) g[0] else joined(g) { step((parts.size + (k + it) / groups.size * .9f) / all) } } }.also { if (over) return draft }
        // What the last step lost of the work is not worth its better order.
        val x = if (parts.size == 1) l[0] else l[0].takeIf { it.size >= minOf(whole.size, 60) * .4 }?.also { it.mend(whole) } ?: whole; step(1f)
        if (x.size < 3 && draft.overview.size > 1) return draft
        grouped(x); if (over) return draft
        return notes(x, name)
    }
    /** What the model left apart though it is about the same thing, by the words that are rare in the other topics: the smaller goes into the bigger one. */
    private fun alike(l: MutableList<Written.Subject>) {
        while (l.size > 8) {
            val c = l.map { s -> (Text.content(s.title) + s.points.flatMap(Text::content)).toSet() }; val df = c.flatten().groupingBy { it }.eachCount(); fun w(x: String) = kotlin.math.ln(l.size.toDouble() / df.getValue(x)) + .1
            val len = c.map { s -> kotlin.math.sqrt(s.sumOf { w(it) * w(it) }) }; var best = .07; var a = -1; var b = -1
            // The smallest are looked after first: a topic of one line hardly is one.
            for (i in l.indices) for (j in 0 until i) { if (minOf(l[i].points.size, l[j].points.size) > 3) continue; val f = c[i].filter { it in c[j] }.sumOf { w(it) * w(it) } / (len[i] * len[j]) / minOf(l[i].points.size, l[j].points.size); if (f > best) { best = f; a = j; b = i } }
            if (a < 0) return
            val big = if (l[b].points.size > l[a].points.size) l[b] else l[a]; l[a] = Written.Subject(big.title, ArrayList(l[a].points + l[b].points)); l.removeAt(b)
        }
    }
    /** A long meeting comes out in more topics than anybody wants to read. The model says which belong together; each keeps all its points. */
    private fun grouped(w: Written) {
        val l = w.subjects; if (l.size <= if (w.steps.isEmpty()) 8 else 5) return
        val a = brain.answer(system(), l.withIndex().joinToString("\n", "These are the topics of one call:\n", "\n\n" + GROUPS) { (i, s) -> "${i + 1}. ${s.title}: ${s.points.first().take(140)}" }, null, 400, emptyList()) { !over }
        val used = HashSet<Int>(); val out = ArrayList<Pair<Int, Written.Subject>>()
        for (raw in a.lines()) {
            val c = raw.trim().trim('|').split('|').map { it.trim() }; if (c.size < 2) continue; val name = c[0].replace("**", "").trim(' ', '.', ':')
            val n = Regex("\\d+").findAll(c[1]).map { it.value.toInt() - 1 }.filter { it in l.indices && used.add(it) }.toList().sorted(); if (n.isEmpty()) continue
            // A name of its own only for a group, and only one with words that were said.
            val named = if (n.size == 1 || name.length !in 4..60 || !check.holds(name, null, .5)) l[n.maxBy { l[it].points.size }].title else name.capital()
            out += n[0] to Written.Subject(named, n.flatMapTo(ArrayList()) { l[it].points })
        }
        l.indices.filter { it !in used }.mapTo(out) { it to l[it] }
        if (out.size in 2 until l.size) { val all = out.sortedBy { it.first }.map { it.second }; l.clear(); l += all }
        alike(l)
    }
    private fun copy(w: Written) = Written.together(listOf(w)).also { c -> c.steps.replaceAll { s -> Written.Step(s.title, ArrayList(s.does), ArrayList(s.mind), HashMap(s.at)) }; c.subjects.replaceAll { s -> Written.Subject(s.title, ArrayList(s.points)) } }

    /** The notes of parts that follow each other as those of one call. */
    private fun joined(l: List<Written>, step: (Float) -> Boolean): Written = held(ask(l.withIndex().joinToString("\n") { (i, w) -> "=== Part ${i + 1} ===\n$w" } + "\n" + JOIN + shape(), step = step))

    private fun talk(p: List<String>) = buildString { appendLine("Transcript:"); p.forEach(::appendLine); if (jots.isNotEmpty()) { appendLine(); appendLine("What you typed during the call:"); jots.forEach { appendLine("- $it") } }; appendLine() }

    // ---- What holds of it, and as the app keeps it

    /** Only the lines that were really said, each once. */
    private fun held(w: Written): Written {
        val x = Written(); x.title = w.title; x.about += w.about; val seen = ArrayList<Set<String>>()
        fun ok(s: String): String? { if (UNSAID.containsMatchIn(s)) return null; val under = s.startsWith(Written.UNDER); val t = guide.said(s.trim()) ?: return null; return if (under) Written.UNDER + t else t }
        fun once(s: String): Boolean { val c = Text.content(s).toSet(); if (c.size < 3) return true; return (seen.none { it == c }).also { if (it) seen += c } }
        w.steps.forEach { s -> val n = Written.Step(s.title); s.does.mapNotNullTo(n.does, ::ok); s.mind.mapNotNullTo(n.mind) { m -> ok(m)?.takeIf(::once)?.also { t -> s.at[m]?.let(::ok)?.let { n.at[t] = it } } }; if (n.does.any { !it.startsWith(Written.UNDER) }) x.steps += n }
        w.tools.filterTo(x.tools) { it.isNotEmpty() && it[0].isNotEmpty() }
        w.needs.mapNotNullTo(x.needs) { ok(it) }
        w.troubles.forEach { (a, b) -> val p = ok(a); val q = ok(b); if (p != null && q != null && Text.overlap(Text.content(p), Text.content(q)) < .8) x.troubles += p to q }
        w.decided.mapNotNullTo(x.decided) { ok(it) }; w.good.mapNotNullTo(x.good) { g -> ok(g)?.takeIf(::once) }
        w.subjects.forEach { s -> val n = Written.Subject(s.title); s.points.mapNotNullTo(n.points) { p -> ok(p)?.takeIf(::once) }; if (n.points.isNotEmpty()) x.subjects += n }
        x.jobs += w.jobs.filter { it.size > 1 && it[1].length > 5 }; x.open += w.open.filter { it.length > 8 }
        return x
    }

    private fun line(s: String): Line? { val under = s.startsWith(Written.UNDER); return guide.line(s.trim())?.let { l -> l.copy(text = if (under) Written.UNDER + l.text.trimEnd('.') else l.text) } }
    private fun plain(l: Line) = l.copy(text = l.text.replace("**", "").replace("`", ""))

    private fun notes(w: Written, by: String): CallNotes {
        val first = transcript.first().id
        val steps = w.steps.mapNotNull { s ->
            val d = ArrayList<Line>(); var action = ""
            s.does.forEachIndexed { k, t -> if (!t.startsWith(Written.UNDER)) action = t; line(t)?.let { d += it }; if (s.does.getOrNull(k + 1)?.startsWith(Written.UNDER) != true) s.after(action).mapNotNull(::line).mapTo(d) { it.copy(text = Written.WARN + it.text) } }
            val does = d.distinctBy { it.text }; if (does.none { !it.text.startsWith(Written.UNDER) }) null else Step(check.plain(s.title.replace("**", "")).trim('.', ' ').capital(), does, s.atEnd().mapNotNull(::line).filter { m -> does.none { it.text == m.text } })
        }
        val topics = w.subjects.mapNotNull { s -> val p = s.points.mapNotNull(::line); if (p.isEmpty()) null else Topic(check.plain(s.title), "", p) }
        guide.tools.clear(); w.tools.forEach { guide.tool(it, true) }
        val about = w.about.map { it.replace(ABOUT, "").capital() }.mapNotNull { guide.line(it, .4) }.map(::plain).map { l -> if (l.from.isEmpty()) l.copy(from = listOf(first)) else l }.take(5)
        val title = w.title.replace("`", "").let(check::plain).trim('.', '"', ' ').takeIf { it.length in 4..90 && check.holds(it, null, .34) }?.capital() ?: (steps.firstOrNull()?.title ?: topics.maxByOrNull { it.points.size }?.title) ?: draft.title
        val decided = w.decided.mapNotNull(::line).map(::plain).map { l -> l.copy(on = scribe.day(l)) }
        val open = w.open.mapNotNull { guide.line(it, .4) }.map(::plain).map { l -> if (l.text.endsWith("?")) l else l.copy(text = l.text.trimEnd('.') + if (ASKS.containsMatchIn(l.text)) "?" else ".") }.take(8)
        val made = draft.copy(title = title, overview = about.ifEmpty { (topics.flatMap { it.points } + steps.flatMap { it.does }).map(::plain).take(3) }, tasks = jobs(w.jobs), decisions = decided, questions = open, by = by, topics = topics, steps = steps,
            needs = w.needs.mapNotNull(::line), tools = guide.places().filter { it.where.isNotEmpty() || it.use.isNotEmpty() }, troubles = w.troubles.mapNotNull { (a, b) -> val x = line(a); val y = line(b); if (x == null || y == null) null else Trouble(x.text.trimEnd('.'), y.text, x.from.ifEmpty { y.from }) },
            facts = w.good.mapNotNull(::line), risks = emptyList(), people = emptyList(), points = emptyList())
        return made.copy(chapters = chapters(made).ifEmpty { draft.chapters })
    }

    /** What is to be done, with whoever does it where that was said. In a talk between two the rules know better who spoke, and on what day it is due. */
    private fun jobs(rows: List<List<String>>): List<Task> {
        val found = rows.mapNotNull { r ->
            val who = r[0].replace("**", "").trim().trim(':'); val text = r[1].replace("**", "").replace("`", "").trim(); val none = who.isEmpty() || NOBODY.matches(who)
            scribe.task(mapOf("who" to if (none) "them" else who, "text" to text, "due" to r.getOrElse(2) { "" }), ids, none, asked = true)
        }
        val known = lines.size; return scribe.settled(found, draft.tasks.filter { !shows && known < 400 && (!info.many || info.people.isNotEmpty()) }.take(14), asked = true)
    }

    /** Where in the call each part of the notes was spoken of. */
    private fun chapters(n: CallNotes): List<Chapter> {
        val at = transcript.withIndex().associate { it.value.id to it.index }
        val l = (n.steps.map { it.title to it.does } + n.topics.map { it.title to it.points }).mapNotNull { (t, p) -> val f = p.flatMap { it.from }.mapNotNull(at::get).sorted(); if (f.isEmpty()) null else Triple(t, f[f.size / 4], p) }.sortedBy { it.second }.distinctBy { it.second }
        return l.mapIndexed { i, (t, a, p) -> val b = (l.getOrNull(i + 1)?.second ?: transcript.size) - 1; val from = if (i == 0) 0 else a; Chapter(t, transcript[from].startMs, transcript[maxOf(from, b)].endMs, p.filter { it.from.isNotEmpty() }, from, maxOf(from, b)) }
    }

    // ---- The questions

    private fun system() = (if (shows) "You turn the transcript of a call into a clean, well organized document that somebody who missed the call can work from." else "You turn the transcript of a call into clean, well organized notes that somebody who missed the call can work from.") + RULES
    private fun shape() = if (shows) WORK else MEETING

    companion object {
        /** The notes of a call by [brain]: as one document, or, by an engine that wants its answers held to a shape, and in Bangla, list by list. */
        fun write(brain: Brain, info: CallInfo, said: List<Utterance>, draft: CallNotes, jots: List<String>, name: String, soon: (CallNotes) -> Unit = {}, step: (Float) -> Boolean = { true }): CallNotes =
            if (brain.free && !Text.isBangla(said.joinToString(" ") { it.text })) Writer(brain, info, said, draft, jots).write(name, soon, step) else Scribe(brain, info, said, draft, jots).write(name, soon, step)

        /** How much the model writes at most in one answer, and how much of the talk it reads for it, in tokens. */
        internal const val MOST = 2_400; internal const val AT_ONCE = 6_500
        /** How often the notes that grow are shown while they are written, in ns: seldom enough to cost nothing that is felt. */
        private const val SOON = 8_000_000_000L
        /** What part of an answer is over when the model has read the talk, and what part of the work when the first answer is there. */
        private const val READ = .05f; private const val MAIN = .9f
        /** How long the notes on a talk of [talk] letters get, in letters. They grow with it, but ever more slowly: four times the talk makes twice the notes. Measured on a dozen talks from two minutes to an hour and a half. */
        fun likely(talk: Int): Int = (36 * kotlin.math.sqrt(talk.toFloat())).toInt().coerceIn(700, (MOST * 3.6f).toInt())
        /** In how many parts a talk of [talk] letters is read, about. */
        fun parts(talk: Int): Int = (talk / 4 + AT_ONCE * 112 / 100) / (AT_ONCE * 112 / 100)
        /**
         * Where an answer that goes round in a circle has to end, or -1. Its last lines are the same few again and again, or its last
         * line is the same few words; numbers at their beginning don't count.
         */
        internal fun circle(t: String): Int {
            if (t.length < 200) return -1
            val from = t.lastIndexOf('\n') + 1; val last = t.length - from
            if (last > 260) { val end = t.substring(t.length - 24); var n = 0; var i = t.length - 260; while (true) { i = t.indexOf(end, i); if (i < 0) break; n++; i += end.length }; if (n > 4) return from }
            if (last > 0) return -1
            val tail = ArrayList<Pair<Int, String>>(); var e = from - 1
            fun up(): Pair<Int, String>? { while (e > 0) { val b = t.lastIndexOf('\n', e - 1) + 1; val l = t.substring(b, e).replace(COUNT, "").trim().lowercase(); e = b - 1; if (l.isNotEmpty()) return b to l }; return null }
            while (tail.size < 9) tail += up() ?: break
            val same = tail.takeWhile { it.second == tail[0].second }.size; val few = if (same >= 4) same else if (tail.size >= 6 && tail.take(6).map { it.second }.toSet().size <= 2) 6 else if (tail.size == 9 && tail.map { it.second }.toSet().size <= 3) 9 else return -1
            // The first round of it stays, however long ago that was.
            val run = tail.take(few).toMutableList(); val lines = run.map { it.second }.toSet(); for (x in tail.drop(few)) if (x.second in lines) run += x else { e = 0; break }; while (true) { val x = up() ?: break; if (x.second !in lines) break; run += x }
            val seen = HashSet<String>(); return run.reversed().first { !seen.add(it.second) }.first
        }
        private val COUNT = Regex("^\\s*(?:#+\\s*)?(?:step )?(?:\\d{1,3}[.):]|[-*•])?\\s*", RegexOption.IGNORE_CASE)
        private val NOBODY = Regex("(?:-|–|—|someone|somebody|nobody|unknown|unnamed|not (?:said|specified|named|mentioned)|n/a|speaker.*|presenter|the (?:team|group|speaker|presenter|person|host).*|team|tbd|\\?)", RegexOption.IGNORE_CASE)
        private val ASKS = Regex("^(?:who|what|when|where|why|how|which|is|are|can|could|do|does|did|will|would|should|has|have)\\b", RegexOption.IGNORE_CASE)

        private const val RULES = """
The transcript was made by speech recognition: some words are misheard, and a line that begins with "-" is another person. Work out what was meant from the rest of the call, and spell a name or a command the same way everywhere.
Rules:
- Only what was said in the call. Never guess and never add advice. What makes no sense is left out.
- Write about the matter and not about the people: never "the speaker", "someone said", "they discussed" or "it was mentioned". Name a person only where it matters who does something, wants something or is to be asked.
- Copy names, figures, days, addresses, commands, fields and values exactly. Put addresses, paths, commands and whatever else is typed between ` signs, and the names of buttons, menus and fields in **bold**.
- Leave out greetings, small talk, jokes, talk about the call itself, words like "this call covers" or "this document describes", and tries that led to nothing, except for what was learned from them.
- Short, plain, whole sentences. Say everything once, in the place where it belongs.
- Write in English."""
        private const val PART = "This is part %d of %d of the call.\n"
        private const val JOIN = "These are the notes of the parts of one call, in the order of the call. Make one document of them. Put together what belongs together, and say everything once. Where the parts tell the same work twice, make it one set of steps in the order in which the work is done. Keep every name, address, command, value, figure and warning.\n"
        private const val GROUPS = "Put those together that are about the same thing, so that four to eight topics are left. Use every number once. Write one line for each, and nothing else:\n| two to six words that name the thing itself | the numbers that go into it, like 1, 5, 9 |"
        private const val GO_ON = "Go on with what comes after your last line, up to the end of the document. Do not repeat anything that is already there."
        /** "This document outlines the process of" says nothing yet. */
        private val ABOUT = Regex("^(?:This|The) (?:(?:document|guide|manual|note|call|section|runbook|procedure) )?(?:outlines|covers|describes|details|explains|provides|documents|summarizes) (?=\\w)", RegexOption.IGNORE_CASE)
        private val STEP_N = Regex("^(?:step )?(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
        private val NEVER = Regex("^(?:never|do not|don't) (?:ever )?([\\p{L}]+)", RegexOption.IGNORE_CASE); private val VAGUE = Regex("\\b(?:there|here|that|this|it|them)\\b", RegexOption.IGNORE_CASE)
        private val RULED = Regex("^(?:the|a|an|your|all|every|each|only)\\b.*\\b(?:must|has to|have to|needs? to|cannot|can't|may not)\\b", RegexOption.IGNORE_CASE)
        private val MINDS = Regex("^(?:never|do not|don't|be careful|make sure not|only if|unless)\\b", RegexOption.IGNORE_CASE)
        private const val LACKS = "Is anything that matters for the work missing in this document? Look for it in the transcript: what must never be done, what has to be checked or undone afterwards, what to do in an exception, and values that have to be entered. Write at most eight lines, the weightiest first. Each is one short instruction in your own words, never a sentence copied from the talk, with the number of the step that it belongs to:\n| Step 2 | > what must never be done or forgotten there |\n| Step 2 | the missing action, beginning with a verb |\n| ${Written.GOOD} | a rule or fact for the whole work |\nIf nothing that matters is missing, write only: none"
        private const val LACKS_TOPICS = "Is anything that matters missing in these notes? Look for it in the transcript: figures, days, reasons, agreements, what somebody is to do, subjects that were passed over. Write only what was said, never that something was not said. Write at most eight lines, the weightiest first. Each is one plain sentence in your own words, never copied from the talk:\n| the name of the topic | the missing fact |\n| ${Written.DECIDED} | what was agreed on |\n| ${Written.JOBS} | who | what | until when |\nIf nothing that matters is missing, write only: none"
        /** What was not said is no note, and neither are the words of the question itself. */
        private val UNSAID = Regex("\\b(?:is|was|were|are|been) (?:not|never) (?:\\w+ly )?(?:stated|detailed|defined|specified|mentioned|discussed|described|given|explained|provided|clarified|named|addressed|elaborated)\\b|\\bnot (?:specified|stated|mentioned) in\\b", RegexOption.IGNORE_CASE)
        private val EXAMPLES = setOf("what must never be done or forgotten there", "the missing action, beginning with a verb", "a rule or fact for the whole work", "the missing fact", "what was agreed on", "who", "what", "until when")
        /** Words of the talk itself, which have no place in the notes. */
        private val SPOKEN = Regex("\\b(?:I|I'm|I'll|I've|we|we're|my|our|okay|yeah|you know|you see|kind of|sort of|gonna)\\b|\\?$", RegexOption.IGNORE_CASE)
        private const val WORK = """Write the document. Use these parts, in this order, and leave out a part for which nothing was said:

# the work or subject, in three to nine words
Two to four sentences: what this is about, why it is done, how much of it there is and until when.

## ${Written.TOOLS}
| Name | Where to find it | What it is used for |
Only sites, programs, sheets, servers and chats. No buttons, fields, files or commands.

## ${Written.NEEDS}
- accounts, access, groups and programs that are needed first: one per line, its name in bold, then how to get it and how long that takes

## ${Written.STEPS}
All steps of the work, in the order in which it is done, from the first to the last:
### Step 1: name of the step, beginning with a verb
1. one action per line, beginning with a verb, with the exact names and values. A command is one action: write it whole, between ` signs
   - each field of a form that is filled in, with its value, on a line of its own like this
> a warning, an exception, a check, or what must never be done in this step: every one that was said, each on a line of its own that begins with >

## ${Written.TROUBLES}
| What you see | What to do |

## ${Written.GOOD}
- facts, rules and agreements that are not in the parts above: one per line, beginning with two or three words in bold that name the thing

## ${Written.JOBS}
| Who | What | Until when |
Only what somebody said they will do after the call, or was asked to do. "-" where nobody was named.

## ${Written.OPEN}
- what nobody could answer yet"""
        private const val MEETING = """Write the notes. Use these parts, in this order, and leave out a part for which nothing was said:

# the subject of the call, in three to nine words
Two to four sentences: what the call was about and what came out of it, the weightiest thing first.

## ${Written.DECIDED}
- what was agreed on, one sentence each, with its figures and days

## ${Written.SUBJECTS}
### the first subject: two to six words that name the thing itself
- what somebody who missed the call has to know about it: what is the case, what went wrong, what it costs, who wants what and why. One plain sentence each, two to six of them.
### the next subject
- the same for it
Every subject that took more than a minute or two gets a heading of its own: three to eight in a long call, one or two in a short one. Each comes once, wherever in the call it was spoken of.

## ${Written.JOBS}
| Who | What | Until when |
Only what somebody said they will do after the call, or was asked to do. "You" for the person called You, "-" where nobody was named.

## ${Written.OPEN}
- what nobody could answer yet"""
    }
}
