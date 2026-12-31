package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.Utterance
import com.jubayed.baithak.core.speech.Known

/**
 * What the speech model misheard, put right by the notes model. The one hears sounds; the other has read about nearly
 * everything people work with, and sees the whole talk: that "km installed" is KVM installed, and "Gloria manager" the
 * same Cloudera Manager that was right three minutes before. It is asked before the notes are written, so that these are
 * written from the better words. It guesses, too: so a change is only made where both sound alike ([like]), the figures
 * in it stay the same, and the words really stand there.
 */
object Mend {
    class Fix(val wrong: String, val right: String) {
        internal val at = Regex("(?<![\\p{L}\\p{N}])" + wrong.trim().split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) } + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        override fun toString() = "$wrong = $right"
    }

    /** What to change in [said], asked part by part. [step] hears how far it is, and stops it by returning false; then nothing is changed. */
    fun find(brain: Brain, said: List<Utterance>, step: (Float) -> Boolean = { true }): List<Fix> {
        val lines = said.map { Text.clean(it.text) }.filter { it.length > 3 }; val parts = ArrayList<StringBuilder>()
        // Shorter parts than for the notes: it finds about as many in each, however long it is.
        for (l in lines) { if (parts.isEmpty() || parts.last().length > PART) parts += StringBuilder(); parts.last().appendLine(l) }
        val out = ArrayList<Fix>(); var over = false
        for ((i, p) in parts.withIndex()) {
            if (p.length < 200) continue
            val a = brain.answer(SYSTEM, "Transcript:\n$p\n$ASK", null, MOST) { t -> step((i + (t.length / 700f).coerceAtMost(1f)) / parts.size).also { if (!it) over = true } }; if (over) return emptyList()
            for (f in read(a) { r -> Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(r) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).findAll(p).count() }) if (out.none { it.wrong.equals(f.wrong, true) } && f.at.containsMatchIn(p)) out += f
        }
        // What one part takes for wrong and another puts right stays as it is.
        return out.filter { f -> out.none { it !== f && it.right.equals(f.wrong, true) } }
    }

    /** The changes in an answer that hold. [often] counts how often something stands in the talk. */
    internal fun read(a: String, often: (String) -> Int = { 0 }): List<Fix> = a.lines().mapNotNull { l ->
        val c = l.split(" = ", " → ").map { it.trim().trimStart('-', '*').trim(' ', '"', '“', '”', '`') }; if (c.size != 2) null else Fix(c[0], c[1]).takeIf { like(c[0], c[1], often) }
    }

    /** [text] with every change made in it. */
    fun put(text: String, fixes: List<Fix>): String { var t = text; for (f in fixes.sortedByDescending { it.wrong.length }) if (!t.contains(f.right, true) || f.right.length < f.wrong.length) t = f.at.replace(t) { m -> if (m.range.first == 0 && f.right[0].isLowerCase() && m.value[0].isUpperCase()) f.right.replaceFirstChar(Char::uppercase) else f.right }; return t }

    /** Whether one can have been taken for the other: by how they sound, and a little by how they are written. What both have at their ends says nothing. What is right elsewhere in the same talk needs to sound less alike, and one word that is there more often is not taken for wrong. */
    internal fun like(wrong: String, right: String, often: (String) -> Int = { 0 }): Boolean {
        if (wrong.equals(right, true) || wrong.isBlank() || right.isBlank() || '/' in right || Text.isBangla(wrong + right)) return false
        val x = ArrayList(wrong.split(' ', '-').filter(String::isNotEmpty)); val y = ArrayList(right.split(' ', '-').filter(String::isNotEmpty)); if (x.size > 4 || y.size > 4 || wrong.filter(Char::isDigit) != right.filter(Char::isDigit)) return false
        fun one(w: String) = w.lowercase().removeSuffix("'s").removeSuffix("s").trim('.', ',', '?', '!')
        while (x.isNotEmpty() && y.isNotEmpty() && one(x[0]) == one(y[0])) { x.removeAt(0); y.removeAt(0) }
        while (x.isNotEmpty() && y.isNotEmpty() && one(x.last()) == one(y.last())) { x.removeAt(x.lastIndex); y.removeAt(y.lastIndex) }
        val a = letters(x.joinToString("")); val b = letters(y.joinToString("")); if (a.length < 2 || b.length < 3) return false
        val from = x.joinToString(" "); val to = y.joinToString(" "); val there = often(to) > 0
        // Only a gap or a capital: worth it for a name, "hive meta store", and not for "can not".
        if (a == b) return right.any { it.isUpperCase() || it.isDigit() } && wrong.none(Char::isUpperCase) && (y.size < x.size || y.size == x.size && from.none(Char::isUpperCase)) || there && y.size < x.size
        if (a.startsWith(b) || b.startsWith(a) && b.length - a.length < 2) { if (!there) return false }
        // Days, months and numbers sound alike, and a wrong one is worse than any misspelt tool.
        if ((x + y).any { it.lowercase().trim('.', ',') in COUNTED }) return false
        val single = x.size == 1 && y.size == 1
        // One name for another, or one plain word for another: too often it is the model that errs.
        if (single && !there && (from[0].isUpperCase() && to[0].isUpperCase() || to.none(Char::isUpperCase) && often(from) > 2)) return false
        if (single && there && often(from) > often(to)) return false
        return .7 * near(Known.rough(a), Known.rough(b)) + .3 * near(a, b) >= if (there && !single) KNOWN else ENOUGH
    }
    private fun letters(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun near(a: String, b: String): Double { val m = maxOf(a.length, b.length); return if (m == 0) 0.0 else 1 - Known.distance(a, b).toDouble() / m }

    private const val ENOUGH = .6; private const val KNOWN = .5
    private val COUNTED = ("monday tuesday wednesday thursday friday saturday sunday january february march april may june july august september october november december " +
        "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred thousand million half quarter " +
        "first second third fourth fifth sixth seventh eighth ninth tenth today tomorrow yesterday yes no not").split(' ').toSet()
    private const val PART = 11_000; private const val MOST = 300
    private const val SYSTEM = "You repair transcripts made by a speech recognizer. You know what people say in companies, in software and in IT operations."
    private const val ASK = "\n\nThe recognizer sometimes wrote the wrong words for a name, a product, a tool, a command or a term that sound alike. Find such places above. Use the rest of the talk to tell what was really said.\n" +
        "Write one line for each, at most 15, and nothing else:\n<the one to four wrong words, exactly as they stand there> = <the right words>\nNever a whole sentence. Nothing about grammar, style or repeated words. Leave out what you are not sure about. If there is nothing, write: none"
}
