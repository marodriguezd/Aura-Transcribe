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
 * whose rows opened the browser at unpinned repository pages. The
 * pin below was verified against the Hugging Face API and is
 * recorded in `MODEL_LICENSE.md`; a download whose hash does not
 * match is discarded, never installed. The model is Apache-2.0.
 * Pure data and lookups only, so the table itself is unit-tested
 * (`LlmDownloadCatalogTest`).
 *
 * The single entry is the house companion of the LiteRT-LM
 * migration (Miguel's decision, 2026-12-25): a `.litertlm`
 * artifact, served by the LiteRT-LM runtime — the stage's only
 * engine since M4 retired the llama.cpp path and its GGUF
 * companions with it. Its quantisation class is
 * **mixed48-Hadamard (mixed int4/int8, fp32 activations)** — there is
 * no pure-int4 artifact of this model, and nothing in the app may
 * call it one.
 */
object LlmDownloadCatalog {

    const val QWEN35_08B = "qwen3.5-0.8b"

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
