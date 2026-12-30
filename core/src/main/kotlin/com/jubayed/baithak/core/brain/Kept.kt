package com.jubayed.baithak.core.brain

import java.io.File
import java.security.MessageDigest

/**
 * A model that writes down every answer it has finished. The same question about the same call gets the same answer from
 * [folder], so when the phone stops the work in the middle of a long call it goes on where it was, and does
 * not begin again. An answer that ended because it went round in a circle is a finished one.
 */
class Kept(private val brain: Brain, private val folder: File, private val name: String) : Brain by brain {
    /** How many answers are there: whether the work gets any further. */
    val count: Int get() = folder.listFiles()?.count { it.name.endsWith(END) } ?: 0

    override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
        val key = MessageDigest.getInstance("SHA-256").digest((listOf(name, system, user, grammar ?: "", "$maxTokens") + past).joinToString("\u0000").toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        val f = File(folder, key + END); if (f.exists()) return f.readText().also { onText(it) }
        var whole = true; val a = brain.answer(system, user, grammar, maxTokens, past) { t -> onText(t).also { if (!it && Writer.circle(t) < 0) whole = false } }
        if (whole && a.isNotBlank()) { folder.mkdirs(); val part = File(folder, "$key.part"); part.writeText(a); part.renameTo(f) }
        return a
    }
    private companion object { const val END = ".said" }
}
