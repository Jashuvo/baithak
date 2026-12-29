package com.jubayed.baithak.core.speech

import com.jubayed.baithak.core.Text

/**
 * Spells the names and terms the owner knows the way the owner does. A speech model writes a name it never met by
 * ear: "Ragesh", "cooper netties", "git lab". When what it wrote sounds the same as a known word, the known
 * word is put there. It never touches ordinary words that merely look alike.
 */
class Known(terms: Collection<String>) {
    private class Term(val text: String, val letters: String, val sound: String, val rough: String)
    private val terms = terms.map { it.trim() }.filter { t -> t.any(Char::isLetter) && !Text.isBangla(t) && letters(t).length >= 3 && t.split(' ').size <= 4 }.distinctBy { it.lowercase() }.map { Term(it, letters(it), sound(it), rough(it)) }.sortedByDescending { it.letters.length }
    private val exact = this.terms.map { it.text.lowercase() }.toSet()

    fun on(text: String): String {
        if (terms.isEmpty() || text.isBlank()) return text
        val parts = WORD.findAll(text).toList(); val out = StringBuilder(); var at = 0; var i = 0
        while (i < parts.size) {
            var done = false
            for (n in minOf(3, parts.size - i) downTo 1) {
                val run = parts.subList(i, i + n)
                // Only words with nothing but a space between them can be one term.
                if (n > 1 && run.zipWithNext().any { (a, b) -> text.substring(a.range.last + 1, b.range.first) != " " }) continue
                val end = run.last().value.let { if (it.endsWith("'s") || it.endsWith("’s")) it.takeLast(2) else "" }
                val said = text.substring(run[0].range.first, run.last().range.last + 1).removeSuffix(end); val start = run[0].range.first.let { p -> p == 0 || text.substring(0, p).trimEnd().lastOrNull()?.let { it in ".?!।" } == true }
                val t = find(said, n, start) ?: continue
                if (t.text != said) { out.append(text, at, run[0].range.first).append(t.text).append(end); at = run.last().range.last + 1 }
                i += n; done = true; break
            }
            if (!done) i++
        }
        return if (at == 0) text else out.append(text, at, text.length).toString()
    }

    private fun find(said: String, n: Int, start: Boolean): Term? {
        val l = letters(said); if (l.length < 3) return null
        // The same letters: only the capitals or the gap were off.
        terms.firstOrNull { it.letters == l }?.let { t -> return t.takeUnless { n == 1 && said.lowercase() in Text.STOP } }
        if (n == 1 && (said.lowercase() in Text.STOP || said.lowercase() in exact)) return null
        val capital = said[0].isUpperCase() && !(start && n == 1)
        val s = sound(said); val r = rough(said)
        return terms.firstOrNull { t ->
            val same = t.text.count { it == ' ' } + 1 == n; val far = distance(l, t.letters)
            when {
                // A name for a name: written with a capital, heard the same, nearly the same letters.
                capital && same && l[0].let(::first) == first(t.letters[0]) && s == t.sound && far <= maxOf(1, t.letters.length / 3) && t.text.any(Char::isUpperCase) -> true
                // A long term is hardly ever something else, whatever its words were taken for.
                t.letters.length >= 7 && r.length >= 5 && r == t.rough && far <= t.letters.length * 3 / 5 -> true
                else -> false
            }
        }
    }

    companion object {
        private val WORD = Regex("[\\p{L}\\p{M}\\p{N}]+(?:['’.-][\\p{L}\\p{M}\\p{N}]+)*")
        private fun letters(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        private fun first(c: Char) = when (c) { 'c', 'q' -> 'k'; 'z' -> 's'; 'j' -> 'g'; 'i', 'y' -> 'e'; 'w' -> 'v'; else -> c }

        /** How a word sounds: its consonants, with those that are said alike written alike, and a mark where a vowel opens it. */
        internal fun sound(s: String): String {
            var t = letters(s).replace("ph", "f").replace("ck", "k").replace("gh", "g").replace("sch", "sh").replace("tch", "ch").replace("x", "ks").replace("q", "k").replace("wh", "w")
            t = t.replace(Regex("c(?=[eiy])"), "s").replace(Regex("g(?=[eiy])"), "j").replace("ch", "%").replace("c", "k").replace("z", "s").replace("w", "v").replace(Regex("(?<=.)h"), "").replace("dg", "j")
            val out = StringBuilder(); if (t.isNotEmpty() && t[0] in VOWELS) out.append('a')
            for (c in t) if (c !in VOWELS && out.lastOrNull() != c) out.append(c)
            return out.toString()
        }
        /** The same with hard and soft taken together, for long terms cut into plain words: "cooper netties". */
        internal fun rough(s: String): String { val out = StringBuilder(); for (c in sound(s)) { val d = when (c) { 'b' -> 'p'; 'd' -> 't'; 'g' -> 'k'; 'v' -> 'f'; 'j' -> '%'; else -> c }; if (out.lastOrNull() != d) out.append(d) }; return out.toString() }
        private const val VOWELS = "aeiouy"

        internal fun distance(a: String, b: String): Int { var p = IntArray(b.length + 1) { it }; for (i in a.indices) { val c = IntArray(b.length + 1); c[0] = i + 1; for (j in b.indices) c[j + 1] = minOf(p[j] + (if (a[i] == b[j]) 0 else 1), p[j + 1] + 1, c[j] + 1); p = c }; return p[b.length] }
    }
}
