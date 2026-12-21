package com.marodriguezd.auratranscribe

import java.io.File
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureCredentialStore {
    interface KeyProvider {
        @Throws(GeneralSecurityException::class)
        fun get(): SecretKey
    }

    class CredentialStoreException : Exception {
        constructor(message: String?) : super(message)
        constructor(message: String?, cause: Throwable?) : super(message, cause)
    }

    enum class MigrationOutcome { NOT_NEEDED, MIGRATED, NO_LEGACY, LEGACY_UNREADABLE, FAILED }

    private val dir: File
    private val keyProvider: KeyProvider
    private val fileName: String

    constructor(dir: File?, keyProvider: KeyProvider?) : this(dir, keyProvider, FILE_NAME)

    /**
     * A store for a second, independent credential (e.g. the cloud ASR
     * API key). The encryption, format and verify-after-write behaviour
     * are identical; only the backing file differs. The legacy-marker
     * migration methods below remain specific to the post-processing
     * credential and are only ever called on the default store.
     */
    constructor(dir: File?, keyProvider: KeyProvider?, fileName: String?) {
        if (dir == null || keyProvider == null) throw IllegalArgumentException("dir and keyProvider are required")
        if (fileName == null || fileName.isEmpty()) throw IllegalArgumentException("fileName is required")
        this.dir = dir
        this.keyProvider = keyProvider
        this.fileName = fileName
    }

    fun exists(): Boolean = File(dir, fileName).isFile

    @Throws(CredentialStoreException::class)
    fun store(secret: String?) {
        if (secret == null || secret.isEmpty()) {
            throw CredentialStoreException("refusing to store an empty credential")
        }
        val payload: String
        try {
            payload = encryptToString(keyProvider.get(), secret)
        } catch (e: GeneralSecurityException) {
            throw CredentialStoreException("credential encryption failed (" + reason(e) + ")", e)
        } catch (e: RuntimeException) {
            throw CredentialStoreException("credential encryption failed (" + reason(e) + ")", e)
        }
        MarkerFileHelper.writeStringToFile(dir, fileName, payload)
        val written = MarkerFileHelper.readStringFromFile(dir, fileName, null)
        var verified: String? = null
        if (written != null) {
            try {
                verified = decryptFromString(keyProvider.get(), written)
            } catch (e: GeneralSecurityException) {
                throw CredentialStoreException(
                        "encrypted credential could not be verified after writing (" + reason(e) + ")", e)
            } catch (e: RuntimeException) {
                throw CredentialStoreException(
                        "encrypted credential could not be verified after writing (" + reason(e) + ")", e)
            }
        }
        if (secret != verified) {
            throw CredentialStoreException("encrypted credential could not be verified after writing")
        }
    }

    @Throws(CredentialStoreException::class)
    fun read(): String? {
        val stored = MarkerFileHelper.readStringFromFile(dir, fileName, null)
        if (stored == null || stored.isEmpty()) return null
        try {
            return decryptFromString(keyProvider.get(), stored)
        } catch (e: GeneralSecurityException) {
            throw CredentialStoreException("credential could not be decrypted (" + reason(e) + ")", e)
        } catch (e: RuntimeException) {
            throw CredentialStoreException("credential could not be decrypted (" + reason(e) + ")", e)
        }
    }

    fun delete(): Boolean {
        val file = File(dir, fileName)
        return !file.exists() || file.delete()
    }

    fun readLegacyMarker(): String? {
        val raw = MarkerFileHelper.readStringFromFile(dir, LEGACY_MARKER_FILE, null)
        return if (raw == null || raw.isEmpty()) null else raw
    }

    /** Deletes the legacy plaintext marker and returns whether it
     *  is verified absent afterwards (AGENTS section 19): a failed
     *  delete must never let a migration declare itself done over
     *  a plaintext key still on disk. */
    fun deleteLegacyMarker(): Boolean {
        val file = File(dir, LEGACY_MARKER_FILE)
        if (file.exists()) file.delete()
        return !file.exists()
    }

    fun migrateLegacyMarkerIfNeeded(): MigrationOutcome {
        if (exists()) {
            try {
                if (read() != null) {
                    deleteLegacyMarker()
                    return MigrationOutcome.NOT_NEEDED
                }
            } catch (e: CredentialStoreException) {
                // An unreadable store falls through to the legacy import below.
            }
        }
        val raw = readLegacyMarker() ?: return MigrationOutcome.NO_LEGACY
        val plaintext: String
        try {
            plaintext = decodeLegacy(raw)
        } catch (e: CredentialStoreException) {
            return MigrationOutcome.LEGACY_UNREADABLE
        }
        if (plaintext.isEmpty()) {
            deleteLegacyMarker()
            return MigrationOutcome.NO_LEGACY
        }
        try {
            store(plaintext)
        } catch (e: CredentialStoreException) {
            return MigrationOutcome.FAILED
        }
        // MIGRATED is declared only once the plaintext is verified
        // gone; if the delete failed, the honest outcome is FAILED
        // and the next launch retries (the encrypted copy exists).
        if (!deleteLegacyMarker()) return MigrationOutcome.FAILED
        return MigrationOutcome.MIGRATED
    }

    companion object {
        const val FILE_NAME = "pp_api_key_enc"
        const val LEGACY_MARKER_FILE = "pp_api_key"
        const val FORMAT_PREFIX = "v1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        @JvmStatic
        @Throws(GeneralSecurityException::class)
        fun encryptToString(key: SecretKey, plaintext: String): String {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val b64 = Base64.getEncoder()
            return FORMAT_PREFIX + b64.encodeToString(cipher.iv) + ":" +
                    b64.encodeToString(cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8)))
        }

        @JvmStatic
        @Throws(CredentialStoreException::class, GeneralSecurityException::class)
        fun decryptFromString(key: SecretKey, stored: String?): String {
            if (stored == null || stored.isEmpty()) throw CredentialStoreException("credential store is empty")
            if (!stored.startsWith(FORMAT_PREFIX)) {
                throw CredentialStoreException("unsupported or corrupt credential format version")
            }
            val body = stored.substring(FORMAT_PREFIX.length)
            val separator = body.indexOf(':')
            if (separator <= 0 || separator == body.length - 1) {
                throw CredentialStoreException("truncated credential payload")
            }
            val iv: ByteArray
            val ciphertext: ByteArray
            try {
                val b64 = Base64.getDecoder()
                iv = b64.decode(body.substring(0, separator))
                ciphertext = b64.decode(body.substring(separator + 1))
            } catch (e: IllegalArgumentException) {
                throw CredentialStoreException("credential payload is not valid base64", e)
            }
            if (iv.size == 0 || ciphertext.size == 0) {
                throw CredentialStoreException("credential payload has empty fields")
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            try {
                return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
            } catch (e: GeneralSecurityException) {
                throw CredentialStoreException("credential failed authentication", e)
            }
        }

        @JvmStatic
        fun isLegacyFormat(raw: String?): Boolean {
            if (raw == null || raw.isEmpty() || raw.startsWith(FORMAT_PREFIX)) return false
            try {
                return Base64.getDecoder().decode(raw).size > 0
            } catch (e: IllegalArgumentException) {
                return false
            }
        }

        @JvmStatic
        @Throws(CredentialStoreException::class)
        fun decodeLegacy(raw: String?): String {
            if (!isLegacyFormat(raw)) throw CredentialStoreException("legacy credential is not valid base64")
            return String(Base64.getDecoder().decode(raw), StandardCharsets.UTF_8)
        }

        @JvmStatic
        private fun reason(failure: Throwable): String = failure.javaClass.simpleName
    }
}
