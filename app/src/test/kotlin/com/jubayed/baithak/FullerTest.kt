package com.jubayed.baithak

import android.content.Context
import android.content.Intent
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.brain.Fuller
import com.jubayed.baithak.core.brain.LiteLm
import com.jubayed.baithak.core.brain.LlamaServer
import com.jubayed.baithak.core.speech.Archive
import com.jubayed.baithak.core.speech.Pack
import com.jubayed.baithak.data.Models
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.work.CallService
import com.jubayed.baithak.work.Chip
import com.jubayed.baithak.work.Live
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * From the one tap to fuller notes, with a small real model from a server of the test's own: -Dbaithak.fuller=model.gguf,
 * and llama.cpp for this computer in -Dbaithak.llama=folder. The server breaks off, as a phone's network does.
 */
@RunWith(RobolectricTestRunner::class)
class FullerTest {
    // The names of the tests are short: they end up in the path of the socket, which may have 108 letters.
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val file = System.getProperty("baithak.fuller")?.let(::File); private val kept = Fuller.pack
    private lateinit var server: HttpServer; private val asked = ArrayList<String>(); @Volatile private var breaks = 0
    private fun sum(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    @Before fun start() {
        assumeTrue(file != null); val f = file!!; app.store.forgetEverything(); Live.call = null; shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 8L shl 30; availMem = 4L shl 30 })
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        // As the real one does, it sends the asker on to another address first.
        server.createContext("/get") { x -> synchronized(asked) { asked += "${x.requestHeaders.getFirst("Range")}|${x.requestHeaders.getFirst("User-Agent")}" }; x.responseHeaders.add("Location", "http://127.0.0.1:${server.address.port}/file"); x.sendResponseHeaders(302, -1); x.close() }
        server.createContext("/file") { x -> val from = x.requestHeaders.getFirst("Range")?.substringAfter('=')?.substringBefore('-')?.toLong() ?: 0; val left = f.length() - from
            x.sendResponseHeaders(if (from > 0) 206 else 200, left); try { f.inputStream().use { i -> i.skip(from); val b = ByteArray(1 shl 16); var n = 0L; val stop = if (breaks-- > 0) left / 3 else Long.MAX_VALUE; while (n < stop) { val k = i.read(b); if (k < 0) break; x.responseBody.write(b, 0, k); n += k } } } catch (_: Exception) { }; x.close() }
        server.start(); Fuller.pack = pack(sum(f))
        // What Android unpacks from the app, for this computer.
        val home = File(System.getProperty("baithak.llama")!!); val lib = File(app.cacheDir, "lib").apply { mkdirs() }; home.listFiles()!!.forEach { val to = File(lib, if (it.name == "llama-server") "libllama_server.so" else it.name); if (!to.exists()) Files.createSymbolicLink(to.toPath(), it.toPath()) }; app.applicationInfo.nativeLibraryDir = lib.path
        app.bench.wire = { s -> object : LlamaServer.Wire { private val c = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(s.path)) }; override val input = Channels.newInputStream(c); override val output = Channels.newOutputStream(c); override fun close() = c.close() } }
    }
    @After fun stop() { Live.call = null; if (::server.isInitialized) server.stop(0); Fuller.pack = kept; app.bench.rest() }
    private fun pack(sha: String) = Pack("fuller-test", 0, listOf(Archive("http://127.0.0.1:${server.address.port}/get", file!!.length(), sha, null, listOf("small.gguf"))))

    private fun call(name: String): Long {
        val s = app.store; val c = s.begin(System.currentTimeMillis() - 3_600_000, Source.CALL, app = "com.whatsapp", name = name); var t = 1_000L
        File(System.getProperty("baithak.root")!!, "testdata/meetings/release-call.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { l -> val (who, said) = l.split('\t'); val len = 400L + said.length * 65; s.add(c.id, if (who == "me") Who.ME else Who.THEM, t, t + len); s.words(s.nextWordless(c.id)!!.id, said.removePrefix("+")); t += len + 700 }
        s.length(c.id, t); s.notes(c.id, Engine(s.call(c.id)!!.info).notes(s.transcript(c.id), emptyList())); s.voices(c.id, 1); return c.id
    }
    private fun wait(what: String, most: Int = 90, until: () -> Boolean) { val t = System.nanoTime(); while (!until()) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20); assertTrue(System.nanoTime() - t < most * 1_000_000_000L, "waited too long for: $what (${app.bench.models.fetch}, ${app.bench.doing})") } }

    /** The tap, a network that breaks twice, a call in between, the file whole, and the latest calls told anew without losing a tick. */
    @Test fun oneTap() {
        val id = call("Leo Martin"); val tick = app.store.tasks(id).first(); app.store.done(tick.id, true); val before = app.store.tasks(id).map { it.task.text }; breaks = 2; val m = app.bench.models; assertNull(m.brain)
        CallService.fetch(app, m.packs(Fuller.pack.id)); assertEquals("fuller-test", app.prefs.getting); val s = Robolectric.buildService(CallService::class.java, Intent(CallService.FETCH)).create(); s.startCommand(0, 1)
        var most = 0f; wait("the download") { (m.fetch as? Models.Fetch.Going)?.let { assertTrue(it.fuller); most = maxOf(most, it.share) }; m.hasFuller }
        assertTrue(most > .3f, "$most"); assertEquals(sum(file!!), sum(m.brain!!)); println("asked: $asked"); assertTrue(asked.size >= 3 && asked.drop(1).all { it.startsWith("bytes=") }, "$asked"); assertTrue(asked.all { it.endsWith("|Baithak") })
        var worked = false; wait("the notes", 200) { if (app.bench.fuller) worked = true; worked && app.store.call(id)!!.stage == Stage.READY && !app.bench.busy }
        assertNull(app.prefs.getting); val n = app.store.notes(id)!!; println("written by ${n.by}: ${n.title} / ${n.overview.map { it.text }}"); assertTrue(app.store.tasks(id).any { it.task.done }, "the tick is lost"); assertTrue(before.isNotEmpty() && app.store.tasks(id).isNotEmpty())
        app.bench.models.removeBrain(); assertNull(m.brain)
    }

    /** Someone who has the model of version 2.1 keeps it until the better one is here; then it goes, and the latest calls are told anew. */
    @Test fun better() {
        val m = app.bench.models; val w = Fuller.was[1]; val old = File(m.root, w.id + "/" + w.file).apply { parentFile.mkdirs() }; Files.createLink(old.toPath(), file!!.toPath()); val id = call("Leo Martin"); app.store.notes(id, app.store.notes(id)!!.copy(by = w.file.removeSuffix(".gguf"))); plug(true); assertTrue(app.store.notes(id)!!.told)
        assertTrue(m.older && m.canFuller && m.offers); assertEquals(w.title, m.brainName); assertEquals(old, m.brain)
        // A download of the old one that was cut off by the update goes on as one of the new.
        assertEquals(listOf(Fuller.pack), m.packs(w.id)); app.prefs.getting = w.id; Robolectric.buildService(CallService::class.java, Intent(CallService.FETCH)).create().startCommand(0, 1)
        wait("the download") { m.hasFuller }; assertFalse(m.older || m.offers); assertEquals(Fuller.TITLE, m.brainName)
        // It goes once the new one has written its first notes here, and not before.
        var worked = false; wait("the notes", 200) { if (app.bench.fuller) { worked = true; assertTrue(old.exists()) }; worked && app.store.call(id)!!.stage == Stage.READY && !app.bench.busy }; val n = app.store.notes(id)!!; assertFalse(n.by.startsWith("Qwen")); assertEquals(!n.told, old.exists(), n.by)
    }

    /** The notes engine beside the app, here in the test's own process: Google's library for this computer, in -Dbaithak.lm=folder. */
    private class Near(f: File, override val gpu: Boolean, threads: Int, room: Int, val b: LiteLm = LiteLm(f, File(f.parentFile, "ready"), false, threads, room) { println("   engine: $it") }) : Chip, com.jubayed.baithak.core.brain.Brain by b { override val pid = 0; override val pace get() = b.pace; override fun open() = b.open() }
    private fun near(gpu: (Chip) -> Chip = { it }) { System.load(System.getProperty("baithak.lm")!! + "/libbaithak_lm.so"); app.bench.chip = { f, g, t, r -> Near(f, g, t, r).let { if (g) gpu(it) else it } } }

    /** A phone sold with 12 GB is offered the bigger model, also when it has the smaller one; that one works until then, takes over again where the bigger one fails, and goes when it wrote. */
    @Test fun bigger() {
        val m = app.bench.models; fun memory(gb: Long) = shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = (gb shl 30) * 92 / 100; availMem = gb shl 29 })
        fun put(p: Pack) = File(m.root, p.id + "/" + p.files.single()).apply { parentFile.mkdirs(); writeText("x") }
        Fuller.pack = kept; memory(4); assertFalse(m.canFuller || m.offers); memory(8); assertEquals(Fuller.pack, m.offered); assertTrue(m.offers); assertEquals(Fuller.TITLE, m.brainName); val small = put(Fuller.pack); assertEquals(small, m.brain); assertFalse(m.offers)
        memory(12); assertEquals(Fuller.better, m.offered); assertTrue(m.older && m.offers); assertEquals(small, m.brain); assertEquals(Fuller.TITLE, m.brainName); m.settled(small); assertTrue(small.exists())
        val big = put(Fuller.better); assertEquals(big, m.brain); assertFalse(m.older || m.offers); assertEquals(Fuller.BETTER, m.brainName); app.prefs.broken = big.name; assertEquals(small, m.brain); assertEquals(Fuller.TITLE, m.brainName); assertFalse(m.offers)
        app.prefs.broken = ""; m.settled(small); assertTrue(small.exists(), "it has shown nothing yet"); m.settled(big); assertFalse(small.exists()); assertEquals(big, m.brain); m.removeBrain(); assertNull(m.brain); assertFalse(big.exists()); assertTrue(m.offers)
    }

    /** What a model writes about the call that [call] makes. */
    private val told = "# Database migration\nThe database migration takes about 40 minutes.\n\n## Decided\n- The migration will be split into two steps, the first on Thursday.\n\n## Main topics\n### Database migration\n- The staging deployment is pending because the database migration takes about 40 minutes.\n- Finance approved 18,000 for the new servers.\n"

    /** The bigger model has no room on this phone after all, and is stopped again and again: the smaller one writes the notes, and where it isn't there it is offered. */
    @Test fun noRoom() {
        val m = app.bench.models; Fuller.pack = kept; shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 11L shl 30; availMem = 4L shl 30 })
        fun put(p: Pack) = File(m.root, p.id + "/" + p.files.single()).apply { parentFile.mkdirs(); writeText("x") }
        val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
        class Fake(val f: File, override val gpu: Boolean) : Chip { override val pid = 0; override val pace = LiteLm.Pace(900, 800f, 200, 41f); override val context = 12_288; override val free = true; override fun count(text: String) = text.length / 3; override fun close() = Unit; override fun open() { opened += f.name + if (gpu) " gpu" else " cpu" }
            override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { val a = when { "How many books" in user -> "48 books came, and the key is in the blue box by the door."; "library open" in user -> "It opens on Friday at 9."; f.name == Fuller.better.files.single() -> throw java.io.IOException("The notes engine stopped"); "missing" in user -> "none"; else -> told }; onText(a); return a } }
        app.bench.chip = { f, g, _, _ -> Fake(f, g) }; val small = put(Fuller.pack); val big = put(Fuller.better); assertEquals(big, m.brain)
        val id = call("Leo Martin"); app.bench.again(id, words = false); wait("the notes", 60) { app.store.call(id)!!.stage == Stage.READY && !app.bench.busy && opened.size > 3 }; val n = app.store.notes(id)!!; println("$opened, by ${n.by}: ${n.title}, ${n.topics.map { it.title }}")
        assertTrue(n.told); assertEquals(small.nameWithoutExtension, n.by); assertEquals("Database migration", n.title); assertEquals(big.name, app.prefs.broken); assertNull(app.store.call(id)!!.trouble); assertEquals(small, m.brain); assertFalse(big.exists()); assertFalse(m.offers)
        // Without the smaller one the call says so, and it is offered.
        small.delete(); app.prefs.broken = ""; put(Fuller.better); app.bench.rest(); val two = call("Nadia Rahman"); app.bench.again(two, words = false); opened.clear(); wait("the end", 60) { app.store.call(two)!!.stage == Stage.READY && !app.bench.busy && opened.size > 1 }
        assertTrue(app.store.call(two)!!.trouble != null); assertEquals(Fuller.pack, m.offered); assertTrue(m.offers); assertEquals(com.jubayed.baithak.R.string.fuller_smaller, m.why.first); m.removeBrain(); app.prefs.broken = ""; app.prefs.chip = ""
    }

    /**
     * The bigger model puts misheard names right first, once, and writes from the better words; the smaller one isn't asked. While a call that has its notes waits for
     * better ones, these stay in sight. Newer notes that nobody asked for come while the phone is on its charger.
     */
    @Test fun mends() {
        val m = app.bench.models; Fuller.pack = kept; val s = app.store; shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 12L shl 30; availMem = 6L shl 30 })
        fun put(p: Pack) = File(m.root, p.id + "/" + p.files.single()).apply { parentFile.mkdirs(); writeText("x") }
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>(); val hold = java.util.concurrent.Semaphore(0); var held = false
        class Fake(val f: File, override val gpu: Boolean) : Chip { override val pid = 0; override val pace = LiteLm.Pace(900, 800f, 200, 41f); override val context = 12_288; override val free = true; override fun count(text: String) = text.length / 3; override fun close() = Unit; override fun open() = Unit
            override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { if ("How many books" in user) return "48 books came, and the key is in the blue box by the door."; if ("library open" in user) return "It opens on Friday at 9."; asked += user
                if (held) hold.tryAcquire(20, java.util.concurrent.TimeUnit.SECONDS); val a = if ("wrong words" in user) "cooper netties = Kubernetes\nThursday = Friday" else if (past.isEmpty()) told else "none"; onText(a); return a } }
        app.bench.chip = { f, g, _, _ -> Fake(f, g) }; app.prefs.chip = ""; val small = put(Fuller.pack); val id = call("Leo Martin"); val r = s.rows(id).first { it.text!!.length > 60 }; val was = r.text!!
        s.words(r.id, "We run it on cooper netties now. $was", com.jubayed.baithak.core.speech.WordTimes.write(IntArray(7 + was.split(' ').size) { it * 90 }))
        fun anew() { val n = asked.size; app.bench.again(id, words = false); wait("the notes", 60) { asked.size > n && s.waiting() == 0 && !app.bench.busy } }
        anew(); assertTrue(asked.isNotEmpty() && asked.none { "wrong words" in it }); assertTrue("cooper netties" in s.rows(id).first { it.id == r.id }.text!!); assertEquals(small.nameWithoutExtension, s.notes(id)!!.by)
        val big = put(Fuller.better); app.bench.rest(); asked.clear(); s.seen(id); held = true; app.bench.again(id, words = false); wait("the first question", 60) { asked.isNotEmpty() }
        val c = s.call(id)!!; assertTrue(c.renewed); assertNull(com.jubayed.baithak.ui.Tell.stage(app, c, app.bench), "it has its notes: nothing says that it waits for them"); println(com.jubayed.baithak.ui.Tell.anew(app, c, app.bench)); assertNotNull(com.jubayed.baithak.ui.Tell.anew(app, c, app.bench)); assertTrue(s.notes(id)!!.told)
        held = false; hold.release(99); wait("the notes", 60) { s.waiting() == 0 && !app.bench.busy }; val now = s.rows(id).first { it.id == r.id }; assertTrue(now.text!!.startsWith("We run it on Kubernetes now. "), now.text); assertEquals(now.text!!.split(' ').size, com.jubayed.baithak.core.speech.WordTimes.read(now.starts).size)
        assertTrue("wrong words" in asked[0] && "Kubernetes" !in asked[0]); assertTrue(asked.drop(1).any { "Kubernetes" in it } && asked.drop(1).none { "cooper" in it }, "the notes are written from the better words"); assertTrue(s.rows(id).any { "Thursday" in it.text.orEmpty() }, "what sounds like something else stays")
        val n = s.notes(id)!!; assertEquals(big.nameWithoutExtension, n.by); assertTrue(System.currentTimeMillis() - n.made < 60_000); println(com.jubayed.baithak.ui.Tell.by(app, n, app.bench)); assertNull(com.jubayed.baithak.ui.Tell.anew(app, s.call(id)!!, app.bench)); assertFalse(s.call(id)!!.seen, "newer notes are marked as new"); assertFalse(small.exists(), "the smaller one goes now")
        asked.clear(); anew(); assertTrue(asked.none { "wrong words" in it }, "once is enough")
        // An update writes nothing anew by itself.
        app.prefs.ran = 11; asked.clear(); com.jubayed.baithak.work.WorkJob.resume(app); Thread.sleep(600); assertEquals(0, s.waiting()); assertTrue(asked.isEmpty())
        // Newer notes that nobody asked for wait for the charger, and say so; whoever wants them now can have them.
        val at = com.jubayed.baithak.ui.Tell; s.stage(id, Stage.NOTES); app.bench.wake(); Thread.sleep(700); assertTrue(asked.isEmpty(), "$asked"); assertEquals("Newer notes come while your phone charges", at.anew(app, s.call(id)!!, app.bench)); assertFalse(app.bench.due)
        val jobs = app.getSystemService(android.app.job.JobScheduler::class.java); wait("a job for the charger") { jobs.getPendingJob(7) != null }; assertTrue(jobs.getPendingJob(7)!!.isRequireCharging); assertNull(jobs.getPendingJob(5))
        plug(true); assertTrue(app.bench.due); app.bench.wake(); wait("the notes on the charger", 60) { s.waiting() == 0 && !app.bench.busy }; assertTrue(asked.isNotEmpty()); plug(false); asked.clear(); anew(); assertTrue(asked.isNotEmpty())
        m.removeBrain(); app.prefs.chip = ""; app.prefs.ran = 0
    }
    @Suppress("DEPRECATION") private fun plug(on: Boolean, warm: Int = 300) = app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(android.os.BatteryManager.EXTRA_PLUGGED, if (on) 1 else 0).putExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, warm).putExtra(android.os.BatteryManager.EXTRA_LEVEL, 80).putExtra(android.os.BatteryManager.EXTRA_SCALE, 100))

    /**
     * A model that writes for as long as it is let: it is told to rest, more so while the phone gets warm, stands still when it is hot or its owner says so, and goes on
     * where it was. A call that begins meanwhile ends it at once, and afterwards the notes are written all the same.
     */
    @Test fun gently() {
        val m = app.bench.models; Fuller.pack = kept; val s = app.store; File(m.root, kept.id + "/" + kept.files.single()).apply { parentFile.mkdirs(); writeText("x") }; plug(false)
        val eases = java.util.concurrent.CopyOnWriteArrayList<com.jubayed.baithak.core.Ease>(); val written = java.util.concurrent.atomic.AtomicInteger(); val begun = java.util.concurrent.atomic.AtomicInteger(); val halts = java.util.concurrent.atomic.AtomicInteger(); val most = java.util.concurrent.atomic.AtomicInteger(Int.MAX_VALUE)
        class Slow : Chip { override val gpu = true; override val pid = 0; override val pace = LiteLm.Pace(900, 800f, 200, 41f); override val context = 12_288; override val free = true; override fun count(text: String) = text.length / 3; override fun close() = Unit; override fun open() = Unit; @Volatile var now = com.jubayed.baithak.core.Ease(0, 10); @Volatile var over = false
            override fun ease(e: com.jubayed.baithak.core.Ease) { now = e; eases += e }; override fun halt() { over = true; halts.incrementAndGet() }; override val eased get() = (40L shl 32) or 7
            override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String {
                if ("How many books" in user) return "48 books came, and the key is in the blue box by the door."; if ("library open" in user) return "It opens on Friday at 9."; if (past.isNotEmpty()) return "none".also { onText(it) }; over = false; begun.incrementAndGet(); val t = StringBuilder()
                for (l in told.lines()) { while (now.waits && !over) Thread.sleep(20); if (over) break; Thread.sleep(120); t.appendLine(l); written.incrementAndGet(); while (written.get() >= most.get() && !over) Thread.sleep(20); if (!onText(t.toString())) break }; if (over) onText(t.toString()); return t.toString() } }
        app.bench.chip = { _, _, _, _ -> Slow() }; app.prefs.chip = ""; val id = call("Leo Martin"); most.set(4); app.bench.again(id, words = false); wait("some lines", 60) { written.get() >= 4 }
        wait("the first rest", 30) { eases.isNotEmpty() }; assertTrue(eases.last().rest > 0 && !eases.last().waits, "$eases"); val first = eases.last(); plug(false, 390); wait("longer rests", 30) { eases.last().rest > first.rest * 2 }
        plug(false, 435); wait("a halt for the heat", 30) { eases.last().waits && app.bench.cooling }; assertEquals("The phone is warm, so the notes wait a moment", com.jubayed.baithak.ui.Tell.anew(app, s.call(id)!!, app.bench)); val at = app.bench.doing!!.share
        plug(false, 330); wait("going on", 30) { !eases.last().waits && !app.bench.cooling }; assertTrue(app.bench.doing!!.share >= at && app.bench.doing!!.share < at + .1f)
        // The owner wants it quiet.
        app.bench.held = true; wait("the pause", 30) { eases.last().waits }; assertFalse(app.bench.cooling); assertTrue(com.jubayed.baithak.ui.Tell.anew(app, s.call(id)!!, app.bench)!!.startsWith("Paused at ")); val n = written.get(); most.set(Int.MAX_VALUE); Thread.sleep(600); assertTrue(written.get() <= n + 1, "it goes on in a pause"); assertEquals(1, begun.get())
        app.bench.held = false; wait("the notes", 60) { s.waiting() == 0 && !app.bench.busy }; assertEquals(1, begun.get(), "nothing is written twice"); assertTrue(s.notes(id)!!.told); assertEquals(40, app.pace.last(com.jubayed.baithak.data.Pace.Of.RESTED)); assertEquals(true, app.pace.first); assertTrue(app.pace.last(com.jubayed.baithak.data.Pace.Of.HEAT)!! >= 330)
        // A call begins while it stands still.
        most.set(written.get() + 3); app.bench.again(id, words = false); wait("some lines", 60) { written.get() >= most.get() }; app.bench.held = true; wait("the pause", 30) { eases.last().waits }; val live = s.begin(System.currentTimeMillis(), Source.CALL, app = "com.whatsapp", name = "Leo"); Live.call = live.id; wait("it stepping aside", 30) { halts.get() > 0 && !app.bench.fuller }
        assertEquals(Stage.NOTES, s.call(id)!!.stage); Live.call = null; s.forget(live.id); most.set(Int.MAX_VALUE); app.bench.held = false; wait("the notes", 60) { s.waiting() == 0 && !app.bench.busy }; assertTrue(s.notes(id)!!.told)
        // Paused before it has begun: nothing is begun.
        val b = begun.get(); app.bench.held = true; s.stage(id, Stage.NOTES); app.prefs.tries("now:$id", 1); app.bench.wake(); Thread.sleep(600); assertEquals(b, begun.get()); assertEquals("Paused, so newer notes wait", com.jubayed.baithak.ui.Tell.anew(app, s.call(id)!!, app.bench)); app.bench.held = false; wait("the notes", 60) { s.waiting() == 0 && !app.bench.busy }; m.removeBrain(); app.prefs.chip = ""
    }

    /** A graphics chip that reckons wrongly, one that takes its process down, and one that is right: the notes come every time, and the choice is remembered. */
    @Test fun chips() {
        val f = File(app.bench.models.root, kept.id + "/" + kept.files.single()).apply { parentFile.mkdirs(); writeText("x") }; Fuller.pack = kept; assertEquals(f, app.bench.models.brain); val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
        class Fake(override val gpu: Boolean, val how: String) : Chip { override val pid = 0; override val pace = LiteLm.Pace(900, 800f, 200, 41f); override val context = 8_192; override val free = true; override fun count(text: String) = text.length / 3; override fun close() { opened += "$how closed" }; override fun open() { opened += how; if (how == "none") throw java.io.IOException("no such chip") }
            override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { val a = when { how == "wrong" -> "## ## the the 0 0"; "How many books" in user -> "48 books came, and the key is in the blue box by the door."; "library open" in user -> "It opens on Friday at 9."; how == "dies" -> throw java.io.IOException("The notes engine stopped"); "missing" in user -> "none"; else -> told }; onText(a); return a } }
        fun run(gpu: String, cpu: String = "fine"): Boolean { opened.clear(); app.bench.rest(); val id = call("Leo Martin"); app.bench.chip = { _, g, _, _ -> Fake(g, if (g) gpu else cpu) }; app.bench.again(id, words = false); wait("the engine", 60) { opened.any { !it.endsWith("closed") } }; wait("the notes", 60) { app.store.call(id)!!.stage == Stage.READY && !app.bench.busy }; app.bench.rest(); return app.store.notes(id)!!.let { println("$gpu $cpu: $opened, by ${it.by}, ${it.topics.size} topics, ${app.prefs.chip.takeLast(8)}, ${app.pace.trouble}"); it.told } }
        assertTrue(run("wrong")); assertEquals(listOf("wrong", "wrong closed", "fine"), opened.take(3)); assertTrue(app.prefs.chip.endsWith(" cpu")); assertEquals("cpu", app.pace.engine)
        assertTrue(run("right")); assertEquals("fine", opened.first { !it.endsWith("closed") }, "what failed once is not tried again: $opened")
        app.prefs.chip = ""; assertTrue(run("none")); assertEquals("fine", opened.filter { !it.endsWith("closed") }[1]); app.prefs.chip = ""; assertTrue(run("dies"), "$opened"); assertTrue(app.prefs.chip.endsWith(" cpu"), app.prefs.chip)
        app.prefs.chip = ""; assertTrue(run("right")); assertEquals("right", opened.first { !it.endsWith("closed") }); assertTrue(app.prefs.chip.endsWith(" gpu")); assertEquals("gpu", app.pace.engine); assertEquals(410, app.pace.last(com.jubayed.baithak.data.Pace.Of.WRITES) ?: 410)
        // Neither chip can: what the rules find is there to read, and an older model gets its turn again.
        app.prefs.chip = ""; assertFalse(run("none", "none")); assertTrue(app.prefs.chip.endsWith(Models.NONE), app.prefs.chip); val w = Fuller.was[0]; val old = File(app.bench.models.root, w.id + "/" + w.file).apply { parentFile.mkdirs(); writeText("y") }; assertEquals(old, app.bench.models.brain)
        app.prefs.chip = ""; app.prefs.broken = ""; assertEquals(f, app.bench.models.brain); app.bench.models.removeBrain()
    }

    /**
     * The real way: the service, spoken to as from another process, with Google's engine for this computer (-Dbaithak.real, and -Djava.library.path with its folder). There is
     * no graphics chip here, so it has to say so and go on with the processor.
     */
    @Test fun beside() {
        val g = System.getProperty("baithak.real")?.let(::File); assumeTrue(g != null && "/lm" in System.getProperty("java.library.path").orEmpty()); Fuller.pack = kept; val m = app.bench.models; val to = File(m.root, kept.id + "/" + kept.files.single()).apply { parentFile.mkdirs() }; Files.createSymbolicLink(to.toPath(), g!!.toPath()); val made = ArrayList<com.jubayed.baithak.work.QuickService>()
        val s = Robolectric.buildService(com.jubayed.baithak.work.QuickService::class.java).create().get(); made += s; shadowOf(app).setComponentNameAndServiceForBindService(android.content.ComponentName(app, com.jubayed.baithak.work.QuickService::class.java), s.onBind(Intent()))
        val w = Fuller.was[0]; val old = File(m.root, w.id + "/" + w.file).apply { parentFile.mkdirs(); writeText("the one before") }
        app.prefs.chip = ""; val id = call("Nadia Rahman"); app.bench.again(id, words = false); wait("the notes", 150) { app.store.notes(id)!!.told && app.store.call(id)!!.stage == Stage.READY && !app.bench.busy }
        val n = app.store.notes(id)!!; println("${n.by}: ${n.title}, ${n.topics.map { it.title }}; ${app.pace.engine}, writes ${app.pace.last(com.jubayed.baithak.data.Pace.Of.WRITES)}, ${app.prefs.chip.takeLast(4)}, ${app.pace.trouble}"); assertEquals("cpu", app.pace.engine); assertTrue(app.prefs.chip.endsWith(" cpu")); assertTrue(n.topics.size > 2); assertFalse(old.exists(), "the old model goes once the new one has worked"); app.bench.rest()
    }

    /** With the very model that the app offers, already on the phone: -Dbaithak.real=gemma-4-E2B-it.litertlm. Its notes go all the way to the page. */
    @Test fun real() {
        near()
        val g = System.getProperty("baithak.real")?.let(::File); assumeTrue(g != null); Fuller.pack = kept; val m = app.bench.models; val to = File(m.root, kept.id + "/" + kept.files.single()).apply { parentFile.mkdirs() }; Files.createSymbolicLink(to.toPath(), g!!.toPath())
        assertEquals(kept.bytes, g.length()); assertTrue(m.hasFuller); val id = call("Nadia Rahman"); app.store.tasks(id).forEach { println("  rules [${it.task.owner}] ${it.task.text} <${it.task.due?.date} ${it.task.due?.said}> ${it.task.agreed} ${it.task.from}") }; app.bench.fullerNow(); wait("the notes", 280) { app.store.notes(id)!!.told && app.store.call(id)!!.stage == Stage.READY }
        val n = app.store.notes(id)!!; println(n.by + ": " + n.title); println("GIST " + app.store.call(id)!!.gist); n.overview.forEach { println("  ~ " + it.text) }; app.store.tasks(id).forEach { println("  [${it.task.owner}] ${it.task.text} <${it.task.due?.date}>") }; n.chapters.forEach { println("  # ${it.title}: ${it.points.size}") }
        assertTrue(n.overview.isNotEmpty() && n.topics.size > 2 && n.chapters.size > 2 && app.store.tasks(id).any { "runbook" in it.task.text }); System.getProperty("baithak.told")?.let { p -> File(p).writeText(com.jubayed.baithak.core.Saved.write(n) + "\n" + app.store.tasks(id).joinToString("\n") { it.task.run { listOf(owner, ownerName ?: "", text, due?.let(com.jubayed.baithak.core.Saved::day) ?: "", agreed, from.joinToString(",")).joinToString("\t") } }) }
        println("PACE " + app.pace.last(com.jubayed.baithak.data.Pace.Of.TOLD) + " s, " + app.pace.last(com.jubayed.baithak.data.Pace.Of.BRAIN) + " MB")
    }

    /** While a call goes on, the download steps aside, and no fuller summary is written; both go on by themselves after it. */
    @Test fun callFirst() {
        val id = call("Nadia"); val m = app.bench.models; val live = app.store.begin(System.currentTimeMillis(), Source.CALL, app = "com.whatsapp", name = "Leo"); Live.call = live.id; val t = Thread { m.fetch(listOf(Fuller.pack)) }.apply { start() }
        wait("the pause") { (m.fetch as? Models.Fetch.Going)?.waits == R.string.fetch_call }; Thread.sleep(600); assertTrue(asked.isEmpty(), "$asked"); Live.call = null; app.store.forget(live.id)
        wait("the download") { m.hasFuller }; t.join(5_000)
        val other = app.store.begin(System.currentTimeMillis(), Source.CALL, app = "com.whatsapp", name = "Leo"); Live.call = other.id; app.bench.fullerNow(); Thread.sleep(2_500); assertFalse(app.bench.fuller); assertEquals(Stage.NOTES, app.store.call(id)!!.stage); assertTrue(app.store.notes(id) != null, "the notes that were there can still be read")
        Live.call = null; app.store.forget(other.id); app.bench.wake(); var worked = false; wait("the notes", 200) { if (app.bench.fuller) worked = true; worked && app.store.call(id)!!.stage == Stage.READY }
    }

    /** A long meeting is being sorted when the next call comes in: it steps aside, and afterwards goes on where it was instead of from the start. */
    @Test fun stepsAside() {
        val m = app.bench.models; val to = File(m.root, Fuller.pack.id + "/" + Fuller.pack.files.single()).apply { parentFile.mkdirs() }; Files.createSymbolicLink(to.toPath(), file!!.toPath()); assertTrue(m.brain != null)
        val id = call("Nadia"); val s = app.store; val all = s.rows(id); var t = s.call(id)!!.ms; s.writableDatabase.beginTransaction(); for (k in 1..6) for (r in all) { val d = r.to - r.from; s.writableDatabase.execSQL("INSERT INTO row(call, who, a, b, text, voice) VALUES(?,?,?,?,?,?)", arrayOf<Any?>(id, r.who.ordinal, t, t + d, r.text + " That was week $k.", r.voice)); t += d + 700 }; s.writableDatabase.setTransactionSuccessful(); s.writableDatabase.endTransaction(); s.length(id, t); s.writableDatabase.execSQL("UPDATE call SET notes=NULL, title=NULL, short=NULL WHERE id=$id")
        val half = File(app.filesDir, "half/$id"); fun there() = half.listFiles().orEmpty().filter { !it.name.endsWith(".part") }.associate { it.name to it.lastModified() }
        app.bench.again(id, words = false); wait("the first two answers", 300) { there().size >= 2 }; val live = s.begin(System.currentTimeMillis(), Source.CALL, app = "com.whatsapp", name = "Leo"); Live.call = live.id; wait("it stepping aside", 60) { !app.bench.fuller }; val before = there()
        assertEquals(Stage.NOTES, s.call(id)!!.stage); assertTrue(before.size >= 2); Live.call = null; s.forget(live.id); app.bench.wake(); wait("it going on", 60) { app.bench.fuller }; wait("more answers", 300) { there().size > before.size || s.call(id)!!.stage == Stage.READY }; if (half.exists()) assertEquals(before, there().filterKeys { it in before }, "what was said is not asked again")
        // Then the phone stops the model's program, though not the app: it is started again, for the rest only.
        fun program() = ProcessHandle.current().descendants().toList().filter { "llama" in it.info().command().orElse("") }
        if (s.call(id)!!.stage != Stage.READY) { wait("the program", 60) { program().isNotEmpty() || s.call(id)!!.stage == Stage.READY }; val had = there(); program().forEach { it.destroyForcibly() }; wait("it going on again", 240) { there().size > had.size || s.call(id)!!.stage == Stage.READY } }
        wait("the notes", 600) { s.call(id)!!.stage == Stage.READY && !app.bench.busy }; assertFalse(half.exists()); assertNull(s.call(id)!!.trouble); println("${before.size} answers before the call came in; in the end by ${s.notes(id)!!.by}, trouble ${s.call(id)!!.trouble}")
    }

    /** A file that is not the one that was promised is thrown away, and said so. */
    @Test fun wrongFile() { val m = app.bench.models; Fuller.pack = pack("0".repeat(64)); assertFalse(m.fetch(listOf(Fuller.pack))); assertTrue((m.fetch as Models.Fetch.Stopped).fuller); assertNull(m.brain); assertTrue(File(app.cacheDir, "part").listFiles().orEmpty().isEmpty()) }

    /** Android stopped the app in the middle: when the service comes back without a word, the download goes on. */
    @Test fun goesOn() {
        val m = app.bench.models; breaks = 1; app.prefs.getting = Fuller.pack.id; File(app.cacheDir, "part").mkdirs(); File(app.cacheDir, "part/fuller-test-0").writeBytes(file!!.readBytes().copyOf(5_000_000))
        Robolectric.buildService(CallService::class.java).create().get().onStartCommand(null, 0, 1); wait("the download") { m.hasFuller }; assertTrue(asked.first().startsWith("bytes=5000000-"), "$asked"); assertEquals(sum(file), sum(m.brain!!)); wait("the end") { app.prefs.getting == null }
    }
}
