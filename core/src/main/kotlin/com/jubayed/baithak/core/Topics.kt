package com.jubayed.baithak.core

import com.jubayed.baithak.core.Text.capital
import kotlin.math.ln
import kotlin.math.sqrt

/** What the call was about, and where it turned from one thing to the next. */
class Topics(private val sentences: List<Sentence>, private val names: Set<String>) {
    /** A phrase the call keeps coming back to. */
    class Phrase(val text: String, val stems: List<String>, val score: Double, val first: Int)

    private val df = HashMap<String, Int>()
    private val tf = HashMap<String, Int>()

    init {
        for (s in sentences) { val c = s.content; c.forEach { tf.merge(it, 1, Int::plus) }; c.toSet().forEach { df.merge(it, 1, Int::plus) } }
    }

    /** Words that are always written with a capital inside a sentence, as they are written: "Puerto Rico", "EPS". */
    private val shape: Map<String, String> = HashMap<String, HashMap<String, Int>>().also { m ->
        for (s in sentences) if (!s.bangla) TOKEN.findAll(s.text).drop(1).forEach { t -> m.getOrPut(t.value.lowercase()) { HashMap() }.merge(t.value, 1, Int::plus) }
    }.mapNotNull { (w, forms) -> val (best, n) = forms.maxByOrNull { it.value }!!; if (best.any(Char::isUpperCase) && n * 3 >= forms.values.sum() * 2) w to best else null }.toMap()

    private fun weight(stem: String): Double {
        if (stem in names) return 0.0
        val f = tf[stem] ?: return 0.0
        return (1 + ln(f.toDouble())) * (if (stem in COMMON) .35 else 1.0) * (if (stem.length <= 2) .6 else 1.0)
    }

    /** Runs of words that carry a topic, one to three long, best first. Phrases that repeat a better one are left out. */
    fun phrases(within: IntRange = sentences.indices, max: Int = 6): List<Phrase> {
        val found = LinkedHashMap<String, Triple<String, List<String>, Int>>(); val count = HashMap<String, Int>()
        for (i in within) {
            val s = sentences[i]
            if (s.small) continue
            val run = ArrayList<String>()
            fun flush() {
                for (n in 1..3) for (a in 0..run.size - n) {
                    val part = run.subList(a, a + n)
                    // A phrase does not start or end on a verb or a plain word: "slow yesterday" is no topic.
                    if (n > 1 && (Text.stem(part.first()) in LIGHT || Text.stem(part.last()) in LIGHT)) continue
                    if (n == 1 && Text.stem(part[0]) in LIGHT) continue
                    val stems = part.map(Text::stem); val key = stems.joinToString(" ")
                    count.merge(key, 1, Int::plus); found.putIfAbsent(key, Triple(part.joinToString(" ") { shape[it] ?: it }, stems, i))
                }
                run.clear()
            }
            // A phrase never runs across a comma or a stop.
            for (chunk in Typed.THING.replace(s.text) { m -> if (ADDRESS.containsMatchIn(m.value)) "," else m.value }.split(Regex("[,.;:?!।]+"))) {
                for (w in Text.words(chunk)) if (w in Text.STOP || w.all { it.isDigit() } || w in NUMBER_WORDS || Text.stem(w) in names) flush() else run += w
                flush()
            }
        }
        val scored = found.map { (key, v) ->
            val (text, stems, at) = v; val c = count.getValue(key)
            val base = stems.sumOf(::weight) / sqrt(stems.size.toDouble())
            Phrase(text, stems, base * (1 + .6 * ln(c.toDouble())) * (if (stems.size > 1) 1.25 else 1.0) * (if (stems.size == 1 && c == 1) .6 else 1.0), at)
        }.filter { it.score > .3 }.sortedByDescending { it.score }
        val out = ArrayList<Phrase>()
        for (p in scored) { if (out.size >= max) break; if (out.none { q -> p.stems.any { it in q.stems } }) out += p }
        return out
    }

    /** The places, as sentence numbers, where a new part begins. Zero is always one. */
    fun turns(gapMs: Long, most: Int): List<Int> {
        if (sentences.size < 8 || most <= 1) return listOf(0)
        val scores = ArrayList<Pair<Int, Double>>(); val k = 6
        for (i in 2 until sentences.size - 2) {
            val s = sentences[i]
            val before = bag(maxOf(0, i - k) until i); val after = bag(i until minOf(sentences.size, i + k))
            var score = 1 - cosine(before, after)
            if (TURNING.containsMatchIn(s.text)) score += .55 else if (s.isQuestion && s.content.any { it !in before }) score += .15
            if (s.small || s.content.isEmpty()) score -= .6
            // A reply never opens a part, nor does a sentence that leans on the one before.
            if (i > 0 && sentences[i - 1].who != s.who && (Acts.yes(s) || Acts.no(s) || Acts.unsure(s))) score -= .5
            if (LEANS.containsMatchIn(s.text)) score -= .25
            scores += i to score
        }
        val picked = sortedSetOf(0)
        for ((i, score) in scores.sortedByDescending { it.second }) {
            if (picked.size >= most || score < .95) break
            val t = sentences[i].utterance.startMs
            if (picked.all { kotlin.math.abs(sentences[it].utterance.startMs - t) >= gapMs }) picked += i
        }
        return picked.toList()
    }

