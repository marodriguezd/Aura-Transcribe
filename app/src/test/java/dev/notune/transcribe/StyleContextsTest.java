package dev.notune.transcribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StyleContextsTest {

    private File filesDir;
    private StyleContexts contexts;

    @Before
    public void setUp() throws IOException {
        filesDir = Files.createTempDirectory("style-contexts").toFile();
        contexts = new StyleContexts(filesDir);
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

    @Test
    public void rulesRoundTripAndUpdateInPlace() {
        assertTrue(contexts.loadAll().isEmpty());
        assertTrue(contexts.putRule(StyleContexts.PERSONAL, PromptProfiles.CASUAL_ID));
        assertTrue(contexts.putRule(StyleContexts.WORK, PromptProfiles.FORMAL_ID));
        assertTrue(contexts.putRule(StyleContexts.EMAIL, PromptProfiles.FORMAL_ID));
        assertTrue(contexts.putRule(StyleContexts.OTHER, "My notes"));

        Map<String, String> loaded = contexts.loadAll();
        assertEquals(4, loaded.size());
        assertEquals(PromptProfiles.CASUAL_ID, loaded.get(StyleContexts.PERSONAL));
        assertEquals(PromptProfiles.FORMAL_ID, loaded.get(StyleContexts.WORK));
        assertEquals("My notes", loaded.get(StyleContexts.OTHER));

        assertTrue(contexts.putRule(StyleContexts.PERSONAL, PromptProfiles.FORMAL_ID));
        assertEquals(PromptProfiles.FORMAL_ID, contexts.loadAll().get(StyleContexts.PERSONAL));
    }

    @Test
    public void unknownContextsAndProfileIdsAreRejected() {
        assertFalse(contexts.putRule("home", PromptProfiles.FORMAL_ID));
        assertFalse(contexts.putRule(StyleContexts.WORK, "../escape"));
        assertFalse(contexts.putRule(StyleContexts.WORK, "  "));
        assertFalse(contexts.putRule(null, PromptProfiles.FORMAL_ID));
        assertTrue(contexts.loadAll().isEmpty());
    }

    @Test
    public void blankAndMalformedLinesAreIgnored() throws IOException {
        String raw = "\n"
                + "no_equals_sign\n"
                + "=missing_context\n"
                + "work=\n"
                + "home=Formal\n"
                + "work=../escape\r\n"
                + "  email = formal  \n";
        Files.write(new File(filesDir, StyleContexts.FILE_NAME).toPath(),
                raw.getBytes(StandardCharsets.UTF_8));

        Map<String, String> loaded = contexts.loadAll();
        assertEquals(1, loaded.size());
        assertEquals(PromptProfiles.FORMAL_ID, loaded.get(StyleContexts.EMAIL));
    }

    @Test
    public void resolveFallsBackToTheGlobalProfile() {
        Set<String> available = new HashSet<>(Arrays.asList(
                PromptProfiles.DEFAULT_ID, PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID));
        assertEquals(PromptProfiles.DEFAULT_ID,
                contexts.resolveProfileId(StyleContexts.WORK, PromptProfiles.DEFAULT_ID, available));

        contexts.putRule(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        assertEquals(PromptProfiles.FORMAL_ID,
                contexts.resolveProfileId(StyleContexts.WORK, PromptProfiles.DEFAULT_ID, available));
        assertEquals(PromptProfiles.DEFAULT_ID,
                contexts.resolveProfileId(StyleContexts.EMAIL, PromptProfiles.DEFAULT_ID, available));

        contexts.putRule(StyleContexts.EMAIL, "Deleted profile");
        assertEquals(PromptProfiles.DEFAULT_ID,
                contexts.resolveProfileId(StyleContexts.EMAIL, PromptProfiles.DEFAULT_ID, available));
    }

    @Test
    public void removeRuleRestoresTheFallback() {
        contexts.putRule(StyleContexts.PERSONAL, PromptProfiles.CASUAL_ID);
        assertTrue(contexts.removeRule(StyleContexts.PERSONAL));
        assertTrue(contexts.loadAll().isEmpty());
        assertTrue(contexts.removeRule(StyleContexts.PERSONAL));
    }
}
