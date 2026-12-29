package com.jubayed.baithak.core

import java.util.Locale

/** Number words made into figures, in English and Bangla: "eighteen thousand dollars" is $18,000 and "বারো হাজার টাকা" is ৳12,000. */
object Numbers {
    private val EN_UNITS = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    ).withIndex().associate { it.value to it.index.toLong() }
    private val EN_TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        .withIndex().associate { it.value to (it.index + 2) * 10L } + ("fourty" to 40L)
    private val EN_SCALES = mapOf("thousand" to 1_000L, "lakh" to 100_000L, "lakhs" to 100_000L, "million" to 1_000_000L, "crore" to 10_000_000L, "billion" to 1_000_000_000L)

    /** 0 to 99, each with the spellings people and speech models use. */
    private val BN_WORDS: Map<String, Long> = buildMap {
        val rows = """
            0 শূন্য;1 এক|একটা|একটি;2 দুই|দুইটা|দুটি|দুটো|দুইটি;3 তিন|তিনটা|তিনটি|তিনটে;4 চার|চারটা|চারটি|চারটে;5 পাঁচ|পাচ|পাঁচটা|পাঁচটি;6 ছয়|ছয়টা|ছয়টি;7 সাত|সাতটা|সাতটি;8 আট|আটটা|আটটি;9 নয়টা|নয়টি;
            10 দশ|দশটা|দশটি;11 এগারো|এগার|এগারোটা|এগারটা;12 বারো|বার|বারোটা|বারটা;13 তেরো|তের;14 চৌদ্দ|চোদ্দ;15 পনেরো|পনের|পনেরোটা;16 ষোলো|ষোল;17 সতেরো|সতের;18 আঠারো|আঠার;19 উনিশ;
            20 বিশ|কুড়ি;21 একুশ;22 বাইশ;23 তেইশ;24 চব্বিশ;25 পঁচিশ|পচিশ;26 ছাব্বিশ;27 সাতাশ;28 আটাশ|আঠাশ;29 উনত্রিশ|ঊনত্রিশ;30 ত্রিশ|তিরিশ;31 একত্রিশ;32 বত্রিশ;33 তেত্রিশ;34 চৌত্রিশ;35 পঁয়ত্রিশ;36 ছত্রিশ;37 সাঁইত্রিশ;38 আটত্রিশ;39 ঊনচল্লিশ|উনচল্লিশ;
            40 চল্লিশ;41 একচল্লিশ;42 বিয়াল্লিশ;43 তেতাল্লিশ;44 চুয়াল্লিশ;45 পঁয়তাল্লিশ;46 ছেচল্লিশ;47 সাতচল্লিশ;48 আটচল্লিশ;49 ঊনপঞ্চাশ|উনপঞ্চাশ;50 পঞ্চাশ;51 একান্ন;52 বায়ান্ন;53 তিপ্পান্ন;54 চুয়ান্ন;55 পঞ্চান্ন;56 ছাপ্পান্ন;57 সাতান্ন;58 আটান্ন;59 ঊনষাট|উনষাট;
            60 ষাট;61 একষট্টি;62 বাষট্টি;63 তেষট্টি;64 চৌষট্টি;65 পঁয়ষট্টি;66 ছেষট্টি;67 সাতষট্টি;68 আটষট্টি;69 ঊনসত্তর|উনসত্তর;70 সত্তর;71 একাত্তর;72 বাহাত্তর;73 তিয়াত্তর;74 চুয়াত্তর;75 পঁচাত্তর;76 ছিয়াত্তর;77 সাতাত্তর;78 আটাত্তর;79 ঊনআশি|উনআশি;
            80 আশি;81 একাশি;82 বিরাশি;83 তিরাশি;84 চুরাশি;85 পঁচাশি;86 ছিয়াশি;87 সাতাশি;88 অষ্টাশি|আটাশি;89 ঊননব্বই|উননব্বই;90 নব্বই;91 একানব্বই;92 বিরানব্বই;93 তিরানব্বই;94 চুরানব্বই;95 পঁচানব্বই;96 ছিয়ানব্বই;97 সাতানব্বই;98 আটানব্বই;99 নিরানব্বই
        """
        rows.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.forEach { row ->
            val value = row.substringBefore(' ').toLong()
            row.substringAfter(' ').split('|').forEach { put(Text.nfc(it), value) }
        }
    }
    private val BN_SCALES = mapOf("শ" to 100L, "শো" to 100L, "শত" to 100L, "হাজার" to 1_000L, "লাখ" to 100_000L, "লক্ষ" to 100_000L, "কোটি" to 10_000_000L)
    private val BN_HUNDREDS = mapOf("একশ" to 100L, "একশো" to 100L, "দুইশ" to 200L, "দুইশো" to 200L, "দুশো" to 200L, "তিনশ" to 300L, "তিনশো" to 300L, "চারশ" to 400L, "চারশো" to 400L, "পাঁচশ" to 500L, "পাঁচশো" to 500L, "ছয়শ" to 600L, "ছয়শো" to 600L, "সাতশ" to 700L, "সাতশো" to 700L, "আটশ" to 800L, "আটশো" to 800L, "নয়শ" to 900L, "নয়শো" to 900L).mapKeys { Text.nfc(it.key) }

    private val EN_ORDINALS = mapOf(
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5, "sixth" to 6, "seventh" to 7, "eighth" to 8, "ninth" to 9, "tenth" to 10,
        "eleventh" to 11, "twelfth" to 12, "thirteenth" to 13, "fourteenth" to 14, "fifteenth" to 15, "sixteenth" to 16, "seventeenth" to 17, "eighteenth" to 18,
        "nineteenth" to 19, "twentieth" to 20, "thirtieth" to 30,
    )

    /** A word that counts: what follows a small number and makes it worth writing as a figure. */
    private val COUNTED = Regex("^(dollars?|taka|euros?|pounds?|rupees?|percent|per\\s?cent|hours?|minutes?|mins?|seconds?|days?|weeks?|months?|years?|people|users?|servers?|customers?|am|pm|a\\.m\\.?|p\\.m\\.?|o'?clock|gb|mb|tb|টাকা|শতাংশ|ঘণ্টা|ঘন্টা|মিনিট|দিন|সপ্তাহ|মাস|বছর|জন)\\b?", RegexOption.IGNORE_CASE)

    data class Found(val value: Long, val words: Int, val single: Boolean)

    /** The number that begins at [at] in [words], or null. "and" joins only after a hundred: "a hundred and five". */
    fun parseEn(words: List<String>, at: Int): Found? {
        var total = 0L; var part = 0L; var i = at; var any = false; var lastWasUnit = false; var lastTens = false
        while (i < words.size) {
            val w = words[i]
            val unit = EN_UNITS[w]; val tens = EN_TENS[w]
            val dash = w.split('-').takeIf { it.size == 2 && it[0] in EN_TENS && it[1] in EN_UNITS }
            when {
                dash != null && !lastWasUnit && !lastTens -> { part += EN_TENS.getValue(dash[0]) + EN_UNITS.getValue(dash[1]); lastWasUnit = true; any = true }
                unit != null && !lastWasUnit && !(lastTens && unit !in 1..9) -> { part += unit; lastWasUnit = true; any = true }
                tens != null && !lastTens && !lastWasUnit -> { part += tens; lastTens = true; any = true }
                w == "hundred" && (any && part in 1..99) -> { part *= 100; lastWasUnit = false; lastTens = false }
                w == "hundred" && i == at + 1 && words[at] == "a" -> { part = 100; any = true }
                w == "a" && i == at && words.getOrNull(i + 1) in setOf("hundred", "thousand", "million") -> { i++; continue }
                w in EN_SCALES && any -> { total += part * EN_SCALES.getValue(w); part = 0; lastWasUnit = false; lastTens = false }
                w in EN_SCALES && i == at + 1 && words[at] == "a" -> { total += EN_SCALES.getValue(w); any = true }
                w == "and" && any && part >= 100 && part % 100 == 0L && words.getOrNull(i + 1).let { it in EN_UNITS || it in EN_TENS } -> Unit
                else -> break
            }
            i++
        }
        return if (any) Found(total + part, i - at, i - at == 1) else null
    }

    fun parseBn(words: List<String>, at: Int): Found? {
        var total = 0L; var part = 0L; var i = at; var any = false; var hadUnit = false
        while (i < words.size) {
            val w = words[i]
            val small = BN_WORDS[w]; val hundred = BN_HUNDREDS[w]; val scale = BN_SCALES[w]
            when {
                hundred != null && part == 0L -> { part = hundred; any = true; hadUnit = false }
                small != null && !hadUnit -> { part += small; any = true; hadUnit = true }
                scale == 100L && any && part in 1..99 -> { part *= 100; hadUnit = false }
                scale != null && scale > 100 && any -> { total += maxOf(part, 1) * scale; part = 0; hadUnit = false }
                else -> break
            }
            i++
        }
        return if (any) Found(total + part, i - at, i - at == 1) else null
    }

    fun ordinal(word: String): Int? {
        EN_ORDINALS[word]?.let { return it }
        Regex("^(\\d{1,2})(st|nd|rd|th)$").find(word)?.let { return it.groupValues[1].toInt() }
        val two = word.split('-', ' ')
        if (two.size == 2) { val t = EN_TENS[two[0]]; val o = EN_ORDINALS[two[1]]; if (t != null && o != null && o < 10) return (t + o).toInt() }
        return null
    }

    fun smallNumber(word: String): Int? =
        word.toIntOrNull() ?: EN_UNITS[word]?.toInt() ?: EN_TENS[word]?.toInt() ?: BN_WORDS[word]?.toInt()
            ?: Text.asciiDigits(word).toIntOrNull()

    fun grouped(n: Long): String = String.format(Locale.US, "%,d", n)

    private val TOKEN = Regex("\\s+")

    /** [text] with its number words as figures where a figure reads better; anything unsure is left as said. */
    fun figures(text: String): String {
        val raw = text.split(TOKEN).filter { it.isNotEmpty() }
        val bare = raw.map { Text.nfc(it.trim(*PUNCT).lowercase()) }
        val out = StringBuilder(); var i = 0
        while (i < raw.size) {
            val found = parseEn(bare, i) ?: parseBn(bare, i)
            // A number never runs over a comma or a full stop: "one, two" is two numbers.
            val words = found?.let { f -> (0 until f.words).takeWhile { k -> k == 0 || raw[i + k - 1].last() !in PUNCT }.size } ?: 0
            if (found == null || words < found.words) { if (out.isNotEmpty()) out.append(' '); out.append(raw[i]); i++; continue }
            val end = i + found.words
            val closing = raw[end - 1].takeLastWhile { it in PUNCT }
            val next = if (closing.isEmpty()) bare.getOrNull(end) else null
            val money = when (next) { "dollar", "dollars" -> "$"; "taka", "টাকা" -> "৳"; "pounds" -> "£"; "euros", "euro" -> "€"; "rupees" -> "₹"; else -> null }
            if (out.isNotEmpty()) out.append(' ')
            // Millions stay a word: "$3 billion", not a row of zeros. "Two to four billion" and "150 million dollars" too.
            val big = bare[end - 1].takeIf { found.words > 1 && (it == "million" || it == "billion") }?.let { w -> val one = if (w == "million") 1_000_000L else 1_000_000_000L; if (found.value % one == 0L && found.value / one < 1_000) "${found.value / one} $w" else null }
            if (big != null) {
                val low = out.trimEnd().toString().let { o -> Regex("(?:^| )(\\w+) (?:to|or) ?$").find(o)?.groups?.get(1) }; EN_UNITS[low?.value?.lowercase()]?.takeIf { it > 0 }?.let { n -> out.replace(low!!.range.first, low.range.last + 1, n.toString()) }
                if (money != null) { out.append(money).append(big).append(raw[end].takeLastWhile { it in PUNCT }); i = end + 1 } else { out.append(big).append(closing); i = end }
                continue
            }
            when {
                money != null -> { out.append(money).append(grouped(found.value)).append(raw[end].takeLastWhile { it in PUNCT }); i = end + 1 }
                next == "percent" || next == "শতাংশ" -> { out.append(found.value).append('%').append(raw[end].takeLastWhile { it in PUNCT }); i = end + 1 }
                found.value >= 10 && !(found.single && found.value > 1_000) || (next != null && COUNTED.containsMatchIn(next)) -> {
                    out.append(if (found.value >= 10_000) grouped(found.value) else found.value.toString()).append(closing); i = end
                }
                else -> { out.append(raw.subList(i, end).joinToString(" ")); i = end }
            }
        }
        return out.toString().replace(DOLLARS, "\\$$1 $2")
    }

    private val DOLLARS = Regex("(?<![\\d$])(\\d[\\d.,]*) (thousand|million|billion) dollars\\b", RegexOption.IGNORE_CASE)
    private val PUNCT = charArrayOf('.', ',', '?', '!', ';', ':', '।', '"', '“', '”', ')', '(')
}
