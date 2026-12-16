package com.marodriguezd.auratranscribe;

import java.util.Map;
import java.util.Set;

/**
 * The real model packs: a closed, tested pair of one speech model from
 * {@link ModelDownloadCatalog} and one companion LLM from
 * {@link LlmDownloadCatalog} (Miguel's original packs idea, approved
 * 2026-12-10). A pack is not a bigger download link: installing it
 * leaves the speech model active and the companion selected as the
 * local post-processing model, and its card only offers the pair in a
 * form whose combined footprint fits the phone's RAM tier (see the
 * fit rule below); a pair that fits in no form is marked as needing a
 * higher tier instead of being offered.
 *
 * <ul>
 *   <li><b>Light</b> — Canary 180M Flash + Qwen3 0.6B: everything local
 *       on any phone (BASELINE tier).</li>
 *   <li><b>Standard</b> (the recommended pack) — Nemotron 3.5 Streaming
 *       + Parakeet TDT v3 + Qwen3 0.6B: the one dual-ASR pack (Miguel's
 *       decision, 2026-12-14). Each dictation surface gets its ideal
 *       0.6B speech model — Nemotron streams for the keyboard / live
 *       dictation, Parakeet transcribes finished phrases for the
 *       bubble (the picks {@link ModelSurfaceRecommendation} already
 *       states) — with the same 0.6B companion as Light for fast local
 *       cleanup (the 1.7B companion refined too slowly on a phone CPU:
 *       16–26 s per dictation measured on the maintainer's device).
 *       The engine holds one active speech model at a time, so
 *       activation makes Nemotron the active model (the streaming
 *       default) and Parakeet stays installed and verified, one tap
 *       away in the model list with its bubble badge; the fit is shown
 *       before installing, never after a silent failure. Since
 *       2026-12-16 the installer may also choose a single speech
 *       model (Nemotron only or Parakeet only, see
 *       {@link #resolveVariant}): the second model is an option, not
 *       an obligation — a Standard install with one working speech
 *       model plus the companion is a complete pack, and the other
 *       model can be added later without re-downloading anything
 *       else.</li>
 *   <li><b>Quality</b> — Parakeet TDT 0.6B v3 + SmolLM3 3B: the most
 *       capable pair, HIGH tier only. The companion covers EN/FR/ES/IT/
 *       PT/ZH/AR/RU but <b>not German</b>; its card carries that note.</li>
 * </ul>
 *
 * <p>In pipeline terms a pack is not a separate world from the loose
 * models: it is a preset <em>configuration</em> of the pipeline's two
 * stages &mdash; its speech model serves the ASR stage and its
 * companion serves the refinement stage through
 * {@link LocalLlmRefinementStage}. Installing a pack configures both
 * stages at once (the speech model becomes the active model, the
 * companion the active local LLM and the provider {@code local_llm});
 * picking a loose speech model, a loose LLM and the local provider by
 * hand assembles exactly the same pairing manually.
 *
 * <p>Fit is judged with the same {@link DeviceMemoryPolicy} scale
 * the loose local LLM already uses, applied to the pair's combined
 * footprint: both models live in the one process, so the two file
 * sizes are added and the sum is evaluated against the tier caps
 * instead of inventing a second scale. That sum is the whole
 * promise: the caps are file-size caps, so runtime weight beyond the
 * files (KV cache, activations) is not measured separately — the
 * headroom inside the caps is what covers it. The loose-LLM path
 * keeps using {@code evaluateModelFit} on its single model, and its
 * meaning does not change. Pure policy, unit-tested
 * ({@code ModelPacksTest}); the UI feeds it the two model directories
 * as file-name → size maps.
 */
public final class ModelPacks {

    public enum PackId { LIGHT, STANDARD, QUALITY }

    /** Whether one pack piece is on the phone in its verified form. */
    public enum PieceState { INSTALLED, MISSING, PRESENT_UNVERIFIED }

    /** Whether a pack can be installed on a RAM tier, and in what form. */
    public enum Availability { AVAILABLE, AVAILABLE_DEGRADED, REQUIRES_HIGHER_TIER }

