package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.CallInfo
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Fixtures
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.gist
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BrainTest {
    private val info = CallInfo(Fixtures.tuesday, "Nadia Rahman")
    private val transcript = Fixtures.script("release-call.tsv")
    /** The question of a part, whatever number of topics it asks for. */
    private object PARTS { operator fun contains(g: String) = "decisions" in g }
    private val TOWNS = listOf("Dhaka", "Sylhet", "Khulna", "Rajshahi", "Barishal", "Cumilla")
    private val draft = Engine(info).notes(transcript)

    /** Says what it is told to, part by part. */
    private class Told(vararg val says: String, override val context: Int = 8192) : Brain {
        val asked = ArrayList<String>()
        override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { asked += user; return says[minOf(asked.size - 1, says.size - 1)] }
        override fun count(text: String) = text.length / 4
        override fun close() {}
    }

    private fun id(words: String) = transcript.first { it.text.contains(words) }.id

    @Test fun nothingMadeUpGetsIn() {
        val check = Check(transcript, info)
        assertTrue(check.holds("The certificate for the mobile gateway expires on January 5.".replace(" 5", " the fifth"), listOf(id("certificate"))))
        assertFalse(check.holds("Finance approved $25,500 for the servers.", listOf(id("eighteen thousand"))), "a figure nobody said")
        assertTrue(check.holds("Finance approved $18,000 for the new servers.", listOf(id("eighteen thousand"))))
        assertFalse(check.holds("You will send the contract to Michael.", listOf(id("runbook"))), "a name nobody said")
        assertFalse(check.holds("Hire two designers and open an office in Dubai.", listOf(id("runbook"))), "a job nobody spoke of")
        assertFalse(check.holds("Finance approved $18,000 for the new servers.", listOf(id("can you hear me okay") + 1)), "said, but not there")
    }

    @Test fun theModelsWordsAndTheRulesFacts() {
        val r = id("write the runbook"); val c = id("certificate"); val f = id("eighteen thousand")
        val brain = Told(
            """{"topics": [{"title": "Database migration", "points": [{"text": "The migration is split into two steps to fit the two hour window.", "lines": [6]}]}, {"title": "Server budget", "points": [{"text": "Finance approved ${'$'}18,000 of the 25,000 asked for.", "lines": [1]}, {"text": "The office moves to Dubai in June.", "lines": [$f]}]}],
               "decisions": [{"text": "Go with four servers for now.", "lines": [${f + 2}]}],
               "questions": [{"text": "Who renews the mobile gateway certificate?", "lines": [${c + 1}]}]}""",
            """{"tasks": [{"who": "them", "text": "Write the runbook for both migration steps and send it to Nadia by Wednesday", "due": "Wednesday", "lines": [$r]}, {"who": "Michael", "text": "Renew the certificate", "due": "", "lines": [$c]}, {"who": "Nadia", "text": "Forward the approval email for the servers", "due": "", "lines": [${id("approval email")}]}, {"who": "you", "text": "Agree on the plan for the weekend release", "due": "Saturday", "lines": [6]}, {"who": "you", "text": "Hear Nadia okay in the call", "due": "", "lines": [${id("can you hear me okay")}]}]}""",
            """{"title": "Weekend release and server budget", "gist": {"text": "The migration runs in two steps, on Thursday and Saturday night.", "lines": [6]}, "summary": [{"text": "The team hired 40 people.", "lines": [6]}, {"text": "Finance approved $18,000 for the new servers instead of the 25,000 we asked for. The client demo was moved to Tuesday at 11. It will show the new dashboard.", "lines": [17, 26]}]}""",
        )
        val n = Scribe(brain, info, transcript, draft).write("test")
        assertEquals("Weekend release and server budget", n.title)
        assertEquals(listOf("The migration runs in two steps, on Thursday and Saturday night.", "Finance approved ${'$'}18,000 for the new servers instead of the 25,000 we asked for.", "The client demo was moved to Tuesday at 11. It will show the new dashboard."), n.overview.map { it.text }, "one thought a line, and nothing nobody said")
        val book = n.tasks.first { it.text.contains("runbook for both migration steps") }
        assertEquals(Owner.ME, book.owner, "the model gave it to the wrong side; the channel knows better")
        assertEquals(30, book.due?.date?.dayOfMonth); assertEquals("Write the runbook for both migration steps and send it to Nadia", book.text, "the day stands under it already")
        assertTrue(n.tasks.none { it.ownerName == "Michael" }, "a person nobody named")
        assertEquals(29, n.tasks.first { it.text.contains("approval email") }.due?.date?.dayOfMonth, "the rules knew the day"); assertTrue(n.tasks.none { "Agree" in it.text || "Hear" in it.text }, "what is only talk, and what nobody promised, is no to-do: ${n.tasks}"); assertTrue(n.tasks.any { "login page" in it.text }, "a promise with a day stays"); assertTrue(n.tasks.none { it.text == "Add it to the runbook" }, "what cannot be understood by itself does not")
        assertEquals(listOf("Database migration", "Server budget"), n.chapters.map { it.title }); assertEquals(listOf(f), n.chapters[1].points.single().from, "the model named the wrong line; the words say which it was"); assertEquals(n.title, n.gist()); assertEquals("The migration runs in two steps, on Thursday and Saturday night.", n.copy(title = "").gist())
        assertEquals(1, n.decisions.count { it.text.contains("4 servers") || it.text.contains("four servers") }, n.decisions.toString())
        assertEquals(1, n.questions.count { it.text.contains("renew") }, n.questions.toString())
    }


    @Test fun aModelThatTalksNonsenseChangesNothing() {
        for (s in listOf("", "I am sorry, I cannot do that.", "{\"topics\": [", "{\"topics\": [{\"title\": \"abc\", \"points\": [{\"text\": \"x\", \"lines\": [999]}]}]}")) assertEquals(draft, Scribe(Told(s), info, transcript, draft).write("test"))
        assertEquals(draft, Scribe(Told("{}"), info, transcript, draft).write("test") { false }, "stopped by hand")
    }

    /** A weak model says the same empty thing over and over: the notes made by rules are better than that. */
    @Test fun aModelThatRepeatsItselfChangesNothing() {
        val id = transcript.first { it.text.length > 40 }.id; val item = "{\"text\": \"The call with ${info.them}\", \"lines\": [$id]}"; val s = "{\"title\": \"The call\", \"topics\": [{\"title\": \"The call\", \"points\": [$item, $item]}], \"gist\": $item, \"summary\": [$item, $item, $item]}"
        assertEquals(draft, Scribe(Told(s), info, transcript, draft).write("test"))
    }

    @Test fun longCallsAreReadInParts() {
        val long = (0 until 40).flatMap { k -> transcript.map { it.copy(id = it.id + k * transcript.size) } }
        val s = Scribe(Told("{}", context = 4096), info, long, draft); val parts = s.split()
        assertTrue(parts.size in 8..40, "${parts.size} parts"); assertEquals(s.talk.flatMap { it.ids }.toSet(), parts.flatten().flatMap { it.ids }.toSet()); assertTrue(s.talk.sumOf { it.ids.size } > long.size * .7)
    }

    /** A meeting of an hour, told in parts: what belongs together comes together, with what came of it, and nothing is lost on the way. */
    @Test fun aLongCallIsSortedIntoItsMainTopics() {
        val n = transcript.size; val long = (0 until 6).flatMap { k -> transcript.map { it.copy(id = it.id + k * n, startMs = it.startMs + k * 600_000L, endMs = it.endMs + k * 600_000L, text = it.text + if ("certificate" in it.text || "eighteen" in it.text) " That is for ${TOWNS[k]}." else "") } }
        val asked = ArrayList<String>(); val soon = ArrayList<com.jubayed.baithak.core.CallNotes>()
        val brain = object : Brain {
            override val context = 4_600; override fun count(text: String) = text.length / 4; override fun close() = Unit
            override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
                asked += grammar!!; val at = Regex("\\[(\\d+)] ").findAll(user).map { it.groupValues[1].toInt() }.toList()
                return when (grammar) {
                    in PARTS -> { val here = Regex("That is for (\\w+)").findAll(user).map { it.groupValues[1] }.distinct().toList(); fun line(what: String, town: String) = long.first { what in it.text && town in it.text }.id
                        here.filter { t -> listOf("certificate", "eighteen").all { w -> line(w, t) in at } }.joinToString(prefix = "{\"topics\": [", postfix = "], \"decisions\": [], \"questions\": []}") { t -> """{"title": "$t servers", "points": [{"text": "Finance approved ${'$'}18,000 in $t.", "lines": [${line("eighteen", t)}]}, {"text": "The team asked for 25,000 for $t.", "lines": [${line("eighteen", t)}]}], "result": "Finance approved ${'$'}18,000 in $t."}, {"title": "$t certificate", "points": [{"text": "The certificate in $t expires in January.", "lines": [${line("certificate", t)}]}], "result": "They discussed the certificate."}""" } }
                    Scribe.TASKS -> """{"tasks": []}"""
                    Scribe.JOINED -> { val k = Regex("(\\d+)\\. Finance").find(user)?.groupValues?.get(1) ?: "1"; assertTrue("In the end: Finance approved" in user, user.take(600)); """{"title": "New servers", "keep": [$k], "result": "Finance approved ${'$'}18,000, so there will be four servers for now."}""" }
                    else -> """{"title": "Servers and the certificate", "gist": {"text": "Finance approved ${'$'}18,000 for four servers.", "lines": [${at.first()}]}, "summary": [{"text": "The certificate of the mobile gateway expires in January.", "lines": [${at.first()}]}]}"""
                }
            }
        }
        val x = Scribe(brain, info, long, Engine(info).notes(long)).write("test", soon = { soon += it })
        val parts = asked.count { it in PARTS }; assertTrue(parts > 2, "$parts parts"); assertTrue(asked.count { it == Scribe.JOINED } > 0); assertEquals(parts - 1, soon.size); assertTrue(soon.all { it.topics.isNotEmpty() && it.told }, "something to read after every part")
        assertEquals(Subjects.many(12), x.topics.size, "${x.topics.map { it.title }}"); val t = x.topics.first { it.title == "New servers" }; assertEquals("Finance approved ${'$'}18,000, so there will be 4 servers for now.", t.result); assertTrue(t.points.size >= 2 && t.points.any { "18,000" in it.text } && t.points.any { "certificate" in it.text }, "${t.points}"); assertTrue(x.topics.all { it.result.isEmpty() || "discussed" !in it.result }); assertTrue(x.topics.sumOf { it.ms } > long.last().endMs * .8, "every minute belongs to a topic")
        val back = com.jubayed.baithak.core.Saved.read(com.jubayed.baithak.core.Saved.write(x), x.tasks); assertEquals(x.topics, back.topics)
    }

    /** The words of the talk tell where a subject ends, also when it is taken up in stretches of very different length. */
    @Test fun aLongCallIsDividedWhereTheWordsChange() {
        val money = "budget finance server price approve quote invoice".split(' '); val app = "login screen crash tester build release bug".split(' '); val trip = "flight hotel visa airport passport ticket suitcase".split(' '); val r = java.util.Random(3); fun talk(of: List<String>) = List(40) { if (r.nextInt(3) == 0) "week" else of[r.nextInt(of.size)] }
        val l = List(7) { talk(money) } + List(3) { talk(app) } + List(6) { talk(trip) } + List(4) { talk(money) }
        assertEquals(listOf(0..6, 7..9, 10..15, 16..19), Subjects.divide(l, 4)); assertEquals(3, Subjects.divide(l.take(3)).size, "a short call stays as it is"); assertEquals(listOf(0..0, 1..1), Subjects.divide(listOf(emptyList(), emptyList()))); assertEquals(5, Subjects.divide(List(9) { emptyList() }).size); assertTrue(Subjects.many(37) in 7..9 && Subjects.many(200) == 10)
    }

    /** A sentence that ran into the limit on its length is left out, not shown in half. */
    @Test fun noSentenceEndsInItsMiddle() {
        val long = "Finance approved ${'$'}18,000 for the servers and not the full 25,000 that was asked for. The certificate for the mobile gateway expires in January. The rollback test is on Thursday afternoon at three, because everybody is at the workshop on Friday. You will write the runbook for both"; assertTrue(long.length in 250..320)
        val x = Scribe(Told("""{"topics": [{"title": "Server budget", "points": [{"text": "$long", "lines": [${id("eighteen thousand")}]}, {"text": "The certificate for the mobile gateway expires in January.", "lines": [${id("certificate")}]}], "result": "$long"}], "decisions": [], "questions": []}""", """{"tasks": []}""", """{"title": "Servers", "gist": {"text": "$long", "lines": [${id("eighteen thousand")}]}, "summary": []}"""), info, transcript, draft).write("t")
        assertTrue((x.overview.map { it.text } + x.topics.map { it.result }).none { "runbook for both" in it }, "${x.overview} ${x.topics}"); assertTrue(x.topics[0].result.endsWith("on Friday."), x.topics[0].result)
    }

    /** What is noted is the thing, not that somebody said it; who wants something or is against it stays. */
    @Test fun aNoteSaysTheThingItself() {
        fun title(said: String): String { val x = Scribe(Told("""{"topics": [{"title": "Disk space", "points": [{"text": "$said", "lines": [${id("eighteen thousand")}]}, {"text": "The certificate for the mobile gateway expires in January.", "lines": [${id("certificate")}]}], "result": ""}], "decisions": [], "questions": []}""", """{"tasks": []}""", """{"title": "Servers", "gist": {"text": "Finance approved ${'$'}18,000 for the servers.", "lines": [1]}, "summary": []}"""), info, transcript, draft).write("t"); return x.topics.firstOrNull()?.points?.firstOrNull()?.text ?: "nothing" }
        assertEquals("Finance approved not the full 25,000 for the servers.", title("It was noted that Finance approved not the full 25,000 for the servers.")); assertEquals("The full 25,000 for the servers was not approved by Finance.", title("Nadia mentioned that the full 25,000 for the servers was not approved by Finance."))
        assertEquals("Nadia wants the full 25,000 for the servers approved.", title("Nadia wants the full 25,000 for the servers approved.")); assertTrue(title("Nadia said that they want the full 25,000 for the servers approved.").startsWith("Nadia said that they"))
    }

    /** Whoever says only "yeah" adds nothing, unless it answers a question; and one person's sentences in a row are one line. */
    @Test fun theTalkIsReadWithoutTheNods() {
        fun u(i: Int, v: Int, t: String) = com.jubayed.baithak.core.Utterance(i, if (v == 0) com.jubayed.baithak.core.Who.ME else com.jubayed.baithak.core.Who.THEM, i * 4_000L, i * 4_000L + 3_000, t)
        val l = listOf(u(1, 1, "The build is broken since Monday."), u(2, 0, "Yeah."), u(3, 1, "It fails on the login test."), u(4, 0, "Okay. Right."), u(5, 1, "Can you look at it today?"), u(6, 0, "Yes."), u(7, 0, "I will do it after lunch."))
        val s = Scribe(Told("{}"), info, l, Engine(info).notes(l)); assertEquals(listOf(listOf(1, 3, 5), listOf(6, 7)), s.talk.map { it.ids }); assertEquals("The build is broken since Monday. It fails on the login test. Can you look at it today?", s.talk[0].text)
    }

    /** The phone stops the app in the middle of a long call. The next time only what was not said yet is asked. */
    @Test fun aStoppedCallGoesOnWhereItWas() {
        val home = kotlin.io.path.createTempDirectory("kept").toFile(); val long = (0 until 30).flatMap { k -> transcript.map { it.copy(id = it.id + k * transcript.size) } }; var said = 0; var last = Int.MAX_VALUE
        val inner = object : Brain { override val context = 4_600; override fun count(text: String) = 0; override fun close() = Unit; override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { if (said >= last) throw java.io.IOException("stopped"); said++; return if ("decisions" in grammar.orEmpty()) "{\"topics\": [{\"title\": \"Server budget\", \"points\": [{\"text\": \"Finance approved the servers.\", \"lines\": [${Regex("\\[(\\d+)] ").find(user)!!.groupValues[1]}]}], \"result\": \"\"}]}" else "{}" } }
        val d = Engine(info).notes(long); Scribe(Kept(inner, home, "m"), info, long, d).write("m"); val all = said; assertTrue(all > 6, "$all"); home.deleteRecursively(); said = 0; last = 5
        kotlin.test.assertFailsWith<java.io.IOException> { Scribe(Kept(inner, home, "m"), info, long, d).write("m") }; assertEquals(5, Kept(inner, home, "m").count); last = Int.MAX_VALUE; said = 0
        Scribe(Kept(inner, home, "m"), info, long, d).write("m"); assertEquals(all - 5, said, "asked only for the rest"); home.deleteRecursively()
    }

    @Test fun anAnswerCutShortIsStillRead() {
        val m = Json.readCut("""{"points": [{"text": "One \"a\"", "lines": [1, 2]}, {"text": "Two, and th""") as Map<*, *>
        assertEquals(1, (m["points"] as List<*>).size)
        assertEquals("a\n\"ব\"\\", Json.read(Json.write("a\n\"ব\"\\")))
    }

    /** llama.cpp itself, with a model of random numbers: its words mean nothing, but the grammar must still give notes that can be read. */
    @Test fun theRealRunner() {
        val home = System.getenv("BAITHAK_LLAMA")?.let(::File) ?: File(com.jubayed.baithak.core.CallTool.local, "llama"); val model = File(com.jubayed.baithak.core.CallTool.native, "tiny.gguf")
        if (!File(home, "llama-server").exists() || !model.exists()) { println("skipped: no llama.cpp here"); return }
        val dir = File("/tmp/bk${ProcessHandle.current().pid()}").apply { mkdirs() }; val said = ArrayList<String>()
        val s = LlamaServer(File(home, "llama-server"), home, model, File(dir, "l.sock"), 2, 4096, ::wire) { said += it }
        s.use {
            assertTrue(it.count("Hello there, this is a test.") in 5..12)
            var steps = 0
            val a = it.answer("You write notes.", "Write the notes.", Scribe.GRAMMAR, 600) { steps++; true }
            assertNotNull(Json.readCut(a) ?: "cut before one item was whole", a.take(200)); assertTrue(a.startsWith("{\"topics\": [") && steps > 5, a.take(80))
            val b = it.answer("You write notes.", "Go on.", Scribe.WHOLE, 400) { t -> t.length < 60 }
            assertTrue(b.length in 60..90, "stopped at ${b.length}")
        }
        assertFalse(File(dir, "l.sock").exists()); dir.deleteRecursively()
        assertTrue(said.none { it.contains("error: invalid argument") }, said.joinToString("\n"))
    }

    companion object {
        fun wire(f: File) = object : LlamaServer.Wire {
            private val c = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(f.path)) }
            override val input = Channels.newInputStream(c); override val output = Channels.newOutputStream(c)
            override fun close() = c.close()
        }
    }
}
