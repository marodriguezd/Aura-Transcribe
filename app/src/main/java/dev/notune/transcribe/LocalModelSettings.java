package dev.notune.transcribe;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.provider.OpenableColumns;
import android.text.format.Formatter;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;

final class LocalModelSettings {
    interface Host {
        Context context();

        ExecutorService executor();

        Handler handler();

        boolean isGone();

        void setSummary(String summary, boolean hasValidModel);

        void setManageEnabled(boolean enabled);

        void launchModelPicker();
    }

    private static final class LocalModelLink {
        final String name;
        final int descRes;
        final String url;

        LocalModelLink(String name, int descRes, String url) {
            this.name = name;
            this.descRes = descRes;
            this.url = url;
        }
    }

    private static final LocalModelLink[] RECOMMENDED_LOCAL_MODELS = new LocalModelLink[] {
            new LocalModelLink(
                    "Qwen3 0.6B (GGUF)",
                    R.string.pp_local_model_desc_qwen3_06b,
                    "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF"),
            new LocalModelLink(
                    "Qwen3 1.7B (GGUF)",
                    R.string.pp_local_model_desc_qwen3_17b,
                    "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF"),
            new LocalModelLink(
                    "Qwen3 4B (GGUF)",
                    R.string.pp_local_model_desc_qwen3_4b,
                    "https://huggingface.co/Qwen/Qwen3-4B-GGUF"),
    };

    private final SettingsManager settings;
    private final Host host;

    LocalModelSettings(SettingsManager settings, Host host) {
        this.settings = settings;
        this.host = host;
    }

    void showSummaryAsync() {
        host.executor().execute(() -> {
            LocalLlmModelStore store = settings.getLocalLlmModelStore();
            File active = store.resolveActiveModelFile();
            boolean valid = active != null;
            DeviceMemoryPolicy.RamTier tier = settings.getDeviceRamTier();
            String summary;
            if (valid) {
                DeviceMemoryPolicy.ModelFit fit =
                        DeviceMemoryPolicy.evaluateModelFit(tier, active.length());
                String base = host.context().getString(R.string.pp_local_model_label) + ": "
                        + active.getName() + " ("
                        + Formatter.formatShortFileSize(host.context(), active.length()) + ")";
                String fitNote = formatModelFitNote(fit);
                summary = fitNote.isEmpty() ? base : base + "\n" + fitNote;
            } else {
                summary = host.context().getString(R.string.pp_local_model_none);
            }
            final String finalSummary = summary;
            host.handler().post(() -> {
                if (host.isGone()) return;
                host.setSummary(finalSummary, valid);
            });
        });
    }

