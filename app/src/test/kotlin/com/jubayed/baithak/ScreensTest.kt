package com.jubayed.baithak

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.When
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.brain.Fuller
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.speech.WordTimes
import com.jubayed.baithak.core.voice.VoiceModels
import com.jubayed.baithak.data.Pace
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Source
import com.jubayed.baithak.data.Stage
import com.jubayed.baithak.ui.whoSheet
import com.jubayed.baithak.ui.ruleSheet
import com.jubayed.baithak.ui.PacePage
import com.jubayed.baithak.ui.AppsPage
import com.jubayed.baithak.ui.CallPage
import com.jubayed.baithak.ui.Desk
import com.jubayed.baithak.ui.Edges
import com.jubayed.baithak.ui.Flow
import com.jubayed.baithak.ui.Home
import com.jubayed.baithak.ui.LivePage
import com.jubayed.baithak.ui.MainActivity
import com.jubayed.baithak.ui.PersonPage
import com.jubayed.baithak.ui.SearchPage
import com.jubayed.baithak.ui.SettingsPage
import com.jubayed.baithak.ui.SetupPage
import com.jubayed.baithak.ui.taskSheet
import com.jubayed.baithak.ui.wobble
import com.jubayed.baithak.work.Bench
import com.jubayed.baithak.work.Live
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Opens every page with real notes in it, moves through it as a hand would, and keeps a picture of each to look at. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-420dpi")
class ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val root = File(System.getProperty("baithak.root")!!)
    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private lateinit var window: ActivityController<MainActivity>
    private val a get() = window.get()
    private val only = System.getProperty("baithak.only")?.split(',')

    @Before fun start() { shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 8L shl 30; availMem = 4L shl 30 }); Live.call = null; app.store.forgetEverything() }
    @After fun stop() { Live.call = null }

    /** A written meeting, as if it had been heard. */
    private fun meeting(file: String, name: String?, began: LocalDateTime, stage: Stage = Stage.READY, group: Boolean = false, from: String = "com.whatsapp"): Call {
        val s = app.store; val c = s.begin(ms(began), Source.CALL, app = from, name = name, group = group); var t = 1_000L
        File(root, "testdata/meetings/$file").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { l ->
            val (who, said) = l.split('\t'); val len = 400L + said.length * 65; s.add(c.id, if (who == "me") Who.ME else Who.THEM, t, t + len); val words = said.removePrefix("+"); val n = WordTimes.split(words).size
            s.nextWordless(c.id)!!.id.let { id -> s.words(id, words, WordTimes.write(IntArray(n) { (it * len / n).toInt() })); who.toIntOrNull()?.let { v -> s.give(id, v) } }; t += len + if (said.startsWith("+")) 100 else 700
        }
        // A call of several: their voices told apart, and the names that were said picked up.
        s.rows(c.id).maxOf { it.voice }.takeIf { it > 1 }?.let { n -> s.voices(c.id, n); com.jubayed.baithak.core.voice.WhoIsWho.guess(s.transcript(c.id)).forEach { (v, x) -> s.call(c.id, v, x, sure = false) } }
        s.length(c.id, t); s.lanes(c.id, Bench.lanes(s.rows(c.id), t)); s.mark(c.id, t / 3); s.mark(c.id, t * 3 / 4)
        if (stage == Stage.READY) s.notes(c.id, Engine(s.call(c.id)!!.info).notes(s.transcript(c.id), s.marks(c.id))) else s.stage(c.id, stage)
        return s.call(c.id)!!
    }

    /** Lets everything that is on its way arrive. */
    private fun settle(ms: Long = 900) { val l = shadowOf(Looper.getMainLooper()); repeat(4) { l.idleFor(java.time.Duration.ofMillis(60)); while (Desk.busy) { Thread.sleep(1); l.idleFor(java.time.Duration.ofMillis(1)) } }; if (org.robolectric.shadows.ShadowChoreographer.isPaused()) repeat((ms / 8).toInt()) { l.idleFor(java.time.Duration.ofMillis(8)) } else l.idleFor(java.time.Duration.ofMillis(ms)); while (Desk.busy) { Thread.sleep(1); l.idleFor(java.time.Duration.ofMillis(1)) }; l.idle() }
    private fun shoot(name: String, wait: Boolean = true) {
        if (wait) settle(); val v = a.window.decorView; val b = if (System.getProperty("robolectric.pixelCopyRenderMode") == "hardware") frame() else Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        val f = File(System.getProperty("shots")!!, "$name.png"); f.parentFile.mkdirs(); f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun open(state: Bundle? = null): MainActivity { window = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN)); if (state == null) window.setup() else window.create(state).start().restoreInstanceState(state).resume().visible(); settle(); bars(); return a }
    /** The room that a phone's clock and gesture line take. */
    private fun bars() { val i = android.view.WindowInsets.Builder().setInsets(android.view.WindowInsets.Type.statusBars(), android.graphics.Insets.of(0, a.stage.resources.displayMetrics.density.times(38).toInt(), 0, 0)).setInsets(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, a.stage.resources.displayMetrics.density.times(20).toInt())).build(); a.stage.dispatchApplyWindowInsets(i); settle(100) }
    private fun find(v: View, t: (View) -> Boolean): View? = if (t(v)) v else (v as? ViewGroup)?.let { g -> (g.childCount - 1 downTo 0).firstNotNullOfOrNull { find(g.getChildAt(it), t) } }
    private fun words(s: String) = find(a.stage) { it is TextView && it.isShown && it.text.toString() == s } ?: error("no “$s” on the page")
    private fun flow() = find(a.stage.top.view) { it is Flow && it.isShown && it.translationX == 0f } as Flow
    private fun press(v: View) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; assertTrue(x!!.performClick()) }
    private fun density() = a.resources.displayMetrics.density

    private fun fill(): Triple<Call, Call, Call> {
        val c = meeting("release-call.tsv", "Nadia Rahman", day()); told(c); meeting("planning-call.tsv", "Leo Martin", day().minusDays(3)); meeting("client-call.tsv", "Nadia Islam", day().minusDays(1).withHour(12), from = "com.facebook.orca"); meeting("ghor-bhara.tsv", "রহিম ভাই", day().minusDays(1).withHour(17), from = "phone")
        meeting("planning-call.tsv", null, day().withHour(9).withMinute(5), Stage.WORDS); val g = meeting("team-call.tsv", "Launch team", day().withHour(8), group = true, from = "org.telegram.messenger")
        app.store.listen = listOf("Sunbase", "Kubernetes", "Priya Sen"); app.store.add(null, Task(Owner.ME, "Pay the generator bill", emptyList(), When(LocalDateTime.now().toLocalDate())))
        app.store.open().filter { it.call == g.id }.take(1).forEach { app.store.done(it.id, true) }; return Triple(c, g, c)
    }
    private fun day() = LocalDateTime.now().withHour(10).withMinute(2)
    /** The notes that the offered model wrote of this very call, as FullerTest.real saved them: -Dbaithak.told=file, in both. */
    private fun told(c: Call, by: String = "baithak.told") {
        val l = System.getProperty(by)?.let(::File)?.takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() } ?: return
        val tasks = l.drop(1).map { it.split('\t') }.map { Task(Owner.valueOf(it[0]), it[2], it[5].split(',').mapNotNull(String::toIntOrNull), com.jubayed.baithak.core.Saved.day(it[3].ifEmpty { null }), it[4] == "true", ownerName = it[1].ifEmpty { null }) }
        app.store.notes(c.id, com.jubayed.baithak.core.Saved.read(l[0], tasks))
    }
    private fun on(part: String, does: () -> Unit) { if (only == null || part in only) does() }

    private fun all(tone: String) {
        on("empty") { open(); shoot("$tone-00-empty"); window.pause().stop().destroy() }
        val (c, g, _) = fill(); open(); val d = density()
        on("home") { shoot("$tone-01-home"); flow().jump(8, (90 * d).toInt()); shoot("$tone-01-home-more"); flow().jump(0); a.stage.top.let { (it as Home).turn(1) }; shoot("$tone-02-todo"); (a.stage.top as Home).turn(0); settle() }
        on("call") { a.go(CallPage(a, c.id)); shoot("$tone-03-call"); val f = flow(); f.jump(8, (110 * d).toInt()); shoot("$tone-04-call-more"); press(words("Transcript")); shoot("$tone-05-words"); a.back(); settle(); if (a.stage.pages.size > 1) a.back(); settle() }
        on("group") { a.go(CallPage(a, g.id)); shoot("$tone-06-group"); val f = flow(); f.jump(9, (110 * d).toInt()); shoot("$tone-07-group-who"); f.jump(0); settle(); press(words("Transcript")); shoot("$tone-09-group-words"); a.back(); settle() }
        on("sheets") { a.go(CallPage(a, c.id)); settle(); taskSheet(a, app.store.tasks(c.id).first()); shoot("$tone-10-task"); a.back(); settle(); press(find(a.stage.top.view) { it.contentDescription == "More" }!!); shoot("$tone-11-menu"); a.back(); settle(); a.back(); settle() }
        on("person") { a.go(PersonPage(a, "Leo Martin")); shoot("$tone-12-person"); a.back(); settle() }
        on("setup") { a.go(SetupPage(a)); shoot("$tone-13-setup"); a.back(); settle() }
        on("settings") { a.go(SettingsPage(a)); shoot("$tone-14-settings"); flow().jump(9); shoot("$tone-15-settings-more"); a.back(); settle() }
        on("apps") {
            press(find(a.stage.top.view) { it.contentDescription == "Telegram" && it.isShown }!!); shoot("$tone-40-home-telegram"); a.back(); settle()
            val pm = shadowOf(app.packageManager); for (k in listOf("com.whatsapp", "org.telegram.messenger", "com.facebook.orca", "com.imo.android.imoim", "us.zoom.videomeetings")) { val n = android.content.ComponentName(k, "$k.Main"); pm.installPackage(android.content.pm.PackageInfo().apply { packageName = k; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = k } }); pm.addActivityIfNotPresent(n); pm.addIntentFilterForActivity(n, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }) }
            app.prefs.rules = mapOf("com.imo.android.imoim" to "off"); a.go(AppsPage(a)); shoot("$tone-41-apps"); press(words("Telegram")); shoot("$tone-42-app"); a.back(); settle(); a.back(); settle(); ruleSheet(a, "phone") {}; shoot("$tone-43-sim"); a.back(); settle(); app.prefs.rules = emptyMap()
            Live.asking = "com.discord"; Live.fresh = true; App.changed(); shoot("$tone-44-ask-new"); Live.asking = null; Live.fresh = false; App.changed(); settle()
            app.store.refused(c.id); a.go(CallPage(a, c.id)); shoot("$tone-45-refused"); a.back(); settle(); a.go(CallPage(a, g.id)); settle(); app.store.inIt(g.id, listOf("Priya Sen", "Farhan")); whoSheet(a, g.id) {}; shoot("$tone-46-who"); a.back(); settle(); a.back(); settle()
        }
        on("pace") { val p = app.pace; for ((k, v) in mapOf(Pace.Of.COST to 74, Pace.Of.HEAT to 352, Pace.Of.RESTED to 38, Pace.Of.OPEN to 412, Pace.Of.FAST to 620, Pace.Of.BATTERY to 310, Pace.Of.MINUTES to 31, Pace.Of.WARM to 312, Pace.Of.REST to 96, Pace.Of.CALL to 148, Pace.Of.WORDS to 870, Pace.Of.BRAIN to 2_900, Pace.Of.TOLD to 214)) p.add(k, v); repeat(990) { p.frame(8f, true) }; repeat(9) { p.frame(21f, false) }; a.go(PacePage(a)); shoot("$tone-47-pace"); flow().jump(6); shoot("$tone-48-pace-more"); a.back(); settle() }
        on("search") { a.go(SearchPage(a)); shoot("$tone-16-search"); (find(a.stage.top.view) { it is android.widget.EditText } as android.widget.EditText).setText("rollback"); shoot("$tone-17-found"); a.back(); settle() }
        on("anew") {
            // Notes that say who wrote them; and a call that has its notes while newer ones are written.
            val n = app.store.notes(c.id)!!; app.store.notes(c.id, n.copy(by = Fuller.better.files.single().substringBeforeLast('.'), made = System.currentTimeMillis(), took = 184)); a.go(CallPage(a, c.id)); settle(); flow().jump(40); shoot("$tone-37-by"); a.back(); settle()
            app.store.stage(c.id, Stage.NOTES); App.changed(); shoot("$tone-38-home-anew"); a.go(CallPage(a, c.id)); shoot("$tone-39-call-anew")
            fun doing(v: Bench.Doing?) { Bench::class.java.getDeclaredField("doing").apply { isAccessible = true }.set(app.bench, v); Bench::class.java.getDeclaredField("fuller").apply { isAccessible = true }.set(app.bench, v != null); App.changed() }
            // On its way, the glass plain and nothing moving by itself; and on hold.
            doing(Bench.Doing(c.id, Bench.What.NOTES, .42f, 3)); shoot("$tone-40-call-writing"); app.bench.held = true; shoot("$tone-41-call-held"); a.back(); settle(); shoot("$tone-42-home-held"); app.prefs.held = false; doing(null); app.store.stage(c.id, Stage.READY); app.store.notes(c.id, n); App.changed(); settle()
        }
        on("again") {
            Live.again = c.id; Live.asking = "com.whatsapp"; App.changed(); shoot("$tone-20-home-again"); a.go(CallPage(a, c.id)); shoot("$tone-21-call-again"); a.back(); settle(); Live.again = null; App.changed(); shoot("$tone-22-home-asking"); Live.asking = null
            val old = File(app.filesDir, "models"); for (f in SpeechModel.SMALL.pack.files) File(old, SpeechModel.SMALL.pack.id + "/" + f).apply { parentFile.mkdirs(); writeText("x") }; app.prefs.speech = SpeechModel.SMALL; App.changed(); shoot("$tone-23-home-better"); a.go(SetupPage(a, choose = true)); shoot("$tone-24-models"); a.back(); settle(); old.deleteRecursively()
            app.store.sound(c.id).writeBytes(ByteArray(64)); a.go(CallPage(a, c.id)); settle(); press(find(a.stage.top.view) { it.contentDescription == "Share" }!!); shoot("$tone-25-share"); a.back(); settle(); a.back(); settle()
        }
        on("fuller") {
            // The offer of fuller summaries, its download, and notes that a language model has told.
            val old = File(app.filesDir, "models"); for (f in SpeechModel.BEST.pack.files) File(old, SpeechModel.BEST.pack.id + "/" + f).apply { parentFile.mkdirs(); writeText("x") }; prefs("ear", com.jubayed.baithak.core.wire.EarLine.State(1, null, false, "on", false, false, null, null, emptyList())); App.changed(); shoot("$tone-26-home-offer")
            // Someone with the notes model of an earlier version is offered the faster one.
            val w = com.jubayed.baithak.core.brain.Fuller.was[0]; File(old, w.id + "/" + w.file).apply { parentFile.mkdirs(); writeText("x") }; App.changed(); shoot("$tone-27-home-faster"); File(old, w.id).deleteRecursively(); App.changed(); settle()
            fun fetch(v: com.jubayed.baithak.data.Models.Fetch?) { com.jubayed.baithak.data.Models::class.java.getDeclaredField("fetch").apply { isAccessible = true }.set(app.bench.models, v); App.changed() }
            a.go(CallPage(a, c.id)); settle(); val f = flow(); f.jump(5, (150 * d).toInt()); shoot("$tone-27-call-facts"); f.jump(f.cells.size - 1, (400 * d).toInt()); shoot("$tone-28-call-end"); a.back(); settle()
            fetch(com.jubayed.baithak.data.Models.Fetch.Going(.42f, false, true)); shoot("$tone-29-home-fetch"); fetch(null)
            a.go(SettingsPage(a)); settle(); flow().let { it.jump(it.index("brain"), (300 * d).toInt()) }; settle(); press(words(app.getString(R.string.set_brain))); shoot("$tone-30-fuller-sheet"); a.back(); settle(); a.back(); settle()
            val n = app.store.notes(c.id)!!; fun line(t: String, vararg i: Int) = com.jubayed.baithak.core.Line(t, i.toList())
            app.store.notes(c.id, n.copy(by = "test", overview = listOf(line("The release is ready except for the database migration, which takes 40 minutes and does not fit the production window in one go.", 3), line("You and Leo agreed to split it into two steps and to test the rollback on Thursday at three.", 6), line("Four servers are enough for now; the number is looked at again in March.", 9)), points = listOf(line("All tests are green on staging.", 3), line("Three customers complained about a slow login page.", 12), line("The certificate runs out on January 5.", 15), line("Demo data is needed for the client visit on Monday.", 18), line("The invoice waits for an approval email.", 20), line("Images on the login page are too large.", 21)))); a.go(CallPage(a, c.id)); settle(); shoot("$tone-31-call-told"); flow().jump(1, (100 * d).toInt()); shoot("$tone-32-call-points"); a.back(); settle(); old.deleteRecursively()
        }
        on("topics") {
            // A long meeting: while it is being sorted, when it is done, and when it went wrong.
            val l = meeting("team-call.tsv", "Product team", day().plusMinutes(20), group = true); app.store.length(l.id, 5_880_000)
            val n = app.store.notes(l.id)!!
            fun line(t: String, vararg i: Int) = com.jubayed.baithak.core.Line(t, i.toList())
            fun topic(t: String, r: String, min: Int, vararg p: String) = com.jubayed.baithak.core.Topic(t, r, p.mapIndexed { i, x -> line(x, 3 + i * 4) }, min * 60_000L)
            val topics = listOf(topic("Launch date of the new app", "The launch moves to January 19, so that the payment flow can be tested with real cards first.", 24, "The store review took nine days last time, and nobody expects it to be quicker now.", "Marketing can move its campaign by one week without paying again.", "Priya wants two weeks between the last fix and the launch."),
                topic("Payment flow", "Farhan fixes the double charge by Friday; the rest waits until after the launch.", 31, "Eleven customers were charged twice in the test with real cards.", "The bank sends its answer twice when the network is slow."), topic("Support after the launch", "Still open: nobody has said who answers on the first weekend.", 12, "Last time 140 tickets came in on the first two days.", "Leo can take Saturday, but not Sunday."), topic("Budget for ads", "The team stays at $6,000 until the first week's figures are in.", 9, "Priya asked for $10,000.", "Half of last year's ads brought nobody who stayed."))
            fun doing(v: Bench.Doing?) { Bench::class.java.getDeclaredField("doing").apply { isAccessible = true }.set(app.bench, v); Bench::class.java.getDeclaredField("fuller").apply { isAccessible = true }.set(app.bench, v != null); App.changed() }
            app.store.stage(l.id, Stage.NOTES)
            app.store.sofar(l.id, n.copy(title = "", overview = emptyList(), decisions = emptyList(), questions = emptyList(), facts = emptyList(), people = emptyList(), points = emptyList(), by = "test", topics = topics.take(2))); app.store.writableDatabase.execSQL("UPDATE call SET title=NULL, short=NULL WHERE id=${l.id}"); doing(Bench.Doing(l.id, Bench.What.NOTES, .42f, 9)); shoot("$tone-50-home-sorting"); a.go(CallPage(a, l.id)); shoot("$tone-51-call-sorting"); a.back(); settle(); doing(null)
            app.store.notes(l.id, n.copy(title = "Launch plan for the new app", overview = listOf(line("The launch moves to January 19, because customers were charged twice in the last test.", 3), line("Farhan fixes the double charge by Friday, and Priya tells the store and marketing about the new date.", 6), line("Who answers customers on the first weekend is still open.", 9)), points = emptyList(), facts = emptyList(), by = "test", topics = topics)); app.store.stage(l.id, Stage.READY); a.go(CallPage(a, l.id)); shoot("$tone-52-call-topics"); flow().jump(flow().index("h-topics"), 0); shoot("$tone-53-topics"); press(words("Payment flow")); shoot("$tone-54-topic-open"); val f = flow(); f.jump(f.index("t3"), 0); shoot("$tone-55-after-topics")
            com.jubayed.baithak.ui.Paper.make(app, app.store.call(l.id)!!, app.store.notes(l.id)!!, app.store.tasks(l.id), Sheets("$tone-56-paper")); a.back(); settle()
            app.store.stage(l.id, Stage.READY, Bench.FAILED); a.go(CallPage(a, l.id)); shoot("$tone-57-call-failed"); a.back(); settle(); a.go(PacePage(a)); app.pace.trouble(IllegalStateException("x")); settle(); a.back(); settle(); a.go(PacePage(a)); settle(); flow().let { it.jump(it.cells.size - 1, 0) }; shoot("$tone-58-trouble"); a.back(); settle(); app.store.forget(l.id)
        }
        on("guide") {
            // A call in which somebody shows how something is done: it becomes a document to work from.
            val h = meeting("handover-call.tsv", "Nightjar Radio", day().plusMinutes(40), group = true); val n = app.store.notes(h.id)!!; app.store.length(h.id, 760_000)
            fun line(t: String, vararg i: Int) = com.jubayed.baithak.core.Line(t, i.toList())
            app.store.notes(h.id, n.copy(title = "Getting a show onto the website", overview = listOf(line("A recorded show goes from the studio onto the website and into the podcast, in about 40 minutes for an hour of radio.", 3), line("From February three people take turns, while Nadia is on leave.", 3)), decisions = emptyList(), questions = emptyList(), facts = emptyList(), risks = emptyList(), points = emptyList(), by = "test",
                needs = listOf(line("The password manager: ask Omar for an invitation this week.", 23), line("The studio computer: the key for the upload is only there.", 26)),
                tools = listOf(com.jubayed.baithak.core.Tool("Archive disk", "The black disk in the drawer", "Every show as it was recorded", listOf(40)), com.jubayed.baithak.core.Tool("Admin page", "admin.nightjarradio.org", "Putting new episodes online", listOf(27)), com.jubayed.baithak.core.Tool("files.nightjarradio.org", "", "Where the files are uploaded", listOf(21))),
                steps = listOf(com.jubayed.baithak.core.Step("Make the file small", listOf(line("Open the terminal.", 17), line("Run `ffmpeg -i show-date -b:a 128k new-name.mp3` and wait about two minutes.", 17)), listOf(line("If the file is over 100 MB, the 128 was forgotten: do it again.", 19))), com.jubayed.baithak.core.Step("Put the episode online", listOf(line("Open `admin.nightjarradio.org`, click Shows, pick the show, then New Episode.", 27)))),
                troubles = listOf(com.jubayed.baithak.core.Trouble("The upload stops halfway", "That is the wifi. Plug in the yellow network cable and start the same line again.", listOf(24))), topics = listOf(com.jubayed.baithak.core.Topic("A second archive disk", "", listOf(line("The disk is about 80% full, and the board has not answered yet.", 42)), 60_000))))
            told(app.store.call(h.id)!!, "baithak.shown"); a.go(CallPage(a, h.id)); shoot("$tone-60-guide"); for ((k, at) in listOf("h-tools", "h-steps", "s0", "h-troubles", "h-topics").withIndex()) { val i = flow().index(at); if (i >= 0) { flow().jump(i, (150 * d).toInt()); shoot("$tone-6${k + 1}-guide-$at") } }
            com.jubayed.baithak.ui.Paper.make(app, app.store.call(h.id)!!, app.store.notes(h.id)!!, app.store.tasks(h.id), Sheets("$tone-66-paper")); a.back(); settle()
        }
        on("live") {
            val live = meeting("release-call.tsv", "Nadia Rahman", LocalDateTime.now().minusMinutes(12), Stage.LIVE); Live.call = live.id; Live.ear = "x"; Live.ms = 754_000; repeat(200) { val t = it / 17 % 3; Live.level(if (t == 0) .3f + .5f * wobble(it) else 0f, if (t != 0) .3f + .6f * wobble(it * 3) else 0f) }
            for (f in SpeechModel.BEST.pack.files) File(app.filesDir, "models/" + SpeechModel.BEST.pack.id + "/" + f).apply { parentFile.mkdirs(); writeText("x") }; App.changed()
            shoot("$tone-18-home-live"); a.go(LivePage(a)); shoot("$tone-19-live"); Live.call = null; settle()
        }
    }

    /** The sheets of a PDF as pictures. */
    private inner class Sheets(val name: String) : com.jubayed.baithak.ui.Paper.Press {
        private val all = ArrayList<Bitmap>()
        override fun page(number: Int): Canvas { val b = Bitmap.createBitmap(com.jubayed.baithak.ui.Paper.W * 2, com.jubayed.baithak.ui.Paper.H * 2, Bitmap.Config.ARGB_8888); b.eraseColor(-1); all += b; return Canvas(b).apply { scale(2f, 2f) } }
        override fun write(to: java.io.OutputStream) = all.forEachIndexed { i, b -> File(System.getProperty("shots")!!, "$name-${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun prefs(h: String, v: Any?) = com.jubayed.baithak.setup.Helper::class.java.getDeclaredField(h).apply { isAccessible = true }.set(app.helper, v)
    private fun global(k: String, v: Int) = android.provider.Settings.Global.putInt(app.contentResolver, k, v)
    /** Keeps a phone full of calls for [OpensTest], which knows nothing of how they are kept: -Dbaithak.keep=baithak.db */
    @Test fun handOn() { val to = System.getProperty("baithak.keep"); org.junit.Assume.assumeTrue(to != null); fill(); app.store.writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }; app.store.close(); app.getDatabasePath("baithak.db").copyTo(File(to!!), overwrite = true) }

    /** Setting up, one state of the phone after the other. The page goes along by itself. */
    @Test fun settingUp() {
        val models = File(app.filesDir, "models"); for (p in SpeechModel.BEST.pack.files) File(models, SpeechModel.BEST.pack.id + "/" + p).apply { parentFile.mkdirs(); writeText("x") }
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS); open(); a.go(SetupPage(a)); shoot("setup-1-notify"); shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS); shoot("setup-2-developer")
        global("development_settings_enabled", 1); shoot("setup-3-pair"); app.prefs.paired = true; global("adb_wifi_enabled", 1); shoot("setup-4-start"); prefs("wrong", "Wireless debugging is on, but the phone did not answer. Turn it off and on again."); shoot("setup-5-wrong"); prefs("wrong", null); prefs("doing", R.string.doing_start); shoot("setup-6-doing"); prefs("doing", null)
        prefs("ear", com.jubayed.baithak.core.wire.EarLine.State(1, null, false, "on", false, false, null, null, emptyList())); shoot("setup-7-done")
        a.back(); shoot("setup-8-home"); models.deleteRecursively()
    }

    // In motion

    /** What the phone's own renderer makes of the page now, corners cut and shadows cast. */
    private fun frame(): Bitmap { val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); var got = false; android.view.PixelCopy.request(a.window, b, { got = it == android.view.PixelCopy.SUCCESS }, android.os.Handler(Looper.getMainLooper())); shadowOf(Looper.getMainLooper()).idle(); assertTrue(got); return b }
    /** Pictures of what goes on after [does], one for each of the moments [at], side by side. */
    private fun film(name: String, vararg at: Long, does: () -> Unit) {
        settle(); does(); val l = shadowOf(Looper.getMainLooper()); var now = 0L; val all = at.map { t -> while (now < t) { l.idleFor(java.time.Duration.ofMillis(8)); now += 8; var n = 0; while (Desk.busy && n++ < 400) Thread.sleep(1); l.idle() }; frame() }
        val w = all[0].width / 2; val h = all[0].height / 2; val out = Bitmap.createBitmap((w + 12) * all.size, h, Bitmap.Config.ARGB_8888); val c = Canvas(out); c.drawColor(0xff777777.toInt()); all.forEachIndexed { i, b -> c.drawBitmap(b, null, android.graphics.Rect(i * (w + 12), 0, i * (w + 12) + w, h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
        val f = File(System.getProperty("shots")!!, "film-$name.png"); f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }; settle()
    }
    @Test fun moving() {
        // Frames come one by one, as on a phone, and not all at once.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(8))
        val (c, g, _) = fill(); open(); settle()
        on("open") { val card = find(a.stage.top.view) { it is com.jubayed.baithak.ui.HeroCard }!! as com.jubayed.baithak.ui.HeroCard; film("open", 16, 48, 96, 160, 260, 420) { card.card.performClick() }; film("back", 16, 48, 96, 160, 260, 420) { a.back() }; flow().jump(6, (300 * density()).toInt()); settle(); val row = find(a.stage.top.view) { it is com.jubayed.baithak.ui.CallRow && it.isShown }!!; film("row", 16, 48, 96, 160, 260, 420) { row.performClick() }; a.back(); settle() }
        on("side") { film("side", 16, 48, 96, 160, 260, 420) { press(find(a.stage.top.view) { it.contentDescription == "Settings" }!!) }; film("peek", 0, 16) { a.stage.peek(.6f) }; a.stage.unpeek(); settle(); a.back(); settle() }
        on("sheet") { film("sheet", 32, 64, 120, 200, 400) { press(find(a.stage.top.view) { it.contentDescription == "New" }!!) }; film("sheet-away", 32, 80, 140, 300) { a.back() } }
        on("tick") { (a.stage.top as Home).turn(1); film("tick", 16, 64, 140, 260, 420, 900) { press(find(flow()) { it is com.jubayed.baithak.ui.Tick }!!) } }
        on("turn") { a.go(CallPage(a, g.id)); settle(); film("turn", 16, 64, 140, 260, 420) { press(words("Transcript")) }; a.back(); settle() }
    }

    @Test fun everyPageByDay() = all("day")
    @Test @Config(qualifiers = "+night") fun everyPageByNight() = all("night")
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.5f) fun everyPageSmallWithLargeLetters() = all("large")
}
