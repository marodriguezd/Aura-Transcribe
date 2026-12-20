package com.marodriguezd.auratranscribe

import java.io.File

/**
 * The existing-users leg of the Nano migration (piece M4): installs
 * from before the migration whose active speech model is a Parakeet
 * file resolve to the Cohere Nano, so the fleet's default engine is
 * what an updating user actually runs.
 *
 * The rule is deliberately narrow. It fires only when the active
 * marker names a Parakeet catalogue file AND the Nano file is already
 * installed — an install without the Nano keeps its Parakeet active
 * (the defined fallback: Parakeet remains a supported alternative,
 * and a migration must never strand a user with no model). Any other
 * active selection — the Nano itself, another catalogue model, an
 * imported file, no selection — is the user's and stays untouched.
 *
 * Only the active-model marker can change. History, dictionary and
 * every other setting are read-never here, and the old Parakeet files
 * are never deleted: removing one stays the user's own action on the
 * Models screen, offered there as it always has been.
 *
 * Idempotent by construction: after a switch the active model is the
 * Nano, so every later run is a no-op; no done-flag is stored.
 */
object ModelMigration {

    private val PARAKEET_KEYS = setOf(
        ModelLanguageGrades.PARAKEET_V3,
        ModelLanguageGrades.PARAKEET_110M,
    )

    /**
     * The active file name after migration: the Nano's file name when
     * [active] is a Parakeet catalogue file and the Nano is among
     * [installed]; otherwise [active] unchanged (null stays null).
     */
    @JvmStatic
    fun migratedActiveModel(active: String?, installed: Set<String>): String? {
        if (active.isNullOrEmpty()) return active
        val entry = ModelDownloadCatalog.forFileName(active) ?: return active
        if (entry.key !in PARAKEET_KEYS) return active
        val nano = ModelDownloadCatalog.entries().firstOrNull {
            it.key == ModelLanguageGrades.COHERE
        }?.fileName ?: return active
        return if (nano in installed) nano else active
    }

    /** Applies [migratedActiveModel] to the on-disk marker, if it changes. */
    @JvmStatic
    fun runIfNeeded(filesDir: File?) {
        if (filesDir == null) return
        val active = MarkerFileHelper.readStringFromFile(
            filesDir, ModelAvailability.ACTIVE_MODEL_MARKER, "",
        )
        if (active.isNullOrEmpty()) return
        val modelsDir = File(filesDir, ModelAvailability.MODELS_DIR)
        val installed = modelsDir.list()?.toSet() ?: emptySet()
        val migrated = migratedActiveModel(active, installed)
        if (migrated != null && migrated != active) {
            MarkerFileHelper.writeStringToFile(
                filesDir, ModelAvailability.ACTIVE_MODEL_MARKER, migrated,
            )
        }
    }
}
