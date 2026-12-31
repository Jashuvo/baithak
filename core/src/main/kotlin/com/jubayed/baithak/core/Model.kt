package com.jubayed.baithak.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The two sides of a call. [ME] is the phone's owner, heard by the microphone; [THEM] is everyone
 * else, copied from WhatsApp's own sound. They arrive on two separate channels, so who spoke is
 * known and never guessed, and the notes lean on that: "I'll send it" is a different task on each side.
 */
enum class Who {
    ME, THEM;

    val other get() = if (this == ME) THEM else ME
}

/**
 * One stretch of speech by one person. [id] is its place in the transcript and never changes. [voice] says which person:
 * 0 is the owner, 1 and up are the others, told apart by their voices when there are several.
 */
data class Utterance(val id: Int, val who: Who, val startMs: Long, val endMs: Long, val text: String, val voice: Int = if (who == Who.ME) 0 else 1)

/** Everything the notes need to know about a call besides its words. */
data class CallInfo(
    /** When the call began, in the phone's own time zone: "tomorrow" is counted from here. */
    val began: LocalDateTime,
    /** The other person as WhatsApp's notification names them, or null. */
    val name: String? = null,
    val group: Boolean = false,
    /** One microphone or one track heard everyone, so who spoke is not known: everything counts as [Who.THEM]. */
    val flat: Boolean = false,
    /** Names of the others by voice, as far as they are known. */
    val people: Map<Int, String> = emptyMap(),
    /** How many others were told apart. */
    val voices: Int = 1,
) {
    /** Several others, so that "the other person" would say nothing. */
    val many: Boolean get() = voices > 1 && !flat
    /** What voice number [voice] is called; not for the owner, whom every place calls its own way. */
    fun name(voice: Int): String = people[voice]?.trim()?.takeIf { it.isNotEmpty() } ?: if (many) "Speaker $voice" else them
    /** The same for the middle of a sentence: the first name, unless two share it. */
    fun short(voice: Int): String {
        if (!many && voice !in people) return themShort
        val whole = name(voice); if (voice !in people) return whole
        val first = whole.substringBefore(' '); return if (people.count { it.value.trim().substringBefore(' ').equals(first, true) } > 1) whole else first
    }

    /** How the notes call the other side. */
    val them: String get() = if (flat) "Someone" else name?.trim()?.takeIf { it.isNotEmpty() } ?: if (group) "The group" else "The other person"
    /** The first name alone, for the middle of a sentence. */
    val themShort: String
        get() = if (flat || group || name.isNullOrBlank()) them.replaceFirstChar { it.lowercase() } else name.trim().substringBefore(' ')
}

/** A day, and maybe a time, that someone said. [said] is their own words for it. */
data class When(val date: LocalDate, val time: LocalTime? = null, val said: String = "", val range: IntRange = IntRange.EMPTY)

/** A line of the notes, with the utterances it rests on, so a tap can go to the moment it was said. */
data class Line(val text: String, val from: List<Int>, val on: When? = null)

/** Whose job it is. [OTHER] is someone who was not speaking: "Farhan will check". */
enum class Owner { ME, THEM, BOTH, OTHER }

/** Something someone took on, or was asked to do. */
data class Task(
    val owner: Owner,
    val text: String,
    val from: List<Int>,
    val due: When? = null,
    /** False while it was only asked for and nobody answered. */
    val agreed: Boolean = true,
    val done: Boolean = false,
    /** For [Owner.OTHER], their name. */
    val ownerName: String? = null,
)

/** A part of the call about one thing. */
data class Chapter(val title: String, val fromMs: Long, val toMs: Long, val points: List<Line>, val first: Int, val last: Int)

/** One of the main things the call was about: [result] says what came of it, [points] what was said on it, and [ms] how long they were at it, wherever in the call that was. */
data class Topic(val title: String, val result: String, val points: List<Line>, val ms: Long = 0)

/** One step of some work that was shown in the call: what to do, in order, and in [mind] what to watch out for. */
data class Step(val title: String, val does: List<Line>, val mind: List<Line> = emptyList())

/** A site, a program, a sheet or a chat that was named: where it is and what for, as far as that was said. */
data class Tool(val name: String, val where: String, val use: String, val from: List<Int> = emptyList())

/** Something that can go wrong, and what to do then. */
data class Trouble(val sees: String, val does: String, val from: List<Int> = emptyList())

/** What one person brought to the call: how long they talked, and the weightiest things they said. */
data class Person(val voice: Int, val ms: Long, val points: List<Line>)

data class CallNotes(
    val title: String,
    val overview: List<Line>,
    val tasks: List<Task>,
    val decisions: List<Line>,
    val questions: List<Line>,
    val facts: List<Line>,
    val risks: List<Line>,
    val chapters: List<Chapter>,
    /** Who wrote these: "rules", or the language model's name. */
    val by: String = "rules",
    /** Everyone who spoke, whoever talked most first. Empty when the voices were not told apart. */
    val people: List<Person> = emptyList(),
    /** The talk point by point, as a language model tells it. Empty when the rules wrote the notes. */
    val points: List<Line> = emptyList(),
    /** The main subjects, each put together from wherever it came up. Empty in notes from before version 3.1; then the chapters stand in for them. */
    val topics: List<Topic> = emptyList(),
    /** Where somebody showed how something is done: the work step by step, what is needed before, what was named, and what can go wrong. */
    val steps: List<Step> = emptyList(),
    val needs: List<Line> = emptyList(),
    val tools: List<Tool> = emptyList(),
    val troubles: List<Trouble> = emptyList(),
    /** When they were written, in ms since 1970, and how many seconds that took; 0 in notes from before version 3.5. */
    val made: Long = 0,
    val took: Int = 0,
) {
    /** Whether a language model wrote them, in its own words, and not the rules in the words that were said. */
    val told get() = by != "rules"
    val isEmpty get() = overview.isEmpty() && tasks.isEmpty() && decisions.isEmpty() && questions.isEmpty() && facts.isEmpty() && risks.isEmpty()
}

/** What stands large on top of the call, and in the list: the title that a model gave it, or by the rules what it came to, in one sentence that can stand alone. */
fun CallNotes.gist(): String {
    if (told && title.length > 3) return title
    val from = if (told) overview + decisions else decisions.filter { it.text.length in 20..160 } + overview + decisions
    val lines = from.map { it.text.trim() }.filter { it.length >= 12 }
    val t = lines.firstOrNull { it.count { c -> c == ' ' } >= 5 } ?: lines.firstOrNull() ?: return title
    return t.short(if (told) 190 else 140).let { if (it.last().isLetterOrDigit()) "$it." else it }
}

/** Cut where a thought ends, so that no sentence stops in its middle without saying so. */
fun String.short(most: Int): String {
    if (length <= most) return this
    val ends = Regex("[.!?।](?=\\s)").findAll(this).map { it.range.first + 1 }.filter { it in most / 3..most }.lastOrNull(); if (ends != null) return substring(0, ends)
    val part = Regex("[,;:](?=\\s)").findAll(this).map { it.range.first }.filter { it in most / 2..most }.lastOrNull() ?: lastIndexOf(' ', most).takeIf { it > most / 2 } ?: most
    return substring(0, part).trimEnd(',', ';', ':', ' ') + "…"
}
