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
import com.jubayed.baithak.core.Utterance

/**
 * Notes written by the language model, with the rules' notes ([draft]) as its judge.
 *
 * The whole call is read at once where it fits, and in parts where it does not. Every line that the model writes must
 * name the lines of the transcript it comes from, and is checked against them: a figure, a name or a job that was
 * never said there is thrown out. The to-dos that the rules have found are put to the model, which drops what is none,
 * says the others clearly and adds what is missing. So it can put things better than the rules do, find what they missed
 * and drop what they misread, but it cannot make things up unnoticed.
 */
class Scribe(private val brain: Brain, private val info: CallInfo, private val transcript: List<Utterance>, private val draft: CallNotes, private val jots: List<String> = emptyList()) {
    private val bangla = Text.isBangla(transcript.joinToString(" ") { it.text })
    private val dates = Dates(info.began)
    private val check = Check(transcript, info, jots)
    private val place = transcript.withIndex().associate { it.value.id to it.index }

    private class Topic(val title: String, val points: List<Line>)
    private class Part(val topics: List<Topic>, val decisions: List<Line>, val tasks: List<Task>, val questions: List<Line>)
    private val nothing = Part(emptyList(), emptyList(), emptyList(), emptyList())

    /** [step] hears how far it is, 0 to 1, and can stop the work by returning false; then the draft stands. */
    fun write(name: String, step: (Float) -> Boolean = { true }): CallNotes {
        val parts = split(); val read = ArrayList<Part>(); val all = parts.size + .45f
        for ((i, p) in parts.withIndex()) {
            if (!step(i / all)) return draft
            val x = part(p) { share -> step((i + share * .7f) / all) }; if (over) return draft
            read += Part(x.topics, x.decisions, todos(p) { share -> step((i + .7f + share * .28f) / all) }, x.questions); if (over) return draft
        }
        if (!step(parts.size / all)) return draft
        val topics = topics(read.flatMap { it.topics }); val points = topics.flatMap { it.points }
        if (points.isEmpty()) return draft
        val decisions = one(read.flatMap { it.decisions }); val tasks = read.flatMap { it.tasks }.let { l -> val out = ArrayList<Task>(); for (t in l) if (out.none { it.owner == t.owner && same(it.text, it.from, t.text, t.from) }) out += t; out.sortedBy { it.from.firstOrNull() ?: 0 } }; val questions = one(read.flatMap { it.questions })
        val (title, told) = whole(if (parts.size == 1) parts[0] else null, topics, decisions, tasks) { step((parts.size + it * .4f) / all) }; if (over) return draft
        step(1f); val overview = brief(worth(told.flatMap(::thoughts), title), tasks).ifEmpty { points.take(4) }
        // A model that says next to nothing about a call of which there is much to say does not take the place of the rules.
        if (overview.size + points.size < 3 && draft.overview.size > 1) return draft
        return draft.copy(title = title ?: draft.title, overview = overview, tasks = tasks.map(::undated), decisions = decisions, questions = questions, by = name, chapters = chapters(topics).ifEmpty { draft.chapters }, points = emptyList(), risks = emptyList())
    }

