package dev.notune.transcribe;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class LocalLlmModelStore {
    public static final String LLM_MODELS_DIR = "llm_models";
    public static final String ACTIVE_MODEL_MARKER = "pp_local_model";
    public static final int MIN_GGUF_BYTES = 24;
    private static final int COPY_BUFFER_BYTES = 256 * 1024;

    public static final class ModelEntry {
        public final String name;
        public final long sizeBytes;

        public ModelEntry(String name, long sizeBytes) {
            this.name = name;
            this.sizeBytes = sizeBytes;
        }
    }

    private final File filesDir;
    private final File modelsDir;

    public LocalLlmModelStore(File filesDir) {
        if (filesDir == null) {
            throw new IllegalArgumentException("filesDir must not be null");
        }
        this.filesDir = filesDir;
        this.modelsDir = new File(filesDir, LLM_MODELS_DIR);
    }

    public File getModelsDir() {
        return modelsDir;
    }

    public static boolean isValidFileName(String filename) {
        if (filename == null) {
            return false;
        }
        String trimmed = filename.trim();
        if (trimmed.isEmpty() || !trimmed.equals(filename)) {
            return false;
        }
        if (trimmed.length() > 200) {
            return false;
        }
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..")) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".gguf")) {
            return false;
        }

        String stem = trimmed.substring(0, trimmed.length() - 5);
        return !stem.isEmpty() && !stem.equals(".");
    }

    public static boolean isValidGgufMagic(byte[] first4) {
        return first4 != null
                && first4.length >= 4
                && first4[0] == 0x47
                && first4[1] == 0x47
                && first4[2] == 0x55
                && first4[3] == 0x46;
    }

    public static boolean isValidGgufHeader(File file) {
        if (file == null || !file.isFile() || !file.canRead()) {
            return false;
        }
        if (file.length() < MIN_GGUF_BYTES) {
            return false;
        }
        byte[] header = new byte[4];
        try (FileInputStream fis = new FileInputStream(file)) {
            int offset = 0;
            while (offset < 4) {
                int read = fis.read(header, offset, 4 - offset);
                if (read < 0) {
                    return false;
                }
                offset += read;
            }
        } catch (IOException e) {
            return false;
        }
        return isValidGgufMagic(header);
    }

    public List<ModelEntry> listModels() {
        if (!modelsDir.isDirectory()) {
            return Collections.emptyList();
        }
        File[] files = modelsDir.listFiles();
        if (files == null || files.length == 0) {
            return Collections.emptyList();
        }
        Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        List<ModelEntry> out = new ArrayList<>();
        for (File file : files) {
            if (file.isFile() && isValidFileName(file.getName())) {
                out.add(new ModelEntry(file.getName(), file.length()));
            }
        }
        return out;
    }

    public String getActiveModelName() {
        String raw = readMarkerString(ACTIVE_MODEL_MARKER);
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        return isValidFileName(trimmed) ? trimmed : "";
    }

    public File resolveActiveModelFile() {
        String name = getActiveModelName();
        if (name.isEmpty()) {
            return null;
        }
        File candidate = new File(modelsDir, name);
        if (!isValidGgufHeader(candidate)) {
            return null;
        }
        return candidate;
    }

    public boolean hasValidActiveModel() {
        return resolveActiveModelFile() != null;
    }

    public boolean setActiveModel(String filename) {
        if (filename == null || filename.trim().isEmpty()) {
            return deleteMarker(ACTIVE_MODEL_MARKER);
        }
        if (!isValidFileName(filename)) {
            return false;
        }
        return writeMarkerAtomically(ACTIVE_MODEL_MARKER, filename);
    }

    public boolean deleteModel(String filename) {
        if (!isValidFileName(filename)) {
            return false;
        }
        File target = new File(modelsDir, filename);
        boolean existed = target.exists();
        boolean deleted = !existed || target.delete();
        if (deleted && filename.equals(getActiveModelName())) {
            deleteMarker(ACTIVE_MODEL_MARKER);
        }
        return deleted && existed;
    }

    public ModelImportHelper.ImportResult importFromStream(InputStream in, String displayName) {
        return importFromStream(in, displayName, -1L, ModelImportHelper.MAX_MODEL_SIZE_BYTES, null);
    }

    public ModelImportHelper.ImportResult importFromStream(
            InputStream in,
            String displayName,
            long declaredSize,
            ModelImportHelper.ProgressListener progressListener) {
        return importFromStream(
                in, displayName, declaredSize, ModelImportHelper.MAX_MODEL_SIZE_BYTES,
                progressListener);
    }

    ModelImportHelper.ImportResult importFromStream(
            InputStream in,
            String displayName,
            long declaredSize,
            long maxSizeBytes,
            ModelImportHelper.ProgressListener progressListener) {
        if (!isValidFileName(displayName)) {
            return ModelImportHelper.ImportResult.error("Invalid GGUF filename");
        }
        if (in == null) {
            return ModelImportHelper.ImportResult.error("Input stream is null");
        }
        if (declaredSize > maxSizeBytes) {
            return ModelImportHelper.ImportResult.error(
                    "Model exceeds maximum allowed size of " + maxSizeBytes + " bytes");
        }

        byte[] header = new byte[4];
        int headerRead = 0;
        try {
            while (headerRead < 4) {
                int r = in.read(header, headerRead, 4 - headerRead);
                if (r < 0) {
                    return ModelImportHelper.ImportResult.error("File is too small to be a valid GGUF model");
                }
                headerRead += r;
            }
        } catch (IOException e) {
            return ModelImportHelper.ImportResult.error("Failed to read GGUF header: " + e.getMessage());
        }
        if (!isValidGgufMagic(header)) {
            return ModelImportHelper.ImportResult.error("File is not a valid GGUF model (missing GGUF magic)");
        }

        if (!modelsDir.exists() && !modelsDir.mkdirs()) {
            return ModelImportHelper.ImportResult.error("Could not create llm_models directory");
        }

        File destFile = new File(modelsDir, displayName);
        File tempFile = new File(modelsDir, displayName + "." + UUID.randomUUID() + ".tmp");
        long copied = 0L;
        boolean copySucceeded = false;

        try {
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                fos.write(header, 0, 4);
                copied = 4L;
                if (progressListener != null) {
                    progressListener.onProgress(copied, declaredSize);
                }
                byte[] buf = new byte[COPY_BUFFER_BYTES];
                int read;
                while ((read = in.read(buf)) != -1) {
                    if (read > 0) {
                        if (copied + read > maxSizeBytes) {
                            return ModelImportHelper.ImportResult.error(
                                    copied, "Model exceeds maximum allowed size of " + maxSizeBytes + " bytes");
                        }
                        fos.write(buf, 0, read);
                        copied += read;
                        if (progressListener != null) {
                            progressListener.onProgress(copied, declaredSize);
                        }
                    }
                }
                fos.flush();
                fos.getFD().sync();
            }

            if (copied < MIN_GGUF_BYTES) {
                return ModelImportHelper.ImportResult.error(
                        copied, "File is truncated (smaller than GGUF header)");
            }
            copySucceeded = true;
        } catch (IOException e) {
            return ModelImportHelper.ImportResult.error(
                    copied, "Failed to copy GGUF model: " + e.getMessage());
        } finally {
            if (!copySucceeded && tempFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
        }

        if (!promoteFile(tempFile, destFile)) {
            if (tempFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
            return ModelImportHelper.ImportResult.error(
                    copied, "Failed to finalize imported GGUF model");
        }
        return ModelImportHelper.ImportResult.ok(copied);
    }

    private String readMarkerString(String markerName) {
        File file = new File(filesDir, markerName);
        if (!file.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private boolean writeMarkerAtomically(String markerName, String value) {
        if (!filesDir.exists() && !filesDir.mkdirs()) {
            return false;
        }
        File target = new File(filesDir, markerName);
        File tmp = new File(filesDir, markerName + "." + UUID.randomUUID() + ".tmp");
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(value.getBytes(StandardCharsets.UTF_8));
                fos.flush();
                fos.getFD().sync();
            }
            if (promoteFile(tmp, target)) {
                return true;
            }
        } catch (IOException ignored) {
        }
        if (tmp.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
        return false;
    }

    private boolean deleteMarker(String markerName) {
        File target = new File(filesDir, markerName);
        return !target.exists() || target.delete();
    }

    private static boolean promoteFile(File source, File destination) {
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
