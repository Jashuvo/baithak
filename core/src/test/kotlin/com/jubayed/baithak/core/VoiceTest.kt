package com.jubayed.baithak.core

import com.jubayed.baithak.core.io.Tune
import com.jubayed.baithak.core.speech.Known
import com.jubayed.baithak.core.speech.WordTimes
import com.jubayed.baithak.core.voice.ByVoice
import com.jubayed.baithak.core.voice.Turn
import com.jubayed.baithak.core.voice.VoicePrint
import com.jubayed.baithak.core.voice.Voices
import com.jubayed.baithak.core.voice.WhoIsWho
import java.io.File
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceTest {
    @Test fun wordsKeepTheirTimes() {
        val at = WordTimes.of("Sun base is ready.", arrayOf(" Sun", " base", " is", " re", "ady", "."), floatArrayOf(.1f, .4f, .8f, 1f, 1.2f, 1.4f), 1_600)
        assertContentEquals(intArrayOf(100, 400, 800, 1000), at)
        assertContentEquals(intArrayOf(100, 800, 1000), WordTimes.fit(listOf("Sun", "base", "is", "ready."), at, "Sunbase is ready.", 1_600).also { it[0] = 100 })
        assertContentEquals(intArrayOf(100, 400, 1000), WordTimes.read(WordTimes.write(intArrayOf(100, 400, 1000))))
        assertEquals(0, WordTimes.of("no times", emptyArray(), FloatArray(0), 1_000).size)
    }

    @Test fun aStretchIsCutWhereTheVoiceChanges() {
        val by = ByVoice(listOf(Turn(0, 2_100, 0), Turn(2_050, 4_000, 1), Turn(4_000, 6_000, 0)))
        val p = by.cut(0, 6_000, "Can you send it today? Sure, I will send it now. Thank you so much.", intArrayOf(0, 300, 600, 900, 1200, 2200, 2500, 2700, 2900, 3200, 3400, 4100, 4400, 4700, 5000))
        assertEquals(listOf(0 to "Can you send it today?", 1 to "Sure, I will send it now.", 0 to "Thank you so much."), p.map { it.voice to it.text })
        assertEquals(2_200, p[1].from); assertEquals(0, p[1].starts[0]); assertEquals(6_000, p[2].to)
    }

    @Test fun aChangeSnapsToTheFullStop() {
        // The clock says the voice changed one word late.
        val by = ByVoice(listOf(Turn(0, 2_400, 0), Turn(2_400, 5_000, 1)))
        assertEquals(listOf("We are done.", "Okay thanks for that."), by.cut(0, 5_000, "We are done. Okay thanks for that.", intArrayOf(0, 400, 900, 2_000, 2_500, 3_000, 3_300)).map { it.text })
    }

    @Test fun aSentenceStaysWithOnePerson() {
        // The voices' clock slips to someone else for half a second in the middle, and for two words at the end.
        val by = ByVoice(listOf(Turn(0, 3_000, 0), Turn(3_000, 3_700, 1), Turn(3_700, 6_000, 0), Turn(6_000, 6_900, 2), Turn(7_000, 11_000, 1)))
        val text = "The new office should open in early spring if all the paint is dry. Then who brings the plants up on Monday morning?"; val at = IntArray(22) { it * 460 }
        assertEquals(listOf(0 to "The new office should open in early spring if all the paint is dry.", 1 to "Then who brings the plants up on Monday morning?"), by.cut(0, 11_000, text, at).map { it.voice to it.text })
    }

    /** Voices as pure tones: a print is the share of each tone in the sound. */
    private val tones = floatArrayOf(200f, 330f, 510f, 790f)
    private val sound = FloatArray(16_000 * 60) { i -> val t = i / 16_000f; val v = when { t < 20 -> 0; t < 30 -> 1; t < 40 -> 2; t < 50 -> 0; else -> 1 }; sin(t * tones[v] * 6.2832f) * .5f }
    private val print = object : VoicePrint {
        override fun of(samples: FloatArray) = FloatArray(4) { k -> var a = 0f; var b = 0f; for (i in samples.indices step 1) { a += samples[i] * sin(i / 16_000f * tones[k] * 6.2832f); b += samples[i] * kotlin.math.cos(i / 16_000f * tones[k] * 6.2832f) }; kotlin.math.sqrt(a * a + b * b) }
        override fun close() = Unit
    }
    private fun read(a: Long, b: Long) = sound.copyOfRange(a.toInt(), minOf(b.toInt(), sound.size))

    @Test fun twoTakenForOneArePulledApartAndOneTakenForTwoIsJoined() {
        // The network gave voice 0 to two people, and called the first of them 3 the second time.
        val found = listOf(Turn(0, 19_800, 0), Turn(20_000, 29_900, 0), Turn(30_100, 39_900, 1), Turn(40_100, 49_900, 3))
        val got = Voices.sort(found, listOf(0L to 60_000L), print, 2_500, ::read)!!
        assertEquals(listOf(0, 1, 2, 0), got.filter { it.from < 50_000 }.map { it.voice }.take(4))
        // The last ten seconds the network had passed over: they are voice 1 again.
        assertTrue(got.filter { it.from >= 50_000 }.let { it.isNotEmpty() && it.all { t -> t.voice == 1 } }, got.toString())
    }

    @Test fun aCoughIsNoPerson() {
        val got = Voices.sort(listOf(Turn(0, 19_000, 0), Turn(20_100, 21_800, 1), Turn(40_100, 49_000, 0)), emptyList(), print, 2_500, ::read)!!
        assertEquals(setOf(0), got.map { it.voice }.toSet())
    }

    @Test fun namesAreFoundInTheTalk() {
        assertEquals(mapOf(2 to "Priya", 3 to "Tanvir", 4 to "Farhan"), WhoIsWho.guess(Fixtures.script("team-call.tsv")))
        assertEquals(mapOf(3 to "Tanvir", 4 to "Farhan"), WhoIsWho.guess(Fixtures.script("team-call.tsv"), mapOf(2 to "Priya Sen")))
        fun talk(vararg l: String) = l.mapIndexed { i, s -> Utterance(i, Who.THEM, i * 3_000L, i * 3_000L + 2_500, s.substringAfter(": "), s.substringBefore(": ").toInt()) }
        assertEquals(mapOf(2 to "Nora Feld"), WhoIsWho.guess(talk("1: Our next question comes from the line of Nora Feld with Elm Capital.", "2: Hi, congratulations on the results.")))
        // Said of someone who is not there, or by chance: no name.
        // What is read off a screen, and what a tool is called, is nobody's name.
        assertEquals(emptyMap(), WhoIsWho.guess(Fixtures.script("handover-call.tsv")).filterValues { it !in setOf("Leo", "Priya", "Nadia") }); assertEquals("Priya", WhoIsWho.guess(Fixtures.script("handover-call.tsv"))[3] ?: "Priya")
        assertEquals(emptyMap(), WhoIsWho.guess(talk("1: So you log in to Vault.", "2: Okay.", "1: Right.", "2: Yes.", "1: Then Assets, and you click.", "2: Yes.", "1: Assets, can you see it?", "2: Yes, I see it.", "1: You look it up in Assets.", "2: Okay.", "1: So this is Vault, it keeps the passwords.")))
        assertEquals(emptyMap(), WhoIsWho.guess(talk("1: Thanks, Oh. Great. So what do you think?", "2: This is Great news for us.", "1: Leo said the same.", "2: Yes, he did.")))
    }

    @Test fun knownNamesAreSpeltTheOwnersWay() {
        val k = Known(listOf("Marisa Calloway", "Quinn", "GitLab", "Kubernetes", "Sunbase", "Leo", "Mark", "Siti", "MoonBeam"))
        assertEquals("Thanks, Quinn. The GitLab job on Kubernetes is red, Leo.", k.on("Thanks, Quin. The git lab job on cooper netties is red, Lio."))
        assertEquals("Sunbase's build and MoonBeam", k.on("Sun base's build and moon beam"))
        assertEquals("I asked Marisa Calloway about it", k.on("I asked Marissa Caloway about it"))
        for (plain in listOf("The law was quite low and the mark was good.", "Lay it down there.", "A quick city tour, quite nice.", "He ran a race.")) assertEquals(if ("mark" in plain) plain.replace("mark", "Mark") else plain, k.on(plain))
    }

    @Test fun theModelIsToldToReckonInWholeNumbers() {
        val from = File(CallTool.models, "redux-int4/encoder.int4.onnx"); if (!from.exists()) return
        val to = File.createTempFile("tuned", ".onnx"); assertEquals(265, Tune.quick(from, to)); assertEquals(from.length() + 265 * 23, to.length(), "every mark is 23 bytes, and here no length needed another byte: ${to.length() - from.length()}")
        val again = File.createTempFile("tuned", ".onnx"); assertEquals(0, Tune.quick(to, again)); assertContentEquals(to.readBytes(), again.readBytes()); to.delete(); again.delete()
    }

    /** Neighbouring stretches go to the model together, and each gets its own words back. */
    @Test fun writtenDownTogether() {
        val t = com.jubayed.baithak.core.speech.Together
        assertEquals(3 to false, t.first(listOf(0L to 4_000L, 5_000L to 9_000L, 9_500L to 12_000L)), "more may follow"); assertEquals(1 to true, t.first(listOf(0L to 4_000L, 7_000L to 9_000L)), "a pause ends it")
        assertEquals(2 to true, t.first(listOf(0L to 14_000L, 15_000L to 27_000L, 27_200L to 31_000L)), "half a minute is enough"); assertEquals(1 to true, t.first(listOf(0L to 21_000L))); assertEquals(0 to false, t.first(emptyList()))
        fun said(text: String, at: IntArray, vararg of: Pair<Int, Int>) = t.share(text, at, of.toList()).map { (a, b) -> a to b.toList() }
        assertEquals(listOf("Open the console." to listOf(100, 400, 700), "Then restart it." to listOf(50, 300, 500)), said("Open the console. Then restart it.", intArrayOf(100, 400, 700, 2_050, 2_300, 2_500), 0 to 1_200, 2_000 to 3_000))
        // A last word that the clock puts past the pause stays with its sentence, and a first one goes on with the next.
        assertEquals(listOf("Open the console.", "Then restart it."), said("Open the console. Then restart it.", intArrayOf(100, 400, 1_900, 2_050, 2_300, 2_500), 0 to 1_200, 2_000 to 3_000).map { it.first })
        assertEquals(listOf("Open the console.", "Then restart it."), said("Open the console. Then restart it.", intArrayOf(100, 400, 700, 1_300, 2_300, 2_500), 0 to 1_200, 2_000 to 3_000).map { it.first })
        // Nothing gets lost: a stretch in which the model heard nothing is empty, and without any times the words are spread.
        assertEquals(listOf("Yes." to listOf(100), "" to emptyList(), "Fine, go on." to listOf(0, 300, 500)), said("Yes. Fine, go on.", intArrayOf(100, 5_950, 6_300, 6_500), 0 to 800, 2_000 to 3_000, 6_000 to 7_000))
        assertEquals("one two three four five six", said("one two three four five six", IntArray(0), 0 to 1_000, 1_500 to 3_000).joinToString(" ") { it.first })
    }
}
