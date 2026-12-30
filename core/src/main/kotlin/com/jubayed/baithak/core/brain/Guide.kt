package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.Line
import com.jubayed.baithak.core.Step
import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.Text.capital
import com.jubayed.baithak.core.Tool
import com.jubayed.baithak.core.Topic
import com.jubayed.baithak.core.Trouble
import com.jubayed.baithak.core.Typed

/**
 * A stretch of a call in which somebody shows how something is done, a handover or a training, written up as
 * instructions: what is needed before, the tools and where they are, the steps with every name and command, and what to do
 * when something goes wrong. A small model writes such a text far better as plain lines than as JSON, so it is asked for
 * lines, and whatever does not have the shape asked for is passed over.
 */
internal class Guide(private val said: List<String>, private val holds: (String, Double) -> Boolean, private val place: (String) -> List<Int>, private val finish: (String) -> String) {
    val steps = ArrayList<Step>(); val needs = ArrayList<Line>(); val tools = ArrayList<Tool>(); val troubles = ArrayList<Trouble>(); val others = ArrayList<Topic>()

    private val all = said.joinToString("\n").lowercase(); private val tight = all.replace(Regex("[\\s`\"']"), "")
    private val spoken by lazy { said.flatMap { it.split(Regex("\\s+")) } }
    /** What was said, word by word and two words at a time: "engine x" for nginx. */
    private val heard by lazy { val w = spoken.map { x -> x.lowercase().filter(Char::isLetterOrDigit) }.filter { it.isNotEmpty() }; (w + w.zipWithNext { a, b -> a + b }).toSet() }
    private val words = said.flatMap { Text.words(it).flatMap { w -> listOf(w) + w.split('.', '-', '\'') } }.toSet()
    private val things = said.flatMap { Typed.THING.findAll(it).map { m -> m.value.trimEnd('.', ',', ':') } }.distinct()

    /** The question for a stretch: [before] names the steps that the stretches before it have brought. */
    fun ask(): String = STEPS.replace("{before}", if (steps.isEmpty()) "" else "These steps are written down already: ${steps.takeLast(14).joinToString("; ") { it.title }}. Go on after them, and write again only what is new or was done differently. ")

