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
    private val draft = Engine(info).notes(transcript)

    /** Says what it is told to, part by part. */
    private class Told(vararg val says: String, override val context: Int = 8192) : Brain {
        val asked = ArrayList<String>()
        override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, onText: (String) -> Boolean): String { asked += user; return says[minOf(asked.size - 1, says.size - 1)] }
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
        assertEquals(listOf("Database migration", "Server budget"), n.chapters.map { it.title }); assertEquals(listOf(f), n.chapters[1].points.single().from, "the model named the wrong line; the words say which it was"); assertEquals("The migration runs in two steps, on Thursday and Saturday night.", n.gist())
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
        val parts = Scribe(Told("{}", context = 4096), info, long, draft).split()
        assertTrue(parts.size in 8..40, "${parts.size} parts"); assertEquals(long.map { it.id }.toSet(), parts.flatten().map { it.id }.toSet())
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
