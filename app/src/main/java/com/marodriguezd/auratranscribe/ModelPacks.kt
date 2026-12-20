package com.marodriguezd.auratranscribe

/**
 * The real model packs: a closed, tested pair of one speech model from
 * [ModelDownloadCatalog] and one companion LLM from
 * [LlmDownloadCatalog] (Miguel's original packs idea, approved
 * 2026-12-10). A pack is not a bigger download link: installing it
 * leaves the speech model active and the companion selected as the
 * local post-processing model, and its card only offers the pair in a
 * form whose combined footprint fits the phone's RAM tier (see the
 * fit rule below); a pair that fits in no form is marked as needing a
 * higher tier instead of being offered.
 *
 * The table is the one Miguel closed with the M10 catalogue audit
 * (2026-12-20), one speech model per pack:
 *
 * - **Super Lite** — Canary 180M Flash, no companion: the under-0.2B
 *   pack for the tightest phones. Its card states the Canary's
 *   coverage limit (no Italian or Chinese in the measured table).
 * - **Basic** — Cohere Transcribe 2 Nano, no companion: the Nano
 *   alone, the entry pack (BASELINE tier).
 * - **Standard** (the recommended pack) — Cohere Transcribe 2 Nano
 *   + Qwen3 0.6B: the daily pair, precise finished-phrase dictation
 *   with fast local cleanup.
 * - **IME / Subtitles** — Nemotron 3.5 Streaming + Qwen3 0.6B: the
 *   streaming speech model for the keyboard and live subtitling,
 *   with the same companion for the keyboard's refinement (live
 *   subtitling itself runs ASR + ML Kit translation, no LLM — §11.2
 *   of AGENTS.md, a pipeline rule, not a pack property).
 * - **Maximum** — Whisper Large v3 Turbo + Qwen3 0.6B: the most
 *   precise speech model under the 0.9B line in the M10 table
 *   (it beat the Canary 1B Flash on every shared language), HIGH
 *   tier.
 *
 * A pack with no companion is complete with its speech model alone:
 * activation then only writes the active speech model and never
 * touches the post-processing provider. The dual-ASR machinery
 * ([PackDef.extraAsrKey], [resolveVariant]) stays for API
 * compatibility but no current pack uses it — each surface has its
 * own pack now.
 *
 * In pipeline terms a pack is not a separate world from the loose
 * models: it is a preset *configuration* of the pipeline's two
 * stages — its speech model serves the ASR stage and its
 * companion serves the refinement stage through
 * [LocalLlmRefinementStage]. Installing a pack configures both
 * stages at once (the speech model becomes the active model, the
 * companion the active local LLM and the provider `local_llm`);
 * picking a loose speech model, a loose LLM and the local provider by
 * hand assembles exactly the same pairing manually.
 *
 * Fit is judged with the same [DeviceMemoryPolicy] scale
 * the loose local LLM already uses, applied to the pair's combined
 * footprint: both models live in the one process, so the two file
 * sizes are added and the sum is evaluated against the tier caps
 * instead of inventing a second scale. That sum is the whole
 * promise: the caps are file-size caps, so runtime weight beyond the
 * files (KV cache, activations) is not measured separately — the
 * headroom inside the caps is what covers it. The loose-LLM path
 * keeps using `evaluateModelFit` on its single model, and its
 * meaning does not change. Pure policy, unit-tested
 * (`ModelPacksTest`); the UI feeds it the two model directories
 * as file-name → size maps.
 */
object ModelPacks {

    enum class PackId { SUPER_LITE, BASIC, STANDARD, IME_SUBTITLES, MAXIMUM }

    /** Whether one pack piece is on the phone in its verified form. */
    enum class PieceState { INSTALLED, MISSING, PRESENT_UNVERIFIED }

    /** Whether a pack can be installed on a RAM tier, and in what form. */
    enum class Availability { AVAILABLE, AVAILABLE_DEGRADED, REQUIRES_HIGHER_TIER }

