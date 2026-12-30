package com.jubayed.baithak.core

import com.jubayed.baithak.core.Text.capital
import com.jubayed.baithak.core.brain.Json
import java.time.LocalDate
import java.time.LocalTime

/** Notes to and from the text that is kept in the app's database. Tasks are kept on their own, since they get ticked, moved and searched. */
object Saved {
    fun write(n: CallNotes): String = Json.write(mapOf(
        "title" to n.title, "by" to n.by, "overview" to n.overview.map(::line), "decisions" to n.decisions.map(::line), "questions" to n.questions.map(::line),
        "facts" to n.facts.map(::line), "risks" to n.risks.map(::line),
        "chapters" to n.chapters.map { mapOf("title" to it.title, "from" to it.fromMs, "to" to it.toMs, "first" to it.first, "last" to it.last, "points" to it.points.map(::line)) },
        "people" to n.people.map { mapOf("voice" to it.voice, "ms" to it.ms, "points" to it.points.map(::line)) }, "points" to n.points.map(::line),
        "topics" to n.topics.map { mapOf("title" to it.title, "result" to it.result, "ms" to it.ms, "points" to it.points.map(::line)) },
    ) + if (n.steps.isEmpty() && n.tools.isEmpty() && n.troubles.isEmpty() && n.needs.isEmpty()) emptyMap() else mapOf(
        "steps" to n.steps.map { mapOf("title" to it.title, "does" to it.does.map(::line), "mind" to it.mind.map(::line)) }, "needs" to n.needs.map(::line),
        "tools" to n.tools.map { mapOf("name" to it.name, "where" to it.where, "use" to it.use, "f" to it.from) }, "troubles" to n.troubles.map { mapOf("sees" to it.sees, "does" to it.does, "f" to it.from) },
    ))

    private fun line(l: Line): Map<String, Any?> = buildMap { put("t", l.text); put("f", l.from); l.on?.let { put("on", day(it)) } }
    fun day(w: When): String = w.date.toString() + (w.time?.let { "T$it" } ?: "")
    fun day(s: String?): When? = s?.takeIf { it.isNotEmpty() }?.let { runCatching { When(LocalDate.parse(it.substringBefore('T')), it.substringAfter('T', "").takeIf(String::isNotEmpty)?.let(LocalTime::parse)) }.getOrNull() }

    fun read(s: String, tasks: List<Task>): CallNotes {
        val m = Json.read(s) as Map<*, *>
        fun int(v: Any?) = (v as Number).toInt()
        fun lines(v: Any?) = (v as List<*>).map { it as Map<*, *> }.map { Line(it["t"] as String, (it["f"] as List<*>).map(::int), day(it["on"] as String?)) }
        return CallNotes(m["title"] as String, lines(m["overview"]), tasks, lines(m["decisions"]), lines(m["questions"]), lines(m["facts"]), lines(m["risks"]),
            (m["chapters"] as List<*>).map { it as Map<*, *> }.map { Chapter(it["title"] as String, (it["from"] as Number).toLong(), (it["to"] as Number).toLong(), lines(it["points"]), int(it["first"]), int(it["last"])) }, m["by"] as String,
            (m["people"] as? List<*>).orEmpty().map { it as Map<*, *> }.map { Person(int(it["voice"]), (it["ms"] as Number).toLong(), lines(it["points"])) }, (m["points"] as? List<*>)?.let(::lines).orEmpty(),
            (m["topics"] as? List<*>).orEmpty().map { it as Map<*, *> }.map { Topic(it["title"] as String, it["result"] as? String ?: "", lines(it["points"]), (it["ms"] as? Number)?.toLong() ?: 0) },
            (m["steps"] as? List<*>).orEmpty().map { it as Map<*, *> }.map { Step(it["title"] as String, lines(it["does"]), lines(it["mind"])) }, (m["needs"] as? List<*>)?.let(::lines).orEmpty(),
            (m["tools"] as? List<*>).orEmpty().map { it as Map<*, *> }.map { Tool(it["name"] as String, it["where"] as String, it["use"] as String, (it["f"] as List<*>).map(::int)) },
            (m["troubles"] as? List<*>).orEmpty().map { it as Map<*, *> }.map { Trouble(it["sees"] as String, it["does"] as String, (it["f"] as List<*>).map(::int)) })
    }
}

