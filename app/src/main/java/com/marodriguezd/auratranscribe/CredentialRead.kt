package com.marodriguezd.auratranscribe

import java.io.File
import java.util.function.Consumer
import java.util.function.Supplier

object CredentialRead {
    @JvmStatic
    fun resolve(deletionPending: Boolean, storeExists: Boolean,
                storedValue: String?, legacyValue: String?): String {
        if (deletionPending) return ""
        if (storeExists) return storedValue ?: ""
        return legacyValue ?: ""
    }

    fun interface MarkerDecoder {
        fun decode(encoded: String): String?
    }

    @JvmStatic
    fun gather(dir: File, store: SecureCredentialStore,
               encodedMarker: Supplier<String?>, decoder: MarkerDecoder,
               onFailure: Consumer<String>): ApiKeyRead {
        val deletionPending = CredentialMigration.deletionPending(dir)
        var storeExists = false
        var stored: String? = null
        var storageFailed = false
        if (!deletionPending) {
            storeExists = store.exists()
            if (storeExists) {
                try {
                    stored = store.read()
                } catch (e: SecureCredentialStore.CredentialStoreException) {
                    storageFailed = true
                    onFailure.accept("Stored API key could not be decrypted (" + e.message
                            + "); re-enter it in post-processing settings")
                }
            }
        }
        var legacy: String? = null
        if (!deletionPending && !storeExists) {
            val encoded = encodedMarker.get()
            if (encoded != null && !encoded.isEmpty()) {
                legacy = decoder.decode(encoded)
                if (legacy == null) {
                    storageFailed = true
                    onFailure.accept("Failed to decode API key from marker")
                }
            }
        }
        return result(deletionPending, storeExists, stored, legacy, storageFailed)
    }

    @JvmStatic
    fun result(deletionPending: Boolean, storeExists: Boolean,
               storedValue: String?, legacyValue: String?, storageFailed: Boolean): ApiKeyRead {
        val key = resolve(deletionPending, storeExists, storedValue, legacyValue)
        if (!key.isEmpty()) return ApiKeyRead.loaded(key)

        if (deletionPending) return ApiKeyRead.absent()
        return if (storageFailed) ApiKeyRead.unreadable() else ApiKeyRead.absent()
    }
}
