package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ModelImportHelperTest {

    private File tempDir;
    private File destFile;
    private File tempFile;

    @Before
    public void setUp() throws IOException {
        tempDir = Files.createTempDirectory("model-import-test").toFile();
        destFile = new File(tempDir, "test_model.gguf");
        tempFile = new File(tempDir, "test_model.gguf.part");
    }

    @After
    public void tearDown() {
        File[] children = tempDir.listFiles();
        if (children != null) {
            for (File child : children) {
                File[] sub = child.listFiles();
                if (sub != null) {
                    for (File s : sub) s.delete();
                }
                child.delete();
            }
        }
        tempDir.delete();
    }

    private static InputStream stream(byte[] data) {
        return new ByteArrayInputStream(data);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] destinationContent() throws IOException {
        return Files.readAllBytes(destFile.toPath());
    }

    @Test
    public void nullAndEmptyStreamsFailWithoutLeavingArtifacts() {
        ModelImportHelper.ImportResult nullStream = ModelImportHelper.copyAndPromote(
                null, destFile, tempFile, 1024L, null);
        assertFalse(nullStream.success);
        assertFalse(destFile.exists());
        assertFalse(tempFile.exists());

        ModelImportHelper.ImportResult empty = ModelImportHelper.copyAndPromote(
                stream(new byte[0]), destFile, tempFile, 0L, null);
        assertFalse(empty.success);
        assertEquals("Imported model file is empty (0 bytes)", empty.errorMessage);
        assertFalse(destFile.exists());
        assertFalse(tempFile.exists());
    }

    @Test
    public void streamFailureMidwayCleansUpTempAndPreservesTheDestination() throws IOException {
        Files.write(destFile.toPath(), bytes("existing_valid_model"));
        InputStream failing = new InputStream() {
            private int count;

            @Override
            public int read() throws IOException {
                if (++count > 256) throw new IOException("Simulated network/stream failure midway");
                return 'A';
            }
        };

        ModelImportHelper.ImportResult result = ModelImportHelper.copyAndPromote(
                failing, destFile, tempFile, 1024L, null);
        assertFalse(result.success);
        assertFalse(tempFile.exists());
        assertArrayEquals(bytes("existing_valid_model"), destinationContent());
    }

    @Test
    public void bothTheReadCapAndTheDeclaredSizeCapReject() {
        ModelImportHelper.ImportResult oversized = ModelImportHelper.copyAndPromote(
                stream(new byte[2048]), destFile, tempFile, -1L, 512L, null);
        assertFalse(oversized.success);
        assertTrue(oversized.errorMessage.contains("exceeds maximum allowed size"));
        assertFalse(tempFile.exists());
        assertFalse(destFile.exists());

        ModelImportHelper.ImportResult declared = ModelImportHelper.copyAndPromote(
                stream(new byte[100]), destFile, tempFile, 1000L, 500L, null);
        assertFalse(declared.success);
        assertTrue(declared.errorMessage.contains("exceeds maximum limit"));
        assertFalse(tempFile.exists());
        assertFalse(destFile.exists());
    }

    @Test
    public void successfulCopyPromotesAtomicallyAndReportsProgress() throws IOException {
        byte[] expected = bytes("GGUF_VALID_MODEL_HEADER_AND_WEIGHTS");
        AtomicLong reported = new AtomicLong();
        ModelImportHelper.ImportResult result = ModelImportHelper.copyAndPromote(
                stream(expected), destFile, tempFile, expected.length,
                (copied, declared) -> reported.set(copied));

        assertTrue(result.success);
        assertEquals(expected.length, result.bytesCopied);
        assertEquals(expected.length, reported.get());
        assertFalse(tempFile.exists());
        assertArrayEquals(expected, destinationContent());
    }

    @Test
    public void misleadingDeclaredSizeNeverBlocksAValidCopy() throws IOException {
        byte[] expected = bytes("TEST_MODEL_DATA");
        assertTrue(ModelImportHelper.copyAndPromote(
                stream(expected), destFile, tempFile, -1L, null).success);
        assertArrayEquals(expected, destinationContent());
        assertTrue(ModelImportHelper.copyAndPromote(
                stream(expected), destFile, tempFile, 1_000_000L, null).success);
        assertArrayEquals(expected, destinationContent());
    }

    @Test
    public void anExistingDestinationIsReplacedOnlyOnSuccess() throws IOException {
        Files.write(destFile.toPath(), bytes("old_model_data"));
        byte[] newModel = bytes("new_model_data_version_2");
        assertTrue(ModelImportHelper.copyAndPromote(
                stream(newModel), destFile, tempFile, newModel.length, null).success);
        assertArrayEquals(newModel, destinationContent());
        assertFalse(tempFile.exists());

        assertTrue(destFile.delete());
        assertTrue(destFile.mkdir());
        File child = new File(destFile, "locked.bin");
        assertTrue(child.createNewFile());
        byte[] imported = bytes("some_model_data");
        ModelImportHelper.ImportResult blocked = ModelImportHelper.copyAndPromote(
                stream(imported), destFile, tempFile, imported.length, null);
        assertFalse(blocked.success);
        assertTrue(blocked.errorMessage.contains("Failed to promote"));
        assertTrue(destFile.isDirectory());
        assertTrue(child.exists());
        assertFalse(tempFile.exists());
    }

    @Test
    public void ggufMagicAcceptsOnlyTheRealHeader() {
        // Moved from LocalLlmModelStoreTest with M4: the magic check
        // serves the ASR import now and lives on the shared helper.
        assertTrue(ModelImportHelper.isValidGgufMagic(new byte[]{'G', 'G', 'U', 'F'}));
        assertTrue(ModelImportHelper.isValidGgufMagic(new byte[]{'G', 'G', 'U', 'F', 3, 0}));
        assertFalse(ModelImportHelper.isValidGgufMagic(null));
        assertFalse(ModelImportHelper.isValidGgufMagic(new byte[]{'G', 'G', 'U'}));
        assertFalse(ModelImportHelper.isValidGgufMagic("gguf".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(ModelImportHelper.isValidGgufMagic("PK\u0003\u0004".getBytes(StandardCharsets.ISO_8859_1)));
    }
}
