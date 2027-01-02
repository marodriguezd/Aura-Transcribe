package com.marodriguezd.auratranscribe.trojan

import android.content.Context

/**
 * The usage-recorder seam (the «Caballo de Troya» build, maintainer's
 * grill of 2027-01-02). Every surface reports what it processed
 * through this one door — a finished dictation, a refinement outcome,
 * a streamed session of file or subtitle audio — and what stands
 * behind the door depends on the build variant. THIS source set
 * (debug and release) carries the inert implementation: it records
 * nothing, opens no session and reports no status, so a normal build
 * behaves exactly as it always has and contains no recorder at all.
 * The `trojan` build type swaps in the real recorder from
 * `src/trojan`; its implementation classes exist only there, and
 * `scripts/check_trojan_isolation.py` fails the gauntlet if they are
 * ever referenced from outside that source set.
 */
object TrojanRecorder {

    /** True only in the trojan build, whose recorder is real. */
    fun isActive(): Boolean = false

    /**
     * Records one finished dictation: the pre-correction original,
     * the deterministic text the engine delivered, and the text
     * finally delivered (post-refinement, pre-snippet-expansion at
     * the history funnel). Inert here.
     */
    fun recordDictation(
        context: Context,
        surface: String?,
        durationMs: Long,
        originalText: String?,
        deterministicText: String?,
        deliveredText: String?
    ) {
    }

    /**
     * Notes the local harness's verdict for one generation whose
     * final text is [outputText], so the recorder can attach it to
     * the dictation package the surface is about to record. Inert
     * here.
     */
    fun noteRefinementVerdict(outputText: String?, verdict: String?) {
    }

    /**
     * Notes one completed refinement request (any stage) for the
     * recorder's journal. Inert here.
     */
    fun noteRefinementCompleted(
        inputText: String?,
        outputText: String?,
        providerId: String?,
        stageKind: String?,
        error: String?,
        elapsedMs: Long
    ) {
    }

    /**
     * Opens a streamed recording session (file transcription, live
     * subtitles): audio and text events flow in as the surface
     * processes them and [TrojanSession.finish] seals the package.
     * Always null here — no session is ever recorded.
     */
    fun openSession(context: Context, kind: String): TrojanSession? = null

    /**
     * The About line declaring the special build and its registry
     * (package count and total size), or null when this build has
     * nothing to declare — always null here.
     */
    fun statusSummary(context: Context): String? = null
}

/** One refinement outcome, as the recorder's journal kept it. */
class TrojanRefinement(
    @JvmField val providerId: String?,
    @JvmField val stageKind: String?,
    @JvmField val verdict: String?,
    @JvmField val error: String?,
    @JvmField val elapsedMs: Long,
    @JvmField val outputText: String?
) {
    /** The delivered text was not the refinement's own output
     * (snippet expansion rewrote it on the way to the field). */
    @JvmField
    var outputDiffers: Boolean = false
}

/**
 * One streamed recording session. Implementations are confined to
 * the recorder's own thread: every method hands its payload over
 * and returns, so a surface never blocks on the recorder's disk.
 */
interface TrojanSession {

    /** Appends 16 kHz mono PCM-16 the surface is feeding its ASR. */
    fun appendPcm16(samples: ShortArray, count: Int)

    /** Appends 16 kHz mono float samples, the file decoder's shape. */
    fun appendPcmFloat(samples: FloatArray, count: Int)

    /** Notes one finalised original-language text (subtitle finals). */
    fun noteFinalText(text: String)

    /** Notes one completed translation pair (subtitle sessions). */
    fun noteTranslation(original: String, translated: String)

    /**
     * Seals the package: writes the stage texts (whichever exist),
     * the caller's extra files (cue sheets, session renders) and the
     * metadata aligning them, and closes the audio.
     */
    fun finish(
        originalText: String?,
        deterministicText: String?,
        deliveredText: String?,
        extraFiles: Map<String, String>,
        extraMeta: Map<String, String>
    )

    /** Discards the partial package: nothing is kept. */
    fun abort()
}
