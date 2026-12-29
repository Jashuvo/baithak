package com.jubayed.baithak.core
import com.jubayed.baithak.core.speech.SpeechModel
import java.io.File
/** SlimTool models-folder : packs the English model there as the app does it on the phone. */
fun main(a: Array<String>) { val root = File(a[0]); val t = System.nanoTime(); var last = -1; println("could: ${SpeechModel.BEST.canSlim(root)}, done: ${SpeechModel.BEST.slim(root) { val n = (it * 10).toInt(); if (n != last) { last = n; println("$n of 10 after ${(System.nanoTime() - t) / 1_000_000} ms") } }}, in ${(System.nanoTime() - t) / 1_000_000} ms, left to do: ${SpeechModel.BEST.canSlim(root)}"); File(root, SpeechModel.BEST.id).listFiles()!!.sorted().forEach { println("${it.length()} ${it.name}") } }
