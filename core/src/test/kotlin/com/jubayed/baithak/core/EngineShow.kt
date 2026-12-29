package com.jubayed.baithak.core

import java.io.PrintStream

fun main(args: Array<String>) {
    System.setOut(PrintStream(System.out, true, "UTF-8"))
    if (args.isNotEmpty()) { println(Fixtures.show(Engine(CallInfo(Fixtures.tuesday, args.getOrElse(1) { "Nadia" })).notes(Fixtures.saved(args[0])))); return }
    println(Fixtures.show(Engine(CallInfo(Fixtures.tuesday, "Launch group", group = true, voices = 4, people = com.jubayed.baithak.core.voice.WhoIsWho.guess(Fixtures.script("team-call.tsv")).also(::println))).notes(Fixtures.script("team-call.tsv"))))
    println(Fixtures.show(Engine(CallInfo(Fixtures.tuesday, "Nadia Rahman")).notes(Fixtures.script("release-call.tsv"))))
    println(Fixtures.show(Engine(CallInfo(Fixtures.tuesday, "করিম ভাই")).notes(Fixtures.script("ghor-bhara.tsv"))))
}
