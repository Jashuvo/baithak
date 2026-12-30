package com.jubayed.baithak.core

import java.text.Normalizer

/** Words, sentences and the small cleaning that every other part shares. English and Bangla, alone or mixed. */
object Text {
    fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

    fun asciiDigits(s: String): String = buildString(s.length) { for (c in s) append(if (c in '০'..'৯') '0' + (c - '০') else c) }

    fun isBangla(s: String): Boolean = s.count { it in '\u0980'..'\u09FF' } * 2 > s.count { it.isLetter() || it in '\u0980'..'\u09FF' }

    private val WORD = Regex("[\\p{L}\\p{M}\\p{N}]+(?:['’.-][\\p{L}\\p{M}\\p{N}]+)*")

    fun words(s: String): List<String> = WORD.findAll(nfc(s).lowercase().replace('’', '\'')).map { it.value }.toList()

    private val END = Regex("(?<=[.!?।])\\s+(?=[\\p{Lu}\\p{Lo}\"“\\d])|(?<=\\p{Ll}{3}[.!?])\\s+(?=\\p{Ll})")
    private val ABBREVIATION = Regex("\\b(mr|mrs|ms|dr|md|vs|etc|e\\.g|i\\.e|no|st|inc|ltd)\\.$", RegexOption.IGNORE_CASE)

    fun sentences(s: String): List<String> {
        val out = ArrayList<String>()
        for (part in s.trim().split(END)) {
            val p = part.trim().capital()
            if (p.isEmpty()) continue
            if (out.isNotEmpty() && ABBREVIATION.containsMatchIn(out.last())) out[out.lastIndex] = out.last() + " " + p else out += p
        }
        return out
    }

    private val FILLER = Regex("(?<![\\p{L}\\p{M}'])(um+|uh+|eh+|erm+|hmm+|mm+|uh-huh|mhm|er|ah+)(?![\\p{L}\\p{M}'])[,.]?\\s*", RegexOption.IGNORE_CASE)
    private val YOU_KNOW = Regex(",\\s*(?:you know|i mean|like)\\s*,(?=\\s)|(?<=^|[.?!]\\s)(?:you know|i mean),|,\\s*you know(?=[.?!])", RegexOption.IGNORE_CASE)
    /** "In, in terms of a, significantly lower": commas where the speaker only took a breath, after words that no comma follows in writing. */
    private val BREATH = Regex("\\b(a|an|the|to|of|in|on|at|by|for|from|with|into|about|our|your|their|my|its|his|her|very|which|than|as|or|and|have|has|had|more|some|any|each|every),\\s+(?=[\\p{Ll}\\d$]{2,})(?!\\1\\b)(?!(?:and|or|but|so|then|which|who|because|if|when|we|you|they|he|she|it|that|this|there|right|okay|please|sir|bro)\\b)")
    private val DOLLAR = Regex("(?<=[\\p{L},])\\$(?=\\d)")
    /** "Could you provide could you provide us": two to four words begun again. */
    private val AGAIN = Regex("\\b((?:[\\p{L}\\p{M}\\d']+ ){1,3}[\\p{L}\\p{M}\\d']+)(?:,? \\1)+(?![\\p{L}\\p{M}\\d'])", RegexOption.IGNORE_CASE)
    /** "We, we're" and "the situ the situation": a word begun, and then said. */
    private val BEGUN = Regex("\\b([\\p{L}]{1,5})[ ,]+(?=\\1'[\\p{L}]+)|\\b([\\p{L}]+) ([\\p{L}]{2,}) (?=\\2 \\3[\\p{L}]+)", RegexOption.IGNORE_CASE)

    /** What reads better without changing a word: breath commas out, a space before the dollar sign. */
    fun commas(s: String): String = s.replace(DOLLAR, " \\$").replace(BREATH, "$1 ")

