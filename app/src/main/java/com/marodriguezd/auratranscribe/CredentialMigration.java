package com.marodriguezd.auratranscribe;

import java.io.File;
import java.io.IOException;

final class CredentialMigration {
    static final String SENTINEL_NAME = "pp_api_key_migrated";
    private static final String TOMBSTONE = "deleted";

    interface LegacySources {
        boolean hasMarker();
        boolean deleteMarker();
        boolean hasLegacyEncrypted();
        LegacyRead readLegacyEncrypted();
        boolean deleteLegacyEncrypted();
        boolean hasLegacyPlain();
        String legacyPlain();
        boolean deleteLegacyPlain();
    }

    static final class LegacyRead {
        final boolean completed;
        final String key;
        LegacyRead(boolean completed, String key) {
            this.completed = completed;
            this.key = key;
        }
        static LegacyRead unavailable() { return new LegacyRead(false, null); }
    }

    interface Diagnostics {
        void warn(String message);
        void error(String message);
    }

    enum Outcome { UP_TO_DATE, MIGRATED, NOTHING_TO_IMPORT, LEGACY_COPY_RETAINED, DEFERRED }

    private final SecureCredentialStore store;
    private final LegacySources legacy;
    private final File filesDir;
    private final File sentinel;
    private final Diagnostics diagnostics;

    CredentialMigration(SecureCredentialStore store, LegacySources legacy,
                        File filesDir, Diagnostics diagnostics) {
        if (store == null || legacy == null || filesDir == null || diagnostics == null) {
            throw new IllegalArgumentException("store, legacy, filesDir and diagnostics are required");
        }
        this.store = store;
        this.legacy = legacy;
        this.filesDir = filesDir;
        this.sentinel = new File(filesDir, SENTINEL_NAME);
        this.diagnostics = diagnostics;
    }

    Outcome migrate() {
        if (isDeletionTombstone()) {
            diagnostics.warn("A deleted API key is still present in storage;"
                    + " finishing the deletion instead of re-importing it");
            return forget() ? Outcome.UP_TO_DATE : Outcome.DEFERRED;
        }
        if (store.exists()) {
            if (!anyLegacyCopyPresent()) return Outcome.UP_TO_DATE;
            if (storedCredentialIsReadable()) {
                return deleteLegacyCopies() ? Outcome.UP_TO_DATE : Outcome.LEGACY_COPY_RETAINED;
            }
            diagnostics.warn("Encrypted API key could not be read;"
                    + " the newest legacy copy will be used if one exists");
        }
        SecureCredentialStore.MigrationOutcome marker = store.migrateLegacyMarkerIfNeeded();
        if (marker == SecureCredentialStore.MigrationOutcome.MIGRATED) {
            return deleteLegacyCopies() ? Outcome.MIGRATED : Outcome.LEGACY_COPY_RETAINED;
        }
        if (marker == SecureCredentialStore.MigrationOutcome.LEGACY_UNREADABLE) {
            diagnostics.error("Legacy API key marker is unreadable; leaving it in place");
            return Outcome.DEFERRED;
        }
        if (marker == SecureCredentialStore.MigrationOutcome.FAILED) {
            diagnostics.warn("API key encryption unavailable; legacy credential preserved for retry");
            return Outcome.DEFERRED;
        }
        if (!legacy.hasLegacyEncrypted() && !legacy.hasLegacyPlain()) {
            touchSentinel();
            return Outcome.NOTHING_TO_IMPORT;
        }
        LegacyRead encryptedRead = legacy.readLegacyEncrypted();
        if (!encryptedRead.completed) {
            diagnostics.warn("Legacy encrypted API key store unavailable; will retry");
            return Outcome.DEFERRED;
        }
        String key = firstNonEmpty(encryptedRead.key,
                legacy.hasLegacyPlain() ? legacy.legacyPlain() : null);
        if (key == null) {
            touchSentinel();
            return Outcome.NOTHING_TO_IMPORT;
        }
        try {
            store.store(key);
        } catch (SecureCredentialStore.CredentialStoreException e) {
            diagnostics.warn("API key encryption unavailable; legacy credential preserved for retry");
            return Outcome.DEFERRED;
        }
        return deleteLegacyCopies() ? Outcome.MIGRATED : Outcome.LEGACY_COPY_RETAINED;
    }

