package com.marodriguezd.auratranscribe;

import java.io.File;

final class ModelAvailability {
    static final String ACTIVE_MODEL_MARKER = MarkerStore.ACTIVE_MODEL;
    static final String MODELS_DIR = "models";

    private ModelAvailability() {
    }

    static boolean hasImportedModel(File filesDir) {
        if (filesDir == null) return false;
        String name = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_MODEL_MARKER, "");
        if (name == null || name.isEmpty()) return false;
        return new File(new File(filesDir, MODELS_DIR), name).exists();
    }

    static boolean isModelReady(File filesDir) {
        return hasImportedModel(filesDir);
    }
}