    /** What of the model's words about addresses and commands was really said. One letter wrong is put right; what nobody said goes, and with it the line. */
    private fun true_(l: String): String? {
        val line = APART.replace(l) { m -> if (Typed.COMMAND.matches(m.groupValues[1].substringBefore(' ')) || m.groupValues[1].any { it in "./@:-=|" }) m.value else m.groupValues[1] + " `" + m.groupValues[2] + "`" }; var t = line
        for (m in Regex("`([^`]{2,160})`").findAll(line).toList().asReversed()) { val put = known(m.groupValues[1]) ?: return null; t = t.replaceRange(m.range, "`$put`") }
        for (m in Typed.THING.findAll(line).toList()) { val w = m.value.trimEnd('.', ',', ':'); if ('`' in line && Regex("`[^`]*" + Regex.escape(w) + "[^`]*`").containsMatchIn(line) || w.none { it == '.' || it == '/' || it == '_' }) continue; if (known(w) == null) return null }
        return t
    }
    private fun known(s: String): String? {
        val low = s.lowercase(); if ('|' in s) { val bits = s.split('|').map { it.trim() }; return if (bits.all { b -> b.isNotEmpty() && known(b).let { it != null } }) bits.joinToString(" | ") { known(it)!! } else null }; if (low in all || !s.startsWith('-') && (' ' !in s || low.length > 7) && low.replace(" ", "") in tight) return s
        // Nobody said "sudo", but what follows it was said.
        if (low.startsWith("sudo ") && "sudo" !in words) return known(s.drop(5).trim())
        // A command that nobody named is the model's own.
        val of = s.split(' '); if ((Typed.COMMAND.matches(of[0]) || of.any { SWITCHED.matches(it) }) && of[0].lowercase().trim('.', '/') !in words) return null
        // A command is taken as it was said, where something close to it was: "su -i stock" for "su - stock".
        if (of.size in 2..12 && Typed.COMMAND.matches(of[0])) {
            val near = (0 until spoken.size - 1).filter { spoken[it].equals(of[0], true) }.flatMap { i -> (maxOf(2, of.size - 1)..of.size + 1).mapNotNull { n -> spoken.subList(i, minOf(spoken.size, i + n)).joinToString(" ").trimEnd('.', ',', '?', ';', ':', ')') } }.maxByOrNull { alike(it.lowercase(), low) }
            if (near != null && alike(near.lowercase(), low) >= .78) return near
        }
        // What the command is told to do has to have been said too, or something that sounds like it.
        if (Typed.COMMAND.matches(of[0])) for (w in of.drop(1)) { val l = w.lowercase(); if (l.length > 3 && l.all { it.isLetter() } && l !in words && l !in tight && heard.none { alike(it, l) >= .6 }) return null }
        // A name in the model's own words, with nothing typed in it, is judged with the rest of its line.
        val typed = Typed.THING.findAll(s).toList(); if (typed.isEmpty()) return s
        var t = s; for (m in typed.asReversed()) { val w = m.value; if (w.lowercase() in all && !w.startsWith('-')) continue
            if (w.startsWith('-')) { val same = things.firstOrNull { it.startsWith('-') && it.trimStart('-').equals(w.trimStart('-'), true) }; if (same != null || w.trimStart('-').lowercase().let { it.length > 1 && it in words }) { t = t.replaceRange(m.range, same ?: w); continue } }
            if (w.startsWith('/')) things.firstOrNull { it.startsWith('/') && it.substringAfterLast('/').equals(w.substringAfterLast('/'), true) }?.let { t = t.replaceRange(m.range, it); continue }
            val near = things.maxByOrNull { alike(it.lowercase(), w.lowercase()) }?.takeIf { alike(it.lowercase(), w.lowercase()) >= .8 } ?: if (made(w)) continue else return null; t = t.replaceRange(m.range, near) }
        return t
    }
    /** A name for a file that the model put together from words that were said, "show-date.mp3" for the show, a dash and the date. An address is never made. */
    private fun made(w: String) = !w.startsWith('-') && w.none { it == '/' || it == '@' } && !HOST.matches(w) && w.lowercase().split('-', '_', '.', ':').filter(String::isNotEmpty).let { l -> l.size > 1 && l.all { it in words } }
    /** How alike two words are, by the letters that would have to change. */
    private fun alike(a: String, b: String): Double {
        if (a == b) return 1.0; if (kotlin.math.abs(a.length - b.length) > maxOf(a.length, b.length) / 3) return .0
        var p = IntArray(b.length + 1) { it }; for (i in a.indices) { val c = IntArray(b.length + 1); c[0] = i + 1; for (j in b.indices) c[j + 1] = minOf(p[j + 1] + 1, c[j] + 1, p[j] + if (a[i] == b[j]) 0 else 1); p = c }
        return 1 - p[b.length].toDouble() / maxOf(a.length, b.length)
    }
    internal fun line(s: String, share: Double = .5): Line? { val t = true_(evenly(s.trim()))?.takeIf { it.length > 5 } ?: return null; val bare = t.replace("`", "").replace("**", "")
        // Said in the model's own words, but with what was typed or a figure in it that was: that is found again in fewer of them.
        if (!holds(bare, if ('`' in t && Typed.THING.containsMatchIn(t) || Check.figuresIn(t).any { it.length > 1 }) .2 else share)) return null; return Line(finish(t), place(bare)) }
    /** Without a mark for bold that has no other half, and without one around the whole line. */
    private fun evenly(s: String): String { val n = s.windowed(2).count { it == "**" }; return if (n % 2 == 1 || s.startsWith("**") && s.trimEnd('.').endsWith("**") && n == 2) s.replace("**", "").trim() else s }
    /** The same as text: what of it was really said, or null. */
    internal fun said(s: String): String? { val t = true_(evenly(s))?.takeIf { it.length > 3 } ?: return null; return if (holds(t.replace("`", "").replace("**", ""), if ('`' in t && Typed.THING.containsMatchIn(t) || Check.figuresIn(t).any { it.length > 1 }) .2 else .4)) t else null }
    private fun same(a: String, b: String) = Text.overlap(Text.content(a), Text.content(b)) >= .75
    /** The same step once more, and not a short one whose words stand in a longer one too: "Select the show." */
    private fun again(a: String, b: String): Boolean { val x = Text.content(a).toSet().size; val y = Text.content(b).toSet().size; return same(a, b) && maxOf(x, y) <= minOf(x, y) * 2 }

