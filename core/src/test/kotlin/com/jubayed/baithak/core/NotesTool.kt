package com.jubayed.baithak.core

import com.jubayed.baithak.core.voice.WhoIsWho
import java.io.File
import java.io.PrintStream

/** The notes of calls whose words are already written down: lines of from, to, voice (from 0) and text. */
fun main(args: Array<String>) {
    System.setOut(PrintStream(System.out, true, "UTF-8"))
    for (p in args) {
        val said = File(p).readLines().map { it.split('\t') }.filter { it.size == 4 }.mapIndexed { n, (a, b, v, t) -> Utterance(n + 1, Who.THEM, a.toLong(), b.toLong(), t, voice = v.toInt() + 1) }
        val info = CallInfo(Fixtures.tuesday, "Team", group = true, voices = said.maxOf { it.voice }, people = WhoIsWho.guess(said))
        val n = Engine(info).notes(said); println("=== ${File(p).name}\n>> ${n.gist()}\n" + Fixtures.show(n))
    }
}