    private fun bag(r: IntRange): Map<String, Double> {
        val m = HashMap<String, Double>()
        for (i in r) for (c in sentences[i].content) m.merge(c, idf(c), Double::plus)
        return m
    }

    private fun idf(c: String) = ln(1.0 + sentences.size.toDouble() / (df[c] ?: 1)) * (if (c in COMMON) .4 else 1.0)

    private fun cosine(a: Map<String, Double>, b: Map<String, Double>): Double {
        val dot = a.entries.sumOf { (k, v) -> v * (b[k] ?: 0.0) }
        val na = sqrt(a.values.sumOf { it * it }); val nb = sqrt(b.values.sumOf { it * it })
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / (na * nb)
    }

    /** How much of the call's subject one sentence carries: for picking the few that stand for the rest. */
    fun salience(s: Sentence): Double {
        if (s.small || s.isQuestion || s.words.size < 5) return 0.0
        val c = s.content.toSet()
        if (c.isEmpty()) return 0.0
        return c.sumOf(::weight) / (3.0 + c.size) * (if (s.words.size > 32) .8 else 1.0) * (if (LEANS.containsMatchIn(s.text)) .75 else 1.0) * (if (s.whole) 1.0 else .25) * s.stands
    }

    companion object {
        /** What somebody types is no subject by itself. */
        private val ADDRESS = Regex("[/@_]|\\.\\p{Ll}")
        private val TOKEN = Regex("[\\p{L}\\p{N}]+(?:['-][\\p{L}\\p{N}]+)*")
        private val TURNING = Regex("^(?:(?:okay|ok|so|and|great|perfect|thanks|good|alright|right|now|well|yes|yeah)[,. ]+)*(?:the other thing|another thing|one more thing|next(?: up| thing| is|,)|moving on|let's (?:move|go through|talk|start|discuss)|first(?:,| of all| thing| the)|second(?:,|ly)|finally|also,|what about|how about|and (?:the|what about)|regarding|about the|coming to|on the topic|one risk|last thing|before (?:we|i) (?:go|forget)|by the way|speaking of)|^${Text.nfc("(?:আচ্ছা|ঠিক আছে|তাহলে|তো)?[,। ]*(?:প্রথমে|এরপর|তারপর|আরেকটা|আর একটা|এবার|শেষে|আচ্ছা আপনি)")}", RegexOption.IGNORE_CASE)
        private val LEANS = Regex("^(?:it|that|this|they|he|she|then|because|so|but|and|which|also|এটা|সেটা|ওটা|তাহলে|কিন্তু)\\b", RegexOption.IGNORE_CASE)
        val NUMBER_WORDS = ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred thousand million billion trillion lakh crore dollars taka percent " +
            "first second third fourth fifth sixth seventh eighth ninth tenth half pm am হাজার লাখ কোটি টাকা শত").split(' ').map(Text::nfc).toSet()
        /** Words that say little about what a call was on, however rare they are in it. Stemmed. */
        private val COMMON = "team customer client people person problem issue meeting meet date minute hour full small big large long short option half everything support slow fast ready clear side whole different important possible easy hard simple current couple bunch plan step list line page place question answer idea reason example case matter fact area group level number total amount bit piece share update order report detail information message email term dollar quarter base level range number approach context perspective basis color colour sense sort year look".split(' ').map(Text::stem).toSet()
        /** Verbs and describers: fine inside a phrase, never a topic by themselves. Stemmed. */
        private val LIGHT = ("fail go do check write read run running move split pass passed join ask renew expire approve prepare mention remember forward promise add open close finish complete complain load build make fix review decide agree discuss explain handle cover follow wait plan change create cause happen expect believe understand seem bring leave turn stay become reach set cut save pay buy sell hire cost spend " +
            "guys folks little pending slow fast long short small big new old ready full terrible great nice actual clear quick late early high low free busy possible main own same able sure whole extra final green smaller bigger better best worse worst down instead per via till anything everybody " +
            "বাকি আছে শুরু শেষ নতুন ছোট বড় দেখতে জানাবো পাঠাবো করবো দেখে সিদ্ধান্ত হোক নেওয়া তৈরি নিবো পারবেন বলি হয়েছে প্রথমে").split(' ').map { Text.stem(Text.nfc(it)) }.toSet()
    }
}
