package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.CallInfo
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Fixtures
import com.jubayed.baithak.core.Saved
import com.jubayed.baithak.core.Share
import com.jubayed.baithak.core.Typed
import com.jubayed.baithak.core.Utterance
import com.jubayed.baithak.core.Who
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Calls in which somebody shows how something is done, and answers as a small model gives them: mostly right, never quite as asked. */
class GuideTest {
    @Test fun whatIsTypedIsWrittenAsTyped() {
        for ((said, typed) in listOf(
            "You go to admin dot nightjarradio dot org and log in." to "You go to admin.nightjarradio.org and log in.", "From box01 dot shop dot net" to "From box01.shop.net",
            "Open repo dot shop dot net slash scripts slash make underscore list, copy it" to "Open repo.shop.net/scripts/make_list, copy it", "So cat slash etc slash hosts. This says twelve" to "So cat /etc/hosts. This says twelve",
            "you open nightjarradio dot org slash feed dot xml, and you look" to "you open nightjarradio.org/feed.xml, and you look", "It is on the site under news slash events." to "It is on the site under news slash events.",
            "then df dash h shows it" to "then df -h shows it", "free on slash var, because" to "free on /var, because", "systemctl disable dash dash now mailer" to "systemctl disable --now mailer", "sudo su dash oracle and then" to "sudo su - oracle and then",
            "You type ffmpeg dash i, then the file, then dash b colon a 128k" to "You type ffmpeg -i, then the file, then -b:a 128k", "You type scp, the file, and then upload at files dot nightjarradio dot org colon slash srv slash shows." to "You type scp, the file, and then upload@files.nightjarradio.org:/srv/shows.",
            "Write to nadia at brightwell dot com, she has it." to "Write to nadia@brightwell.com, she has it.", "ssh root at box01 dot shop dot net first" to "ssh root@box01.shop.net first", "It is https colon slash slash shop dot net slash docs" to "It is https://shop.net/docs",
            "systemctl status mail dash agent" to "systemctl status mail-agent", "tail dash f slash var slash log slash app dot log" to "tail -f /var/log/app.log"))
            assertEquals(typed, Typed.on(said))
        // Everyday talk keeps its words.
        for (t in listOf("He made a dash for the door.", "Put a dot at the end of the line.", "It is either or, slash both.", "We dash home now.", "Nothing to see here.", "Add a dash of salt.", "Look at it, dash or no dash.", "I will write to you at noon.")) assertEquals(t, Typed.on(t))
    }

    @Test fun jsonAsAModelLeavesIt() {
        fun titles(s: String) = ((Json.readLoose(s) as Map<*, *>)["topics"] as List<*>).map { (it as Map<*, *>)["title"] }
        assertEquals(listOf("A", "B"), titles("```json\n{\"topics\": [{\"title\": \"A\"}, {\"title\": \"B\"}]}\n```")); assertEquals(listOf("A", "B"), titles("Here it is:\n{\"topics\": [{\"title\": \"A\"} {\"title\": \"B\"},],}"))
        assertEquals(listOf("A \"big\" plan", "B"), titles("{\"topics\": [{\"title\": \"A \"big\" plan\", \"x\": 1}, {\"title\": \"B\"\n}]}")); assertEquals(listOf("A", "B"), titles("{\"topics\": [{\"title\": \"A\", \"points\": [\"one\", \"two\"]}, {\"title\": \"B\", \"points\": [\"thr"))
        assertEquals(listOf("one", "two"), ((Json.readLoose("{\"l\": [\"one\"\n \"two\"]}") as Map<*, *>)["l"])); assertNull(Json.readLoose("I can't do that.")); assertNull(Json.readLoose(""))
    }

