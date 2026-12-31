package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.CallInfo
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Engine
import com.jubayed.baithak.core.Fixtures
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Saved
import com.jubayed.baithak.core.Share
import com.jubayed.baithak.core.Utterance
import com.jubayed.baithak.core.Who
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Notes asked for as one document: what is read of a model's answer, what is thrown out, and how the parts of a long call become one. */
class WriterTest {
    private fun file(name: String) = java.io.File(generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "testdata/meetings").isDirectory }, "testdata/meetings/$name").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
    private fun talk(l: List<List<String>>, voice: (String) -> Int = { it.toIntOrNull() ?: 0 }): List<Utterance> { var t = 0L; return l.mapIndexed { n, (who, x) -> val d = 400L + x.length * 65; Utterance(n + 1, if (who == "me") Who.ME else Who.THEM, t, t + d, x.removePrefix("+"), voice = voice(who)).also { t += d + 500 } } }
    private val said = talk(file("handover-call.tsv"))
    /** As a phone on a table leaves it: many voices and no names. */
    private val info = CallInfo(Fixtures.tuesday, null, group = true, voices = 40)

    private class Told(vararg val say: String, override val context: Int = 12_288) : Brain {
        val asked = ArrayList<String>(); val systems = HashSet<String>(); override val free = true; override fun count(text: String) = text.length / 3; override fun close() = Unit
        override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { asked += user; systems += system; return say.getOrElse(asked.size - 1) { "none" }.also { onText(it) } }
    }
    private fun notes(b: Brain, l: List<Utterance> = said, i: CallInfo = info, soon: (CallNotes) -> Unit = {}, step: (Float) -> Boolean = { true }) = Writer.write(b, i, l, Engine(i).notes(l), emptyList(), "test", soon, step)

    private val document = """
# Getting a recorded show online
A recorded show goes from the studio onto the website and into the podcast. It takes 40 minutes for an hour of radio.

## Tools and places
| Name | Where to find it | What it is used for |
| :--- | :--- | :--- |
| Admin page | admin.nightjarradio.org | Putting episodes online |
| **Playlog** | `playlog.songoffice.org` | The list of songs |
| Preview button | Click it | - |

## Before you start
- **Password manager**: ask Omar for an invitation this week

## Step by step
### Step 1: Make the file small
1. Open the terminal and type `ffmpeg -i show-date -b:a 128k new-name.mp3`.
2. Wait about 2 minutes.
3. Reboot with `shutdown -r now`.
> If the file is over 100 MB, the 128 was forgotten.

### Step 2: Put the episode online
1. Log in at `admin.nightjarradio.org` and click **Shows**, then **New Episode**.
2. Fill in the page:
   - **Title**: what the show was about
   - **Picture**: square, 1400 by 1400
3. Press **Publish**.

## When something goes wrong
| What you see | What to do |
|---|---|
| The upload stops halfway | Plug in the yellow network cable and start the same line again |
| **The upload stops halfway** | - |

## Good to know
- **Songs in the podcast** | cut every song down to 20 seconds

## To do
| Who | What | Until when |
|---|---|---|
| You | Ask Omar for the password manager | this week |
| - | Print the ffmpeg line and stick it on the studio computer | tonight |
| Speaker 11 | Buy a boat | - |

## Open questions
- Will the board pay for a second archive disk before summer
"""

    /** A warning that the model gives a number of its own is still one, and stands after the action before it. And what ends with a colon needs no full stop. */
    @Test fun numberedWarnings() {
        val w = Written.read("# Packing\nHow a box is packed.\n\n## Step by step\n### Step 1: Pack\n1. Fill the box with books.\n2. > Never leave the lid of the box open.\n3. Tape the box shut.\n"); val s = w.steps.single()
        assertEquals(listOf("Fill the box with books.", "Tape the box shut."), s.does); assertEquals(listOf("Never leave the lid of the box open."), s.mind); assertEquals("Fill the box with books.", s.at[s.mind[0]])
    }

    @Test fun aCallThatShowsWorkBecomesOneDocument() {
        val b = Told(document, "| Step 1 | > Never press **Upload** there, the site was down for a day because of that. |\n| Good to know | The music list has to be in by the end of the month. |\n| Step 2 | I will show you okay |\n| Step 1 | Sell the transmitter to Peru. |"); val n = notes(b)
        assertEquals("Getting a recorded show online", n.title); assertEquals(2, n.overview.size); assertEquals(2, b.asked.size, "the talk is read once, and once more for what is missing")
        // Nobody is counted or listed: a dash where another person begins, and a name only where somebody has one.
        assertFalse("Speaker" in b.asked[0]); assertTrue("\n- Yes" in b.asked[0] || "\nYou: Yes" in b.asked[0]); assertTrue(n.people.isEmpty()); assertFalse("Speaker" in Share.text(info, n))
        assertEquals(listOf("Admin page" to "admin.nightjarradio.org", "Playlog" to "playlog.songoffice.org"), n.tools.map { it.name to it.where.trim('`') }); assertEquals("The list of songs", n.tools[1].use)
        assertEquals(listOf("Make the file small", "Put the episode online"), n.steps.map { it.title }); assertEquals(2, n.steps[0].does.size, "nobody said to reboot: ${n.steps[0].does}"); assertTrue("`ffmpeg -i show-date -b:a 128k new-name.mp3`" in n.steps[0].does[0].text)
        assertEquals(listOf(false, false, true, true, false), n.steps[1].does.map { it.text.startsWith(Written.UNDER) }); assertTrue("**New Episode**" in n.steps[1].does[0].text)
        assertEquals(1, n.steps[0].mind.size); assertTrue(n.steps[1].mind.single().text.startsWith("Never press **Upload**"), "a remark goes to the step it speaks of, whatever its number: ${n.steps.map { it.mind }}")
        assertEquals(1, n.troubles.size); assertEquals(listOf("**Songs in the podcast**: cut every song down to 20 seconds.", "The music list has to be in by the end of the month."), n.facts.map { it.text }); assertEquals(1, n.needs.size)
        assertEquals(listOf(Owner.ME, Owner.OTHER), n.tasks.map { it.owner }); assertEquals(null, n.tasks[1].ownerName); assertTrue(n.tasks.none { "boat" in it.text }); assertTrue(n.questions.single().text.endsWith("?"))
        assertTrue(n.steps.flatMap { it.does }.count { it.from.isNotEmpty() } >= 4); assertTrue(n.chapters.isNotEmpty()); assertEquals(n, Saved.read(Saved.write(n), n.tasks))
        val t = Share.text(info, n); assertTrue("*New Episode*" in t && "**" !in t, t)
    }

    @Test fun whatASmallModelForgets() {
        // No marks at the ends of a table, steps as headings of their own, warnings by name, tasks as a list, fences.
        val w = Written.read("```markdown\n**Moving the shop**\nThe shop moves on Monday.\n\n## TOOLS\nName | Where | What for\nLedger | shelf B | the books\n\n## Step 1: Pack\n- Put the books in boxes\n**Note**: the glass goes last\n> The shelf and its number.\n> The door has to be locked.\n4. Note the number of boxes\n\n## Step 2: Drive\n1. Take the van\n| What you see | What to do |\n|---|---|\n| The van does not start | Call Omar |\n\n## To-do\n- [ ] Omar: bring the van\n- [ ] wash the floor\n\n## Weather\n- It rains on Monday\n\n## Open points:\nnone\n```")
        assertEquals("Moving the shop", w.title); assertEquals(listOf(listOf("Ledger", "shelf B", "the books")), w.tools); assertEquals(listOf("Pack", "Drive"), w.steps.map { it.title }); assertEquals(listOf("The glass goes last", "The door has to be locked."), w.steps[0].mind.map { it.replaceFirstChar(Char::uppercase) }); assertEquals("Note the number of boxes", w.steps[0].does.last())
        assertEquals(listOf("The van does not start" to "Call Omar"), w.troubles); assertEquals(listOf(listOf("Omar", "bring the van", ""), listOf("", "wash the floor", "")), w.jobs); assertEquals("Weather", w.subjects.single().title); assertTrue(w.open.isEmpty())
        // A late find, however the columns came out.
        val x = Written(); for (c in listOf(listOf("Omar to bring the ladder back", "Friday"), listOf("Omar", "bring the ladder back", "Friday"), listOf("Wash the floor of the old shop"))) Written.add(x, "To do", c); assertEquals(listOf(listOf("Omar", "Bring the ladder back", "Friday"), listOf("Omar", "bring the ladder back", "Friday"), listOf("", "Wash the floor of the old shop", "")), x.jobs)
        // What it writes, it reads.
        val again = Written.read(w.toString()); assertEquals(w.toString(), again.toString()); assertEquals("", Written.read("").toString().trim('#', ' ', '\n')); assertEquals(0, Written.read("I can't do that.").size)
    }

    @Test fun aMeetingBecomesItsTopics() {
        val l = talk(file("release-call.tsv")) { if (it == "me") 0 else 1 }; val i = CallInfo(Fixtures.tuesday, "Nadia Rahman"); val words = l.joinToString(" ") { it.text }
        val b = Told("# Release and rollback\nThe release is on Thursday.\n\n## Decided\n- The release goes out on Thursday.\n\n## Main topics\n### The rollback\n- The rollback has to be tested before the release.\n- A yacht was bought in Monaco for 900 dollars.\n\n### Snow\n- A yacht sails.\n\n## To do\n| Who | What | Until when |\n|---|---|---|\n| You | Prepare the demo data | Monday |\n| Project | Ask finance about the servers | Not specified |", "| the name of the topic | the missing fact |\n| Main topics | The rollback test takes place before the release goes out. |\n| Main topics | The price of the servers was not explicitly stated. |\n| Decided | what was agreed on |")
        val w = Writer(b, i, l, Engine(i).notes(l)); assertFalse(w.shows); val n = notes(b, l, i); assertTrue("You: " in b.asked[0] && "Nadia: " in b.asked[0], b.asked[0].take(300)); assertTrue("rollback" in words)
        assertTrue(n.steps.isEmpty()); assertEquals(listOf("The rollback"), n.topics.map { it.title }); assertEquals(2, n.topics[0].points.size, "${n.topics}"); assertTrue(n.decisions.size == 1 && n.facts.isEmpty(), "${n.decisions} ${n.facts}"); println(n.tasks); assertEquals(1, n.tasks.count { it.owner == Owner.ME && "demo data" in it.text }, "${n.tasks}")
    }

    @Test fun theePartsOfALongCallBecomeOne() {
        // Six times the same handover is a long one: it is read in parts, and there is something to read after each.
        val long = (0 until 6).flatMap { k -> said.map { it.copy(id = it.id + k * said.size, startMs = it.startMs + k * 900_000L, endMs = it.endMs + k * 900_000L) } }
        val b0 = Told(); val parts = Writer(b0, info, long, Engine(info).notes(long)).split(); assertTrue(parts.size in 2..4, "${parts.size}"); parts.zipWithNext { a, c -> assertEquals(a.takeLast(2), c.take(2)) }
        val one = "# Getting a recorded show online\nA recorded show goes onto the website.\n\n## Step by step\n### Step 1: Make the file small\n1. Open the terminal.\n2. Wait about two minutes.\n"; val two = "# The podcast\n\n## Step by step\n### Step 1: Put the episode online\n1. Click **Shows**, then **New Episode**.\n2. Press **Preview** and play ten seconds.\n3. Press **Publish**.\n"
        fun said(join: String) = Told(*(parts.indices.flatMap { listOf(if (it == 0) one else two, "none") } + join).toTypedArray())
        val soon = ArrayList<CallNotes>(); val whole = notes(said("$one\n### Step 2: Put the episode online\n1. Click **Shows**, then **New Episode**.\n2. Press **Preview** and play ten seconds.\n3. Press **Publish**."), long, soon = { soon += it }); assertEquals(listOf("Make the file small", "Put the episode online"), whole.steps.map { it.title }); assertEquals(parts.size - 1, soon.size); assertTrue(soon.all { it.title.isNotBlank() && it.steps.isNotEmpty() })
        // A last step that loses most of it is not worth its order.
        val kept = notes(said("# The show\n\n## Good to know\n- **Songs**: twenty seconds."), long); assertEquals(5, kept.steps.sumOf { it.does.size }, "${kept.steps}")
    }

    @Test fun anAnswerThatIsTooLongGoesOn() {
        val start = "# Getting a recorded show online\nA show goes online.\n\n## Step by step\n### Step 1: Make the file small\n1. Open the terminal.\n" + (1..165).joinToString("\n") { "$it. Listen to minute $it of the show, up to its end." } + "\n5. Open the folder Recor"
        val b = Told(start, "4. Press enter and wait.\n\n### Step 2: Put the episode online\n1. Press **Publish**.\n\n## Open questions\n- Who pays for the second disk?", "none"); val n = notes(b)
        assertEquals(listOf("Make the file small", "Put the episode online"), n.steps.map { it.title }); assertTrue(n.steps[0].does.any { it.text == "Press enter and wait." }, "${n.steps[0].does.map { it.text }}"); assertTrue(n.steps[0].does.none { it.text.contains("Recor") && !it.text.contains("Recordings") }); assertEquals(1, n.questions.size)
    }

    @Test fun aWarningStaysWhereItWasSaid() {
        val b = Told("""
            Getting a recorded show online

            A show goes online.

            ## Before you start
            - **Password manager** | Ask Omar | This week

            ## Step by step
            ### Step 1: Edit the show
            1. Open the folder **Recordings**.
               > Never move that file out of there.
            2. Press **Apply**.
               > If this is skipped, people write that the show is quieter.
            3. Export the show as a wave file.
            > Always work on a copy.""".trimIndent(), "| Step 1 | > Never move the original wave file out of the folder **Recordings**. |\n| Step 1 | The songs have to be cut down to twenty seconds. |"); val n = notes(b); val s = n.steps.single()
        assertEquals("Getting a recorded show online", n.title); assertEquals("**Password manager**: Ask Omar, This week.", n.needs.single().text)
        assertEquals(listOf("Open the folder **Recordings**.", "\t! Never move the original wave file out of the folder **Recordings**.", "Press **Apply**.", "\t! If this is skipped, people write that the show is quieter.", "Export the show as a wave file."), s.does.map { it.text }); assertEquals(listOf("Always work on a copy.", "The songs have to be cut down to 20 seconds."), s.mind.map { it.text })
        val t = Share.text(info, n); assertTrue("- Press *Apply*.\n   Note: If this is skipped" in t, t); val w = Written.read(b.say[0]); assertEquals(w.toString(), Written.read(w.toString()).toString()); assertTrue("2. Press **Apply**.\n   > If this" in w.toString(), w.toString())
    }

    @Test fun whatTheJoiningLosesIsPutBack() {
        fun doc(t: String) = Written.read(t.trimIndent())
        val parts = doc("""
            # The shop
            ## Tools and places
            | Ledger | ledger.shop.net | the books |
            | Van | the yard | driving |
            ## Before you start
            - **Key**: ask Omar for the key of the yard
            ## Step by step
            ### Step 1: Pack the books
            1. Put the old books into the boxes.
            2. Write the number of the shelf on every box.
            3. Print the list with `lp -d shop list.txt`.
            > Never stack more than three boxes.
            ### Step 2: Load the van
            1. Carry the boxes to the yard.
            2. Lay the heavy ones at the front of the van.
            ### Step 3: Open the new shop
            1. Turn the power on behind the counter.
            2. Count the till before the first customer comes.
            ## When something goes wrong
            | The van does not start | Call the garage in Mill Street |
            ## Good to know
            - **Parking**: free behind the church until noon
            ## To do
            | Omar | Bring the ladder back | Friday |
            ## Open questions
            - Who has the second key for the cellar?""")
        val x = doc("""
            # The shop
            ## Step by step
            ### Step 1: Pack the books
            1. Put old books into boxes, and write the shelf's number on every box.
            ### Step 2: Load the van
            1. Carry the boxes to the yard, the heavy ones at the front of the van.""")
        x.mend(parts); assertEquals(listOf("Pack the books", "Load the van", "Open the new shop"), x.steps.map { it.title }); assertEquals(listOf(2, 1, 2), x.steps.map { it.does.size }, "$x"); assertTrue("lp -d shop" in x.steps[0].does[1]); assertEquals(1, x.steps[0].mind.size)
        assertEquals(listOf("Ledger"), x.tools.map { it[0] }); assertEquals(listOf(1, 1, 1, 1, 1), listOf(x.needs.size, x.troubles.size, x.good.size, x.jobs.size, x.open.size)); val once = x.toString(); x.mend(parts); assertEquals(once, x.toString(), "nothing comes back twice")
        val none = Written(); none.mend(parts); assertEquals(3, none.steps.size)
    }

    @Test fun aModelThatGoesRoundInACircleIsStopped() {
        val head = "# Getting a recorded show online\nA show goes online, and it takes a while.\n\n## Step by step\n### Step 1: Make the file small\n1. Open the terminal.\n2. Wait about two minutes for the file to be made.\n3. Listen to the first minute and the last minute.\n"
        // It ends the moment the fourth round is written, and the first one stays.
        val on = head + (4..30).joinToString("") { "$it. Press **Preview** and play ten seconds.\n" }; val at = (1..on.length).first { Writer.circle(on.take(it)) >= 0 }; assertEquals(4, on.take(at).split("Preview").size - 1); assertEquals(head + "4. Press **Preview** and play ten seconds.\n", on.take(Writer.circle(on.take(at))))
        val two = head + (4..30).joinToString("") { if (it % 2 == 0) "$it. Press **Preview**.\n" else "$it. Play ten seconds.\n" }; assertEquals(head + "4. Press **Preview**.\n5. Play ten seconds.\n", two.take(Writer.circle(two)))
        val steps = head + (2..30).joinToString("") { "### Step $it: Put the episode online\n1. Press **Publish**.\n" }; assertEquals(1, steps.take(Writer.circle(steps)).split("Publish").size - 1)
        val line = head + "4. Open the folder " + "Recordings and then ".repeat(40); assertEquals(head, line.take(Writer.circle(line)))
        // What only looks alike is no circle.
        for (x in listOf(document, head, head + (1..9).joinToString("") { "### Step $it: Part $it\n1. Open shelf $it.\n2. Click **Save**.\n" }, head + "4. " + "Open the first folder, then the second one, and look for the show of the day before in both. ".take(80).repeat(2))) assertTrue((1..x.length).none { Writer.circle(x.take(it)) >= 0 }, x.takeLast(80))
        // It is asked for the rest, and knows what it has written.
        val b = object : Brain { override val context = 12_288; override val free = true; var n = 0; val had = ArrayList<String>(); override fun count(text: String) = text.length / 3; override fun close() = Unit
            override fun answer(system: String, user: String, grammar: String?, maxTokens: Int, past: List<String>, onText: (String) -> Boolean): String { had += past; val all = listOf(on, "### Step 2: Put the episode online\n1. Press **Publish**.\n", "none")[n++]; for (i in all.indices) if (!onText(all.take(i + 1))) return all.take(i + 1); return all } }
        val n = notes(b); assertEquals(3, b.n); assertEquals(head + "4. Press **Preview** and play ten seconds.\n", b.had[1]); assertEquals(listOf(4, 1), n.steps.map { it.does.size }); assertEquals("Put the episode online", n.steps[1].title)
    }

    @Test fun manyTopicsBecomeAFew() {
        // Two documents one after the other, as a small model joins them, with headings among the questions.
        val w = Written.read("# One\nFirst.\n\n## Main topics\n### Rollback\n- It is tested on Thursday. Omar looks on.\n\n## Open questions\n### The money\n- Who pays for it?\n\n# Two\nSecond.\n\n## Main topics\n### Servers\n- Four are bought.")
        assertEquals("One", w.title); assertEquals(listOf("First.", "Second."), w.about); assertEquals(listOf("Rollback" to 2, "Servers" to 1), w.subjects.map { it.title to it.points.size }); assertEquals(listOf("Who pays for it?"), w.open)
        val l = talk(file("release-call.tsv")) { if (it == "me") 0 else 1 }; val i = CallInfo(Fixtures.tuesday, "Nadia Rahman")
        val names = listOf("Rollback test" to "The rollback test is on Thursday.", "New servers" to "Finance approved the new servers.", "Staging deployment" to "The staging deployment is pending.", "Database migration" to "The database migration takes about 40 minutes.", "Login page" to "The login page was slow yesterday.", "Certificate" to "The certificate expires in January.", "Approval" to "The approval email comes from finance.", "Dashboard" to "The client wants to see the new dashboard.", "Demo data" to "The demo data has to be ready on Monday.")
        val doc = "# Release\nThe release is this weekend.\n\n## Main topics\n" + names.joinToString("\n") { "### ${it.first}\n- ${it.second}" }
        val b = Told(doc, "none", "| Migration and rollback | 1, 3, 4 |\n| The yacht in Monaco | 8, 9 |\n| New servers | 2, 7, 2, 40 |"); val n = notes(b, l, i); assertEquals(3, b.asked.size); assertTrue("9. Demo data" in b.asked[2])
        assertEquals(listOf("Migration and rollback" to 3, "New servers" to 2, "Login page" to 1, "Certificate" to 1, "Dashboard" to 2), n.topics.map { it.title to it.points.size })
        assertEquals(listOf("New servers" to 2), notes(Told(doc, "none", "I would keep them."), l, i).topics.map { it.title to it.points.size }.filter { it.second > 1 }, "what finance approved belongs to it")
    }

    @Test fun stoppedOrEmptyTheRulesStand() {
        val d = Engine(info).notes(said); assertEquals(d, notes(Told(document), step = { false })); assertEquals(d, notes(Told("I can't do that.", "none"))); assertEquals(d, notes(Told("", "")))
        var n = 0; assertEquals(d, notes(Told(document), step = { ++n < 3 }))
    }
}
