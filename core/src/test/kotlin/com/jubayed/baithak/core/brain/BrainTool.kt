package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.CallInfo
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Fixtures
import com.jubayed.baithak.core.Utterance
import com.jubayed.baithak.core.Who
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel

/** The notes that a language model writes of whole meetings, how long it takes and what it holds: BrainTool model.gguf threads out-folder meeting.tsv... Without a model ("-") the rules' own notes. */
fun main(a: Array<String>) {
    val home = System.getenv("BAITHAK_LLAMA")?.let(::File) ?: File(com.jubayed.baithak.core.CallTool.local, "llama"); val sock = File.createTempFile("brain", ".sock").apply { delete() }; val out = File(a[2]).apply { mkdirs() }; val name = File(a[0]).name.removeSuffix(".gguf")
    fun wire(f: File) = object : LlamaServer.Wire {
        private val c = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(f.path)) }
        override val input = Channels.newInputStream(c); override val output = Channels.newOutputStream(c); override fun close() = c.close()
    }
    val brain = if (a[0] == "-") null else LlamaServer(File(home, "llama-server"), home, File(a[0]), sock, a[1].toInt(), (System.getenv("CTX") ?: "6144").toInt(), ::wire) { l -> if ("eval time" in l || "rror" in l) System.err.println("LLM $l") }
    for (p in a.drop(3)) {
        val lines = File(p).readLines(); val people = lines[0].drop(1).split('|')
        val said = lines.drop(1).map { it.split('\t') }.filter { it.size == 4 }.mapIndexed { n, (f, t, v, x) -> Utterance(n + 1, if (v == "0") Who.ME else Who.THEM, f.toLong(), t.toLong(), x, voice = v.toInt()) }
        val info = CallInfo(Fixtures.tuesday, "Team", group = true, voices = people.size, people = people.mapIndexed { i, n -> i + 1 to n }.toMap()); val draft = Engine(info).notes(said); val t = System.nanoTime()
        val notes = if (brain == null) draft else { val raw = File(out, "$name.${File(p).nameWithoutExtension}.raw.txt").apply { writeText("") }; Scribe(object : Brain by brain { override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, onText: (String) -> Boolean): String = brain.answer(system, user, grammar, maxTokens, onText).also { raw.appendText(it + "\n\n") } }, info, said, draft).write(name) }; val s = (System.nanoTime() - t) / 1e9
        val pid = ProcessHandle.current().children().toList().firstOrNull()?.pid()
        val mem = pid?.let { File("/proc/$it/status").readLines().filter { l -> l.startsWith("VmHWM") || l.startsWith("RssAnon") || l.startsWith("RssFile") }.joinToString { l -> l.substringBefore(':') + " " + l.filter(Char::isDigit).toLong() / 1024 + " MB" } }
        val head = "=== $name on ${File(p).name}: ${"%.0f".format(s)} s, told=${notes.told}, $mem"; println(head); File(out, "$name.${File(p).nameWithoutExtension}.txt").writeText(head + "\n" + Fixtures.show(notes))
    }
    brain?.close()
}
