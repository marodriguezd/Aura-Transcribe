package dev.notune.transcribe;

import android.content.res.AssetManager;
import android.util.Log;

import java.io.File;
import java.io.IOException;

final class ModelAvailability {
    private static final String TAG = "ModelAvailability";
    static final String BUILTIN_ASSET_DIR = "builtin-model";
    static final String ACTIVE_MODEL_MARKER = MarkerStore.ACTIVE_MODEL;
    static final String MODELS_DIR = "models";

    private ModelAvailability() {
    }

    static boolean hasBundledModel(AssetManager assets) {
        if (assets == null) return false;
        try {
            String[] list = assets.list(BUILTIN_ASSET_DIR);
            return list != null && list.length > 0;
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not enumerate bundled model assets", e);
            return false;
        }
    }

    static boolean hasImportedModel(File filesDir) {
        if (filesDir == null) return false;
        String name = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_MODEL_MARKER, "");
        if (name == null || name.isEmpty()) return false;
        return new File(new File(filesDir, MODELS_DIR), name).exists();
    }

    static boolean isModelReady(AssetManager assets, File filesDir) {
        return hasBundledModel(assets) || hasImportedModel(filesDir);
    }
}