    /** "To start using, urban, residues, converting": a comma at every breath. Bits of one or two words lose theirs, unless the bits are a list with its "and", or a word that stands between commas anyway. */
    private fun halting(s: String): String {
        if (s.count { it == ',' } < 2) return s
        return sentencesOf(s).joinToString("") { one ->
            val bits = one.split(", "); if (bits.size < 3 || bits.count { it.isNotEmpty() && it[0].isLowerCase() && it.count { c -> c == ' ' } < 2 } == 0) return@joinToString one
            buildString {
                append(bits[0])
                for (i in 1 until bits.size) {
                    val b = bits[i]; val short = b.count { it == ' ' } < 2; val list = bits.drop(i).take(3).any { LISTED.containsMatchIn(it) }
                    val broken = short && b.firstOrNull()?.isLowerCase() == true && !list && !STANDS.containsMatchIn(b) && !STANDS.containsMatchIn(bits[i - 1].substringAfterLast(". "))
                    val after = i > 1 && bits[i - 1].count { it == ' ' } < 2 && bits[i - 1].firstOrNull()?.isLowerCase() == true && b.firstOrNull()?.isLowerCase() == true && !list && !STANDS.containsMatchIn(bits[i - 1]) && !STANDS.containsMatchIn(b)
                    append(if (broken || after) " " else ", ").append(b)
                }
            }
        }
    }
    private fun sentencesOf(s: String): List<String> = s.split(Regex("(?<=[.?!।] )"))
    private val LISTED = Regex("^(?:and|or|but|then|so)\\b| (?:and|or) ", RegexOption.IGNORE_CASE)
    private val STANDS = Regex("^(?:and|or|but|so|then|well|right|okay|ok|yes|yeah|yep|no|oh|sorry|please|thanks|thank|sir|bro|bhai|madam|too|though|however|maybe|perhaps|actually|basically|again|also|first|second|third|finally|now|today|tomorrow|yesterday|because|if|when|which|who|while|i|we|you|they|he|she|it|that|this|there|let|let's|it's|that's|i'm|we're|you're|they're|for example|of course|you know|i mean|is|are|was|were|do|does|did|can|could|will|would|isn't|aren't|don't|doesn't)\\b", RegexOption.IGNORE_CASE)
    private val STUTTER = Regex("\\b([\\p{L}\\p{M}']{1,12})(?:[ ,]+\\1\\b)+", RegexOption.IGNORE_CASE)
    private val KEEP_DOUBLE = setOf("had", "that", "very", "really", "no", "bye", "ha", "হ্যাঁ", "না", "আচ্ছা", "ভালো", "আস্তে", "মাঝে", "সাথে", "বড়", "ছোট")

    /** Hesitations and stutters taken out; the words themselves are never changed. */
    fun clean(s: String): String {
        var t = commas(nfc(s).replace(FILLER, "")).replace(YOU_KNOW, "")
        repeat(2) { t = STUTTER.replace(t) { m -> if (m.groupValues[1].lowercase() in KEEP_DOUBLE) m.value else m.groupValues[1] }; t = t.replace(AGAIN, "$1").replace(BEGUN, "") }
        t = halting(commas(t))
        t = t.replace(Regex("\\s+([,.?!।])"), "$1").replace(Regex("^[,.;\\s]+"), "").replace(Regex("\\s{2,}"), " ").trim()
        return t.capital()
    }

    private val DONE = Regex("[.?!।…][\"”')]*$"); private val OPEN = Regex("(?:^|\\s)[A-Z]\\.$")
    /** A new thought in the middle of a long breath: ", and we…", ", so that…". */
    private val FRESH = Regex(",? (?=(?:so|and|but|and then|so then|because) (?:i|we|you|they|he|she|it|that|this|there|the|our|if|when|what|in|on|for|i'm|i'll|i've|we're|we'll|we've|you're|they're|it's|that's|there's|let's)\\b)", RegexOption.IGNORE_CASE)

