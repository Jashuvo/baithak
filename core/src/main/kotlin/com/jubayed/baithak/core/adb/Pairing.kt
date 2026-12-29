package com.jubayed.baithak.core.adb

import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/** What pairing needs from the TLS library that Java's own interface does not offer. */
interface Tls {
    fun context(): SSLContext
    /** RFC 5705: bytes both ends of this very connection can work out, and nobody else. */
    fun export(s: SSLSocket, label: String, length: Int): ByteArray
}

class WrongCode : IOException("The code does not match")

/** One end of the pairing talk behind "Pair device with pairing code". [client] is the app; the other role is here for the tests. */
class Pairing(private val tls: Tls, private val key: AdbKey, private val name: String, private val client: Boolean = true) {
    /** Makes the phone remember this app's key. [code] is the six digits its settings show. */
    fun pair(host: String, port: Int, code: String, timeoutMs: Int = 10_000) {
        Socket().use { raw ->
            raw.connect(InetSocketAddress(host, port), timeoutMs); raw.soTimeout = timeoutMs; raw.tcpNoDelay = true
            talk(raw, code, byteArrayOf(0) + key.publicKey(name))
        }
    }

    /** Returns what the other side says of itself: its key, or the phone's id. */
    fun talk(raw: Socket, code: String, mine: ByteArray): ByteArray {
        val context = tls.context().apply { init(arrayOf(key.keyManager), arrayOf(AdbKey.trustAny), SecureRandom()) }
        val s = context.socketFactory.createSocket(raw, raw.inetAddress.hostAddress, raw.port, true) as SSLSocket
        s.useClientMode = client; s.enabledProtocols = arrayOf("TLSv1.3")
        if (!client) s.needClientAuth = true
        s.startHandshake()
        val password = code.toByteArray() + tls.export(s, "adb-label\u0000", 64)
        val spake = Spake2(client, if (client) CLIENT else SERVER, if (client) SERVER else CLIENT, password)
        val input = DataInputStream(s.inputStream); val out = s.outputStream
        fun send(type: Int, b: ByteArray) { out.write(byteArrayOf(1, type.toByte(), (b.size ushr 24).toByte(), (b.size ushr 16).toByte(), (b.size ushr 8).toByte(), b.size.toByte()) + b); out.flush() }
        fun take(type: Int): ByteArray {
            val v = input.readUnsignedByte(); val t = input.readUnsignedByte(); val n = input.readInt()
            if (v != 1 || t != type || n !in 1..(2 * INFO)) throw IOException("an answer that is not pairing's ($v, $t, $n)")
            return ByteArray(n).also(input::readFully)
        }
        send(0, spake.message)
        val seal = SecretKeySpec(hkdf(spake.key(take(0)), "adb pairing_auth aes-128-gcm key".toByteArray(), 16), "AES")
        send(1, gcm(Cipher.ENCRYPT_MODE, seal, mine.copyOf(INFO)))
        val theirs = try { gcm(Cipher.DECRYPT_MODE, seal, take(1)) } catch (e: java.security.GeneralSecurityException) { throw WrongCode() } catch (e: java.io.EOFException) { throw WrongCode() }
        return theirs.copyOf(theirs.indexOfLast { it.toInt() != 0 } + 1)
    }

    private fun gcm(mode: Int, k: SecretKeySpec, b: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").run { init(mode, k, GCMParameterSpec(128, ByteArray(12))); doFinal(b) }

    companion object {
        private val CLIENT = "adb pair client\u0000".toByteArray(); private val SERVER = "adb pair server\u0000".toByteArray()
        private const val INFO = 1 shl 13

        private fun hkdf(secret: ByteArray, info: ByteArray, n: Int): ByteArray {
            fun mac(k: ByteArray, vararg b: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); b.forEach(::update); doFinal() }
            return mac(mac(ByteArray(32), secret), info, byteArrayOf(1)).copyOf(n)
        }
    }
}