    /** A pack's fixed composition (before tier resolution). */
    class PackDef(
        @JvmField val id: PackId,
        /** [ModelLanguageGrades] key of the speech model. */
        @JvmField val asrKey: String,
        /**
         * Second speech-model key for a dual-ASR pack, or null: the
         * Standard pack also carries the bubble's pick, so both
         * surfaces' models are on the phone after one install.
         */
        @JvmField val extraAsrKey: String?,
        /**
         * [LlmDownloadCatalog] key of the full companion, or null
         * for a speech-only pack (Super Lite, Basic).
         */
        @JvmField val llmKey: String?,
        /** Companion offered when the full one does not fit, or null. */
        @JvmField val degradedLlmKey: String?,
        /** Lowest tier the full pair is meant for. */
        @JvmField val minTier: DeviceMemoryPolicy.RamTier,
    ) {
        /** Speech-model keys of this pack, primary first. */
        fun asrKeys(): Array<String> =
            if (extraAsrKey == null) {
                arrayOf(asrKey)
            } else {
                arrayOf(asrKey, extraAsrKey)
            }
    }

    /** A pack resolved for one device's RAM tier. */
    class ResolvedPack(
        @JvmField val def: PackDef,
        /** Effective companion key (the degraded one when degraded); null for a speech-only pack. */
        @JvmField val llmKey: String?,
        @JvmField val availability: Availability,
        /** Fit of the effective pair (both files together) on the tier. */
        @JvmField val pairFit: DeviceMemoryPolicy.ModelFit,
        asrKeys: Array<String>,
    ) {
        /**
         * Effective speech-model keys of this resolution: the def's
         * full set, or the single chosen key of a single-engine
         * variant (see [resolveVariant]).
         */
        @JvmField
        val asrKeys: Array<String> = asrKeys.clone()

        constructor(
            def: PackDef,
            llmKey: String?,
            availability: Availability,
            pairFit: DeviceMemoryPolicy.ModelFit,
        ) : this(def, llmKey, availability, pairFit, def.asrKeys())

        fun installable(): Boolean = availability != Availability.REQUIRES_HIGHER_TIER

        /** The speech model activation writes as `active_model`. */
        fun primaryAsrKey(): String = asrKeys[0]

        /** Bytes of the effective pack (every speech piece + companion). */
        fun totalBytes(): Long {
            var total = 0L
            for (key in asrKeys) {
                val asr = ModelDownloadCatalog.forKey(key)
                if (asr != null) total += asr.sizeBytes
            }
            val llm = LlmDownloadCatalog.forKey(llmKey)
            return total + (llm?.sizeBytes ?: 0L)
        }
    }

    /** A resolved pack against what is actually on the phone. */
    class PackState(
        @JvmField val resolved: ResolvedPack,
        @JvmField val asrState: PieceState,
        /** State of the second speech piece; INSTALLED when the pack has none. */
        @JvmField val extraAsrState: PieceState,
        @JvmField val llmState: PieceState,
        /**
         * Bytes still to download to complete the pack (unverified
         * pieces count as missing). For a pack with an engine choice,
         * completing takes one speech model, so this is the cheapest
         * completion, not the sum of every piece.
         */
        @JvmField val missingBytes: Long,
    ) {
        /**
         * True when the pack's speech side is satisfied: its speech
         * model is installed — or, for a pack with an engine choice
         * resolved in full (the dual Standard), at least one of its
         * speech models is. A single-engine Standard is a complete
         * pack, never an incomplete dual.
         */
        fun speechSatisfied(): Boolean {
            if (resolved.asrKeys.size == 1) {
                return asrState == PieceState.INSTALLED
            }
            if (resolved.def.extraAsrKey == null) {
                return asrState == PieceState.INSTALLED
                    && extraAsrState == PieceState.INSTALLED
            }
            return asrState == PieceState.INSTALLED
                || extraAsrState == PieceState.INSTALLED
        }

        fun allInstalled(): Boolean =
            speechSatisfied() && llmState == PieceState.INSTALLED

        /** True when any piece is present under its name but unverified. */
        fun anyUnverified(): Boolean =
            asrState == PieceState.PRESENT_UNVERIFIED
                || extraAsrState == PieceState.PRESENT_UNVERIFIED
                || llmState == PieceState.PRESENT_UNVERIFIED

        /** True when every speech piece of this resolution is installed. */
        fun allAsrInstalled(): Boolean =
            asrState == PieceState.INSTALLED
                && extraAsrState == PieceState.INSTALLED

        /**
         * Key of an installed speech piece of this resolution, the
         * primary first — the model pack activation should write as
         * active — or null when no speech piece is installed.
         */
        fun installedAsrKey(): String? {
            if (asrState == PieceState.INSTALLED) return resolved.asrKeys[0]
            if (resolved.asrKeys.size > 1
                && extraAsrState == PieceState.INSTALLED
            ) {
                return resolved.asrKeys[1]
            }
            return null
        }
    }

