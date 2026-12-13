package com.marodriguezd.auratranscribe;

/**
 * The local-LLM companions the app can download itself for on-device
 * post-processing: for each catalog model the pinned Hugging Face URL,
 * the file name it installs under in {@code filesDir()/llm_models/}, the
 * exact byte size and the SHA-256 the downloaded file must match before
 * it is installed.
 *
 * <p>This is the LLM mirror of {@link ModelDownloadCatalog} and replaces
 * the old {@code LocalModelSettings.RECOMMENDED_LOCAL_MODELS} table,
 * whose rows opened the browser at unpinned repository pages. The pins
 * below were verified against the Hugging Face API on 2026-12-10 (the
 * Qwen3 1.7B pin was re-verified on 2026-12-13, when that entry moved
 * from the Q4_K_M file to Unsloth's dynamic 2-bit UD-IQ2_M quant of the
 * same model at the same revision) and are
 * recorded in {@code MODEL_LICENSE.md}; a download whose hash does not
 * match is discarded, never installed. All four models are Apache-2.0.
 * Pure data and lookups only, so the table itself is unit-tested
 * ({@code LlmDownloadCatalogTest}).
 */
final class LlmDownloadCatalog {

    static final String QWEN3_06B = "qwen3-0.6b";
    static final String QWEN3_17B = "qwen3-1.7b";
    static final String QWEN3_4B = "qwen3-4b";
    static final String SMOLLM3_3B = "smollm3-3b";

    static final class Entry {
        final String key;
        final String displayName;
        final String fileName;
        final String url;
        final String sha256;
        final long sizeBytes;

        Entry(String key, String displayName, String fileName, String url,
              String sha256, long sizeBytes) {
            this.key = key;
            this.displayName = displayName;
            this.fileName = fileName;
            this.url = url;
            this.sha256 = sha256;
            this.sizeBytes = sizeBytes;
        }
    }

    private static final Entry[] ENTRIES = {
            new Entry(QWEN3_06B,
                    "Qwen3 0.6B",
                    "Qwen3-0.6B-Q4_K_M.gguf",
                    "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/50968a4468ef4233ed78cd7c3de230dd1d61a56b/Qwen3-0.6B-Q4_K_M.gguf",
                    "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
                    396_705_472L),
            new Entry(QWEN3_17B,
                    "Qwen3 1.7B",
                    "Qwen3-1.7B-UD-IQ2_M.gguf",
                    "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/d7f544eead698dbd1f15126ef60b45a1e1933222/Qwen3-1.7B-UD-IQ2_M.gguf",
                    "0616ab2f6543a28e119bf3e7a24c5c7686b86b16fae69bea81b457c30506d358",
                    708_715_072L),
            new Entry(QWEN3_4B,
                    "Qwen3 4B",
                    "Qwen3-4B-Q4_K_M.gguf",
                    "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/bc640142c66e1fdd12af0bd68f40445458f3869b/Qwen3-4B-Q4_K_M.gguf",
                    "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
                    2_497_280_256L),
            new Entry(SMOLLM3_3B,
                    "SmolLM3 3B",
                    "SmolLM3-Q4_K_M.gguf",
                    "https://huggingface.co/ggml-org/SmolLM3-3B-GGUF/resolve/4965cb60b150737b68a0408c36aeefb65078f894/SmolLM3-Q4_K_M.gguf",
                    "8334b850b7bd46238c16b0c550df2138f0889bf433809008cc17a8b05761863e",
                    1_915_305_312L),
    };

    private LlmDownloadCatalog() {}

    static Entry[] entries() {
        return ENTRIES.clone();
    }

    /** Catalog entry for a catalog key, or null. */
    static Entry forKey(String key) {
        if (key == null) return null;
        for (Entry entry : ENTRIES) {
            if (entry.key.equals(key)) return entry;
        }
        return null;
    }

    /** Catalog entry an installed file name belongs to, or null. */
    static Entry forFileName(String fileName) {
        if (fileName == null) return null;
        for (Entry entry : ENTRIES) {
            if (entry.fileName.equals(fileName)) return entry;
        }
        return null;
    }
}