    private val said = java.io.File(generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "testdata/meetings").isDirectory }, "testdata/meetings/handover-call.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
    private val talk = said.let { l -> var t = 0L; l.mapIndexed { n, (who, x) -> val d = 400L + x.length * 65; Utterance(n + 1, if (who == "me") Who.ME else Who.THEM, t, t + d, x, voice = who.toIntOrNull() ?: 0).also { t += d + 500 } } }
    private val info = CallInfo(Fixtures.tuesday, "Nightjar Radio", group = true, voices = 3, people = mapOf(1 to "Nadia", 2 to "Leo", 3 to "Priya"))
    /** Answers in the order they are asked for, by the words of the question. */
    private inner class Told(val steps: String, val lists: String = "none", val others: String = "none", val tasks: String = "{\"tasks\": []}", val rest: String = "none", override val context: Int = 8_192) : Brain {
        val asked = ArrayList<Pair<Int, String>>(); override val free = true; var most = 0; override fun count(text: String) = text.length / 3; override fun close() = Unit; private var once = false
        override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { asked += past.size to user; assertNull(grammar); most = maxOf(most, past.sumOf(::count) + count(user) + maxTokens)
            return when { "as instructions" in user -> if (once) rest else steps.also { once = true }; "goes on after that" in user -> rest; "three lists" in user -> lists; "What else was said" in user -> others; "to-dos" in user -> tasks; "Now sum up" in user -> "{\"title\": \"Procedure for getting a show into the podcast\", \"gist\": \"The call detailed the step-by-step process for getting a show onto the website and into the podcast.\", \"summary\": \"The archive disk is about 80% full, and You needs a second one before summer.\"}"; else -> "none" }.also { onText(it) } }
    }
    private fun notes(b: Brain) = Scribe(b, info, talk, Engine(info).notes(talk)).write("test")

    @Test fun aHandoverBecomesInstructions() {
        val b = Told("""## 1. Make the file small
1. Type `ffmpeg -i show-date -b:a 128k new-name.mp3` and press enter.
2. Wait about two minutes, until it is done.
! What to watch out for in this step: none
! If yours is over a hundred megabytes, you forgot the 128.

## Upload the file
- Type `scp new-name.mp3 uploads@files.nightjarradio.org:/srv/shows`.
- Reboot the computer with `shutdown -r now`.
- Copy it to `backup.nightjarradio.com` too.
! Permission denied means a wrong passphrase.

## Put the episode on the website
1. Open `admin.nightjaradio.org` and log in with your own name.
2. Click **Shows**, then pick the show, then New Episode.
3. Pick the show.
4. Make a square image of 1400 by 1400 pixels.
5. Make a square image of 1200 by 1200 pixels.
""", """**BEFORE YOU START**
- An invitation to the password manager: ask Omar this week.
- Accounts, groups, access, programs: one per line
- A company car | not mentioned
**TOOLS**
- Admin page | `admin.nightjarradio.org` | putting new episodes on the website
- Audacity: cutting the show
name | address or where to find it, or - | what it is used for
- files.nightjarradio.org - the upload server
**PROBLEMS**
- The sound from the phone line is rough | Try to fix it with effects, and say in the text that it was live outdoors.
- The coffee machine is broken | Call the vendor in Lisbon.
""", "## Music List\n- Every song has to be in Playlog by the end of the month, otherwise the station pays a flat fee of 200 euros.\n- none", "```json\n[{\"who\": \"Leo\", \"task\": \"Ask Omar for the password manager\", \"due\": \"tomorrow\"} {\"who\": \"You\", \"text\": \"Click Shows, then pick the show, then New Episode\", \"due\": \"\"}]\n```")
        val n = notes(b); val s = n.steps
        assertEquals(listOf("Make the file small", "Upload the file", "Put the episode on the website"), s.map { it.title })
        // A name that the model gave the file is fine, made of what was said; a command that nobody named is not, nor an address.
        assertEquals("Type `ffmpeg -i show-date -b:a 128k new-name.mp3` and press enter.", s[0].does[0].text); assertTrue(s[0].does[0].from.isNotEmpty()); assertEquals(1, s[0].mind.size)
        // What was typed is put right from what was said, letter by letter.
        assertEquals(listOf("Type `scp new-name.mp3 upload@files.nightjarradio.org:/srv/shows`."), s[1].does.map { it.text }); assertEquals("Open `admin.nightjarradio.org` and log in with your own name.", s[2].does[0].text)
        assertEquals(listOf("Make a square image of 1400 by 1400 pixels."), s[2].does.map { it.text }.filter { "square" in it }, "1200 was never said")
        assertEquals(1, n.needs.size, "${n.needs}"); assertEquals(listOf("Admin page" to "admin.nightjarradio.org", "Audacity" to "", "The upload server" to "files.nightjarradio.org"), n.tools.map { it.name to it.where }); assertEquals("Putting new episodes on the website", n.tools[0].use)
        // A small model loses the "don't".
        assertTrue(n.troubles.single().does.startsWith("Do not try to fix it with effects"), n.troubles.single().does)
        assertEquals("Getting a show into the podcast", n.title); assertEquals("Getting a show onto the website and into the podcast.", n.overview[0].text); assertTrue("and you need a second one" in n.overview[1].text, n.overview[1].text); assertEquals(listOf("Music list"), n.topics.map { it.title })
        assertEquals(listOf("Leo"), n.tasks.filter { "Omar" in it.text }.map { it.ownerName }); assertTrue(n.tasks.none { "New Episode" in it.text }, "a step is no to-do")
        // The talk is read once for every part; what is asked after that goes on from there.
        assertTrue(b.asked.filter { it.second.startsWith("Transcript:") }.all { it.first == 0 }); assertTrue(b.asked.any { it.first > 0 })
        assertEquals(n.copy(people = emptyList()), Saved.read(Saved.write(n), n.tasks).copy(people = emptyList())); val t = Share.text(info, n); assertTrue("*Step by step*\n1. *Make the file small*\n- Type `ffmpeg" in t, t); assertTrue(t.indexOf("*Tools and places*") < t.indexOf("*Step by step*") && "*When something goes wrong*" in t)
    }

    /** A command is written as it was said, and what comes up twice stands once. */
    @Test fun commandsAreTakenFromTheTalk() {
        val g = Guide(listOf("And then you type sudo su dash oracle in the second window, and after that you pick the shop.", "Then df dash h, and it shows the space.").map(Typed::on), { _, _ -> true }, { listOf(1) }, { it })
        g.steps("## Log in\n1. Run `sudo su -i oracle` in the second window.\n2. In the second window, open the list, look for the shop with the lowest number and pick it.\n3. Pick the shop.\n4. Run `rm -rf /tmp/old`.\n## Look at the space\n- Run `df -h`.\n- Pick the shop.")
        assertEquals(listOf("Run `sudo su - oracle` in the second window.", "In the second window, open the list, look for the shop with the lowest number and pick it.", "Pick the shop."), g.steps[0].does.map { it.text }); assertEquals(listOf("Run `df -h`."), g.steps[1].does.map { it.text })
    }

    /** A small model stops after its first step now and then. It is asked to go on, from the words that come next. */
    @Test fun theStepsGoOnToTheEnd() {
        val b = Told("## Cut the show\n1. Open the copy in Audacity and take off everything before the first jingle.", rest = "## Publish the episode\n1. Press Preview, play ten seconds, and press Publish.")
        val n = notes(b); assertEquals(listOf("Cut the show", "Publish the episode"), n.steps.map { it.title }); val q = b.asked.first { "goes on after that" in it.second }; assertEquals(2, q.first); assertTrue(" says \"" in q.second, q.second)
    }

    /** What was said before is left out where it would not fit, but never the talk. */
    @Test fun aTalkThatFillsTheRoom() {
        val long = (1..60).joinToString("\n") { "$it. Click Shows, pick the show, then New Episode, and pick the short file for the podcast." }; val b = Told("## Put the episode online\n$long", "**TOOLS**\n- Admin page | admin.nightjarradio.org | episodes", context = 4_300); notes(b)
        assertTrue(b.most <= 4_300, "${b.most}"); for ((past, q) in b.asked) assertTrue(past > 0 || q.startsWith("Transcript:") || q.startsWith("Notes of a call"), q.take(80))
    }

    @Test fun anOrdinaryMeetingIsAskedForItsTopics() {
        val team = java.io.File(java.io.File("").absoluteFile, "../testdata/meetings/team-call.tsv").takeIf { it.isFile } ?: java.io.File("testdata/meetings/team-call.tsv"); val lines = team.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringAfter('\t') }
        assertFalse(Guide.shown(lines), "${Guide.score(lines)}"); assertTrue(Guide.shown(said.map { it[1] }), "${Guide.score(said.map { it[1] })}")
    }

    /** An address in what the rules pick out is an address, and no subject. */
    @Test fun theRulesReadAddresses() { val n = Engine(info).notes(talk); assertFalse(Regex("\\bdot\\b|nightjarradio", RegexOption.IGNORE_CASE).containsMatchIn(n.title), n.title); assertTrue((n.overview + n.people.flatMap { it.points }).none { " dot " in it.text }) }

    /** A model that shows nothing leaves the rules' notes, as ever. */
    @Test fun nothingOfUse() { val n = notes(Told("none")); assertTrue(n.steps.isEmpty()); assertTrue(n.overview.isNotEmpty()) }

    @Test fun aCommandAsItWasHeard() {
        val said = listOf("Then it is apt-get install - F, which finds what is missing.", "You set it back in /etc/ssh/sshd_config and run systemctl restart sshd."); val g = Guide(said, { _, _ -> true }, { emptyList() }, { it })
        assertEquals("Run `apt-get install -f`", g.said("Run `sudo apt-get install -f`")); assertEquals("Set it back in `/etc/ssh/sshd_config`", g.said("Set it back in `/etc/sshd_config`")); assertEquals("Run `systemctl restart sshd`", g.said("Run `sudo systemctl restart sshd`"))
        assertNull(g.said("Run `sudo apt-get remove nginx`")); assertNull(g.said("Open `/var/log/messages`"))
    }
}
