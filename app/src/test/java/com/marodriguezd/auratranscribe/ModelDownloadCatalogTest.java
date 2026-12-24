package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelDownloadCatalogTest {

    @Test
    public void theCatalogCoversExactlyTheGradedModels() {
        // Eight models since 2026-12-24: Whisper Large-v3-Turbo
        // left the downloadable catalog with the Maximum pack —
        // the maintainer's ≤0.8–0.9B filter for the catalog
        // excludes it. Its ModelLanguageGrades key stays for
        // hand-imported files and the language grades, which are
        // not the catalog.
        ModelDownloadCatalog.Entry[] entries = ModelDownloadCatalog.entries();
        assertEquals(8, entries.length);
        Set<String> keys = new HashSet<>();
        for (ModelDownloadCatalog.Entry entry : entries) {
            assertTrue("duplicate key " + entry.key, keys.add(entry.key));
        }
        assertTrue(keys.contains(ModelLanguageGrades.PARAKEET_110M));
        assertTrue(keys.contains(ModelLanguageGrades.CANARY_180M));
        assertTrue(keys.contains(ModelLanguageGrades.SENSEVOICE));
        assertTrue(keys.contains(ModelLanguageGrades.WHISPER_SMALL));
        assertTrue(keys.contains(ModelLanguageGrades.NEMOTRON));
        assertTrue(keys.contains(ModelLanguageGrades.PARAKEET_V3));
        assertFalse(keys.contains(ModelLanguageGrades.WHISPER_TURBO));
        assertTrue(keys.contains(ModelLanguageGrades.QWEN3_ASR));
        assertTrue(keys.contains(ModelLanguageGrades.COHERE));
    }

    @Test
    public void everyEntryCarriesTheDisplayNameTheModelsScreenShows() {
        // The catalog is the one source for display names (the
        // Models rows and the Home status line both read them from
        // here), and each name must stay the pinned link name its
        // key resolves through ModelLanguageGrades.keyForLinkName.
        Set<String> names = new HashSet<>();
        for (ModelDownloadCatalog.Entry entry : ModelDownloadCatalog.entries()) {
            assertFalse("blank name for " + entry.key,
                    entry.displayName.trim().isEmpty());
            assertTrue("duplicate name " + entry.displayName,
                    names.add(entry.displayName));
            assertEquals("name of " + entry.key, entry.key,
                    ModelLanguageGrades.keyForLinkName(entry.displayName));
        }
    }

    @Test
    public void everyEntryCarriesAWellFormedPin() {
        Set<String> fileNames = new HashSet<>();
        for (ModelDownloadCatalog.Entry entry : ModelDownloadCatalog.entries()) {
            assertTrue("file name " + entry.fileName, entry.fileName.endsWith(".gguf"));
            assertTrue("duplicate file " + entry.fileName, fileNames.add(entry.fileName));
            assertTrue("sha of " + entry.key,
                    entry.sha256.matches("[0-9a-f]{64}"));
            assertTrue("size of " + entry.key, entry.sizeBytes > 0);
            // Pinned-revision URL whose last segment is the installed file.
            assertTrue("url of " + entry.key,
                    entry.url.startsWith("https://huggingface.co/"));
            assertTrue("url of " + entry.key,
                    entry.url.matches(".*/resolve/[0-9a-f]{40}/" + java.util.regex.Pattern.quote(entry.fileName)));
        }
    }

    @Test
    public void theFirstRunModelsKeepTheirLicensePinnedHashes() {
        // The same values the first-run choices (resolved from this
        // catalog) and MODEL_LICENSE.md pin; the catalog must never
        // drift from them.
        ModelDownloadCatalog.Entry nemotron =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON);
        assertNotNull(nemotron);
        assertEquals("41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd",
                nemotron.sha256);
        assertEquals(495_831_520L, nemotron.sizeBytes);

        // The Nano is the other first-run model since the 1.3.10
        // migration. Since the 2026-12-24 quantization bench its
        // catalog artifact is the cstr q4_k file: measured within
        // the 95th-percentile quality margin of the old Q8_0 at
        // 44% less weight, and chosen by the maintainer for the
        // Standard pack. The hash is the bench-verified file's,
        // at the same pinned revision that already carried it.
        ModelDownloadCatalog.Entry nano =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        assertNotNull(nano);
        assertEquals("8371a9b6f043166d2775094de78bf070f949959abb5739be247c5300b8deb3b6",
                nano.sha256);
        assertEquals(283_641_920L, nano.sizeBytes);

        // Parakeet is no longer a first-run model, but its pin is a
        // legal one (MODEL_LICENSE.md and the license gate pin the
        // same values), and its catalog entry stays as the
        // downloadable alternative.
        ModelDownloadCatalog.Entry parakeet =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.PARAKEET_V3);
        assertNotNull(parakeet);
        assertEquals("b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181",
                parakeet.sha256);
        assertEquals(485_425_504L, parakeet.sizeBytes);
    }

    @Test
    public void lookupsRoundTripAndRejectUnknowns() {
        for (ModelDownloadCatalog.Entry entry : ModelDownloadCatalog.entries()) {
            assertEquals(entry, ModelDownloadCatalog.forKey(entry.key));
            assertEquals(entry, ModelDownloadCatalog.forFileName(entry.fileName));
        }
        assertNull(ModelDownloadCatalog.forKey(null));
        assertNull(ModelDownloadCatalog.forKey("not-a-model"));
        assertNull(ModelDownloadCatalog.forFileName(null));
        assertNull(ModelDownloadCatalog.forFileName("random.gguf"));
    }

    @Test
    public void onlyAnExactHashMatchMayInstall() {
        String sha = "41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd";
        assertTrue(ModelDownloadCatalog.hashMatches(sha, sha));
        assertTrue(ModelDownloadCatalog.hashMatches(sha, sha.toUpperCase(java.util.Locale.ROOT)));
        assertFalse(ModelDownloadCatalog.hashMatches(sha,
                "41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fc"));
        assertFalse(ModelDownloadCatalog.hashMatches(sha, null));
        assertFalse(ModelDownloadCatalog.hashMatches(null, sha));
        assertFalse(ModelDownloadCatalog.hashMatches(null, null));
    }
}
