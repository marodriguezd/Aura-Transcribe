package com.marodriguezd.auratranscribe

/**
 * The speech models the app can download itself: for each catalog model
 * (keyed by its [ModelLanguageGrades] key) its display name, the pinned
 * Hugging Face URL, the file name it installs under in
 * `filesDir()/models/`, the exact byte size and the SHA-256 the
 * downloaded file must match before it is installed. The display name
 * lives here — as it does on [LlmDownloadCatalog.Entry] — so every
 * surface that names a model (the Models screen, the Home status
 * line) reads the one name from the one table.
 *
 * The URLs are the same pinned-revision URLs the model list links to
 * (PR #38 hygiene); the SHA-256 values and sizes are the ones verified
 * against the Hugging Face API and recorded in `MODEL_LICENSE.md`.
 * A download whose hash does not match is discarded, never installed —
 * this is what closes the old "import without verification" gap for
 * in-app downloads. Pure data and lookups only, so the table itself is
 * unit-tested (`ModelDownloadCatalogTest`).
 */
object ModelDownloadCatalog {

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
            ModelLanguageGrades.PARAKEET_110M,
            "Parakeet TDT 110M",
            "parakeet-tdt_ctc-110m-Q8_0.gguf",
            "https://huggingface.co/handy-computer/parakeet-tdt_ctc-110m-gguf/resolve/1c3f0d5378fdd358905cc410a93ed9e64f52d170/parakeet-tdt_ctc-110m-Q8_0.gguf",
            "7dd44c74a331d788a4e5f8b16913b3feb29ced22cf5613aad0e0f6cd30516296",
            135_373_280L,
        ),
        Entry(
            ModelLanguageGrades.CANARY_180M,
            "Canary 180M Flash",
            "canary-180m-flash-Q8_0.gguf",
            "https://huggingface.co/epapanita/canary-180m-flash-gguf/resolve/df29a9b3faef9844a68571c8ba201787aa38bee8/canary-180m-flash-Q8_0.gguf",
            "e13c7f5d0952b056a027cfffec13e3a3a134d1608babed24f983568f141e297c",
            218_447_552L,
        ),
        Entry(
            ModelLanguageGrades.SENSEVOICE,
            "SenseVoice Small",
            "SenseVoiceSmall-Q8_0.gguf",
            "https://huggingface.co/handy-computer/SenseVoiceSmall-gguf/resolve/ff8f085a8fa2e5ccae0e849ef19ebc6dc18e608b/SenseVoiceSmall-Q8_0.gguf",
            "6c759ee4c9748c9b3f7a5a60ca74f0f7e685fb9d45d1378fce7cfd62f59adf29",
            252_684_608L,
        ),
        Entry(
            ModelLanguageGrades.WHISPER_SMALL,
            "Whisper Small",
            "whisper-small-Q8_0.gguf",
            "https://huggingface.co/handy-computer/whisper-small-gguf/resolve/4afdc7942ecf1997f359deae48a63506b062eac4/whisper-small-Q8_0.gguf",
            "9b9c8811bbcc82a7766f0fb0925614bdacb0923b2cc630daeac17108b655b860",
            269_751_136L,
        ),
        Entry(
            ModelLanguageGrades.NEMOTRON,
            "Nemotron 3.5 Streaming 0.6B",
            "nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf",
            "https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf/resolve/53ce288f69326b415aeef030cfcb02a08a8096dd/nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf",
            "41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd",
            495_831_520L,
        ),
        Entry(
            ModelLanguageGrades.PARAKEET_V3,
            "Parakeet TDT 0.6B v3 Q4",
            "parakeet-tdt-0.6b-v3-Q4_K_M.gguf",
            "https://huggingface.co/handy-computer/parakeet-tdt-0.6b-v3-gguf/resolve/d8d8c32cb2017c57e5307767343e97870f8a7f53/parakeet-tdt-0.6b-v3-Q4_K_M.gguf",
            "b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181",
            485_425_504L,
        ),
        Entry(
            ModelLanguageGrades.WHISPER_TURBO,
            "Whisper Large-v3-Turbo",
            "whisper-large-v3-turbo-Q8_0.gguf",
            "https://huggingface.co/handy-computer/whisper-large-v3-turbo-gguf/resolve/18ada752005f5fddef499256f9a458d0b37a203a/whisper-large-v3-turbo-Q8_0.gguf",
            "257aa7ec9121c22c167d5e2c49e3e76b4ba0e6e27ebc13074eba0a80f8190220",
            886_381_728L,
        ),
        Entry(
            ModelLanguageGrades.QWEN3_ASR,
            "Qwen3-ASR 0.6B",
            "Qwen3-ASR-0.6B-Q8_0.gguf",
            "https://huggingface.co/handy-computer/Qwen3-ASR-0.6B-gguf/resolve/7e7c69a577fa2725dfedbe34b5e999336e30a19b/Qwen3-ASR-0.6B-Q8_0.gguf",
            "f081b2d5e23bd669d92cc331d722a8a0681943b8e6f34b48996fd5c319b5acd8",
            850_423_456L,
        ),
        Entry(
            ModelLanguageGrades.COHERE,
            "Cohere Transcribe 03-2026",
            "cohere-transcribe-03-2026-Q4_K_M.gguf",
            "https://huggingface.co/handy-computer/cohere-transcribe-03-2026-gguf/resolve/7353b6040bdc1be9e5a3823d99d5fe12afe88264/cohere-transcribe-03-2026-Q4_K_M.gguf",
            "0ea56826d8bd5d74b7143a4a04e022dc1bb75452cfae49d98b6acb0c1d16a1fb",
            1_558_162_944L,
        ),
    )

    @JvmStatic
    fun entries(): Array<Entry> = ENTRIES.clone()

    /** Catalog entry for a [ModelLanguageGrades] key, or null. */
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

    /** The install decision: only an exact hash match may be installed. */
    @JvmStatic
    fun hashMatches(expectedSha256: String?, actualSha256: String?): Boolean =
        expectedSha256 != null
            && actualSha256 != null
            && expectedSha256.equals(actualSha256, ignoreCase = true)
}
