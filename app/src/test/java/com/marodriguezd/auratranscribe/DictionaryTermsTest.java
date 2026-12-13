package com.marodriguezd.auratranscribe;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DictionaryTermsTest {

    private File filesDir;
    private DictionaryTerms store;

    @Before
    public void setUp() throws Exception {
        filesDir = Files.createTempDirectory("dictionary-terms").toFile();
        store = new DictionaryTerms(filesDir);
    }

    private void writeFile(String name, String content) throws Exception {
        Files.write(new File(filesDir, name).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private String readFile(String name) throws Exception {
        File file = new File(filesDir, name);
        return file.isFile()
                ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                : null;
    }

    private static Set<String> setOf(String... values) {
        return new LinkedHashSet<>(Arrays.asList(values));
    }

    @Test
    public void parseTermsKeepsPlainLinesInOrder() {
        assertEquals(setOf("Nemotron", "Málaga", "New York"),
                DictionaryTerms.parseTerms("Nemotron\nMálaga\nNew York"));
    }

    @Test
    public void parseTermsSkipsCommentsBlanksPairsAndDuplicates() {
        assertEquals(setOf("Nemotron"),
                DictionaryTerms.parseTerms(
                        "# a note\n\nmadriz => Madrid\nbroken =>\nNemotron\n  Nemotron  \n"));
    }

    @Test
    public void parseTermsHandlesNullAndEmpty() {
        assertTrue(DictionaryTerms.parseTerms(null).isEmpty());
        assertTrue(DictionaryTerms.parseTerms("").isEmpty());
        assertTrue(DictionaryTerms.parseTerms("  \n\n").isEmpty());
    }

    @Test
    public void joinTermsRoundTripsThroughParse() {
        Set<String> terms = setOf("Nemotron", "Miguel Ángel", "ChargeBee");
        assertEquals(terms, DictionaryTerms.parseTerms(DictionaryTerms.joinTerms(terms)));
        assertEquals("", DictionaryTerms.joinTerms(new LinkedHashSet<>()));
        assertEquals("", DictionaryTerms.joinTerms(null));
    }

    @Test
    public void splitPlainLinesKeepsPairsAndCommentsMovesPlainLines() {
        String[] split = DictionaryTerms.splitPlainLines(
                "# my dictionary\nmadriz => Madrid\nNemotron\nmi arma => mi alma\nMálaga");
        assertEquals("# my dictionary\nmadriz => Madrid\nmi arma => mi alma", split[0]);
        assertEquals("Nemotron\nMálaga", split[1]);
    }

    @Test
    public void splitPlainLinesOfPairsOnlyMovesNothing() {
        String[] split = DictionaryTerms.splitPlainLines("madriz => Madrid");
        assertEquals("madriz => Madrid", split[0]);
        assertEquals("", split[1]);
    }

    @Test
    public void saveAndLoadRoundTripThroughTheFile() {
        assertTrue(store.loadTerms().isEmpty());
        assertTrue(store.saveTerms(setOf("Nemotron", "New York")));
        assertEquals(setOf("Nemotron", "New York"), store.loadTerms());
        // An empty set deletes the marker, per the marker conventions.
        assertTrue(store.saveTerms(new LinkedHashSet<>()));
        assertTrue(store.loadTerms().isEmpty());
        assertFalse(new File(filesDir, DictionaryTerms.TERMS_FILE).exists());
    }

    @Test
    public void migrateMovesPlainLinesAndLeavesPairsUntouched() throws Exception {
        writeFile(DictionaryTerms.CUSTOM_WORDS_FILE,
                "# note\nmadriz => Madrid\nNemotron\nMálaga");
        Set<String> terms = store.migratePlainTerms();
        assertEquals(setOf("Nemotron", "Málaga"), terms);
        assertEquals("# note\nmadriz => Madrid",
                readFile(DictionaryTerms.CUSTOM_WORDS_FILE));
        assertEquals("Nemotron\nMálaga", readFile(DictionaryTerms.TERMS_FILE));
        // A second run is a no-op: nothing left to move, files unchanged.
        assertEquals(setOf("Nemotron", "Málaga"), store.migratePlainTerms());
        assertEquals("# note\nmadriz => Madrid",
                readFile(DictionaryTerms.CUSTOM_WORDS_FILE));
    }

    @Test
    public void migrateUnionsWithExistingTerms() throws Exception {
        writeFile(DictionaryTerms.TERMS_FILE, "ChargeBee");
        writeFile(DictionaryTerms.CUSTOM_WORDS_FILE, "madriz => Madrid\nNemotron");
        assertEquals(setOf("ChargeBee", "Nemotron"), store.migratePlainTerms());
        assertEquals("ChargeBee\nNemotron", readFile(DictionaryTerms.TERMS_FILE));
        assertEquals("madriz => Madrid", readFile(DictionaryTerms.CUSTOM_WORDS_FILE));
    }

    @Test
    public void migrateWithoutPlainLinesWritesNothing() throws Exception {
        writeFile(DictionaryTerms.CUSTOM_WORDS_FILE, "madriz => Madrid");
        assertTrue(store.migratePlainTerms().isEmpty());
        assertEquals("madriz => Madrid", readFile(DictionaryTerms.CUSTOM_WORDS_FILE));
        assertFalse(new File(filesDir, DictionaryTerms.TERMS_FILE).exists());
    }

    @Test
    public void nullFilesDirIsInert() {
        DictionaryTerms inert = new DictionaryTerms(null);
        assertTrue(inert.loadTerms().isEmpty());
        assertFalse(inert.saveTerms(setOf("Nemotron")));
        assertTrue(inert.migratePlainTerms().isEmpty());
    }
}
