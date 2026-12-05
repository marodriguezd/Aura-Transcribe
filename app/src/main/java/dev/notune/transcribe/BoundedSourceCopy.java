package dev.notune.transcribe;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class BoundedSourceCopy {
    static final long MAX_SOURCE_FILE_BYTES = 1L << 30;
    private static final int BUFFER_BYTES = 64 * 1024;

    private BoundedSourceCopy() {
    }

    static final class SourceTooLargeException extends IOException {
        SourceTooLargeException(long limitBytes) {
            super("source exceeds the " + limitBytes + "-byte import limit");
        }
    }

    static long copy(InputStream in, OutputStream out, long maxBytes, long reportedSize)
            throws IOException {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive: " + maxBytes);
        }

        if (reportedSize > maxBytes) {
            throw new SourceTooLargeException(maxBytes);
        }
        byte[] buf = new byte[BUFFER_BYTES];
        long copied = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            if (read > maxBytes - copied) {
                throw new SourceTooLargeException(maxBytes);
            }
            out.write(buf, 0, read);
            copied += read;
        }
        return copied;
    }

    static long copyToFile(InputStream in, File dest, long maxBytes, long reportedSize)
            throws IOException {
        boolean success = false;
        long copied;
        try {
            try (OutputStream out = new FileOutputStream(dest)) {
                copied = copy(in, out, maxBytes, reportedSize);
            }

            success = true;
        } finally {
            if (!success) {
                // noinspection ResultOfMethodCallIgnored
                dest.delete();
            }
        }
        return copied;
    }
}
