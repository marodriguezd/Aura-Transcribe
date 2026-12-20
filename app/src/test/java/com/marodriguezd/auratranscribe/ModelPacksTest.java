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

    // Verified catalog sizes (bytes) used across the cases below.
    private static final long CANARY_BYTES = 218_447_552L;
    private static final long NANO_BYTES = 504_498_240L;
    private static final long NEMOTRON_BYTES = 495_831_520L;
    private static final long TURBO_BYTES = 886_381_728L;
    private static final long QWEN06_BYTES = 396_705_472L;

    @Test
    public void theFivePacksHaveTheirClosedComposition() {
        // The table Miguel closed with the M10 audit (2026-12-20):
        // one speech model per pack, the 0.6B companion or none.
        assertEquals(5, ModelPacks.defs().length);

        ModelPacks.PackDef superLite = ModelPacks.def(ModelPacks.PackId.SUPER_LITE);
        assertNotNull(superLite);
        assertEquals(ModelLanguageGrades.CANARY_180M, superLite.asrKey);
        assertNull(superLite.extraAsrKey);
        assertNull(superLite.llmKey);
        assertNull(superLite.degradedLlmKey);
        assertEquals(BASELINE, superLite.minTier);

        ModelPacks.PackDef basic = ModelPacks.def(ModelPacks.PackId.BASIC);
        assertNotNull(basic);
        assertEquals(ModelLanguageGrades.COHERE, basic.asrKey);
        assertNull(basic.extraAsrKey);
        assertNull(basic.llmKey);
        assertEquals(BASELINE, basic.minTier);

        ModelPacks.PackDef standard = ModelPacks.def(ModelPacks.PackId.STANDARD);
        assertNotNull(standard);
        assertEquals(ModelLanguageGrades.COHERE, standard.asrKey);
        assertNull(standard.extraAsrKey);
        assertEquals(1, standard.asrKeys().length);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, standard.llmKey);
        assertNull(standard.degradedLlmKey);
        assertEquals(MID, standard.minTier);

        ModelPacks.PackDef ime = ModelPacks.def(ModelPacks.PackId.IME_SUBTITLES);
        assertNotNull(ime);
        assertEquals(ModelLanguageGrades.NEMOTRON, ime.asrKey);
        assertNull(ime.extraAsrKey);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, ime.llmKey);
        assertEquals(MID, ime.minTier);

        ModelPacks.PackDef maximum = ModelPacks.def(ModelPacks.PackId.MAXIMUM);
        assertNotNull(maximum);
        assertEquals(ModelLanguageGrades.WHISPER_TURBO, maximum.asrKey);
        assertNull(maximum.extraAsrKey);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, maximum.llmKey);
        assertEquals(HIGH, maximum.minTier);
    }

    @Test
    public void packTotalsMatchTheVerifiedCatalogSizes() {
        assertEquals(CANARY_BYTES,
                ModelPacks.resolve(ModelPacks.PackId.SUPER_LITE, BASELINE).totalBytes());
        assertEquals(NANO_BYTES,
                ModelPacks.resolve(ModelPacks.PackId.BASIC, BASELINE).totalBytes());
        assertEquals(NANO_BYTES + QWEN06_BYTES,
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID).totalBytes());
        assertEquals(NEMOTRON_BYTES + QWEN06_BYTES,
                ModelPacks.resolve(ModelPacks.PackId.IME_SUBTITLES, MID).totalBytes());
        assertEquals(TURBO_BYTES + QWEN06_BYTES,
                ModelPacks.resolve(ModelPacks.PackId.MAXIMUM, HIGH).totalBytes());
        // No pack degrades its companion, so totals are tier-stable.
        assertEquals(NANO_BYTES + QWEN06_BYTES,
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, BASELINE).totalBytes());
    }

    @Test
    public void speechOnlyPacksAreAvailableOnEveryTier() {
        for (DeviceMemoryPolicy.RamTier tier : DeviceMemoryPolicy.RamTier.values()) {
            ModelPacks.ResolvedPack superLite =
                    ModelPacks.resolve(ModelPacks.PackId.SUPER_LITE, tier);
            assertEquals(ModelPacks.Availability.AVAILABLE, superLite.availability);
            assertNull(superLite.llmKey);
            ModelPacks.ResolvedPack basic = ModelPacks.resolve(ModelPacks.PackId.BASIC, tier);
            assertEquals(ModelPacks.Availability.AVAILABLE, basic.availability);
            assertNull(basic.llmKey);
        }
        // The Nano alone (504,498,240 B) fits the BASELINE fits cap.
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                ModelPacks.resolve(ModelPacks.PackId.BASIC, BASELINE).pairFit);
    }

    @Test
    public void standardIsTightOnBaselineAndFitsOnMid() {
        ModelPacks.ResolvedPack baseline =
                ModelPacks.resolve(ModelPacks.PackId.STANDARD, BASELINE);
        assertEquals(ModelPacks.Availability.AVAILABLE, baseline.availability);
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING, baseline.pairFit);
        ModelPacks.ResolvedPack mid = ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID);
        assertEquals(ModelPacks.Availability.AVAILABLE, mid.availability);
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS, mid.pairFit);
        assertEquals(LlmDownloadCatalog.QWEN3_06B, mid.llmKey);
    }

    @Test
    public void maximumNeedsMidOrHigh() {
        ModelPacks.ResolvedPack baseline =
                ModelPacks.resolve(ModelPacks.PackId.MAXIMUM, BASELINE);
        assertEquals(ModelPacks.Availability.REQUIRES_HIGHER_TIER, baseline.availability);
        assertFalse(baseline.installable());
        ModelPacks.ResolvedPack mid = ModelPacks.resolve(ModelPacks.PackId.MAXIMUM, MID);
        assertEquals(ModelPacks.Availability.AVAILABLE, mid.availability);
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING, mid.pairFit);
        ModelPacks.ResolvedPack high = ModelPacks.resolve(ModelPacks.PackId.MAXIMUM, HIGH);
        assertEquals(ModelPacks.Availability.AVAILABLE, high.availability);
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS, high.pairFit);
    }

    @Test
    public void pairFitIsTheDeviceMemoryScaleAppliedToTheCombinedFootprint() {
        // The pair fit is not a second scale: it is evaluateModelFit
        // on the sum of both files, for every catalogued pair of
        // pieces.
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
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                ModelPacks.pairFit(BASELINE,
                        DeviceMemoryPolicy.BASELINE_TIGHT_MAX_BYTES + 1, 0L));
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                ModelPacks.pairFit(BASELINE,
                        DeviceMemoryPolicy.BASELINE_FITS_MAX_BYTES, 0L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                ModelPacks.pairFit(BASELINE,
                        DeviceMemoryPolicy.BASELINE_FITS_MAX_BYTES, 1L));
    }

    @Test
    public void recommendedPackFollowsTheTier() {
        assertEquals(ModelPacks.PackId.BASIC, ModelPacks.recommendedPackForTier(BASELINE));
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
    public void activePackRecognisesEachPack() {
        assertEquals(ModelPacks.PackId.SUPER_LITE, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.CANARY_180M), "", BASELINE));
        assertEquals(ModelPacks.PackId.BASIC, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.COHERE), "", BASELINE));
        assertEquals(ModelPacks.PackId.STANDARD, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.COHERE),
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
        assertEquals(ModelPacks.PackId.IME_SUBTITLES, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.NEMOTRON),
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
        assertEquals(ModelPacks.PackId.MAXIMUM, ModelPacks.activePack(
                asrFile(ModelLanguageGrades.WHISPER_TURBO),
                llmFile(LlmDownloadCatalog.QWEN3_06B), HIGH));
    }

    @Test
    public void activePackRejectsManualPairsAndMissingPieces() {
        // The pre-redesign Light pair (Canary + the 0.6B companion)
        // is a manual pairing now: Super Lite carries no companion.
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.CANARY_180M),
                llmFile(LlmDownloadCatalog.QWEN3_06B), BASELINE));
        // The Nano with the 3B companion (the old Quality pair) is
        // manual too; so is a streaming model with no companion.
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.COHERE),
                llmFile(LlmDownloadCatalog.SMOLLM3_3B), HIGH));
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.NEMOTRON), "", MID));
        assertNull(ModelPacks.activePack("", llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
        assertNull(ModelPacks.activePack(null, null, MID));
        assertNull(ModelPacks.activePack("imported.gguf",
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
    }

    @Test
    public void activePackTreatsParakeetPairsAsManualPairings() {
        // Since the 1.3.10 Nano migration the packs carry the Nano,
        // not Parakeet: a Parakeet pairing still on a phone reads as
        // a manual pairing to the pack table. Migrating those
        // installs is the data piece's job (M4), not a pack definition.
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.PARAKEET_V3),
                llmFile(LlmDownloadCatalog.QWEN3_06B), MID));
        assertNull(ModelPacks.activePack(
                asrFile(ModelLanguageGrades.PARAKEET_V3), "", MID));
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
        ModelDownloadCatalog.Entry nano =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        ModelPacks.ResolvedPack standard = ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID);

        Map<String, Long> asrFiles = new HashMap<>();
        Map<String, Long> llmFiles = new HashMap<>();
        ModelPacks.PackState empty = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        assertFalse(empty.allInstalled());
        assertEquals(standard.totalBytes(), empty.missingBytes);

        asrFiles.put(nano.fileName, nano.sizeBytes);
        ModelPacks.PackState asrOnly = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        assertEquals(ModelPacks.PieceState.INSTALLED, asrOnly.asrState);
        assertEquals(ModelPacks.PieceState.MISSING, asrOnly.llmState);
        assertEquals(qwen06.sizeBytes, asrOnly.missingBytes);

        // Same name, wrong size: present but unverified — it counts as
        // missing so the pack re-downloads and verifies it.
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes - 1);
        ModelPacks.PackState unverified = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED, unverified.llmState);
        assertEquals(qwen06.sizeBytes, unverified.missingBytes);
        assertFalse(unverified.allInstalled());

        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);
        ModelPacks.PackState full = ModelPacks.evaluate(standard, asrFiles, llmFiles);
        assertTrue(full.allInstalled());
        assertEquals(0L, full.missingBytes);
    }

    @Test
    public void evaluateSpeechOnlyPackHasNoCompanionPiece() {
        ModelDownloadCatalog.Entry nano =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        ModelPacks.ResolvedPack basic = ModelPacks.resolve(ModelPacks.PackId.BASIC, BASELINE);

        Map<String, Long> asrFiles = new HashMap<>();
        ModelPacks.PackState empty = ModelPacks.evaluate(
                basic, asrFiles, new HashMap<>());
        // No companion exists to miss: the state is installed by
        // vacuity and only the speech model is due.
        assertEquals(ModelPacks.PieceState.INSTALLED, empty.llmState);
        assertFalse(empty.allInstalled());
        assertEquals(NANO_BYTES, empty.missingBytes);

        asrFiles.put(nano.fileName, nano.sizeBytes);
        ModelPacks.PackState full = ModelPacks.evaluate(basic, asrFiles, new HashMap<>());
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
        ModelDownloadCatalog.Entry nano =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        LlmDownloadCatalog.Entry qwen06 = LlmDownloadCatalog.forKey(LlmDownloadCatalog.QWEN3_06B);
        ModelPacks.ResolvedPack standard = ModelPacks.resolve(ModelPacks.PackId.STANDARD, MID);

        Map<String, Long> asrFiles = new HashMap<>();
        Map<String, Long> llmFiles = new HashMap<>();
        asrFiles.put(nano.fileName, nano.sizeBytes);
        llmFiles.put(qwen06.fileName, qwen06.sizeBytes);

        // Both pieces present with the exact catalog sizes but no
        // verified-install marks: the pack is not installed, and both
        // pieces count as missing bytes (installing checks/replaces).
        ModelPacks.PackState unmarked = ModelPacks.evaluate(standard, asrFiles, llmFiles,
                new java.util.HashSet<>(), new java.util.HashSet<>());
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED, unmarked.asrState);
        assertEquals(ModelPacks.PieceState.PRESENT_UNVERIFIED, unmarked.llmState);
        assertFalse(unmarked.allInstalled());
        assertEquals(standard.totalBytes(), unmarked.missingBytes);

        java.util.Set<String> asrVerified = new java.util.HashSet<>();
        asrVerified.add(nano.fileName);
        java.util.Set<String> llmVerified = new java.util.HashSet<>();
        llmVerified.add(qwen06.fileName);
        ModelPacks.PackState marked = ModelPacks.evaluate(
                standard, asrFiles, llmFiles, asrVerified, llmVerified);
        assertTrue(marked.allInstalled());
        assertEquals(0L, marked.missingBytes);
    }

    @Test
    public void resolveVariantIsInertForSingleEnginePacks() {
        // No current pack carries an engine choice, so a variant
        // request resolves exactly like the full pack.
        ModelPacks.ResolvedPack variant = ModelPacks.resolveVariant(
                ModelPacks.PackId.STANDARD, MID, ModelLanguageGrades.COHERE);
        assertNotNull(variant);
        assertEquals(NANO_BYTES + QWEN06_BYTES, variant.totalBytes());
        assertEquals(1, variant.asrKeys.length);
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
