package com.marodriguezd.auratranscribe;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class SecureCredentialStore {
    static final String FILE_NAME = "pp_api_key_enc";
    static final String LEGACY_MARKER_FILE = "pp_api_key";
    static final String FORMAT_PREFIX = "v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    interface KeyProvider {
        SecretKey get() throws GeneralSecurityException;
    }

    static final class CredentialStoreException extends Exception {
        CredentialStoreException(String message) { super(message); }
        CredentialStoreException(String message, Throwable cause) { super(message, cause); }
    }

    enum MigrationOutcome { NOT_NEEDED, MIGRATED, NO_LEGACY, LEGACY_UNREADABLE, FAILED }

    private final File dir;
    private final KeyProvider keyProvider;
    private final String fileName;

    SecureCredentialStore(File dir, KeyProvider keyProvider) {
        this(dir, keyProvider, FILE_NAME);
    }

    /**
     * A store for a second, independent credential (e.g. the cloud ASR
     * API key). The encryption, format and verify-after-write behaviour
     * are identical; only the backing file differs. The legacy-marker
     * migration methods below remain specific to the post-processing
     * credential and are only ever called on the default store.
     */
    SecureCredentialStore(File dir, KeyProvider keyProvider, String fileName) {
        if (dir == null || keyProvider == null) throw new IllegalArgumentException("dir and keyProvider are required");
        if (fileName == null || fileName.isEmpty()) throw new IllegalArgumentException("fileName is required");
        this.dir = dir;
        this.keyProvider = keyProvider;
        this.fileName = fileName;
    }

    static String encryptToString(SecretKey key, String plaintext) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        Base64.Encoder b64 = Base64.getEncoder();
        return FORMAT_PREFIX + b64.encodeToString(cipher.getIV()) + ":"
                + b64.encodeToString(cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
    }

    static String decryptFromString(SecretKey key, String stored)
            throws CredentialStoreException, GeneralSecurityException {
        if (stored == null || stored.isEmpty()) throw new CredentialStoreException("credential store is empty");
        if (!stored.startsWith(FORMAT_PREFIX)) {
            throw new CredentialStoreException("unsupported or corrupt credential format version");
        }
        String body = stored.substring(FORMAT_PREFIX.length());
        int separator = body.indexOf(':');
        if (separator <= 0 || separator == body.length() - 1) {
            throw new CredentialStoreException("truncated credential payload");
        }
        byte[] iv, ciphertext;
        try {
            Base64.Decoder b64 = Base64.getDecoder();
            iv = b64.decode(body.substring(0, separator));
            ciphertext = b64.decode(body.substring(separator + 1));
        } catch (IllegalArgumentException e) {
            throw new CredentialStoreException("credential payload is not valid base64", e);
        }
        if (iv.length == 0 || ciphertext.length == 0) {
            throw new CredentialStoreException("credential payload has empty fields");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        try {
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new CredentialStoreException("credential failed authentication", e);
        }
    }

    static boolean isLegacyFormat(String raw) {
        if (raw == null || raw.isEmpty() || raw.startsWith(FORMAT_PREFIX)) return false;
        try {
            return Base64.getDecoder().decode(raw).length > 0;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static String decodeLegacy(String raw) throws CredentialStoreException {
        if (!isLegacyFormat(raw)) throw new CredentialStoreException("legacy credential is not valid base64");
        return new String(Base64.getDecoder().decode(raw), StandardCharsets.UTF_8);
    }

    boolean exists() { return new File(dir, fileName).isFile(); }

    private static String reason(Throwable failure) { return failure.getClass().getSimpleName(); }

    void store(String secret) throws CredentialStoreException {
        if (secret == null || secret.isEmpty()) {
            throw new CredentialStoreException("refusing to store an empty credential");
        }
        String payload;
        try {
            payload = encryptToString(keyProvider.get(), secret);
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new CredentialStoreException("credential encryption failed (" + reason(e) + ")", e);
        }
        MarkerFileHelper.writeStringToFile(dir, fileName, payload);
        String written = MarkerFileHelper.readStringFromFile(dir, fileName, null);
        String verified = null;
        if (written != null) {
            try {
                verified = decryptFromString(keyProvider.get(), written);
            } catch (GeneralSecurityException | RuntimeException e) {
                throw new CredentialStoreException(
                        "encrypted credential could not be verified after writing (" + reason(e) + ")", e);
            }
        }
        if (!secret.equals(verified)) {
            throw new CredentialStoreException("encrypted credential could not be verified after writing");
        }
    }

    String read() throws CredentialStoreException {
        String stored = MarkerFileHelper.readStringFromFile(dir, fileName, null);
        if (stored == null || stored.isEmpty()) return null;
        try {
            return decryptFromString(keyProvider.get(), stored);
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new CredentialStoreException("credential could not be decrypted (" + reason(e) + ")", e);
        }
    }

    boolean delete() {
        File file = new File(dir, fileName);
        return !file.exists() || file.delete();
    }

    String readLegacyMarker() {
        String raw = MarkerFileHelper.readStringFromFile(dir, LEGACY_MARKER_FILE, null);
        return raw == null || raw.isEmpty() ? null : raw;
    }

    void deleteLegacyMarker() {
        File file = new File(dir, LEGACY_MARKER_FILE);
        if (file.exists()) file.delete();
    }

    MigrationOutcome migrateLegacyMarkerIfNeeded() {
        if (exists()) {
            try {
                if (read() != null) {
                    deleteLegacyMarker();
                    return MigrationOutcome.NOT_NEEDED;
                }
            } catch (CredentialStoreException e) {
            }
        }
        String raw = readLegacyMarker();
        if (raw == null) return MigrationOutcome.NO_LEGACY;
        String plaintext;
        try {
            plaintext = decodeLegacy(raw);
        } catch (CredentialStoreException e) {
            return MigrationOutcome.LEGACY_UNREADABLE;
        }
        if (plaintext.isEmpty()) {
            deleteLegacyMarker();
            return MigrationOutcome.NO_LEGACY;
        }
        try {
            store(plaintext);
        } catch (CredentialStoreException e) {
            return MigrationOutcome.FAILED;
        }
        deleteLegacyMarker();
        return MigrationOutcome.MIGRATED;
    }
}
