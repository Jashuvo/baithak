package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.Text.capital

/**
 * Notes as a language model writes them when it is asked for one clean document: a title, a few sentences, and parts
 * with headings, lists and tables. Read with patience, since a small model now and then forgets a mark or
 * puts a table where a list was asked for; and written out again, as the ground on which the parts of a long call become one.
 */
internal class Written {
    /** [at] says after which action a warning was written, so that "if this is left out" stays beside what it speaks of. */
    class Step(val title: String, val does: ArrayList<String> = ArrayList(), val mind: ArrayList<String> = ArrayList(), val at: HashMap<String, String> = HashMap()) {
        /** The warnings that belong right after [action]; those after the last one, and the rest, stand at the end. */
        fun after(action: String): List<String> = if (action == does.lastOrNull { !it.startsWith(UNDER) }) emptyList() else mind.filter { at[it] == action }
        fun atEnd(): List<String> { val placed = does.filter { !it.startsWith(UNDER) }.flatMap(::after).toSet(); return mind.filter { it !in placed } }
    }
    class Subject(val title: String, val points: ArrayList<String> = ArrayList())
    var title = ""
    val about = ArrayList<String>(); val tools = ArrayList<List<String>>(); val needs = ArrayList<String>(); val steps = ArrayList<Step>(); val troubles = ArrayList<Pair<String, String>>()
    val subjects = ArrayList<Subject>(); val good = ArrayList<String>(); val decided = ArrayList<String>(); val jobs = ArrayList<List<String>>(); val open = ArrayList<String>()

    /** How much there is in it, by lines. */
    val size get() = tools.size + needs.size + steps.sumOf { it.does.size + it.mind.size } + troubles.size + subjects.sumOf { it.points.size } + good.size + decided.size + jobs.size + open.size

    /** Whether [t] stands in it already, in other words perhaps. */
    fun says(t: String, share: Double = .8): Boolean { val c = Text.content(t); val x = Check.figuresIn(t); return (needs + good + decided + open + about + steps.flatMap { it.does + it.mind } + subjects.flatMap { it.points } + troubles.map { it.first + " " + it.second } + jobs.map { it.joinToString(" ") }).any { l -> val d = Text.content(l); c.size > 1 && c.count { it in d } >= c.size * share && x.all { it in l } } }

    /**
     * Puts back what got lost when a small model made one document of the notes of several [parts]: a whole step or subject that is
     * gone, a command or address that stands nowhere any more, a warning, a to-do, a question. That it says a thing in fewer words is what it was asked for.
     */
    fun mend(parts: Written) {
        val whole = toString().lowercase(); fun gone(t: String) = !says(t, .6)
        /** The step that says most of [t], or -1. */
        fun home(t: String): Int { val c = Text.content(t).toSet(); if (c.size < 2) return -1; val f = steps.map { s -> (s.does + s.mind).maxOfOrNull { l -> Text.content(l).toSet().count { it in c } } ?: 0 }; val b = f.max(); return if (steps.isNotEmpty() && b >= 2 && b * 2 >= c.size) f.indexOf(b) else -1 }
        var last = -1
        if (steps.isNotEmpty() || parts.steps.size > 2) for (s in parts.steps) {
            val own = s.does.filter { !it.startsWith(UNDER) }; val lost = own.filter(::gone).toSet(); val homes = if (steps.isEmpty()) emptyList() else own.map(::home).filter { it >= 0 }
            val to = homes.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: steps.indexOfFirst { same(it.title, s.title) }
            if (lost.size >= 2 && lost.size * 10 >= own.size * 6) {
                val old = steps.firstOrNull { same(it.title, s.title) }
                if (old != null) { old.does += s.does.filter { it.startsWith(UNDER) || it in lost }; last = steps.indexOf(old) } else { last = if (last < 0 && to >= 0) to else last + 1; steps.add(last.coerceIn(0, steps.size), Step(s.title, ArrayList(s.does), ArrayList(s.mind), HashMap(s.at))) }
                continue
            }
            if (to < 0) continue; last = to; val here = steps[to]
            for (l in lost) if (CODE.findAll(l).any { it.groupValues[1].lowercase() !in whole }) {
                val before = s.does.take(s.does.indexOf(l)).lastOrNull { !it.startsWith(UNDER) }; val at = before?.let { b -> here.does.indexOfFirst { same(it, b) } } ?: -1; here.does.add(if (at < 0) here.does.size else at + 1, l)
            }
            s.mind.filterTo(here.mind, ::gone); here.at.putAll(s.at)
        }
        for (s in parts.subjects) { val lost = s.points.filter(::gone); if (lost.size >= 2 && lost.size * 10 >= s.points.size * 6) { val old = subjects.firstOrNull { same(it.title, s.title) }; if (old != null) old.points += lost else subjects += Subject(s.title, ArrayList(s.points)) } }
        for (t in parts.tools) if (tools.none { same(it[0], t[0]) } && t.drop(1).any { '/' in it || Regex("\\w\\.\\w").containsMatchIn(it) }) tools += t
        parts.troubles.filterTo(troubles) { (a, b) -> gone("$a $b") }; parts.jobs.filterTo(jobs) { gone(it[1]) }
        parts.needs.filterTo(needs, ::gone); parts.decided.filterTo(decided, ::gone); parts.open.filterTo(open, ::gone); for (g in parts.good) if (good.size < 14 && gone(g)) good += g
    }