    fun steps(answer: String) {
        if (NONE.matches(answer.trim())) return
        var title: String? = null; val does = ArrayList<Line>(); val mind = ArrayList<Line>()
        fun end() {
            val t = title; title = null; val d = does.toList(); val m = mind.toList(); does.clear(); mind.clear(); if (t == null || d.isEmpty()) return
            // Lines of which none can be found in the talk are a small model's own idea of what comes next.
            if (d.size < 3 && d.none { it.from.isNotEmpty() }) return
            val i = steps.indexOfFirst { same(it.title, t) }
            if (i < 0) { val had = steps.takeLast(12).flatMap { it.does }; val new = d.filter { x -> had.none { again(it.text, x.text) } }; if (new.size * 2 > d.size) steps += Step(t, d, m) else if (new.isNotEmpty()) steps += Step(t, new, m) }
            else { val o = steps[i]; steps[i] = o.copy(does = o.does + d.filter { x -> o.does.none { again(it.text, x.text) } }.take(6), mind = (o.mind + m.filter { x -> (o.mind + o.does).none { same(it.text, x.text) } }).take(4)) }
        }
        for (raw in answer.lines()) {
            val l = raw.trim(); when {
                l.isEmpty() || l == "```" -> Unit
                l.startsWith("#") -> { end(); title = l.trimStart('#', ' ').replace(Regex("^(?:step )?\\d+[.:)] *", RegexOption.IGNORE_CASE), "").trim(' ', '*', ':', '.').takeIf { it.length in 3..80 }?.capital() }
                WARNS.containsMatchIn(l) -> { val t = l.replace(WARNS, "").trim(); if (t.length > 8 && !NOTHING.containsMatchIn(t)) line(t)?.let { mind += it } }
                BULLET.containsMatchIn(l) -> line(l.replace(BULLET, ""))?.let { if (does.none { d -> d.text == it.text }) does += it }
            }
        }
        end()
    }

    /** The next question, when the steps end well before the showing does: it goes on where they stop. */
    fun goOn(who: String, next: String) = "The transcript goes on after that, from where $who says \"${next.split(' ').take(9).joinToString(" ").trimEnd(',', '.', '?')}\". Write down the steps from there to the end of this part, in the same form."