    void showModelsDialog() {
        host.executor().execute(() -> {
            LocalLlmModelStore store = settings.getLocalLlmModelStore();
            List<LocalLlmModelStore.ModelEntry> models = store.listModels();
            String activeName = store.getActiveModelName();
            DeviceMemoryPolicy.RamTier tier = settings.getDeviceRamTier();
            host.handler().post(() -> {
                if (host.isGone()) return;
                MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(host.context())
                        .setTitle(R.string.pp_local_models_title)
                        .setPositiveButton(R.string.pp_local_models_import, (d, w) -> {
                            if (host.isGone()) return;
                            host.launchModelPicker();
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
                                + Formatter.formatShortFileSize(host.context(), entry.sizeBytes) + ")";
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
        host.setManageEnabled(false);
        host.executor().execute(() -> {
            final String displayName = querySafDisplayName(uri);
            final long declaredSize = querySafFileSize(uri);
            if (!LocalLlmModelStore.isValidFileName(displayName)) {
                postImportFailure("invalid .gguf filename");
                return;
            }
            host.handler().post(() -> {
                if (host.isGone()) return;
                UiNotify.shortToast(host.context(), R.string.pp_local_model_importing);
            });
            ModelImportHelper.ImportResult result;
            try (InputStream in = host.context().getContentResolver().openInputStream(uri)) {
                LocalLlmModelStore store = settings.getLocalLlmModelStore();
                result = store.importFromStream(in, displayName, declaredSize, null);
                if (result.success) store.setActiveModel(displayName);
            } catch (Exception e) {
                result = ModelImportHelper.ImportResult.error(
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
            final ModelImportHelper.ImportResult finalResult = result;
            host.handler().post(() -> {
                if (host.isGone()) return;
                host.setManageEnabled(true);
                if (finalResult.success) {
                    UiNotify.longToast(host.context(),
                            host.context().getString(R.string.pp_local_model_imported, displayName));
                    showSummaryAsync();
                } else {
                    String err = finalResult.errorMessage != null
                            ? finalResult.errorMessage : "unknown error";
                    UiNotify.longToast(host.context(),
                            host.context().getString(R.string.pp_local_model_import_failed, err));
                }
            });
        });
    }

    private void postImportFailure(String reason) {
        host.handler().post(() -> {
            if (host.isGone()) return;
            host.setManageEnabled(true);
            UiNotify.longToast(host.context(),
                    host.context().getString(R.string.pp_local_model_import_failed, reason));
        });
    }

    private String formatModelFitNote(DeviceMemoryPolicy.ModelFit fit) {
        if (fit == DeviceMemoryPolicy.ModelFit.TIGHT_WARNING) {
            return host.context().getString(R.string.pp_local_model_fit_tight);
        }
        if (fit == DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return host.context().getString(R.string.pp_local_model_fit_too_large);
        }
        return "";
    }

    private void showModelActionsDialog(final String fileName) {
        new MaterialAlertDialogBuilder(host.context())
                .setTitle(fileName)
                .setPositiveButton(R.string.pp_local_model_use, (d, w) ->
                        host.executor().execute(() -> {
                            settings.getLocalLlmModelStore().setActiveModel(fileName);
                            host.handler().post(() -> {
                                if (host.isGone()) return;
                                UiNotify.shortToast(host.context(), host.context().getString(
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
        new MaterialAlertDialogBuilder(host.context())
                .setTitle(R.string.pp_local_model_delete_title)
                .setMessage(host.context().getString(R.string.pp_local_model_delete_message, fileName))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_delete, (d, w) ->
                        host.executor().execute(() -> {
                            LocalLlmModelStore store = settings.getLocalLlmModelStore();
                            boolean wasActive = fileName.equals(store.getActiveModelName());
                            if (wasActive) LocalLlmBridge.unloadIfLoaded();
                            store.deleteModel(fileName);
                            host.handler().post(() -> {
                                if (host.isGone()) return;
                                UiNotify.shortToast(host.context(),
                                        R.string.pp_local_model_deleted);
                                showSummaryAsync();
                            });
                        }))
                .show();
    }

    private void showRecommendedDialog() {
        CharSequence[] items = new CharSequence[RECOMMENDED_LOCAL_MODELS.length];
        for (int i = 0; i < RECOMMENDED_LOCAL_MODELS.length; i++) {
            LocalModelLink link = RECOMMENDED_LOCAL_MODELS[i];
            items[i] = link.name + "\n" + host.context().getString(link.descRes);
        }
        new MaterialAlertDialogBuilder(host.context())
                .setTitle(R.string.pp_local_models_recommended_title)
                .setItems(items, (d, which) -> {
                    if (host.isGone()) return;
                    if (which >= 0 && which < RECOMMENDED_LOCAL_MODELS.length) {
                        Intent view = new Intent(Intent.ACTION_VIEW,
                                Uri.parse(RECOMMENDED_LOCAL_MODELS[which].url));
                        try {
                            host.context().startActivity(view);
                        } catch (android.content.ActivityNotFoundException e) {
                            UiNotify.shortToast(host.context(), R.string.models_no_browser);
                        }
                    }
                })
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private String querySafDisplayName(Uri uri) {
        try (Cursor cursor = host.context().getContentResolver().query(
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
        try (Cursor cursor = host.context().getContentResolver().query(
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