    /** Lines that say something, and not what another one, or the [title], has said already. */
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
    private fun worth(l: List<Line>, title: String? = null): List<Line> { val out = ArrayList<Line>(); val head = title?.let(Text::content).orEmpty(); val names = (listOfNotNull(info.name) + info.people.values + "the call").flatMap(Text::content).toSet(); for (x in l) { val c = Text.content(x.text); if ((c.toSet() - names).size < 2 || head.isNotEmpty() && head.containsAll(c) || out.any { Text.overlap(c, Text.content(it.text)) >= .8 }) continue; out += x }; return out }
    /** Without the sentences that only say again what stands above them. */
    private fun fresh(l: List<Line>): List<Line> { val seen = ArrayList<List<String>>(); return l.mapNotNull { x -> val left = x.text.split(Regex("(?<=[.!?।])\\s+")).filter { s -> val c = Text.content(s); (seen.none { Text.overlap(c, it) >= .72 }).also { if (it) seen += c } }; if (left.isEmpty()) null else x.copy(text = left.joinToString(" ")) } }
    private fun one(l: List<Line>): List<Line> { val out = ArrayList<Line>(); for (x in l) if (out.none { same(it.text, it.from, x.text, x.from) }) out += x; return out.sortedBy { it.from.first() }.take(12) }
    /** What was talked about, in order. A subject that goes on in the next part, or comes up again, is one. */
    private fun topics(l: List<Topic>): List<Topic> {
        val out = ArrayList<Topic>(); val seen = ArrayList<Line>()
        for (t in l) { val p = worth(t.points).filter { x -> seen.none { Text.overlap(Text.content(it.text), Text.content(x.text)) >= .8 } }; if (p.isEmpty()) continue; seen += p; val i = out.indexOfFirst { val a = Text.content(it.title); val b = Text.content(t.title); a.isNotEmpty() && Text.overlap(a, b) >= .6 }; if (i >= 0) out[i] = Topic(out[i].title, (out[i].points + p).take(6)) else out += Topic(t.title, p) }
        return out.sortedBy { t -> t.points.minOf { it.from.first() } }.take(14)
    }
    private fun chapters(l: List<Topic>): List<Chapter> { val starts = l.map { t -> place[t.points.minOf { it.from.first() }] ?: 0 }; return l.mapIndexed { i, t -> val last = (starts.getOrNull(i + 1)?.minus(1) ?: transcript.lastIndex).coerceAtLeast(starts[i]); Chapter(t.title, transcript[starts[i]].startMs, transcript[last].endMs, t.points, starts[i], last) } }

    private fun who(u: Utterance) = if (u.voice == 0) "You" else info.short(u.voice).capital()
    /** The voice that goes by [name], if one does. */
    private fun voice(name: String): Int? = if (!info.many) null else (1..info.voices).firstOrNull { info.short(it).equals(name, true) || info.name(it).equals(name, true) }
    /** The transcript as the model reads it. It stands first in everything that is asked, so that it is read only once. */
    private fun heard(lines: List<Utterance>) = buildString { appendLine("Transcript:"); lines.forEach { appendLine("[${it.id}] ${who(it)}: ${Numbers.figures(Text.clean(it.text))}") }; if (jots.isNotEmpty()) { appendLine(); appendLine("What you typed during the call:"); jots.forEach { appendLine("- $it") } }; appendLine() }

    /** Parts of the call small enough to read at once, each beginning with the last lines of the one before. */
    fun split(): List<List<Utterance>> {
        val room = brain.context - ANSWER - 900
        val out = ArrayList<List<Utterance>>(); var part = ArrayList<Utterance>(); var used = 0
        for (u in transcript) {
            // Bangla costs a small model several tokens a word, so it is counted by length and not guessed by words.
            val cost = if (Text.isBangla(u.text)) u.text.length else u.text.length / 3 + 8
            if (used + cost > room && part.size > 4) { out += part; part = ArrayList(part.takeLast(3)); used = part.sumOf { it.text.length / 2 } }
            part += u; used += cost
        }
        if (part.size > 3 || out.isEmpty()) out += part else out[out.lastIndex] = out.last() + part
        return out
    }

    private var over = false
    private fun ask(user: String, grammar: String, most: Int, long: Float, step: (Float) -> Boolean): Map<*, *>? = Json.readCut(brain.answer(system(), user, grammar, most) { t -> step((t.length / long).coerceAtMost(.97f)).also { if (!it) over = true } }) as? Map<*, *>
    private fun Map<*, *>.items(k: String) = (this[k] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }

