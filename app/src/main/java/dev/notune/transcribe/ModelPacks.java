package dev.notune.transcribe;

import java.util.Map;
import java.util.Set;

/**
 * The real model packs: a closed, tested pair of one speech model from
 * {@link ModelDownloadCatalog} and one companion LLM from
 * {@link LlmDownloadCatalog} (Miguel's original packs idea, approved
 * 2026-12-10). A pack is not a bigger download link: installing it
 * leaves the speech model active and the companion selected as the
 * local post-processing model, and its card never promises a pair the
 * phone's RAM tier cannot run.
 *
 * <ul>
 *   <li><b>Light</b> — Canary 180M Flash + Qwen3 0.6B: everything local
 *       on any phone (BASELINE tier).</li>
 *   <li><b>Standard</b> (the recommended pack) — Nemotron 3.5 Streaming
 *       + Qwen3 1.7B: live dictation with the best local cleanup. On a
 *       BASELINE phone the 1.7B does not fit, so the pack is offered
 *       with the companion degraded to Qwen3 0.6B — and says so before
 *       installing, never after a silent failure.</li>
 *   <li><b>Quality</b> — Parakeet TDT 0.6B v3 + SmolLM3 3B: the most
 *       capable pair, HIGH tier only. The companion covers EN/FR/ES/IT/
 *       PT/ZH/AR/RU but <b>not German</b>; its card carries that note.</li>
 * </ul>
 *
 * <p>Fit is judged with the same {@link DeviceMemoryPolicy} contract
 * the loose local LLM already uses: the binding constraint of the pair
 * is the companion's file size against the tier caps (the ASR engine's
 * resident footprint is not tier-capped anywhere in the app), so the
 * pair fit delegates to {@code evaluateModelFit} for the companion
 * instead of inventing a second scale. Pure policy, unit-tested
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
        /** Fit of the effective companion on the tier. */
        public final DeviceMemoryPolicy.ModelFit llmFit;

        ResolvedPack(PackDef def, String llmKey, Availability availability,
                     DeviceMemoryPolicy.ModelFit llmFit) {
            this.def = def;
            this.llmKey = llmKey;
            this.availability = availability;
            this.llmFit = llmFit;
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
                    LlmDownloadCatalog.QWEN3_17B,
                    LlmDownloadCatalog.QWEN3_06B,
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
     * Fit of the pair on a tier. The companion is the binding
     * constraint (see class doc), so this is exactly the loose-LLM
     * contract applied to the companion's size — the loose path keeps
     * using {@link DeviceMemoryPolicy#evaluateModelFit} directly and
     * its meaning does not change.
     */
    public static DeviceMemoryPolicy.ModelFit pairFit(
            DeviceMemoryPolicy.RamTier tier, long companionSizeBytes) {
        return DeviceMemoryPolicy.evaluateModelFit(tier, companionSizeBytes);
    }

    /** Resolves a pack for a device tier, degrading honestly. */
    public static ResolvedPack resolve(PackId id, DeviceMemoryPolicy.RamTier tier) {
        PackDef def = def(id);
        if (def == null) return null;
        DeviceMemoryPolicy.RamTier safeTier =
                tier != null ? tier : DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        LlmDownloadCatalog.Entry full = LlmDownloadCatalog.forKey(def.llmKey);
        DeviceMemoryPolicy.ModelFit fit =
                pairFit(safeTier, full != null ? full.sizeBytes : 0L);
        if (fit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return new ResolvedPack(def, def.llmKey, Availability.AVAILABLE, fit);
        }
        if (def.degradedLlmKey != null) {
            LlmDownloadCatalog.Entry degraded =
                    LlmDownloadCatalog.forKey(def.degradedLlmKey);
            DeviceMemoryPolicy.ModelFit degradedFit =
                    pairFit(safeTier, degraded != null ? degraded.sizeBytes : 0L);
            if (degradedFit != DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
                return new ResolvedPack(def, def.degradedLlmKey,
                        Availability.AVAILABLE_DEGRADED, degradedFit);
            }
        }
        return new ResolvedPack(def, def.llmKey,
                Availability.REQUIRES_HIGHER_TIER, fit);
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
