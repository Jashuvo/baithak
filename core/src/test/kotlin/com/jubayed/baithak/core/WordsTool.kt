package com.jubayed.baithak.core

import com.jubayed.baithak.core.speech.Looks
import com.jubayed.baithak.core.speech.SpeechModel
import java.io.File

/** Writes down stretches of a one-channel file, with the time of every word. gradle :core:show -PcoreOnly -Pmain=com.jubayed.baithak.core.WordsToolKt -Pargs=model,threads,file:from:to... */
fun main(args: Array<String>) {
    if (args[0] == "clear-en") Looks.show(File(CallTool.models, "clear-en/cohere-decoder.int8.onnx"))
    SpeechModel.of(args[0])!!.open(CallTool.models, args[1].toInt()).use { m ->
        var t = 0f; var l = 0f
        for (a in args.drop(2)) { val (f, from, to) = a.split(':'); val s = CallTool.wav(File(f)); val x = FloatArray((to.toInt() - from.toInt()) * 16_000) { s[from.toInt() * 16_000 + it] / 32768f }
            val t0 = System.nanoTime(); val h = m.words(x); t += (System.nanoTime() - t0) / 1e9f; l += x.size / 16_000f
            println("sure %.2f  ".format(h.sure) + h.text.split(' ').zip(h.starts.toList()) { w, at -> "$w@%.2f".format(at / 1000f) }.joinToString(" ")) }
        println("%.3f of real time".format(t / l))
    }
}
