package com.marodriguezd.auratranscribe

import android.app.Activity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.marodriguezd.auratranscribe.ui.theme.DialogGlassFrost
import java.io.File
import java.util.concurrent.Executor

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
object RefinementActivation {

    /**
     * Which present local model one-tap activation would use: the active
     * model when it is among the present ones and fits the device tier,
     * otherwise the smallest present model that fits. A model the local
     * stage would refuse as too large is never chosen. Pure — the caller
     * passes only header-validated entries.
     */
    @JvmStatic
    fun chooseModel(
        present: List<LocalLlmModelStore.ModelEntry>?,
        activeName: String?,
        tier: DeviceMemoryPolicy.RamTier
    ): String? {
        if (present == null || present.isEmpty()) return null
        var smallestFitting: String? = null
        var smallestSize = Long.MAX_VALUE
        for (entry in present) {
            if (entry == null || entry.name == null) continue
            if (DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes)
                == DeviceMemoryPolicy.ModelFit.TOO_LARGE
            ) continue
            if (entry.name == activeName) return entry.name
            if (entry.sizeBytes < smallestSize) {
                smallestSize = entry.sizeBytes
                smallestFitting = entry.name
            }
        }
        return smallestFitting
    }

    /**
     * The model one-tap activation would use right now, or null when no
     * present on-device model can run on this device. Reads the models
     * directory and the candidate files' headers — call off the main
     * thread.
     */
    @JvmStatic
    fun probeActivatableModel(settings: SettingsManager): String? {
        if (!LocalLlmRouter.PRODUCTION.isAvailable()) return null
        val store = settings.getLocalLlmModelStore()
        val usable = ArrayList<LocalLlmModelStore.ModelEntry>()
        for (entry in store.listModels()) {
            val file = File(store.getModelsDir(), entry.name)
            if (LocalLlmModelStore.isValidModelFile(file)) usable.add(entry)
        }
        return chooseModel(
            usable, store.activeModelName,
            settings.deviceRamTier
        )
    }

    /**
     * The activation tail, mirroring the pack activation in
     * `ModelDownloadService`: make the model the active one, select
     * the on-device provider, then switch post-processing on — in that
     * order, because enabling resolves against the selected provider.
     */
    @JvmStatic
    fun activateWithModel(settings: SettingsManager, modelFileName: String) {
        val store = settings.getLocalLlmModelStore()
        if (modelFileName != store.activeModelName) {
            store.setActiveModel(modelFileName)
        }
        settings.setProviderId(SettingsManager.PROVIDER_LOCAL_LLM)
        settings.setPostProcessEnabled(true)
    }

    /**
     * Shows the activation offer when refinement currently resolves off
     * and a local model could switch it on. Silent in every other case:
     * refinement already on, or nothing on the device to activate with.
     */
    @JvmStatic
    fun offerIfUseful(
        activity: Activity, settings: SettingsManager,
        uiExecutor: Executor, onActivated: Runnable?
    ) {
        settings.readPostProcessEnabled(uiExecutor) { enabled ->
            if (!enabled && !activity.isFinishing && !activity.isDestroyed) {
                Thread({
                    val model = probeActivatableModel(settings)
                    if (model != null) {
                        uiExecutor.execute {
                            showOffer(activity, settings, model, onActivated)
                        }
                    }
                }, "refinement-offer-probe").start()
            }
        }
    }

    private fun showOffer(
        activity: Activity, settings: SettingsManager,
        modelFileName: String, onActivated: Runnable?
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.refine_offer_title)
            .setMessage(activity.getString(R.string.refine_offer_body, modelFileName))
            .setPositiveButton(R.string.refine_offer_enable) { _, _ ->
                activateWithModel(settings, modelFileName)
                UiNotify.longToast(activity, R.string.refine_activated_toast)
                if (onActivated != null) onActivated.run()
            }
            .setNegativeButton(R.string.refine_offer_not_now, null)
            .show()
        DialogGlassFrost.apply(activity, dialog.window)
    }
}