    private val DEFS = arrayOf(
        PackDef(
            PackId.SUPER_LITE,
            ModelLanguageGrades.CANARY_180M,
            null,
            null,
            null,
            DeviceMemoryPolicy.RamTier.BASELINE_4GB,
        ),
        PackDef(
            PackId.BASIC,
            ModelLanguageGrades.COHERE,
            null,
            null,
            null,
            DeviceMemoryPolicy.RamTier.BASELINE_4GB,
        ),
        PackDef(
            PackId.STANDARD,
            ModelLanguageGrades.COHERE,
            null,
            LlmDownloadCatalog.QWEN3_06B,
            null,
            DeviceMemoryPolicy.RamTier.MID_6GB,
        ),
        PackDef(
            PackId.IME_SUBTITLES,
            ModelLanguageGrades.NEMOTRON,
            null,
            LlmDownloadCatalog.QWEN3_06B,
            null,
            DeviceMemoryPolicy.RamTier.MID_6GB,
        ),
        PackDef(
            PackId.MAXIMUM,
            ModelLanguageGrades.WHISPER_TURBO,
            null,
            LlmDownloadCatalog.QWEN3_06B,
            null,
            DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS,
        ),
    )

    @JvmStatic
    fun defs(): Array<PackDef> = DEFS.clone()

    @JvmStatic
    fun def(id: PackId?): PackDef? {
        if (id == null) return null
        for (def in DEFS) {
            if (def.id == id) return def
        }
        return null
    }

    /**
     * Fit of a pair on a tier: the [DeviceMemoryPolicy] scale
     * applied to the combined footprint of both files. A speech model
     * that alone exceeds the tier's tight cap makes every pair
     * TOO_LARGE, whatever the companion — the sum can only be larger.
     */
    @JvmStatic
    fun pairFit(
        tier: DeviceMemoryPolicy.RamTier?,
        asrSizeBytes: Long,
        companionSizeBytes: Long,
    ): DeviceMemoryPolicy.ModelFit =
        DeviceMemoryPolicy.evaluateModelFit(tier, asrSizeBytes + companionSizeBytes)

    /** Resolves a pack for a device tier, degrading honestly. */
    @JvmStatic
    fun resolve(id: PackId?, tier: DeviceMemoryPolicy.RamTier?): ResolvedPack {
        val packDef = def(id)
        if (packDef == null) {
            // The Java original returned null here; its only null path
            // is a null or unknown id, which no caller can produce
            // (ids come from defs() or from a resolved pack), and the
            // Kotlin callers are written against a non-null result.
            throw IllegalArgumentException("No pack with id $id")
        }
        return resolve(packDef, tier, packDef.asrKeys())
    }

    /**
     * Resolves the single-engine variant of a pack with an engine
     * choice (today only Standard): the same pack with just
     * `onlyAsrKey` as its speech model — the chosen model is
     * the one activation makes active — judged for fit on that
     * smaller footprint, so a variant that fits a lower tier than the
     * full pack is honestly available there. A key the pack does not
     * carry, or a pack with a single speech model, resolves exactly
     * like [resolve].
     */
    @JvmStatic
    fun resolveVariant(
        id: PackId?,
        tier: DeviceMemoryPolicy.RamTier?,
        onlyAsrKey: String?,
    ): ResolvedPack? {
        val def = def(id) ?: return null
        if (onlyAsrKey == null || def.extraAsrKey == null) return resolve(id, tier)
        for (key in def.asrKeys()) {
            if (key == onlyAsrKey) {
                return resolve(def, tier, arrayOf(onlyAsrKey))
            }
        }
        return resolve(id, tier)
    }

