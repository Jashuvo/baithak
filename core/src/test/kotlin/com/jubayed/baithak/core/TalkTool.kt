package com.jubayed.baithak.core

import com.jubayed.baithak.core.voice.Talkers
import com.jubayed.baithak.core.voice.VoiceModels
import java.io.File

/** What the voice network alone says of a recording: from, to, voice. To be held against sherpa-onnx's own program. */
fun main(args: Array<String>) {
    VoiceModels.talk(CallTool.models, 2).use { net -> for (p in args) { val x = CallTool.wav(File(p)).let { s -> FloatArray(s.size) { s[it] / 32768f } }
        Talkers(net).turns(x.size.toLong(), { a, b -> x.copyOfRange(a.toInt(), b.toInt()) })!!.forEach { println("${it.from / 1000.0} ${it.to / 1000.0} ${it.voice}") } } }
}
