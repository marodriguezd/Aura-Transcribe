package dev.notune.transcribe;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class ModelImportHelper {
    public static final long MAX_MODEL_SIZE_BYTES = 4L * 1024 * 1024 * 1024L;
    public static final int BUFFER_SIZE = 1024 * 1024;

    public interface ProgressListener {
        void onProgress(long bytesCopied, long declaredSize);
    }

    private ModelImportHelper() {
    }

    public static final class ImportResult {
        public final boolean success;
        public final long bytesCopied;
        public final String errorMessage;

        public ImportResult(boolean success, long bytesCopied, String errorMessage) {
            this.success = success;
            this.bytesCopied = bytesCopied;
            this.errorMessage = errorMessage;
        }

        public static ImportResult ok(long bytesCopied) {
            return new ImportResult(true, bytesCopied, null);
        }

        public static ImportResult error(String message) {
            return new ImportResult(false, 0L, message);
        }

        public static ImportResult error(long bytesCopied, String message) {
            return new ImportResult(false, bytesCopied, message);
        }
    }

    public static ImportResult copyAndPromote(
            InputStream in,
            File destFile,
            File tempFile,
            long declaredSize,
            ProgressListener progressListener) {
        return copyAndPromote(in, destFile, tempFile, declaredSize, MAX_MODEL_SIZE_BYTES, progressListener);
    }

    public static ImportResult copyAndPromote(
            InputStream in,
            File destFile,
            File tempFile,
            long declaredSize,
            long maxSizeBytes,
            ProgressListener progressListener) {
        if (destFile == null || tempFile == null) {
            return ImportResult.error("Destination or temporary file is null");
        }
        if (in == null) {
            return ImportResult.error("Input stream is null");
        }
        if (declaredSize > maxSizeBytes) {
            return ImportResult.error("Declared size (" + declaredSize + " bytes) exceeds maximum limit (" + maxSizeBytes + " bytes)");
        }

        long copied = 0;
        boolean copySucceeded = false;

        try {
            File parent = tempFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }

            try (OutputStream out = new FileOutputStream(tempFile)) {
                byte[] buf = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(buf)) != -1) {
                    if (read > 0) {
                        if (copied + read > maxSizeBytes) {
                            return ImportResult.error(copied, "Model exceeds maximum allowed size of " + maxSizeBytes + " bytes");
                        }
                        out.write(buf, 0, read);
                        copied += read;
                        if (progressListener != null) {
                            progressListener.onProgress(copied, declaredSize);
                        }
                    }
                }
                out.flush();
                if (out instanceof FileOutputStream) {
                    ((FileOutputStream) out).getFD().sync();
                }
            }

            if (copied == 0) {
                return ImportResult.error(0L, "Imported model file is empty (0 bytes)");
            }

            copySucceeded = true;
        } catch (IOException e) {
            return ImportResult.error(copied, "Failed to read or write model data: " + e.getMessage());
        } finally {
            if (!copySucceeded && tempFile.exists()) {
                tempFile.delete();
            }
        }

        boolean promoted = promote(tempFile, destFile);
        if (!promoted) {
            if (tempFile.exists()) {
                tempFile.delete();
            }
            return ImportResult.error(copied, "Failed to promote imported model file to destination: " + destFile.getName());
        }

        return ImportResult.ok(copied);
    }

    private static boolean promote(File source, File destination) {
        if (source == null || !source.exists() || destination == null) {
            return false;
        }
        try {
            Files.move(source.toPath(), destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (AtomicMoveNotSupportedException e) {
            try {
                Files.move(source.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (IOException ex) {
                return false;
            }
        } catch (IOException e) {
            return false;
        }
    }
}