    private fun resolve(
        def: PackDef,
        tier: DeviceMemoryPolicy.RamTier?,
        asrKeys: Array<String>,
    ): ResolvedPack {
        val safeTier = tier ?: DeviceMemoryPolicy.RamTier.BASELINE_4GB
        var asrBytes = 0L
        for (key in asrKeys) {
            val asr = ModelDownloadCatalog.forKey(key)
            if (asr != null) asrBytes += asr.sizeBytes
        }
        val full = LlmDownloadCatalog.forKey(def.llmKey)
        val fit = pairFit(safeTier, asrBytes, full?.sizeBytes ?: 0L)
        if (def.llmKey == null) {
            // Speech-only pack: no companion to degrade to — the
            // speech model alone either fits the tier or it does not.
            return if (fit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
                ResolvedPack(def, null, Availability.AVAILABLE, fit, asrKeys)
            } else {
                ResolvedPack(
                    def, null, Availability.REQUIRES_HIGHER_TIER, fit, asrKeys,
                )
            }
        }
        if (fit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return ResolvedPack(def, def.llmKey, Availability.AVAILABLE, fit, asrKeys)
        }
        val degradedKey = def.degradedLlmKey
        if (degradedKey != null) {
            val degraded = LlmDownloadCatalog.forKey(degradedKey)
            val degradedFit = pairFit(
                safeTier, asrBytes, degraded?.sizeBytes ?: 0L,
            )
            if (degradedFit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
                return ResolvedPack(
                    def, degradedKey,
                    Availability.AVAILABLE_DEGRADED, degradedFit, asrKeys,
                )
            }
        }
        return ResolvedPack(
            def, def.llmKey,
            Availability.REQUIRES_HIGHER_TIER, fit, asrKeys,
        )
    }

    /**
     * The pack whose pieces are the ones currently active, or
     * null when the running configuration is a manual assembly
     * instead: the active speech model must be the pack's speech
     * model, and the companion side must match exactly — the
     * companion the pack resolves to on this tier (the degraded
     * companion counts, since it is the pack's honest form there)
     * for a pack that has one, or no local companion at all for a
     * speech-only pack (the Nano with a companion selected is
     * Standard or a manual pairing, never Basic). Names are file
     * names, as both stores record them.
     */
    @JvmStatic
    fun activePack(
        activeAsrFileName: String?,
        activeLlmFileName: String?,
        tier: DeviceMemoryPolicy.RamTier?,
    ): PackId? {
        if (activeAsrFileName.isNullOrEmpty()) return null
        for (def in DEFS) {
            val resolved = resolve(def.id, tier)
            if (resolved.llmKey == null) {
                // Speech-only pack: active only with no local
                // companion selected — a speech model plus a
                // companion is a different configuration (another
                // pack, or a manual pairing).
                if (!activeLlmFileName.isNullOrEmpty()) continue
            } else {
                val llm = LlmDownloadCatalog.forKey(resolved.llmKey)
                if (llm == null || llm.fileName != activeLlmFileName) continue
            }
            for (key in def.asrKeys()) {
                val asr = ModelDownloadCatalog.forKey(key)
                if (asr != null && asr.fileName == activeAsrFileName) {
                    return def.id
                }
            }
        }
        return null
    }

    /**
     * The pack a phone should be steered to: Basic on BASELINE (the
     * Nano alone fits and is the strongest light option; Super Lite
     * is the budget extreme below it), Standard on MID and HIGH
     * (Maximum stays the max option, not the default).
     */
    @JvmStatic
    fun recommendedPackForTier(tier: DeviceMemoryPolicy.RamTier?): PackId =
        if (tier == DeviceMemoryPolicy.RamTier.BASELINE_4GB) {
            PackId.BASIC
        } else {
            PackId.STANDARD
        }

    /**
     * State of one catalog piece against a directory listing: the
     * catalog file present with the catalog's exact size is INSTALLED;
     * present under the same name with any other size is
     * PRESENT_UNVERIFIED (identity is not guessed from a name alone —
     * the same conservative rule [ModelSurfaceRecommendation]
     * applies to surfaces); absent is MISSING. The four-argument
     * overload below is stricter still: it also demands the
     * verified-install mark before calling a piece INSTALLED.
     */
    @JvmStatic
    fun pieceState(
        fileName: String?,
        catalogSizeBytes: Long,
        installedFiles: Map<String, Long>?,
    ): PieceState {
        if (fileName == null || installedFiles == null) return PieceState.MISSING
        val size = installedFiles[fileName] ?: return PieceState.MISSING
        return if (size == catalogSizeBytes) {
            PieceState.INSTALLED
        } else {
            PieceState.PRESENT_UNVERIFIED
        }
    }