    /** A pack's fixed composition (before tier resolution). */
    public static final class PackDef {
        public final PackId id;
        /** {@link ModelLanguageGrades} key of the speech model. */
        public final String asrKey;
        /**
         * Second speech-model key for a dual-ASR pack, or null: the
         * Standard pack also carries the bubble's pick, so both
         * surfaces' models are on the phone after one install.
         */
        public final String extraAsrKey;
        /** {@link LlmDownloadCatalog} key of the full companion. */
        public final String llmKey;
        /** Companion offered when the full one does not fit, or null. */
        public final String degradedLlmKey;
        /** Lowest tier the full pair is meant for. */
        public final DeviceMemoryPolicy.RamTier minTier;

        PackDef(PackId id, String asrKey, String extraAsrKey, String llmKey,
                String degradedLlmKey, DeviceMemoryPolicy.RamTier minTier) {
            this.id = id;
            this.asrKey = asrKey;
            this.extraAsrKey = extraAsrKey;
            this.llmKey = llmKey;
            this.degradedLlmKey = degradedLlmKey;
            this.minTier = minTier;
        }

        /** Speech-model keys of this pack, primary first. */
        public String[] asrKeys() {
            return extraAsrKey == null
                    ? new String[]{asrKey}
                    : new String[]{asrKey, extraAsrKey};
        }
    }

    /** A pack resolved for one device's RAM tier. */
    public static final class ResolvedPack {
        public final PackDef def;
        /** Effective companion key (the degraded one when degraded). */
        public final String llmKey;
        public final Availability availability;
        /** Fit of the effective pair (both files together) on the tier. */
        public final DeviceMemoryPolicy.ModelFit pairFit;
        /**
         * Effective speech-model keys of this resolution: the def's
         * full set, or the single chosen key of a single-engine
         * variant (see {@link #resolveVariant}).
         */
        public final String[] asrKeys;

        ResolvedPack(PackDef def, String llmKey, Availability availability,
                     DeviceMemoryPolicy.ModelFit pairFit) {
            this(def, llmKey, availability, pairFit, def.asrKeys());
        }

        ResolvedPack(PackDef def, String llmKey, Availability availability,
                     DeviceMemoryPolicy.ModelFit pairFit, String[] asrKeys) {
            this.def = def;
            this.llmKey = llmKey;
            this.availability = availability;
            this.pairFit = pairFit;
            this.asrKeys = asrKeys.clone();
        }

        public boolean installable() {
            return availability != Availability.REQUIRES_HIGHER_TIER;
        }

        /** The speech model activation writes as {@code active_model}. */
        public String primaryAsrKey() {
            return asrKeys[0];
        }

        /** Bytes of the effective pack (every speech piece + companion). */
        public long totalBytes() {
            long total = 0L;
            for (String key : asrKeys) {
                ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(key);
                if (asr != null) total += asr.sizeBytes;
            }
            LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(llmKey);
            return total + (llm != null ? llm.sizeBytes : 0L);
        }
    }

    /** A resolved pack against what is actually on the phone. */
    public static final class PackState {
        public final ResolvedPack resolved;
        public final PieceState asrState;
        /** State of the second speech piece; INSTALLED when the pack has none. */
        public final PieceState extraAsrState;
        public final PieceState llmState;
        /**
         * Bytes still to download to complete the pack (unverified
         * pieces count as missing). For a pack with an engine choice,
         * completing takes one speech model, so this is the cheapest
         * completion, not the sum of every piece.
         */
        public final long missingBytes;

        PackState(ResolvedPack resolved, PieceState asrState, PieceState extraAsrState,
                  PieceState llmState, long missingBytes) {
            this.resolved = resolved;
            this.asrState = asrState;
            this.extraAsrState = extraAsrState;
            this.llmState = llmState;
            this.missingBytes = missingBytes;
        }

        /**
         * True when the pack's speech side is satisfied: its speech
         * model is installed — or, for a pack with an engine choice
         * resolved in full (the dual Standard), at least one of its
         * speech models is. A single-engine Standard is a complete
         * pack, never an incomplete dual.
         */
        public boolean speechSatisfied() {
            if (resolved.asrKeys.length == 1) {
                return asrState == PieceState.INSTALLED;
            }
            if (resolved.def.extraAsrKey == null) {
                return asrState == PieceState.INSTALLED
                        && extraAsrState == PieceState.INSTALLED;
            }
            return asrState == PieceState.INSTALLED
                    || extraAsrState == PieceState.INSTALLED;
        }

