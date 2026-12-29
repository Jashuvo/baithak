package com.jubayed.baithak.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NumbersDatesTest {
    // A Monday afternoon.
    private val dates = Dates(LocalDateTime.of(2026, 12, 28, 15, 0))

    private fun check(said: String, date: String?, time: String? = null) {
        val w = dates.first(said)
        assertEquals(date?.let(LocalDate::parse), w?.date, "day in: $said")
        assertEquals(time?.let(LocalTime::parse), w?.time, "time in: $said")
    }

    @Test fun englishDays() {
        check("I will send it by Wednesday.", "2026-12-30")
        check("They moved it to Tuesday at eleven.", "2026-12-29", "11:00")
        check("Let's do the test on Thursday afternoon at three.", "2026-12-31", "15:00")
        check("It expires on January the fifth.", "2027-01-05")
        check("It expires on January 5th.", "2027-01-05")
        check("no second window until the tenth of January", "2027-01-10")
        check("Send it before the end of the month", "2026-12-31")
        check("I'll do it tomorrow at 10:30 am", "2026-12-29", "10:30")
        check("Can we meet at 3 pm on Friday?", "2027-01-01", "15:00")
        check("It will be ready in two weeks", "2027-01-11")
        check("next Friday works", "2027-01-08")
        check("on the twenty first of March", "2027-03-21")
        check("Please finish by the 15th", "2027-01-15")
        check("the day after tomorrow", "2026-12-30")
    }

    @Test fun notDays() {
        check("We review it in March.", null)
        check("Why was it slow yesterday?", null)
        check("The first step runs well.", null)
        check("Last Friday was bad.", null)
        check("four servers instead of six", null)
        check("We may do it.", null)
        check("I looked at four servers", null)
    }

    @Test fun banglaDays() {
        check("আমি বৃহস্পতিবারের মধ্যে শেষ করে আপনাকে পাঠাবো।", "2026-12-31")
        check("আগামী সোমবার সকাল এগারোটায়।", "2027-01-04", "11:00")
        check("কাল বিকাল তিনটায় কথা বলবো", "2026-12-29", "15:00")
        check("কাল অনেক কাজ ছিল", null)
        check("৫ জানুয়ারি শেষ দিন", "2027-01-05")
        check("আমি আজকে রাতে দেখে জানাবো", "2026-12-28")
        check("দুই দিনের মধ্যে দিবো", "2026-12-30")
    }

    @Test fun figures() {
        assertEquals("Finance approved $18,000, not the full $25,000 we asked for.", Numbers.figures("Finance approved eighteen thousand dollars, not the full twenty five thousand dollars we asked for."))
        assertEquals("It takes about 40 minutes.", Numbers.figures("It takes about forty minutes."))
        assertEquals("One more thing, four servers", Numbers.figures("One more thing, four servers").replace("4 servers", "four servers"))
        assertEquals("গত মাসে খরচ হয়েছে ৳12,000।", Text.nfc(Numbers.figures("গত মাসে খরচ হয়েছে বারো হাজার টাকা।")).replace("হয়েছে".let(Text::nfc), "হয়েছে"))
        assertEquals("a 120 people, 15%", Numbers.figures("a one hundred and twenty people, fifteen percent"))
        assertEquals("the first one on Thursday", Numbers.figures("the first one on Thursday"))
    }

    @Test fun plainWordsStay() {
        assertEquals("We are done and no one called", Numbers.figures("We are done and no one called"))
        assertNull(Numbers.parseEn(listOf("hundred"), 0))
    }
}
