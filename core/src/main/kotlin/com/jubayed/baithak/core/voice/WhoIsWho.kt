package com.jubayed.baithak.core.voice

import com.jubayed.baithak.core.Acts
import com.jubayed.baithak.core.Sentence
import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.Utterance

/**
 * Finds out what the voices are called from the way people talk: "This is Priya", "Tanvir, can you…?" answered by
 * someone, "Thanks, Farhan". A name is given only when it was said plainly once or hinted at twice, and nothing
 * speaks against it; the owner can always put it right.
 */
object WhoIsWho {
    private const val N = "([A-Z][a-z]{1,14}(?: [A-Z][A-Za-z'-]{1,16}){0,2})"
    private const val ONE = "([A-Z][a-z]{1,14})"
    private val MYSELF = listOf(
        Regex("\\b[Mm]y name is $N"), Regex("(?:^|[,.] ?|\\b(?:[Hh]i|[Hh]ello|[Hh]ey|[Mm]orning|[Aa]fternoon|[Ss]o|[Aa]nd|[Yy]eah|[Yy]es)[, ]+(?:everyone[,.]? |all[,.]? |guys[,.]? )?)(?:[Tt]his is|[Tt]his's|[Ii]t's|I'm|I am) $N(?= (?:here|speaking|from|with|again|on|and)\\b|[,.]|$)"),
        Regex("^(?:(?:[Hh]i|[Hh]ello|[Hh]ey|[Yy]eah|[Yy]es)[, ]+)?$ONE here\\b"),
    )
    /** "Our next question comes from the line of Nora Feld with Elm": whoever speaks next. */
    private val NEXT = listOf(Regex("\\b(?:question|line) (?:is |comes |is coming |will come |come )?(?:from|of|to) (?:the line of |Mr\\.? |Ms\\.? |Dr\\.? )?$N"), Regex("\\b(?:over|hand (?:it|you|things) (?:over )?|turn (?:it|the call) (?:over )?|pass (?:it|you) (?:over )?) ?to (?:you,? )?(?:our |my |the )?(?:[a-z]+ ){0,3}?$N"), Regex("\\b(?:[Gg]o ahead|[Oo]ver to you|[Yy]our turn|[Yy]ou want to take (?:that|this|it))[,.]? $ONE[.?!]?$"))
    private val CALLED = listOf(Regex("^(?:(?:[Oo]kay|[Ss]o|[Aa]nd|[Hh]ey|[Gg]reat|[Aa]lso|[Aa]lright|[Ww]ell)[, ]+)*$ONE(?:,| (?=(?:can|could|will|would|please|do|did|are|have|what|where|how) ))"), Regex(", $ONE\\?$"))
    private val THANKS = Regex("\\b(?:[Tt]hanks|[Tt]hank you|[Gg]ot it|[Gg]reat|[Gg]ood point|[Gg]ood question|[Ss]ure|[Yy]es|[Yy]eah|[Hh]i|[Hh]ello|[Mm]orning),? (?:so much,? |very much,? |a lot,? )?$ONE[.,!]")
    private val NO_NAME = ("Everyone Everybody All Guys Team Sir Madam Ma'am God Okay Yes No Yeah Thanks Thank Great Good Sure Right Well So And But Or The This That These Those It He She They We You I What When Where Why How Who Which There Then Now Today Tomorrow Yesterday Tonight " +
        "Actually Also Maybe Just First Second Third Last Next Our My Your Their His Her Its If Because As At In On For From With Please Sorry Hello Hi Hey Morning Afternoon Evening Folks Friends Ladies Gentlemen Operator Moderator Let Not One Two Three Bro Bhai Vai Apu Apa Boss Dear Sounds Perfect Oh Ah Um Hmm Hm Uh Fair Absolutely Definitely Correct Exactly Awesome Nice Cool Fine Again Here Alright Like Welcome Interesting Wow Anyway Basically Obviously Probably " +
        // What people read off a screen when they show how something is done: "Okay, File, Export."
        "File Edit View Insert Format Tools Window Help Home Menu Settings Options Properties Search Page Tab Step Enter Escape Shift Control Alt Delete Click Open Close Press Select Save Start Stop Back Continue Finish Cancel Submit Apply New Create Add Remove Run Type Go Copy Paste Upload Download Export Import Log Login Admin User Username Password Server Excel Word Outlook Teams Chrome Windows Linux Slack Zoom Jira").split(' ').toSet()

