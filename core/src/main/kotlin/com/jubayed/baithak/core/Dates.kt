package com.jubayed.baithak.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.temporal.TemporalAdjusters

/**
 * Finds the days and times people say and turns them into real ones, counted from when the call began:
 * "by Friday", "the tenth of January", "Tuesday at eleven", "আগামী সোমবার সকাল এগারোটায়".
 * Only what is clearly a day is taken. "In March" gives no day, so it gives nothing.
 */
class Dates(private val now: LocalDateTime) {
    private val today: LocalDate = now.toLocalDate()

    private class Tok(val w: String, val from: Int, val to: Int)

    private fun toks(s: String): List<Tok> = TOK.findAll(s).map { Tok(Text.asciiDigits(Text.nfc(it.value).lowercase().replace('’', '\'')), it.range.first, it.range.last) }.toList()

    fun first(text: String): When? = all(text).firstOrNull()

    fun all(text: String): List<When> {
        val t = toks(text); val out = ArrayList<When>(); var i = 0
        while (i < t.size) {
            val hit = dayAt(t, i)
            if (hit == null) { i++; continue }
            var (date, end) = hit
            // A time beside the day: after it ("Tuesday at eleven") or before it ("at three on Thursday").
            var time: LocalTime? = null
            val after = timeAt(t, end)
            if (after != null) { time = after.first; end = after.second }
            var from = i
            while (from > 0 && t[from - 1].w in LEAD) from--
            if (time == null) for (back in 1..6) {
                val b = from - back
                if (b < 0) break
                val before = timeAt(t, b)
                if (before != null && before.second in (from - 1)..from) { time = before.first; from = b; while (from > 0 && t[from - 1].w in LEAD) from--; break }
            }
            // The Bangla ending words: "শুক্রবারের মধ্যে", "সোমবার থেকে".
            while (end < t.size && t[end].w in TRAIL) end++
            out += When(date, time, text.substring(t[from].from, t[end - 1].to + 1), t[from].from..t[end - 1].to)
            i = end
        }
        if (out.isEmpty()) for (k in t.indices) {
            // "at three", with no day beside it, is worth keeping only when "at" or "am/pm" makes it a time.
            val hit = timeAt(t, k) ?: continue; val last = t[hit.second - 1]; val next = t.getOrNull(hit.second)
            // "Looking at one scenario" has no clock in it: after a bare number the thought ends, or goes on with a small word.
            val bare = !text.contains("o'clock", true) && next != null && text.substring(last.to + 1, next.from).isBlank() && next.w !in GOES_ON || k > 0 && t[k - 1].w in LOOK
            if (t[k].w == "at" && !bare || t.subList(k, hit.second).any { it.w in MERIDIEM || it.w in BN_PART }) {
                val day = if (hit.first.isAfter(now.toLocalTime())) today else today.plusDays(1)
                out += When(day, hit.first, text.substring(t[k].from, t[hit.second - 1].to + 1), t[k].from..t[hit.second - 1].to); break
            }
        }
        return out
    }

