package com.jubayed.baithak.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import com.jubayed.baithak.core.io.Slim
import com.jubayed.baithak.core.speech.Cohere
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A small network with the parts that count in the speech model: a list to look up in, a multiplication, a convolution, and a memory. */
class SlimTest {
    private val dir = createTempDirectory("slim").toFile()
    private val model = File(dir, "small.onnx").also { f -> SlimTest::class.java.getResourceAsStream("/small.onnx")!!.use { i -> f.outputStream().use(i::copyTo) } }

    private fun run(f: File, room: Long): Pair<FloatArray, Long> {
        val env = OrtEnvironment.getEnvironment()
        return env.createSession(f.path).use { s ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(12) { it * 7L }), longArrayOf(1, 12)).use { a -> OnnxTensor.createTensor(env, FloatBuffer.allocate((room * 2).toInt()), longArrayOf(1, room, 2)).use { b ->
                s.run(mapOf("ids" to a, "in_self_k" to b)).use { r -> val x = (r.get("x3").get() as OnnxTensor).floatBuffer; FloatArray(x.remaining()).also(x::get) to (r.get("out_self_k").get() as OnnxTensor).info.shape[1] }
            } }
        }
    }

    @Test fun packedItSaysTheSame() {
        if (System.getProperty("onnxruntime.native.path") == null) return
        val to = File(dir, "packed.onnx"); val beside = File(dir, "packed.onnx.weights"); val before = run(model, 1024); val far = ArrayList<Float>()
        assertEquals(2, Slim.pack(model, to, beside, 1024 to 256) { far += it }); assertTrue(to.length() < 5_000, "${to.length()}"); assertTrue(beside.length() < model.length() / 2)
        val after = run(to, 256); assertEquals(256, after.second); assertEquals(before.first.size, after.first.size); assertTrue(Cohere.alike(before.first, after.first) > .9999); assertEquals(far.sorted(), far); assertTrue(far.last() <= 1f)
        model.delete(); assertTrue(run(to, 256).first.contentEquals(after.first), "It doesn't need the file it came from")
    }

    @Test fun halfAFileIsRefused() { val x = model.readBytes(); model.writeBytes(x.copyOf(x.size / 2)); assertFailsWith<IOException> { Slim.pack(model, File(dir, "a"), File(dir, "b")) } }
}
