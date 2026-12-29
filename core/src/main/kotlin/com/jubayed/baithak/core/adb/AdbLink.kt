package com.jubayed.baithak.core.adb

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.net.ssl.SSLSocket

/** The phone turned this app's key away: it was never paired, or Android has forgotten it. */
class NotPaired(message: String) : IOException(message)

/**
 * A short talk with the phone's own debugging service over 127.0.0.1: one command at a time, each on its own
 * stream, closed on both sides. It is used to start the helper, and then it ends.
 */
class AdbLink private constructor(private var socket: Socket, private val tls: Tls, private val key: AdbKey, private val name: String) : Closeable {
    private lateinit var input: DataInputStream
    private lateinit var output: OutputStream
    private var nextId = 1
    /** The phone's own description of itself, from its greeting. */
    var banner = ""; private set

    private class Msg(val cmd: Int, val a: Int, val b: Int, val data: ByteArray)

    private fun send(cmd: Int, a: Int, b: Int, data: ByteArray = ByteArray(0)) {
        val h = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        h.putInt(cmd).putInt(a).putInt(b).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(cmd.inv()).put(data)
        output.write(h.array()); output.flush()
    }

    private fun take(): Msg {
        val h = ByteArray(24); input.readFully(h); val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = b.int; val a = b.int; val c = b.int; val n = b.int; b.int
        if (b.int != cmd.inv() || n !in 0..MAX) throw IOException("not adb's answer")
        return Msg(cmd, a, c, ByteArray(n).also(input::readFully))
    }

    private fun use(s: Socket) { input = DataInputStream(s.inputStream.buffered(1 shl 15)); output = s.outputStream }

    private fun greet() {
        use(socket)
        send(CNXN, VERSION, MAX, "host::features=shell_v2,cmd\u0000".toByteArray())
        var signed = false
        while (true) {
            val m = try { take() } catch (e: IOException) { throw if (socket is SSLSocket) NotPaired("the phone closed the line: ${e.message}") else e }
            when (m.cmd) {
                CNXN -> { banner = m.data.decodeToString().trimEnd('\u0000'); return }
                STLS -> {
                    send(STLS, STLS_VERSION, 0)
                    val c = tls.context().apply { init(arrayOf(key.keyManager), arrayOf(AdbKey.trustAny), SecureRandom()) }
                    val s = c.socketFactory.createSocket(socket, socket.inetAddress.hostAddress, socket.port, true) as SSLSocket
                    s.useClientMode = true; s.enabledProtocols = arrayOf("TLSv1.3")
                    try { s.startHandshake() } catch (e: IOException) { throw NotPaired("the phone does not know this key: ${e.message}") }
                    socket = s; use(s)
                }
                // The older way, on a port a computer opened: sign the token, and if the key is new, offer it; the phone then asks its owner.
                AUTH -> if (!signed) { signed = true; send(AUTH, 2, 0, key.sign(m.data)) } else send(AUTH, 3, 0, key.publicKey(name) + 0)
                else -> throw IOException("not adb's greeting")
            }
        }
    }

    /** Runs [command] in the phone's shell and gives everything it printed. */
    @Synchronized fun run(command: String, timeoutMs: Int = 15_000): String {
        val id = nextId++; var peer = 0; val out = java.io.ByteArrayOutputStream()
        socket.soTimeout = timeoutMs
        send(OPEN, id, 0, "exec:$command\u0000".toByteArray())
        while (true) {
            val m = take()
            if (m.b != id) { if (m.cmd == WRTE) send(CLSE, m.b, m.a); continue }
            when (m.cmd) {
                OKAY -> peer = m.a
                WRTE -> { peer = m.a; out.write(m.data); send(OKAY, id, peer) }
                CLSE -> { if (peer == 0) throw IOException("the phone would not run it"); send(CLSE, id, peer); return out.toString("UTF-8") }
            }
        }
    }

    /** Writes [content] to a file on the phone, as the shell. */
    @Synchronized fun push(content: InputStream, path: String, timeoutMs: Int = 20_000) {
        val id = nextId++; socket.soTimeout = timeoutMs
        send(OPEN, id, 0, "exec:cat > '$path'\u0000".toByteArray())
        var m = take(); while (m.b != id) m = take()
        if (m.cmd != OKAY) throw IOException("the phone would not take the file")
        val peer = m.a; val b = ByteArray(60_000)
        while (true) {
            val n = content.read(b); if (n < 0) break
            send(WRTE, id, peer, b.copyOf(n))
            do { m = take() } while (m.b != id)
            if (m.cmd != OKAY) throw IOException("the phone stopped taking the file")
        }
        send(CLSE, id, peer)
    }

    /** Whether this really is the phone's shell and not some other program that answered on the port. */
    fun isShell(): Boolean = runCatching { run("id -u; echo ok-$((6*7))", 8_000).trim().lines().let { it.firstOrNull()?.trim() in setOf("2000", "0") && it.last().trim() == "ok-42" } }.getOrDefault(false)

    override fun close() { runCatching { socket.close() } }

    companion object {
        private fun four(s: String) = s[0].code or (s[1].code shl 8) or (s[2].code shl 16) or (s[3].code shl 24)
        private val CNXN = four("CNXN"); private val STLS = four("STLS"); private val AUTH = four("AUTH"); private val OPEN = four("OPEN"); private val OKAY = four("OKAY"); private val WRTE = four("WRTE"); private val CLSE = four("CLSE")
        private const val VERSION = 0x01000001; private const val STLS_VERSION = 0x01000000; private const val MAX = 1 shl 20

        /** [askMs]: how long the phone's owner may take to answer "Allow USB debugging?", on the older way in. */
        fun open(host: String, port: Int, tls: Tls, key: AdbKey, name: String, timeoutMs: Int = 6_000, askMs: Int = timeoutMs): AdbLink {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(host, port), timeoutMs); s.soTimeout = askMs; s.tcpNoDelay = true
                return AdbLink(s, tls, key, name).also { it.greet() }
            } catch (e: Throwable) { runCatching { s.close() }; throw e }
        }
    }
}
