package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LlmDownloadCatalogTest {

    @Test
    public void theCatalogCarriesExactlyTheFourCompanions() {
        LlmDownloadCatalog.Entry[] entries = LlmDownloadCatalog.entries();
        assertEquals(4, entries.length);
        Set<String> keys = new HashSet<>();
        for (LlmDownloadCatalog.Entry entry : entries) {
            assertTrue("duplicate key " + entry.key, keys.add(entry.key));
        }
        assertTrue(keys.contains(LlmDownloadCatalog.QWEN3_06B));
        assertTrue(keys.contains(LlmDownloadCatalog.QWEN3_17B));
        assertTrue(keys.contains(LlmDownloadCatalog.QWEN3_4B));
        assertTrue(keys.contains(LlmDownloadCatalog.SMOLLM3_3B));
    }

    @Test
    public void everyEntryCarriesAWellFormedPin() {
        Set<String> fileNames = new HashSet<>();
        for (LlmDownloadCatalog.Entry entry : LlmDownloadCatalog.entries()) {
            assertTrue("file name " + entry.fileName, entry.fileName.endsWith(".gguf"));
            assertTrue("duplicate file " + entry.fileName, fileNames.add(entry.fileName));
            assertTrue("sha of " + entry.key, entry.sha256.matches("[0-9a-f]{64}"));
            assertTrue("size of " + entry.key, entry.sizeBytes > 0);
            assertTrue("url of " + entry.key,
                    entry.url.startsWith("https://huggingface.co/"));
            assertTrue("url of " + entry.key,
                    entry.url.matches(".*/resolve/[0-9a-f]{40}/"
                            + java.util.regex.Pattern.quote(entry.fileName)));
        }
    }

    @Test
    public void thePinsMatchTheValuesVerifiedAgainstHuggingFace() {
        // Verified against the Hugging Face API on 2026-12-10 and
        // recorded in MODEL_LICENSE.md; the catalog must never drift.
        // The Qwen3 1.7B pin was re-verified on 2026-12-13, when the
        // entry moved to the UD-IQ2_M quant at the same revision.
        assertPin(LlmDownloadCatalog.QWEN3_06B, "Qwen3-0.6B-Q4_K_M.gguf",
                "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
                396_705_472L);
        assertPin(LlmDownloadCatalog.QWEN3_17B, "Qwen3-1.7B-UD-IQ2_M.gguf",
                "0616ab2f6543a28e119bf3e7a24c5c7686b86b16fae69bea81b457c30506d358",
                708_715_072L);
        assertPin(LlmDownloadCatalog.QWEN3_4B, "Qwen3-4B-Q4_K_M.gguf",
                "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
                2_497_280_256L);
        assertPin(LlmDownloadCatalog.SMOLLM3_3B, "SmolLM3-Q4_K_M.gguf",
                "8334b850b7bd46238c16b0c550df2138f0889bf433809008cc17a8b05761863e",
                1_915_305_312L);
    }

    private static void assertPin(String key, String fileName, String sha256, long sizeBytes) {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.forKey(key);
        assertNotNull(entry);
        assertEquals(fileName, entry.fileName);
        assertEquals(sha256, entry.sha256);
        assertEquals(sizeBytes, entry.sizeBytes);
    }

    @Test
    public void lookupsRoundTripAndRejectUnknowns() {
        for (LlmDownloadCatalog.Entry entry : LlmDownloadCatalog.entries()) {
            assertEquals(entry, LlmDownloadCatalog.forKey(entry.key));
            assertEquals(entry, LlmDownloadCatalog.forFileName(entry.fileName));
        }
        assertNull(LlmDownloadCatalog.forKey(null));
        assertNull(LlmDownloadCatalog.forKey("s1-mini"));
        assertNull(LlmDownloadCatalog.forFileName(null));
        assertNull(LlmDownloadCatalog.forFileName("random.gguf"));
    }

    @Test
    public void noOutOfWaveModelSneaksIntoTheCatalog() {
        // Miguel's wave boundary: no S1-mini, no EuroLLM/Salamandra/Llama.
        for (LlmDownloadCatalog.Entry entry : LlmDownloadCatalog.entries()) {
            String all = (entry.key + " " + entry.fileName + " " + entry.url).toLowerCase();
            assertTrue(all, !all.contains("s1-mini"));
            assertTrue(all, !all.contains("s1_mini"));
            assertTrue(all, !all.contains("superwhisper"));
            assertTrue(all, !all.contains("eurollm"));
            assertTrue(all, !all.contains("salamandra"));
            assertTrue(all, !all.contains("llama"));
        }
    }
}
