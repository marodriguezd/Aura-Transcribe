package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LocalLlmModelStoreTest {

    private File root;
    private LocalLlmModelStore store;

    @Before
    public void setUp() throws IOException {
        root = Files.createTempDirectory("llm-store").toFile();
        store = new LocalLlmModelStore(root);
    }

    @After
    public void tearDown() {
        deleteRecursively(root);
    }

    /** A model payload of the given size: the store judges a
     *  .litertlm file by name and size alone, so the content is
     *  arbitrary past the truncation floor. */
    private static byte[] payload(int totalBytes) {
        return new byte[Math.max(totalBytes, LocalLlmModelStore.MIN_MODEL_BYTES)];
    }

    private static byte[] gguf(int totalBytes) {
        byte[] data = payload(totalBytes);
        data[0] = 'G';
        data[1] = 'G';
        data[2] = 'U';
        data[3] = 'F';
        data[4] = 3;
        return data;
    }

    private static void assertNoTempFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            assertFalse("leftover temp file: " + file.getName(), file.getName().endsWith(".tmp"));
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    @Test
    public void fileNameValidationAcceptsOnlyLiteRtLmNames() {
        assertTrue(LocalLlmModelStore.isValidFileName("Qwen3.5-0.8B_mixed48_h1024.litertlm"));
        assertTrue(LocalLlmModelStore.isValidFileName("Model.LITERTLM"));
        // Since M4 the stage serves .litertlm only: a .gguf name is
        // not a model name any more, under the same bare-name rules
        // (no traversal, no separators, no padding, no temp suffix).
        String[] rejected = {null, "", "   ", ".litertlm", ".gguf",
                "qwen2.5-1.5b-q4_k_m.gguf", "Model_V2.GGUF",
                "../escape.litertlm", "../escape.gguf", "sub/model.litertlm",
                "sub\\model.litertlm", "model.bin", "model.litertlm.tmp",
                "model.gguf.litertlm.bak", " leading.litertlm"};
        for (String name : rejected) {
            assertFalse(String.valueOf(name), LocalLlmModelStore.isValidFileName(name));
        }
    }

    @Test
    public void importAcceptsLiteRtLmOnNameAndSizeAndResolvesAsActive() throws IOException {
        // A .litertlm payload carries no magic the store can check;
        // the import accepts it on name and size alone, and the
        // store then lists, activates and resolves it.
        byte[] payload = new byte[64];
        System.arraycopy("LITERTLM".getBytes(StandardCharsets.US_ASCII), 0, payload, 0, 8);
        ModelImportHelper.ImportResult ok = store.importFromStream(
                new ByteArrayInputStream(payload), "qwen3.5-0.8b.litertlm");
        assertTrue(ok.success);
        assertEquals(64L, ok.bytesCopied);
        assertNoTempFiles(store.getModelsDir());

        List<LocalLlmModelStore.ModelEntry> entries = store.listModels();
        assertEquals(1, entries.size());
        assertEquals("qwen3.5-0.8b.litertlm", entries.get(0).name);

        File stored = new File(store.getModelsDir(), "qwen3.5-0.8b.litertlm");
        assertTrue(LocalLlmModelStore.isValidModelFile(stored));

        assertTrue(store.setActiveModel("qwen3.5-0.8b.litertlm"));
        assertTrue(store.hasValidActiveModel());
        File resolved = store.resolveActiveModelFile();
        assertNotNull(resolved);
        assertEquals("qwen3.5-0.8b.litertlm", resolved.getName());

        // A truncated .litertlm is still rejected by the size floor.
        ModelImportHelper.ImportResult truncated = store.importFromStream(
                new ByteArrayInputStream(new byte[]{1, 2, 3, 4, 5, 6, 7, 8}), "short.litertlm");
        assertFalse(truncated.success);
        assertFalse(new File(store.getModelsDir(), "short.litertlm").exists());
        assertNoTempFiles(store.getModelsDir());
    }

    @Test
    public void importRejectsBadNamesTruncationAndFailingStreams() throws IOException {
        // A .gguf name is rejected at the name gate since M4.
        ModelImportHelper.ImportResult badName = store.importFromStream(new ByteArrayInputStream(
                payload(64)), "bad.gguf");
        assertFalse(badName.success);
        assertFalse(new File(store.getModelsDir(), "bad.gguf").exists());

        ModelImportHelper.ImportResult truncated = store.importFromStream(
                new ByteArrayInputStream(new byte[]{1, 2, 3, 4, 5, 6, 7, 8}), "short.litertlm");
        assertFalse(truncated.success);
        assertFalse(new File(store.getModelsDir(), "short.litertlm").exists());
        assertNoTempFiles(store.getModelsDir());

        InputStream failing = new InputStream() {
            private int count;

            @Override
            public int read() throws IOException {
                if (count++ < 8) return 0x41;
                throw new IOException("simulated disk/read failure");
            }
        };
        assertFalse(store.importFromStream(failing, "broken.litertlm").success);
        assertFalse(new File(store.getModelsDir(), "broken.litertlm").exists());
        assertNoTempFiles(store.getModelsDir());

        ModelImportHelper.ImportResult ok = store.importFromStream(
                new ByteArrayInputStream(payload(64)), "qwen3.5-0.8b.litertlm");
        assertTrue(ok.success);
        assertEquals(64L, ok.bytesCopied);
        assertNoTempFiles(store.getModelsDir());
    }

    @Test
    public void activeSelectionDeletionAndAsrDirectoryIsolation() throws Exception {
        File asrDir = new File(root, "models");
        assertTrue(asrDir.mkdirs());
        File asrModel = new File(asrDir, "nemotron-asr.gguf");
        try (FileOutputStream fos = new FileOutputStream(asrModel)) {
            fos.write(gguf(64));
        }

        assertTrue(store.listModels().isEmpty());
        assertFalse(store.hasValidActiveModel());
        assertNull(store.resolveActiveModelFile());

        assertTrue(store.importFromStream(new ByteArrayInputStream(payload(48)), "b_model.litertlm").success);
        assertTrue(store.importFromStream(new ByteArrayInputStream(payload(32)), "a_model.litertlm").success);

        List<LocalLlmModelStore.ModelEntry> entries = store.listModels();
        assertEquals(2, entries.size());
        assertEquals("a_model.litertlm", entries.get(0).name);
        assertEquals(32L, entries.get(0).sizeBytes);
        assertEquals("b_model.litertlm", entries.get(1).name);

        assertTrue(store.setActiveModel("a_model.litertlm"));
        assertTrue(store.hasValidActiveModel());
        File resolved = store.resolveActiveModelFile();
        assertNotNull(resolved);
        assertEquals("a_model.litertlm", resolved.getName());

        assertTrue(store.deleteModel("a_model.litertlm"));
        assertFalse(store.hasValidActiveModel());
        assertEquals("", store.getActiveModelName());
        assertNull(store.resolveActiveModelFile());
        assertTrue(asrModel.exists());
    }

    @Test
    public void aGgufLeftOnDiskIsInertAndNeverDeleted() throws Exception {
        // M4's promise: a GGUF the user still has in the LLM models
        // directory is not listed, cannot be activated and is left
        // exactly where it was.
        assertTrue(store.getModelsDir().mkdirs());
        File legacy = new File(store.getModelsDir(), "legacy.gguf");
        try (FileOutputStream fos = new FileOutputStream(legacy)) {
            fos.write(gguf(64));
        }

        assertTrue(store.listModels().isEmpty());
        assertFalse(store.setActiveModel("legacy.gguf"));
        assertFalse(store.hasValidActiveModel());
        assertNull(store.resolveActiveModelFile());
        assertTrue(legacy.exists());
    }
}