    private enum class Part { ABOUT, TOOLS, NEEDS, STEPS, TROUBLES, SUBJECTS, GOOD, DECIDED, JOBS, OPEN, NONE }

    /** As text, the way it was asked for. */
    override fun toString() = buildString {
        fun part(name: String, l: Collection<*>, put: () -> Unit) { if (l.isNotEmpty()) { appendLine().append("## ").appendLine(name); put() } }
        fun list(name: String, l: List<String>) = part(name, l) { l.forEach { append("- ").appendLine(it) } }
        append("# ").appendLine(title); if (about.isNotEmpty()) appendLine(about.joinToString(" "))
        part(TOOLS, tools) { tools.forEach { appendLine("| " + it.joinToString(" | ") { x -> x.ifEmpty { "-" } } + " |") } }
        list(NEEDS, needs)
        part(STEPS, steps) { steps.forEachIndexed { i, s -> appendLine("### Step ${i + 1}: ${s.title}"); var n = 0; s.does.forEachIndexed { k, it -> if (it.startsWith(UNDER)) append("   - ").appendLine(it.trim()) else append("${++n}. ").appendLine(it); if (s.does.getOrNull(k + 1)?.startsWith(UNDER) != true) s.after(s.does.take(k + 1).last { x -> !x.startsWith(UNDER) }).forEach { m -> append("   > ").appendLine(m) } }; s.atEnd().forEach { append("> ").appendLine(it) } } }
        part(TROUBLES, troubles) { troubles.forEach { (a, b) -> appendLine("| $a | $b |") } }
        list(DECIDED, decided)
        part(SUBJECTS, subjects) { subjects.forEach { s -> appendLine("### ${s.title}"); s.points.forEach { append("- ").appendLine(it) } } }
        list(GOOD, good)
        part(JOBS, jobs) { jobs.forEach { appendLine("| " + it.joinToString(" | ") { x -> x.ifEmpty { "-" } } + " |") } }
        list(OPEN, open)
    }

