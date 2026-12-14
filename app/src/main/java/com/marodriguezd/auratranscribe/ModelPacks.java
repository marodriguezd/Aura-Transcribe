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
 *       + Qwen3 0.6B: live dictation with fast local cleanup. The pack
 *       originally paired the 1.7B, but that companion refined too
 *       slowly on a phone CPU (16–26 s per dictation measured on the
 *       maintainer's device), so the pack now ships the same 0.6B
 *       companion as Light on every tier; on a BASELINE phone the pair
 *       is tight, and the fit is shown before installing, never after
 *       a silent failure.</li>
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
        /** {@link LlmDownloadCatalog} key of the full companion. */
        public final String llmKey;
        /** Companion offered when the full one does not fit, or null. */
        public final String degradedLlmKey;
        /** Lowest tier the full pair is meant for. */
        public final DeviceMemoryPolicy.RamTier minTier;

        PackDef(PackId id, String asrKey, String llmKey, String degradedLlmKey,
                DeviceMemoryPolicy.RamTier minTier) {
            this.id = id;
            this.asrKey = asrKey;
            this.llmKey = llmKey;
            this.degradedLlmKey = degradedLlmKey;
            this.minTier = minTier;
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

        ResolvedPack(PackDef def, String llmKey, Availability availability,
                     DeviceMemoryPolicy.ModelFit pairFit) {
            this.def = def;
            this.llmKey = llmKey;
            this.availability = availability;
            this.pairFit = pairFit;
        }

        public boolean installable() {
            return availability != Availability.REQUIRES_HIGHER_TIER;
        }

        /** Bytes of the effective pair (speech model + companion). */
        public long totalBytes() {
            ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(def.asrKey);
            LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(llmKey);
            return (asr != null ? asr.sizeBytes : 0L)
                    + (llm != null ? llm.sizeBytes : 0L);
        }
    }

    /** A resolved pack against what is actually on the phone. */
    public static final class PackState {
        public final ResolvedPack resolved;
        public final PieceState asrState;
        public final PieceState llmState;
        /** Bytes still to download (unverified pieces count as missing). */
        public final long missingBytes;

        PackState(ResolvedPack resolved, PieceState asrState, PieceState llmState,
                  long missingBytes) {
            this.resolved = resolved;
            this.asrState = asrState;
            this.llmState = llmState;
            this.missingBytes = missingBytes;
        }

        public boolean allInstalled() {
            return asrState == PieceState.INSTALLED && llmState == PieceState.INSTALLED;
        }
    }

    private static final PackDef[] DEFS = {
            new PackDef(PackId.LIGHT,
                    ModelLanguageGrades.CANARY_180M,
                    LlmDownloadCatalog.QWEN3_06B,
                    null,
                    DeviceMemoryPolicy.RamTier.BASELINE_4GB),
            new PackDef(PackId.STANDARD,
                    ModelLanguageGrades.NEMOTRON,
                    LlmDownloadCatalog.QWEN3_06B,
                    null,
                    DeviceMemoryPolicy.RamTier.MID_6GB),
            new PackDef(PackId.QUALITY,
                    ModelLanguageGrades.PARAKEET_V3,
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
        DeviceMemoryPolicy.RamTier safeTier =
                tier != null ? tier : DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(def.asrKey);
        long asrBytes = asr != null ? asr.sizeBytes : 0L;
        LlmDownloadCatalog.Entry full = LlmDownloadCatalog.forKey(def.llmKey);
        DeviceMemoryPolicy.ModelFit fit =
                pairFit(safeTier, asrBytes, full != null ? full.sizeBytes : 0L);
        if (fit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return new ResolvedPack(def, def.llmKey, Availability.AVAILABLE, fit);
        }
        if (def.degradedLlmKey != null) {
            LlmDownloadCatalog.Entry degraded =
                    LlmDownloadCatalog.forKey(def.degradedLlmKey);
            DeviceMemoryPolicy.ModelFit degradedFit = pairFit(
                    safeTier, asrBytes, degraded != null ? degraded.sizeBytes : 0L);
            if (degradedFit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
                return new ResolvedPack(def, def.degradedLlmKey,
                        Availability.AVAILABLE_DEGRADED, degradedFit);
            }
        }
        return new ResolvedPack(def, def.llmKey,
                Availability.REQUIRES_HIGHER_TIER, fit);
    }

    /**
     * The pack whose two pieces are the ones currently active, or
     * null when the running pair is a manual assembly instead: the
     * active speech model must be the pack's speech model and the
     * active local LLM the companion the pack resolves to on this
     * tier — the degraded companion counts, since it is the pack's
     * honest form there, while the full companion active on a tier
     * where the pack only exists degraded is a manual pairing, not
     * the pack. Names are file names, as both stores record them.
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
            ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(def.asrKey);
            LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(resolved.llmKey);
            if (asr != null && llm != null
                    && asr.fileName.equals(activeAsrFileName)
                    && llm.fileName.equals(activeLlmFileName)) {
                return def.id;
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
        ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(resolved.def.asrKey);
        LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(resolved.llmKey);
        PieceState asrState = asr == null
                ? PieceState.MISSING
                : pieceState(asr.fileName, asr.sizeBytes, asrFiles, asrVerified);
        PieceState llmState = llm == null
                ? PieceState.MISSING
                : pieceState(llm.fileName, llm.sizeBytes, llmFiles, llmVerified);
        long missing = 0L;
        if (asrState != PieceState.INSTALLED && asr != null) missing += asr.sizeBytes;
        if (llmState != PieceState.INSTALLED && llm != null) missing += llm.sizeBytes;
        return new PackState(resolved, asrState, llmState, missing);
    }
}