/** The notes as a message: plain text with WhatsApp's own marks, short enough to send to the person the call was with. */
object Share {
    /** [said] is the talk the notes were made of, to say whose words the summary is in; [whole] is what goes along word for word. */
    fun text(info: CallInfo, n: CallNotes, whole: List<Utterance> = emptyList(), said: List<Utterance> = whole): String = buildString {
        val by = if (info.many && !n.told) said.associate { it.id to it.voice } else emptyMap()
        append("*").append(n.title).append("*\n").append(Said.day(info.began.toLocalDate(), null)).append(if (info.name != null) ", call with ${info.name}" else "").append("\n")
        fun part(title: String, rows: List<String>) { if (rows.isNotEmpty()) { append("\n*").append(title).append("*\n"); rows.forEach { append("- ").append(it).append("\n") } } }
        part("In short", n.overview.map { l -> (by[l.from.firstOrNull()]?.let { v -> (if (v == 0) "Me" else info.name(v)) + ": " } ?: "") + mine(l.text) })
        // How something is done, as it was shown, in the order somebody would need it.
        part("Before you start", n.needs.map { mine(it.text) })
        part("Tools and places", n.tools.map { t -> "*${t.name}*" + listOf(t.where, t.use).filter(String::isNotEmpty).joinToString(", ").let { if (it.isEmpty()) "" else ": $it" } })
        if (n.steps.isNotEmpty()) { append("\n*Step by step*\n"); n.steps.forEachIndexed { i, s -> append(i + 1).append(". *").append(s.title).append("*\n"); s.does.forEach { append("- ").append(mine(it.text)).append("\n") }; s.mind.forEach { append("! ").append(mine(it.text)).append("\n") } } }
        part("When something goes wrong", n.troubles.map { "*${it.sees.trimEnd('.')}*: ${mine(it.does)}" })
        // The main topics come first and whole: what each was about, and what came of it.
        if (n.topics.isNotEmpty()) { append(if (n.steps.isEmpty()) "\n*Main topics*\n" else "\n*Also talked about*\n"); n.topics.forEachIndexed { i, t -> append(i + 1).append(". *").append(t.title).append("*\n"); if (t.result.isNotEmpty()) append(mine(t.result)).append("\n"); t.points.forEach { append("- ").append(mine(it.text)).append("\n") } } }
        else part("Point by point", n.points.map { mine(it.text) })
        part("Decided", n.decisions.map { mine(it.text) })
        part("To do", n.tasks.filter { !it.done }.map { t -> owner(t, info) + mine(t.text).trimEnd('.') + (t.due?.let { " (${Said.day(it.date, info.began.toLocalDate())}${it.time?.let { x -> ", ${Said.time(x)}" } ?: ""})" } ?: "") })
        part("Still open", n.questions.map { mine(it.text) }); part("Worth keeping", n.facts.map { mine(it.text) })
        // Who said what says nothing new when the summary is all there is.
        if (n.people.size > 1 && n.people.any { it.points.isNotEmpty() }) { append("\n*Who said what*\n"); n.people.filter { it.points.isNotEmpty() }.forEach { p -> append("_").append(if (p.voice == 0) "Me" else info.name(p.voice)).append("_\n"); p.points.forEach { append("- ").append(mine(it.text)).append("\n") } } }
        if (whole.isNotEmpty()) { append("\n*Everything said*\n"); whole.forEach { append(if (info.flat) "" else if (it.voice == 0) "Me: " else "${info.name(it.voice)}: ").append(it.text).append("\n") } }
    }.trimEnd()

    /** On the owner's own screen the notes say "you"; in a message the owner sends, that is "I": "Send me the email", "I will prepare the demo". */
    fun mine(text: String): String {
        var t = text; for ((r, to) in MINE) t = r.replace(t) { m -> to.replace("$1", m.groupValues.getOrElse(1) { "" }).let { x -> if (m.value[0].isUpperCase()) x.capital() else x } }
        return t
    }
    private val MINE = listOf("you are" to "I am", "you're" to "I'm", "you were" to "I was", "you'll" to "I'll", "you've" to "I've", "you'd" to "I'd", "yourself" to "myself", "yours" to "mine", "your" to "my",
        "are you" to "am I", "were you" to "was I", "(let|tell|give|gave|send|sent|show|ask|asked|told|help|call|email|mail|text|remind|update|get|for|to|with|from|of|by|at|on|about|than|and) you" to "$1 me",
        "you(?=\\s*(?:$|[.,;?!)]|(?:and|or|by|on|in|at|to|about|when|if|that|the|a|an|tomorrow|today|right|before|after|for|some|this|know|it|as|from)\\b))" to "me", "you" to "I").map { (a, b) -> Regex("(?<![\\p{L}'])$a(?![\\p{L}'])", RegexOption.IGNORE_CASE) to b }

