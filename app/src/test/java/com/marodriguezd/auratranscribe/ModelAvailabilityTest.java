package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelAvailabilityTest {

    private File filesDir;

    @Before
    public void setUp() throws IOException {
        filesDir = Files.createTempDirectory("model-availability").toFile();
        assertTrue(new File(filesDir, ModelAvailability.MODELS_DIR).mkdirs());
    }

    @After
    public void tearDown() {
        deleteRecursively(filesDir);
    }

    private File modelsDir() {
        return new File(filesDir, ModelAvailability.MODELS_DIR);
    }

    private void pointAt(String name) {
        MarkerFileHelper.writeStringToFile(filesDir, ModelAvailability.ACTIVE_MODEL_MARKER, name);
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
    public void onlyAMarkerPointingAtAnExistingFileInsideModelsCounts() throws IOException {
        assertFalse(ModelAvailability.hasImportedModel(null));
        assertFalse(ModelAvailability.hasImportedModel(filesDir));

        pointAt("gone.gguf");
        assertFalse(ModelAvailability.hasImportedModel(filesDir));

        assertTrue(new File(filesDir, "root-level.gguf").createNewFile());
        pointAt("root-level.gguf");
        assertFalse("the engine loads filesDir/models/<name>, never filesDir/<name>",
                ModelAvailability.hasImportedModel(filesDir));

        assertTrue(new File(modelsDir(), "present.gguf").createNewFile());
        pointAt("  present.gguf \n");
        assertTrue(ModelAvailability.hasImportedModel(filesDir));

        pointAt("   ");
        assertFalse(ModelAvailability.hasImportedModel(filesDir));
    }

    @Test
    public void aMissingModelsDirectoryOrANestedModelIsHandled() throws IOException {
        File nested = new File(modelsDir(), "imported");
        assertTrue(nested.mkdirs());
        assertTrue(new File(nested, "nested.gguf").createNewFile());
        pointAt("imported/nested.gguf");
        assertTrue(ModelAvailability.hasImportedModel(filesDir));

        deleteRecursively(modelsDir());
        pointAt("vanished.gguf");
        assertFalse(ModelAvailability.hasImportedModel(filesDir));
    }

    @Test
    public void readinessComesOnlyFromTheImportedModel() throws IOException {
        assertFalse(ModelAvailability.isModelReady(null));
        assertFalse(ModelAvailability.isModelReady(filesDir));

        assertTrue(new File(modelsDir(), "only.gguf").createNewFile());
        pointAt("only.gguf");
        assertTrue(ModelAvailability.isModelReady(filesDir));
    }

    @Test
    public void theDisplayNameIsTheCatalogNameOfTheActiveFile() throws IOException {
        assertNull(ModelAvailability.activeModelDisplayName(null));
        assertNull(ModelAvailability.activeModelDisplayName(filesDir));

        ModelDownloadCatalog.Entry parakeet =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.PARAKEET_V3);
        assertTrue(new File(modelsDir(), parakeet.fileName).createNewFile());
        pointAt(parakeet.fileName);
        assertEquals(parakeet.displayName,
                ModelAvailability.activeModelDisplayName(filesDir));
        assertEquals("Parakeet TDT 0.6B v3 Q4",
                ModelAvailability.activeModelDisplayName(filesDir));
    }

    @Test
    public void anUnnameableActiveFileResolvesToNoName() throws IOException {
        // A file the catalog does not carry (an imported model) is
        // ready but has no catalog name: null, never the file name.
        assertTrue(new File(modelsDir(), "imported-custom.gguf").createNewFile());
        pointAt("imported-custom.gguf");
        assertTrue(ModelAvailability.isModelReady(filesDir));
        assertNull(ModelAvailability.activeModelDisplayName(filesDir));

        // A catalog file the marker names but that is gone from
        // disk is not named either.
        ModelDownloadCatalog.Entry nemotron =
                ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON);
        pointAt(nemotron.fileName);
        assertNull(ModelAvailability.activeModelDisplayName(filesDir));
    }
}