    /**
     * Like [pieceState] (the three-argument form), but a size match
     * only counts as INSTALLED when the file also carries a valid
     * verified-install mark (see [VerifiedInstalls]): name and
     * exact size prove presence, not identity. A `null` set
     * keeps the size-only reading (callers that cannot know about
     * marks); the pack UI passes the real sets.
     */
    @JvmStatic
    fun pieceState(
        fileName: String?,
        catalogSizeBytes: Long,
        installedFiles: Map<String, Long>?,
        verifiedFileNames: Set<String>?,
    ): PieceState {
        val bySize = pieceState(fileName, catalogSizeBytes, installedFiles)
        if (bySize != PieceState.INSTALLED || verifiedFileNames == null) {
            return bySize
        }
        return if (fileName != null && verifiedFileNames.contains(fileName)) {
            PieceState.INSTALLED
        } else {
            PieceState.PRESENT_UNVERIFIED
        }
    }

    /** Evaluates a resolved pack against the two model directories. */
    @JvmStatic
    fun evaluate(
        resolved: ResolvedPack?,
        asrFiles: Map<String, Long>?,
        llmFiles: Map<String, Long>?,
    ): PackState = evaluate(resolved, asrFiles, llmFiles, null, null)

    /**
     * Evaluates a resolved pack, requiring a valid verified-install
     * mark (the file names in `asrVerified`/`llmVerified`)
     * before a size-matching piece counts as INSTALLED.
     */
    @JvmStatic
    fun evaluate(
        resolved: ResolvedPack?,
        asrFiles: Map<String, Long>?,
        llmFiles: Map<String, Long>?,
        asrVerified: Set<String>?,
        llmVerified: Set<String>?,
    ): PackState {
        // The Java original returned null for a null pack; no caller
        // passes one, and the Kotlin callers are written against a
        // non-null result.
        if (resolved == null) {
            throw IllegalArgumentException("Cannot evaluate a null resolved pack")
        }
        val asr = ModelDownloadCatalog.forKey(resolved.asrKeys[0])
        val extraAsr = if (resolved.asrKeys.size < 2) {
            null
        } else {
            ModelDownloadCatalog.forKey(resolved.asrKeys[1])
        }
        val llm = LlmDownloadCatalog.forKey(resolved.llmKey)
        val asrState = if (asr == null) {
            PieceState.MISSING
        } else {
            pieceState(asr.fileName, asr.sizeBytes, asrFiles, asrVerified)
        }
        val extraAsrState = when {
            resolved.asrKeys.size < 2 -> PieceState.INSTALLED
            extraAsr == null -> PieceState.MISSING
            else -> pieceState(extraAsr.fileName, extraAsr.sizeBytes, asrFiles, asrVerified)
        }
        // A speech-only pack has no companion piece: its state is
        // INSTALLED by vacuity, the same convention extraAsrState
        // uses for a pack with no second speech model.
        val llmState = if (resolved.llmKey == null) {
            PieceState.INSTALLED
        } else if (llm == null) {
            PieceState.MISSING
        } else {
            pieceState(llm.fileName, llm.sizeBytes, llmFiles, llmVerified)
        }
        // Missing bytes are what completing the pack still costs.
        // For a pack with an engine choice resolved in full, one
        // working speech model completes the speech side, so the
        // missing speech bytes are the cheapest speech piece still
        // due — never the sum of both engines.
        val state = PackState(resolved, asrState, extraAsrState, llmState, 0L)
        var missing = 0L
        if (!state.speechSatisfied()) {
            if (resolved.asrKeys.size > 1 && resolved.def.extraAsrKey == null) {
                // No engine choice: every speech piece is due.
                if (asrState != PieceState.INSTALLED && asr != null) {
                    missing += asr.sizeBytes
                }
                if (extraAsrState != PieceState.INSTALLED && extraAsr != null) {
                    missing += extraAsr.sizeBytes
                }
            } else {
                var cheapest = Long.MAX_VALUE
                if (asrState != PieceState.INSTALLED && asr != null) {
                    cheapest = Math.min(cheapest, asr.sizeBytes)
                }
                if (resolved.asrKeys.size > 1
                    && extraAsrState != PieceState.INSTALLED && extraAsr != null
                ) {
                    cheapest = Math.min(cheapest, extraAsr.sizeBytes)
                }
                if (cheapest != Long.MAX_VALUE) missing += cheapest
            }
        }
        if (llmState != PieceState.INSTALLED && llm != null) missing += llm.sizeBytes
        return PackState(resolved, asrState, extraAsrState, llmState, missing)
    }
}
