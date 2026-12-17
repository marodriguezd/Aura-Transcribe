package com.marodriguezd.auratranscribe

import java.util.function.UnaryOperator

/**
 * The dictation pipeline's final text stage: the dictionary, applied
 * last. The pipeline's shape is ASR &rarr; deterministic cleanup &rarr;
 * optional refinement &rarr; <b>dictionary</b> &rarr; snippet expansion
 * &rarr; delivery, and this stage is the dictionary step — one shared
 * implementation that every dictation surface's delivery funnel runs on
 * the finished text, immediately before snippet expansion, whether or
 * not a refinement stage ran before it.
 *
 * <p>Why last: the correction learner observes the <em>delivered</em>
 * text and builds its {@code wrong => right} pairs from the edits the
 * user makes there, so learning and application meet on the same final
 * forms (capitalisation and punctuation as delivered). A refinement
 * model does not know the dictionary and can hand back a word the user
 * always corrects; running the dictionary after it makes the user's
 * corrections sovereign over the final text. The matching itself is the
 * engine's phonetic corrector (phonetic key + Levenshtein, multi-word
 * terms and phrase pairs included), reached through
 * {@link AsrEngineBridge#correctFinalText}; with an empty dictionary —
 * the stage's only gate, as it has always been — it is a no-op.
 *
 * <p>Non-dictation pipelines (live subtitles, file transcription) do
 * not pass through here: the engine still applies the corrector inside
 * those pipelines, where it is already their last text transform.
 */
object FinalDictionaryStage {

    @Volatile
    private var sCorrector: UnaryOperator<String> =
        UnaryOperator { text -> AsrEngineBridge.correctFinalText(text) ?: text }

    /** Returns {@code text} with the dictionary applied. */
    @Suppress("UNCHECKED_CAST")
    @JvmStatic
    fun apply(text: String?): String? {
        if (text == null || text.trim().isEmpty()) return text
        // Viewed as UnaryOperator<String?> so a corrector returning null
        // flows to the null check below instead of tripping the
        // intrinsic null check the String-typed signature would insert.
        val corrected = (sCorrector as UnaryOperator<String?>).apply(text)
        return corrected ?: text
    }

    @JvmStatic
    fun setCorrectorForTest(corrector: UnaryOperator<String>) {
        sCorrector = corrector
    }

    @JvmStatic
    fun resetCorrectorForTest() {
        sCorrector = UnaryOperator { text -> AsrEngineBridge.correctFinalText(text) ?: text }
    }
}
