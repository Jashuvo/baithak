package com.jubayed.baithak.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SavedTest {
    @Test fun notesComeBackAsTheyWere() {
        for ((f, name) in listOf("release-call.tsv" to "Leo Martin", "ghor-bhara.tsv" to "রহিম")) {
            val info = CallInfo(Fixtures.tuesday, name); val n = Engine(info).notes(Fixtures.script(f))
            assertEquals(n.copy(tasks = emptyList()).toString().noRanges(), Saved.read(Saved.write(n), emptyList()).toString().noRanges())
            println(Share.text(info, n)); println()
        }
    }
    /** What was said and where the day stood in it are for making notes, not for keeping. */
    private fun String.noRanges() = replace(Regex("said=[^,]*, range=[^)]*"), "")

    @Test fun daysAreSaidPlainly() {
        val t = LocalDate.of(2026, 12, 28)
        assertEquals("tomorrow", Said.day(t.plusDays(1), t)); assertEquals("Thursday", Said.day(t.plusDays(3), t)); assertEquals("Mon 11 Jan 2027", Said.day(t.plusDays(14), t))
        assertEquals("3:30 PM", Said.time(LocalTime.of(15, 30))); assertEquals("12 AM", Said.time(LocalTime.MIDNIGHT)); assertEquals("1:02:03", Said.clock(3_723_000))
    }

    @Test fun aCorrectionIsLearntAndUsed() {
        assertEquals(listOf("farhana" to "Farhan"), Fixes.learn("I will ask farhana, about it.", "I will ask Farhan, about it."))
        assertEquals(listOf("coober netties" to "Kubernetes"), Fixes.learn("The coober netties cluster is down.", "The Kubernetes cluster is down."))
        assertTrue(Fixes.learn("so we are going to do that thing maybe", "Decision: ship on Friday with the fix included").size <= 1)
        assertEquals("Kubernetes is up, coobernettiesx is not.", Fixes(listOf("coober netties" to "Kubernetes")).on("Coober netties is up, coobernettiesx is not."))
        assertEquals("রহিমকে বলবো", Fixes(listOf("রহিম" to "করিম")).on("রহিমকে বলবো"), "a name inside a longer word is left alone")
    }

    /** Two hours of talk: the notes must not take longer to make than to read. */
    @Test fun aLongMeetingStaysQuick() {
        val a = Fixtures.script("release-call.tsv"); val random = java.util.Random(4); val all = ArrayList<Utterance>(); var t = 0L
        while (t < 7_200_000) { val u = a[random.nextInt(a.size)]; val len = u.endMs - u.startMs; all += Utterance(all.size, u.who, t, t + len, u.text + " " + random.nextInt(900)); t += len + 400 }
        val began = System.nanoTime(); val n = Engine(CallInfo(Fixtures.tuesday, "Leo")).notes(all); val ms = (System.nanoTime() - began) / 1_000_000
        println("${all.size} stretches, notes in $ms ms, ${n.tasks.size} tasks, ${n.overview.size} lines, ${n.chapters.size} parts")
        assertTrue(ms < 6_000, "$ms ms"); assertTrue(n.overview.size <= 8 && n.chapters.size <= 14)
    }

    @Test fun sharedNotesSpeakAsTheOwner() {
        for ((a, b) in listOf("You will add it to the run book." to "I will add it to the run book.", "Ask Farin and let you know" to "Ask Farin and let me know", "Send you the approval email" to "Send me the approval email",
            "Tuesday at 11, okay you will prepare it." to "Tuesday at 11, okay I will prepare it.", "You're waiting for your visa." to "I'm waiting for my visa.", "The young team did it." to "The young team did it.", "They told you that you were right." to "They told me that I was right.", "Call you after lunch" to "Call me after lunch")) assertEquals(b, Share.mine(a))
    }

    @Test fun halfSentencesStandBack() {
        fun s(t: String) = Sentence(Utterance(1, Who.THEM, 0, 1000, t), t, 0).stands
        for (good in listOf("We moved the launch to Tuesday.", "The budget is twenty thousand.", "If we look at the capital spend, we are growing at seven percent.", "Finance approved the budget.")) assertTrue(s(good) >= .8, good)
        for (bad in listOf("Price of tea to the corner shops that's open.", "To keep things simple.", "An exact list that captures what all the shops are going to do here.", "The it's the shops that benefit.")) assertTrue(s(bad) < .6, bad)
        assertEquals("To start using garden leaves turning into soil for the spring.", Text.clean("to, to start using, garden, leaves, turning into soil for the spring."))
        assertEquals("We need red, green and blue.", Text.clean("We need red, green and blue.")); assertEquals("Yes, please, send it.", Text.clean("Yes, please, send it.")); assertEquals("Leo, Farin, Nadia, all of them.", Text.clean("Leo, Farin, Nadia, all of them."))
    }
}