    /**
     * The talk as sentences, each with the stretch it begins in. The sound is cut where someone takes a breath, not at the
     * full stop, so a sentence that goes on in the next stretch is put together again, also across an "mm-hmm" from the
     * other side; and one that runs on and on is parted where a new thought begins.
     */
    fun spoken(talk: List<Utterance>): List<Pair<Utterance, String>> {
        val text = talk.map { clean(it.text) }
        // A model that writes no full stops says nothing about where a sentence ends.
        val stops = text.count(DONE::containsMatchIn) * 5 > text.size * 2; val out = ArrayList<Pair<Utterance, String>>(); val gone = BooleanArray(talk.size)
        // Where sentences begin with capitals, one that does not has lost its beginning to somebody else.
        val capitals = text.isNotEmpty() && talk.count { u -> nfc(u.text).trim().firstOrNull()?.isUpperCase() == true } * 5 > talk.size * 3
        fun open(t: String) = !DONE.containsMatchIn(t) || OPEN.containsMatchIn(t)
        for (i in talk.indices) {
            if (gone[i] || text[i].isEmpty()) continue
            val parts = arrayListOf(i); var all = text[i]; var last = i
            while (stops && all.length < 700) {
                var j = last + 1; while (j < talk.size && j - last < 3 && talk[j].voice != talk[i].voice && words(text[j]).size <= 2) j++
                if (j >= talk.size || gone[j] || talk[j].voice != talk[i].voice || talk[j].startMs - talk[last].endMs > 3_000) break
                val raw = nfc(talk[j].text).replace(FILLER, "").trim(); val on = raw.isNotEmpty() && raw[0].isLowerCase(); if (text[j].isEmpty()) { last = j; gone[j] = true; continue }
                if (!(open(all) && (on || j == last + 1)) && !(on && all.endsWith('.'))) break
                // A capital after a breath is the model's guess at a new sentence; a name keeps it.
                fun soft(t: String): String { val w = t.substringBefore(' ').trimEnd(',', '.', '?'); return if (w.length > 1 && !w.startsWith("I'") && w.drop(1).all { it.isLowerCase() || it == '\'' } && (w.lowercase() in STOP || Regex("(?<![\\p{L}])${Regex.escape(w.lowercase())}(?![\\p{L}])").let { r -> text.any(r::containsMatchIn) })) t.replaceFirstChar { it.lowercase() } else t }
                all = (if (open(all)) all else all.dropLast(1)) + " " + (if (on) text[j].replaceFirstChar { it.lowercase() } else soft(text[j])); parts += j; last = j; gone[j] = true
            }
            val whole = if (parts.size > 1) clean(all) else all; val said = parts.flatMap { p -> words(text[p]).map { it to p } }; var at = 0
            val loose = capitals && nfc(talk[i].text).replace(FILLER, "").trim().firstOrNull()?.isLowerCase() == true
            for ((n, x) in sentences(whole).flatMap(::parted).withIndex()) {
                val s = if (n == 0 && loose) x.replaceFirstChar { it.lowercase() } else x
                val w = words(s); var first = -1
                for (x in w) { var k = at; while (k < said.size && k < at + 14 && said[k].first != x) k++; if (k < said.size && k < at + 14) { if (first < 0) first = said[k].second; at = k + 1 } }
                out += talk[if (first < 0) parts[0] else first] to s
            }
        }
        return out
    }

    private fun parted(s: String): List<String> {
        if (s.count { it == ' ' } < 30) return listOf(s)
        val cut = FRESH.findAll(s).filter { m -> s.substring(0, m.range.first).count { it == ' ' } >= 7 && s.substring(m.range.last + 1).count { it == ' ' } >= 7 }.minByOrNull { kotlin.math.abs(it.range.first - s.length / 2) } ?: return listOf(s)
        return parted(s.substring(0, cut.range.first).trimEnd(',', ' ') + ".") + parted(s.substring(cut.range.last + 1).capital())
    }

    fun String.capital(): String = if (isNotEmpty() && this[0].isLowerCase()) this[0].uppercase() + substring(1) else this