    /** The day that begins at [i], and the place after it. */
    private fun dayAt(t: List<Tok>, i: Int): Pair<LocalDate, Int>? {
        val w = t[i].w; val next = t.getOrNull(i + 1)?.w; val third = t.getOrNull(i + 2)?.w
        when (w) {
            "today", "tonight", "আজ", "আজকে", "আজকেই", "আজই" -> return today to i + 1
            "tomorrow", "আগামীকাল", "আগামিকাল" -> return today.plusDays(1) to i + 1
            // কাল is yesterday as often as tomorrow; the verb after it says which.
            "কাল", "কালকে", "কালকেই", "কালই" -> return if (t.drop(i + 1).any { FUTURE_BN.containsMatchIn(it.w) } && t.getOrNull(i - 1)?.w != "গত") today.plusDays(1) to i + 1 else null
            "পরশু", "পরশুদিন" -> return if (t.drop(i + 1).any { FUTURE_BN.containsMatchIn(it.w) }) today.plusDays(2) to i + 1 else null
            "day" -> if (next == "after" && third == "tomorrow") return today.plusDays(2) to i + 3
            "yesterday", "গতকাল", "last", "গত" -> return null
        }
        if (t.getOrNull(i - 1)?.w in PAST) return null
        weekday(w)?.let { dow ->
            // "Next Tuesday" said on a Monday is tomorrow's week, not tomorrow; a bare "Tuesday" is the coming one.
            val coming = today.with(TemporalAdjusters.next(dow))
            val skip = t.getOrNull(i - 1)?.w == "next" && coming <= endOfWeek()
            return (if (skip) coming.plusWeeks(1) else coming) to i + 1
        }
        if (w == "weekend" && t.getOrNull(i - 1)?.w in setOf("this", "the", "coming")) return today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)) to i + 1
        if (w == "end" && next == "of") {
            val j = if (third in setOf("the", "this")) i + 3 else i + 2
            when (t.getOrNull(j)?.w) {
                "day" -> return today to j + 1
                "week" -> return endOfWeek() to j + 1
                "month" -> return today.with(TemporalAdjusters.lastDayOfMonth()) to j + 1
                "year" -> return LocalDate.of(today.year, 12, 31) to j + 1
            }
        }
        if (w == "eod") return today to i + 1
        if (w == "month's" && next == "end") return today.with(TemporalAdjusters.lastDayOfMonth()) to i + 2
        if (w == "next" && next == "week") return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) to i + 2
        if ((w == "আগামী" || w == "সামনের") && next == "সপ্তাহে") return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) to i + 2
        // "in two days", "within a week", "দুই দিনের মধ্যে"
        if (w == "in" || w == "within") {
            val n = if (next == "a" || next == "an") 1 else next?.let(Numbers::smallNumber)
            if (n != null) when (third) { "day", "days" -> return today.plusDays(n.toLong()) to i + 3; "week", "weeks" -> return today.plusWeeks(n.toLong()) to i + 3 }
        }
        val count = Numbers.smallNumber(w)
        if (count != null && count in 1..60 && third in setOf("মধ্যে", "পরে", "পর")) when (next) {
            "দিনের", "দিন" -> return today.plusDays(count.toLong()) to i + 3
            "সপ্তাহের", "সপ্তাহ" -> return today.plusWeeks(count.toLong()) to i + 3
        }
        // "January the fifth", "January 5", "5 জানুয়ারি", "the tenth of January", "5th January"
        month(w)?.let { m ->
            val j = if (next == "the") i + 2 else i + 1
            val (d, e) = dayNumber(t, j) ?: return null
            return dated(m, d, t, e)
        }
        dayNumber(t, i)?.let { (d, e) ->
            val j = if (t.getOrNull(e)?.w == "of") e + 1 else e
            t.getOrNull(j)?.w?.let(::month)?.let { return dated(it, d, t, j + 1) }
            // "the tenth" alone: the next tenth. Only with "on/by/before the", or it is a place in a row.
            if (Numbers.ordinal(t[i].w) != null && t.getOrNull(i - 1)?.w == "the" && t.getOrNull(i - 2)?.w in setOf("on", "by", "before", "until", "till", "from")) {
                val here = runCatching { today.withDayOfMonth(d) }.getOrNull()
                val date = if (here != null && here.isAfter(today)) here else runCatching { today.plusMonths(1).withDayOfMonth(d) }.getOrNull()
                if (date != null && t.getOrNull(e)?.w !in setOf("one", "step", "time", "item", "point", "part", "week")) return date to e
            }
        }
        return null
    }

    private fun endOfWeek(): LocalDate = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))

    private fun dayNumber(t: List<Tok>, i: Int): Pair<Int, Int>? {
        val w = t.getOrNull(i)?.w ?: return null
        val n2 = t.getOrNull(i + 1)?.w
        if (n2 != null) Numbers.ordinal("$w $n2")?.let { return it to i + 2 }
        val n = Numbers.ordinal(w) ?: w.toIntOrNull() ?: w.removeSuffix("ই").removeSuffix("শে").removeSuffix("লা").removeSuffix("রা").removeSuffix("ঠা").removeSuffix("তারিখ").toIntOrNull()
            ?: Numbers.smallNumber(w) ?: return null
        return if (n in 1..31) n to i + 1 else null
    }

    private fun dated(m: Month, d: Int, t: List<Tok>, end: Int): Pair<LocalDate, Int>? {
        val y = t.getOrNull(end)?.w?.toIntOrNull()?.takeIf { it in 2020..2100 }
        val date = runCatching { LocalDate.of(y ?: today.year, m, d) }.getOrNull() ?: return null
        return (if (y == null && date.isBefore(today)) date.plusYears(1) else date) to if (y != null) end + 1 else end
    }

    /** A clock time that begins at [start]: "at eleven", "3 pm", "10:30", "half past two", "সকাল এগারোটায়". */
    private fun timeAt(t: List<Tok>, start: Int): Pair<LocalTime, Int>? {
        var i = start; var part: String? = null; var marked = false
        while (i < t.size && (t[i].w in TIME_LEAD || t[i].w in PARTS)) { if (t[i].w in PARTS) part = PARTS[t[i].w] else if (t[i].w == "at") marked = true; i++ }
        val w = t.getOrNull(i)?.w ?: return null
        var h: Int; var m = 0; var e = i + 1; var bangla = false
        if (w == "noon") return LocalTime.NOON to e
        if (w == "half" && t.getOrNull(i + 1)?.w == "past") { h = Numbers.smallNumber(t.getOrNull(i + 2)?.w ?: return null) ?: return null; m = 30; e = i + 3; marked = true }
        else {
            val clock = CLOCK.find(w)
            if (clock != null) { h = clock.groupValues[1].toInt(); m = clock.groupValues[2].toInt(); marked = true }
            else {
                val cut = BN_HOUR.fold(w) { a, s -> if (a.endsWith(s) && a.length > s.length) a.removeSuffix(s).also { bangla = true } else a }
                h = Numbers.smallNumber(cut) ?: Numbers.smallNumber(w) ?: return null
                if (w == "সাড়ে") return null
                // "Eleven thirty", "three fifteen"
                t.getOrNull(e)?.w?.let(Numbers::smallNumber)?.takeIf { it in setOf(15, 30, 45) && marked }?.let { m = it; e++ }
            }
        }
        if (h !in 0..23) return null
        val mer = t.getOrNull(e)?.w
        when {
            mer in setOf("am", "a.m") -> { e++; if (h == 12) h = 0; marked = true; return LocalTime.of(h, m) to e }
            mer in setOf("pm", "p.m") -> { e++; if (h < 12) h += 12; marked = true; return LocalTime.of(h, m) to e }
            mer in setOf("o'clock", "oclock") -> { e++; marked = true }
        }
        if (t.getOrNull(e)?.w == "in" && t.getOrNull(e + 1)?.w == "the") PARTS[t.getOrNull(e + 2)?.w]?.let { part = it; e += 3 }
        if (!marked && !bangla && part == null) return null
        // What is counted is no time: "at four servers", "at 20 percent".
        if (!bangla && t.getOrNull(e)?.w.let { it in COUNT_AFTER }) return null
        when (part) {
            "am" -> if (h == 12) h = 0
            "pm" -> if (h < 12) h += 12
            // Nobody said: people meet between eight in the morning and seven in the evening.
            else -> if (h in 1..7) h += 12
        }
        return LocalTime.of(h, m) to e
    }

    private fun weekday(w: String): DayOfWeek? = EN_DAYS[w.removeSuffix("'s")] ?: BN_DAYS.entries.firstOrNull { w.startsWith(it.key) && w.length - it.key.length <= 3 }?.value
    private fun month(w: String): Month? = MONTHS[w]

    companion object {
        private val TOK = Regex("[\\p{L}\\p{M}\\p{N}]+(?:['’:.-][\\p{L}\\p{M}\\p{N}]+)*")
        private val CLOCK = Regex("^([01]?\\d|2[0-3])[:.]([0-5]\\d)$")
        private val LEAD = setOf("by", "on", "before", "until", "till", "from", "this", "next", "coming", "the", "latest", "around", "about", "আগামী", "সামনের", "এই")
        private val TRAIL = setOf("মধ্যে", "মধ্যেই", "থেকে", "নাগাদ")
        private val GOES_ON = "and or but so if on in for with then today tomorrow tonight sharp exactly because when to please right okay works is we i you instead maybe that it before after also until till".split(' ').toSet()
        private val LOOK = setOf("look", "looking", "looks", "looked", "arrive", "arrived", "good", "stop", "aim", "aiming")
        private val TIME_LEAD = setOf("at", "around", "about", "by", "কে")
        private val MERIDIEM = setOf("am", "pm", "a.m", "p.m", "o'clock", "oclock")
        private val PAST = setOf("last", "গত")
        private val BN_PART = setOf("সকাল", "সকালে", "দুপুর", "দুপুরে", "বিকাল", "বিকালে", "বিকেল", "বিকেলে", "সন্ধ্যা", "সন্ধ্যায়", "রাত", "রাতে").map(Text::nfc).toSet()
        private val PARTS = mapOf(
            "morning" to "am", "afternoon" to "pm", "evening" to "pm", "night" to "pm",
            "সকাল" to "am", "সকালে" to "am", "দুপুর" to "noon", "দুপুরে" to "noon", "বিকাল" to "pm", "বিকালে" to "pm", "বিকেল" to "pm", "বিকেলে" to "pm",
            "সন্ধ্যা" to "pm", "সন্ধ্যায়" to "pm", "রাত" to "pm", "রাতে" to "pm",
        ).mapKeys { Text.nfc(it.key) }
        private val BN_HOUR = listOf("টায়", "টার", "টা").map(Text::nfc)
        private val COUNT_AFTER = setOf("percent", "servers", "people", "users", "dollars", "taka", "hundred", "thousand", "million", "lakh", "times", "of", "different", "days", "weeks", "hours", "minutes", "months")
        val FUTURE_BN = Regex("(বো|ব|বেন|বে|বা|বি|ব।)$")
        private val EN_DAYS = DayOfWeek.entries.associateBy { it.name.lowercase() }
        private val BN_DAYS = mapOf("সোমবার" to DayOfWeek.MONDAY, "মঙ্গলবার" to DayOfWeek.TUESDAY, "বুধবার" to DayOfWeek.WEDNESDAY, "বৃহস্পতিবার" to DayOfWeek.THURSDAY, "শুক্রবার" to DayOfWeek.FRIDAY, "শনিবার" to DayOfWeek.SATURDAY, "রবিবার" to DayOfWeek.SUNDAY)
        private val MONTHS = Month.entries.associateBy { it.name.lowercase() } + Month.entries.filter { it != Month.MAY }.associateBy { it.name.lowercase().take(3) } +
            listOf("জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন", "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর").mapIndexed { i, s -> Text.nfc(s) to Month.of(i + 1) }
    }
}