    fun lists(answer: String) {
        var on = 0
        for (raw in answer.lines()) {
            val l = raw.trim().trim('*', '#', ' '); val up = l.uppercase().trimEnd(':')
            when { up.startsWith("BEFORE YOU START") -> { on = 1; continue }; up.startsWith("TOOLS") && l.length < 24 -> { on = 2; continue }; up.startsWith("PROBLEMS") && l.length < 24 -> { on = 3; continue } }
            if (l.length < 6 || NONE.matches(l) || Regex("[|:] *none\\.?$", RegexOption.IGNORE_CASE).containsMatchIn(l)) continue; if (TOLD.containsMatchIn(l)) continue; val cells = cells(l.replace(BULLET, ""))
            when (on) {
                1 -> line(cells.joinToString(": ").replace(Regex("^(?:(?:accounts?|groups?|access|programs?|need)s?: ?){1,2}(?=\\S)", RegexOption.IGNORE_CASE), "").capital())?.let { x -> if (needs.none { same(it.text, x.text) }) needs += x }
                2 -> if (cells[0].length in 2..60 && !(cells[0].startsWith("name") && cells.size == 3 && cells[2].startsWith("what"))) tool(cells)
                3 -> if (cells.size >= 2 && cells[0].length > 5 && cells[1].length > 5 && !cells[0].startsWith("what you see", true)) { val a = line(cells[0]); val b = line(cells[1]); if (a != null && b != null && !SORRY.containsMatchIn(b.text) && troubles.none { same(it.sees, a.text) }) troubles += Trouble(a.text.trimEnd('.'), b.text, a.from.ifEmpty { b.from }) }
            }
        }
    }
    /** The cells of a row, however the model drew it: with | between them as it was asked to, or as "name: address - what for". */
    private fun cells(l: String): List<String> = (if ('|' in l) l.split("|") else Regex("^(.{2,60}?)(?:: | [-–—] )(.+)$").find(l)?.let { listOf(it.groupValues[1]) + it.groupValues[2].split(Regex(" [-–—] "), 2) } ?: listOf(l)).map { it.trim().trim('"').trim() }.let { c -> c.ifEmpty { listOf("") } }
    internal fun tool(c: List<String>, asked: Boolean = false) {
        fun none(s: String) = s.trim().trim('-', '.').let { if (it.length < 2 || NOTHING.containsMatchIn(it) || it.equals("none", true)) "" else it }
        val name = true_(none(c[0]))?.replace("`", "")?.replace("**", "") ?: return; if (name.isEmpty() || name.startsWith('/') || Regex("^(?:sudo|systemctl|df|cat|tail|ls|cd|ssh|vi|grep|ps)\\b").containsMatchIn(name) || Text.words(name).none { it in all }) return
        // Of two cells the second is a place only when it sounds like one: "Excel sheet on SharePoint", but not "asset list".
        val rest = c.drop(1).filter(String::isNotBlank); val at = if (asked) (if (c.getOrElse(1) { "" }.isBlank() || DOING.containsMatchIn(c[1])) -1 else 0) else rest.indexOfFirst { !FOR.containsMatchIn(it) && (it.contains('`') || PLACE.containsMatchIn(it)) }
        var where = if (at < 0) "" else none(rest[at]).let { true_(it) ?: "" }; val use = none((if (asked) c.getOrElse(2) { "" } else rest.filterIndexed { i, _ -> i != at }.lastOrNull().orEmpty()).replace(FOR, "").replaceFirstChar(Char::lowercase)).takeIf { holds(it, .5) } ?: ""; if (where.count { it == '`' } == 2) where = where.replace("`", ""); if (where.equals(name, true)) where = ""
        // "Password" and "go ahead" are no tools. What has no address has a name of its own, or comes up again and again.
        if (where.isEmpty() && (GENERIC.matches(name) || name.none { it.isUpperCase() || it.isDigit() || it == '.' } && Regex("\\b" + Regex.escape(name.lowercase()) + "\\b").findAll(all).count() < 3)) return
        // Named again, for another use: one line for both.
        val i = tools.indexOfFirst { it.name.equals(name, true) || same(it.name, name) }
        if (i < 0) { if (where.isNotEmpty() || use.isNotEmpty()) tools += Tool(if ('.' in name || ' ' !in name) name else name.capital(), where, use.capital(), place(name)) }
        else { val o = tools[i]; tools[i] = o.copy(where = o.where.ifEmpty { where }, use = if (use.isEmpty() || same(o.use, use) || o.use.length > 90) o.use else if (o.use.isEmpty()) use.capital() else o.use.trimEnd('.') + "; " + use) }
    }

