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
        // Dual-ASR since 2026-12-14: the bubble's pick rides along
        // (the Nano since the 1.3.10 migration; it was Parakeet v3).
        assertEquals(ModelLanguageGrades.COHERE, standard.extraAsrKey);
        assertEquals(2, standard.asrKeys().length);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, standard.llmKey);
        assertNull(standard.degradedLlmKey);
        assertEquals(MID, standard.minTier);

        ModelPacks.PackDef quality = ModelPacks.def(ModelPacks.PackId.QUALITY);
        assertNotNull(quality);
        assertEquals(ModelLanguageGrades.COHERE, quality.asrKey);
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
        // Nemotron 495,831,520 + Cohere Nano 504,498,240 (the dual
        // pack's second speech model) + Qwen3 0.6B 396,705,472.
        assertEquals(1_397_035_232L,
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID).totalBytes());
        // Cohere Nano 504,498,240 + SmolLM3 1,915,305,312.
        assertEquals(2_419_803_552L,
                ModelPacks.resolve(ModelPacks.PackId.QUALITY, HIGH).totalBytes());
        // The Standard total is the same on every tier: the companion
        // is the 0.6B everywhere, so the total does not change.
        assertEquals(1_397_035_232L,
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
            assertEquals(ModelLanguageGrades.COHERE, resolved.def.extraAsrKey);
        }
        for (DeviceMemoryPolicy.RamTier tier : new DeviceMemoryPolicy.RamTier[]{MID, HIGH}) {
            assertTrue(ModelPacks.resolve(ModelPacks.PackId.STANDARD, tier).installable());
        }
    }

    @Test
    public void standardDualNoLongerFitsBaseline() {
        // The dual pack totals 1,397,035,232 B (~1,332 MiB): past the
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
        // A speech model alone past the BASELINE tight cap dooms the
        // pair: no companion choice can rescue it, not even an empty
        // one. Since the Nano migration no catalog speech model is
        // that large (the 1,558,162,944 B Cohere was the only one),
        // so the property is exercised at the cap itself.
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                ModelPacks.pairFit(BASELINE,
                        DeviceMemoryPolicy.BASELINE_TIGHT_MAX_BYTES + 1, 0L));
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
        // 1,397,035,232 B (~1,332 MiB): past the 1,200 MiB MID fits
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
        // 2,419,803,552 B combined (~2,308 MiB), under the 2,400 MiB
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
                asrFile(ModelLanguageGrades.COHERE),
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
    public void evaluateOnStandardCountsOneSpeechModelAsComplete() {
        ModelDownloadCatalog.Entry nemotron =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON);
        ModelDownloadCatalog.Entry nano =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        ModelPacks.ResolvedPack standard = ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID);

        Map<String, Long> asrFiles = new HashMap<>();
        Map<String, Long> llmFiles = new HashMap<>();
        asrFiles.put(nemotron.fileName, nemotron.sizeBytes);
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);
        ModelPacks.PackState oneEngine = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        // Nemotron + companion in place, the bubble model missing:
        // since 2026-12-16 that is a complete single-engine Standard,
        // not an incomplete dual — nothing is due, and the installed
        // engine is the one activation would write.
        assertTrue(oneEngine.allInstalled());
        assertTrue(oneEngine.speechSatisfied());
        assertFalse(oneEngine.allAsrInstalled());
        assertEquals(ModelPacks.PieceState.MISSING, oneEngine.extraAsrState);
        assertEquals(0L, oneEngine.missingBytes);
        assertEquals(ModelLanguageGrades.NEMOTRON, oneEngine.installedAsrKey());

        // The mirror image (Nano only) is equally complete.
        Map<String, Long> nanoFiles = new HashMap<>();
        nanoFiles.put(nano.fileName, nano.sizeBytes);
        ModelPacks.PackState bubbleOnly = ModelPacks.evaluate(standard, nanoFiles, llmFiles);
        assertTrue(bubbleOnly.allInstalled());
        assertEquals(ModelLanguageGrades.COHERE, bubbleOnly.installedAsrKey());

        // Adding the second engine later changes nothing about the
        // pack being complete; it just makes it the dual form.
        asrFiles.put(nano.fileName, nano.sizeBytes);
        ModelPacks.PackState full = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        assertTrue(full.allInstalled());
        assertTrue(full.allAsrInstalled());
        assertEquals(0L, full.missingBytes);

        // With no speech model at all, completing the pack costs the
        // cheapest engine plus the companion — never both engines.
        // The cheapest engine is Nemotron now: at 504,498,240 B the
        // Nano is 19 MB heavier than the Parakeet it replaced.
        ModelPacks.PackState empty = ModelPacks.evaluate(
                standard, new HashMap<>(), new HashMap<>());
        assertFalse(empty.allInstalled());
        assertEquals(nemotron.sizeBytes + qwen06.sizeBytes, empty.missingBytes);
    }

    @Test
    public void singleEngineVariantTotalsAndFit() {
        // Nemotron 495,831,520 + Qwen3 0.6B 396,705,472.
        ModelPacks.ResolvedPack nemotronOnly = ModelPacks.resolveVariant(
                ModelPacks.PackId.STANDARD, MID, ModelLanguageGrades.NEMOTRON);
        assertEquals(892_536_992L, nemotronOnly.totalBytes());
        assertEquals(ModelLanguageGrades.NEMOTRON, nemotronOnly.primaryAsrKey());
        assertEquals(1, nemotronOnly.asrKeys.length);
        // ~851 MiB on MID is a plain fit, not the trio's tight warning.
        assertEquals(ModelPacks.Availability.AVAILABLE, nemotronOnly.availability);
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS, nemotronOnly.pairFit);

        // Cohere Nano 504,498,240 + Qwen3 0.6B 396,705,472.
        ModelPacks.ResolvedPack nanoOnly = ModelPacks.resolveVariant(
                ModelPacks.PackId.STANDARD, MID, ModelLanguageGrades.COHERE);
        assertEquals(901_203_712L, nanoOnly.totalBytes());
        assertEquals(ModelLanguageGrades.COHERE, nanoOnly.primaryAsrKey());

        // On BASELINE the dual asks for a higher tier, but a single
        // engine (~851-859 MiB) fits under the 950 MiB tight cap: the
        // variant is honestly available there, with the warning.
        ModelPacks.ResolvedPack baseline = ModelPacks.resolveVariant(
                ModelPacks.PackId.STANDARD, BASELINE, ModelLanguageGrades.COHERE);
        assertEquals(ModelPacks.Availability.AVAILABLE, baseline.availability);
        assertTrue(baseline.installable());
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING, baseline.pairFit);

        // A key the pack does not carry is not a variant: the full
        // pack resolves, exactly as resolve() does.
        ModelPacks.ResolvedPack foreign = ModelPacks.resolveVariant(
                ModelPacks.PackId.STANDARD, MID, ModelLanguageGrades.CANARY_180M);
        assertEquals(1_397_035_232L, foreign.totalBytes());
        assertEquals(2, foreign.asrKeys.length);
    }

    @Test
    public void evaluateOnSingleEngineVariantJudgesOnlyTheChosenEngine() {
        ModelDownloadCatalog.Entry nemotron =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON);
        ModelDownloadCatalog.Entry nano =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        ModelPacks.ResolvedPack variant = ModelPacks.resolveVariant(
                ModelPacks.PackId.STANDARD, MID, ModelLanguageGrades.COHERE);

        Map<String, Long> asrFiles = new HashMap<>();
        Map<String, Long> llmFiles = new HashMap<>();
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);
        ModelPacks.PackState noEngine = ModelPacks.evaluate(variant, asrFiles, llmFiles);
        assertFalse(noEngine.allInstalled());
        assertEquals(nano.sizeBytes, noEngine.missingBytes);

        // The other engine being on the phone does not satisfy this
        // variant — but it does satisfy the pack in full form.
        asrFiles.put(nemotron.fileName, nemotron.sizeBytes);
        ModelPacks.PackState wrongEngine = ModelPacks.evaluate(variant, asrFiles, llmFiles);
        assertFalse(wrongEngine.allInstalled());
        assertEquals(nano.sizeBytes, wrongEngine.missingBytes);

        asrFiles.put(nano.fileName, nano.sizeBytes);
        ModelPacks.PackState done = ModelPacks.evaluate(variant, asrFiles, llmFiles);
        assertTrue(done.allInstalled());
        assertEquals(0L, done.missingBytes);
        assertEquals(ModelLanguageGrades.COHERE, done.installedAsrKey());
    }

    @Test
    public void activePackRecognisesTheNanoOnlyStandard() {
        // The Nano + the 0.6B companion used to match no pack at all
        // (Quality pairs the Nano with the 3B companion): it is the
        // single-engine Standard.
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.COHERE),
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
    }

    @Test
    public void activePackTreatsParakeetPairsAsManualPairings() {
        // Since the 1.3.10 Nano migration the packs carry the Nano,
        // not Parakeet: a Parakeet pairing still on a phone (a
        // pre-migration Standard or Quality install) reads as a
        // manual pairing to the pack table. Migrating those installs
        // is the data piece's job (M4), not a pack definition.
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.PARAKEET_V3),
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.PARAKEET_V3),
                llmFile(LlmDownloadCatalog.SMOLLM3_3B), HIGH));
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
