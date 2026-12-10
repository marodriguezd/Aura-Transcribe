package dev.notune.transcribe;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/**
 * Pure-logic tests for the testable seam of {@link LocalModelSettings}
 * (feat/app-layer-dedup): a catalog companion counts as installed in
 * its verified form only when a file with the catalog's exact name
 * <em>and</em> exact size is present — the same conservative rule the
 * model packs use. The rest of the class is Android UI glue around the
 * host activity and is not unit-tested.
 */
public class LocalModelSettingsTest {

    private static List<LocalLlmModelStore.ModelEntry> installed(
            LocalLlmModelStore.ModelEntry... entries) {
        return new ArrayList<>(Arrays.asList(entries));
    }

    @Test
    public void exactNameAndSizeCountsAsInstalled() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertTrue(LocalModelSettings.isInstalledVerified(entry, installed(
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes))));
    }

    @Test
    public void matchCanBeAnywhereInTheList() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[1];
        assertTrue(LocalModelSettings.isInstalledVerified(entry, installed(
                new LocalLlmModelStore.ModelEntry("other.gguf", 123L),
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes))));
    }

    @Test
    public void sameNameWithDifferentSizeDoesNotCount() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertFalse(LocalModelSettings.isInstalledVerified(entry, installed(
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes + 1))));
        assertFalse(LocalModelSettings.isInstalledVerified(entry, installed(
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes - 1))));
    }

    @Test
    public void sameSizeWithDifferentNameDoesNotCount() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertFalse(LocalModelSettings.isInstalledVerified(entry, installed(
                new LocalLlmModelStore.ModelEntry("renamed.gguf", entry.sizeBytes))));
    }

    @Test
    public void emptyListNeverCounts() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertFalse(LocalModelSettings.isInstalledVerified(entry, installed()));
    }
}
