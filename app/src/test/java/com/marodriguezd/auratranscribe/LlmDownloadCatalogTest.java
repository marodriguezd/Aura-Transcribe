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
    public void theCatalogCarriesExactlyTheOneCompanion() {
        // Since M4 retired the llama.cpp path, the catalogue holds
        // the LiteRT-LM house companion alone.
        LlmDownloadCatalog.Entry[] entries = LlmDownloadCatalog.entries();
        assertEquals(1, entries.length);
        Set<String> keys = new HashSet<>();
        for (LlmDownloadCatalog.Entry entry : entries) {
            assertTrue("duplicate key " + entry.key, keys.add(entry.key));
        }
        assertTrue(keys.contains(LlmDownloadCatalog.QWEN35_08B));
    }

    @Test
    public void everyEntryCarriesAWellFormedPin() {
        Set<String> fileNames = new HashSet<>();
        for (LlmDownloadCatalog.Entry entry : LlmDownloadCatalog.entries()) {
            assertTrue("file name " + entry.fileName,
                    entry.fileName.endsWith(".litertlm"));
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
        // Verified against the Hugging Face API and recorded in
        // MODEL_LICENSE.md; the catalog must never drift. The
        // Qwen3.5 0.8B pin is the LiteRT-LM migration's house
        // companion (verified 2026-12-25, M1 file): a .litertlm
        // artifact in the mixed48-Hadamard class (mixed int4/int8,
        // fp32 activations) — never a pure-int4 file.
        assertPin(LlmDownloadCatalog.QWEN35_08B, "Qwen3.5-0.8B_mixed48_h1024.litertlm",
                "61c65dbcaa86461184df1b60a82941c5d3e65fb535411d1b2192ccf222e98b35",
                486_539_264L);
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
