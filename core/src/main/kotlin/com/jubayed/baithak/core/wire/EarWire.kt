package com.jubayed.baithak.core.wire

import com.jubayed.baithak.core.brain.Json
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/**
 * How the app and its helper talk: over 127.0.0.1, the one way Android lets these two reach each other. Any app on
 * the phone can knock on that door, so each side first proves that it knows a secret that only the two of them
 * share, and neither says it aloud.
 */
object EarWire {
    const val VERSION = 5
    /** Tried in order from the number the app picked, in case another program holds it. */
    const val TRIES = 8
    private const val HELLO = 0x42744831
    private val here: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

    private fun proof(secret: ByteArray, side: String, a: ByteArray, b: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(secret, "HmacSHA256")); update(side.toByteArray()); update(a); update(b); doFinal() }

    /** One conversation. */
    class Talk internal constructor(private val s: Socket) : Closeable {
        val input = DataInputStream(s.inputStream.buffered(1 shl 16)); val output = DataOutputStream(s.outputStream.buffered(1 shl 16))
        fun wait(ms: Int) { s.soTimeout = ms }
        fun say(line: String) { val b = line.toByteArray(); output.writeInt(b.size); output.write(b); output.flush() }
        fun hear(): String { val n = input.readInt(); if (n !in 0..(1 shl 20)) throw IOException("not the helper's answer"); return String(ByteArray(n).also(input::readFully)) }
        override fun close() { runCatching { s.close() } }
    }

    /** From the app: finds the helper, or null when none is running that knows the secret. */
    fun dial(port: Int, secret: ByteArray, timeoutMs: Int = 1_500): Talk? {
        for (p in port until port + TRIES) {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(here, p), 400); s.soTimeout = timeoutMs; s.tcpNoDelay = true
                val t = Talk(s); val mine = ByteArray(16).also(SecureRandom()::nextBytes); val theirs = ByteArray(16); val said = ByteArray(32)
                t.output.writeInt(HELLO); t.output.write(mine); t.output.flush()
                t.input.readFully(theirs); t.input.readFully(said)
                if (!MessageDigest.isEqual(said, proof(secret, "ear", mine, theirs))) { s.close(); continue }
                t.output.write(proof(secret, "app", mine, theirs)); t.output.flush()
                return t
            } catch (e: IOException) { runCatching { s.close() } }
        }
        return null
    }

    /** The helper's side: listens, checks, and hands each proven conversation to [answer] on a thread of its own. */
    class Door(port: Int, private val secret: ByteArray, private val answer: (Talk) -> Unit) : Closeable {
        private val door: ServerSocket = (port until port + TRIES).firstNotNullOfOrNull { p -> runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(here, p), 16) } }.getOrNull() } ?: throw IOException("no free port from $port")
        val port get() = door.localPort

        fun serve() { while (!door.isClosed) { val s = try { door.accept() } catch (e: IOException) { break }; thread(isDaemon = true, name = "talk") { s.use(::one) } } }

        private fun one(s: Socket) {
            try {
                s.soTimeout = 3_000; s.tcpNoDelay = true
                val t = Talk(s); if (t.input.readInt() != HELLO) return
                val theirs = ByteArray(16); t.input.readFully(theirs); val mine = ByteArray(16).also(SecureRandom()::nextBytes)
                t.output.write(mine); t.output.write(proof(secret, "ear", theirs, mine)); t.output.flush()
                val said = ByteArray(32); t.input.readFully(said)
                if (!MessageDigest.isEqual(said, proof(secret, "app", theirs, mine))) return
                t.wait(0); answer(t)
            } catch (_: IOException) { }
        }
        override fun close() = door.close()
    }
}

/** What the helper keeps and tells: its calls, and the few things it can be asked to do. */
class EarDesk(private val root: java.io.File, private val phone: Phone) {
    /** The part of the helper that touches the phone. */
    interface Phone {
        /** Whether Android lets it copy the other side's sound; if not, why. */
        val trouble: String?
        val hasMic: Boolean
        /** Why the phone's own calls cannot be heard, once that was tried. */
        val phoneTrouble: String? get() = null
        fun quit()
    }

