package com.jubayed.baithak.core

import com.jubayed.baithak.core.io.Bunzip
import com.jubayed.baithak.core.io.Untar
import java.io.File
import java.io.IOException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BunzipTest {
    private fun bz(b: ByteArray): ByteArray = ProcessBuilder("bzip2", "-c").start().run { Thread { outputStream.use { it.write(b) } }.start(); inputStream.readBytes() }

    @Test fun sameAsWhatWentIn() {
        val r = Random(3)
        val cases = listOf(ByteArray(0), "a".toByteArray(), ByteArray(300_000), ByteArray(2_500_000) { r.nextInt(4).toByte() }, r.nextBytes(1_100_000), ByteArray(1000) { (it / 259).toByte() }, ByteArray(260) { 7 }, "abcabcabc".repeat(90_000).toByteArray())
        for (c in cases) assertContentEquals(c, Bunzip(bz(c).inputStream()).readBytes(), "${c.size} bytes")
    }

    @Test fun aDamagedFileSaysSo() {
        val b = bz(Random(1).nextBytes(50_000))
        assertFailsWith<IOException> { Bunzip(b.copyOf(b.size / 2).inputStream()).readBytes() }
        assertFailsWith<IOException> { Bunzip("hello there".byteInputStream()).readBytes() }
    }

    @Test fun onlyWantedFilesComeOut() {
        val d = kotlin.io.path.createTempDirectory("tar").toFile()
        File(d, "in/m/tokenizer").mkdirs(); File(d, "in/m/tokens.txt").writeText("a 1\n"); File(d, "in/m/tokenizer/vocab.json").writeBytes(ByteArray(70_000) { it.toByte() }); File(d, "in/m/README").writeText("no")
        ProcessBuilder("tar", "cjf", "t.tar.bz2", "-C", "in", "m").directory(d).start().waitFor()
        val out = File(d, "out")
        Untar.files(Bunzip(File(d, "t.tar.bz2").inputStream()), { p -> p.removePrefix("m/").takeIf { it in setOf("tokens.txt", "tokenizer/vocab.json") }?.let { File(out, it) } })
        assertEquals(setOf("tokens.txt", "vocab.json"), out.walk().filter { it.isFile }.map { it.name }.toSet())
        assertEquals(70_000, File(out, "tokenizer/vocab.json").length()); d.deleteRecursively()
    }
}
