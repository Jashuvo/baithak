package com.jubayed.baithak.core.brain

import com.jubayed.baithak.core.speech.Archive
import com.jubayed.baithak.core.speech.Pack

/**
 * The language model that the app offers for fuller summaries: Google's Gemma 4 E2B, trained by its makers to be as good
 * at four bits, and taken straight from them. Of five small models that were given the same calls it wrote the
 * clearest notes with the fewest slips, in the least time. Half of it is a table of which each word needs one row:
 * that half stays on the storage, and the rest takes about 1.6 GB of memory while it writes.
 */
object Fuller {
    const val TITLE = "Gemma 4 E2B"
    /** What a phone must have in all, in MB, for the model to sit beside everything else on it. */
    const val RAM_MB = 5_400L
    private const val FILE = "gemma-4-E2B_q4_0-it.gguf"
    /** A test puts a small one in its place. */
    var pack = Pack("fuller-gemma-4-e2b", 0, listOf(Archive("https://huggingface.co/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/main/$FILE", 3_349_516_256L, "fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634", null, listOf(FILE))))
    /** The one that version 2.1 fetched. It goes on working until the better one is here, and is not fetched again. */
    const val WAS = "fuller-qwen3-4b"
    const val WAS_FILE = "Qwen3-4B-Q4_K_M.gguf"
    const val WAS_TITLE = "Qwen3 4B"
}
