package com.jubayed.baithak.core.adb

import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/** This app's own debugging key, made once on the phone and kept in the app's private folder. The phone remembers it after pairing. */
class AdbKey private constructor(val key: PrivateKey, val certificate: X509Certificate) {
    private val n: BigInteger = (key as RSAPrivateCrtKey).modulus

    /** The public half in adb's own shape, with [name] as the phone's settings will list it. */
    fun publicKey(name: String): ByteArray {
        val r32 = BigInteger.ONE.shiftLeft(32); val inv = r32 - n.modInverse(r32); val rr = BigInteger.ONE.shiftLeft(4096).mod(n)
        val b = java.nio.ByteBuffer.allocate(524).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.putInt(64).putInt(inv.toInt()).put(le(n)).put(le(rr)).putInt(65537)
        return (Base64.getEncoder().encodeToString(b.array()) + " " + name).toByteArray()
    }

    private fun le(v: BigInteger): ByteArray { val a = v.toByteArray(); return ByteArray(256) { i -> if (i < a.size) a[a.size - 1 - i] else 0 } }

    /** The answer to an old-style challenge: the token signed as if it were a SHA-1 hash. */
    fun sign(token: ByteArray): ByteArray = Signature.getInstance("NONEwithRSA").run { initSign(key); update(SHA1_PREFIX + token); sign() }

    val keyManager = object : X509ExtendedKeyManager() {
        override fun getClientAliases(t: String?, i: Array<out Principal>?) = arrayOf("k")
        override fun getServerAliases(t: String?, i: Array<out Principal>?) = arrayOf("k")
        override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = "k"
        override fun chooseEngineClientAlias(t: Array<out String>?, i: Array<out Principal>?, e: SSLEngine?) = "k"
        override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?) = "k"
        override fun chooseEngineServerAlias(t: String?, i: Array<out Principal>?, e: SSLEngine?) = "k"
        override fun getCertificateChain(a: String?) = arrayOf(certificate)
        override fun getPrivateKey(a: String?) = key
    }

    companion object {
        private val SHA1_PREFIX = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14)

        /**
         * The phone's certificate says nothing: it is made by the phone itself. Who is at the other end is settled by the
         * pairing code, and afterwards by the shell showing that it is one (AdbLink.isShell). The address is always this phone's own.
         */
        val trustAny = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, t: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, t: String?) {}
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }

        fun loadOrMake(file: File): AdbKey {
            if (file.length() > 0) runCatching { return of(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(file.readBytes()))) }
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            file.parentFile?.mkdirs(); val part = File(file.path + ".new"); part.writeBytes(pair.private.encoded); part.renameTo(file)
            return of(pair.private)
        }

        private fun of(k: PrivateKey) = AdbKey(k, selfSigned(k as RSAPrivateCrtKey))

        // A self-signed certificate, written out by hand: about sixty lines of a library saved.
        private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
            val n = parts.sumOf { it.size }
            val len = when { n < 128 -> byteArrayOf(n.toByte()); n < 256 -> byteArrayOf(0x81.toByte(), n.toByte()); else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte()) }
            return parts.fold(byteArrayOf(tag.toByte()) + len) { a, b -> a + b }
        }
        private fun int(v: BigInteger) = der(0x02, v.toByteArray())
        private val SHA256_RSA = der(0x30, byteArrayOf(0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b, 0x05, 0x00))
        private val RSA = der(0x30, byteArrayOf(0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00))

        private fun selfSigned(k: RSAPrivateCrtKey): X509Certificate {
            val name = der(0x30, der(0x31, der(0x30, byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03), der(0x0c, "Baithak".toByteArray()))))
            val time = der(0x30, der(0x17, "250101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray()))
            val pub = der(0x30, RSA, der(0x03, byteArrayOf(0), der(0x30, int(k.modulus), int(k.publicExponent))))
            val body = der(0x30, der(0xa0, int(BigInteger.TWO)), int(BigInteger.ONE), SHA256_RSA, name, time, name, pub)
            val sig = Signature.getInstance("SHA256withRSA").run { initSign(k); update(body); sign() }
            return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der(0x30, body, SHA256_RSA, der(0x03, byteArrayOf(0), sig)))) as X509Certificate
        }
    }
}
