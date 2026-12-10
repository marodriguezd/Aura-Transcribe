package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VerifiedInstallsTest {

    private File writeFile(File dir, String name, String content) throws IOException {
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    @Test
    public void markNameSitsNextToTheModel() throws IOException {
        assertEquals("model.gguf.verified", VerifiedInstalls.markName("model.gguf"));
        File dir = Files.createTempDirectory("verified").toFile();
        File model = writeFile(dir, "model.gguf", "payload");
        assertEquals(new File(dir, "model.gguf.verified"),
                VerifiedInstalls.markFile(model));
    }

    @Test
    public void markMatchesIsTolerantOfCaseAndWhitespaceOnly() {
        assertTrue(VerifiedInstalls.markMatches("ABC123", "abc123"));
        assertTrue(VerifiedInstalls.markMatches(" abc123 \n", "ABC123"));
        assertFalse(VerifiedInstalls.markMatches("abc124", "abc123"));
        assertFalse(VerifiedInstalls.markMatches(null, "abc123"));
        assertFalse(VerifiedInstalls.markMatches("abc123", null));
        assertFalse(VerifiedInstalls.markMatches("", "abc123"));
    }

    @Test
    public void aWrittenMarkVouchesForTheFile() throws IOException {
        File dir = Files.createTempDirectory("verified").toFile();
        File model = writeFile(dir, "model.gguf", "payload");
        String hash = FileSha256.sha256Hex(model);

        assertFalse(VerifiedInstalls.hasValidMark(model, hash));
        assertTrue(VerifiedInstalls.writeMark(model, hash));
        assertTrue(VerifiedInstalls.hasValidMark(model, hash));
        assertFalse(VerifiedInstalls.hasValidMark(model, "0" + hash.substring(1)));
        assertFalse(VerifiedInstalls.hasValidMark(
                new File(dir, "absent.gguf"), hash));

        VerifiedInstalls.clearMark(model);
        assertFalse(VerifiedInstalls.hasValidMark(model, hash));
    }

    @Test
    public void ensureVerifiedHashesOnDemandAndMarksTheMatch() throws IOException {
        File dir = Files.createTempDirectory("verified").toFile();
        File model = writeFile(dir, "model.gguf", "the real model bytes");
        String hash = FileSha256.sha256Hex(model);

        // No mark yet: the on-demand hash settles it and earns the mark.
        assertTrue(VerifiedInstalls.ensureVerified(model, hash));
        assertTrue(VerifiedInstalls.hasValidMark(model, hash));
        // With the mark in place the answer stays true (cheap path).
        assertTrue(VerifiedInstalls.ensureVerified(model, hash));
    }

    @Test
    public void ensureVerifiedRefusesASameSizeStranger() throws IOException {
        File dir = Files.createTempDirectory("verified").toFile();
        // Same length as the "real" content, different bytes: name and
        // size alone must never count as verified.
        File stranger = writeFile(dir, "model.gguf", "the fake model bytes");
        String realHash = FileSha256.sha256Hex(
                writeFile(dir, "other.gguf", "the real model bytes"));
        assertEquals(stranger.length(),
                new File(dir, "other.gguf").length());

        assertFalse(VerifiedInstalls.ensureVerified(stranger, realHash));
        assertFalse(VerifiedInstalls.hasValidMark(stranger, realHash));
        assertFalse(VerifiedInstalls.ensureVerified(new File(dir, "absent.gguf"), realHash));
        assertFalse(VerifiedInstalls.ensureVerified(null, realHash));
    }

    @Test
    public void aStaleMarkDoesNotVouchForReplacedBytes() throws IOException {
        File dir = Files.createTempDirectory("verified").toFile();
        File model = writeFile(dir, "model.gguf", "verified bytes");
        String hash = FileSha256.sha256Hex(model);
        assertTrue(VerifiedInstalls.ensureVerified(model, hash));

        // The file is replaced (e.g. by a manual import, which clears
        // the mark): the old mark must not bless the new content.
        writeFile(dir, "model.gguf", "replaced bytes!");
        VerifiedInstalls.clearMark(model);
        assertFalse(VerifiedInstalls.hasValidMark(model, hash));
        assertFalse(VerifiedInstalls.ensureVerified(model, hash));
    }
}
