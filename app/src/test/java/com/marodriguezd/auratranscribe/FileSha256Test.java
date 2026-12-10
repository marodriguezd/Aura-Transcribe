package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class FileSha256Test {

    private static String hash(String text) throws Exception {
        return FileSha256.sha256Hex(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    public void knownVectorsPinTheDigest() throws Exception {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", hash(""));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash("abc"));
    }

    @Test
    public void truncatedDownloadNeverMatchesTheCompleteFile() throws Exception {
        assertFalse(hash("hello world").equals(hash("hello")));
    }

    @Test
    public void fileAndStreamVariantsAgree() throws Exception {
        File file = File.createTempFile("sha256", ".bin");
        try {
            Files.write(file.toPath(), "content".getBytes(StandardCharsets.US_ASCII));
            assertEquals(hash("content"), FileSha256.sha256Hex(file));
        } finally {
            file.delete();
        }
    }
}
