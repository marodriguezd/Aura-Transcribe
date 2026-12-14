package com.marodriguezd.auratranscribe;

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
        assertNull(light.extraAsrKey);
        assertEquals(1, light.asrKeys().length);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, light.llmKey);
        assertNull(light.degradedLlmKey);
        assertEquals(BASELINE, light.minTier);

        ModelPacks.PackDef standard = ModelPacks.def(ModelPacks.PackId.STANDARD);
        assertNotNull(standard);
        assertEquals(ModelLanguageGrades.NEMOTRON, standard.asrKey);
        // Dual-ASR since 2026-12-14: the bubble's pick rides along.
        assertEquals(ModelLanguageGrades.PARAKEET_V3, standard.extraAsrKey);
        assertEquals(2, standard.asrKeys().length);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, standard.llmKey);
        assertNull(standard.degradedLlmKey);
        assertEquals(MID, standard.minTier);

        ModelPacks.PackDef quality = ModelPacks.def(ModelPacks.PackId.QUALITY);
        assertNotNull(quality);
        assertEquals(ModelLanguageGrades.PARAKEET_V3, quality.asrKey);
        assertNull(quality.extraAsrKey);
        assertEquals(LlmDownloadCatalog.SMOLLM3_3B, quality.llmKey);
        assertNull(quality.degradedLlmKey);
        assertEquals(HIGH, quality.minTier);
    }

    @Test
    public void pairTotalsMatchTheVerifiedCatalogSizes() {
        // Canary 218,447,552 + Qwen3 0.6B 396,705,472.
        assertEquals(615_153_024L,
                ModelPacks.resolve(ModelPacks.PackId.LIGHT, BASELINE).totalBytes());
        // Nemotron 495,831,520 + Parakeet v3 485,425,504 (the dual
        // pack's second speech model) + Qwen3 0.6B 396,705,472.
        assertEquals(1_377_962_496L,
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID).totalBytes());
        // Parakeet v3 485,425,504 + SmolLM3 1,915,305,312.
        assertEquals(2_400_730_816L,
                ModelPacks.resolve(ModelPacks.PackId.QUALITY, HIGH).totalBytes());
        // The Standard total is the same on every tier: the companion
        // is the 0.6B everywhere, so the total does not change.
        assertEquals(1_377_962_496L,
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
    public void standardPairsTheSmallCompanionOnEveryTier() {
        // The Standard pack never degrades its companion: it resolves
        // to the same three pieces on every tier (availability is a
        // separate question — see the BASELINE test below).
        for (DeviceMemoryPolicy.RamTier tier : DeviceMemoryPolicy.RamTier.values()) {
            ModelPacks.ResolvedPack resolved =
                    ModelPacks.resolve(ModelPacks.PackId.STANDARD, tier);
            assertEquals(LlmDownloadCatalog.QWEN3_06B, resolved.llmKey);
            assertEquals(ModelLanguageGrades.PARAKEET_V3, resolved.def.extraAsrKey);
        }
        for (DeviceMemoryPolicy.RamTier tier : new DeviceMemoryPolicy.RamTier[]{MID, HIGH}) {
            assertTrue(ModelPacks.resolve(ModelPacks.PackId.STANDARD, tier).installable());
        }
    }

    @Test
    public void standardDualNoLongerFitsBaseline() {
        // The dual pack totals 1,377,962,496 B (~1,314 MiB): past the
        // 950 MiB BASELINE tight cap, so on a BASELINE phone it now
        // honestly asks for a higher tier (Light stays the BASELINE
        // recommendation) instead of pretending the three pieces fit.
        ModelPacks.ResolvedPack resolved =
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, BASELINE);
        assertEquals(ModelPacks.Availability.REQUIRES_HIGHER_TIER, resolved.availability);
        assertFalse(resolved.installable());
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
    public void pairFitIsTheDeviceMemoryScaleAppliedToTheCombinedFootprint() {
        // The pair fit is not a second scale: it is evaluateModelFit
        // on the sum of both files, for every catalogued pair of
        // pieces. (This replaces the pre-audit contract, which judged
        // the companion alone and let the speech model's weight pass
        // uncounted.)
        for (DeviceMemoryPolicy.RamTier tier : DeviceMemoryPolicy.RamTier.values()) {
            for (ModelDownloadCatalog.Entry asr : ModelDownloadCatalog.entries()) {
                for (LlmDownloadCatalog.Entry llm : LlmDownloadCatalog.entries()) {
                    assertEquals(
                            DeviceMemoryPolicy.evaluateModelFit(
                                    tier, asr.sizeBytes + llm.sizeBytes),
                            ModelPacks.pairFit(tier, asr.sizeBytes, llm.sizeBytes));
                }
            }
        }
    }

    @Test
    public void aSpeechModelThatAloneExceedsTheTierDoomsThePair() {
        // Cohere (1,558,162,944 B, ~1,486 MiB) alone is past the
        // BASELINE tight cap: no companion choice can rescue the pair,
        // not even an empty one.
        ModelDownloadCatalog.Entry cohere =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        assertNotNull(cohere);
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                ModelPacks.pairFit(BASELINE, cohere.sizeBytes, 0L));
        // The caps apply to the sum: a speech model exactly at the
        // FITS cap fits with no companion, and one byte of companion
        // already makes the pair tight.
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                ModelPacks.pairFit(BASELINE,
                        DeviceMemoryPolicy.BASELINE_FITS_MAX_BYTES, 0L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                ModelPacks.pairFit(BASELINE,
                        DeviceMemoryPolicy.BASELINE_FITS_MAX_BYTES, 1L));
    }

    @Test
    public void lightPairFitsBaselineAsAWhole() {
        ModelPacks.ResolvedPack resolved = ModelPacks.resolve(ModelPacks.PackId.LIGHT, BASELINE);
        assertEquals(ModelPacks.Availability.AVAILABLE, resolved.availability);
        // 615,153,024 B combined (~587 MiB), just under the 600 MiB
        // BASELINE fits cap: the lightest pair still fits whole.
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS, resolved.pairFit);
    }

    @Test
    public void standardOnMidIsAvailableAndTightAsATrio() {
        // Judged as a whole the dual Standard pack totals
        // 1,377,962,496 B (~1,314 MiB): past the 1,200 MiB MID fits
        // cap but under the 1,800 MiB tight cap, so it installs on a
        // MID phone with the tight warning said out loud.
        ModelPacks.ResolvedPack resolved = ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID);
        assertEquals(ModelPacks.Availability.AVAILABLE, resolved.availability);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, resolved.llmKey);
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING, resolved.pairFit);
    }

    @Test
    public void qualityOnHighFitsAsAPair() {
        ModelPacks.ResolvedPack resolved = ModelPacks.resolve(ModelPacks.PackId.QUALITY, HIGH);
        assertEquals(ModelPacks.Availability.AVAILABLE, resolved.availability);
        // 2,400,730,816 B combined (~2,290 MiB), under the 2,400 MiB
        // HIGH fits cap.
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS, resolved.pairFit);
    }

    @Test
    public void recommendedPackFollowsTheTier() {
        assertEquals(ModelPacks.PackId.LIGHT, ModelPacks.recommendedPackForTier(BASELINE));
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.recommendedPackForTier(MID));
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.recommendedPackForTier(HIGH));
    }

    private static String asrFile(String key) {
        return ModelDownloadCatalog.forKey(key).fileName;
    }

    private static String llmFile(String key) {
        return LlmDownloadCatalog.forKey(key).fileName;
    }

    @Test
    public void activePackRecognisesEachInstalledPair() {
        assertEquals(ModelPacks.PackId.LIGHT, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.CANARY_180M),
                llmFile(LlmDownloadCatalog.QWEN3_06B), BASELINE));
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.NEMOTRON),
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
        assertEquals(ModelPacks.PackId.QUALITY, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.PARAKEET_V3),
                llmFile(LlmDownloadCatalog.SMOLLM3_3B), HIGH));
    }

    @Test
    public void activePackTreatsTheOldFullCompanionAsManualPairing() {
        // The small companion is the Standard pack's own on every
        // tier now, BASELINE included: that running pair is the pack.
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.NEMOTRON),
                llmFile(LlmDownloadCatalog.QWEN3_06B), BASELINE));
        // The 1.7B the pack used to ship with is a manual pairing
        // wherever it runs: the pack never resolves to it any more.
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.NEMOTRON),
                llmFile(LlmDownloadCatalog.QWEN3_17B), BASELINE));
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.NEMOTRON),
                llmFile(LlmDownloadCatalog.QWEN3_17B), MID));
    }

    @Test
    public void activePackRejectsManualPairsAndMissingPieces() {
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.NEMOTRON),
                llmFile(LlmDownloadCatalog.SMOLLM3_3B), HIGH));
        assertNull(ModelPacks.activePack("", llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
        assertNull(ModelPacks.activePack(asrFile(ModelLanguageGrades.CANARY_180M), "", MID));
        assertNull(ModelPacks.activePack(null, null, MID));
        assertNull(ModelPacks.activePack("imported.gguf",
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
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
    public void evaluateOnStandardCountsTheSecondSpeechPiece() {
        ModelDownloadCatalog.Entry nemotron =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON);
        ModelDownloadCatalog.Entry parakeet =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.PARAKEET_V3);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        ModelPacks.ResolvedPack standard = ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID);

        Map<String, Long> asrFiles = new HashMap<>();
        Map<String, Long> llmFiles = new HashMap<>();
        asrFiles.put(nemotron.fileName, nemotron.sizeBytes);
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);
        ModelPacks.PackState noBubble = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        // Nemotron + companion in place but the bubble model missing:
        // the pack is not installed and exactly Parakeet's bytes are due.
        assertFalse(noBubble.allInstalled());
        assertFalse(noBubble.allAsrInstalled());
        assertEquals(ModelPacks.PieceState.MISSING, noBubble.extraAsrState);
        assertEquals(parakeet.sizeBytes, noBubble.missingBytes);

        asrFiles.put(parakeet.fileName, parakeet.sizeBytes);
        ModelPacks.PackState full = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        assertTrue(full.allInstalled());
        assertEquals(0L, full.missingBytes);
    }

    @Test
    public void evaluateOnStandardLooksForTheSmallCompanion() {
        ModelPacks.ResolvedPack standard =
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, BASELINE);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        Map<String, Long> llmFiles = new HashMap<>();
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);
        ModelPacks.PackState state = ModelPacks.evaluate(
                standard, new HashMap<>(), llmFiles);
        assertEquals(ModelPacks.PieceState.INSTALLED, state.llmState);
    }
}
