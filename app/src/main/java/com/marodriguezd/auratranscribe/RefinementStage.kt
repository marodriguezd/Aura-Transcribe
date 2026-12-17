package com.marodriguezd.auratranscribe

/**
 * The refinement stage of Aura's one fixed dictation pipeline:
 * voice &rarr; ASR &rarr; <b>refinement</b> &rarr; delivery.
 *
 * <p>The pipeline's shape never changes; what changes is which backend
 * serves this stage. A stage is interchangeable: the on-device GGUF LLM,
 * a cloud provider the user configured with their own key, or no
 * refinement at all. Every surface (floating bubble, voice popup,
 * recognition service, keyboard, file transcription) reaches this stage
 * through the same door &mdash; {@link PostProcessor#process} &mdash; and
 * {@link RefinementStages#resolve(String)} is the single place that maps
 * the configured provider to the stage that serves a request, so the
 * combinations (local ASR + local LLM, local ASR + cloud LLM, cloud ASR
 * + either refinement, no refinement) all flow through one code path
 * instead of ad-hoc branches at each call site. The cut is clean: with
 * no refinement configured the stage is {@link NoRefinementStage} and
 * the flow is ASR &rarr; delivery, with no special case anywhere else.
 * A model pack ({@link ModelPacks}) is a preset configuration of the
 * same shape &mdash; one ASR model plus this stage's local companion
 * &mdash; not a separate mechanism.
 *
 * <p>Stages are routing contracts over {@link PostProcessor}'s existing
 * engines, not new engines: the stage decides <em>which</em> backend runs
 * and delegates to that engine's entry point on the processor, so the
 * engines keep their own seams, timeouts and &mdash; above all &mdash;
 * fallbacks. Whatever the stage, a failure delivers the unrefined
 * transcript exactly as the raw-fallback contract has always promised;
 * a forced (diagnostic) run reports the error instead.
 *
 * <p>The ASR stage in front of this one is deliberately not a Java
 * contract yet: live dictation audio is owned by the Rust session and
 * never reaches Java as PCM, so a cloud ASR cannot serve live dictation
 * (see the note on the cloud state in {@code TranscribeFileActivity});
 * the file surface, the one place Java does see the audio, still picks
 * its engine inline because its two engines run on different execution
 * models (synchronous request/response vs the asynchronous JNI
 * callback). Unifying that surface behind an {@code AsrStage} is the
 * documented next step, not part of this contract.
 */
interface RefinementStage {

    /** Which backend serves the stage; the resolver's whole vocabulary. */
    enum class Kind {
        /** No provider serves the stage: the raw transcript is delivered. */
        NONE,

        /** The on-device GGUF LLM ({@code libaura_llm.so}), fully offline. */
        LOCAL_LLM,

        /** An OpenAI-compatible HTTP provider (user's own key, BYOK). */
        CLOUD
    }

    fun kind(): Kind

    /**
     * Runs this stage for one final transcript.
     *
     * @param processor    the processor that owns the engines; the stage
     *                     delegates to its matching stage entry point
     * @param rawText      the final ASR transcript (already corrected and
     *                     deterministically cleaned upstream)
     * @param context      the dictation context the prompt resolves against
     * @param forceRequest {@code true} for a diagnostic run, which must
     *                     report failure through
     *                     {@link PostProcessor.PostProcessCallback#onError}
     *                     instead of silently delivering the raw text
     * @param callback     receives the refined text, or the raw text when
     *                     the stage cannot or must not refine
     */
    fun refine(
        processor: PostProcessor, rawText: String, context: DictationContext,
        forceRequest: Boolean, callback: PostProcessor.PostProcessCallback
    )
}
