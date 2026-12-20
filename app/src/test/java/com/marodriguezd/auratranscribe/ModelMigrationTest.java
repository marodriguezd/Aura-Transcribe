package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelMigrationTest {

    private static final String PARAKEET_V3 = "parakeet-tdt-0.6b-v3-Q4_K_M.gguf";
    private static final String PARAKEET_110M = "parakeet-tdt_ctc-110m-Q8_0.gguf";
    private static final String NANO = "cohere-transcribe-2-nano-q8_0.gguf";
    private static final String NEMOTRON = "nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf";

    private File filesDir;

    @Before
    public void setUp() throws IOException {
        filesDir = Files.createTempDirectory("model-migration").toFile();
        assertTrue(new File(filesDir, ModelAvailability.MODELS_DIR).mkdirs());
    }

    @After
    public void tearDown() {
        deleteRecursively(filesDir);
    }

    private File modelsDir() {
        return new File(filesDir, ModelAvailability.MODELS_DIR);
    }

    private void install(String name) throws IOException {
        assertTrue(new File(modelsDir(), name).createNewFile());
    }

    private void pointAt(String name) {
        MarkerFileHelper.writeStringToFile(filesDir, ModelAvailability.ACTIVE_MODEL_MARKER, name);
    }

    private String activeMarker() {
        return MarkerFileHelper.readStringFromFile(
                filesDir, ModelAvailability.ACTIVE_MODEL_MARKER, "");
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursively(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    // ---- The pure decision -------------------------------------------

    @Test
    public void parakeetWithNanoInstalledResolvesToNano() {
        assertEquals(NANO, ModelMigration.migratedActiveModel(
                PARAKEET_V3, Set.of(PARAKEET_V3, NANO)));
        assertEquals(NANO, ModelMigration.migratedActiveModel(
                PARAKEET_110M, Set.of(PARAKEET_110M, NANO)));
    }

    @Test
    public void parakeetWithoutNanoStaysTheFallback() {
        assertEquals(PARAKEET_V3, ModelMigration.migratedActiveModel(
                PARAKEET_V3, Set.of(PARAKEET_V3)));
    }

    @Test
    public void otherSelectionsAreNeverTouched() {
        assertEquals(NANO, ModelMigration.migratedActiveModel(NANO, Set.of(NANO)));
        assertEquals(NEMOTRON, ModelMigration.migratedActiveModel(
                NEMOTRON, Set.of(NEMOTRON, NANO)));
        assertEquals("imported.gguf", ModelMigration.migratedActiveModel(
                "imported.gguf", Set.of("imported.gguf", NANO)));
        assertEquals("", ModelMigration.migratedActiveModel("", Set.of(NANO)));
        assertNull(ModelMigration.migratedActiveModel(null, Set.of(NANO)));
    }

    // ---- The on-disk run ----------------------------------------------

    @Test
    public void runSwitchesTheMarkerAndKeepsTheOldFile() throws IOException {
        install(PARAKEET_V3);
        install(NANO);
        pointAt(PARAKEET_V3);
        ModelMigration.runIfNeeded(filesDir);
        assertEquals(NANO, activeMarker());
        assertTrue(new File(modelsDir(), PARAKEET_V3).exists());
        // Idempotent: a second run changes nothing.
        ModelMigration.runIfNeeded(filesDir);
        assertEquals(NANO, activeMarker());
    }

    @Test
    public void runWithoutNanoLeavesTheMarkerAlone() throws IOException {
        install(PARAKEET_V3);
        pointAt(PARAKEET_V3);
        ModelMigration.runIfNeeded(filesDir);
        assertEquals(PARAKEET_V3, activeMarker());
    }

    @Test
    public void runWithNoSelectionIsANoOp() {
        ModelMigration.runIfNeeded(filesDir);
        assertEquals("", activeMarker());
    }
}
