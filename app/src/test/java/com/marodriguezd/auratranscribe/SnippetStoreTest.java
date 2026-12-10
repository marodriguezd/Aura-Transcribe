package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SnippetStoreTest {

    private File filesDir;

    @Before
    public void setUp() throws IOException {
        filesDir = Files.createTempDirectory("snippet-store").toFile();
    }

    @After
    public void tearDown() {
        deleteRecursively(filesDir);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursively(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static SnippetStore.Snippet snippet(String trigger, String expansion) {
        return new SnippetStore.Snippet(trigger, expansion);
    }

    @Test
    public void testValidateCapsAndEmpties() {
        assertEquals(SnippetStore.Problem.NONE,
                SnippetStore.validate("my signature", "Regards,\nMiguel"));
        assertEquals(SnippetStore.Problem.EMPTY_TRIGGER,
                SnippetStore.validate("  ", "text"));
        assertEquals(SnippetStore.Problem.EMPTY_TRIGGER,
                SnippetStore.validate(null, "text"));
        assertEquals(SnippetStore.Problem.EMPTY_EXPANSION,
                SnippetStore.validate("trigger", "   "));
        assertEquals(SnippetStore.Problem.EMPTY_EXPANSION,
                SnippetStore.validate("trigger", null));

        char[] chars = new char[SnippetStore.MAX_TRIGGER_CHARS + 1];
        Arrays.fill(chars, 'a');
        assertEquals(SnippetStore.Problem.TRIGGER_TOO_LONG,
                SnippetStore.validate(new String(chars), "text"));
        // The cap is judged on the trimmed trigger.
        assertEquals(SnippetStore.Problem.NONE,
                SnippetStore.validate("  " + new String(chars, 0,
                        SnippetStore.MAX_TRIGGER_CHARS) + "  ", "text"));

        StringBuilder big = new StringBuilder();
        for (int i = 0; i <= SnippetStore.MAX_EXPANSION_CHARS; i++) big.append('x');
        assertEquals(SnippetStore.Problem.EXPANSION_TOO_LONG,
                SnippetStore.validate("trigger", big.toString()));
    }

    @Test
    public void testSerializeParseRoundTrip() {
        List<SnippetStore.Snippet> snippets = Arrays.asList(
                snippet("my email", "miguel@example.com"),
                snippet("my signature", "Regards,\nMiguel\nSent from my phone"),
                snippet("dirección", "Calle del Sol 12, 2º\tMadrid"));
        String raw = SnippetStore.serialize(snippets);
        assertEquals(snippets, SnippetStore.parse(raw));
    }

    @Test
    public void testParseSkipsMalformedLines() {
        String good = SnippetStore.serialize(
                Collections.singletonList(snippet("hola", "buenas")));
        String raw = "not base64 at all\n"
                + "dGV4dA==\n"              // no tab separator
                + "\tdGV4dA==\n"            // empty trigger field
                + "####\t####\n"            // undecodable on both sides
                + good + "\n"
                + "\n";
        assertEquals(Collections.singletonList(snippet("hola", "buenas")),
                SnippetStore.parse(raw));
    }

    @Test
    public void testParseDedupesByFoldedTriggerFirstWins() {
        List<SnippetStore.Snippet> snippets = Arrays.asList(
                snippet("My Email", "first@example.com"),
                snippet("my email", "second@example.com"),
                snippet("  my email  ", "third@example.com"));
        assertEquals(Collections.singletonList(snippet("My Email", "first@example.com")),
                SnippetStore.parse(SnippetStore.serialize(snippets)));
    }

    @Test
    public void testParseRejectsInvalidEntries() {
        char[] chars = new char[SnippetStore.MAX_TRIGGER_CHARS + 5];
        Arrays.fill(chars, 'b');
        List<SnippetStore.Snippet> snippets = new ArrayList<>();
        snippets.add(snippet(new String(chars), "too long a trigger"));
        snippets.add(snippet("fine", "kept"));
        // serialize drops the invalid one already; parse of a hand-made
        // file with the same content must agree.
        assertEquals(Collections.singletonList(snippet("fine", "kept")),
                SnippetStore.parse(SnippetStore.serialize(snippets)));
    }

    @Test
    public void testSaveLoadRoundTripThroughMarkerFile() throws IOException {
        List<SnippetStore.Snippet> snippets = Arrays.asList(
                snippet("my address", "12 Sun Street"),
                snippet("meeting link", "https://meet.example.com/room"));
        assertTrue(SnippetStore.save(filesDir, snippets));
        assertEquals(snippets, SnippetStore.load(filesDir));

        File marker = new File(filesDir, SnippetStore.FILE_NAME);
        assertTrue(marker.isFile());
        String onDisk = new String(Files.readAllBytes(marker.toPath()),
                StandardCharsets.UTF_8);
        assertEquals(SnippetStore.serialize(snippets), onDisk);

        assertTrue(SnippetStore.save(filesDir, Collections.emptyList()));
        assertEquals(Collections.emptyList(), SnippetStore.load(filesDir));
    }

    @Test
    public void testLoadMissingFileIsEmpty() {
        assertEquals(Collections.emptyList(), SnippetStore.load(filesDir));
        assertEquals(Collections.emptyList(), SnippetStore.load(null));
    }
}
