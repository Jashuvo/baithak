package com.jubayed.baithak

import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.data.Models
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real download, as the first page of the app starts it. Some 290 MB, so only when asked for: -Dbaithak.fetch=folder with the same files, to compare. */
@RunWith(RobolectricTestRunner::class)
class FetchTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private fun sum(f: File) = MessageDigest.getInstance("SHA-256").let { d -> f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; d.digest().joinToString("") { "%02x".format(it) } }

    @Test fun theModelsComeWhole() {
        val same = System.getProperty("baithak.fetch"); assumeTrue(same != null); val m = app.bench.models; val parts = m.parts(SpeechModel.BEST, true); assertEquals(2, parts.size); val t = System.nanoTime()
        val ok = m.fetch(parts); println("fetched $ok in ${(System.nanoTime() - t) / 1_000_000_000} s: ${m.fetch}"); assertTrue(ok, (m.fetch as? Models.Fetch.Stopped)?.why)
        assertTrue(m.has(SpeechModel.BEST) && m.hasVoices); assertTrue(m.parts(SpeechModel.BEST, true).isEmpty())
        for (p in parts) for (n in p.files) { val a = File(m.root, "${p.id}/$n"); val b = File(same!!, "${p.id}/$n"); println("${p.id}/$n ${a.length()} ${if (b.exists()) sum(a) == sum(b) else null}"); assertTrue(!b.exists() || sum(a) == sum(b), n) }
    }
}
