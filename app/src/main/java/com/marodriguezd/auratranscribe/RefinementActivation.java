package com.marodriguezd.auratranscribe;

import android.app.Activity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * One-tap activation of the refinement stage after a loose model install
 * (Wispr-parity plan, Block 1): a user who installs a speech model outside
 * a pack lands on the ASR stage alone, even when an on-device cleanup
 * model is already on the phone and could refine every dictation. The
 * offer appears only at the moment an install finishes, and only when
 * activation would actually work — the resolver says refinement is off,
 * a present local model fits the device tier and the local engine loads.
 * With no local model present there is nothing to offer and nothing is
 * shown; the pack path already covers the guided setup.
 */
final class RefinementActivation {

    private RefinementActivation() {
    }

    /**
     * Which present local model one-tap activation would use: the active
     * model when it is among the present ones and fits the device tier,
     * otherwise the smallest present model that fits. A model the local
     * stage would refuse as too large is never chosen. Pure — the caller
     * passes only header-validated entries.
     */
    static String chooseModel(List<LocalLlmModelStore.ModelEntry> present,
                              String activeName,
                              DeviceMemoryPolicy.RamTier tier) {
        if (present == null || present.isEmpty()) return null;
        String smallestFitting = null;
        long smallestSize = Long.MAX_VALUE;
        for (LocalLlmModelStore.ModelEntry entry : present) {
            if (entry == null || entry.name == null) continue;
            if (DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes)
                    == DeviceMemoryPolicy.ModelFit.TOO_LARGE) continue;
            if (entry.name.equals(activeName)) return entry.name;
            if (entry.sizeBytes < smallestSize) {
                smallestSize = entry.sizeBytes;
                smallestFitting = entry.name;
            }
        }
        return smallestFitting;
    }

    /**
     * The model one-tap activation would use right now, or null when no
     * present on-device model can run on this device. Reads the models
     * directory and the candidate files' headers — call off the main
     * thread.
     */
    static String probeActivatableModel(SettingsManager settings) {
        if (!LocalLlmBridge.isNativeAvailable()) return null;
        LocalLlmModelStore store = settings.getLocalLlmModelStore();
        List<LocalLlmModelStore.ModelEntry> usable = new ArrayList<>();
        for (LocalLlmModelStore.ModelEntry entry : store.listModels()) {
            File file = new File(store.getModelsDir(), entry.name);
            if (LocalLlmModelStore.isValidGgufHeader(file)) usable.add(entry);
        }
        return chooseModel(usable, store.getActiveModelName(),
                settings.getDeviceRamTier());
    }

    /**
     * The activation tail, mirroring the pack activation in
     * {@code ModelDownloadService}: make the model the active one, select
     * the on-device provider, then switch post-processing on — in that
     * order, because enabling resolves against the selected provider.
     */
    static void activateWithModel(SettingsManager settings, String modelFileName) {
        LocalLlmModelStore store = settings.getLocalLlmModelStore();
        if (!modelFileName.equals(store.getActiveModelName())) {
            store.setActiveModel(modelFileName);
        }
        settings.setProviderId(SettingsManager.PROVIDER_LOCAL_LLM);
        settings.setPostProcessEnabled(true);
    }

    /**
     * Shows the activation offer when refinement currently resolves off
     * and a local model could switch it on. Silent in every other case:
     * refinement already on, or nothing on the device to activate with.
     */
    static void offerIfUseful(Activity activity, SettingsManager settings,
                              Executor uiExecutor, Runnable onActivated) {
        settings.readPostProcessEnabled(uiExecutor, enabled -> {
            if (enabled || activity.isFinishing() || activity.isDestroyed()) return;
            new Thread(() -> {
                String model = probeActivatableModel(settings);
                if (model == null) return;
                uiExecutor.execute(
                        () -> showOffer(activity, settings, model, onActivated));
            }, "refinement-offer-probe").start();
        });
    }

    private static void showOffer(Activity activity, SettingsManager settings,
                                  String modelFileName, Runnable onActivated) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.refine_offer_title)
                .setMessage(activity.getString(R.string.refine_offer_body, modelFileName))
                .setPositiveButton(R.string.refine_offer_enable, (d, w) -> {
                    activateWithModel(settings, modelFileName);
                    UiNotify.longToast(activity, R.string.refine_activated_toast);
                    if (onActivated != null) onActivated.run();
                })
                .setNegativeButton(R.string.refine_offer_not_now, null)
                .show();
    }
}