    companion object {
        const val TOOLS = "Tools and places"; const val NEEDS = "Before you start"; const val STEPS = "Step by step"; const val TROUBLES = "When something goes wrong"; const val SUBJECTS = "Main topics"
        const val GOOD = "Good to know"; const val DECIDED = "Decided"; const val JOBS = "To do"; const val OPEN = "Open questions"
        /** Before a line that belongs under the one above it, like a field of a form that is filled in. */
        const val UNDER = "\t"
        /** Before a warning that stands right after the action it speaks of, and not at the end of the step. */
        const val WARN = "\t! "
        private val BARE = Regex("^(?:the|a|an|your|this|that) (?!.*\\b(?:is|are|was|were|has|have|had|must|can|cannot|can't|will|won't|may|do|does|doesn't|don't|not|never|only|needs?|takes?|stays?|goes|comes?|should|gets?|\\w+ed)\\b)", RegexOption.IGNORE_CASE)
        private val CODE = Regex("`([^`]{3,})`")

        private fun part(h: String): Part? { val l = h.lowercase(); return when {
            Regex("\\b(?:tools?|sites?|places)\\b").containsMatchIn(l) && !l.startsWith("step ") -> Part.TOOLS
            Regex("^before (?:you|we) (?:start|begin)|^(?:prerequisites|requirements|what (?:is|you) need)").containsMatchIn(l) -> Part.NEEDS
            Regex("^(?:the )?(?:step[- ]by[- ]step|steps|procedure|instructions|the work)\\b").containsMatchIn(l) -> Part.STEPS
            Regex("goes wrong|^(?:problems?|troubleshooting|when a step fails)\\b").containsMatchIn(l) -> Part.TROUBLES
            Regex("^(?:good|worth) to know|^worth knowing|^(?:other|more) (?:facts|information)").containsMatchIn(l) -> Part.GOOD
            Regex("^(?:decided|decisions?|agreed|agreements?|what was (?:decided|agreed))\\b").containsMatchIn(l) -> Part.DECIDED
            Regex("^(?:main |other )?(?:topics|subjects)\\b|^also (?:talked|discussed|said)").containsMatchIn(l) -> Part.SUBJECTS
            Regex("^(?:to[- ]?dos?|action items?|next steps|tasks)\\b").containsMatchIn(l) -> Part.JOBS
            Regex("^(?:open (?:questions|points|items)|still open|questions)\\b").containsMatchIn(l) -> Part.OPEN
            else -> null } }
        private val STEP = Regex("^step \\d{1,2} ?(?:[:.)–—-] ?|$)", RegexOption.IGNORE_CASE)
        private val BULLET = Regex("^(?:[-*•◦] +(?:\\[[ xX]?] *)?|\\d{1,2}[.)] +|\\[[ xX]?] *)")
        private val RULE = Regex("^[|: -]+$"); private val NONE = Regex("^\\W*(?:none|nothing(?: was said)?|n/a|not (?:mentioned|specified|said|applicable))\\W*$", RegexOption.IGNORE_CASE)
        /** A row of a table; the marks at its ends are often forgotten. */
        private fun cells(l: String) = l.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim().let { x -> if (x == "-" || x == "—" || x == "–" || NONE.matches(x)) "" else x } }
        private fun head(c: List<String>) = c.size > 1 && Regex("^\\W*(?:name|who|what you see|site|tool|problem)\\W*$", RegexOption.IGNORE_CASE).matches(c[0])
        private fun bare(h: String) = h.replace("**", "").trim(' ', '*', ':', '.', '#')
        private val SENTENCE = Regex("(?<=[\\p{L}\\d)`%*][.!?]) (?=[\\p{Lu}`*])")

        fun idle(s: String) = NONE.matches(s)
        /** Puts a line that was missing where it belongs: into the part that goes by [name], or the subject. */
        fun add(w: Written, name: String, c: List<String>) { val t = c[0].trimStart('>', ' ').replace(BULLET, ""); when (part(name)) {
            Part.TROUBLES -> if (c.size > 1) w.troubles += c[0] to c[1]; Part.GOOD -> w.good += t; Part.NEEDS -> w.needs += t; Part.DECIDED -> w.decided += t; Part.OPEN -> w.open += t
            // "Omar to bring the ladder | Friday" as well as "Omar | bring the ladder | Friday".
            Part.JOBS -> { val whole = t.count { it == ' ' } > 3; val m = if (whole) Regex("^(\\p{Lu}[\\w'-]+(?: \\p{Lu}[\\w'-]+)?) (?:to|will|has to|should|must|needs to) (.+)$").find(t) else null
                w.jobs += if (whole) listOf(m?.groupValues?.get(1).orEmpty(), (m?.groupValues?.get(2) ?: t).capital(), c.getOrElse(1) { "" }) else if (c.size > 1) c + List(maxOf(0, 3 - c.size)) { "" } else listOf("", t, "") }
            Part.TOOLS -> if (c.size > 1) w.tools += c.map { it.replace("**", "") }
            Part.STEPS, Part.ABOUT -> Unit
            Part.SUBJECTS -> { val x = Text.content(t).toSet(); fun fits(s: Subject) = Text.content(s.title + " " + s.points.joinToString(" ")).toSet().count { it in x }
                val s = w.subjects.maxByOrNull(::fits)?.takeIf { fits(it) >= 2 }; if (s != null) s.points += t else w.good += t }
            else -> { val s = w.subjects.firstOrNull { same(it.title, name) }; if (s != null) s.points += t else if (name.length in 4..60 && w.steps.isEmpty()) w.subjects += Subject(name.capital(), arrayListOf(t)) else w.good += t }
        } }

