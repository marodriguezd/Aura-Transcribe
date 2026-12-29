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
        assertEquals("b94545b313b3223fda7b2857a52681da813935c2127643d1e9ff0c23d988089c",
                nemotron.sha256);
        assertEquals(751_094_240L, nemotron.sizeBytes);

        // The Nano is the other first-run model since the 1.3.10
        // migration. Since the 2026-12-28 quantization bench (16
        // variants measured on the A059) its catalog artifact is
        // the cstr q8_0 file: the same error as the model's F16
        // reference on the measured corpus and the fastest Cohere
        // variant with a fully measured long leg, chosen by the
        // maintainer over the mixed q8_0-dec-q4_k and the previous
        // q4_k. The hash is the bench-verified file's, at the
        // same pinned revision that already carried it.
        ModelDownloadCatalog.Entry nano =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE);
        assertNotNull(nano);
        assertEquals("190d17c4cc5eb57cea55d4b8dae41ec1c033c6f7e8a7bd1efcd526d0cc4e9037",
                nano.sha256);
        assertEquals(504_498_240L, nano.sizeBytes);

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
        String sha = "b94545b313b3223fda7b2857a52681da813935c2127643d1e9ff0c23d988089c";
        assertTrue(ModelDownloadCatalog.hashMatches(sha, sha));
        assertTrue(ModelDownloadCatalog.hashMatches(sha, sha.toUpperCase(java.util.Locale.ROOT)));
        assertFalse(ModelDownloadCatalog.hashMatches(sha,
                "b94545b313b3223fda7b2857a52681da813935c2127643d1e9ff0c23d988089d"));
        assertFalse(ModelDownloadCatalog.hashMatches(sha, null));
        assertFalse(ModelDownloadCatalog.hashMatches(null, sha));
        assertFalse(ModelDownloadCatalog.hashMatches(null, null));
    }
}
