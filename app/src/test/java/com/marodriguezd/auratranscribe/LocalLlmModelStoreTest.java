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

    private static byte[] gguf(int totalBytes) {
        byte[] data = new byte[Math.max(totalBytes, LocalLlmModelStore.MIN_GGUF_BYTES)];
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
    public void ggufMagicAcceptsOnlyTheRealHeader() {
        assertTrue(LocalLlmModelStore.isValidGgufMagic(new byte[]{'G', 'G', 'U', 'F'}));
        assertTrue(LocalLlmModelStore.isValidGgufMagic(new byte[]{'G', 'G', 'U', 'F', 3, 0}));
        assertFalse(LocalLlmModelStore.isValidGgufMagic(null));
        assertFalse(LocalLlmModelStore.isValidGgufMagic(new byte[]{'G', 'G', 'U'}));
        assertFalse(LocalLlmModelStore.isValidGgufMagic("gguf".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(LocalLlmModelStore.isValidGgufMagic("PK\u0003\u0004".getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    public void fileNameValidationRejectsTraversalAndNonGguf() {
        assertTrue(LocalLlmModelStore.isValidFileName("qwen2.5-1.5b-q4_k_m.gguf"));
        assertTrue(LocalLlmModelStore.isValidFileName("Model_V2.GGUF"));
        String[] rejected = {null, "", "   ", ".gguf", "../escape.gguf", "sub/model.gguf",
                "sub\\model.gguf", "model.bin", "model.gguf.tmp", " leading.gguf"};
        for (String name : rejected) {
            assertFalse(String.valueOf(name), LocalLlmModelStore.isValidFileName(name));
        }
    }

    @Test
    public void fileNameValidationAcceptsLiteRtLmNames() {
        // The router's second format (piece M3): .litertlm names are
        // storable under the same bare-name rules as .gguf ones.
        assertTrue(LocalLlmModelStore.isValidFileName("Qwen3.5-0.8B_mixed48_h1024.litertlm"));
        assertTrue(LocalLlmModelStore.isValidFileName("Model.LITERTLM"));
        String[] rejected = {".litertlm", "../escape.litertlm", "sub/model.litertlm",
                "model.litertlm.tmp", "model.gguf.litertlm.bak"};
        for (String name : rejected) {
            assertFalse(String.valueOf(name), LocalLlmModelStore.isValidFileName(name));
        }
    }

    @Test
    public void liteRtImportSkipsTheGgufMagicAndResolvesAsActive() throws IOException {
        // A .litertlm payload does not start with the GGUF magic;
        // the import accepts it on name and size alone, and the
        // store then lists, activates and resolves it like a GGUF.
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
        assertFalse(LocalLlmModelStore.isValidGgufHeader(stored));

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
    public void importValidatesTheHeaderAndNeverLeavesTempFiles() throws IOException {
        ModelImportHelper.ImportResult badMagic = store.importFromStream(new ByteArrayInputStream(
                "NOT_A_GGUF_HEADER_AT_ALL_123456".getBytes(StandardCharsets.US_ASCII)), "bad.gguf");
        assertFalse(badMagic.success);
        assertFalse(new File(store.getModelsDir(), "bad.gguf").exists());

        ModelImportHelper.ImportResult truncated = store.importFromStream(
                new ByteArrayInputStream(new byte[]{'G', 'G', 'U', 'F', 3, 0, 0, 0}), "short.gguf");
        assertFalse(truncated.success);
        assertFalse(new File(store.getModelsDir(), "short.gguf").exists());
        assertNoTempFiles(store.getModelsDir());

        InputStream failing = new InputStream() {
            private final byte[] header = {'G', 'G', 'U', 'F'};
            private int count;

            @Override
            public int read() throws IOException {
                if (count < header.length) return header[count++] & 0xFF;
                throw new IOException("simulated disk/read failure");
            }
        };
        assertFalse(store.importFromStream(failing, "broken.gguf").success);
        assertFalse(new File(store.getModelsDir(), "broken.gguf").exists());
        assertNoTempFiles(store.getModelsDir());

        byte[] valid = gguf(64);
        ModelImportHelper.ImportResult ok = store.importFromStream(
                new ByteArrayInputStream(valid), "qwen-1.5b.gguf");
        assertTrue(ok.success);
        assertEquals(64L, ok.bytesCopied);
        assertTrue(LocalLlmModelStore.isValidGgufHeader(new File(store.getModelsDir(), "qwen-1.5b.gguf")));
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

        assertTrue(store.importFromStream(new ByteArrayInputStream(gguf(48)), "b_model.gguf").success);
        assertTrue(store.importFromStream(new ByteArrayInputStream(gguf(32)), "a_model.gguf").success);

        List<LocalLlmModelStore.ModelEntry> entries = store.listModels();
        assertEquals(2, entries.size());
        assertEquals("a_model.gguf", entries.get(0).name);
        assertEquals(32L, entries.get(0).sizeBytes);
        assertEquals("b_model.gguf", entries.get(1).name);

        assertTrue(store.setActiveModel("a_model.gguf"));
        assertTrue(store.hasValidActiveModel());
        File resolved = store.resolveActiveModelFile();
        assertNotNull(resolved);
        assertEquals("a_model.gguf", resolved.getName());

        assertTrue(store.deleteModel("a_model.gguf"));
        assertFalse(store.hasValidActiveModel());
        assertEquals("", store.getActiveModelName());
        assertNull(store.resolveActiveModelFile());
        assertTrue(asrModel.exists());
    }
}