        /** Reads what a model wrote. [cut]: it ran into its limit, so its last line is no whole one. */
        fun read(answer: String, cut: Boolean = false): Written {
            val w = Written(); var on = Part.ABOUT; val lines = answer.lines().let { if (cut) it.dropLast(1) else it }
            fun step(t: String) { w.steps += Step(bare(t.replace(STEP, "")).capital()); on = Part.STEPS }
            for (raw in lines) {
                val l = raw.trim(); if (l.isEmpty() || l.startsWith("```") || RULE.matches(l)) continue; val deep = raw.length - raw.trimStart().length
                // A heading, by its marks or as a line in bold.
                val h = if (l.startsWith("#")) bare(l) else if (l.startsWith("**") && l.endsWith("**") && l.length < 60 && part(bare(l)) != null) bare(l) else null
                if (h != null) {
                    val level = l.takeWhile { it == '#' }.length; val p = part(h)
                    if (level == 1 && w.title.isEmpty()) { w.title = h.replace(Regex("^title: *", RegexOption.IGNORE_CASE), "").trim(); continue }
                    if (STEP.containsMatchIn(h)) { step(h); continue }
                    // A second title: a small model that was to make one document of two has written them one after the other.
                    if (level == 1 && p == null && w.size > 0) { on = Part.ABOUT; continue }
                    // Lists of facts, questions and to-dos have no headings of their own.
                    if (level >= 3 && p == null && on in listOf(Part.NEEDS, Part.TROUBLES, Part.GOOD, Part.DECIDED, Part.JOBS, Part.OPEN)) continue
                    if (level >= 3 && on == Part.STEPS) { step(h); continue }
                    if (level >= 3 && (on == Part.SUBJECTS || p == null)) { if (on != Part.SUBJECTS) on = Part.SUBJECTS; w.subjects += Subject(h.capital()); continue }
                    if (p != null) { on = p; continue }
                    // A heading of its own making is a subject.
                    w.subjects += Subject(h.capital()); on = Part.SUBJECTS; continue
                }
                if (NONE.matches(l.replace(BULLET, ""))) continue
                val row = '|' in l && !l.startsWith(">"); val c = if (row) cells(l.replace(BULLET, "")) else emptyList(); if (row && head(c)) continue
                val t = l.replace(BULLET, "").trim(); val listed = BULLET.containsMatchIn(l)
                when (on) {
                    Part.ABOUT -> if (w.title.isEmpty() && w.about.isEmpty() && (l.startsWith("**") || l.length <= 90 && l.last() !in ".!?:")) w.title = bare(l) else w.about += t.split(SENTENCE)
                    Part.TOOLS -> if (row) w.tools += c.map { it.replace("**", "") } else Regex("^\\**([^:|]{2,60}?)\\**(?::\\**| [–—-]) (.+)$").find(t)?.let { m -> w.tools += listOf(m.groupValues[1].replace("**", "").trim(), "", m.groupValues[2].trim()) }
                    Part.NEEDS -> w.needs += if (row) c.filter(String::isNotEmpty).let { x -> (listOf(x.take(2).joinToString(": ")) + x.drop(2)).joinToString(", ") } else t
                    Part.STEPS -> { val s = w.steps.lastOrNull(); when {
                        // What stands before the first step only names what is to come.
                        s == null -> if (listed && !row) Unit
                        row -> if (c.size > 1 && c[0].isNotEmpty() && c[1].isNotEmpty()) w.troubles += c[0] to c[1]
                        t.startsWith(">") || l.startsWith(">") || l.startsWith("!") || Regex("^\\**(?:note|warning|important|watch out)\\**:", RegexOption.IGNORE_CASE).containsMatchIn(t) -> { val m = t.trimStart('>', '!', ' ').replace(Regex("^\\**(?:note|warning|important|watch out)\\**:?\\** *", RegexOption.IGNORE_CASE), "").capital(); s.mind += m; s.does.lastOrNull { !it.startsWith(UNDER) }?.let { s.at[m] = it } }
                        listed && deep >= 2 && s.does.isNotEmpty() && !Regex("^\\d").containsMatchIn(l) -> s.does += UNDER + t
                        else -> s.does += t } }
                    Part.TROUBLES -> if (row) { if (c.size > 1 && c[0].isNotEmpty() && c[1].isNotEmpty()) w.troubles += c[0].replace("**", "") to c[1] } else Regex("^\\**([^:|]{4,120}?)\\**:\\**\\s+(.+)$").find(t)?.let { m -> w.troubles += m.groupValues[1].trim() to m.groupValues[2].trim() }
                    Part.SUBJECTS -> { if (w.subjects.isEmpty()) w.subjects += Subject(""); if (row) w.subjects.last().points += c.filter(String::isNotEmpty).joinToString(": ") else w.subjects.last().points += t.split(SENTENCE) }
                    Part.GOOD, Part.DECIDED, Part.OPEN -> (if (on == Part.GOOD) w.good else if (on == Part.DECIDED) w.decided else w.open) += if (row) c.filter(String::isNotEmpty).joinToString(": ") else t
                    Part.JOBS -> if (row) w.jobs += c + List(maxOf(0, 3 - c.size)) { "" } else Regex("^\\**([^:|]{2,40}?)\\**:\\** (.+)$").find(t).let { m -> w.jobs += if (m == null) listOf("", t, "") else listOf(m.groupValues[1].trim(), m.groupValues[2].trim(), "") }
                    Part.NONE -> Unit
                }
            }
            // "The shelf and its number." warns of nothing.
            for (x in w.steps) x.mind.removeAll { m -> Text.words(m).size < 3 || Text.words(m).size < 8 && BARE.containsMatchIn(m) }
            w.steps.removeAll { it.does.isEmpty() }; w.subjects.removeAll { it.points.isEmpty() || it.title.isEmpty() }
            return w
        }

