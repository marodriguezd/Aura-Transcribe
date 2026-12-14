package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OrphanPartSweepTest {

    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = Files.createTempDirectory("orphan-part-sweep").toFile();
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

    private File writeFile(String name, int bytes) throws IOException {
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[bytes]);
        }
        return file;
    }

    private static Set<String> names(String... values) {
        Set<String> set = new HashSet<>();
        for (String value : values) set.add(value);
        return set;
    }

    @Test
    public void onlyNamesEndingExactlyInPartMatch() {
        assertTrue(OrphanPartSweep.isPartFile("model.gguf.part"));
        assertFalse(OrphanPartSweep.isPartFile("model.gguf"));
        // The manual import's temp names carry a timestamp suffix and
        // must never be mistaken for a download temp file.
        assertFalse(OrphanPartSweep.isPartFile("model.gguf.part1700000000000"));
        assertFalse(OrphanPartSweep.isPartFile("partial"));
        assertFalse(OrphanPartSweep.isPartFile(null));
    }

    @Test
    public void orphansAreThePartFilesNoActiveJobOwns() throws IOException {
        writeFile("dead.gguf.part", 10);
        writeFile("also-dead.gguf.part", 20);
        writeFile("live.gguf.part", 30);
        writeFile("installed.gguf", 40);

        List<File> orphans = OrphanPartSweep.orphanParts(dir, names("live.gguf.part"));

        assertEquals(2, orphans.size());
        assertTrue(orphans.contains(new File(dir, "dead.gguf.part")));
        assertTrue(orphans.contains(new File(dir, "also-dead.gguf.part")));
    }

    @Test
    public void aDirectoryNamedLikeAPartFileIsNotAnOrphan() throws IOException {
        assertTrue(new File(dir, "folder.gguf.part").mkdir());

        assertTrue(OrphanPartSweep.orphanParts(dir, names()).isEmpty());
        assertEquals(0, OrphanPartSweep.sweep(dir, names()));
        assertTrue(new File(dir, "folder.gguf.part").isDirectory());
    }

    @Test
    public void sweepDeletesOrphansAndReportsTheReclaimedBytes() throws IOException {
        File dead = writeFile("dead.gguf.part", 100);
        File alsoDead = writeFile("also-dead.gguf.part", 250);
        File live = writeFile("live.gguf.part", 500);
        File installed = writeFile("installed.gguf", 700);
        File importTemp = writeFile("imported.gguf.part1700000000000", 900);

        long reclaimed = OrphanPartSweep.sweep(dir, names("live.gguf.part"));

        assertEquals(350, reclaimed);
        assertFalse(dead.exists());
        assertFalse(alsoDead.exists());
        assertTrue(live.exists());
        assertTrue(installed.exists());
        assertTrue(importTemp.exists());
    }

    @Test
    public void sweepWithNoActiveNamesTakesEveryPartFile() throws IOException {
        File dead = writeFile("dead.gguf.part", 42);

        assertEquals(42, OrphanPartSweep.sweep(dir, null));
        assertFalse(dead.exists());
    }

    @Test
    public void aMissingDirectoryHasNothingToSweep() {
        File missing = new File(dir, "no-such-dir");

        assertTrue(OrphanPartSweep.orphanParts(missing, names()).isEmpty());
        assertEquals(0, OrphanPartSweep.sweep(missing, names()));
        assertTrue(OrphanPartSweep.orphanParts(null, names()).isEmpty());
        assertEquals(0, OrphanPartSweep.sweep(null, names()));
    }
}
