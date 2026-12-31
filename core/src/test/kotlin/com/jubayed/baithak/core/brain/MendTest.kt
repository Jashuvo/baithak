package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.Utterance
import com.jubayed.baithak.core.Who
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class MendTest {
    private class Said(val answer: (String) -> String) : Brain {
        val asked = ArrayList<String>(); override val context = 12_288; override val free get() = true; override fun count(text: String) = text.length / 4; override fun close() = Unit
        override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { asked += user; val a = answer(user); return if (onText(a)) a else a.take(3) }
    }

    @Test fun onlyWhatSoundsAlikeIsChanged() {
        for ((a, b) in listOf("vet install" to "virt-install", "viralization uh API" to "virtualization API", "sh 256" to "SHA256", "km installed" to "KVM installed", "loader manager" to "Cloudera Manager",
            "local depository" to "local repository", "hive meta store" to "Hive metastore", "party" to "PuTTY", "cooper netties" to "Kubernetes", "terror form" to "Terraform", "my toaster" to "metastore", "engine x" to "Nginx", "lbm" to "LVM")) assertTrue(Mend.like(a, b), "$a = $b")
        for ((a, b) in listOf("bicycle" to "Cloudera", "root correct" to "root password", "li7 one edge" to "Linux 7.1", "graphical user interface" to "GUI", "CD go for CC" to "CDH", "mount P" to "/boot", "one" to "1", "forty" to "40", "SUSI" to "SISI", "Johno" to "John",
            "can not start" to "cannot start", "Jonas can not" to "Jonas cannot", "twenty five" to "twenty-five", "JavaBayes" to "Java Bayes", "laudanum managers" to "Cloudera Manager", "M" to "me", "the server" to "the server", "a b c d e" to "abcde")) assertFalse(Mend.like(a, b), "$a = $b")
        // What is said right elsewhere needs less of a likeness; a plain word that is used all the time is no slip.
        assertFalse(Mend.like("D table image", "Debian image")); assertTrue(Mend.like("D table image", "Debian image") { if (it == "Debian") 3 else 0 })
        assertFalse(Mend.like("Gloria manager", "Cloudera Manager")); assertTrue(Mend.like("Gloria manager", "Cloudera Manager") { if (it == "Cloudera") 1 else 0 }); assertFalse(Mend.like("Thursday", "Friday") { 2 }); assertFalse(Mend.like("fifteen", "fifty") { 2 }); assertFalse(Mend.like("staging", "stage") { if (it == "staging") 5 else 1 })
        assertFalse(Mend.like("make it green", "mark it green") { if (it == "make") 5 else 0 })
    }

    @Test fun theModelIsAskedAndItsWordsArePutIn() {
        val talk = (1..12).map { Utterance(it, Who.THEM, it * 5_000L, it * 5_000L + 4_000, if (it == 3) "Then you open the Gloria manager and wait for the parcels." else if (it == 7) "Gloria Manager's page shows it, and km installed is what you want to read there." else "Cloudera Manager is what we look at in this part of the talk, slowly and in order.") }
        val b = Said { "Gloria manager = Cloudera Manager\n- \"km installed\" = \"KVM installed\"\nparcels = parcels\nbicycle = Cloudera\nnever said = Never sad\nThat is all." }
        val f = Mend.find(b, talk); assertEquals(listOf("Gloria manager = Cloudera Manager", "km installed = KVM installed"), f.map { "$it" }); assertEquals(1, b.asked.size)
        assertEquals("Then you open the Cloudera Manager and wait for the parcels.", Mend.put(talk[2].text, f)); assertEquals("Cloudera Manager's page shows it, and KVM installed is what you want to read there.", Mend.put(talk[6].text, f))
        assertEquals("The programme km installedness stays.", Mend.put("The programme km installedness stays.", f))
        assertTrue(Mend.find(Said { "none" }, talk).isEmpty()); assertTrue(Mend.find(b, talk) { false }.isEmpty(), "stopped")
        // A long talk is read in parts; what one part would undo of another stays.
        val long = (1..400).map { Utterance(it, Who.THEM, it * 5_000L, it * 5_000L + 4_000, talk[it % 12].text) }; val c = Said { "Gloria manager = Cloudera Manager" }; assertEquals(1, Mend.find(c, long).size); assertTrue(c.asked.size in 2..5 && c.asked.all { it.length < 13_000 })
    }
}