    /** The tools, and after them every address that the steps go to and that no line names yet. */
    fun places(): List<Tool> {
        val had = tools.joinToString(" ") { it.name + " " + it.where }.lowercase()
        return (tools.sortedBy { it.where.isEmpty() }.take(16).let { l -> tools.filter { it in l } }.map { called(it, true) } + steps.flatMap { s -> (s.does + s.mind).flatMap { l -> HOST.findAll(l.text).map { m -> Tool(m.value, "", s.title, l.from) } } }.distinctBy { it.name.lowercase() }.filter { it.name.lowercase() !in had }.map { called(it, false) })
    }
    /** "build.shop.net, the build server" goes by what it is, with its address beside it; and where nobody said what it is, by the first word of its address. */
    private fun called(t: Tool, told: Boolean): Tool {
        if (!HOST.matches(t.name)) return if (t.where.isEmpty() || Typed.THING.containsMatchIn(t.where.substringBefore(' '))) t else t.copy(where = t.where.capital())
        if (t.where.isNotEmpty()) return if (t.where.length < 40 && !HOST.containsMatchIn(t.where) && !WHAT_FOR.containsMatchIn(t.where)) t.copy(name = t.where.removePrefix("the ").removePrefix("a ").capital(), where = t.name) else called(t.copy(where = "", use = t.use.ifEmpty { t.where.capital() }), told)
        val is_ = t.use.takeIf { told && it.length in 3..24 && ' ' in it && !WHAT_FOR.containsMatchIn(it) && !Regex("ing\\b").containsMatchIn(it.substringBefore(' ')) }
        return t.copy(name = is_ ?: t.name.substringAfter("://").removePrefix("www.").substringBefore('.').capital(), where = t.name, use = if (is_ == null) t.use else "")
    }

    /** What else was said in a stretch of showing: how much of it there is to do, dates, who does what. */
    fun others(answer: String) {
        var title: String? = null; val l = ArrayList<Line>(); val told = steps.flatMap { it.does + it.mind } + needs
        fun end() { val t = title; title = null; val p = l.filter { x -> told.none { same(it.text, x.text) } && others.none { o -> o.points.any { same(it.text, x.text) } } }; l.clear(); if (t == null || p.isEmpty()) return; val i = others.indexOfFirst { same(it.title, t) }; if (i < 0) others += Topic(t, "", p) else others[i] = others[i].copy(points = (others[i].points + p).take(6)) }
        for (raw in answer.lines()) { val x = raw.trim(); if (x.startsWith("#")) { end(); title = x.trimStart('#', ' ').trim(' ', '*', ':', '.').takeIf { it.length in 3..60 }?.capital() } else if (x.length > 8 && !NONE.matches(x)) line(x.replace(BULLET, ""))?.let { l += it } }
        end()
    }