        private fun same(a: String, b: String): Boolean { val x = Text.content(a); val y = Text.content(b); return a.equals(b, true) || x.size > 1 && y.size > 1 && Text.overlap(x, y) >= .75 }
        /** The parts of a call laid together, without what an earlier one has said already. */
        fun together(all: List<Written>): Written {
            val w = Written(); w.title = all.maxByOrNull { it.steps.size * 8 + it.size }?.title.orEmpty(); all.firstOrNull { it.about.isNotEmpty() }?.let { w.about += it.about }
            for (p in all) {
                for (t in p.tools) { val i = w.tools.indexOfFirst { it[0].equals(t[0], true) || same(it[0], t[0]) }; if (i < 0) w.tools += t else w.tools[i] = w.tools[i].mapIndexed { k, x -> x.ifEmpty { t.getOrElse(k) { "" } } } }
                for (s in p.steps) { val i = w.steps.indexOfFirst { same(it.title, s.title) }; if (i < 0) w.steps += s else { val o = w.steps[i]; o.does += s.does.filter { x -> o.does.none { same(it, x) } }; o.mind += s.mind.filter { x -> o.mind.none { same(it, x) } }; o.at.putAll(s.at) } }
                for (s in p.subjects) { val o = w.subjects.firstOrNull { same(it.title, s.title) }; if (o == null) w.subjects += s else o.points += s.points.filter { x -> o.points.none { same(it, x) } } }
                p.troubles.filterTo(w.troubles) { x -> w.troubles.none { same(it.first, x.first) } }; p.jobs.filterTo(w.jobs) { x -> w.jobs.none { same(it[1], x[1]) } }
                for ((to, from) in listOf(w.needs to p.needs, w.good to p.good, w.decided to p.decided, w.open to p.open)) from.filterTo(to) { x -> to.none { same(it, x) } }
            }
            return w
        }
    }
}