    /** A line that the model wrote, tied to the place it speaks of: the one it names, or else the one it was plainly made from. */
    private fun line(x: Map<*, *>, ids: Set<Int>): Line? {
        val t = (x["text"] as? String)?.trim()?.takeIf { it.length > 3 } ?: return null
        val from = (x["lines"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }.filter { it in ids }.distinct()
        if (from.isNotEmpty() && check.holds(t, from)) return Line(finish(t), from)
        return check.place(t, ids)?.let { Line(finish(t), listOf(it)) }
    }

    private fun part(lines: List<Utterance>, step: (Float) -> Boolean): Part {
        val ids = lines.map { it.id }.toSet()
        val m = ask(heard(lines) + PART, GRAMMAR, ANSWER, 3_600f, step) ?: return nothing
        return Part(
            m.items("topics").mapNotNull { t -> val name = (t["title"] as? String)?.trim()?.trim('.', '"')?.takeIf { it.length > 2 }?.let(check::plain) ?: return@mapNotNull null; val p = t.items("points").mapNotNull { line(it, ids) }; if (p.isEmpty()) null else Topic(name.capital(), p) },
            m.items("decisions").mapNotNull { line(it, ids) }.map { it.copy(on = dates.first(it.text) ?: it.from.firstNotNullOfOrNull { id -> dates.first(said(id)) }) },
            emptyList(),
            m.items("questions").mapNotNull { line(it, ids) },
        )
    }

    /** One to-do as the model wrote it, or null when nobody in the call can be meant or the words were never said. */
    private fun task(x: Map<*, *>, ids: Set<Int>): Task? {
        val l = line(x, ids) ?: return null; val due = (x["due"] as? String)?.takeIf { it.isNotBlank() }; val whose = (x["who"] as? String).orEmpty().trim(); val v = voice(whose)
        // A small model that did not understand copies whole lines of the talk. A to-do is short.
        if (Text.words(l.text).size > 26 || TALK.containsMatchIn(l.text)) return null
        val o = when { whose.equals("me", true) || whose.equals("you", true) -> Owner.ME; v != null -> Owner.THEM; info.many && whose.equals("them", true) -> Owner.OTHER; whose.equals("both", true) -> Owner.BOTH; whose.equals("them", true) || whose.equals(info.themShort, true) || info.name?.contains(whose, true) == true -> Owner.THEM; else -> Owner.OTHER }
        if (o == Owner.OTHER && !whose.equals("them", true) && !check.named(whose)) return null
        // A day counts only if it was said in the lines the task comes from.
        val day = l.from.flatMap { dates.all(said(it)) }.let { all -> val want = due?.let(dates::first); all.firstOrNull { it.date == want?.date } ?: want?.takeIf { check.holds(due, l.from) } }
        return Task(o, l.text.trimEnd('.'), l.from, day, ownerName = if (v != null) info.name(v) else whose.takeIf { o == Owner.OTHER && !it.equals("them", true) })
    }

    /**
     * What is to be done. The rules find nearly everything that sounds like a promise, and much that is none; the model
     * goes through their list, puts each one so that it can be done from the note alone, and adds what they missed.
     */
    private fun todos(lines: List<Utterance>, step: (Float) -> Boolean): List<Task> {
        val ids = lines.map { it.id }.toSet(); val rules = draft.tasks.filter { t -> t.from.any { it in ids } }.take(14)
        val hint = if (rules.isEmpty()) "" else "A simple search found these. Some are wrong, and some are unclear:\n" + rules.joinToString("\n") { "- ${owner(it)}: ${it.text}" } + "\n\n"
        val found = ask(heard(lines) + "Now the to-dos. " + hint + TODO, TASKS, 900, 1_400f, step)?.takeIf { it["tasks"] is List<*> }?.items("tasks")?.mapNotNull { task(it, ids) }
            // An answer that cannot be read leaves the rules' own judgement: a day that was named is a good sign.
            ?: return rules.filter { it.agreed && it.due != null }
        val out = ArrayList<Task>()
        for (t in found) {
            // The rules know for certain who was speaking, so on whose task it is, and on the day, their word stands.
            val known = rules.maxByOrNull { alike(it.text, it.from, t.text, t.from) }?.takeIf { same(it.text, it.from, t.text, t.from) }
            if (known == null && t.due == null && !bangla && t.from.none { PLEDGE.containsMatchIn(said(it)) }) continue
            val x = if (known == null) t else t.copy(owner = known.owner, ownerName = known.ownerName, due = known.due ?: t.due, agreed = known.agreed, from = (known.from + t.from).distinct())
            if (out.none { it.owner == x.owner && same(it.text, it.from, x.text, x.from) }) out += x
        }
        // A promise with a day on it is not lost because the model passed over it, as long as it can be understood by itself.
        for (t in rules) if (t.agreed && t.due != null && !VAGUE.containsMatchIn(t.text) && out.none { same(it.text, it.from, t.text, t.from) }) out += t
        return out
    }

    private fun said(id: Int) = place[id]?.let { transcript[it].text }.orEmpty()
    /** The owner is "you" in what is written for them, whatever the model made of the name in the transcript. */
    private fun you(t: String) = t.replace(ME) { m -> val first = m.range.first == 0 || t.substring(0, m.range.first).trimEnd().last() in ".:!?"; (if (m.groupValues[1].isEmpty()) "you" else "your").let { if (first) it.capital() else it } }
    private fun finish(t: String) = Numbers.figures(you(t)).capital().let { if (it.last() in ".?!।") it else "$it." }
    private fun owner(t: Task) = when (t.owner) { Owner.ME -> "You"; Owner.THEM -> t.ownerName ?: info.themShort; Owner.BOTH -> "both"; Owner.OTHER -> t.ownerName ?: "someone else" }

    private fun alike(a: String, af: List<Int>, b: String, bf: List<Int>) = Text.overlap(Text.content(a), Text.content(b)) + if (af.any { x -> bf.any { kotlin.math.abs(it - x) <= 1 } }) .3 else 0.0
    private fun same(a: String, af: List<Int>, b: String, bf: List<Int>): Boolean {
        val words = Text.overlap(Text.content(a), Text.content(b))
        return words >= .7 || words >= .34 && af.any { x -> bf.any { kotlin.math.abs(it - x) <= 1 } }
    }

    /** The title, and the call in a few sentences, the first of which can stand alone. [lines]: the transcript, where it fits; else it is told from the notes. */
    private fun whole(lines: List<Utterance>?, topics: List<Topic>, decisions: List<Line>, tasks: List<Task>, step: (Float) -> Boolean): Pair<String?, List<Line>> {
        val from = lines?.let(::heard) ?: buildString {
            appendLine("Notes of a call with ${others()}, ${(transcript.last().endMs - transcript.first().startMs) / 60_000 + 1} minutes:"); topics.forEach { t -> appendLine(t.title); t.points.forEach { appendLine("[${it.from.first()}] ${it.text}") } }
            if (decisions.isNotEmpty()) { appendLine("Decided:"); decisions.forEach { appendLine("[${it.from.first()}] ${it.text}") } }
            if (tasks.isNotEmpty()) { appendLine("To do:"); tasks.forEach { appendLine("[${it.from.first()}] ${owner(it)}: ${it.text}") } }; appendLine()
        }
        val m = ask(from + ALL, WHOLE, 600, 1_500f, step) ?: return null to emptyList()
        val title = (m["title"] as? String)?.trim()?.trim('.', '"')?.let(check::plain)?.takeIf { it.length in 4..70 && check.holds(it, null) }?.capital()
        val ids = place.keys; fun told(x: Map<*, *>): Line? { val t = (x["text"] as? String)?.trim()?.takeIf { it.length > 8 && check.holds(it, null) } ?: return null; val f = (x["lines"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }.filter { it in ids }.distinct().ifEmpty { listOfNotNull(check.place(t, ids)) }.ifEmpty { return null }; return Line(finish(t), f) }
        val gist = (m["gist"] as? Map<*, *>)?.let(::told); return title to fresh(listOfNotNull(gist) + m.items("summary").mapNotNull(::told)).take(7)
    }

    private fun others() = if (info.many) (1..info.voices).joinToString { info.name(it) } else info.them
    private fun system() = """You write the notes of a phone call for one of the people in it, who is called You in the transcript. ${if (info.many) "The others are" else "The other side is"} ${others()}.
The transcript was made by speech recognition, so some words are wrong: work out what was meant, and leave out what makes no sense.
Rules:
- Use only what was said in the call. Never guess and never add advice.
- Write whole, clear sentences in your own words that someone who was not there understands without the transcript. Do not copy spoken phrases.
- Speak to the reader: "you" is the person called You, and ${if (info.many) "everyone else goes by name, so that it is clear who said or wants what" else "the other side is ${info.themShort.capital()}"}. Never write "I", "me" or "the speaker".
- Name in "lines" the numbers of the transcript lines that each item comes from.
- Leave out greetings, jokes, small talk and talk about the call itself.
- ${if (bangla) "Write in Bangla, in Bangla letters. Keep English product names as they are." else "Write in English."}"""

    companion object {
        private const val ANSWER = 1_500
        private const val PART = "Write the minutes as JSON:\n- \"topics\": what the call was about, one to six subjects in order, each with a title of two to five words and its points. A point says what was reported, proposed, wanted or found out, by whom, with the figures, names and reasons that matter.\n- \"decisions\": only what they agreed on.\n- \"questions\": what was asked and is still open at the end.\nLeave a list empty when there is nothing for it."
        private const val TODO = "Go through the call and write the final list as JSON, \"tasks\" in the order they came up: everything that someone said they will do after the call, or was asked to do and did not refuse. Keep what is right in the list above, leave out what is no real to-do or was already done in the call itself, such as presenting, explaining or deciding something, and add what is missing.\n- \"who\" is you, both, or the name of whoever does it.\n- \"text\" begins with a verb and says in one short sentence what to do, so clearly that it can be done from this note alone: name the thing itself, not \"it\", \"them\" or \"that\".\n- \"due\" is the day in the words used, or \"\"."
        private const val ALL = "Now sum up the whole call as JSON:\n- \"title\": what it was about, at most seven words.\n- \"gist\": what came out of the call, in one sentence of at most 20 words for someone who has five seconds. Say the decision, result or problem itself, with its day or figure. Never write that they discussed, agreed on or went over things.\n- \"summary\": two to five more sentences on the rest, most important first, without saying the gist again."
        private const val TEXT = "text ::= \"\\\"\" char{4,260} \"\\\"\"\nchar ::= [^\"\\\\\\x00-\\x1F]\nlines ::= \"[\" num (\", \" num){0,3} \"]\"\nnum ::= [0-9]{1,5}\n"
        private const val ITEM = "item ::= \"{\\\"text\\\": \" text \", \\\"lines\\\": \" lines \"}\"\n"
        const val GRAMMAR = "root ::= \"{\\\"topics\\\": [\" topic (\", \" topic){0,5} \"], \\\"decisions\\\": [\" (item (\", \" item){0,5})? \"], \\\"questions\\\": [\" (item (\", \" item){0,3})? \"]}\"\n" +
            "topic ::= \"{\\\"title\\\": \\\"\" char{3,44} \"\\\", \\\"points\\\": [\" item (\", \" item){0,3} \"]}\"\n" +
            ITEM + TEXT
        const val TASKS = "root ::= \"{\\\"tasks\\\": [\" (task (\", \" task){0,11})? \"]}\"\n" + "task ::= \"{\\\"who\\\": \\\"\" name \"\\\", \\\"text\\\": \" text \", \\\"due\\\": \\\"\" char{0,40} \"\\\", \\\"lines\\\": \" lines \"}\"\nname ::= \"you\" | \"both\" | [A-Z\\u0980-\\u09FF] [^\"\\\\\\x00-\\x1F]{1,24}\n" + TEXT
        const val WHOLE = "root ::= \"{\\\"title\\\": \\\"\" char{4,60} \"\\\", \\\"gist\\\": \" item \", \\\"summary\\\": [\" item (\", \" item){0,4} \"]}\"\n" + ITEM + TEXT
        /** What is done by saying it, in the call itself. */
        private val TALK = Regex("^(?:agree|mention|acknowledge|greet|thank|introduce|present (?:yourself|self|oneself)|speak|talk about|outline|state|say that|note that|discuss|listen|express|explain|describe|confirm that|know|understand|think|experience|take (?:a|your|the) turn|be |have )\\b?", RegexOption.IGNORE_CASE)
        /** Words with which something is promised, or asked for. A to-do that neither the rules found nor such a word backs is a small model's guess. */
        private val PLEDGE = Regex("\\b(?:i'?ll|we'?ll|you'?ll|he'?ll|she'?ll|they'?ll|will|going to|gonna|can you|could you|would you|please|need(?:s)? to|have to|has to|should|must|let me|make sure|don'?t forget|remember to|want you to|i can|i could|we can|on it|assigned?|responsible|in charge|your (?:job|task|part)|by (?:the|tomorrow|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday|next|end)|tomorrow|tonight|next (?:week|time|meeting|month))\\b", RegexOption.IGNORE_CASE)
        private val ENDS = Regex("(?<=[a-z\\d)%][.!?]) (?=\\p{Lu})|(?<=।) ")
        private val LEANS = Regex("^(?:it|that|this|they|these|those|then|so|but|and|he|she|his|her|their|its|both|also|however|therefore|otherwise)\\b", RegexOption.IGNORE_CASE)
        private val OF_THAT_DAY = Regex("\\b(?:for|from|of|about|since|the|this|that|and|or|to|until|till|between|after|before)$", RegexOption.IGNORE_CASE)
        private val BY = Regex(" (?:by|on|at|in)$", RegexOption.IGNORE_CASE)
        private val VAGUE = Regex("\\b(?:it|that|this|them|those|these|one)\\b", RegexOption.IGNORE_CASE)
        private val ME = Regex("\\b(?:Me|You)((?:'|’)s)?\\b")
    }
}

/** Whether what a model wrote was really said. */
class Check(private val transcript: List<Utterance>, private val info: CallInfo, jots: List<String> = emptyList()) {
    private val at = transcript.withIndex().associate { it.value.id to it.index }
    private val all = Pile(transcript.map { it.text } + jots + (listOfNotNull(info.name) + info.people.values))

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
    fun holds(line: String, from: List<Int>?): Boolean {
        val text = line.replace(Regex("\\bSpeaker \\d+"), "someone")
        val near = if (from == null) all else Pile(from.flatMap { id -> val i = at[id] ?: return@flatMap emptyList(); (i - 3..i + 3).mapNotNull { transcript.getOrNull(it)?.text } } + (listOfNotNull(info.name) + info.people.values))
        // A figure must have been said, there or, for a summary, anywhere.
        if (figuresIn(text).any { it !in near.figures && it !in all.figures }) return false
        if (from != null && figuresIn(text).any { it !in near.figures }) return false
        // So must a name: a capital inside a sentence.
        for (n in NAME.findAll(text)) { val w = n.value.lowercase(); if (w !in all.words && Text.stem(w) !in all.stems && w !in KNOWN && w !in Text.STOP) return false }
        val c = Text.content(text).toSet()
        if (c.isEmpty()) return from == null
        val known = c.count { s -> s in near.stems || near.stems.any { o -> o.length > 4 && s.length > 4 && (o.startsWith(s.take(5)) || s.startsWith(o.take(5))) } }
        return known >= c.size * (if (from == null) .5 else .45)
    }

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
        private val FIGURE = Regex("\\d[\\d,]*(?:\\.\\d+)?")
        fun figuresIn(s: String): List<String> = FIGURE.findAll(Text.asciiDigits(s)).map { it.value.replace(",", "").trimEnd('.') }.toList()
    }
}
