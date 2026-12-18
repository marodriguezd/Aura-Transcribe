package com.marodriguezd.auratranscribe

import java.io.File

object ModelAvailability {
    const val ACTIVE_MODEL_MARKER = MarkerStore.ACTIVE_MODEL
    const val MODELS_DIR = "models"

    @JvmStatic
    fun hasImportedModel(filesDir: File?): Boolean {
        if (filesDir == null) return false
        val name = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_MODEL_MARKER, "")
        if (name == null || name.isEmpty()) return false
        return File(File(filesDir, MODELS_DIR), name).exists()
    }

    @JvmStatic
    fun isModelReady(filesDir: File?): Boolean {
        return hasImportedModel(filesDir)
    }

    /**
     * The download catalogue's display name for the active speech
     * model, or null when there is nothing honest to name: no
     * marker, the named file is gone, or the file is not one the
     * catalogue carries (an imported model has no catalogue name —
     * the caller shows no name rather than inventing one).
     */
    @JvmStatic
    fun activeModelDisplayName(filesDir: File?): String? {
        if (filesDir == null) return null
        val name = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_MODEL_MARKER, "")
        if (name.isNullOrEmpty()) return null
        if (!File(File(filesDir, MODELS_DIR), name).exists()) return null
        return ModelDownloadCatalog.forFileName(name)?.displayName
    }
}
