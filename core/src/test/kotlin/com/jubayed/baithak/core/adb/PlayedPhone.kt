package com.jubayed.baithak.core.adb

import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** A phone's debugging service, as far as this app and adb need one. Commands run in this computer's shell. */
class PlayedPhone(private val tls: Tls, private val phoneKey: AdbKey, private val appKey: AdbKey, private val withTls: Boolean = true, private val knows: Boolean = true, port: Int = 0, private val setting: Map<String, String> = emptyMap()) : AutoCloseable {
    private val ss = ServerSocket(port, 5, InetAddress.getByName("127.0.0.1")); val port: Int get() = ss.localPort
    private val t = thread(isDaemon = true) { while (!ss.isClosed) { val c = runCatching { ss.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { serve(c) } } } }
    private fun id(s: String) = s[0].code or (s[1].code shl 8) or (s[2].code shl 16) or (s[3].code shl 24)

    private fun serve(raw: Socket) {
        var s = raw; var i = DataInputStream(s.inputStream); var o: OutputStream = s.outputStream
        fun send(c: String, a: Int, b: Int, d: ByteArray = ByteArray(0)) { val h = ByteBuffer.allocate(24 + d.size).order(ByteOrder.LITTLE_ENDIAN); h.putInt(id(c)).putInt(a).putInt(b).putInt(d.size).putInt(d.sumOf { it.toInt() and 0xff }).putInt(id(c).inv()).put(d); synchronized(ss) { o.write(h.array()); o.flush() } }
        fun take(): Pair<IntArray, ByteArray> { val h = ByteArray(24); i.readFully(h); val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN); val r = IntArray(6) { b.int }; return r to ByteArray(r[3]).also(i::readFully) }
        check(take().first[0] == id("CNXN"))
        if (withTls) {
            send("STLS", 0x01000000, 0); check(take().first[0] == id("STLS"))
            val x = tls.context().apply { init(arrayOf(phoneKey.keyManager), arrayOf(if (knows) AdbKey.trustAny else object : javax.net.ssl.X509TrustManager by AdbKey.trustAny { override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, t: String?) = throw java.security.cert.CertificateException("unknown key") }), null) }
            val safe = x.socketFactory.createSocket(s, "127.0.0.1", s.port, true) as SSLSocket
            safe.useClientMode = false; safe.needClientAuth = true; safe.enabledProtocols = arrayOf("TLSv1.3"); safe.startHandshake(); s = safe; i = DataInputStream(s.inputStream); o = s.outputStream
        } else {
            val token = ByteArray(20) { (it * 7).toByte() }; send("AUTH", 1, 0, token)
            val (h, d) = take(); check(h[0] == id("AUTH") && h[1] == 2)
            java.security.Signature.getInstance("NONEwithRSA").run { initVerify(appKey.certificate); update(byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14) + token); check(verify(d)) }
        }
        send("CNXN", 0x01000001, 1 shl 20, "device::ro.product.name=test;ro.product.model=Test;ro.product.device=test;features=cmd\u0000".toByteArray())
        var next = 100; val files = HashMap<Int, Pair<OutputStream, Process>>()
        while (true) {
            val (h, d) = take()
            when (h[0]) {
                id("OPEN") -> {
                    val what = d.decodeToString().trimEnd('\u0000'); val me = next++; val peer = h[1]
                    val cmd = what.substringAfter(':'); send("OKAY", me, peer)
                    val p = ProcessBuilder("sh", "-c", cmd.replace("id -u", "echo 2000")).redirectErrorStream(true).apply { environment() += setting }.start()
                    if (cmd.startsWith("cat >")) files[me] = p.outputStream to p
                    else { val out = p.inputStream.readBytes(); out.toList().chunked(4000).forEach { send("WRTE", me, peer, it.toByteArray()) }; send("CLSE", me, peer) }
                }
                id("WRTE") -> { files[h[2]]?.first?.write(d); send("OKAY", h[2], h[1]) }
                id("CLSE") -> files.remove(h[2])?.let { it.first.close(); it.second.waitFor() }
            }
        }
    }
    override fun close() { ss.close(); t.join(500) }
}

