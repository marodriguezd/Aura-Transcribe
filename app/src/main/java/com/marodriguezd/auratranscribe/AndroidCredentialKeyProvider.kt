package com.marodriguezd.auratranscribe

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.KeyStoreException

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class AndroidCredentialKeyProvider : SecureCredentialStore.KeyProvider {
    @Throws(GeneralSecurityException::class)
    override fun get(): SecretKey {
        synchronized(GENERATION_LOCK) {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            try {
                keyStore.load(null)
            } catch (e: IOException) {
                throw KeyStoreException("Could not open the Android Keystore", e)
            }
            val existing = keyStore.getKey(KEY_ALIAS, null)
            if (existing is SecretKey) return existing
            val generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build())
            return generator.generateKey()
        }
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "aura_transcribe_credential_key"

        private val GENERATION_LOCK = Any()
    }
}