    /** Names by voice for [talk], without those in [known] and without anything for the owner. */
    fun guess(talk: List<Utterance>, known: Map<Int, String> = emptyMap()): Map<Int, String> {
        val all = ArrayList<Sentence>(); for ((u, t) in Text.spoken(talk)) all += Sentence(u, t, all.size)
        val votes = HashMap<Pair<Int, String>, Float>(); val shape = HashMap<String, String>()
        // "Then you go to File" and "I look it up in Lighthouse" are no people: what is as often said small, or stands behind "in" or "the", is a thing.
        val text = all.joinToString(" ") { it.text }; val things = HashMap<String, Boolean>()
        fun thing(w: String) = things.getOrPut(w) { val small = Regex("\\b${w.lowercase()}\\b").findAll(text).count(); small > 0 && small >= Regex("\\b$w\\b").findAll(text).count() || Regex("\\b(?:in|into|the|open|via|using|inside|an?|(?:log|sign)(?:ged)? in to) $w\\b").containsMatchIn(text) }
        fun vote(voice: Int?, name: String, weight: Float) {
            if (voice == null || thing(name.substringBefore(' '))) return; val words = name.split(' ').takeWhile { it !in NO_NAME && it.lowercase() !in DAYS }; if (words.isEmpty()) return
            val key = words[0].lowercase(); val whole = words.joinToString(" "); if ((shape[key]?.length ?: 0) < whole.length) shape[key] = whole
            votes.merge(voice to key, weight, Float::plus)
        }
        for ((i, s) in all.withIndex()) {
            if (s.bangla) continue
            fun next() = all.drop(i + 1).take(8).firstOrNull { it.voice != s.voice }
            fun last() = all.subList(maxOf(0, i - 8), i).lastOrNull { it.voice != s.voice }
            // People say who they are when they come in. "So this is Vault", later on, is about something else.
            val new = all.subList(0, i).count { it.voice == s.voice } < 4
            for (r in MYSELF) r.find(s.text)?.let { m -> if (new || m.value.contains(" name is ") || Regex("^ (?:here|speaking)\\b").containsMatchIn(s.text.substring(m.range.last + 1)) || m.value.endsWith(" here")) vote(s.voice, m.groupValues[1], 3f) }
            for (r in NEXT) r.find(s.text)?.let { vote(next()?.voice, it.groupValues[1], 2f) }
            // Called by name: whoever answers. A plain yes makes it surer.
            for (r in CALLED) r.find(s.text)?.let { m -> val a = next(); if (a != null && a.utterance.startMs - s.utterance.endMs < 6_000) vote(a.voice, m.groupValues[1], if (Acts.yes(a)) 1.5f else 1f) }
            THANKS.find(s.text)?.let { m -> val b = last(); if (b != null && s.utterance.startMs - b.utterance.endMs < 6_000) vote(b.voice, m.groupValues[1], 1f) }
        }
        val out = HashMap<Int, String>(); val taken = known.values.mapTo(HashSet()) { it.trim().substringBefore(' ').lowercase() }
        // The owner's own name, when others call it, must not end up on somebody else.
        votes.entries.filter { it.key.first == 0 }.maxByOrNull { it.value }?.takeIf { it.value >= 1.5f }?.let { taken += it.key.second }
        for ((k, v) in votes.entries.sortedByDescending { it.value }) {
            val (voice, name) = k; if (voice == 0 || voice in known || voice in out || name in taken || v < 1.5f) continue
            // Nobody else may be called that nearly as often, nor this voice something else.
            if (votes.any { (o, w) -> o != k && w > v - 1f && (o.second == name || o.first == voice) }) continue
            out[voice] = shape.getValue(name); taken += name
        }
        return out
    }
    private val DAYS = setOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december", "english", "bangla", "india", "bangladesh", "dhaka", "whatsapp", "google")
}
