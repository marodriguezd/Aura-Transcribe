package dev.notune.transcribe;

import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.format.Formatter;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.InputStream;
import java.util.List;

final class LocalModelSettings {

    private final SettingsManager settings;
    private final PostProcessSettingsActivity host;

    LocalModelSettings(SettingsManager settings, PostProcessSettingsActivity host) {
        this.settings = settings;
        this.host = host;
    }

    void showSummaryAsync() {
        host.localModelExecutor.execute(() -> {
            LocalLlmModelStore store = settings.getLocalLlmModelStore();
            File active = store.resolveActiveModelFile();
            boolean valid = active != null;
            DeviceMemoryPolicy.RamTier tier = settings.getDeviceRamTier();
            String summary;
            if (valid) {
                DeviceMemoryPolicy.ModelFit fit =
                        DeviceMemoryPolicy.evaluateModelFit(tier, active.length());
                String base = host.getString(R.string.pp_local_model_label) + ": "
                        + active.getName() + " ("
                        + Formatter.formatShortFileSize(host, active.length()) + ")";
                String fitNote = formatModelFitNote(fit);
                summary = fitNote.isEmpty() ? base : base + "\n" + fitNote;
            } else {
                summary = host.getString(R.string.pp_local_model_none);
            }
            final String finalSummary = summary;
            host.mainHandler.post(() -> {
                if (host.isGone()) return;
                host.setLocalModelSummary(finalSummary, valid);
            });
        });
    }

