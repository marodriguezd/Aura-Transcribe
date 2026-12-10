package dev.notune.transcribe;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelPacksTest {

    private static final DeviceMemoryPolicy.RamTier BASELINE =
            DeviceMemoryPolicy.RamTier.BASELINE_4GB;
    private static final DeviceMemoryPolicy.RamTier MID =
            DeviceMemoryPolicy.RamTier.MID_6GB;
    private static final DeviceMemoryPolicy.RamTier HIGH =
            DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS;

    @Test
    public void theThreePacksHaveTheirClosedComposition() {
        assertEquals(3, ModelPacks.defs().length);

        ModelPacks.PackDef light = ModelPacks.def(ModelPacks.PackId.LIGHT);
        assertNotNull(light);
        assertEquals(ModelLanguageGrades.CANARY_180M, light.asrKey);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, light.llmKey);
        assertNull(light.degradedLlmKey);
        assertEquals(BASELINE, light.minTier);

        ModelPacks.PackDef standard = ModelPacks.def(ModelPacks.PackId.STANDARD);
        assertNotNull(standard);
        assertEquals(ModelLanguageGrades.NEMOTRON, standard.asrKey);
        assertEquals(LlmDownloadCatalog.QWEN3_17B, standard.llmKey);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, standard.degradedLlmKey);
        assertEquals(MID, standard.minTier);

        ModelPacks.PackDef quality = ModelPacks.def(ModelPacks.PackId.QUALITY);
        assertNotNull(quality);
        assertEquals(ModelLanguageGrades.PARAKEET_V3, quality.asrKey);
        assertEquals(LlmDownloadCatalog.SMOLLM3_3B, quality.llmKey);
        assertNull(quality.degradedLlmKey);
        assertEquals(HIGH, quality.minTier);
    }

    @Test
    public void pairTotalsMatchTheVerifiedCatalogSizes() {
        // Canary 218,447,552 + Qwen3 0.6B 396,705,472.
        assertEquals(615_153_024L,
                ModelPacks.resolve(ModelPacks.PackId.LIGHT, BASELINE).totalBytes());
        // Nemotron 495,831,520 + Qwen3 1.7B 1,107,409,472.
        assertEquals(1_603_240_992L,
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID).totalBytes());
        // Parakeet v3 485,425,504 + SmolLM3 1,915,305,312.
        assertEquals(2_400_730_816L,
                ModelPacks.resolve(ModelPacks.PackId.QUALITY, HIGH).totalBytes());
        // The degraded Standard pair is Nemotron + the 0.6B companion.
        assertEquals(892_536_992L,
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, BASELINE).totalBytes());
    }

    @Test
    public void lightIsAvailableOnEveryTier() {
        for (DeviceMemoryPolicy.RamTier tier : DeviceMemoryPolicy.RamTier.values()) {
            ModelPacks.ResolvedPack resolved = ModelPacks.resolve(ModelPacks.PackId.LIGHT, tier);
            assertEquals(ModelPacks.Availability.AVAILABLE, resolved.availability);
            assertEquals(LlmDownloadCatalog.QWEN3_06B, resolved.llmKey);
        }
    }

    @Test
    public void standardDegradesItsCompanionOnBaselineAndSaysSo() {
        ModelPacks.ResolvedPack resolved = ModelPacks.resolve(ModelPacks.PackId.STANDARD, BASELINE);
        assertEquals(ModelPacks.Availability.AVAILABLE_DEGRADED, resolved.availability);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, resolved.llmKey);
        assertTrue(resolved.installable());

        for (DeviceMemoryPolicy.RamTier tier : new DeviceMemoryPolicy.RamTier[]{MID, HIGH}) {
            ModelPacks.ResolvedPack full = ModelPacks.resolve(ModelPacks.PackId.STANDARD, tier);
            assertEquals(ModelPacks.Availability.AVAILABLE, full.availability);
            assertEquals(LlmDownloadCatalog.QWEN3_17B, full.llmKey);
        }
    }

    @Test
    public void qualityRequiresAHigherTierBelowHigh() {
        for (DeviceMemoryPolicy.RamTier tier : new DeviceMemoryPolicy.RamTier[]{BASELINE, MID}) {
            ModelPacks.ResolvedPack resolved = ModelPacks.resolve(ModelPacks.PackId.QUALITY, tier);
            assertEquals(ModelPacks.Availability.REQUIRES_HIGHER_TIER, resolved.availability);
            assertFalse(resolved.installable());
        }
        ModelPacks.ResolvedPack high = ModelPacks.resolve(ModelPacks.PackId.QUALITY, HIGH);
        assertEquals(ModelPacks.Availability.AVAILABLE, high.availability);
        assertEquals(LlmDownloadCatalog.SMOLLM3_3B, high.llmKey);
    }

    @Test
    public void pairFitIsTheLooseLlmContractAppliedToTheCompanion() {
        // The loose local-LLM path keeps its own meaning; the pair fit
        // must be the same policy on the companion size, not a new scale.
        for (DeviceMemoryPolicy.RamTier tier : DeviceMemoryPolicy.RamTier.values()) {
            for (LlmDownloadCatalog.Entry entry : LlmDownloadCatalog.entries()) {
                assertEquals(DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes),
                        ModelPacks.pairFit(tier, entry.sizeBytes));
            }
        }
    }

    @Test
    public void recommendedPackFollowsTheTier() {
        assertEquals(ModelPacks.PackId.LIGHT, ModelPacks.recommendedPackForTier(BASELINE));
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.recommendedPackForTier(MID));
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.recommendedPackForTier(HIGH));
    }

    @Test
    public void pieceStateIsConservativeAboutIdentity() {
        Map<String, Long> files = new HashMap<>();
        files.put("exact.gguf", 100L);
        files.put("wrong-size.gguf", 99L);
        assertEquals(ModelPacks.PieceState.INSTALLED,
                ModelPacks.pieceState("exact.gguf", 100L, files));
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED,
                ModelPacks.pieceState("wrong-size.gguf", 100L, files));
        assertEquals(ModelPacks.PieceState.MISSING,
                ModelPacks.pieceState("absent.gguf", 100L, files));
        assertEquals(ModelPacks.PieceState.MISSING,
                ModelPacks.pieceState(null, 100L, files));
        assertEquals(ModelPacks.PieceState.MISSING,
                ModelPacks.pieceState("exact.gguf", 100L, null));
    }

    @Test
    public void evaluateCountsUnverifiedPiecesAsMissingBytes() {
        ModelDownloadCatalog.Entry canary =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.CANARY_180M);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        ModelPacks.ResolvedPack light = ModelPacks.resolve(ModelPacks.PackId.LIGHT, BASELINE);

        Map<String, Long> asrFiles = new HashMap<>();
        Map<String, Long> llmFiles = new HashMap<>();
        ModelPacks.PackState empty = ModelPacks.evaluate(light, asrFiles, llmFiles);
        assertFalse(empty.allInstalled());
        assertEquals(light.totalBytes(), empty.missingBytes);

        asrFiles.put(canary.fileName, canary.sizeBytes);
        ModelPacks.PackState asrOnly = ModelPacks.evaluate(light, asrFiles, llmFiles);
        assertEquals(ModelPacks.PieceState.INSTALLED, asrOnly.asrState);
        assertEquals(ModelPacks.PieceState.MISSING, asrOnly.llmState);
        assertEquals(qwen06.sizeBytes, asrOnly.missingBytes);

        // Same name, wrong size: present but unverified — it counts as
        // missing so the pack re-downloads and verifies it.
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes - 1);
        ModelPacks.PackState unverified = ModelPacks.evaluate(light, asrFiles, llmFiles);
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED, unverified.llmState);
        assertEquals(qwen06.sizeBytes, unverified.missingBytes);
        assertFalse(unverified.allInstalled());

        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);
        ModelPacks.PackState full = ModelPacks.evaluate(light, asrFiles, llmFiles);
        assertTrue(full.allInstalled());
        assertEquals(0L, full.missingBytes);
    }

    @Test
    public void pieceStateWithMarksDemandsTheVerifiedInstallMark() {
        Map<String, Long> files = new HashMap<>();
        files.put("exact.gguf", 100L);
        files.put("wrong-size.gguf", 99L);
        java.util.Set<String> verified = new java.util.HashSet<>();
        verified.add("exact.gguf");
        verified.add("wrong-size.gguf");

        // Size match + valid mark: installed. Size match without the
        // mark: present but unverified — presence is not identity.
        assertEquals(ModelPacks.PieceState.INSTALLED,
                ModelPacks.pieceState("exact.gguf", 100L, files, verified));
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED,
                ModelPacks.pieceState("exact.gguf", 100L, files,
                        new java.util.HashSet<>()));
        // A mark never rescues a wrong size.
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED,
                ModelPacks.pieceState("wrong-size.gguf", 100L, files, verified));
        // A null set keeps the size-only reading for legacy callers.
        assertEquals(ModelPacks.PieceState.INSTALLED,
                ModelPacks.pieceState("exact.gguf", 100L, files, null));
    }

    @Test
    public void evaluateWithMarksCountsUnmarkedPiecesAsMissing() {
        ModelDownloadCatalog.Entry canary =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.CANARY_180M);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        ModelPacks.ResolvedPack light = ModelPacks.resolve(ModelPacks.PackId.LIGHT, BASELINE);

        Map<String, Long> asrFiles = new HashMap<>();
        Map<String, Long> llmFiles = new HashMap<>();
        asrFiles.put(canary.fileName, canary.sizeBytes);
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);

        // Both pieces present with the exact catalog sizes but no
        // verified-install marks: the pack is not installed, and both
        // pieces count as missing bytes (installing checks/replaces).
        ModelPacks.PackState unmarked = ModelPacks.evaluate(light, asrFiles, llmFiles,
                new java.util.HashSet<>(), new java.util.HashSet<>());
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED, unmarked.asrState);
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED, unmarked.llmState);
        assertFalse(unmarked.allInstalled());
        assertEquals(light.totalBytes(), unmarked.missingBytes);

        java.util.Set<String> asrVerified = new java.util.HashSet<>();
        asrVerified.add(canary.fileName);
        java.util.Set<String> llmVerified = new java.util.HashSet<>();
        llmVerified.add(qwen06.fileName);
        ModelPacks.PackState marked = ModelPacks.evaluate(
                light, asrFiles, llmFiles, asrVerified, llmVerified);
        assertTrue(marked.allInstalled());
        assertEquals(0L, marked.missingBytes);
    }

    @Test
    public void evaluateOnTheDegradedStandardLooksForTheSmallCompanion() {
        ModelPacks.ResolvedPack degraded =
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, BASELINE);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        Map<String, Long> llmFiles = new HashMap<>();
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);
        ModelPacks.PackState state = ModelPacks.evaluate(
                degraded, new HashMap<>(), llmFiles);
        assertEquals(ModelPacks.PieceState.INSTALLED, state.llmState);
    }
}
