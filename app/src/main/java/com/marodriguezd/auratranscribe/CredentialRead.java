package com.marodriguezd.auratranscribe;

import java.io.File;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class CredentialRead {
    private CredentialRead() {
    }

    static String resolve(boolean deletionPending, boolean storeExists,
                          String storedValue, String legacyValue) {
        if (deletionPending) return "";
        if (storeExists) return storedValue != null ? storedValue : "";
        return legacyValue != null ? legacyValue : "";
    }

    interface MarkerDecoder {
        String decode(String encoded);
    }

    static ApiKeyRead gather(File dir, SecureCredentialStore store,
                             Supplier<String> encodedMarker, MarkerDecoder decoder,
                             Consumer<String> onFailure) {
        boolean deletionPending = CredentialMigration.deletionPending(dir);
        boolean storeExists = false;
        String stored = null;
        boolean storageFailed = false;
        if (!deletionPending) {
            storeExists = store.exists();
            if (storeExists) {
                try {
                    stored = store.read();
                } catch (SecureCredentialStore.CredentialStoreException e) {
                    storageFailed = true;
                    onFailure.accept("Stored API key could not be decrypted (" + e.getMessage()
                            + "); re-enter it in post-processing settings");
                }
            }
        }
        String legacy = null;
        if (!deletionPending && !storeExists) {
            String encoded = encodedMarker.get();
            if (encoded != null && !encoded.isEmpty()) {
                legacy = decoder.decode(encoded);
                if (legacy == null) {
                    storageFailed = true;
                    onFailure.accept("Failed to decode API key from marker");
                }
            }
        }
        return result(deletionPending, storeExists, stored, legacy, storageFailed);
    }

    static ApiKeyRead result(boolean deletionPending, boolean storeExists,
                             String storedValue, String legacyValue, boolean storageFailed) {
        String key = resolve(deletionPending, storeExists, storedValue, legacyValue);
        if (!key.isEmpty()) return ApiKeyRead.loaded(key);

        if (deletionPending) return ApiKeyRead.absent();
        return storageFailed ? ApiKeyRead.unreadable() : ApiKeyRead.absent();
    }
}