    void showModelsDialog() {
        host.localModelExecutor.execute(() -> {
            LocalLlmModelStore store = settings.getLocalLlmModelStore();
            List<LocalLlmModelStore.ModelEntry> models = store.listModels();
            String activeName = store.getActiveModelName();
            DeviceMemoryPolicy.RamTier tier = settings.getDeviceRamTier();
            host.mainHandler.post(() -> {
                if (host.isGone()) return;
                MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(host)
                        .setTitle(R.string.pp_local_models_title)
                        .setPositiveButton(R.string.pp_local_models_import, (d, w) -> {
                            if (host.isGone()) return;
                            host.pickLocalModelLauncher.launch(new String[]{"*/*"});
                        })
                        .setNeutralButton(R.string.pp_local_models_recommended, (d, w) -> {
                            if (host.isGone()) return;
                            showRecommendedDialog();
                        })
                        .setNegativeButton(android.R.string.ok, null);

                if (models.isEmpty()) {
                    builder.setMessage(R.string.pp_local_models_empty);
                } else {
                    CharSequence[] items = new CharSequence[models.size()];
                    for (int i = 0; i < models.size(); i++) {
                        LocalLlmModelStore.ModelEntry entry = models.get(i);
                        String prefix = entry.name.equals(activeName) ? "\u2713 " : "";
                        String line = prefix + entry.name + " ("
                                + Formatter.formatShortFileSize(host, entry.sizeBytes) + ")";
                        String fitNote = formatModelFitNote(
                                DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes));
                        items[i] = fitNote.isEmpty() ? line : line + "\n" + fitNote;
                    }
                    builder.setItems(items, (d, which) -> {
                        if (host.isGone()) return;
                        if (which >= 0 && which < models.size()) {
                            showModelActionsDialog(models.get(which).name);
                        }
                    });
                }
                builder.show();
            });
        });
    }

    void importUri(Uri uri) {
        host.btnManageLocalModels.setEnabled(false);
        host.localModelExecutor.execute(() -> {
            final String displayName = querySafDisplayName(uri);
            final long declaredSize = querySafFileSize(uri);
            if (!LocalLlmModelStore.isValidFileName(displayName)) {
                postImportFailure("invalid .gguf filename");
                return;
            }
            host.mainHandler.post(() -> {
                if (host.isGone()) return;
                UiNotify.shortToast(host, R.string.pp_local_model_importing);
            });
            ModelImportHelper.ImportResult result;
            try (InputStream in = host.getContentResolver().openInputStream(uri)) {
                LocalLlmModelStore store = settings.getLocalLlmModelStore();
                result = store.importFromStream(in, displayName, declaredSize, null);
                if (result.success) store.setActiveModel(displayName);
            } catch (Exception e) {
                result = ModelImportHelper.ImportResult.error(
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
            final ModelImportHelper.ImportResult finalResult = result;
            host.mainHandler.post(() -> {
                if (host.isGone()) return;
                host.btnManageLocalModels.setEnabled(true);
                if (finalResult.success) {
                    UiNotify.longToast(host,
                            host.getString(R.string.pp_local_model_imported, displayName));
                    showSummaryAsync();
                } else {
                    String err = finalResult.errorMessage != null
                            ? finalResult.errorMessage : "unknown error";
                    UiNotify.longToast(host,
                            host.getString(R.string.pp_local_model_import_failed, err));
                }
            });
        });
    }

    private void postImportFailure(String reason) {
        host.mainHandler.post(() -> {
            if (host.isGone()) return;
            host.btnManageLocalModels.setEnabled(true);
            UiNotify.longToast(host,
                    host.getString(R.string.pp_local_model_import_failed, reason));
        });
    }

    private String formatModelFitNote(DeviceMemoryPolicy.ModelFit fit) {
        if (fit == DeviceMemoryPolicy.ModelFit.TIGHT_WARNING) {
            return host.getString(R.string.pp_local_model_fit_tight);
        }
        if (fit == DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return host.getString(R.string.pp_local_model_fit_too_large);
        }
        return "";
    }

    private void showModelActionsDialog(final String fileName) {
        new MaterialAlertDialogBuilder(host)
                .setTitle(fileName)
                .setPositiveButton(R.string.pp_local_model_use, (d, w) ->
                        host.localModelExecutor.execute(() -> {
                            settings.getLocalLlmModelStore().setActiveModel(fileName);
                            host.mainHandler.post(() -> {
                                if (host.isGone()) return;
                                UiNotify.shortToast(host, host.getString(
                                        R.string.pp_local_model_selected, fileName));
                                showSummaryAsync();
                            });
                        }))
                .setNegativeButton(R.string.pp_prompt_delete, (d, w) ->
                        confirmDelete(fileName))
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmDelete(final String fileName) {
        new MaterialAlertDialogBuilder(host)
                .setTitle(R.string.pp_local_model_delete_title)
                .setMessage(host.getString(R.string.pp_local_model_delete_message, fileName))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_delete, (d, w) ->
                        host.localModelExecutor.execute(() -> {
                            LocalLlmModelStore store = settings.getLocalLlmModelStore();
                            boolean wasActive = fileName.equals(store.getActiveModelName());
                            if (wasActive) LocalLlmBridge.unloadIfLoaded();
                            store.deleteModel(fileName);
                            host.mainHandler.post(() -> {
                                if (host.isGone()) return;
                                UiNotify.shortToast(host,
                                        R.string.pp_local_model_deleted);
                                showSummaryAsync();
                            });
                        }))
                .show();
    }

    /**
     * The recommended companions now come from {@link LlmDownloadCatalog}
     * and download inside the app (verified SHA-256, progress
     * notification) instead of opening the browser at unpinned
     * repository pages. Manual import stays as the advanced path.
     */
    private void showRecommendedDialog() {
        host.localModelExecutor.execute(() -> {
            List<LocalLlmModelStore.ModelEntry> installed =
                    settings.getLocalLlmModelStore().listModels();
            DeviceMemoryPolicy.RamTier tier = settings.getDeviceRamTier();
            LlmDownloadCatalog.Entry[] entries = LlmDownloadCatalog.entries();
            host.mainHandler.post(() -> {
                if (host.isGone()) return;
                CharSequence[] items = new CharSequence[entries.length];
                for (int i = 0; i < entries.length; i++) {
                    items[i] = recommendedItemText(entries[i], installed, tier);
                }
                new MaterialAlertDialogBuilder(host)
                        .setTitle(R.string.pp_local_models_recommended_title)
                        .setItems(items, (d, which) -> {
                            if (host.isGone()) return;
                            if (which >= 0 && which < entries.length) {
                                onRecommendedTapped(entries[which], installed, tier);
                            }
                        })
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            });
        });
    }

    private String recommendedItemText(LlmDownloadCatalog.Entry entry,
                                       List<LocalLlmModelStore.ModelEntry> installed,
                                       DeviceMemoryPolicy.RamTier tier) {
        StringBuilder text = new StringBuilder(entry.displayName)
                .append(" (")
                .append(Formatter.formatShortFileSize(host, entry.sizeBytes))
                .append(")\n")
                .append(host.getString(descResFor(entry.key)));
        if (isInstalledVerified(entry, installed)) {
            text.append('\n').append(host.getString(R.string.modelpack_status_installed));
        } else if (isPresentWithCatalogSize(entry, installed)) {
            // Right name, right size, but never proven against the
            // pinned hash in this install: say so instead of calling
            // it installed. Tapping it routes through the download
            // service, which hashes it on demand.
            text.append('\n').append(host.getString(R.string.pp_local_model_unverified));
        } else {
            String fitNote = formatModelFitNote(
                    DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes));
            if (!fitNote.isEmpty()) text.append('\n').append(fitNote);
        }
        return text.toString();
    }

    /** A file with the catalog's name and exact size is on the phone. */
    private static boolean isPresentWithCatalogSize(
            LlmDownloadCatalog.Entry entry, List<LocalLlmModelStore.ModelEntry> installed) {
        for (LocalLlmModelStore.ModelEntry model : installed) {
            if (model.name.equals(entry.fileName) && model.sizeBytes == entry.sizeBytes) {
                return true;
            }
        }
        return false;
    }

    /**
     * "Installed" means verified: the file is present with the
     * catalog's size AND carries a valid verified-install mark (see
     * {@link VerifiedInstalls}). Name and size alone proved presence
     * only — a same-size stranger used to be offered for selection
     * here as if it were the pinned model.
     */
    private boolean isInstalledVerified(
            LlmDownloadCatalog.Entry entry, List<LocalLlmModelStore.ModelEntry> installed) {
        if (!isPresentWithCatalogSize(entry, installed)) return false;
        File file = new File(
                settings.getLocalLlmModelStore().getModelsDir(), entry.fileName);
        return VerifiedInstalls.hasValidMark(file, entry.sha256);
    }

    private void onRecommendedTapped(LlmDownloadCatalog.Entry entry,
                                     List<LocalLlmModelStore.ModelEntry> installed,
                                     DeviceMemoryPolicy.RamTier tier) {
        if (isInstalledVerified(entry, installed)) {
            host.localModelExecutor.execute(() -> {
                settings.getLocalLlmModelStore().setActiveModel(entry.fileName);
                host.mainHandler.post(() -> {
                    if (host.isGone()) return;
                    UiNotify.shortToast(host, host.getString(
                            R.string.pp_local_model_selected, entry.fileName));
                    showSummaryAsync();
                });
            });
            return;
        }
        // Not verified (absent, wrong size, or present without a
        // valid mark): the service path settles it — it hashes a
        // present file on demand and only downloads what fails.
        if (DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes)
                == DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            // The row already carries this fit note; a tap must not
            // spend the user's data and storage on a download the
            // local path would refuse to run (PostProcessor rejects
            // TOO_LARGE models at use).
            UiNotify.longToast(host, R.string.pp_local_model_fit_too_large);
            return;
        }
        ModelDownloadService.Snapshot snapshot = ModelDownloadService.snapshot();
        if (snapshot.isActive()) {
            UiNotify.shortToast(host, host.getString(
                    R.string.model_download_busy, snapshot.displayName));
            return;
        }
        host.startLlmDownloadWithPermission(() -> ModelDownloadService.startLlmDownload(
                host, entry.key, entry.displayName));
    }

    private static int descResFor(String key) {
        switch (key) {
            case LlmDownloadCatalog.QWEN3_06B:
                return R.string.pp_local_model_desc_qwen3_06b;
            case LlmDownloadCatalog.QWEN3_17B:
                return R.string.pp_local_model_desc_qwen3_17b;
            case LlmDownloadCatalog.QWEN3_4B:
                return R.string.pp_local_model_desc_qwen3_4b;
            case LlmDownloadCatalog.SMOLLM3_3B:
            default:
                return R.string.pp_local_model_desc_smollm3_3b;
        }
    }

    private ModelDownloadService.Status lastDownloadStatus = ModelDownloadService.Status.IDLE;

    /**
     * Renders companion-download state in the local-model summary.
     * Pack downloads and speech-model downloads are not this screen's
     * business and are ignored. {@code silent} seeds the state without
     * toasts (entering the screen mid- or post-download).
     */
    void onDownloadState(ModelDownloadService.Snapshot snapshot, boolean silent) {
        if (host.isGone()) return;
        boolean transition = snapshot.status != lastDownloadStatus;
        lastDownloadStatus = snapshot.status;
        if (snapshot.kind != ModelDownloadService.Kind.LLM || snapshot.packTitle != null) {
            return;
        }
        switch (snapshot.status) {
            case DOWNLOADING:
                host.setLocalModelProgressText(snapshot.percent >= 0
                        ? host.getString(R.string.model_download_progress,
                                snapshot.displayName, snapshot.percent)
                        : host.getString(R.string.model_download_downloading,
                                snapshot.displayName));
                break;
            case VERIFYING:
                host.setLocalModelProgressText(host.getString(
                        R.string.model_download_verifying, snapshot.displayName));
                break;
            case DONE:
                if (transition && !silent) {
                    UiNotify.longToast(host, host.getString(
                            R.string.model_download_done, snapshot.displayName));
                    selectDownloadedModel(snapshot);
                }
                showSummaryAsync();
                break;
            case ERROR:
                if (transition && !silent) {
                    UiNotify.longToast(host, host.getString(
                            snapshot.failure == ModelDownloadService.Failure.CHECKSUM
                                    ? R.string.model_download_checksum_failed
                                    : snapshot.failure == ModelDownloadService.Failure.SPACE
                                            ? R.string.model_download_no_space
                                            : R.string.model_download_failed,
                            snapshot.displayName));
                }
                showSummaryAsync();
                break;
            case CANCELLED:
                if (transition && !silent) {
                    UiNotify.shortToast(host, host.getString(
                            R.string.model_download_cancelled, snapshot.displayName));
                }
                showSummaryAsync();
                break;
            case IDLE:
            default:
                break;
        }
    }

    /**
     * A finished loose companion download becomes the active local
     * model, like a manual import does: the user just waited for this
     * file, so leaving it unselected — and making them reopen the
     * dialog to tap it again — would be a second, hidden step. Only a
     * completion observed live counts; a DONE snapshot seeded on
     * entering the screen must not override a choice made since. The
     * write is enqueued on the same single-thread executor the DONE
     * branch's {@link #showSummaryAsync()} follows on, so the summary
     * already shows the new active model.
     */
    private void selectDownloadedModel(ModelDownloadService.Snapshot snapshot) {
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.forKey(snapshot.modelKey);
        if (entry == null) return;
        host.localModelExecutor.execute(() ->
                settings.getLocalLlmModelStore().setActiveModel(entry.fileName));
    }

    private String querySafDisplayName(Uri uri) {
        try (Cursor cursor = host.getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String raw = cursor.getString(idx);
                    if (raw != null) {
                        int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
                        return (slash >= 0 ? raw.substring(slash + 1) : raw).trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private long querySafFileSize(Uri uri) {
        try (Cursor cursor = host.getContentResolver().query(
                uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cursor.isNull(idx)) return cursor.getLong(idx);
            }
        } catch (Exception ignored) {
        }
        return -1L;
    }
}
