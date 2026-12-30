package com.jubayed.baithak.core.brain

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** A language model that answers one message at a time. */
interface Brain : Closeable {
    /**
     * [grammar] (GBNF) holds the answer to a shape, where the engine can do that. [past] is what was asked and answered
     * before in the same talk, by turns, which it does not have to read again. [onText] hears it grow; returning false stops it there.
     */
    fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String> = emptyList(), onText: (String) -> Boolean = { true }): String

    /** How many tokens [text] is, or a safe guess. */
    fun count(text: String): Int
    val context: Int
    /** Whether it answers as it likes, whatever [answer] is given as a grammar; its answers are then read with patience. */
    val free: Boolean get() = false
}

/**
 * llama.cpp's own server, run as a child process of the app and spoken to over a Unix socket in the app's
 * private folder: no port is opened and no other app can reach it. If the phone runs out of memory the
 * child dies, not the app, and the notes made by rules are already there.
 */
class LlamaServer(
    private val program: File, private val libraries: File, private val model: File, private val socket: File,
    private val threads: Int, override val context: Int,
    private val connect: (File) -> Wire,
    private val log: (String) -> Unit = {},
) : Brain {
    interface Wire : Closeable { val input: InputStream; val output: OutputStream }

    private var process: Process? = null
    /** The number of the program while it runs, or 0. Android has no better way to ask before version 14. */
    val pid: Int get() = process?.takeIf { it.isAlive }?.let { Regex("pid=(\\d+)").find(it.toString())?.groupValues?.get(1)?.toIntOrNull() } ?: 0
    @Volatile private var last = ""

    @Synchronized private fun running(): Process {
        process?.let { if (it.isAlive) return it }
        // What the model remembers of the call takes half the room when it is packed. A model of an odd shape refuses that, and runs without.
        // Gemma's small models remember so little that packing saves 23 MB, and reading takes half as long again.
        return try { start((if (small) listOf("-fa", "on") else PACKED) + thin()) } catch (e: Refused) { log("again, without packing"); start(emptyList()) }
    }
    /**
     * How the file is brought into memory. Read past the system's own store of files it takes only what the model
     * weighs, and not that twice. Gemma's small models carry large tables of which each word needs one row: those
     * stay on the storage, and the file is looked at in place.
     */
    private fun thin() = if (small) listOf("-lzm", "on") else listOf("-lm", "dio")
    private val small = Regex("gemma-?(4|3n)-?e\\d", RegexOption.IGNORE_CASE).containsMatchIn(model.name)
    private class Refused(m: String) : IOException(m)

    private fun start(more: List<String>): Process {
        socket.delete()
        val p = ProcessBuilder(listOf(
            program.path, "-m", model.path, "--host", socket.path, "-c", context.toString(), "-np", "1", "-t", threads.toString(), "-tb", threads.toString(),
            "-b", "512", "-ub", "256", "--cache-ram", "0", "--reasoning", "off", "--no-ui", "--no-slots", "--timeout", "3600",
        ) + more).redirectErrorStream(true).directory(socket.parentFile).apply { environment()["LD_LIBRARY_PATH"] = libraries.path; environment()["HOME"] = socket.parent }.start()
        process = p
        Thread({ runCatching { p.inputStream.bufferedReader().forEachLine { last = it; log(it) } } }, "llama-log").apply { isDaemon = true }.start()
        // A cold start reads the whole model from storage once.
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(180)
        while (System.nanoTime() < until) {
            if (!p.isAlive) throw Refused("The language model stopped as it started (${p.exitValue()}): $last")
            if (socket.exists()) try { if (call("GET", "/health", null).contains("ok")) return p } catch (_: IOException) { }
            Thread.sleep(150)
        }
        close(); throw IOException("The language model did not start in three minutes")
    }

    private companion object { val PACKED = listOf("-fa", "on", "-ctk", "q8_0", "-ctv", "q8_0") }

    override fun count(text: String): Int {
        running()
        val r = Json.read(call("POST", "/tokenize", Json.write(mapOf("content" to text)))) as? Map<*, *>
        return (r?.get("tokens") as? List<*>)?.size ?: (text.length / 2)
    }

    override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
        running()
        val body = Json.write(buildMap {
            put("messages", listOf(mapOf("role" to "system", "content" to system)) + (past + user).mapIndexed { i, t -> mapOf("role" to if (i % 2 == 0) "user" else "assistant", "content" to t) })
            put("temperature", 0.2); put("seed", 7); put("top_p", 0.9); put("repeat_penalty", 1.05); put("max_tokens", maxTokens); put("stream", true); put("cache_prompt", true)
            if (grammar != null) put("grammar", grammar)
        })
        val out = StringBuilder()
        connect(socket).use { w ->
            send(w, "POST", "/v1/chat/completions", body)
            val input = BufferedInputStream(w.input); val (status, chunked) = head(input)
            if (status != 200) throw IOException("The language model answered $status: ${rest(input, chunked).take(300)}")
            val lines = Lines(if (chunked) Chunks(input) else input)
            while (true) {
                val l = lines.next() ?: break
                if (!l.startsWith("data:")) continue
                val d = l.substring(5).trim()
                if (d == "[DONE]") break
                val m = Json.read(d) as? Map<*, *> ?: continue
                (m["error"] as? Map<*, *>)?.let { throw IOException("The language model failed: ${it["message"]}") }
                val delta = ((m["choices"] as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("delta") as? Map<*, *>
                val t = delta?.get("content") as? String ?: continue
                out.append(t)
                if (!onText(out.toString())) break
            }
        }
        return out.toString()
    }

    private fun call(method: String, path: String, body: String?): String = connect(socket).use { w ->
        send(w, method, path, body)
        val input = BufferedInputStream(w.input); val (status, chunked) = head(input); val text = rest(input, chunked)
        if (status != 200) throw IOException("$path answered $status")
        text
    }

    private var length = -1

    private fun send(w: Wire, method: String, path: String, body: String?) {
        val b = body?.toByteArray() ?: ByteArray(0)
        w.output.write("$method $path HTTP/1.1\r\nHost: local\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\n\r\n".toByteArray()); w.output.write(b); w.output.flush()
    }

    private fun head(input: InputStream): Pair<Int, Boolean> {
        val lines = Lines(input); val status = lines.next()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: throw IOException("The language model hung up")
        var chunked = false; length = -1
        while (true) { val l = lines.next() ?: break; if (l.isEmpty()) break; val low = l.lowercase(); if (low.startsWith("transfer-encoding:") && "chunked" in low) chunked = true; if (low.startsWith("content-length:")) length = low.substringAfter(':').trim().toIntOrNull() ?: -1 }
        return status to chunked
    }

    private fun rest(input: InputStream, chunked: Boolean): String {
        if (chunked) return Chunks(input).readBytes().decodeToString()
        if (length < 0) return input.readBytes().decodeToString()
        val b = ByteArray(length); var n = 0
        while (n < length) { val k = input.read(b, n, length - n); if (k < 0) break; n += k }
        return b.decodeToString(0, n)
    }

    /** Reads a line at a time, straight from the stream, so nothing past the line is taken. */
    private class Lines(private val input: InputStream) {
        fun next(): String? {
            val b = java.io.ByteArrayOutputStream(); var any = false
            while (true) { val c = input.read(); if (c < 0) return if (any) b.toString("UTF-8") else null; any = true; if (c == '\n'.code) return b.toString("UTF-8").removeSuffix("\r"); b.write(c) }
        }
    }

    private class Chunks(private val input: InputStream) : InputStream() {
        private var left = 0; private var done = false
        override fun read(): Int {
            if (done) return -1
            if (left == 0) { var l = Lines(input).next() ?: return -1; if (l.isEmpty()) l = Lines(input).next() ?: return -1; left = l.substringBefore(';').trim().toInt(16); if (left == 0) { done = true; return -1 } }
            left--; return input.read()
        }
    }

    @Synchronized override fun close() {
        process?.let { p -> p.destroy(); if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly() }
        process = null; socket.delete()
    }
}
