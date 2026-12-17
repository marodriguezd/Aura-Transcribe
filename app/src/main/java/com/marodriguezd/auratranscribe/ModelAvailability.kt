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
}
