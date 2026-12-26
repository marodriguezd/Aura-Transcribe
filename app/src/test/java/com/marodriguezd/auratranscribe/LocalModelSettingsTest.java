package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/**
 * Pure-logic tests for the testable seam of {@link LocalModelSettings}
 * (feat/app-layer-dedup): the presence half of the installed check —
 * a file with the catalog's exact name <em>and</em> exact size is on
 * the phone, the same conservative rule the model packs use. (The
 * verified-install mark half lives in {@code VerifiedInstalls} and
 * needs the file system.) The rest of the class is Android UI glue
 * around the host activity and is not unit-tested.
 */
public class LocalModelSettingsTest {

    private static List<LocalLlmModelStore.ModelEntry> installed(
            LocalLlmModelStore.ModelEntry... entries) {
        return new ArrayList<>(Arrays.asList(entries));
    }

    @Test
    public void exactNameAndSizeCountsAsInstalled() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertTrue(LocalModelSettings.isPresentWithCatalogSize(entry, installed(
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes))));
    }

    @Test
    public void matchCanBeAnywhereInTheList() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertTrue(LocalModelSettings.isPresentWithCatalogSize(entry, installed(
                new LocalLlmModelStore.ModelEntry("other.litertlm", 123L),
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes))));
    }

    @Test
    public void sameNameWithDifferentSizeDoesNotCount() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertFalse(LocalModelSettings.isPresentWithCatalogSize(entry, installed(
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes + 1))));
        assertFalse(LocalModelSettings.isPresentWithCatalogSize(entry, installed(
                new LocalLlmModelStore.ModelEntry(entry.fileName, entry.sizeBytes - 1))));
    }

    @Test
    public void sameSizeWithDifferentNameDoesNotCount() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertFalse(LocalModelSettings.isPresentWithCatalogSize(entry, installed(
                new LocalLlmModelStore.ModelEntry("renamed.litertlm", entry.sizeBytes))));
    }

    @Test
    public void emptyListNeverCounts() {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.entries()[0];
        assertFalse(LocalModelSettings.isPresentWithCatalogSize(entry, installed()));
    }
}
