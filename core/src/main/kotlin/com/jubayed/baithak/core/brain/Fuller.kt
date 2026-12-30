package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.speech.Archive
import com.jubayed.baithak.core.speech.Pack

/**
 * The language model that the app offers for fuller summaries: Google's Gemma 4 E2B, in the form that Google makes for
 * phones. Of five small models that were given the same calls it wrote the clearest notes with the fewest slips, in
 * the least time. In this form the graphics chip can run it, and a small helper model in the same file guesses the next words ahead,
 * so that it writes several times as fast as the first form did, and with less heat.
 */
object Fuller {
    const val TITLE = "Gemma 4 E2B"
    /** What a phone must have in all, in MB, for the model to sit beside everything else on it. */
    const val RAM_MB = 5_400L
    /** How the name of a file ends that Google's own engine runs, on the graphics chip or the processor. Every other goes to llama.cpp. */
    const val CHIP = ".litertlm"
    private const val FILE = "gemma-4-E2B-it$CHIP"
    /** A test puts a small one in its place. */
    var pack = Pack("fuller-gemma-4-e2b-chip", 0, listOf(Archive("https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/$FILE", 2_481_831_936L, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", null, listOf(FILE))))
    /** What an earlier version fetched. It goes on working until the better one is here, and is not fetched again. */
    class Was(val id: String, val file: String, val title: String)
    val was = listOf(Was("fuller-gemma-4-e2b", "gemma-4-E2B_q4_0-it.gguf", "Gemma 4 E2B"), Was("fuller-qwen3-4b", "Qwen3-4B-Q4_K_M.gguf", "Qwen3 4B"))
}