        public boolean allInstalled() {
            return speechSatisfied() && llmState == PieceState.INSTALLED;
        }

        /** True when any piece is present under its name but unverified. */
        public boolean anyUnverified() {
            return asrState == PieceState.PRESENT_UNVERIFIED
                    || extraAsrState == PieceState.PRESENT_UNVERIFIED
                    || llmState == PieceState.PRESENT_UNVERIFIED;
        }

        /** True when every speech piece of this resolution is installed. */
        public boolean allAsrInstalled() {
            return asrState == PieceState.INSTALLED
                    && extraAsrState == PieceState.INSTALLED;
        }

        /**
         * Key of an installed speech piece of this resolution, the
         * primary first — the model pack activation should write as
         * active — or null when no speech piece is installed.
         */
        public String installedAsrKey() {
            if (asrState == PieceState.INSTALLED) return resolved.asrKeys[0];
            if (resolved.asrKeys.length > 1
                    && extraAsrState == PieceState.INSTALLED) {
                return resolved.asrKeys[1];
            }
            return null;
        }
    }

    private static final PackDef[] DEFS = {
            new PackDef(PackId.LIGHT,
                    ModelLanguageGrades.CANARY_180M,
                    null,
                    LlmDownloadCatalog.QWEN3_06B,
                    null,
                    DeviceMemoryPolicy.RamTier.BASELINE_4GB),
            new PackDef(PackId.STANDARD,
                    ModelLanguageGrades.NEMOTRON,
                    ModelLanguageGrades.PARAKEET_V3,
                    LlmDownloadCatalog.QWEN3_06B,
                    null,
                    DeviceMemoryPolicy.RamTier.MID_6GB),
            new PackDef(PackId.QUALITY,
                    ModelLanguageGrades.PARAKEET_V3,
                    null,
                    LlmDownloadCatalog.SMOLLM3_3B,
                    null,
                    DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS),
    };

    private ModelPacks() {}

    public static PackDef[] defs() {
        return DEFS.clone();
    }

    public static PackDef def(PackId id) {
        if (id == null) return null;
        for (PackDef def : DEFS) {
            if (def.id == id) return def;
        }
        return null;
    }

    /**
     * Fit of a pair on a tier: the {@link DeviceMemoryPolicy} scale
     * applied to the combined footprint of both files. A speech model
     * that alone exceeds the tier's tight cap makes every pair
     * TOO_LARGE, whatever the companion — the sum can only be larger.
     */
    public static DeviceMemoryPolicy.ModelFit pairFit(
            DeviceMemoryPolicy.RamTier tier, long asrSizeBytes,
            long companionSizeBytes) {
        return DeviceMemoryPolicy.evaluateModelFit(
                tier, asrSizeBytes + companionSizeBytes);
    }

    /** Resolves a pack for a device tier, degrading honestly. */
    public static ResolvedPack resolve(PackId id, DeviceMemoryPolicy.RamTier tier) {
        PackDef def = def(id);
        if (def == null) return null;
        return resolve(def, tier, def.asrKeys());
    }

    /**
     * Resolves the single-engine variant of a pack with an engine
     * choice (today only Standard): the same pack with just
     * {@code onlyAsrKey} as its speech model — the chosen model is
     * the one activation makes active — judged for fit on that
     * smaller footprint, so a variant that fits a lower tier than the
     * full pack is honestly available there. A key the pack does not
     * carry, or a pack with a single speech model, resolves exactly
     * like {@link #resolve}.
     */
    public static ResolvedPack resolveVariant(PackId id,
                                              DeviceMemoryPolicy.RamTier tier,
                                              String onlyAsrKey) {
        PackDef def = def(id);
        if (def == null) return null;
        if (onlyAsrKey == null || def.extraAsrKey == null) return resolve(id, tier);
        for (String key : def.asrKeys()) {
            if (key.equals(onlyAsrKey)) {
                return resolve(def, tier, new String[]{onlyAsrKey});
            }
        }
        return resolve(id, tier);
    }

