package dev.notune.transcribe;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-JVM tests for {@link LocalLlmModelStore}: GGUF magic/header validation,
 * path-traversal rejection, atomic import & .tmp cleanup, active selection,
 * deletion, and isolation from ASR {@code filesDir/models/}.
 */
public class LocalLlmModelStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] validGgufPayload(int totalBytes) {
        int size = Math.max(totalBytes, LocalLlmModelStore.MIN_GGUF_BYTES);
        byte[] data = new byte[size];
        data[0] = 'G';
        data[1] = 'G';
        data[2] = 'U';
        data[3] = 'F';
        data[4] = 3; // version 3
        return data;
    }

    @Test
    public void ggufMagicValidationAcceptsOnlyGgufBytes() {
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

        assertFalse(LocalLlmModelStore.isValidFileName(null));
        assertFalse(LocalLlmModelStore.isValidFileName(""));
        assertFalse(LocalLlmModelStore.isValidFileName("   "));
        assertFalse(LocalLlmModelStore.isValidFileName(".gguf"));
        assertFalse(LocalLlmModelStore.isValidFileName("../escape.gguf"));
        assertFalse(LocalLlmModelStore.isValidFileName("sub/model.gguf"));
        assertFalse(LocalLlmModelStore.isValidFileName("sub\\model.gguf"));
        assertFalse(LocalLlmModelStore.isValidFileName("model.bin"));
        assertFalse(LocalLlmModelStore.isValidFileName("model.gguf.tmp"));
        assertFalse(LocalLlmModelStore.isValidFileName(" leading.gguf"));
    }

    @Test
    public void atomicImportValidatesHeaderAndCleansUpTempOnFailure() throws Exception {
        File filesDir = tmp.newFolder("files");
        LocalLlmModelStore store = new LocalLlmModelStore(filesDir);

        // Bad magic rejected before writing final file.
        ModelImportHelper.ImportResult badMagic = store.importFromStream(
                new ByteArrayInputStream("NOT_A_GGUF_HEADER_AT_ALL_123456".getBytes(StandardCharsets.US_ASCII)),
                "bad.gguf");
        assertFalse(badMagic.success);
        assertFalse(new File(store.getModelsDir(), "bad.gguf").exists());

        // Truncated GGUF (< MIN_GGUF_BYTES) rejected and .tmp cleaned up.
        ModelImportHelper.ImportResult truncated = store.importFromStream(
                new ByteArrayInputStream(new byte[]{'G', 'G', 'U', 'F', 3, 0, 0, 0}),
                "short.gguf");
        assertFalse(truncated.success);
        assertFalse(new File(store.getModelsDir(), "short.gguf").exists());
        assertNoTempFiles(store.getModelsDir());

        // IO failure mid-stream cleans up .tmp cleanly.
        InputStream failingStream = new InputStream() {
            private int count = 0;
            private final byte[] header = new byte[]{'G', 'G', 'U', 'F'};

            @Override
            public int read() throws IOException {
                if (count < 4) {
                    return header[count++] & 0xFF;
                }
                throw new IOException("simulated disk/read failure");
            }
        };
        ModelImportHelper.ImportResult ioFail = store.importFromStream(failingStream, "broken.gguf");
        assertFalse(ioFail.success);
        assertFalse(new File(store.getModelsDir(), "broken.gguf").exists());
        assertNoTempFiles(store.getModelsDir());

        // Valid GGUF succeeds cleanly.
        byte[] valid = validGgufPayload(64);
        ModelImportHelper.ImportResult ok = store.importFromStream(
                new ByteArrayInputStream(valid), "qwen-1.5b.gguf");
        assertTrue(ok.success);
        assertEquals(64L, ok.bytesCopied);
        assertTrue(LocalLlmModelStore.isValidGgufHeader(
                new File(store.getModelsDir(), "qwen-1.5b.gguf")));
        assertNoTempFiles(store.getModelsDir());
    }

    @Test
    public void activeModelSelectionDeletionAndAsrDirectoryIsolation() throws Exception {
        File filesDir = tmp.newFolder("files_iso");
        // Seed an ASR model inside filesDir/models/ to prove complete isolation.
        File asrDir = new File(filesDir, "models");
        assertTrue(asrDir.mkdirs());
        File asrModel = new File(asrDir, "nemotron-asr.gguf");
        try (FileOutputStream fos = new FileOutputStream(asrModel)) {
            fos.write(validGgufPayload(64));
        }

        LocalLlmModelStore store = new LocalLlmModelStore(filesDir);
        assertTrue("ASR directory models must not appear in LLM list",
                store.listModels().isEmpty());
        assertFalse(store.hasValidActiveModel());
        assertNull(store.resolveActiveModelFile());

        // Import two LLM models.
        assertTrue(store.importFromStream(
                new ByteArrayInputStream(validGgufPayload(48)), "b_model.gguf").success);
        assertTrue(store.importFromStream(
                new ByteArrayInputStream(validGgufPayload(32)), "a_model.gguf").success);

        List<LocalLlmModelStore.ModelEntry> entries = store.listModels();
        assertEquals(2, entries.size());
        assertEquals("a_model.gguf", entries.get(0).name);
        assertEquals(32L, entries.get(0).sizeBytes);
        assertEquals("b_model.gguf", entries.get(1).name);

        // Select active model.
        assertTrue(store.setActiveModel("a_model.gguf"));
        assertTrue(store.hasValidActiveModel());
        File resolved = store.resolveActiveModelFile();
        assertNotNull(resolved);
        assertEquals("a_model.gguf", resolved.getName());

        // Deleting active model clears pp_local_model marker and leaves ASR model untouched.
        assertTrue(store.deleteModel("a_model.gguf"));
        assertFalse(store.hasValidActiveModel());
        assertEquals("", store.getActiveModelName());
        assertNull(store.resolveActiveModelFile());
        assertTrue("ASR model must remain untouched", asrModel.exists());
    }

    private static void assertNoTempFiles(File dir) {
        if (!dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            assertFalse("leftover temp file: " + f.getName(), f.getName().endsWith(".tmp"));
        }
    }
}