    /** Words that carry no topic of their own. */
    val STOP: Set<String> = """
        a an the and or but if so then than that this these those there here it its it's i i'm i'll i've i'd me my mine we we're we'll we've us our ours you you're you'll you've your yours he she they
        they're they'll them their his her him is are was were be been being am do does did done doing have has had having will would shall should can could may might must not no nor yes yeah yep ok okay
        right sure well just also only very really actually basically maybe perhaps probably about above after again all any because before between both by down during each few for from further how in into
        more most of off on once other out over own same some such to too under until up what what's when where which while who whom why with without let let's lets go going get got gotta gonna wanna want
        need needs make made take took come came see say said says tell told think know mean like thing things stuff something anything everything nothing someone one two lot bit kind sort way good great
        fine nice cool perfect thanks thank please sorry hello hi hey bye today now still already yet even much many next last first second new back look looking try put give gave use used work working
        works time side end part point call hear me's don't doesn't didn't can't won't isn't aren't wasn't that's there's he's she's who's bro bhai vai sir madam ahead sounds sense remember guess hope feel
        everybody anybody else ever never ago able instead talk talking happen happened keep start started show ask asked send sent check
        monday tuesday wednesday thursday friday saturday sunday tomorrow yesterday tonight morning afternoon evening night week weekend month year january february march april june july august september october november december
        আমি আমার আমাকে আমরা আমাদের আপনি আপনার আপনাকে আপনারা তুমি তোমার তোমাকে সে তার তারা তাদের তাকে এটা এটাই ওটা সেটা এই ওই সেই এখন তখন এখনো এখনও যে যা যদি তাহলে তালে কিন্তু আর এবং বা ও না নেই নাই হ্যাঁ জি জ্বি
        আচ্ছা ঠিক আছে আছেন আছি ছিল ছিলো হয় হয়েছে হবে হচ্ছে হতো করা করে করছি করেছি করবো করব করবেন করেন করতে করি কি কী কে কবে কেন কেমন কোথায় কত কিভাবে কীভাবে ভাই ভাইয়া আপা স্যার একটা একটু একটি
        কিছু অনেক খুব বেশি কম ভালো ধন্যবাদ হ্যালো সাথে জন্য থেকে পর্যন্ত মধ্যে পরে আগে দিয়ে নিয়ে গিয়ে এসে বলে বললাম বলি বলেন দেখি দেখেন দেখে শেষ শুরু কাজ কাজটা কথা মানে আসলে তো ই টা টি গুলো সব
        আজ আজকে আজকেই কাল আগামীকাল পরশু আগামী গত রাতে সকালে সকাল বিকাল দুপুর সন্ধ্যা সোমবার মঙ্গলবার বুধবার বৃহস্পতিবার শুক্রবার শনিবার রবিবার আল্লাহ হাফেজ আলহামদুলিল্লাহ ইনশাআল্লাহ সালাম
    """.trim().split(Regex("\\s+")).map(::nfc).toSet()

    private val BN_ENDINGS = listOf("গুলোর", "গুলোকে", "গুলো", "গুলি", "দেরকে", "দের", "টাকে", "টার", "টা", "টি", "কে", "রা", "তে", "এর", "ের", "য়ের", "র", "ে").map(::nfc)

    /** A word cut to what tells it apart, so "servers" meets "server" and "সার্ভারের" meets "সার্ভার". */
    fun stem(word: String): String {
        val w = word.removeSuffix("'s").removeSuffix("'")
        if (w.any { it in '\u0980'..'\u09FF' }) {
            for (e in BN_ENDINGS) if (w.length - e.length >= 3 && w.endsWith(e)) return w.dropLast(e.length)
            return w
        }
        return when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 5 && w.endsWith("ing") -> w.dropLast(3).let { if (it.length > 3 && it[it.length - 1] == it[it.length - 2] && it.last() !in "ls") it.dropLast(1) else it }.removeSuffix("e")
            w.length > 4 && w.endsWith("ed") -> w.dropLast(2).removeSuffix("e")
            w.length > 4 && w.endsWith("es") && w[w.length - 3] in "sxzh" -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1).removeSuffix("e")
            w.length > 4 && w.endsWith("e") -> w.dropLast(1)
            else -> w
        }
    }

    /** The words of [s] that say what it is about, stemmed. */
    fun content(s: String): List<String> = words(s).filter { it !in STOP && (it.length > 1 || it[0].isDigit()) && !it.all(Char::isDigit) }.map(::stem).filter { it.isNotEmpty() }

    /** How much two sets of words share, 0 to 1, by the smaller one. */
    fun overlap(a: Collection<String>, b: Collection<String>): Double {
        val x = a.toSet(); val y = b.toSet()
        return if (x.isEmpty() || y.isEmpty()) 0.0 else x.count { it in y }.toDouble() / minOf(x.size, y.size)
    }
}
