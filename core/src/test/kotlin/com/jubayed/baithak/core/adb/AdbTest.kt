package com.jubayed.baithak.core.adb

import org.conscrypt.Conscrypt
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The phone's side is played here twice: once for this app, and once for Google's own adb, which shows that the side played is the real one. */
class AdbTest {
    private object Bundled : Tls {
        private val p = Conscrypt.newProvider()
        override fun context(): SSLContext = SSLContext.getInstance("TLSv1.3", p)
        override fun export(s: SSLSocket, label: String, length: Int): ByteArray = Conscrypt.exportKeyingMaterial(s, label, null, length)
    }

    private val dir = kotlin.io.path.createTempDirectory("adb").toFile()
    private val phoneKey = AdbKey.loadOrMake(File(dir, "phone")); private val appKey = AdbKey.loadOrMake(File(dir, "app"))
    private val here = InetAddress.getByName("127.0.0.1")

    private fun adb(vararg a: String): String {
        val home = File(dir, "home").apply { mkdirs() }
        val p = ProcessBuilder(listOf("adb", "-P", "15037") + a).redirectErrorStream(true).apply { environment()["HOME"] = home.path; environment()["ANDROID_USER_HOME"] = home.path; environment().keys.removeAll { it.contains("proxy", true) } }.start()
        val out = StringBuilder(); val t = thread { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } }
        if (!p.waitFor(25, TimeUnit.SECONDS)) p.destroyForcibly(); t.join(1000); return out.toString()
    }
    private val hasAdb = runCatching { ProcessBuilder("adb", "version").start().waitFor() == 0 }.getOrDefault(false)

    private fun pairingPhone(code: String): Pair<Int, () -> ByteArray?> {
        val ss = ServerSocket(0, 1, here); var got: ByteArray? = null
        val t = thread { runCatching { ss.accept().use { c -> c.soTimeout = 8000; got = Pairing(Bundled, phoneKey, "phone", client = false).talk(c, code, byteArrayOf(1) + "adb-0123456789-abcdef".toByteArray()) } }; ss.close() }
        return ss.localPort to { t.join(10_000); got }
    }

    private fun Phone(withTls: Boolean = true, knows: Boolean = true) = PlayedPhone(Bundled, phoneKey, appKey, withTls, knows)

    @Test fun thePointsAreBoringSslsOwn() {
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        assertEquals("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e", hex(Spake2.M.encode()))
        assertEquals("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778", hex(Spake2.N.encode()))
    }

    @Test fun oneCodeOneKey() {
        val c = "c".toByteArray(); val s = "s".toByteArray()
        val a = Spake2(true, c, s, "123456".toByteArray()); val b = Spake2(false, s, c, "123456".toByteArray()); val x = Spake2(false, s, c, "123457".toByteArray())
        assertContentEquals(a.key(b.message), b.key(a.message)); assertTrue(!a.key(x.message).contentEquals(x.key(a.message)))
    }

    @Test fun googlesAdbPairsWithThisPairing() {
        if (!hasAdb) { println("skipped: no adb here"); return }
        val (port, got) = pairingPhone("482913")
        val said = adb("pair", "127.0.0.1:$port", "482913"); adb("kill-server")
        assertTrue(said.contains("Successfully paired"), said)
        val key = got()!!; assertEquals(0, key[0].toInt()); assertTrue(key.decodeToString().substring(1).startsWith("QAAAA"), "adb's own key came over")
    }

    @Test fun thisAppPairs() {
        val (port, got) = pairingPhone("102030")
        Pairing(Bundled, appKey, "Baithak").pair("127.0.0.1", port, "102030")
        assertContentEquals(byteArrayOf(0) + appKey.publicKey("Baithak"), got())
        val (wrong, _) = pairingPhone("102030")
        assertFailsWith<WrongCode> { Pairing(Bundled, appKey, "Baithak").pair("127.0.0.1", wrong, "999999") }
    }

    @Test fun googlesAdbAcceptsThePhonePlayedHere() {
        if (!hasAdb) return
        Phone().use { p ->
            val a = adb("connect", "127.0.0.1:${p.port}"); val b = adb("-s", "127.0.0.1:${p.port}", "exec-out", "echo hello from the phone"); adb("kill-server")
            assertTrue(a.contains("connected to"), a); assertTrue(b.contains("hello from the phone"), b)
        }
    }

    @Test fun thisAppRunsCommands() {
        for (tls in listOf(true, false)) Phone(tls).use { p ->
            AdbLink.open("127.0.0.1", p.port, Bundled, appKey, "Baithak").use { l ->
                assertTrue(l.isShell(), "tls=$tls"); assertTrue(l.banner.startsWith("device::"))
                // Eight streams and then silence is how a client that forgets to close its side fails.
                repeat(30) { assertEquals("n $it\n", l.run("echo n $it")) }
                assertEquals(200_000, l.run("head -c 200000 /dev/zero | tr '\\0' x").length)
                val big = ByteArray(300_000) { (it * 31).toByte() }; val f = File(dir, "pushed$tls"); l.push(big.inputStream(), f.path); l.run("true"); Thread.sleep(200)
                assertContentEquals(big, f.readBytes())
            }
        }
    }

    @Test fun aPhoneThatForgotTheKeySaysSo() { Phone(knows = false).use { p -> assertFailsWith<NotPaired> { AdbLink.open("127.0.0.1", p.port, Bundled, appKey, "Baithak") } } }
}