    private static ResolvedPack resolve(PackDef def, DeviceMemoryPolicy.RamTier tier,
                                        String[] asrKeys) {
        DeviceMemoryPolicy.RamTier safeTier =
                tier != null ? tier : DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        long asrBytes = 0L;
        for (String key : asrKeys) {
            ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(key);
            if (asr != null) asrBytes += asr.sizeBytes;
        }
        LlmDownloadCatalog.Entry full = LlmDownloadCatalog.forKey(def.llmKey);
        DeviceMemoryPolicy.ModelFit fit =
                pairFit(safeTier, asrBytes, full != null ? full.sizeBytes : 0L);
        if (fit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return new ResolvedPack(def, def.llmKey, Availability.AVAILABLE, fit, asrKeys);
        }
        if (def.degradedLlmKey != null) {
            LlmDownloadCatalog.Entry degraded =
                    LlmDownloadCatalog.forKey(def.degradedLlmKey);
            DeviceMemoryPolicy.ModelFit degradedFit = pairFit(
                    safeTier, asrBytes, degraded != null ? degraded.sizeBytes : 0L);
            if (degradedFit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
                return new ResolvedPack(def, def.degradedLlmKey,
                        Availability.AVAILABLE_DEGRADED, degradedFit, asrKeys);
            }
        }
        return new ResolvedPack(def, def.llmKey,
                Availability.REQUIRES_HIGHER_TIER, fit, asrKeys);
    }

    /**
     * The pack whose pieces are the ones currently active, or
     * null when the running pair is a manual assembly instead: the
     * active speech model must be one of the pack's speech models
     * (for Standard, either engine — a single-engine install is the
     * pack, and Parakeet + the 0.6B companion is Standard, not a
     * manual pairing: Quality pairs Parakeet with the 3B companion)
     * and the active local LLM the companion the pack resolves to on
     * this tier — the degraded companion counts, since it is the
     * pack's honest form there, while the full companion active on a
     * tier where the pack only exists degraded is a manual pairing,
     * not the pack. Names are file names, as both stores record them.
     */
    public static PackId activePack(String activeAsrFileName,
                                    String activeLlmFileName,
                                    DeviceMemoryPolicy.RamTier tier) {
        if (activeAsrFileName == null || activeAsrFileName.isEmpty()
                || activeLlmFileName == null || activeLlmFileName.isEmpty()) {
            return null;
        }
        for (PackDef def : DEFS) {
            ResolvedPack resolved = resolve(def.id, tier);
            if (resolved == null) continue;
            LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(resolved.llmKey);
            if (llm == null || !llm.fileName.equals(activeLlmFileName)) continue;
            for (String key : def.asrKeys()) {
                ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(key);
                if (asr != null && asr.fileName.equals(activeAsrFileName)) {
                    return def.id;
                }
            }
        }
        return null;
    }

    /**
     * The pack a phone should be steered to: Light on BASELINE (the
     * Standard pack only exists there in degraded form), Standard on
     * MID and HIGH (Quality stays the max option, not the default).
     */
    public static PackId recommendedPackForTier(DeviceMemoryPolicy.RamTier tier) {
        return tier == DeviceMemoryPolicy.RamTier.BASELINE_4GB
                ? PackId.LIGHT : PackId.STANDARD;
    }

    /**
     * State of one catalog piece against a directory listing: the
     * catalog file present with the catalog's exact size is INSTALLED;
     * present under the same name with any other size is
     * PRESENT_UNVERIFIED (identity is not guessed from a name alone —
     * the same conservative rule {@link ModelSurfaceRecommendation}
     * applies to surfaces); absent is MISSING. The four-argument
     * overload below is stricter still: it also demands the
     * verified-install mark before calling a piece INSTALLED.
     */
    public static PieceState pieceState(String fileName, long catalogSizeBytes,
                                        Map<String, Long> installedFiles) {
        if (fileName == null || installedFiles == null) return PieceState.MISSING;
        Long size = installedFiles.get(fileName);
        if (size == null) return PieceState.MISSING;
        return size.longValue() == catalogSizeBytes
                ? PieceState.INSTALLED : PieceState.PRESENT_UNVERIFIED;
    }