    companion object {
        /** Words that somebody uses who shows how something is done on a screen, or with their hands. */
        private val SHOWS = Regex("\\b(?:click|press|tap|paste|copy|type (?:in|the)|select|scroll|go to|go into|goes to|open (?:the|up|it|your|a)|log ?in|sign in|run (?:the|it|this|a)|enter (?:the|your|a)|fill in|right[- ]click|drop-?down|menu|button|checkbox|tab|field|folder|command|terminal|script|install|ssh|sudo|url|password|you (?:go|open|click|select|type|put|can see|will see|should see|just|need to|have to|want to)|then you|so you|once you|make sure|step)\\b", RegexOption.IGNORE_CASE)
        fun shown(lines: List<String>): Boolean { val words = lines.sumOf { Text.words(it).size }; return words > 150 && score(lines) >= 1.5 }
        fun score(lines: List<String>): Double = 100.0 * lines.sumOf { SHOWS.findAll(it).count() } / maxOf(1, lines.sumOf { Text.words(it).size })

        private val HOST = Regex("(?<![\\w@./-])(?:https?://)?[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|net|org|io|dev|app|ai|gov|edu|us|uk|bd|in|co|cloud|local|internal|lan)(?![\\w-])(?:/[\\w./-]*\\w)?", RegexOption.IGNORE_CASE)
        private val APART = Regex("`([^`]*[A-Za-z]) ((?:https?://)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:/[^` ]*)?)`")
        private val SWITCHED = Regex("--?[a-zA-Z].*")
        private val WHAT_FOR = Regex("^(?:where|what|how|which|who|when|used|for|to)\\b", RegexOption.IGNORE_CASE)
        private val PLACE = Regex("[./@]|\\b(?:on|in|at|under|from|inside|folder|site|page|tab|channel)\\b", RegexOption.IGNORE_CASE)
        private val FOR = Regex("^(?:it is |this is )?(?:used |needed )?(?:for |to )(?=\\w)|^used by ", RegexOption.IGNORE_CASE)
        /** Not a thing to do, but only that it is bad. */
        private val SORRY = Regex("^(?:this|it|that) (?:was|is|has been) (?:a|an) (?:\\w+ )?(?:problem|issue|error|mistake)\\b", RegexOption.IGNORE_CASE)
        /** What somebody does there, and no place. */
        private val DOING = Regex("^(?:select|choose|click|pick|press|scroll|enter|type|use this|do not|don't|word it|put|save|contains?|used|for )\\b", RegexOption.IGNORE_CASE)
        private val GENERIC = Regex("(?:the )?(?:password|user ?name|user|id|ip(?: address)?|name|server|servers|database|account|description|completion.*|installation|url|link|email)", RegexOption.IGNORE_CASE)
        /** The words of the question, copied. */
        private val TOLD = Regex("one per line|like this:|^\\W*accounts, groups, access|first what it is and|ask at the desk|where to find it|what you see|every line once", RegexOption.IGNORE_CASE)
        private val NONE = Regex("(?:-|\\*)? ?none\\.?", RegexOption.IGNORE_CASE)
        private val NOTHING = Regex("^(?:not (?:said|specified|mentioned|given|applicable|stated)|n/?a|unknown|nothing)\\b", RegexOption.IGNORE_CASE)
        private val BULLET = Regex("^(?:\\d{1,2}[.)]|[-*•◦!])\\s+")
        private val WARNS = Regex("^(?:[-*]\\s*)?!\\s*(?:\\**(?:what to )?watch out(?: for)?(?: in this step)?\\**:?\\s*|\\**(?:note|warning|important)\\**:\\s*)?|^\\**(?:what to )?watch out(?: for)?(?: in this step)?\\**:\\s*", RegexOption.IGNORE_CASE)

        private const val STEPS = "Write down the work that is shown in this part as instructions, so that someone who missed the call can do it from the note alone. {before}In the order the work is done, for each step:\n## short name of the step, beginning with a verb\n1. One action per line, beginning with a verb, with the names of the pages, menus, fields, values, commands and addresses that were said.\n2. What has to appear when it worked.\n! A line that begins with an exclamation mark for a warning, an exception or what to do when the step fails. Only where one was said.\nGo through the whole part, to its last line. Take only what people have to do for this work. What is talked about besides, like plans, dates and people, does not belong here. If nobody is shown how to do anything, write only: none"
        const val LISTS = "Now three lists from this part. Every line once, and nothing that was not said.\nBEFORE YOU START\nWhat somebody needs before they can do this work: accounts, groups, access, programs. One per line, first what it is and then how to get it, like this:\nA key to the storeroom | ask at the desk, it takes a day\nTOOLS\nThe sites, programs, sheets, folders and chats that were named, in the order they came up. No commands, no files on a server, no buttons. One per line:\nname | address or where to find it, or - | what it is used for\nPROBLEMS\nWhat can go wrong, as somebody told it. One per line:\nwhat you see | what to do then"
        const val OTHERS = "What else was said that someone who missed the call has to know and that is not in the instructions or lists above: how much work it is, dates, plans, agreements, who does what, what is still open? For each subject:\n## two to five words that name it\n- one plain sentence, with its figures, days and names\nTwo to five subjects, one to three lines each. If there is nothing else, write only: none"
        const val TYPES = "- Copy addresses, paths, commands and the names of buttons and fields letter by letter from the transcript. Put addresses, paths and commands between ` signs."
    }
}
