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
    val home = System.getenv("BAITHAK_LLAMA")?.let(::File) ?: File(com.jubayed.baithak.core.CallTool.local, "llama"); val sock = File.createTempFile("brain", ".sock").apply { delete() }; val out = File(a[2]).apply { mkdirs() }; val name = File(a[0]).name.substringBeforeLast('.')
    fun wire(f: File) = object : LlamaServer.Wire {
        private val c = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(f.path)) }
        override val input = Channels.newInputStream(c); override val output = Channels.newOutputStream(c); override fun close() = c.close()
    }
    // "ask": only what the model would be asked, a file for each question.
    val brain = if (a[0] == "-") null else if (a[0] == "ask") object : Brain { var n = 0; override val context = (System.getenv("CTX") ?: "8192").toInt(); override fun count(text: String) = text.length / 4; override fun close() = Unit
        override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { File(out, "ask-${n++}.json").writeText(Json.write(mapOf("system" to system, "user" to user, "grammar" to grammar, "most" to maxTokens))); return "{}" } } else if (a[0].startsWith("http")) held(a[0]) else if (a[0].endsWith(".litertlm")) { System.load(System.getenv("BAITHAK_LM") + "/libbaithak_lm.so"); LiteLm(File(a[0]), File(out, "cache"), false, a[1].toInt(), (System.getenv("CTX") ?: "8192").toInt()) { l -> System.err.println("LLM $l") } } else LlamaServer(File(home, "llama-server"), home, File(a[0]), sock, a[1].toInt(), (System.getenv("CTX") ?: "6144").toInt(), ::wire) { l -> if ("eval time" in l || "rror" in l) System.err.println("LLM $l") }
    for (p in a.drop(3)) {
        val lines = File(p).readLines(); val people = lines[0].drop(1).split('|')
        var said = lines.drop(1).map { it.split('\t') }.filter { it.size == 4 }.mapIndexed { n, (f, t, v, x) -> Utterance(n + 1, if (v == "0") Who.ME else Who.THEM, f.toLong(), t.toLong(), x, voice = v.toInt()) }
        val info = CallInfo(Fixtures.tuesday, "Team", group = true, voices = people.size, people = people.mapIndexed { i, n -> i + 1 to n }.filter { !it.second.startsWith("Speaker") }.toMap()); val t = System.nanoTime()
        // BAITHAK_MEND=1: misheard words are put right first, as the app does it with the bigger model.
        if (brain != null && System.getenv("BAITHAK_MEND") != null) { val f = Mend.find(brain, said); f.forEach { println("   $it") }; said = said.map { it.copy(text = Mend.put(it.text, f)) } }
        val draft = Engine(info).notes(said)
        val notes = if (brain == null) draft else { val raw = File(out, "$name.${File(p).nameWithoutExtension}.raw.txt").apply { writeText("") }
            // BAITHAK_SAID=folder of an earlier run: its answers to the parts are used again, to try what comes after them.
            val had = System.getenv("BAITHAK_SAID")?.let { File(it, raw.name) }?.takeIf { it.isFile }?.readText()?.split(CUT)?.filterTo(ArrayDeque()) { it.isNotBlank() } ?: ArrayDeque()
            Writer.write(object : Brain by brain { override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String = ((if (brain.free || "decisions" in grammar.orEmpty() || grammar == Scribe.TASKS) had.removeFirstOrNull() else null) ?: brain.answer(system, user, grammar, maxTokens, past, onText)).also { raw.appendText(it + CUT) } }, info, said, draft, emptyList(), name, soon = { n -> File(out, "$name.${File(p).nameWithoutExtension}.soon.txt").writeText(Fixtures.show(n)) }) }; val s = (System.nanoTime() - t) / 1e9
        val pid = ProcessHandle.current().children().toList().firstOrNull()?.pid()
        val mem = pid?.let { File("/proc/$it/status").readLines().filter { l -> l.startsWith("VmHWM") || l.startsWith("RssAnon") || l.startsWith("RssFile") }.joinToString { l -> l.substringBefore(':') + " " + l.filter(Char::isDigit).toLong() / 1024 + " MB" } }
        val head = "=== $name on ${File(p).name}: ${"%.0f".format(s)} s, told=${notes.told}, $mem"; println(head); File(out, "$name.${File(p).nameWithoutExtension}.txt").writeText(head + "\n" + Fixtures.show(notes)); File(out, "$name.${File(p).nameWithoutExtension}.kept.txt").writeText(com.jubayed.baithak.core.Saved.write(notes) + "\n" + notes.tasks.joinToString("\n") { t -> listOf(t.owner.name, t.ownerName ?: "", t.text, t.due?.let(com.jubayed.baithak.core.Saved::day) ?: "", t.agreed, t.from.joinToString(",")).joinToString("\t") } + "\n")
    }
    brain?.close()
}
/** Between two answers in a file of them. */
private const val CUT = "\n\n=====\n\n"

/** A model that another program holds, so that nothing has to be loaded to try a question: it is sent what is asked, and what was said before. */
private fun held(at: String) = object : Brain {
    override val context = (System.getenv("CTX") ?: "12288").toInt(); override val free = true; override fun count(text: String) = text.length / 3; override fun close() = Unit
    override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
        val c = java.net.URI(at).toURL().openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection; c.doOutput = true; c.outputStream.use { it.write(Json.write(mapOf("system" to system, "past" to past, "turns" to listOf(user), "most" to maxTokens, "flow" to true)).toByteArray()) }
        val s = StringBuilder(); c.inputStream.bufferedReader().use { r -> while (true) { val m = Json.read(r.readLine() ?: break) as Map<*, *>; val t = m["t"] as? String; if (t == null) System.err.println("LLM read ${m["read"]} at ${m["rps"]}/s, wrote ${m["wrote"]} at ${m["wps"]}/s, ${m["s"]} s") else { s.append(t); if (!onText(s.toString())) { System.err.println("LLM stopped after ${s.length} letters"); c.disconnect(); break } } } }; return s.toString()
    }
}
