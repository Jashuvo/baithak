package com.jubayed.baithak.core.wire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LookoutTest {
    private class Phone : Lookout.Io, EarDesk.Phone {
        override var talking = false; var callers = setOf<Int>(); var cut = false; var fails = false; val woke = ArrayList<String>(); var on = false; var given = 0; var t = 1_000L; var log = ArrayList<String>()
        override fun calling() = callers
        override fun packages(uid: Int) = when (uid) { 10 -> listOf("com.whatsapp"); 11 -> listOf("com.whatsapp.w4b"); 12 -> listOf("org.telegram.messenger"); 13 -> listOf("com.discord"); else -> listOf("com.some.game") }
        override var phoning = false; var shy = setOf<Int>(); var phone: Boolean? = null; var alone = false
        override fun game(app: String) = app == "com.some.game"
        override fun refuses(uid: Int) = uid in shy
        override fun micAlone() { alone = true }
        override fun silenced(uid: Int) = cut
        override val hasMic get() = on && given == 0
        override fun giveMicBack() { given++ }
        override fun hear(phone: Boolean): Boolean { this.phone = phone; if (!fails) on = true; return !fails }
        override fun stopHearing() { on = false }
        override fun wake(what: String, id: String) { woke += what }
        override fun clock() = t
        override fun time() = 1_800_000_000_000 + t
        override val trouble: String? = null
        override fun quit() = Unit
    }
    private val p = Phone(); private val root = kotlin.io.path.createTempDirectory("look").toFile(); private val desk = EarDesk(root, p); private val l = Lookout(desk, p)
    private fun pass(ms: Long) { var left = ms; while (left > 0) { p.t += 500; left -= 500; l.look() } }

    @Test fun aCallIsHeardFromStartToEnd() {
        l.look(); assertFalse(l.busy); assertFalse(p.on)
        p.talking = true; l.look(); assertFalse(p.on, "it only rings"); assertTrue(l.busy)
        p.callers = setOf(10); l.look(); assertTrue(p.on); assertEquals(listOf("call"), p.woke); assertEquals("com.whatsapp", desk.now!!.app)
        pass(5_000); assertTrue(p.on)
        // The sound moves to a headset, and the mode is gone for a second.
        p.talking = false; p.callers = emptySet(); pass(1_000); p.talking = true; pass(500); assertTrue(p.on); p.callers = setOf(10); pass(2_000)
        p.talking = false; p.callers = emptySet(); pass(2_500); assertFalse(p.on); assertNull(desk.now); assertEquals(listOf("call", "over"), p.woke); assertFalse(l.busy)
        // And the next one.
        p.talking = true; p.callers = setOf(11); l.look(); assertTrue(p.on); assertEquals("com.whatsapp.w4b", desk.now!!.app)
    }

    @Test fun anyAppThatPeopleCallWith() { p.talking = true; p.callers = setOf(12); l.look(); assertTrue(p.on); assertEquals("org.telegram.messenger", desk.now!!.app); assertEquals(false, p.phone) }

    @Test fun anAppNobodySpokeOfIsAskedAbout() {
        p.talking = true; p.callers = setOf(13); pass(3_000); assertFalse(p.on, "not without a yes"); assertEquals(listOf("ask"), p.woke); assertTrue(desk.asking!!.fresh); assertEquals("com.discord", desk.asking!!.app)
        desk.asking!!.yes = true; l.look(); assertTrue(p.on); over()
        desk.rules = mapOf("com.discord" to EarDesk.OFF); p.woke.clear(); p.talking = true; p.callers = setOf(13); pass(3_000); assertTrue(p.woke.isEmpty(), "never means never"); over()
        desk.rules = mapOf("com.discord" to EarDesk.AUTO); p.talking = true; p.callers = setOf(13); l.look(); assertTrue(p.on)
    }

    @Test fun gamesAreLeftAlone() { p.talking = true; p.callers = setOf(14); pass(3_000); assertFalse(p.on); assertTrue(p.woke.isEmpty()); assertTrue(root.listFiles()!!.isEmpty()) }

    @Test fun oneAppCanBeAskedAboutAndAnotherLeftOut() {
        desk.rules = Callers.read("org.telegram.messenger=ask,com.whatsapp.w4b=off"); p.talking = true; p.callers = setOf(12); l.look(); assertFalse(p.on); assertFalse(desk.asking!!.fresh); over(); p.woke.clear()
        p.talking = true; p.callers = setOf(11); pass(2_000); assertFalse(p.on); assertTrue(p.woke.isEmpty()); over(); p.talking = true; p.callers = setOf(10); l.look(); assertTrue(p.on)
    }

    @Test fun thePhonesOwnCallsOnlyWhenChosen() {
        p.phoning = true; pass(3_000); assertFalse(p.on); assertTrue(p.woke.isEmpty()); p.phoning = false; pass(2_500); assertFalse(l.busy)
        desk.rules = mapOf(Callers.PHONE to EarDesk.AUTO); p.phoning = true; l.look(); assertTrue(p.on); assertEquals(true, p.phone); assertEquals(Callers.PHONE, desk.now!!.app); pass(3_000); assertTrue(p.on)
        p.phoning = false; pass(2_500); assertFalse(p.on); assertEquals(listOf("call", "over"), p.woke)
    }

    @Test fun anAppThatRefusesIsNotCopiedAndItIsSaid() {
        p.talking = true; p.callers = setOf(12); l.look(); assertFalse(desk.now!!.refused); p.shy = setOf(12); pass(1_000); assertTrue(p.alone, "the microphone is what is left"); assertTrue(desk.now!!.refused); assertTrue(desk.now!!.flat)
        val id = desk.now!!.id; val s = Spool.left(root).first { it.id == id }; assertTrue(s.refused && s.flat, "a new helper still knows it")
    }
    private fun over() { p.talking = false; p.callers = emptySet(); pass(2_500); assertFalse(p.on) }

    @Test fun aPhoneCallOnTopDoesNotEndIt() { p.talking = true; p.callers = setOf(10); l.look(); p.talking = false; pass(5_000); assertTrue(p.on, "WhatsApp still talks") }

    @Test fun askedFirst() {
        desk.auto = EarDesk.ASK; p.talking = true; p.callers = setOf(10); l.look(); assertFalse(p.on); assertEquals(listOf("ask"), p.woke); pass(2_000); assertFalse(p.on)
        desk.asking!!.yes = true; l.look(); assertTrue(p.on); assertNull(desk.asking); assertEquals(listOf("ask", "call"), p.woke)
        p.talking = false; p.callers = emptySet(); pass(2_500)
        // This time nobody answers, and nothing is kept.
        p.talking = true; p.callers = setOf(10); l.look(); p.talking = false; p.callers = emptySet(); pass(2_500); assertNull(desk.asking); assertFalse(p.on); assertEquals(1, root.listFiles()!!.size)
    }

    @Test fun offMeansOff() { desk.auto = EarDesk.OFF; p.talking = true; p.callers = setOf(10); pass(3_000); assertFalse(p.on); assertTrue(p.woke.isEmpty()) }

    @Test fun stoppedByTheOwner() {
        p.talking = true; p.callers = setOf(10); l.look(); val first = desk.now!!.id; stop(first); l.look(); assertFalse(p.on); assertEquals(first, desk.asking!!.after, "it offers to go on with the same call")
        pass(3_000); assertFalse(p.on, "the rest of the call is left alone unless the owner wants it"); p.talking = false; p.callers = emptySet(); pass(2_500); assertEquals(listOf("call", "ask", "over"), p.woke); assertNull(desk.asking)
    }

    @Test fun stoppedAndStartedAgain() {
        p.talking = true; p.callers = setOf(10); l.look(); val first = desk.now!!.id; stop(first); l.look(); desk.asking!!.yes = true; l.look()
        assertTrue(p.on); val second = desk.now!!; assertTrue(second.id != first); assertEquals(first, second.after); assertEquals(second.after, Spool.left(root).first { it.id == second.id }.after, "a new helper still knows it")
        stop(second.id); l.look(); assertEquals(second.id, desk.asking!!.after); desk.asking = null; pass(2_000); assertFalse(p.on, "a no is a no"); p.talking = false; p.callers = emptySet(); pass(2_500); assertEquals(listOf("call", "ask", "call", "ask", "over"), p.woke)
    }
    /** As the app says it, over the wire. */
    private fun stop(id: String) { val secret = ByteArray(16) { 3 }; EarWire.Door(47_310, secret, desk::answer).use { d -> kotlin.concurrent.thread(isDaemon = true) { d.serve() }; assertEquals("ok", EarLine(d.port, secret).ask("stop $id")) } }

    @Test fun whatsAppNeverLosesTheMicrophone() { p.talking = true; p.callers = setOf(10); l.look(); p.cut = true; l.look(); l.look(); assertEquals(1, p.given); assertTrue(p.on, "their side goes on") }

    @Test fun aPhoneThatRefusesLeavesNothingBehind() { p.fails = true; p.talking = true; p.callers = setOf(10); l.look(); pass(2_000); assertTrue(root.listFiles()!!.isEmpty()); assertTrue("call" !in p.woke) }
}
