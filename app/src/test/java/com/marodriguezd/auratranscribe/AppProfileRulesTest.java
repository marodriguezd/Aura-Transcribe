package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppProfileRulesTest {

    private File filesDir;
    private AppProfileRules rules;

    @Before
    public void setUp() throws IOException {
        filesDir = Files.createTempDirectory("app-profile-rules").toFile();
        rules = new AppProfileRules(filesDir);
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

    private File markerFile() {
        return new File(filesDir, AppProfileRules.FILE_NAME);
    }

    @Test
    public void rulesRoundTripAndUpdateInPlace() {
        assertTrue(rules.loadAll().isEmpty());
        assertTrue(rules.putRule("com.whatsapp", "Casual"));
        assertTrue(rules.putRule("com.google.android.gm", "Work email"));
        assertTrue(rules.putRule("com.termux", PromptProfiles.DEFAULT_ID));

        Map<String, String> loaded = rules.loadAll();
        assertEquals(3, loaded.size());
        assertEquals("Casual", loaded.get("com.whatsapp"));
        assertEquals("Work email", loaded.get("com.google.android.gm"));
        assertEquals(PromptProfiles.DEFAULT_ID, loaded.get("com.termux"));

        assertTrue(rules.putRule("com.whatsapp", "Formal"));
        assertEquals("Formal", rules.loadAll().get("com.whatsapp"));
    }

    @Test
    public void blankAndMalformedLinesAreIgnored() throws IOException {
        String raw = "\n"
                + "   \n"
                + "no_equals_sign\n"
                + "=missing_package\n"
                + "com.missing.value=\n"
                + "com.bad space=Work\n"
                + "com.bad.profile=../escape\n"
                + "com.valid.one=Work notes\r\n"
                + "  com.valid.two = Casual  \n";
        Files.write(markerFile().toPath(), raw.getBytes(StandardCharsets.UTF_8));

        Map<String, String> loaded = rules.loadAll();
        assertEquals(2, loaded.size());
        assertEquals("Work notes", loaded.get("com.valid.one"));
        assertEquals("Casual", loaded.get("com.valid.two"));
    }

    @Test
    public void invalidPackageNamesAndProfileIdsAreRefused() {
        assertFalse(rules.putRule(null, "Work"));
        assertFalse(rules.putRule("", "Work"));
        assertFalse(rules.putRule("   ", "Work"));
        assertFalse(rules.putRule("com.has space", "Work"));
        assertFalse(rules.putRule("com.has=equals", "Work"));
        assertFalse(rules.putRule("com.has\nnewline", "Work"));
        assertFalse(rules.putRule("com.has\rcarriage", "Work"));
        assertFalse(rules.putRule("com/slash", "Work"));
        assertFalse(rules.putRule(".", "Work"));
        assertFalse(rules.putRule("..", "Work"));

        StringBuilder tooLong = new StringBuilder();
        for (int i = 0; i <= AppProfileRules.MAX_PACKAGE_LENGTH; i++) tooLong.append('a');
        assertFalse(rules.putRule(tooLong.toString(), "Work"));

        assertFalse(rules.putRule("com.example.app", null));
        assertFalse(rules.putRule("com.example.app", ""));
        assertFalse(rules.putRule("com.example.app", "../escape"));
        assertFalse(rules.putRule("com.example.app", "a/b"));
        assertFalse(rules.putRule("com.example.app", "a\\b"));
        assertFalse(rules.putRule("com.example.app", "Work\nEvil"));
        assertFalse(rules.putRule("com.example.app", "  Leading"));

        assertTrue(rules.loadAll().isEmpty());
    }

    @Test
    public void removingTheLastRuleRemovesTheMarkerFile() {
        assertTrue(rules.putRule("com.whatsapp", "Casual"));
        assertTrue(markerFile().exists());

        assertTrue(rules.removeRule("com.whatsapp"));
        assertTrue(rules.loadAll().isEmpty());
        assertFalse(markerFile().exists());

        assertTrue(rules.removeRule("com.whatsapp"));
        assertFalse(rules.removeRule("bad pkg"));
    }

    @Test
    public void resolutionAppliesRulesAndFallsBackCleanly() {
        assertTrue(rules.putRule("com.whatsapp", "Casual"));
        assertTrue(rules.putRule("com.google.android.gm", "DeletedProfile"));
        assertTrue(rules.putRule("com.termux", PromptProfiles.DEFAULT_ID));

        Set<String> available = Set.of("Casual", "Work");
        assertEquals("Casual", rules.resolveProfileId("com.whatsapp", "Work", available));
        assertEquals("Work", rules.resolveProfileId("com.unmapped.app", "Work", available));
        assertEquals("Work", rules.resolveProfileId("", "Work", available));
        assertEquals("Work", rules.resolveProfileId(null, "Work", available));
        assertEquals("Work", rules.resolveProfileId("com.google.android.gm", "Work", available));
        assertEquals(PromptProfiles.DEFAULT_ID,
                rules.resolveProfileId("com.termux", "Work", available));

        assertEquals("Work", AppProfileRules.resolveProfileId(null, "com.whatsapp", "Work", available));
        assertEquals("Work", AppProfileRules.resolveProfileId(Map.of(), "com.whatsapp", "Work", available));
        assertEquals("Work",
                AppProfileRules.resolveProfileId(Map.of("com.whatsapp", "Casual"),
                        "com.whatsapp", "Work", null));
        assertEquals("Casual",
                AppProfileRules.resolveProfileId(Map.of("com.whatsapp", "Casual"),
                        "com.whatsapp", "Work", Set.of("Casual")));
    }

    @Test
    public void slackRuleResolvesUnderItsRealLowercasePackage() {
        // The add-rule suggestions once offered "com.Slack"; a rule
        // saved from that suggestion could never fire, because the
        // system reports the package as com.slack and resolution is
        // an exact lookup. The suggestion now carries the real id.
        assertTrue(rules.putRule("com.slack", "Work"));
        Set<String> available = Set.of("Casual", "Work");
        assertEquals("Work", rules.resolveProfileId("com.slack", "Casual", available));
    }

    @Test
    public void pruningRemovesDanglingRulesAndKeepsValidOnes() {
        assertTrue(rules.putRule("com.whatsapp", "Casual"));
        assertTrue(rules.putRule("com.google.android.gm", "DeletedProfile"));
        assertTrue(rules.putRule("com.slack", "AlsoDeleted"));
        assertTrue(rules.putRule("com.termux", PromptProfiles.DEFAULT_ID));

        assertEquals(2, rules.pruneMissingProfiles(Set.of("Casual")));
        Map<String, String> remaining = rules.loadAll();
        assertEquals(2, remaining.size());
        assertEquals("Casual", remaining.get("com.whatsapp"));
        assertEquals(PromptProfiles.DEFAULT_ID, remaining.get("com.termux"));
        assertEquals(0, rules.pruneMissingProfiles(Set.of("Casual")));
    }
}