    boolean forget() {
        boolean tombstoneWritten = writeTombstone();
        boolean complete = store.delete() && tombstoneWritten;
        if (!deleteLegacyCopies()) complete = false;
        if (complete) clearTombstone();
        return complete;
    }

    boolean store(String key) {
        boolean wasTombstone = isDeletionTombstone();
        // Lift the tombstone BEFORE persisting, never after: a key written
        // while the tombstone still stands would be removed by the next
        // migrate() pass, which reads the tombstone as "finish the deletion".
        // If the tombstone cannot be lifted, persist nothing, so the state on
        // disk stays exactly the one the failed save reports.
        if (wasTombstone && !clearTombstone()) {
            diagnostics.error("API key could not lift deletion tombstone; nothing was persisted");
            return false;
        }
        try {
            store.store(key);
        } catch (SecureCredentialStore.CredentialStoreException e) {
            diagnostics.error("API key could not be encrypted (" + e.getMessage() + "); nothing was persisted");
            if (wasTombstone) {
                // The save did not happen, so the deletion the tombstone
                // recorded is still the user's last word: put it back.
                writeTombstone();
            }
            return false;
        }
        if (!wasTombstone) clearTombstone();
        deleteLegacyCopies();
        return true;
    }

    private boolean anyLegacyCopyPresent() {
        return legacy.hasMarker() || legacy.hasLegacyEncrypted() || legacy.hasLegacyPlain();
    }

    private boolean storedCredentialIsReadable() {
        try {
            return store.read() != null;
        } catch (SecureCredentialStore.CredentialStoreException e) {
            diagnostics.warn("Encrypted API key unreadable (" + e.getMessage() + ")");
            return false;
        }
    }

    private boolean deleteLegacyCopies() {
        boolean complete = true;
        if (legacy.hasMarker() && !legacy.deleteMarker()) {
            diagnostics.warn("Legacy API key marker could not be removed; will retry");
            complete = false;
        }
        if (legacy.hasLegacyEncrypted() && !legacy.deleteLegacyEncrypted()) {
            diagnostics.warn("Legacy encrypted API key copy could not be removed; will retry");
            complete = false;
        }
        if (legacy.hasLegacyPlain() && !legacy.deleteLegacyPlain()) {
            diagnostics.warn("Legacy plaintext API key could not be removed; will retry");
            complete = false;
        }
        return complete;
    }

    static boolean deletionPending(File filesDir) {
        return TOMBSTONE.equals(MarkerFileHelper.readStringFromFile(filesDir, SENTINEL_NAME, null));
    }

    private boolean isDeletionTombstone() { return deletionPending(filesDir); }

    private boolean writeTombstone() {
        boolean written = MarkerFileHelper.writeStringToFile(filesDir, SENTINEL_NAME, TOMBSTONE);
        String stored = MarkerFileHelper.readStringFromFile(filesDir, SENTINEL_NAME, null);
        if (written && !TOMBSTONE.equals(stored)) written = false;
        if (!written) {
            diagnostics.warn("API key deletion tombstone could not be written;"
                    + " deletion not reported as complete");
        }
        return written;
    }

    private boolean clearTombstone() {
        if (sentinel.exists() && !sentinel.delete()) {
            diagnostics.warn("API key migration sentinel could not be reset");
            return false;
        }
        touchSentinel();
        return true;
    }

    private void touchSentinel() {
        if (sentinel.exists()) return;
        try {
            sentinel.createNewFile();
        } catch (IOException ignored) {
        }
    }

    private static String firstNonEmpty(String first, String second) {
        if (first != null && !first.isEmpty()) return first;
        return second != null && !second.isEmpty() ? second : null;
    }
}
