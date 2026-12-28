package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PromptProfilesTest {

    private File filesDir;

    @Before
    public void setUp() throws IOException {
        filesDir = Files.createTempDirectory("prompt-profiles").toFile();
    }

    @After
    public void tearDown() {
        deleteRecursively(filesDir);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursively(child);
        file.delete();
    }

    private static String repeated(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) sb.append(c);
        return sb.toString();
    }

    @Test
    public void aMultiParagraphPromptSurvivesARoundTrip() {
        String body = "Clean the transcript.\n\n- Keep names.\n- Keep numbers: 42.";
        assertTrue(PromptProfiles.write(filesDir, "Work", body));
        assertEquals(body, PromptProfiles.read(filesDir, "Work"));
    }

    @Test
    public void anOverBoundBodyIsRefusedAtTheStore() {
        // The D3 first-pass witness body: ~5,300 alphabetic
        // characters. Its assembled worst case crosses the local
        // context bound, so the store refuses it and nothing lands
        // on disk.
        String body = repeated('a', 5300);
        assertFalse(PromptProfiles.write(filesDir, "Big", body));
        assertNull(PromptProfiles.read(filesDir, "Big"));
        assertFalse(new File(PromptProfiles.dir(filesDir), "Big").exists());
    }

    @Test
    public void aBodyAtTheBoundIsStoredVerbatim() {
        String body = repeated('a', 5062);
        assertTrue(PromptProfiles.write(filesDir, "Max", body));
        assertEquals(body, PromptProfiles.read(filesDir, "Max"));
    }

    @Test
    public void aBodyRepeatingTheOutputPlaceholderIsRefused() {
        assertFalse(PromptProfiles.write(filesDir, "Echo",
                "${output} ${output} ${output} ${output}"));
    }

    @Test
    public void theDirectoryIsCreatedOnFirstWrite() {
        assertFalse(PromptProfiles.dir(filesDir).exists());
        assertTrue(PromptProfiles.write(filesDir, "First", "body"));
        assertTrue(PromptProfiles.dir(filesDir).isDirectory());
    }

    @Test
    public void userPromptsAreListedSortedAndExcludeReservedIds() {
        assertTrue(PromptProfiles.write(filesDir, "zeta", "z"));
        assertTrue(PromptProfiles.write(filesDir, "Alpha", "a"));
        assertTrue(PromptProfiles.write(filesDir, PromptProfiles.DEFAULT_ID, "not-a-profile"));
        assertEquals(List.of("Alpha", "zeta"), PromptProfiles.customIds(filesDir));
    }

    @Test
    public void leftoverTemporariesAndDirectoriesAreNotPrompts() throws IOException {
        assertTrue(PromptProfiles.write(filesDir, "Real", "r"));
        Files.write(new File(PromptProfiles.dir(filesDir),
                        "Broken" + MarkerFileHelper.TEMP_MARKER + "7-123").toPath(),
                "partial".getBytes(StandardCharsets.UTF_8));
        assertTrue(new File(PromptProfiles.dir(filesDir), "aDir").mkdirs());
        assertEquals(List.of("Real"), PromptProfiles.customIds(filesDir));
    }

    @Test
    public void missingAndUnsafeIdsReadAsNull() {
        assertNull(PromptProfiles.read(filesDir, "nope"));
        assertNull(PromptProfiles.read(filesDir, "../escape"));
        assertNull(PromptProfiles.read(filesDir, "a/b"));
        assertNull(PromptProfiles.read(filesDir, ".."));
        assertNull(PromptProfiles.read(filesDir, ""));
        assertNull(PromptProfiles.read(filesDir, null));
    }

    @Test
    public void writesOutsideTheDirectoryAreRefused() {
        assertFalse(PromptProfiles.write(filesDir, "../escape", "body"));
        assertFalse(PromptProfiles.write(filesDir, "a/b", "body"));
        assertFalse(PromptProfiles.write(filesDir, ".", "body"));
        assertFalse(new File(filesDir.getParentFile(), "escape").exists());
    }

    @Test
    public void anEmptyBodyIsNeverStored() {
        assertFalse(PromptProfiles.write(filesDir, "Empty", "   "));
        assertFalse(PromptProfiles.write(filesDir, "Empty", null));
        assertTrue(PromptProfiles.customIds(filesDir).isEmpty());
    }

    @Test
    public void deleteIsIdempotentAndRefusesUnsafeIds() {
        assertTrue(PromptProfiles.write(filesDir, "Gone", "body"));
        assertTrue(PromptProfiles.delete(filesDir, "Gone"));
        assertFalse(new File(PromptProfiles.dir(filesDir), "Gone").exists());
        assertTrue(PromptProfiles.delete(filesDir, "Gone"));
        assertFalse(PromptProfiles.delete(filesDir, "../escape"));
    }

    @Test
    public void namesAreSanitizedIntoASinglePathSegment() {
        assertEquals("Work notes", PromptProfiles.sanitizeName("  Work   notes "));
        assertEquals("a b", PromptProfiles.sanitizeName("a/b"));
        assertEquals("a b", PromptProfiles.sanitizeName("a\\b"));
        assertEquals("a b", PromptProfiles.sanitizeName("a\nb"));
        assertEquals("Work", PromptProfiles.sanitizeName("Work.tmp"));
        assertEquals("Work", PromptProfiles.sanitizeName("Work.tmp.tmp"));
        assertNull(PromptProfiles.sanitizeName("   "));
        assertNull(PromptProfiles.sanitizeName("."));
        assertNull(PromptProfiles.sanitizeName(".."));
        assertNull(PromptProfiles.sanitizeName(null));
        assertNull(PromptProfiles.sanitizeName(".tmp"));
    }

    @Test
    public void aLongNameIsCapped() {
        String name = PromptProfiles.sanitizeName(repeated('x', 200));
        assertNotNull(name);
        assertEquals(PromptProfiles.MAX_NAME_LENGTH, name.length());
    }

    @Test
    public void theShippedPresetsAreReservedIds() {
        assertTrue(PromptProfiles.isBuiltInId(PromptProfiles.DEFAULT_ID));
        assertTrue(PromptProfiles.isBuiltInId(PromptProfiles.FORMAL_ID));
        assertTrue(PromptProfiles.isBuiltInId(PromptProfiles.CASUAL_ID));
        assertTrue(PromptProfiles.isBuiltInId(PromptProfiles.VERY_CASUAL_ID));
        assertTrue(PromptProfiles.isBuiltInId(PromptProfiles.EXCITED_ID));
        assertFalse(PromptProfiles.isBuiltInId("Work"));
        assertFalse(PromptProfiles.isBuiltInId(null));
    }

    @Test
    public void aFileNamedAfterAPresetIsAnOverrideNotAUserPrompt() {
        assertTrue(PromptProfiles.write(filesDir, PromptProfiles.FORMAL_ID, "edited"));
        assertTrue(PromptProfiles.write(filesDir, PromptProfiles.VERY_CASUAL_ID, "edited"));
        assertTrue(PromptProfiles.write(filesDir, PromptProfiles.EXCITED_ID, "edited"));
        assertEquals("edited", PromptProfiles.read(filesDir, PromptProfiles.FORMAL_ID));
        assertTrue(PromptProfiles.customIds(filesDir).isEmpty());
    }

    @Test
    public void aUniqueIdNeverHandsOutAPresetId() {
        for (String preset : List.of(PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID,
                PromptProfiles.VERY_CASUAL_ID, PromptProfiles.EXCITED_ID)) {
            String unique = PromptProfiles.uniqueId(filesDir, preset);
            assertNotNull(unique);
            assertFalse(unique.equals(preset));
            assertFalse(PromptProfiles.isBuiltInId(unique));
        }
        assertEquals("default (2)", PromptProfiles.uniqueId(filesDir, "default"));
        assertNull(PromptProfiles.uniqueId(filesDir, "   "));
    }

    @Test
    public void aUniqueIdNeverCollidesWithAnExistingPrompt() {
        assertEquals("Work", PromptProfiles.uniqueId(filesDir, "Work"));
        assertTrue(PromptProfiles.write(filesDir, "Work", "body"));
        assertEquals("Work (2)", PromptProfiles.uniqueId(filesDir, "Work"));
        assertTrue(PromptProfiles.write(filesDir, "Work (2)", "body"));
        assertEquals("Work (3)", PromptProfiles.uniqueId(filesDir, "Work"));
    }

    @Test
    public void aUniqueIdKeepsItsSuffixInsideTheLengthCap() {
        String longName = repeated('x', PromptProfiles.MAX_NAME_LENGTH);
        assertTrue(PromptProfiles.write(filesDir, longName, "body"));
        String unique = PromptProfiles.uniqueId(filesDir, longName);
        assertNotNull(unique);
        assertTrue(unique.length() <= PromptProfiles.MAX_NAME_LENGTH);
        assertTrue(unique.endsWith(" (2)"));
        assertFalse(unique.equals(longName));
    }
}