    fun owner(t: Task, info: CallInfo): String = when (t.owner) { Owner.ME -> "Me: "; Owner.THEM -> if (info.flat) "" else "${(t.ownerName ?: info.themShort).capital()}: "; Owner.BOTH -> "Both of us: "; Owner.OTHER -> t.ownerName?.let { "$it: " } ?: "" }
}

/** Days and times the way people say them. */
object Said {
    fun day(d: LocalDate, today: LocalDate?): String {
        val name = d.dayOfWeek.name.lowercase().capital(); val month = d.month.name.lowercase().capital().take(3)
        if (today != null) when (today.until(d, java.time.temporal.ChronoUnit.DAYS)) { 0L -> return "today"; 1L -> return "tomorrow"; -1L -> return "yesterday"; in 2L..6L -> return name }
        return "${name.take(3)} ${d.dayOfMonth} $month" + if (today != null && d.year != today.year) " ${d.year}" else ""
    }
    fun time(t: LocalTime): String { val h = (t.hour + 11) % 12 + 1; return "$h${if (t.minute > 0) ":%02d".format(t.minute) else ""} ${if (t.hour < 12) "AM" else "PM"}" }
    fun long(ms: Long): String { val s = ms / 1000; return when { s < 60 -> "$s s"; s < 3600 -> "${s / 60} min"; else -> "${s / 3600} h ${s % 3600 / 60} min" } }
    fun clock(ms: Long): String { val s = ms / 1000; return if (s < 3600) "%d:%02d".format(s / 60, s % 60) else "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) }
}

/** Words the owner has put right before. Each correction is used in every later call. */
class Fixes(pairs: List<Pair<String, String>>) {
    private val all = pairs.filter { it.first.isNotBlank() && it.second.isNotBlank() }.sortedByDescending { it.first.length }.map { Regex("(?<![\\p{L}\\p{M}\\p{N}])" + Regex.escape(it.first) + "(?![\\p{L}\\p{M}\\p{N}])", RegexOption.IGNORE_CASE) to it.second }
    fun on(text: String): String = all.fold(text) { t, (from, to) -> t.replace(from) { to } }

    companion object {
        /** What was changed between [heard] and [put]: single words, or a few in a row, worth remembering. A rewritten sentence teaches nothing. */
        fun learn(heard: String, put: String): List<Pair<String, String>> {
            val a = heard.trim().split(Regex("\\s+")); val b = put.trim().split(Regex("\\s+"))
            fun bare(w: String) = w.trim { !it.isLetterOrDigit() && Character.getType(it) != Character.NON_SPACING_MARK.toInt() && Character.getType(it) != Character.COMBINING_SPACING_MARK.toInt() }
            val lcs = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices.reversed()) for (j in b.indices.reversed()) lcs[i][j] = if (bare(a[i]) == bare(b[j])) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
            val out = ArrayList<Pair<String, String>>(); var i = 0; var j = 0
            while (i < a.size || j < b.size) {
                if (i < a.size && j < b.size && bare(a[i]) == bare(b[j])) { i++; j++; continue }
                val i0 = i; val j0 = j
                while (i < a.size || j < b.size) { if (i < a.size && j < b.size && bare(a[i]) == bare(b[j])) break; if (j >= b.size || (i < a.size && lcs[i + 1][j] >= lcs[i][j + 1])) i++ else j++ }
                val from = a.subList(i0, i).joinToString(" ", transform = ::bare).trim(); val to = b.subList(j0, j).joinToString(" ", transform = ::bare).trim()
                if (from.length > 2 && to.length > 1 && i - i0 <= 3 && j - j0 <= 3) out += from to to
            }
            return out
        }
    }
}
