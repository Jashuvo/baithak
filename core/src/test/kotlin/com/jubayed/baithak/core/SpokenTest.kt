package com.jubayed.baithak.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real talk: sentences cut by a breath, begun twice, full of commas, with things said for politeness. */
class SpokenTest {
    private fun talk(vararg lines: Pair<Int, String>): List<Utterance> { var t = 0L; return lines.mapIndexed { i, (v, s) -> Utterance(i, if (v == 0) Who.ME else Who.THEM, t, t + 2_000, s, v).also { t += 2_400 } } }
    private val info = CallInfo(LocalDateTime.of(2026, 12, 29, 10, 0), "Team", group = true, voices = 3)

    @Test fun aSentenceGoesOnAfterABreath() {
        val s = Text.spoken(talk(1 to "We planted the apple", 1 to "trees in, in Coimbra, which has a, significantly milder winter.", 2 to "Good.", 1 to "Now we are looking at Porto Santo."))
        assertEquals(listOf(0 to "We planted the apple trees in Coimbra, which has a significantly milder winter.", 2 to "Good.", 3 to "Now we are looking at Porto Santo."), s.map { it.first.id to it.second })
    }
    @Test fun anMmHmmDoesNotCutIt() {
        val s = Text.spoken(talk(1 to "I will send the file", 2 to "Okay.", 1 to "to the client by Friday.", 2 to "Great, thank you for that."))
        assertEquals("I will send the file to the client by Friday.", s[0].second); assertEquals(listOf(0, 1, 3), s.map { it.first.id })
    }
    @Test fun noFullStopsMeansNoGuessing() = assertEquals(4, Text.spoken(talk(1 to "the first line", 1 to "the second line", 1 to "the third line", 1 to "the last line")).size)
    @Test fun startsAreTidied() {
        assertEquals("Could you provide us with the numbers?", Text.clean("Could you provide, uh, could you provide us with the numbers?"))
        assertEquals("Because of the situation in general, we're fine.", Text.clean("because of the situ the situation in general, we, we're fine."))
        assertEquals("It was 10 to $15 per ton.", Text.clean("It was 10 to$15 per ton."))
        assertEquals("I like the new newsletter, and it was very, very good.", Text.clean("I like the new newsletter, and it was very, very good."))
    }
    @Test fun politeTalkIsNoTask() {
        val n = Engine(info).notes(talk(1 to "Our next question comes from Kim.", 2 to "Thanks for taking my question.", 2 to "Could you give us some color on the pipeline?", 1 to "Sure, the pipeline is about 60 houses and it closes in March.", 2 to "And can you remind us how the price works?", 1 to "We will still rely on the old price for the whole year.", 1 to "I'll turn it over to the team."))
        assertTrue(n.tasks.isEmpty(), n.tasks.toString()); assertTrue(n.overview.none { "question" in it.text }, n.overview.toString())
    }
    @Test fun someoneWithoutANameIsThey() {
        val n = Engine(info).notes(talk(1 to "I think the budget for the new office is too small.", 2 to "I'll send you my numbers for the office tomorrow.", 1 to "Good, thanks."))
        assertTrue(n.people.flatMap { it.points }.none { "Speaker" in it.text || "think" in it.text }, n.people.toString()); assertEquals("Speaker 2", n.tasks.single().ownerName)
    }
    @Test fun millionsStayWords() {
        assertEquals("we need $3 billion", Numbers.figures("we need three billion dollars")); assertEquals("between 2 to 4 billion", Numbers.figures("between two to four billion"))
        assertEquals("$150 million of it", Numbers.figures("150 million dollars of it")); assertEquals("$25,000", Numbers.figures("twenty five thousand dollars"))
    }
    @Test fun aNumberAfterAtIsNotAlwaysATime() {
        val d = Dates(LocalDateTime.of(2026, 12, 29, 10, 0))
        assertEquals(null, d.first("We're looking at one scenario for the summer.")); assertEquals(null, d.first("They are at five sites now."))
        assertEquals(15, d.first("Let's talk at three.")?.time?.hour); assertEquals(16, d.first("Call me at four and we'll see.")?.time?.hour)
    }

    /** The same numbers as NumPy and librosa give for this sound; from kaldi-native-fbank's own test. */
    @Test fun thePictureOfSoundIsTheOneTheModelKnows() {
        val x = FloatArray(1281) { (.1 * kotlin.math.cos(.031 * it) + .025 * kotlin.math.sin(.137 * it)).toFloat() }; x[0] += .3f; x[640] -= .2f
        val m = com.jubayed.baithak.core.speech.Mel().raw(x, 8); val want = listOf(0 to floatArrayOf(-7.6648445f, -7.6372275f, -6.3784108f, -4.1939735f), 1 to floatArrayOf(-7.3691812f, -9.5039988f, -11.0779839f, -8.8404980f), 3 to floatArrayOf(-7.3689537f, -9.3721800f, -12.4265671f, -10.1413660f), 7 to floatArrayOf(-7.2432251f, -9.3878937f, -16.6143456f, -16.6329727f))
        for ((t, w) in want) for ((i, b) in listOf(0, 17, 63, 127).withIndex()) assertEquals(w[i], m[b * 8 + t], 2e-3f)
    }

    @Test fun wordsAreFoundWhereTheModelLooked() {
        // Four pieces that look at steps 1, 1, 4 and 6; the third also glances back at the start.
        val rows = listOf(1, 1, 4, 6).mapIndexed { i, at -> FloatArray(8) { if (it == at) .6f else if (i == 2 && it == 0) .3f else .02f } }
        assertEquals(listOf(1, 1, 4, 6), com.jubayed.baithak.core.speech.Looks.path(rows).toList())
    }
}
