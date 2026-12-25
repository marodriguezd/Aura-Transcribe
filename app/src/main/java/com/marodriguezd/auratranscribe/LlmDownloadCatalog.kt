package com.marodriguezd.auratranscribe

/**
 * The local-LLM companions the app can download itself for on-device
 * post-processing: for each catalog model the pinned Hugging Face URL,
 * the file name it installs under in `filesDir()/llm_models/`, the
 * exact byte size and the SHA-256 the downloaded file must match before
 * it is installed.
 *
 * This is the LLM mirror of [ModelDownloadCatalog] and replaces
 * the old `LocalModelSettings.RECOMMENDED_LOCAL_MODELS` table,
 * whose rows opened the browser at unpinned repository pages. The pins
 * below were verified against the Hugging Face API on 2026-12-10 (the
 * Qwen3 1.7B pin was re-verified on 2026-12-13, when that entry moved
 * from the Q4_K_M file to Unsloth's dynamic 2-bit UD-IQ2_M quant of the
 * same model at the same revision) and are
 * recorded in `MODEL_LICENSE.md`; a download whose hash does not
 * match is discarded, never installed. All four models are Apache-2.0.
 * Pure data and lookups only, so the table itself is unit-tested
 * (`LlmDownloadCatalogTest`).
 *
 * The first entry is the house companion of the LiteRT-LM migration
 * (Miguel's decision, 2026-12-25): a `.litertlm` artifact, served by
 * the LiteRT-LM runtime behind the router's extension dispatch, where
 * the retired Qwen3-0.6B GGUF used to sit. Its quantisation class is
 * **mixed48-Hadamard (mixed int4/int8, fp32 activations)** — there is
 * no pure-int4 artifact of this model, and nothing in the app may
 * call it one. The remaining three entries are GGUF companions on the
 * legacy llama.cpp path until M4 retires it.
 */
object LlmDownloadCatalog {

    const val QWEN35_08B = "qwen3.5-0.8b"
    const val QWEN3_17B = "qwen3-1.7b"
    const val QWEN3_4B = "qwen3-4b"
    const val SMOLLM3_3B = "smollm3-3b"

    class Entry(
        @JvmField val key: String,
        @JvmField val displayName: String,
        @JvmField val fileName: String,
        @JvmField val url: String,
        @JvmField val sha256: String,
        @JvmField val sizeBytes: Long,
    )

    private val ENTRIES = arrayOf(
        Entry(
            QWEN35_08B,
            "Qwen3.5 0.8B",
            "Qwen3.5-0.8B_mixed48_h1024.litertlm",
            "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/425f6cc475e0144a0aff276beb00f46a5b0218a8/Qwen3.5-0.8B_mixed48_h1024.litertlm",
            "61c65dbcaa86461184df1b60a82941c5d3e65fb535411d1b2192ccf222e98b35",
            486_539_264L,
        ),
        Entry(
            QWEN3_17B,
            "Qwen3 1.7B",
            "Qwen3-1.7B-UD-IQ2_M.gguf",
            "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/d7f544eead698dbd1f15126ef60b45a1e1933222/Qwen3-1.7B-UD-IQ2_M.gguf",
            "0616ab2f6543a28e119bf3e7a24c5c7686b86b16fae69bea81b457c30506d358",
            708_715_072L,
        ),
        Entry(
            QWEN3_4B,
            "Qwen3 4B",
            "Qwen3-4B-Q4_K_M.gguf",
            "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/bc640142c66e1fdd12af0bd68f40445458f3869b/Qwen3-4B-Q4_K_M.gguf",
            "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
            2_497_280_256L,
        ),
        Entry(
            SMOLLM3_3B,
            "SmolLM3 3B",
            "SmolLM3-Q4_K_M.gguf",
            "https://huggingface.co/ggml-org/SmolLM3-3B-GGUF/resolve/4965cb60b150737b68a0408c36aeefb65078f894/SmolLM3-Q4_K_M.gguf",
            "8334b850b7bd46238c16b0c550df2138f0889bf433809008cc17a8b05761863e",
            1_915_305_312L,
        ),
    )

    @JvmStatic
    fun entries(): Array<Entry> = ENTRIES.clone()

    /** Catalog entry for a catalog key, or null. */
    @JvmStatic
    fun forKey(key: String?): Entry? {
        if (key == null) return null
        for (entry in ENTRIES) {
            if (entry.key == key) return entry
        }
        return null
    }

    /** Catalog entry an installed file name belongs to, or null. */
    @JvmStatic
    fun forFileName(fileName: String?): Entry? {
        if (fileName == null) return null
        for (entry in ENTRIES) {
            if (entry.fileName == fileName) return entry
        }
        return null
    }
}
