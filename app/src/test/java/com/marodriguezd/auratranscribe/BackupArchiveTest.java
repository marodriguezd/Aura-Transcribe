package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class BackupArchiveTest {

    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = Files.createTempDirectory("backup").toFile();
    }

    @After
    public void tearDown() {
        deleteRecursively(dir);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    private void writeMarker(String name, String content) throws IOException {
        Files.write(new File(dir, name).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private String readMarker(String name) throws IOException {
        File file = new File(dir, name);
        if (!file.isFile()) return null;
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void exportImportRoundTripsWordsCandidatesSettingsAndPrompts() throws Exception {
        writeMarker(MarkerStore.CUSTOM_WORDS, "Kubernetes\n# a comment\nMarodriguezd");
        writeMarker(MarkerStore.CUSTOM_WORDS_CANDIDATES, "Kubernets=1");
        writeMarker(MarkerStore.MODEL_LANGUAGE, "es");
        writeMarker(MarkerStore.PAUSE_AUDIO, "");
        writeMarker(MarkerStore.PP_PROMPT_PROFILE, "formal");
        PromptProfiles.write(dir, "my-profile", "Rewrite politely: ${output}");

        String json = BackupArchive.exportJson(dir, 123_456L);
        BackupArchive.Data data = BackupArchive.parse(json);

        assertEquals(2, data.words.size());
        assertTrue(data.words.contains("Kubernetes"));
        assertTrue(data.words.contains("Marodriguezd"));
        assertEquals(Integer.valueOf(1), data.candidates.get("Kubernets"));
        assertEquals("es", data.settings.get(MarkerStore.MODEL_LANGUAGE));
        assertEquals("", data.settings.get(MarkerStore.PAUSE_AUDIO));
        assertEquals("Rewrite politely: ${output}", data.prompts.get("my-profile"));

        File restored = Files.createTempDirectory("backup-restored").toFile();
        try {
            BackupArchive.apply(restored, data);
            assertEquals("Kubernetes\nMarodriguezd", readMarkerFrom(restored, MarkerStore.CUSTOM_WORDS));
            assertEquals("Kubernets=1", readMarkerFrom(restored, MarkerStore.CUSTOM_WORDS_CANDIDATES));
            assertEquals("es", readMarkerFrom(restored, MarkerStore.MODEL_LANGUAGE));
            assertTrue(new File(restored, MarkerStore.PAUSE_AUDIO).isFile());
            assertEquals("Rewrite politely: ${output}",
                    PromptProfiles.read(restored, "my-profile"));
        } finally {
            deleteRecursively(restored);
        }
    }

    private String readMarkerFrom(File filesDir, String name) throws IOException {
        File file = new File(filesDir, name);
        if (!file.isFile()) return null;
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void credentialsAndTransientStateAreNeverExported() throws Exception {
        writeMarker(MarkerStore.PP_API_KEY_ENC, "v1:secret");
        writeMarker(MarkerStore.PP_API_KEY_LEGACY, "sk-secret");
        writeMarker(MarkerStore.MIGRATION_SENTINEL, "1");
        writeMarker(MarkerStore.FLOATING_SNOOZED, "999999");
        writeMarker(MarkerStore.FLOATING_BUBBLE_POS, "10,20");
        writeMarker(MarkerStore.DICTATION_HISTORY, "1\tAAAA");
        writeMarker(MarkerStore.MODEL_LANGUAGE, "en");

        BackupArchive.Data data = BackupArchive.parse(BackupArchive.exportJson(dir, 0L));
        assertEquals(1, data.settings.size());
        assertEquals("en", data.settings.get(MarkerStore.MODEL_LANGUAGE));
    }

    @Test
    public void craftedFileCannotSmuggleCredentialsOrUnknownMarkers() throws Exception {
        String json = "{\"app\":\"aura-transcribe\",\"version\":1,\"settings\":{"
                + "\"pp_api_key_enc\":\"v1:evil\","
                + "\"not_a_marker\":\"x\","
                + "\"model_language\":\"de\"}}";
        BackupArchive.Data data = BackupArchive.parse(json);
        assertEquals(1, data.settings.size());
        assertEquals("de", data.settings.get(MarkerStore.MODEL_LANGUAGE));

        BackupArchive.apply(dir, data);
        assertFalse(new File(dir, MarkerStore.PP_API_KEY_ENC).exists());
        assertFalse(new File(dir, "not_a_marker").exists());
        assertEquals("de", readMarker(MarkerStore.MODEL_LANGUAGE));
    }

    @Test
    public void missingOrUnsupportedVersionIsRejected() {
        assertInvalid("{\"app\":\"aura-transcribe\"}");
        assertInvalid("{\"app\":\"aura-transcribe\",\"version\":2}");
        assertInvalid("{\"app\":\"aura-transcribe\",\"version\":\"1\"}");
        assertInvalid("{\"app\":\"other-app\",\"version\":1}");
    }

    @Test
    public void malformedDocumentsAreRejected() {
        assertInvalid(null);
        assertInvalid("");
        assertInvalid("not json");
        assertInvalid("[1,2,3]");
        assertInvalid("{\"version\":1,\"dictionary\":{\"words\":[42]}}");
        assertInvalid("{\"version\":1,\"dictionary\":{\"candidates\":{\"word\":\"one\"}}}");
        assertInvalid("{\"version\":1,\"settings\":{\"model_language\":5}}");
        assertInvalid("{\"version\":1,\"settings\":[1,2]}");
        assertInvalid("{\"version\":1,\"prompts\":{\"my-profile\":7}}");
    }

    @Test
    public void anOverBoundPromptBodyIsRejected() {
        // A prompt body the store would refuse (over the local
        // context bound) fails the import validation loudly instead
        // of being dropped silently when the backup is applied.
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 5300; i++) body.append('a');
        assertInvalid("{\"version\":1,\"prompts\":{\"big\":\"" + body + "\"}}");
    }

    private void assertInvalid(String json) {
        try {
            BackupArchive.parse(json);
            fail("expected BackupFormatException for: " + json);
        } catch (BackupArchive.BackupFormatException expected) {
            // expected
        }
    }

    @Test
    public void unknownKeysAreIgnoredAtEveryLevel() throws Exception {
        String json = "{\"version\":1,\"future_section\":{\"x\":1},"
                + "\"dictionary\":{\"words\":[\"hola\"],\"future\":true},"
                + "\"settings\":{\"model_language\":\"fr\",\"future_marker\":\"y\"}}";
        BackupArchive.Data data = BackupArchive.parse(json);
        assertEquals(1, data.words.size());
        assertEquals("hola", data.words.get(0));
        assertEquals("fr", data.settings.get(MarkerStore.MODEL_LANGUAGE));
        assertEquals(1, data.settings.size());
    }

    @Test
    public void absentDictionarySectionLeavesTheDictionaryUntouched() throws Exception {
        writeMarker(MarkerStore.CUSTOM_WORDS, "precious");
        BackupArchive.Data data = BackupArchive.parse(
                "{\"version\":1,\"settings\":{\"model_language\":\"it\"}}");
        assertFalse(data.hasDictionary);
        BackupArchive.apply(dir, data);
        assertEquals("precious", readMarker(MarkerStore.CUSTOM_WORDS));
        assertEquals("it", readMarker(MarkerStore.MODEL_LANGUAGE));
    }

    @Test
    public void presentEmptyDictionaryReplacesWithEmpty() throws Exception {
        writeMarker(MarkerStore.CUSTOM_WORDS, "old");
        writeMarker(MarkerStore.CUSTOM_WORDS_CANDIDATES, "old=1");
        BackupArchive.Data data = BackupArchive.parse(
                "{\"version\":1,\"dictionary\":{\"words\":[],\"candidates\":{}}}");
        assertTrue(data.hasDictionary);
        BackupArchive.apply(dir, data);
        assertFalse(new File(dir, MarkerStore.CUSTOM_WORDS).exists());
        assertFalse(new File(dir, MarkerStore.CUSTOM_WORDS_CANDIDATES).exists());
    }

    @Test
    public void duplicateAndBlankWordsAreCleanedOnParse() throws Exception {
        BackupArchive.Data data = BackupArchive.parse(
                "{\"version\":1,\"dictionary\":{\"words\":[\" one \",\"one\",\"\",\"two\"]}}");
        assertEquals(2, data.words.size());
        assertEquals("one", data.words.get(0));
        assertEquals("two", data.words.get(1));
    }

    @Test
    public void unsafeOrBuiltInPromptIdsAreDropped() throws Exception {
        BackupArchive.Data data = BackupArchive.parse(
                "{\"version\":1,\"prompts\":{\"../escape\":\"x\",\"formal\":\"y\","
                        + "\"good-id\":\"z\"}}");
        Map<String, String> prompts = data.prompts;
        assertEquals(1, prompts.size());
        assertEquals("z", prompts.get("good-id"));
    }

    @Test
    public void promptIdsWithSpacesSurviveTheRoundTrip() throws Exception {
        // Real profile ids are the sanitized profile names, spaces and
        // parentheses included (PromptProfiles.uniqueId).
        PromptProfiles.write(dir, "My Prompt (2)", "Body with spaces");
        BackupArchive.Data data = BackupArchive.parse(BackupArchive.exportJson(dir, 0L));
        assertEquals("Body with spaces", data.prompts.get("My Prompt (2)"));
    }

    @Test
    public void settingsNotMentionedByTheFileAreLeftUntouched() throws Exception {
        writeMarker(MarkerStore.MODEL_LANGUAGE, "es");
        writeMarker(MarkerStore.AUTO_STOP, "");
        BackupArchive.Data data = BackupArchive.parse(
                "{\"version\":1,\"settings\":{\"model_language\":\"de\"}}");
        BackupArchive.apply(dir, data);
        assertEquals("de", readMarker(MarkerStore.MODEL_LANGUAGE));
        assertTrue(new File(dir, MarkerStore.AUTO_STOP).isFile());
    }
}
