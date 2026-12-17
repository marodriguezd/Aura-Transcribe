package com.marodriguezd.auratranscribe

import java.io.File
import java.io.IOException

class CredentialMigration {
    interface LegacySources {
        fun hasMarker(): Boolean
        fun deleteMarker(): Boolean
        fun hasLegacyEncrypted(): Boolean
        fun readLegacyEncrypted(): LegacyRead
        fun deleteLegacyEncrypted(): Boolean
        fun hasLegacyPlain(): Boolean
        fun legacyPlain(): String?
        fun deleteLegacyPlain(): Boolean
    }

    class LegacyRead(@JvmField val completed: Boolean, @JvmField val key: String?) {
        companion object {
            @JvmStatic
            fun unavailable(): LegacyRead = LegacyRead(false, null)
        }
    }

    interface Diagnostics {
        fun warn(message: String)
        fun error(message: String)
    }

    enum class Outcome { UP_TO_DATE, MIGRATED, NOTHING_TO_IMPORT, LEGACY_COPY_RETAINED, DEFERRED }

    private val store: SecureCredentialStore
    private val legacy: LegacySources
    private val filesDir: File
    private val sentinel: File
    private val diagnostics: Diagnostics

    constructor(store: SecureCredentialStore?, legacy: LegacySources?,
                filesDir: File?, diagnostics: Diagnostics?) {
        if (store == null || legacy == null || filesDir == null || diagnostics == null) {
            throw IllegalArgumentException("store, legacy, filesDir and diagnostics are required")
        }
        this.store = store
        this.legacy = legacy
        this.filesDir = filesDir
        this.sentinel = File(filesDir, SENTINEL_NAME)
        this.diagnostics = diagnostics
    }

    fun migrate(): Outcome {
        if (isDeletionTombstone()) {
            diagnostics.warn("A deleted API key is still present in storage;"
                    + " finishing the deletion instead of re-importing it")
            return if (forget()) Outcome.UP_TO_DATE else Outcome.DEFERRED
        }
        if (store.exists()) {
            if (!anyLegacyCopyPresent()) return Outcome.UP_TO_DATE
            if (storedCredentialIsReadable()) {
                return if (deleteLegacyCopies()) Outcome.UP_TO_DATE else Outcome.LEGACY_COPY_RETAINED
            }
            diagnostics.warn("Encrypted API key could not be read;"
                    + " the newest legacy copy will be used if one exists")
        }
        val marker = store.migrateLegacyMarkerIfNeeded()
        if (marker == SecureCredentialStore.MigrationOutcome.MIGRATED) {
            return if (deleteLegacyCopies()) Outcome.MIGRATED else Outcome.LEGACY_COPY_RETAINED
        }
        if (marker == SecureCredentialStore.MigrationOutcome.LEGACY_UNREADABLE) {
            diagnostics.error("Legacy API key marker is unreadable; leaving it in place")
            return Outcome.DEFERRED
        }
        if (marker == SecureCredentialStore.MigrationOutcome.FAILED) {
            diagnostics.warn("API key encryption unavailable; legacy credential preserved for retry")
            return Outcome.DEFERRED
        }
        if (!legacy.hasLegacyEncrypted() && !legacy.hasLegacyPlain()) {
            touchSentinel()
            return Outcome.NOTHING_TO_IMPORT
        }
        val encryptedRead = legacy.readLegacyEncrypted()
        if (!encryptedRead.completed) {
            diagnostics.warn("Legacy encrypted API key store unavailable; will retry")
            return Outcome.DEFERRED
        }
        val key = firstNonEmpty(encryptedRead.key,
                if (legacy.hasLegacyPlain()) legacy.legacyPlain() else null)
        if (key == null) {
            touchSentinel()
            return Outcome.NOTHING_TO_IMPORT
        }
        try {
            store.store(key)
        } catch (e: SecureCredentialStore.CredentialStoreException) {
            diagnostics.warn("API key encryption unavailable; legacy credential preserved for retry")
            return Outcome.DEFERRED
        }
        return if (deleteLegacyCopies()) Outcome.MIGRATED else Outcome.LEGACY_COPY_RETAINED
    }

