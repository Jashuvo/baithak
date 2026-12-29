package com.jubayed.baithak.core

import com.jubayed.baithak.core.voice.WhoIsWho
import java.io.File

/** The notes of sorted calls (files that VoicesTool wrote), with the names found in the talk. */
fun main(args: Array<String>) = args.filter { it != "-n" }.forEach { f ->
    val talk = File(f).readLines().mapIndexed { i, l -> l.split('\t').let { Utterance(i, Who.THEM, it[0].toLong(), it[1].toLong(), it[3], it[2].toInt() + 1) } }; val people = WhoIsWho.guess(talk)
    println("${File(f).name.take(7)}: $people"); if ("-n" in args) println(Fixtures.show(Engine(CallInfo(Fixtures.tuesday, group = true, voices = talk.maxOf { it.voice }, people = people)).notes(talk)))
}
