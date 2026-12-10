package com.marodriguezd.auratranscribe;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Reads production sources for the structural guards that no plain-unit seam can express. */
final class RepoSource {
    private RepoSource() {
    }

    static String read(String relativePath) throws IOException {
        File root = repoRoot();
        return new String(Files.readAllBytes(new File(root, relativePath).toPath()),
                StandardCharsets.UTF_8);
    }

    static int occurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private static File repoRoot() {
        File directory = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (directory != null) {
            if (new File(directory, "settings.gradle.kts").isFile()) return directory;
            directory = directory.getParentFile();
        }
        throw new IllegalStateException("repository root not found from "
                + System.getProperty("user.dir"));
    }
}