    private val calls = Spool.left(root).associateByTo(LinkedHashMap()) { it.id }
    @Volatile var auto = AUTO
    /** What the owner said about single apps. */
    @Volatile var rules: Map<String, String> = emptyMap()
    /** The call going on now: heard, or only noticed and waiting for the owner's yes. */
    @Volatile var now: Spool? = null; private set
    @Volatile var asking: Asked? = null
    @Volatile var paused = false; private set
    /** Frames of the present call that were heard while paused and thrown away. */
    @Volatile var lost = false; private set

    /** [after]: the part of this call that was already noted, when the owner stopped it and may want to go on. [fresh]: an app that nobody has said anything about yet. */
    class Asked(val app: String, val began: Long, val after: String? = null, val fresh: Boolean = false) { @Volatile var yes = false }

    @Synchronized fun begin(app: String, began: Long, after: String? = null): Spool { now?.end(); paused = false; lost = false; var id = java.lang.Long.toString(began, 36); while (id in calls) id += "a"; return Spool.start(root, id, app, began, after).also { calls[id] = it; now = it } }
    @Synchronized fun finish() { now?.end(); now = null; asking = null; paused = false }

    @Synchronized fun discard(id: String) { val c = calls.remove(id) ?: return; if (c === now) now = null; c.delete() }

    /** Sound of the present call, from the capture. Paused, it is replaced with silence here, before it touches the disk. */
    fun sound(stereo: ShortArray, n: Int) { val s = now ?: return; if (paused) stereo.fill(0, 0, n * 2); if (!s.append(stereo, n) && !s.ended) lost = true }

    @Synchronized private fun state(): String = Json.write(mapOf(
        "v" to EarWire.VERSION, "trouble" to phone.trouble, "mic" to phone.hasMic, "auto" to auto, "paused" to paused, "full" to lost,
        "now" to now?.id, "asking" to asking?.takeIf { !it.yes }?.app, "again" to asking?.takeIf { !it.yes }?.after, "fresh" to (asking?.takeIf { !it.yes }?.fresh == true), "rules" to Callers.write(rules), "phone" to phone.phoneTrouble,
        "calls" to calls.values.map { mapOf("id" to it.id, "app" to it.app, "began" to it.began, "frames" to it.frames, "first" to it.first, "ended" to it.ended, "after" to it.after, "flat" to it.flat, "refused" to it.refused) },
    ))

    fun answer(t: EarWire.Talk) {
        val words = t.hear().split(' ')
        val call = words.getOrNull(1)?.let { synchronized(this) { calls[it] } }
        when (words[0]) {
            "state" -> t.say(state())
            "auto" -> { auto = words.getOrNull(1) ?: AUTO; t.say("ok") }
            "apps" -> { rules = Callers.read(words.getOrNull(1)); t.say("ok") }
            "pause" -> { paused = true; t.say("ok") }
            "resume" -> { paused = false; t.say("ok") }
            "yes" -> { asking?.yes = true; t.say("ok") }
            "no" -> { asking = null; t.say("ok") }
            "stop" -> { if (call != null && call === now) synchronized(this) { call.end(); now = null }; t.say("ok") }
            "drop" -> { call?.let { discard(it.id) }; t.say("ok") }
            "follow" -> if (call == null) t.say("gone") else { t.say("ok"); follow(t, call, words.getOrNull(2)?.toLongOrNull() ?: 0) }
            "quit" -> { t.say("ok"); phone.quit() }
            else -> t.say("what")
        }
    }

