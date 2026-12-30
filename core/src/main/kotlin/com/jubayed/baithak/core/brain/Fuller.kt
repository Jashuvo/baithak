package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.speech.Archive
import com.jubayed.baithak.core.speech.Pack

/**
 * The language models that the app offers for the notes, Google's Gemma 4 in the form that Google makes for phones. A phone with
 * room for it gets the bigger one, E4B: given the same calls it left out less, got more of the misheard names right and put the
 * steps of a work in better order, at a bit more than half the pace. Every other gets E2B.
 *
 * In this form the graphics chip can run them, and a small helper model in the same file guesses the next words ahead,
 * so that they write several times as fast as the first form did, and with less heat.
 */
object Fuller {
    const val TITLE = "Gemma 4 E2B"
    const val BETTER = "Gemma 4 E4B"
    /** What a phone must have in all, in MB, for the model to sit beside everything else on it: the smaller one, and the better one on phones sold with 12 GB or more. */
    const val RAM_MB = 5_400L; const val BETTER_MB = 10_400L
    /** How the name of a file ends that Google's own engine runs, on the graphics chip or the processor. Every other goes to llama.cpp. */
    const val CHIP = ".litertlm"
    private const val FILE = "gemma-4-E2B-it$CHIP"
    /** A test puts a small one in its place. */
    var pack = Pack("fuller-gemma-4-e2b-chip", 0, listOf(Archive("https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/$FILE", 2_481_831_936L, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", null, listOf(FILE))))
    private const val BIG = "gemma-4-E4B-it$CHIP"
    var better = Pack("fuller-gemma-4-e4b-chip", 0, listOf(Archive("https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/b36a48015f01c40eb6f973fc4dd3b7e67d1f734e/$BIG", 3_486_040_064L, "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", null, listOf(BIG))))
    /** What an earlier version fetched. It goes on working until the better one is here, and is not fetched again. */
    class Was(val id: String, val file: String, val title: String)
    val was = listOf(Was("fuller-gemma-4-e2b", "gemma-4-E2B_q4_0-it.gguf", "Gemma 4 E2B"), Was("fuller-qwen3-4b", "Qwen3-4B-Q4_K_M.gguf", "Qwen3 4B"))
}