    /**
     * Like {@link #pieceState(String, long, Map)}, but a size match
     * only counts as INSTALLED when the file also carries a valid
     * verified-install mark (see {@link VerifiedInstalls}): name and
     * exact size prove presence, not identity. A {@code null} set
     * keeps the size-only reading (callers that cannot know about
     * marks); the pack UI passes the real sets.
     */
    public static PieceState pieceState(String fileName, long catalogSizeBytes,
                                        Map<String, Long> installedFiles,
                                        Set<String> verifiedFileNames) {
        PieceState bySize = pieceState(fileName, catalogSizeBytes, installedFiles);
        if (bySize != PieceState.INSTALLED || verifiedFileNames == null) {
            return bySize;
        }
        return verifiedFileNames.contains(fileName)
                ? PieceState.INSTALLED : PieceState.PRESENT_UNVERIFIED;
    }

    /** Evaluates a resolved pack against the two model directories. */
    public static PackState evaluate(ResolvedPack resolved,
                                     Map<String, Long> asrFiles,
                                     Map<String, Long> llmFiles) {
        return evaluate(resolved, asrFiles, llmFiles, null, null);
    }

    /**
     * Evaluates a resolved pack, requiring a valid verified-install
     * mark (the file names in {@code asrVerified}/{@code llmVerified})
     * before a size-matching piece counts as INSTALLED.
     */
    public static PackState evaluate(ResolvedPack resolved,
                                     Map<String, Long> asrFiles,
                                     Map<String, Long> llmFiles,
                                     Set<String> asrVerified,
                                     Set<String> llmVerified) {
        if (resolved == null) return null;
        ModelDownloadCatalog.Entry asr =
                ModelDownloadCatalog.forKey(resolved.asrKeys[0]);
        ModelDownloadCatalog.Entry extraAsr = resolved.asrKeys.length < 2
                ? null : ModelDownloadCatalog.forKey(resolved.asrKeys[1]);
        LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(resolved.llmKey);
        PieceState asrState = asr == null
                ? PieceState.MISSING
                : pieceState(asr.fileName, asr.sizeBytes, asrFiles, asrVerified);
        PieceState extraAsrState = resolved.asrKeys.length < 2
                ? PieceState.INSTALLED
                : extraAsr == null
                        ? PieceState.MISSING
                        : pieceState(extraAsr.fileName, extraAsr.sizeBytes,
                                asrFiles, asrVerified);
        PieceState llmState = llm == null
                ? PieceState.MISSING
                : pieceState(llm.fileName, llm.sizeBytes, llmFiles, llmVerified);
        // Missing bytes are what completing the pack still costs.
        // For a pack with an engine choice resolved in full, one
        // working speech model completes the speech side, so the
        // missing speech bytes are the cheapest speech piece still
        // due — never the sum of both engines.
        PackState state = new PackState(resolved, asrState, extraAsrState, llmState, 0L);
        long missing = 0L;
        if (!state.speechSatisfied()) {
            if (resolved.asrKeys.length > 1 && resolved.def.extraAsrKey == null) {
                // No engine choice: every speech piece is due.
                if (asrState != PieceState.INSTALLED && asr != null) {
                    missing += asr.sizeBytes;
                }
                if (extraAsrState != PieceState.INSTALLED && extraAsr != null) {
                    missing += extraAsr.sizeBytes;
                }
            } else {
                long cheapest = Long.MAX_VALUE;
                if (asrState != PieceState.INSTALLED && asr != null) {
                    cheapest = Math.min(cheapest, asr.sizeBytes);
                }
                if (resolved.asrKeys.length > 1
                        && extraAsrState != PieceState.INSTALLED && extraAsr != null) {
                    cheapest = Math.min(cheapest, extraAsr.sizeBytes);
                }
                if (cheapest != Long.MAX_VALUE) missing += cheapest;
            }
        }
        if (llmState != PieceState.INSTALLED && llm != null) missing += llm.sizeBytes;
        return new PackState(resolved, asrState, extraAsrState, llmState, missing);
    }
}
