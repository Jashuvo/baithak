package com.jubayed.baithak.core

import java.io.File
import java.time.LocalDateTime

/** The written meetings in testdata/meetings, as the transcript a perfect recognizer would give. */
object Fixtures {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "testdata/meetings").isDirectory }
    val tuesday: LocalDateTime = LocalDateTime.of(2026, 12, 29, 10, 0)

    /** A transcript as saved by tools: who, start and end in milliseconds, text. */
    fun saved(path: String): List<Utterance> = File(path).readLines().filter { it.isNotBlank() }.mapIndexed { i, l -> l.split('\t').let { Utterance(i, if (it[0] == "me") Who.ME else Who.THEM, it[1].toLong(), it[2].toLong(), it[3]) } }

    fun script(name: String): List<Utterance> {
        var t = 1_000L
        return File(root, "testdata/meetings/$name").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.mapIndexed { i, l ->
            val (who, said) = l.split('\t'); val text = said.removePrefix("+"); val len = 400L + text.length * 65L
            Utterance(i, if (who == "me") Who.ME else Who.THEM, t, t + len, text, who.toIntOrNull() ?: if (who == "me") 0 else 1).also { t += len + 500 }
        }
    }

    fun show(n: CallNotes): String = buildString {
        appendLine("# ${n.title}"); n.overview.forEach { appendLine("  ~ ${it.text}") }
        if (n.needs.isNotEmpty()) { appendLine("BEFORE YOU START"); n.needs.forEach { appendLine("  - ${it.text}  ${it.from}") } }
        if (n.tools.isNotEmpty()) { appendLine("TOOLS"); n.tools.forEach { appendLine("  - ${it.name} | ${it.where} | ${it.use}") } }
        if (n.steps.isNotEmpty()) { appendLine("STEPS"); n.steps.forEachIndexed { i, s -> appendLine("  ${i + 1}. ${s.title}"); s.does.forEach { appendLine("      . ${it.text}  ${it.from}") }; s.mind.forEach { appendLine("      ! ${it.text}  ${it.from}") } } }
        if (n.troubles.isNotEmpty()) { appendLine("TROUBLES"); n.troubles.forEach { appendLine("  - ${it.sees} | ${it.does}") } }
        if (n.topics.isNotEmpty()) { appendLine("TOPICS"); n.topics.forEach { t -> appendLine("  * ${t.title} (${t.ms / 60_000 + 1} min)"); if (t.result.isNotEmpty()) appendLine("      > ${t.result}"); t.points.forEach { appendLine("      . ${it.text}  ${it.from}") } } }
        appendLine("TASKS"); n.tasks.forEach { appendLine("  [${it.ownerName ?: it.owner}${if (it.agreed) "" else "?"}] ${it.text}  <${it.due?.date ?: ""} ${it.due?.time ?: ""}|${it.due?.said ?: ""}>") }
        appendLine("DECISIONS"); n.decisions.forEach { appendLine("  - ${it.text} <${it.on?.date ?: ""} ${it.on?.time ?: ""}>") }
        appendLine("QUESTIONS"); n.questions.forEach { appendLine("  - ${it.text}") }
        appendLine("FACTS"); n.facts.forEach { appendLine("  - ${it.text} <${it.on?.date ?: ""} ${it.on?.time ?: ""}>") }
        appendLine("RISKS"); n.risks.forEach { appendLine("  - ${it.text}") }
        appendLine("PEOPLE"); n.people.forEach { p -> appendLine("  voice ${p.voice}, ${p.ms / 1000} s"); p.points.forEach { appendLine("      . ${it.text}") } }
        appendLine("CHAPTERS"); n.chapters.forEach { c -> appendLine("  ${c.fromMs / 1000}s ${c.title}"); c.points.forEach { appendLine("      . ${it.text}") } }
    }
}
