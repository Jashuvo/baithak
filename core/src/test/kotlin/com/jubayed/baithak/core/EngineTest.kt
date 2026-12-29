package com.jubayed.baithak.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EngineTest {
    private val info = CallInfo(Fixtures.tuesday, "Nadia Rahman")
    private val notes = Engine(info).notes(Fixtures.script("release-call.tsv"))

    private fun talk(vararg lines: String, name: String? = "Nadia"): CallNotes {
        var t = 0L
        return Engine(CallInfo(Fixtures.tuesday, name)).notes(lines.mapIndexed { i, l -> Utterance(i, if (l.startsWith("me: ")) Who.ME else Who.THEM, t, t + 2_000, l.substringAfter(": ")).also { t += 2_500 } })
    }

    private fun CallNotes.task(owner: Owner, words: String): Task =
        assertNotNull(tasks.firstOrNull { it.owner == owner && it.text.contains(words, true) }, "no $owner task with \"$words\" in ${tasks.map { "${it.owner}: ${it.text}" }}")

    @Test fun everyPromiseHasItsOwnerAndDay() {
        assertEquals(LocalDate.of(2026, 12, 30), notes.task(Owner.ME, "runbook for both steps").due?.date)
        assertEquals(LocalDate.of(2026, 12, 29), notes.task(Owner.ME, "login page").due?.date)
        assertEquals(LocalDate.of(2026, 12, 30), notes.task(Owner.THEM, "Ask Farhan").due?.date)
        assertEquals("Send you the approval email", notes.task(Owner.THEM, "approval email").text)
        assertEquals(LocalDate.of(2027, 1, 4), notes.task(Owner.ME, "demo data").due?.date)
        assertTrue(notes.tasks.size in 6..8, notes.tasks.joinToString("\n") { it.text })
    }

    @Test fun whatWasRefusedIsNoTask() {
        assertTrue(notes.tasks.none { it.text.contains("Friday", true) || it.text.contains("join", true) })
        val n = talk("me: Can you deploy the new version tonight?", "them: No, sorry, I can't do that tonight.")
        assertTrue(n.tasks.isEmpty(), n.tasks.toString())
    }

    @Test fun decisionsAreTheLastWord() {
        val d = notes.decisions.map { it.text }
        assertTrue(d.any { it.contains("4 servers for now") }, d.toString())
        assertTrue(d.none { it.contains("instead of six") }, "the proposal is still there: $d")
        val test = assertNotNull(notes.decisions.firstOrNull { it.text.contains("rollback test") })
        assertEquals(LocalDate.of(2026, 12, 31), test.on?.date); assertEquals(LocalTime.of(15, 0), test.on?.time)
    }

    @Test fun openQuestionsAreOnlyTheOpenOnes() {
        val q = notes.questions.map { it.text }
        assertTrue(q.any { it.contains("renewing") } && q.any { it.contains("Bangla numbers") }, q.toString())
        assertTrue(q.none { it.contains("budget") || it.contains("demo") }, q.toString())
    }

    @Test fun factsKeepMoneyAndDays() {
        // What the summary already says is not said again among the facts.
        val f = notes.facts + notes.overview
        assertTrue(f.any { it.text.contains("$18,000") })
        assertEquals(LocalDate.of(2027, 1, 5), f.first { it.text.contains("expires") }.on?.date)
        val demo = f.first { it.text.contains("moved it to Tuesday") }
        assertEquals(LocalTime.of(11, 0), demo.on?.time); assertTrue(demo.text.startsWith("Client demo"), demo.text)
    }

    @Test fun everyLinePointsAtSpeech() {
        val ids = Fixtures.script("release-call.tsv").map { it.id }.toSet()
        val all = notes.overview + notes.decisions + notes.questions + notes.facts + notes.risks
        assertTrue(all.all { l -> l.from.isNotEmpty() && l.from.all { it in ids } } && notes.tasks.all { t -> t.from.isNotEmpty() && t.from.all { it in ids } })
    }

    @Test fun bangla() {
        val n = Engine(CallInfo(Fixtures.tuesday, "করিম ভাই")).notes(Fixtures.script("ghor-bhara.tsv"))
        assertEquals(LocalDate.of(2026, 12, 31), n.task(Owner.THEM, Text.nfc("পাঠাবো")).due?.date)
        n.task(Owner.ME, Text.nfc("হিসাব")); n.task(Owner.ME, Text.nfc("উপস্থাপনা"))
        assertTrue(n.decisions.any { it.text.contains(Text.nfc("ছোট সার্ভার")) })
        assertTrue((n.facts + n.overview).any { it.text.contains("৳12,000") }, n.facts.toString())
    }

    @Test fun peopleOutsideTheCall() {
        val n = talk("them: Farhan will update the firewall rules by Thursday.", "me: Good.")
        val t = n.tasks.single()
        assertEquals(Owner.OTHER to "Farhan", t.owner to t.ownerName); assertEquals(LocalDate.of(2026, 12, 31), t.due?.date)
    }

    @Test fun smallTalkMakesNoNotes() {
        val n = talk("them: Hello, can you hear me?", "me: Yes, I can hear you. How are you?", "them: I'm fine, thank you.", "me: Okay, talk to you later. Bye.")
        assertTrue(n.tasks.isEmpty() && n.decisions.isEmpty() && n.questions.isEmpty() && n.facts.isEmpty(), Fixtures.show(n))
    }

    @Test fun nothingSaid() {
        val n = Engine(info).notes(emptyList())
        assertTrue(n.isEmpty); assertEquals("Call with Nadia", n.title)
        Engine(CallInfo(Fixtures.tuesday)).notes(listOf(Utterance(0, Who.ME, 0, 10, "...")))
    }

    @Test fun requestsNobodyAnswered() {
        val t = talk("me: Please send the signed contract before Friday.", "them: The weather is so bad here today.").tasks.single()
        assertEquals(false, t.agreed); assertEquals(LocalDate.of(2027, 1, 1), t.due?.date)
    }

    /** "Can you help me understand" is asked and answered on the spot; "can you explain it in an email by Friday" is a job. */
    @Test fun aQuestionPutAsARequestIsNoTask() {
        val n = talk("Nadia: Can you help me understand what is generated?", "me: Yeah, sure. It makes new text from what it has learned.", "Nadia: And can you give me an example of a model?", "me: Sure, one example is the one we use for search.", "Nadia: Could you explain the costs in an email by Friday?", "me: Yes, will do.")
        assertEquals(1, n.tasks.size, "${n.tasks.map { it.text }}"); n.task(Owner.ME, "explain the costs")
    }

    /** One track with everybody on it: what was promised is kept, and nobody is named for it. */
    @Test fun whereSpeakersAreUnknownNobodyIsBlamed() {
        val said = listOf("Can you send me the contract tomorrow?", "Sure, I will send it in the morning.", "Great. We decided to keep the old price.").mapIndexed { i, t -> Utterance(i, Who.THEM, i * 3_000L, i * 3_000L + 2_500, t) }
        val n = Engine(CallInfo(Fixtures.tuesday, null, flat = true)).notes(said); val t = n.tasks.single()
        assertEquals(Owner.OTHER, t.owner); assertEquals(null, t.ownerName); assertTrue(t.agreed); assertEquals(LocalDate.of(2026, 12, 30), t.due?.date); assertTrue(n.decisions.isNotEmpty())
    }

    @Test fun theDayStandsBesideTheTaskAndNotInIt() {
        val n = talk("them: Can you fix the discount total by tomorrow evening?", "me: Yes, I will do it."); val t = n.task(Owner.ME, "discount total")
        assertEquals("Fix the discount total", t.text); assertEquals(LocalDate.of(2026, 12, 30), t.due?.date)
        assertEquals("Send the patch list to Maria", talk("me: I will send the patch list to Maria on Friday at the latest.").task(Owner.ME, "patch list").text)
    }

    @Test fun theDayThatWasPromisedIsTheOneThatCounts() {
        val n = talk("them: Can you check the image sizes there by Thursday?", "me: Sure, I will compress the banner images by Wednesday."); assertEquals(LocalDate.of(2026, 12, 30), n.task(Owner.ME, "image").due?.date)
    }
}