    /** Streams a call from [from]: a count of frames, then the frames; 0 each second when nothing comes; -1 at its end. The app answers with how far it has written. */
    private fun follow(t: EarWire.Talk, call: Spool, from: Long) {
        val acks = thread(isDaemon = true, name = "acks") { runCatching { while (true) call.drop(t.input.readLong()) }; t.close() }
        var at = maxOf(from, call.first); t.output.writeLong(at); val b = ByteArray(16_000)
        while (true) {
            val n = call.read(at, b, 1_000)
            t.output.writeInt(n); if (n > 0) { t.output.write(b, 0, n * 4); at += n }; t.output.flush()
            if (n < 0) break
        }
        acks.join(5_000)
    }

    companion object { const val AUTO = "on"; const val ASK = "ask"; const val OFF = "off"; const val NEW = "new" }
}

/** The app's hold on the helper. Every call opens its own short conversation, so a lost one costs nothing. */
class EarLine(private val port: Int, private val secret: ByteArray) {
    data class Call(val id: String, val app: String, val began: Long, val frames: Long, val first: Long, val ended: Boolean, val after: String? = null, /** One channel holds everyone. */ val flat: Boolean = false, /** The app keeps its sound to itself: only the microphone was heard. */ val refused: Boolean = false)
    data class State(val version: Int, val trouble: String?, val mic: Boolean, val auto: String, val paused: Boolean, val full: Boolean, val now: String?, val asking: String?, val calls: List<Call>, /** Set when what it asks is whether to go on with a call that was stopped. */ val again: String? = null, /** It asks about an app nobody has said anything about. */ val fresh: Boolean = false, val rules: Map<String, String> = emptyMap(), /** Why the phone's own calls cannot be heard, once that was tried. */ val phone: String? = null)

    fun ask(line: String): String? = try { EarWire.dial(port, secret)?.use { it.say(line); it.hear() } } catch (e: IOException) { null }

    fun state(): State? = ask("state")?.let { runCatching { Json.read(it) as Map<*, *> }.getOrNull() }?.let { m ->
        fun long(v: Any?) = (v as Number).toLong()
        State(long(m["v"]).toInt(), m["trouble"] as String?, m["mic"] == true, m["auto"] as String, m["paused"] == true, m["full"] == true, m["now"] as String?, m["asking"] as String?,
            (m["calls"] as List<*>).map { it as Map<*, *> }.map { Call(it["id"] as String, it["app"] as String, long(it["began"]), long(it["frames"]), long(it["first"]), it["ended"] == true, it["after"] as String?, it["flat"] == true, it["refused"] == true) }, m["again"] as String?, m["fresh"] == true, Callers.read(m["rules"] as String?), m["phone"] as String?)
    }

    /** What a followed call did. */
    enum class End { OVER, LOST, GONE }

    /**
     * Follows call [id] from frame [from] and hands its sound on as it comes, silence for whatever is missing.
     * [sound] must have written it down when it returns: the helper then lets go of its copy.
     */
    fun follow(id: String, from: Long, sound: (ShortArray, Int) -> Unit): End {
        val t = EarWire.dial(port, secret) ?: return End.LOST
        t.use {
            try {
                it.wait(6_000); it.say("follow $id $from"); if (it.hear() != "ok") return End.GONE
                var at = from; val start = it.input.readLong(); val b = ByteArray(16_000); val s = ShortArray(8_000); var acked = from
                while (at < start) { val n = minOf(start - at, 4_000L).toInt(); s.fill(0); sound(s, n); at += n }
                while (true) {
                    val n = it.input.readInt(); if (n < 0) { it.output.writeLong(at); it.output.flush(); return End.OVER }
                    if (n > 4_000) return End.LOST
                    if (n == 0) { sound(s, 0); continue }
                    it.input.readFully(b, 0, n * 4)
                    for (i in 0 until n * 2) s[i] = ((b[i * 2].toInt() and 0xff) or (b[i * 2 + 1].toInt() shl 8)).toShort()
                    sound(s, n); at += n
                    if (at - acked >= 16_000) { it.output.writeLong(at); it.output.flush(); acked = at }
                }
            } catch (e: IOException) { return End.LOST }
        }
        @Suppress("UNREACHABLE_CODE") return End.LOST
    }
}
