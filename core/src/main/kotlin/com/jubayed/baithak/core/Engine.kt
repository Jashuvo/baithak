package com.jubayed.baithak.core

import com.jubayed.baithak.core.Text.capital

/**
 * Turns a transcript into notes with rules alone: no model, no download, a few milliseconds.
 *
 * It follows the talk as a conversation. A request counts once the other side says yes, and is dropped
 * when they say no; a question stays open when the answer was "I'm not sure"; a day that is corrected
 * later replaces the first. Because everyone's voice is known, "I'll send it" always has an owner, in a call of
 * two as in a meeting of eight.
 */
class Engine(private val info: CallInfo) {
    private val dates = Dates(info.began)
    private val names: Set<String> = (listOfNotNull(info.name) + info.people.values).flatMap(Text::words).map(Text::stem).toSet()
    /** The one other person, or in a flat recording the reader; null when several are listening. */
    private fun listener(by: Int): Int? = if (info.flat) 0 else if (info.many) null else if (by == 0) 1 else 0

    fun notes(transcript: List<Utterance>, marks: List<Long> = emptyList(), jots: List<String> = emptyList()): CallNotes {
        val sentences = ArrayList<Sentence>()
        for ((u, t) in Text.spoken(transcript)) sentences += Sentence(u, Typed.on(t), sentences.size)
        if (sentences.isEmpty()) return CallNotes(title(emptyList()), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        val topics = Topics(sentences, names)
        val talk = Talk(sentences, topics)
        val tasks = talk.tasks()
        val decisions = talk.decisions(tasks)
        val questions = talk.openQuestions()
        val used = (decisions.flatMap { it.from } + questions.flatMap { it.from } + tasks.flatMap { it.from }).toSet()
        val facts = talk.facts(decisions, tasks)
        val risks = talk.risks(used)
        val chapters = chapters(sentences, topics)
        val top = topics.phrases(max = 5)
        val overview = overview(sentences, topics, marks, decisions)
        return CallNotes(title(top), overview, tasks, decisions, questions, facts.filter { f -> (overview + decisions).none { same(it.text, f.text) } && tasks.none { t -> t.from[0] == f.from[0] && same(t.text, f.text) } }, risks.filter { r -> overview.none { same(it.text, r.text) } }, chapters, people = people(transcript, sentences, topics, overview.flatMap { it.from }.toSet()))
    }

    /** Said once is enough, wherever in the notes it stands. */
    private fun same(a: String, b: String): Boolean { val x = Text.content(a); val y = Text.content(b); return a == b || minOf(x.size, y.size) >= 2 && Text.overlap(x, y) >= .75 && maxOf(x.size, y.size) <= minOf(x.size, y.size) * 2 }

    private fun title(top: List<Topics.Phrase>): String {
        val good = top.filter { it.stems.size > 1 || it.score > 1.2 }.ifEmpty { top }.take(3).sortedBy { it.first }.map { it.text }
        val and = if (good.any { t -> t.any { it in '\u0980'..'\u09FF' } }) "ও" else "and"
        return when (good.size) {
            0 -> "Call with ${info.themShort}"
            1 -> good[0]
            2 -> "${good[0]} $and ${good[1]}"
            else -> if (good.sumOf { it.length } > 46) "${good[0]} $and ${good[1]}" else "${good[0]}, ${good[1]} $and ${good[2]}"
        }.capital()
    }

    private fun line(s: Sentence, text: String = s.text) = Line(Numbers.figures(Acts.toReader(short(tidy(text)), s.voice, listener(s.voice), info)), listOf(s.id), day(s))
    /** Nobody reads forty words in a list: what runs on is left off at a joint, with a mark that there is more to hear. */
    private fun short(t: String): String {
        if (t.count { it == ' ' } < 36) return t
        val at = JOINT.findAll(t).lastOrNull { m -> t.substring(0, m.range.first).count { it == ' ' } in 14..32 }?.range?.first ?: return t
        return t.substring(0, at).trimEnd(',', ' ', '.') + "…"
    }
    /** The day in a sentence. "They changed it on Sunday" is the Sunday before, not the next; and where a day gone by and one to come are both named, the one to come counts. */
    private fun day(s: Sentence): When? {
        val all = dates.all(s.text); if (all.isEmpty() || s.bangla) return all.firstOrNull(); val today = info.began.toLocalDate()
        val put = all.map { w -> if (!WEEKDAY.matches(w.said.trim())) w else { val a = s.text.lastIndexOfAny(charArrayOf(',', ';'), w.range.first.coerceIn(0, s.text.length)).coerceAtLeast(0); val before = s.text.substring(a, w.range.first.coerceIn(a, s.text.length)).split(AND).last(); if (PAST.containsMatchIn(before) && !w.date.isBefore(today)) w.copy(date = w.date.minusDays(7)) else w } }
        return put.firstOrNull { !it.date.isBefore(today) } ?: put[0]
    }

    /** The words before the point, taken off: "Okay, so", "Yes,". */
    private fun tidy(t: String): String = t.replace(OPENING, "").replace(HEDGE, "$1").replace(OPENING, "").replace(CLOSING, "").replace(SPOKEN_TO, "").replace(THAT, "").trim().trimEnd(',').let { if (it.isNotEmpty() && it.last() !in ".?!।…") "$it." else it }.capital()

    private fun overview(all: List<Sentence>, topics: Topics, marks: List<Long>, decided: List<Line>): List<Line> {
        val out = ArrayList<Line>()
        // A mark means what was said in the ten seconds before it: the weightiest sentence there, and only that one, so that a mark adds to the summary and does not take it over.
        val meant = marks.mapNotNull { m -> all.filter { m in it.utterance.startMs..(it.utterance.endMs + 10_000) && !it.small && it.content.size > 1 }.maxByOrNull(topics::salience)?.place }.toSet()
        val scored = all.map { s ->
            var x = topics.salience(s)
            if (s.place in meant) x = x * 2 + 1
            if (Acts.decides(s)) x *= 1.3
            if (Acts.risk(s) > 0) x *= 1.15
            if (s.promise != null || s.request != null) x *= .75
            s to x
        }.filter { (s, x) -> x > 0 && !s.small && s.content.size > 1 }.sortedByDescending { it.second }
        val want = (all.size / 14).coerceIn(2, 5) + minOf(meant.size, 3)
        val picked = ArrayList<Sentence>()
        for ((s, _) in scored) { if (picked.size == want) break; if (picked.none { Text.overlap(it.content, s.content) > .6 }) picked += s }
        // What was settled belongs in a summary, whatever else was said at length: the last word on it takes the weakest place.
        val settled = decided.lastOrNull()?.let { d -> all.lastOrNull { it.id in d.from && Acts.decides(it) } }
        if (settled != null && picked.none { p -> p.id in decided.flatMap { it.from } } && picked.none { Text.overlap(it.content, settled.content) > .6 }) { if (picked.size > 2) picked.removeAt(picked.lastIndex); picked += settled }
        picked.sortedBy { it.place }.map { line(it) }.filterTo(out) { it.text.count(Char::isLetter) > 3 }
        return out
    }

    /** What each person brought to it: the weightiest of their own statements, with those the summary already has only if there is nothing else. */
    private fun people(talk: List<Utterance>, all: List<Sentence>, topics: Topics, told: Set<Int>): List<Person> {
        if (info.flat || all.all { it.voice == all[0].voice }) return emptyList()
        return all.groupBy { it.voice }.map { (v, own) ->
            val ms = talk.filter { it.voice == v }.sumOf { it.endMs - it.startMs }; val picked = ArrayList<Sentence>()
            val good = own.filter { !it.small && !it.isQuestion && it.words.size >= 6 && it.whole && it.stands > .5 }.map { it to topics.salience(it) * (if (it.id in told) .5 else 1.0) }.filter { it.second > 0 }.sortedByDescending { it.second }
            val want = (own.size / 8 + 1).coerceIn(1, 3); for ((s, _) in good) { if (picked.size == want) break; if (picked.none { Text.overlap(it.content, s.content) > .6 }) picked += s }
            Person(v, ms, picked.sortedBy { it.place }.map { line(it) }.filter { it.text.count(Char::isLetter) > 3 })
        }.sortedByDescending { it.ms }
    }

    private fun chapters(all: List<Sentence>, topics: Topics): List<Chapter> {
        val length = all.last().utterance.endMs - all.first().utterance.startMs
        val most = (length / 150_000L + 2).toInt().coerceIn(1, 14)
        val starts = topics.turns(gapMs = (length / 16).coerceIn(20_000, 120_000), most = most)
        val used = ArrayList<String>()
        return starts.mapIndexed { n, a ->
            val b = (starts.getOrNull(n + 1) ?: all.size) - 1
            val phrase = topics.phrases(a..b, 4).firstOrNull { it.text !in used }
            val title = (phrase?.text ?: "Part ${n + 1}").also { used += it }.capital()
            val points = all.subList(a, b + 1).map { it to topics.salience(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.take(2).sortedBy { it.first.place }.map { line(it.first) }
            Chapter(title, all[a].utterance.startMs, all[b].utterance.endMs, points, all[a].id, all[b].id)
        }
    }

    /** The conversation, read turn by turn. */
    private inner class Talk(val all: List<Sentence>, val topics: Topics) {
        /** The other side's sentences that answer [s]: the next ones they say, until they ask something themselves or the talk moves on. */
        private fun reply(s: Sentence, look: Int = 7): List<Sentence> {
            val out = ArrayList<Sentence>(); var i = s.place + 1
            // Nobody knows who is speaking: what comes right after is taken for the answer.
            if (info.flat) return all.drop(i).take(3)
            // The asker may go on for a moment before being answered.
            while (i < all.size && i <= s.place + 4 && all[i].voice == s.voice) i++
            while (i < all.size && i <= s.place + look && all[i].voice != s.voice) { out += all[i]; if (all[i].isQuestion && out.size > 1) break; i++ }
            return out
        }

        private val dropped = HashSet<Int>()

        /** Whose job it is when [voice] has it. Among several, the name goes with it. */
        private fun owner(voice: Int): Pair<Owner, String?> = if (voice == 0) Owner.ME to null else Owner.THEM to (if (info.many) info.name(voice) else null)

        /** A name called in [s]: "Leo, can you…", "…by Friday, Priya?". The voice it belongs to, or null with the name when nobody who spoke is known by it. */
        private fun called(s: Sentence): Pair<Int?, String>? {
            if (!info.many || s.bangla) return null
            for (m in CALLED.findAll(s.text)) {
                val n = m.groupValues[1].ifEmpty { m.groupValues[2] }; if (n.lowercase() in Text.STOP || Text.stem(n.lowercase()) !in names && m.groupValues[1].isEmpty()) continue
                val v = info.people.entries.firstOrNull { it.key != s.voice && it.value.split(' ').any { w -> w.equals(n, true) } }?.key; if (v != null || m.groupValues[1].isNotEmpty()) return v to n
            }
            return null
        }

        fun tasks(): List<Task> {
            val out = ArrayList<Task>(); val spent = HashSet<Int>()
            for (s in all) {
                if (s.place in spent || s.small) continue
                val ask = s.request
                if (ask != null) {
                    val replies = reply(s)
                    val first = replies.firstOrNull()
                    if (first != null && Acts.no(first) && !Acts.yes(first)) { dropped += s.id; continue }
                    // A promise in the reply is the yes, and it often brings the day.
                    val promise = replies.firstOrNull { it.promise != null && it.promise.self != false }
                    val agreed = promise != null || replies.take(2).any(Acts::yes)
                    promise?.let { spent += it.place }
                    // The day in the promise itself is the one that was agreed to.
                    val own = whenOf(s, ask.what); val given = promise?.let { dates.first(it.promise!!.what) }; val due = given ?: own ?: promise?.let { whenOf(it, it.promise!!.what) } ?: replies.take(2).firstNotNullOfOrNull { dates.first(it.text) }
                    // Whoever was called by name, or else whoever took it on.
                    val name = called(s); val to = name?.first ?: if (name != null && !agreed) null else (promise ?: first)?.voice ?: listener(s.voice)
                    var text = about(s, wording(ask.what, s.voice, to, own), ask.what)
                    // "Sure, I'll look at the logs today" adds how; "I'll do it" adds nothing.
                    if (promise != null && !s.bangla) {
                        val how = promise.promise!!.what
                        val fresh = Text.content(how).filter { it !in s.content }
                        if (fresh.size >= 2 && how.length < 70 && !IT.containsMatchIn(how)) text = "$text (${wording(how, promise.voice, if (info.many) null else s.voice, due).replaceFirstChar { c -> c.lowercase() }})"
                    }
                    val (whose, called) = if (info.flat) Owner.OTHER to null else if (to != null) owner(to).let { if (it.first == Owner.THEM && to !in info.people && name != null) it.copy(second = name.second) else it } else Owner.OTHER to name?.second
                    out += Task(whose, text, listOf(s.id) + listOfNotNull(promise?.id), due, agreed, ownerName = called)
                    continue
                }
                val p = s.promise ?: continue
                if (s.cut && p.self == null) continue
                if (Acts.decides(s) && p.self == null && p.third == null) continue
                val third = p.third?.let { n -> info.people.entries.firstOrNull { info.many && it.value.split(' ').any { w -> w.equals(n, true) } }?.key }
                val (owner, whose) = when { third != null -> owner(third); p.third != null -> Owner.OTHER to p.third; p.self == true -> owner(s.voice); p.self == false -> (reply(s).firstOrNull()?.voice ?: listener(s.voice))?.let(::owner) ?: (Owner.OTHER to null); else -> Owner.BOTH to null }
                // "I can" and "we should" are offers; they count once the other side takes them up.
                if (!p.firm && reply(s).none { Acts.yes(it) }) { if (owner == Owner.BOTH || p.self == true) continue }
                val due = whenOf(s, p.what)
                out += Task(owner, about(s, wording(p.what, s.voice, listener(s.voice), due), p.what), listOf(s.id), due, true, ownerName = whose)
            }
            return merge(if (info.flat) out.map { it.copy(owner = Owner.OTHER) } else out)
        }

        /** The day in [what], or failing that in the whole sentence. */
        private fun whenOf(s: Sentence, what: String): When? = dates.first(what) ?: SOON.find(s.text)?.let { When(info.began.toLocalDate(), null, it.value, it.range) } ?: dates.first(s.text)

        private val ASIDE = Regex(", (?:because |since |as )?I(?:'m| am| see| know| meet| have)\\b.*$")

        /** What is to be done, as an order to its owner, without the day when that ends it. */
        private fun wording(what: String, by: Int, to: Int?, due: When?): String {
            // "Ask Teresa, I see her on Friday anyway": why it is easy is no part of the job.
            var t = ASIDE.find(what)?.takeIf { m -> what.substring(0, m.range.first).count { it == ' ' } > 0 }?.let { what.substring(0, it.range.first) } ?: what
            if (due != null && due.said.isNotEmpty() && !Text.isBangla(t)) {
                val at = t.indexOf(due.said, ignoreCase = true)
                if (at > 3 && REST.matches(t.substring(at + due.said.length))) t = t.substring(0, at).trimEnd(' ', ',').replace(Regex(" (?:by|on|before|at|for|until)$"), "")
            }
            return Numbers.figures(Acts.toReader(t.trim(' ', '.', ',', '?', '।'), by, to, info)).trimEnd('.', '?').removeSuffix(" then")
        }

        /** "Ask Farhan and let you know" does not say about what; what was being talked of is put behind it. */
        private fun about(s: Sentence, text: String, what: String): String {
            if (s.bangla) return text
            // "Upload it tonight": what "it" is stands in the sentence before, by the same speaker.
            if (IT.find(what)?.let { it.range.first < 14 } == true) all.getOrNull(s.place - 1)?.takeIf { it.voice == s.voice && it.id == s.id && !it.isQuestion }?.let { b -> topics.phrases(b.place..b.place, 1).firstOrNull { it.stems.size > 1 } }?.let { t -> if (t.stems.none { it in Text.content(text) }) return "$text (${t.text})" }
            if (Text.content(what).any { it !in VAGUE && it.length > 2 && !what.contains(it.capital()) }) return text
            // An answer to a question is about what the question was about.
            val asked = (1..4).firstNotNullOfOrNull { b -> all.getOrNull(s.place - b)?.takeIf { it.isQuestion && it.voice != s.voice } }
            val topic = asked?.let { q -> topicOf(q) } ?: topicBefore(s.place) ?: return text
            return if (topic.stems.any { it in Text.content(text) }) text else "$text (${topic.text})"
        }

        private fun topicBefore(place: Int): Topics.Phrase? {
            for (back in 1..7) {
                val i = place - back
                if (i < 0) break
                // "Is it our team or the security team?" offers answers, not a topic.
                if (all[i].isQuestion && EITHER.containsMatchIn(all[i].text)) continue
                topics.phrases(i..i, 1).firstOrNull { it.stems.size > 1 }?.let { return it }
            }
            return null
        }

        private fun topicOf(s: Sentence): Topics.Phrase? =
            (if (THIS.containsMatchIn(s.text)) null else topics.phrases(s.place..s.place, 1).firstOrNull { it.stems.size > 1 }) ?: topicBefore(s.place)

        private fun merge(tasks: List<Task>): List<Task> {
            val out = ArrayList<Task>()
            for (t in tasks) {
                val words = Text.content(t.text)
                val same = out.indexOfFirst { o -> (o.owner == t.owner && o.ownerName == t.ownerName || o.owner == Owner.BOTH || t.owner == Owner.BOTH) && Text.overlap(Text.content(o.text), words) >= .75 && minOf(Text.content(o.text).size, words.size) >= 2 }
                if (same < 0) { out += t; continue }
                val o = out[same]
                // Said again: the fuller words stay, and the later day is the one that counts.
                val fuller = if (t.text.length > o.text.length + 12) t.text else o.text
                out[same] = o.copy(owner = if (o.owner == Owner.BOTH) t.owner else o.owner, ownerName = if (o.owner == Owner.BOTH) t.ownerName else o.ownerName, text = fuller, from = (o.from + t.from).distinct(), due = t.due ?: o.due, agreed = o.agreed || t.agreed)
            }
            return out
        }

        fun decisions(tasks: List<Task>): List<Line> {
            val out = ArrayList<Line>()
            for (s in all) {
                val replies = reply(s, 4).take(2)
                if (s.cut) continue
                val settled = Acts.decides(s) && replies.firstOrNull()?.let(Acts::no) != true
                // "I think we should…" becomes a decision with the other side's "that makes sense".
                val taken = Acts.proposes(s) && replies.firstOrNull()?.let { Acts.yes(it) && !Acts.no(it) } == true
                if (!settled && !taken) continue
                if (s.request != null || s.id in dropped || LETS_TALK.containsMatchIn(s.text)) continue
                val bare = s.text.replace(DECIDED_LEAD, "").replace(LETS, "").replace(TO_DO, "")
                // "…the smaller room for now, I would say to keep it simple": what comes last is not always what was decided.
                var l = line(s, if (Text.words(bare).size < 5 && Text.words(s.text).size > 9) s.text else bare)
                if (!s.bangla && IT.containsMatchIn(s.text) && s.content.size < 3) topicBefore(s.place)?.let { t -> if (t.stems.none { it in Text.content(l.text) }) l = l.copy(text = "${l.text.trimEnd('.')} (${t.text}).") }
                // A proposal and the "let's go with…" that takes it up are one decision, in the words of the second.
                val taken2 = out.indexOfLast { o -> o.from.any { id -> all.any { it.id == id && it.voice != s.voice && it.place in s.place - 3 until s.place } } }
                if (taken2 >= 0 && Text.content(out[taken2].text).any { it in s.content }) { out[taken2] = l.copy(from = out[taken2].from + l.from, on = l.on ?: out[taken2].on); continue }
                if (out.any { Text.overlap(Text.content(it.text), Text.content(l.text)) >= .7 }) {
                    // The same thing said again: the one with a day wins, then the later one.
                    val i = out.indexOfFirst { Text.overlap(Text.content(it.text), Text.content(l.text)) >= .7 }
                    if (out[i].on == null || l.on != null && l.text.length >= out[i].text.length * .6) out[i] = l.copy(from = out[i].from + l.from)
                    continue
                }
                if (tasks.any { it.from == l.from && it.owner != Owner.BOTH }) continue
                out += l
            }
            return out.take(8)
        }

        fun openQuestions(): List<Line> {
            val out = ArrayList<Line>()
            for (s in all) {
                if (!s.isQuestion || s.cut || s.request != null || s.small || s.content.isEmpty() || s.words.size < 4) continue
                val replies = reply(s)
                // Asked twice in one breath: the first is the question, the second only narrows it.
                if (s.place > 0 && all[s.place - 1].let { it.voice == s.voice && it.isQuestion && it.words.size >= 4 }) continue
                val open = replies.isEmpty() || replies.take(2).any { Acts.unsure(it) } && replies.none { Acts.yes(it) && !Acts.unsure(it) }
                if (!open) continue
                // Answered later after all, by either side, in a sentence about the same thing.
                if (replies.isEmpty() && all.drop(s.place + 1).take(8).any { !it.isQuestion && it.voice != s.voice && Text.overlap(it.content, s.content) >= .5 }) continue
                val l = line(s).let { if (s.bangla || it.text.endsWith("…")) it else it.copy(text = it.text.trimEnd('.', ' ', '?') + "?") }
                val topic = if (THIS.containsMatchIn(s.text) || s.content.size < 2) topicBefore(s.place) else null
                out += if (topic != null && topic.stems.none { it in Text.content(l.text) }) l.copy(text = l.text.trimEnd('?', '.', ' ') + "? (${topic.text})", on = null) else l.copy(on = null)
            }
            return out.distinctBy { it.text }.take(6)
        }

        fun facts(decisions: List<Line>, tasks: List<Task>): List<Line> {
            val taken = (decisions.flatMap { it.from }).toSet() + tasks.flatMap { it.from }
            val out = ArrayList<Pair<Line, Double>>()
            for (s in all) {
                if (s.isQuestion || s.small || s.cut || s.words.size < 5 || s.stands < .3 || s.id in taken && !s.text.contains(HARD) || Acts.no(s) && !s.text.contains(HARD) || LETS_TALK.containsMatchIn(s.text)) continue
                val figures = Numbers.figures(s.text)
                var x = 0.0
                if (MONEY.containsMatchIn(figures)) x += 3
                if (HARD.containsMatchIn(s.text)) x += 2
                val day = day(s)
                if (day != null) x += 1.5 + (if (day.time != null) 1.0 else 0.0)
                if (Regex("\\d{2,}").containsMatchIn(Text.asciiDigits(figures))) x += 1
                if (x < 1.5 || s.promise != null && x < 3 || s.content.size < 2 && x < 3) continue
                var l = line(s).copy(on = day)
                // "They moved it to Tuesday" says nothing alone.
                if (!s.bangla && LEANS_ON.containsMatchIn(s.text)) topicBefore(s.place)?.let { t -> if (t.stems.none { it in Text.content(l.text) }) l = l.copy(text = "${t.text.capital()}: ${l.text.replaceFirstChar { it.lowercase() }}") }
                // A new day for the same thing replaces the old one.
                val old = out.indexOfFirst { Text.overlap(Text.content(it.first.text), Text.content(l.text)) >= .7 }
                if (old >= 0) { if (day != null) out[old] = l to x } else out += l to x
            }
            return out.sortedByDescending { it.second }.take(6).map { it.first }.sortedBy { it.from.first() }
        }

        fun risks(used: Set<Int>): List<Line> = all.map { it to Acts.risk(it) }.filter { (s, x) -> x >= 1 && !s.cut && !(s.id in used && x < 2) && s.request == null && s.promise == null }
            .sortedByDescending { it.second }.take(4).sortedBy { it.first.place }.map { (s, _) ->
                // "One risk I want to mention." is only the lead-in; the sentence after it is the risk.
                val next = all.getOrNull(s.place + 1)
                if (s.content.size <= 2 && next != null && next.voice == s.voice) line(next, next.text).let { it.copy(from = listOf(s.id, next.id).distinct()) } else line(s)
            }.distinctBy { it.text }
    }

    companion object {
        private fun rx(s: String) = Regex(s, RegexOption.IGNORE_CASE)
        private val OPENING = Regex(Text.nfc("^(?:(?:okay|ok|so|and|but|yes|yeah|no|well|great|perfect|right|hmm|um|actually|then|fine|good|sure|also|oh|alright|thanks|again|for example|certainly|awesome|absolutely|yep|yup|anyway|like i said|as i said|i know|i think|i mean|you know|basically|one risk i want to mention|হ্যাঁ|জি|আচ্ছা|ঠিক আছে|তো|ওকে)(?:[,.।!]+\\s*|\\s+(?=(?:so|and|but|then|we|i|the|let's|it|they|ok|yes|no|that)\\b)))+"), RegexOption.IGNORE_CASE)
        private val CLOSING = rx("[, ]+(?:okay|ok|right|you know|i think|i guess|actually|please)([.?!]?)$")
        /** A name someone is called by: at the start before a comma or a "can you", or behind a comma at the end. */
        private val CALLED = Regex("^(?:(?:[Oo]kay|[Ss]o|[Aa]nd|[Hh]ey|[Hh]i|[Tt]hanks|[Gg]reat|[Aa]lso|[Aa]lright|[Tt]hen)[, ]+)*([A-Z][a-z]{1,14})(?:,| (?=(?:can|could|will|would|please|do|did|are|have) ))|, ([A-Z][a-z]{1,14})[.?!]?$")
        /** "I think", "I would say", "you know": how sure someone sounds, not what they say. */
        private val HEDGE = rx("(^|[,;.] |\\b(?:and|but|so|because|that|which|when|if|where|then) )(?:i think|i would say|i'd say|i guess|i mean|i believe|i feel like|i would think|obviously|of course|basically|you know|frankly|to be honest|honestly)(?: that)?,? (?=\\p{L})")
        /** "Steve, we have…": who it was said to. */
        /** "That it's not the issue", "That we intend to keep it": the end of a sentence whose beginning is gone. */
        private val THAT = rx("^that (?=(?:we|i|you|they|he|she|it|it's|we're|we'll|i'm|i'll|you're|they're|there|there's|the)\\b)")
        private val SPOKEN_TO = Regex("^[A-Z][a-z]{2,14}, (?=(?:we|I|you|the|it|that|there|this|our)\\b)")
        private val JOINT = rx("[,;.]? (?:and|but|because|so|which|where|when|if|while|after|before|since)\\b|[,;] ")
        private val IT = rx("\\b(?:it|that|this|them|one)\\b")
        private val WEEKDAY = rx("(?:on )?(?:mon|tues|wednes|thurs|fri|satur|sun)day(?: (?:morning|afternoon|evening|night))?")
        private val AND = rx(" (?:and|but|so|because) ")
        private val PAST = rx("\\b(?:was|were|had|did|got|went|came|sent|told|said|made|broke|began|took|gave|found|met|saw|left|lost|[a-z]{3,}ed)\\b(?! (?:to|be)\\b)")
        private val THIS = rx("\\b(?:it|that|this|they|them)\\b")
        private val EITHER = rx("^(?:is|was|will) (?:it|that|this)\\b.*\\bor\\b")
        private val LEANS_ON = rx("^(?:(?:yes|no|actually|okay|and|but|so|well|oh)[, ]+)*(?:actually )?(?:(?:no|yes)[, ]+)?(?:it|they|that|this|he|she)\\b")
        /** What may follow a day and still belongs to it: "tomorrow evening", "Friday at the latest". */
        private val REST = rx("[ .,]*(?:(?:morning|afternoon|evening|night|noon|itself|eod|end of (?:the )?day|at the latest|latest|(?:at|by|before) \\d{1,2}(?::\\d\\d)? ?(?:[ap]\\.?m\\.?)?)[ .,]*)*")
        private val SOON = rx("\\b(?:right )?(?:after|before) (?:this|the|our) (?:call|meeting)\\b|\\bright (?:now|away)\\b|\\basap\\b|\\bas soon as possible\\b")
        private val LETS = rx("^(?:let's|let us) (?!not)")
        private val TO_DO = rx("^to (?=[a-z]{2,} )")
        private val LETS_TALK = rx("\\blet's (?:go through|start|talk|discuss|begin|move on)\\b")
        private val DECIDED_LEAD = rx("^(?:(?:okay|so|yes|great|that makes sense|i agree|agreed|fine|then|perfect)[,. ]+)*(?:so )?(?:we (?:have )?(?:agreed?|decided)(?: that| to)?[, ]+)?")
        private val HARD = rx("\\b(expires?|deadline|due (?:on|by|date)|budget|costs?|price|approved|launch(?:es)?|goes live|moved (?:it )?to|starts? on|ends? on|scheduled|salary|rate|invoice)\\b|${Text.nfc("খরচ|বাজেট|দাম|মেয়াদ|শেষ দিন")}")
        private val MONEY = Regex("[$৳£€₹]\\s?\\d|\\d+(?:\\.\\d+)?%|\\d[\\d,.]*\\s?(?:taka|dollars|usd|bdt|tk)\\b", RegexOption.IGNORE_CASE)
        private val VAGUE = "ask check let know confirm forward update look see tell find send share do handle follow get back call mail email message try note add finish sort team everyone everybody people client customer".split(' ').map(Text::stem).toSet()
    }
}
