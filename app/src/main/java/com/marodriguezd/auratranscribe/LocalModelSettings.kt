package com.marodriguezd.auratranscribe

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.text.format.Formatter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.marodriguezd.auratranscribe.ui.theme.DialogGlassFrost
import java.io.File
import java.util.concurrent.ExecutorService

internal class LocalModelSettings(
    private val settings: SettingsManager,
    private val host: Host
) {

    /**
     * The surface that hosts the local-model management UI. The
     * post-processing screen was the original host; the Models screen
     * hosts the same management (list, recommended downloads, import,
     * activate, delete) since 1.2, because "models" is where users look
     * for it. Everything Android-specific the dialogs need goes through
     * this seam so both hosts share one implementation.
     */
    interface Host {
        fun context(): Context

        fun ioExecutor(): ExecutorService

        fun mainHandler(): Handler

        fun isGone(): Boolean

        /** Enables/disables the Manage button while an import runs. */
        fun setManageEnabled(enabled: Boolean)

        /** Opens the document picker for a manual GGUF import. */
        fun launchModelPicker()

        /** Starts a companion download, asking for the notification
         * permission first when needed. */
        fun startDownloadWithPermission(start: Runnable)

        /** Shows the active-model summary line (or the none text). */
        fun onModelSummary(summary: String, hasValidModel: Boolean)

        /** Shows transient download progress in the summary line. */
        fun onModelProgressText(text: String)
    }

    private var lastDownloadStatus = ModelDownloadService.Status.IDLE

    private fun ctx(): Context {
        return host.context()
    }

    private fun str(res: Int): String {
        return ctx().getString(res)
    }

    private fun str(res: Int, vararg args: Any?): String {
        return ctx().getString(res, *args)
    }

    fun showSummaryAsync() {
        host.ioExecutor().execute {
            val store = settings.getLocalLlmModelStore()
            val active = store.resolveActiveModelFile()
            val valid = active != null
            val tier = settings.deviceRamTier
            val summary: String
            if (active != null) {
                val fit = DeviceMemoryPolicy.evaluateModelFit(tier, active.length())
                val base = str(R.string.pp_local_model_label) + ": " +
                    active.name + " (" +
                    Formatter.formatShortFileSize(ctx(), active.length()) + ")"
                val fitNote = formatModelFitNote(fit)
                summary = if (fitNote.isEmpty()) base else base + "\n" + fitNote
            } else {
                summary = str(R.string.pp_local_model_none)
            }
            host.mainHandler().post {
                if (!host.isGone()) {
                    host.onModelSummary(summary, valid)
                }
            }
        }
    }

    fun showModelsDialog() {
        host.ioExecutor().execute {
            val store = settings.getLocalLlmModelStore()
            val models = store.listModels()
            val activeName = store.activeModelName
            val tier = settings.deviceRamTier
            host.mainHandler().post {
                if (!host.isGone()) {
                    val builder = MaterialAlertDialogBuilder(ctx())
                        .setTitle(R.string.pp_local_models_title)
                        .setPositiveButton(R.string.pp_local_models_import) { _, _ ->
                            if (!host.isGone()) host.launchModelPicker()
                        }
                        .setNeutralButton(R.string.pp_local_models_recommended) { _, _ ->
                            if (!host.isGone()) showRecommendedDialog()
                        }
                        .setNegativeButton(android.R.string.ok, null)

                    if (models.isEmpty()) {
                        builder.setMessage(R.string.pp_local_models_empty)
                    } else {
                        val items = Array<CharSequence>(models.size) { i ->
                            val entry = models[i]
                            val prefix = if (entry.name == activeName) "✓ " else ""
                            val line = prefix + entry.name + " (" +
                                Formatter.formatShortFileSize(ctx(), entry.sizeBytes) + ")"
                            val fitNote = formatModelFitNote(
                                DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes)
                            )
                            if (fitNote.isEmpty()) line else line + "\n" + fitNote
                        }
                        builder.setItems(items) { _, which ->
                            if (!host.isGone() && which >= 0 && which < models.size) {
                                showModelActionsDialog(models[which].name)
                            }
                        }
                    }
                    val dialog = builder.show()
                    DialogGlassFrost.apply(ctx(), dialog.window)
                }
            }
        }
    }

    fun importUri(uri: Uri) {
        host.setManageEnabled(false)
        host.ioExecutor().execute {
            val displayName = querySafDisplayName(uri)
            val declaredSize = querySafFileSize(uri)
            if (!LocalLlmModelStore.isValidFileName(displayName)) {
                postImportFailure("invalid .gguf filename")
            } else {
                host.mainHandler().post {
                    if (!host.isGone()) {
                        UiNotify.shortToast(ctx(), R.string.pp_local_model_importing)
                    }
                }
                var result: ModelImportHelper.ImportResult
                try {
                    result = ctx().contentResolver.openInputStream(uri).use { input ->
                        val store = settings.getLocalLlmModelStore()
                        val imported = store.importFromStream(
                            input, displayName, declaredSize, null
                        )
                        if (imported.success) store.setActiveModel(displayName)
                        imported
                    }
                } catch (e: Exception) {
                    result = ModelImportHelper.ImportResult.error(
                        e.message ?: e.javaClass.simpleName
                    )
                }
                val finalResult = result
                host.mainHandler().post {
                    if (!host.isGone()) {
                        host.setManageEnabled(true)
                        if (finalResult.success) {
                            UiNotify.longToast(
                                ctx(),
                                str(R.string.pp_local_model_imported, displayName)
                            )
                            showSummaryAsync()
                        } else {
                            val err = if (finalResult.errorMessage != null)
                                finalResult.errorMessage
                            else
                                "unknown error"
                            UiNotify.longToast(
                                ctx(),
                                str(R.string.pp_local_model_import_failed, err)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun postImportFailure(reason: String) {
        host.mainHandler().post {
            if (!host.isGone()) {
                host.setManageEnabled(true)
                UiNotify.longToast(
                    ctx(),
                    str(R.string.pp_local_model_import_failed, reason)
                )
            }
        }
    }

    private fun formatModelFitNote(fit: DeviceMemoryPolicy.ModelFit): String {
        if (fit == DeviceMemoryPolicy.ModelFit.TIGHT_WARNING) {
            return str(R.string.pp_local_model_fit_tight)
        }
        if (fit == DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return str(R.string.pp_local_model_fit_too_large)
        }
        return ""
    }

    private fun showModelActionsDialog(fileName: String) {
        val dialog = MaterialAlertDialogBuilder(ctx())
            .setTitle(fileName)
            .setPositiveButton(R.string.pp_local_model_use) { _, _ ->
                host.ioExecutor().execute {
                    settings.getLocalLlmModelStore().setActiveModel(fileName)
                    host.mainHandler().post {
                        if (!host.isGone()) {
                            UiNotify.shortToast(
                                ctx(), str(
                                    R.string.pp_local_model_selected, fileName
                                )
                            )
                            showSummaryAsync()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.pp_prompt_delete) { _, _ ->
                confirmDelete(fileName)
            }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
        DialogGlassFrost.apply(ctx(), dialog.window)
    }

    private fun confirmDelete(fileName: String) {
        val dialog = MaterialAlertDialogBuilder(ctx())
            .setTitle(R.string.pp_local_model_delete_title)
            .setMessage(str(R.string.pp_local_model_delete_message, fileName))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pp_prompt_delete) { _, _ ->
                host.ioExecutor().execute {
                    val store = settings.getLocalLlmModelStore()
                    val wasActive = fileName == store.activeModelName
                    if (wasActive) LocalLlmRouter.PRODUCTION.unloadIfLoaded()
                    store.deleteModel(fileName)
                    host.mainHandler().post {
                        if (!host.isGone()) {
                            UiNotify.shortToast(
                                ctx(),
                                R.string.pp_local_model_deleted
                            )
                            showSummaryAsync()
                        }
                    }
                }
            }
            .show()
        DialogGlassFrost.apply(ctx(), dialog.window)
    }

    /**
     * The recommended companions now come from [LlmDownloadCatalog]
     * and download inside the app (verified SHA-256, progress
     * notification) instead of opening the browser at unpinned
     * repository pages. Manual import stays as the advanced path.
     */
    private fun showRecommendedDialog() {
        host.ioExecutor().execute {
            val installed = settings.getLocalLlmModelStore().listModels()
            val tier = settings.deviceRamTier
            val entries = LlmDownloadCatalog.entries()
            host.mainHandler().post {
                if (!host.isGone()) {
                    val items = Array<CharSequence>(entries.size) { i ->
                        recommendedItemText(entries[i], installed, tier)
                    }
                    val dialog = MaterialAlertDialogBuilder(ctx())
                        .setTitle(R.string.pp_local_models_recommended_title)
                        .setItems(items) { _, which ->
                            if (!host.isGone() && which >= 0 && which < entries.size) {
                                onRecommendedTapped(entries[which], installed, tier)
                            }
                        }
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                    DialogGlassFrost.apply(ctx(), dialog.window)
                }
            }
        }
    }

    private fun recommendedItemText(
        entry: LlmDownloadCatalog.Entry,
        installed: List<LocalLlmModelStore.ModelEntry>,
        tier: DeviceMemoryPolicy.RamTier
    ): String {
        val text = StringBuilder(entry.displayName)
            .append(" (")
            .append(Formatter.formatShortFileSize(ctx(), entry.sizeBytes))
            .append(")\n")
            .append(str(descResFor(entry.key)))
        if (isInstalledVerified(entry, installed)) {
            text.append('\n').append(str(R.string.modelpack_status_installed))
        } else if (isPresentWithCatalogSize(entry, installed)) {
            // Right name, right size, but never proven against the
            // pinned hash in this install: say so instead of calling
            // it installed. Tapping it routes through the download
            // service, which hashes it on demand.
            text.append('\n').append(str(R.string.pp_local_model_unverified))
        } else {
            val fitNote = formatModelFitNote(
                DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes)
            )
            if (!fitNote.isEmpty()) text.append('\n').append(fitNote)
        }
        return text.toString()
    }

    /**
     * "Installed" means verified: the file is present with the
     * catalog's size AND carries a valid verified-install mark (see
     * [VerifiedInstalls]). Name and size alone proved presence
     * only — a same-size stranger used to be offered for selection
     * here as if it were the pinned model.
     */
    private fun isInstalledVerified(
        entry: LlmDownloadCatalog.Entry,
        installed: List<LocalLlmModelStore.ModelEntry>
    ): Boolean {
        if (!isPresentWithCatalogSize(entry, installed)) return false
        val file = File(
            settings.getLocalLlmModelStore().getModelsDir(), entry.fileName
        )
        return VerifiedInstalls.hasValidMark(file, entry.sha256)
    }

    private fun onRecommendedTapped(
        entry: LlmDownloadCatalog.Entry,
        installed: List<LocalLlmModelStore.ModelEntry>,
        tier: DeviceMemoryPolicy.RamTier
    ) {
        if (isInstalledVerified(entry, installed)) {
            host.ioExecutor().execute {
                settings.getLocalLlmModelStore().setActiveModel(entry.fileName)
                host.mainHandler().post {
                    if (!host.isGone()) {
                        UiNotify.shortToast(
                            ctx(), str(
                                R.string.pp_local_model_selected, entry.fileName
                            )
                        )
                        showSummaryAsync()
                    }
                }
            }
            return
        }
        // Not verified (absent, wrong size, or present without a
        // valid mark): the service path settles it — it hashes a
        // present file on demand and only downloads what fails.
        if (DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes)
            == DeviceMemoryPolicy.ModelFit.TOO_LARGE
        ) {
            // The row already carries this fit note; a tap must not
            // spend the user's data and storage on a download the
            // local path would refuse to run (PostProcessor rejects
            // TOO_LARGE models at use).
            UiNotify.longToast(ctx(), R.string.pp_local_model_fit_too_large)
            return
        }
        val snapshot = ModelDownloadService.snapshot()
        if (snapshot.isActive) {
            UiNotify.shortToast(
                ctx(), str(
                    R.string.model_download_busy, snapshot.displayName
                )
            )
            return
        }
        host.startDownloadWithPermission {
            ModelDownloadService.startLlmDownload(
                ctx(), entry.key, entry.displayName
            )
        }
    }

    /**
     * Renders companion-download state in the local-model summary.
     * Pack downloads and speech-model downloads are not this screen's
     * business and are ignored. `silent` seeds the state without
     * toasts (entering the screen mid- or post-download).
     */
    fun onDownloadState(snapshot: ModelDownloadService.Snapshot, silent: Boolean) {
        if (host.isGone()) return
        val transition = snapshot.status != lastDownloadStatus
        lastDownloadStatus = snapshot.status
        if (snapshot.kind != ModelDownloadService.Kind.LLM) {
            return
        }
        if (snapshot.packTitle != null) {
            // A pack's companion piece: the service's own activation
            // selects the model when the pack completes, so there is
            // nothing to select or announce here — but the summary
            // must still be re-read at the terminal states, or the
            // card keeps the text it was seeded with ("no model
            // selected") after the pack has in fact selected one.
            // Observed on the A059 in the v1.3.12 device pass
            // (25 Dec 2026): the manage dialog already showed the
            // Qwen with its active check while the card behind it
            // still claimed nothing was selected, until a manual
            // "use model" tap forced this same re-read.
            if (snapshot.status == ModelDownloadService.Status.DONE ||
                snapshot.status == ModelDownloadService.Status.ERROR ||
                snapshot.status == ModelDownloadService.Status.CANCELLED
            ) {
                showSummaryAsync()
            }
            return
        }
        when (snapshot.status) {
            ModelDownloadService.Status.DOWNLOADING -> {
                host.onModelProgressText(
                    if (snapshot.percent >= 0)
                        str(
                            R.string.model_download_progress,
                            snapshot.displayName, snapshot.percent
                        )
                    else
                        str(
                            R.string.model_download_downloading,
                            snapshot.displayName
                        )
                )
            }
            ModelDownloadService.Status.VERIFYING -> {
                host.onModelProgressText(
                    str(
                        R.string.model_download_verifying, snapshot.displayName
                    )
                )
            }
            ModelDownloadService.Status.DONE -> {
                if (transition && !silent) {
                    UiNotify.longToast(
                        ctx(), str(
                            R.string.model_download_done, snapshot.displayName
                        )
                    )
                    selectDownloadedModel(snapshot)
                }
                showSummaryAsync()
            }
            ModelDownloadService.Status.ERROR -> {
                if (transition && !silent) {
                    UiNotify.longToast(
                        ctx(), str(
                            if (snapshot.failure == ModelDownloadService.Failure.CHECKSUM)
                                R.string.model_download_checksum_failed
                            else if (snapshot.failure == ModelDownloadService.Failure.SPACE)
                                R.string.model_download_no_space
                            else
                                R.string.model_download_failed,
                            snapshot.displayName
                        )
                    )
                }
                showSummaryAsync()
            }
            ModelDownloadService.Status.CANCELLED -> {
                if (transition && !silent) {
                    UiNotify.shortToast(
                        ctx(), str(
                            R.string.model_download_cancelled, snapshot.displayName
                        )
                    )
                }
                showSummaryAsync()
            }
            else -> {
            }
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
     * branch's [showSummaryAsync] follows on, so the summary
     * already shows the new active model.
     */
    private fun selectDownloadedModel(snapshot: ModelDownloadService.Snapshot) {
        val entry = LlmDownloadCatalog.forKey(snapshot.modelKey) ?: return
        host.ioExecutor().execute {
            settings.getLocalLlmModelStore().setActiveModel(entry.fileName)
        }
    }

    private fun querySafDisplayName(uri: Uri): String? {
        val raw = ModelImportHelper.queryDisplayName(ctx().contentResolver, uri)
            ?: return null
        val slash = maxOf(raw.lastIndexOf('/'), raw.lastIndexOf('\\'))
        return (if (slash >= 0) raw.substring(slash + 1) else raw).trim()
    }

    private fun querySafFileSize(uri: Uri): Long {
        return ModelImportHelper.queryFileSize(ctx().contentResolver, uri)
    }

    companion object {

        /** A file with the catalog's name and exact size is on the phone. */
        @JvmStatic
        fun isPresentWithCatalogSize(
            entry: LlmDownloadCatalog.Entry,
            installed: List<LocalLlmModelStore.ModelEntry>
        ): Boolean {
            for (model in installed) {
                if (model.name == entry.fileName && model.sizeBytes == entry.sizeBytes) {
                    return true
                }
            }
            return false
        }

        private fun descResFor(key: String): Int {
            if (key == LlmDownloadCatalog.QWEN35_08B) {
                return R.string.pp_local_model_desc_qwen35_08b
            }
            if (key == LlmDownloadCatalog.QWEN3_17B) {
                return R.string.pp_local_model_desc_qwen3_17b
            }
            if (key == LlmDownloadCatalog.QWEN3_4B) {
                return R.string.pp_local_model_desc_qwen3_4b
            }
            return R.string.pp_local_model_desc_smollm3_3b
        }
    }
}