    fun forget(): Boolean {
        val tombstoneWritten = writeTombstone()
        var complete = store.delete() && tombstoneWritten
        if (!deleteLegacyCopies()) complete = false
        if (complete) clearTombstone()
        return complete
    }

    fun store(key: String?): Boolean {
        val wasTombstone = isDeletionTombstone()
        // Lift the tombstone BEFORE persisting, never after: a key written
        // while the tombstone still stands would be removed by the next
        // migrate() pass, which reads the tombstone as "finish the deletion".
        // If the tombstone cannot be lifted, persist nothing, so the state on
        // disk stays exactly the one the failed save reports.
        if (wasTombstone && !clearTombstone()) {
            diagnostics.error("API key could not lift deletion tombstone; nothing was persisted")
            return false
        }
        try {
            store.store(key)
        } catch (e: SecureCredentialStore.CredentialStoreException) {
            diagnostics.error("API key could not be encrypted (" + e.message + "); nothing was persisted")
            if (wasTombstone) {
                // The save did not happen, so the deletion the tombstone
                // recorded is still the user's last word: put it back.
                writeTombstone()
            }
            return false
        }
        if (!wasTombstone) clearTombstone()
        deleteLegacyCopies()
        return true
    }

    private fun anyLegacyCopyPresent(): Boolean {
        return legacy.hasMarker() || legacy.hasLegacyEncrypted() || legacy.hasLegacyPlain()
    }

    private fun storedCredentialIsReadable(): Boolean {
        try {
            return store.read() != null
        } catch (e: SecureCredentialStore.CredentialStoreException) {
            diagnostics.warn("Encrypted API key unreadable (" + e.message + ")")
            return false
        }
    }

    private fun deleteLegacyCopies(): Boolean {
        var complete = true
        if (legacy.hasMarker() && !legacy.deleteMarker()) {
            diagnostics.warn("Legacy API key marker could not be removed; will retry")
            complete = false
        }
        if (legacy.hasLegacyEncrypted() && !legacy.deleteLegacyEncrypted()) {
            diagnostics.warn("Legacy encrypted API key copy could not be removed; will retry")
            complete = false
        }
        if (legacy.hasLegacyPlain() && !legacy.deleteLegacyPlain()) {
            diagnostics.warn("Legacy plaintext API key could not be removed; will retry")
            complete = false
        }
        return complete
    }

    private fun isDeletionTombstone(): Boolean = deletionPending(filesDir)

    private fun writeTombstone(): Boolean {
        var written = MarkerFileHelper.writeStringToFile(filesDir, SENTINEL_NAME, TOMBSTONE)
        val stored = MarkerFileHelper.readStringFromFile(filesDir, SENTINEL_NAME, null)
        if (written && TOMBSTONE != stored) written = false
        if (!written) {
            diagnostics.warn("API key deletion tombstone could not be written;"
                    + " deletion not reported as complete")
        }
        return written
    }

    private fun clearTombstone(): Boolean {
        if (sentinel.exists() && !sentinel.delete()) {
            diagnostics.warn("API key migration sentinel could not be reset")
            return false
        }
        touchSentinel()
        return true
    }

    private fun touchSentinel() {
        if (sentinel.exists()) return
        try {
            sentinel.createNewFile()
        } catch (ignored: IOException) {
            // A sentinel that cannot be created only defers the next pass.
        }
    }

    companion object {
        const val SENTINEL_NAME = "pp_api_key_migrated"
        private const val TOMBSTONE = "deleted"

        @JvmStatic
        fun deletionPending(filesDir: File?): Boolean {
            return TOMBSTONE == MarkerFileHelper.readStringFromFile(filesDir, SENTINEL_NAME, null)
        }

        @JvmStatic
        private fun firstNonEmpty(first: String?, second: String?): String? {
            if (first != null && !first.isEmpty()) return first
            return if (second != null && !second.isEmpty()) second else null
        }
    }
}
