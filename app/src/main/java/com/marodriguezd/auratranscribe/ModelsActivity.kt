package com.marodriguezd.auratranscribe

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.material.snackbar.Snackbar
import com.marodriguezd.auratranscribe.ui.models.LinkRowState
import com.marodriguezd.auratranscribe.ui.models.ModelRingPolicy
import com.marodriguezd.auratranscribe.ui.models.ModelRowState
import com.marodriguezd.auratranscribe.ui.models.ModelsScreen
import com.marodriguezd.auratranscribe.ui.models.ModelsState
import com.marodriguezd.auratranscribe.ui.models.PackRowState
import com.marodriguezd.auratranscribe.ui.models.PickRowState
import com.marodriguezd.auratranscribe.ui.models.RecommendationsRows
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.io.ByteArrayInputStream
import java.io.File
import java.io.SequenceInputStream
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The Models screen: installed speech models and their activation,
 * the model packs, the companion local LLM, the cloud-ASR card and
 * the engine controls. The activity owns the config snapshot, the
 * download/import state and every action; [ModelsScreen] only
 * renders. Downloads and pack accounting run through
 * [ModelDownloadService] and [ModelPacks], unchanged.
 */
class ModelsActivity : AppCompatActivity(), LocalModelSettings.Host {

    private val pickModelLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) handleModelImportUri(uri)
        }

    private val configCache = HashMap<String, String>()

    private var state by mutableStateOf(ModelsState())
    private var cloudUrl by mutableStateOf("")
    private var cloudModel by mutableStateOf("")
    private var cloudKey by mutableStateOf("")
    private var linksDialog by mutableStateOf<List<LinkRowState>?>(null)
    private var recommendationsDialog by mutableStateOf<RecommendationsRows?>(null)
    private var engineOptionsDialog by mutableStateOf<List<String>?>(null)
    private var deleteTarget by mutableStateOf<String?>(null)
    private var importBadVisible by mutableStateOf(false)
    private var unverifiedPackTitle by mutableStateOf<String?>(null)

    private var languageTags: List<String> = emptyList()
    private var threadValues: List<String> = emptyList()
    private var cloudProviderIds: List<String> = emptyList()
    private var recommendationPackStates: List<ModelPacks.PackState> = emptyList()
    private var engineOptionPacks: List<ModelPacks.ResolvedPack> = emptyList()
    private var enginePackTitle: String = ""
    private var pendingUnverifiedPack: ModelPacks.PackState? = null
    private var pendingUnverifiedTitle: String = ""

    private var lastDownloadStatus = ModelDownloadService.Status.IDLE

    private val catalogDownloadPermission = NotificationPermissionFlow()
    private val downloadNotificationPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val start = catalogDownloadPermission.takePending()
            if (start != null) {
                if (NotificationPermissionFlow.wasDenied(result)) {
                    snackbar(getString(R.string.debug_model_notification_denied))
                }
                start.run()
            }
        }

    private val packDownloadPermission = NotificationPermissionFlow()
    private val packNotificationPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val start = packDownloadPermission.takePending()
            if (start != null) {
                if (NotificationPermissionFlow.wasDenied(result)) {
                    snackbar(getString(R.string.debug_model_notification_denied))
                }
                start.run()
            }
        }

    private val downloadListener = ModelDownloadService.Listener { snapshot ->
        applyDownloadSnapshot(snapshot)
    }

    // local LLM hosting
    //
    // The Models screen also hosts the local language-model management
    // (LocalModelSettings) since 1.2: it is a model, and this is where
    // users look for it. The post-processing screen keeps its own host
    // instance as the secondary access.

    private val llmIoExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "local-llm-models-io").apply { isDaemon = true }
    }
    private val llmMainHandler = Handler(Looper.getMainLooper())

    private val llmDownloadPermission = NotificationPermissionFlow()
    private val llmNotificationPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val start = llmDownloadPermission.takePending()
            if (start != null) {
                if (NotificationPermissionFlow.wasDenied(result)) {
                    snackbar(getString(R.string.debug_model_notification_denied))
                }
                start.run()
            }
        }

    private var localModels: LocalModelSettings? = null

    private val pickLlmLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val models = localModels
            if (uri != null && models != null) models.importUri(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        state = ModelsState(llmSummary = getString(R.string.pp_local_model_none))
        setContent {
            AuraTheme {
                AuraAuroraShell {
                    ModelsScreen(
                        state = state,
                        cloudUrl = cloudUrl,
                        cloudModel = cloudModel,
                        cloudKey = cloudKey,
                        links = linksDialog,
                        recommendations = recommendationsDialog,
                        engineOptions = engineOptionsDialog,
                        deleteTarget = deleteTarget,
                        importBadVisible = importBadVisible,
                        unverifiedPackTitle = unverifiedPackTitle,
                        onBack = { finish() },
                        onModelSelect = { name ->
                            if (name != readConfig(MarkerStore.ACTIVE_MODEL)) selectModel(name)
                        },
                        onModelDelete = { name -> confirmDelete(name) },
                        onDeleteConfirm = {
                            val target = deleteTarget
                            deleteTarget = null
                            if (target != null) deleteModelFile(target)
                        },
                        onDeleteDismiss = { deleteTarget = null },
                        onDownloadCancel = { ModelDownloadService.cancelDownload(this) },
                        onRecommendationsClick = { showRecommendationsDialog() },
                        onPackClick = { index ->
                            val packState = recommendationPackStates[index]
                            recommendationsDialog = null
                            onPackTapped(packState)
                        },
                        onPickClick = { index ->
                            recommendationsDialog = null
                            onRecommendedPackTapped(RECOMMENDED_PACKS[index])
                        },
                        onRecommendationsDismiss = { recommendationsDialog = null },
                        onImportClick = { pickModelLauncher.launch(arrayOf("*/*")) },
                        onImportBadDismiss = { importBadVisible = false },
                        onLinksClick = { showLinksDialog() },
                        onLinkClick = { index -> onLinkClicked(index) },
                        onLinksDismiss = { linksDialog = null },
                        onEngineOptionClick = { index -> onEngineOptionSelected(index) },
                        onEngineOptionsDismiss = { engineOptionsDialog = null },
                        onUnverifiedConfirm = { confirmUnverifiedPack() },
                        onUnverifiedDismiss = {
                            unverifiedPackTitle = null
                            pendingUnverifiedPack = null
                        },
                        onManageLlmClick = { localModels?.showModelsDialog() },
                        onLanguageSelect = { index -> onLanguageSelected(index) },
                        onTranslateChange = { checked -> onTranslateChange(checked) },
                        onLatencySelect = { index -> onLatencySelected(index) },
                        onThreadsSelect = { index -> onThreadsSelected(index) },
                        onBackendSelect = { index -> onBackendSelected(index) },
                        onCloudEngineSelect = { index -> onCloudEngineSelected(index) },
                        onCloudProviderSelect = { index -> onCloudProviderSelected(index) },
                        onCloudUrlChange = { cloudUrl = it },
                        onCloudModelChange = { cloudModel = it },
                        onCloudKeyChange = { cloudKey = it },
                        onCloudSaveClick = { saveCloudAsr() },
                        onCloudOpenFileClick = {
                            startActivity(Intent(this, TranscribeFileActivity::class.java))
                        },
                    )
                }
            }
        }

        localModels = LocalModelSettings(SettingsManager(this), this)
        loadConfigAndSetup()
    }

    override fun onDestroy() {
        llmIoExecutor.shutdownNow()
        super.onDestroy()
    }

    /**
     * Reads this screen's marker config once on the shared marker-io lane
     * (the values used to be read, and fsynced, on the UI thread), then
     * sets the controls up on the UI thread. [readConfig] serves the
     * loaded snapshot and [writeConfig] keeps it current, so the
     * handlers below never touch the disk themselves.
     */
    private fun loadConfigAndSetup() {
        MarkerIo.executor().execute {
            val snapshot = HashMap<String, String>()
            for (key in CONFIG_KEYS) {
                snapshot[key] = MarkerFileHelper.readString(this, key, "") ?: ""
            }
            // The hardware_backend marker is user state with a safe
            // default: both engines parse anything unrecognized as
            // CPU, so nothing is normalized here anymore. The Models
            // card offers the Vulkan choice only when this build
            // actually carries the backend (BuildConfig.AURA_LLM_VULKAN);
            // a Vulkan request the device or driver cannot honor
            // degrades to CPU inside the engines, one-way per process.
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    configCache.putAll(snapshot)
                    setupLanguageControl()
                    setupThreadsControl()
                    setupBackendControl()
                    setupLatencyControl()
                    setupCloudControls()
                    state = state.copy(
                        translateChecked = readConfig(MarkerStore.MODEL_TRANSLATE).isNotEmpty()
                    )
                    refreshList()
                    applyRecommendedPackFromIntent()
                }
            }
        }
    }

    /**
     * The Settings preset's landing: when this screen was opened
     * with [EXTRA_APPLY_RECOMMENDED_PACK], resolve this phone's
     * recommended pack and hand it to the same tap path the pack
     * cards use, so every guard (tier, unverified pieces, a busy
     * download) applies unchanged. The extra is consumed first, so
     * a configuration change never reapplies it.
     */
    private fun applyRecommendedPackFromIntent() {
        if (!intent.getBooleanExtra(EXTRA_APPLY_RECOMMENDED_PACK, false)) return
        intent.removeExtra(EXTRA_APPLY_RECOMMENDED_PACK)
        llmIoExecutor.execute {
            val packs = computePackStates()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    val target = packs.states.firstOrNull {
                        it.resolved.def.id == packs.recommendedId
                    }
                    if (target != null) onPackTapped(target)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ModelDownloadService.addListener(downloadListener)
        // Re-apply the current state: a download may have started or
        // finished while this screen was not visible.
        val snapshot = ModelDownloadService.snapshot()
        lastDownloadStatus = snapshot.status
        if (isLlmSnapshot(snapshot)) {
            // A loose companion download belongs to the LLM section;
            // seed it silently, like the post-processing screen does.
            localModels?.onDownloadState(snapshot, true)
        } else {
            applyDownloadSnapshot(snapshot)
        }
        if (snapshot.status == ModelDownloadService.Status.DONE) refreshList()
        localModels?.showSummaryAsync()
    }

    override fun onStop() {
        ModelDownloadService.removeListener(downloadListener)
        super.onStop()
    }

    /**
     * Entry point of the in-app download for a catalog model, shared by
     * the downloads dialog and the recommended packs. Refuses honestly
     * when the file is already here or another download is running.
     */
    private fun startCatalogDownload(entry: ModelDownloadCatalog.Entry, displayName: String) {
        val existing = File(modelsDir(), entry.fileName)
        if (existing.isFile && existing.length() == entry.sizeBytes) {
            snackbar(getString(R.string.model_download_already_have, displayName))
            refreshList()
            return
        }
        // A file with the catalog's name but any other size is not the
        // catalog model: fall through and let the service download and
        // replace it — the same criterion the service itself applies,
        // instead of refusing with "already downloaded" forever.
        val snapshot = ModelDownloadService.snapshot()
        if (snapshot.isActive) {
            snackbar(getString(R.string.model_download_busy, snapshot.displayName))
            return
        }
        catalogDownloadPermission.startOrRequest(this, downloadNotificationPermissionLauncher) {
            ModelDownloadService.startDownload(this, entry.key, displayName)
        }
    }

    /** Renders the download service state; snackbars fire on transitions. */
    private fun applyDownloadSnapshot(snapshot: ModelDownloadService.Snapshot) {
        val previousStatus = lastDownloadStatus
        if (isLlmSnapshot(snapshot)) {
            lastDownloadStatus = snapshot.status
            localModels?.onDownloadState(snapshot, false)
            return
        }
        val transition = snapshot.status != previousStatus
        lastDownloadStatus = snapshot.status
        when (snapshot.status) {
            ModelDownloadService.Status.DOWNLOADING -> {
                state = state.copy(
                    downloadVisible = true,
                    downloadIndeterminate = snapshot.percent < 0,
                    downloadPercent = maxOf(0, snapshot.percent),
                    downloadText = if (snapshot.percent >= 0) {
                        getString(
                            R.string.model_download_progress,
                            snapshot.displayName, snapshot.percent,
                        )
                    } else {
                        getString(R.string.model_download_downloading, snapshot.displayName)
                    },
                    downloadVerifying = false,
                    downloadTitle = snapshot.packTitle ?: snapshot.displayName ?: "",
                    downloadPieceLine = downloadPieceLine(snapshot),
                    downloadSizeLabel = downloadPieceSizeLabel(snapshot),
                )
            }
            ModelDownloadService.Status.VERIFYING -> {
                state = state.copy(
                    downloadVisible = true,
                    downloadIndeterminate = true,
                    downloadText = getString(
                        R.string.model_download_verifying, snapshot.displayName
                    ),
                    downloadVerifying = true,
                    downloadTitle = snapshot.packTitle ?: snapshot.displayName ?: "",
                    downloadPieceLine = downloadPieceLine(snapshot),
                    downloadSizeLabel = downloadPieceSizeLabel(snapshot),
                )
            }
            ModelDownloadService.Status.DONE -> {
                state = state.copy(downloadVisible = false)
                if (transition) {
                    if (snapshot.packTitle != null) {
                        // A finished pack already activated its two
                        // pieces in the service; say so and reload.
                        snackbar(getString(R.string.pack_installed, snapshot.packTitle))
                        state = state.copy(
                            statusText = getString(R.string.models_loading)
                        )
                        reloadModelNative(this)
                    } else {
                        snackbar(getString(R.string.model_download_done, snapshot.displayName))
                        if ((previousStatus == ModelDownloadService.Status.DOWNLOADING ||
                                previousStatus == ModelDownloadService.Status.VERIFYING) &&
                            snapshot.kind == ModelDownloadService.Kind.ASR
                        ) {
                            // A loose model install just finished in front
                            // of the user: when a cleanup model is already
                            // on the device, offer to switch refinement on
                            // (Wispr-parity Block 1). A DONE state that was
                            // already there on entry never reaches this —
                            // onStart pre-seeds the status, so no nag.
                            RefinementActivation.offerIfUseful(
                                this, SettingsManager(this),
                                Executor { runnable -> runOnUiThread(runnable) }, null,
                            )
                        }
                    }
                    refreshList()
                }
            }
            ModelDownloadService.Status.ERROR -> {
                state = state.copy(downloadVisible = false)
                if (transition) {
                    if (snapshot.packTitle != null &&
                        snapshot.failure != ModelDownloadService.Failure.CHECKSUM
                    ) {
                        snackbar(getString(R.string.pack_install_failed, snapshot.packTitle))
                    } else {
                        snackbar(
                            getString(
                                when (snapshot.failure) {
                                    ModelDownloadService.Failure.CHECKSUM ->
                                        R.string.model_download_checksum_failed
                                    ModelDownloadService.Failure.SPACE ->
                                        R.string.model_download_no_space
                                    else -> R.string.model_download_failed
                                },
                                snapshot.displayName,
                            )
                        )
                    }
                }
            }
            ModelDownloadService.Status.CANCELLED -> {
                state = state.copy(downloadVisible = false)
                if (transition) {
                    snackbar(getString(R.string.model_download_cancelled, snapshot.displayName))
                }
            }
            ModelDownloadService.Status.IDLE -> {
                state = state.copy(downloadVisible = false)
            }
        }
    }

    /**
     * The exact size of the piece the download service is currently
     * moving, resolved from the snapshot's catalogue key — the
     * number the download card's ring carries at its centre. The
     * snapshot carries no byte counters, so downloaded bytes are
     * never derived here: a percent truncated to an integer cannot
     * be multiplied back into honest bytes.
     */
    private fun downloadPieceSizeLabel(
        snapshot: ModelDownloadService.Snapshot,
    ): String? {
        val key = snapshot.modelKey ?: return null
        val sizeBytes = when (snapshot.kind) {
            ModelDownloadService.Kind.LLM -> LlmDownloadCatalog.forKey(key)?.sizeBytes
            else -> ModelDownloadCatalog.forKey(key)?.sizeBytes
        } ?: return null
        return Formatter.formatShortFileSize(this, sizeBytes)
    }

    /**
     * The download card's quiet line for a pack install: the piece
     * currently moving, with its exact size. A loose download's card
     * is titled by the piece itself and needs no second line.
     */
    private fun downloadPieceLine(
        snapshot: ModelDownloadService.Snapshot,
    ): String? {
        if (snapshot.packTitle == null) return null
        val name = snapshot.displayName ?: return null
        val size = downloadPieceSizeLabel(snapshot)
        return if (size != null) "$name · $size" else name
    }

    private fun setupLanguageControl() {
        var stored = readConfig(MarkerStore.MODEL_LANGUAGE)
        if (stored.isEmpty() || stored.equals("auto", ignoreCase = true)) stored = ""

        val tags = LANGUAGE_TAGS.toMutableList()
        if (stored.isNotEmpty() && stored !in tags) tags.add(stored)
        languageTags = tags

        val labels = tags.map { tag ->
            if (tag.isEmpty()) {
                getString(R.string.models_language_auto)
            } else {
                Locale.forLanguageTag(tag).displayName + " (" + tag + ")"
            }
        }
        state = state.copy(
            languageLabels = labels,
            languageIndex = maxOf(0, tags.indexOf(stored)),
        )
    }

    private fun onLanguageSelected(index: Int) {
        state = state.copy(languageIndex = index)
        val tag = languageTags[index]
        var current = readConfig(MarkerStore.MODEL_LANGUAGE)
        if (current.equals("auto", ignoreCase = true)) current = ""
        if (tag == current) return
        writeConfig(MarkerStore.MODEL_LANGUAGE, if (tag.isEmpty()) "auto" else tag)
        if (tag.isEmpty()) writeConfig(MarkerStore.DEVICE_LANGUAGE, deviceLanguageTag())
        snackbar(getString(R.string.models_language_saved))
        reloadAfterConfigChange()
    }

    private fun setupLatencyControl() {
        var stored = readConfig(MarkerStore.STREAM_CONTEXT_RIGHT)
        if (stored.isEmpty()) stored = "13"
        val labelRes = intArrayOf(
            R.string.models_stream_latency_balanced,
            R.string.models_stream_latency_fast,
            R.string.models_stream_latency_faster,
            R.string.models_stream_latency_lowest,
        )
        state = state.copy(
            latencyLabels = LATENCY_VALUES.indices.map { getString(labelRes[it]) },
            latencyIndex = maxOf(0, LATENCY_VALUES.indexOf(stored)),
        )
    }

    private fun onLatencySelected(index: Int) {
        state = state.copy(latencyIndex = index)
        val value = LATENCY_VALUES[index]
        var current = readConfig(MarkerStore.STREAM_CONTEXT_RIGHT)
        if (current.isEmpty()) current = "13"
        if (value == current) return
        writeConfig(MarkerStore.STREAM_CONTEXT_RIGHT, value)
        reloadAfterConfigChange()
    }

    private fun setupThreadsControl() {
        val stored = readConfig(MarkerStore.MODEL_THREADS)
        val values = mutableListOf("", "1", "2", "3", "4", "5", "6", "8")
        if (stored.isNotEmpty() && stored !in values) values.add(stored)
        threadValues = values
        state = state.copy(
            threadsLabels = values.map { value ->
                if (value.isEmpty()) getString(R.string.models_threads_auto) else value
            },
            threadsIndex = maxOf(0, values.indexOf(stored)),
        )
    }

    private fun onThreadsSelected(index: Int) {
        state = state.copy(threadsIndex = index)
        val value = threadValues[index]
        if (value == readConfig(MarkerStore.MODEL_THREADS)) return
        writeConfig(MarkerStore.MODEL_THREADS, value)
        reloadAfterConfigChange()
    }

    private fun setupBackendControl() {
        val stored = readConfig(MarkerStore.HARDWARE_BACKEND)
        state = state.copy(
            backendLabels = listOf(
                getString(R.string.models_backend_cpu),
                getString(R.string.models_backend_vulkan),
            ),
            backendIndex = if (stored.equals("vulkan", ignoreCase = true)) 1 else 0,
            backendVulkanAvailable = BuildConfig.AURA_LLM_VULKAN,
            // The CPU/Vulkan choice belongs to the legacy GGUF
            // engine alone: when the active companion is a
            // .litertlm model, the section speaks LiteRT-LM and
            // offers nothing to switch (piece M3).
            backendLiteRt = LiteRtLlmBridge.isLiteRtModel(
                LocalLlmModelStore(filesDir).activeModelName
            ),
            lastGenerationText = formatLastGenerationStats(),
        )
    }

    private fun onBackendSelected(index: Int) {
        state = state.copy(backendIndex = index)
        val value = if (index == 1) "vulkan" else "cpu"
        if (value == readConfig(MarkerStore.HARDWARE_BACKEND)) return
        writeConfig(MarkerStore.HARDWARE_BACKEND, value)
        reloadAfterConfigChange()
    }

    /**
     * The local engine's own report of its last completed generation,
     * as one display line; null when it has not generated yet in this
     * process. The numbers are the engine's measurements, not estimates.
     */
    private fun formatLastGenerationStats(): String? {
        val raw = LocalLlmRouter.PRODUCTION.lastGenerationStats() ?: return null
        val fields = raw.split(';').mapNotNull { part ->
            val kv = part.split('=', limit = 2)
            if (kv.size == 2) kv[0] to kv[1] else null
        }.toMap()
        val tps = fields["tps"] ?: return null
        val gpuLayers = fields["gpu_layers"]?.toIntOrNull() ?: 0
        val modelBytes = fields["model_bytes"]?.toLongOrNull() ?: 0L
        // The router's two stats dialects: the LiteRT-LM engine
        // names its backend outright (`backend=litert-cpu|litert-gpu`,
        // LiteRtGenerationStats), the legacy engine reports Vulkan
        // layer offload instead. Both ends of the LiteRT dialect
        // moved together in M3; the legacy reading is untouched.
        val backend = when (fields["backend"]) {
            "litert-gpu" -> getString(R.string.models_backend_litert_gpu)
            "litert-cpu" -> getString(R.string.models_backend_litert_cpu)
            else -> if (gpuLayers > 0) {
                getString(R.string.models_backend_vulkan)
            } else {
                getString(R.string.models_backend_cpu_short)
            }
        }
        val sizeMb = modelBytes / (1024.0 * 1024.0)
        return getString(R.string.models_backend_last_run, tps, backend, "%.0f".format(sizeMb))
    }

    private fun onTranslateChange(checked: Boolean) {
        writeConfig(MarkerStore.MODEL_TRANSLATE, if (checked) "1" else "")
        state = state.copy(
            translateChecked = checked,
            statusText = getString(R.string.models_loading),
        )
        reloadModelNative(this)
    }

    /**
     * Wires the optional cloud transcription (BYOK) card. This screen is
     * its home because it is a transcription-engine choice, next to the
     * on-device model it replaces for the surfaces that support it. The
     * engine choice takes effect immediately (through the marker-io
     * lane, like every other control here); provider, endpoint, model
     * and API key are staged in the fields and persisted by the Save
     * button, the key through the encrypted credential lane. Local is
     * the default: the engine marker stays empty unless the user picks
     * cloud here, and the disclosure line above the choice states
     * plainly that cloud sends audio off the device.
     */
    private fun setupCloudControls() {
        val providerIds = ArrayList<String>()
        val providerLabels = ArrayList<String>()
        for (provider in CloudAsrProviders.PROVIDERS) {
            providerIds.add(provider.id)
            providerLabels.add(provider.label)
        }
        cloudProviderIds = providerIds

        var storedProvider = readConfig(MarkerStore.CLOUD_ASR_PROVIDER)
        if (storedProvider.isEmpty()) storedProvider = CloudAsrProviders.PROVIDER_OPENAI
        val providerIndex = maxOf(0, providerIds.indexOf(storedProvider))

        val cloud = SettingsManager.CLOUD_ASR_ENGINE_CLOUD ==
            readConfig(MarkerStore.CLOUD_ASR_ENGINE)
        cloudUrl = readConfig(MarkerStore.CLOUD_ASR_API_URL)
        val storedModel = readConfig(MarkerStore.CLOUD_ASR_MODEL)
        cloudModel = if (storedModel.isEmpty()) {
            CloudAsrProviders.providerById(providerIds[providerIndex]).defaultModel
        } else {
            storedModel
        }
        state = state.copy(
            cloudEngineIndex = if (cloud) 1 else 0,
            cloudAreaVisible = cloud,
            cloudProviderLabels = providerLabels,
            cloudProviderIndex = providerIndex,
            cloudUrlVisible =
                CloudAsrProviders.PROVIDER_CUSTOM == providerIds[providerIndex],
        )

        val settings = SettingsManager(this)
        settings.readCloudAsrApiKey(Executor { runnable -> runOnUiThread(runnable) }) { read ->
            if (!isFinishing && !isDestroyed) {
                // An unreadable stored key leaves the field empty: saving a
                // fresh key over it is the recovery, as in post-processing.
                cloudKey = if (read.status() == ApiKeyRead.Status.LOADED) read.key() else ""
            }
        }
    }

    private fun onCloudEngineSelected(index: Int) {
        val wantCloud = index == 1
        val isCloud = SettingsManager.CLOUD_ASR_ENGINE_CLOUD ==
            readConfig(MarkerStore.CLOUD_ASR_ENGINE)
        state = state.copy(cloudEngineIndex = index, cloudAreaVisible = wantCloud)
        if (wantCloud == isCloud) return
        writeConfig(
            MarkerStore.CLOUD_ASR_ENGINE,
            if (wantCloud) SettingsManager.CLOUD_ASR_ENGINE_CLOUD else "",
        )
    }

    private fun onCloudProviderSelected(index: Int) {
        val providerId = cloudProviderIds[index]
        state = state.copy(
            cloudProviderIndex = index,
            cloudUrlVisible = CloudAsrProviders.PROVIDER_CUSTOM == providerId,
        )
        // Stage the newly picked provider's default model when the
        // field is empty or still holds another provider's default.
        val provider = CloudAsrProviders.providerById(providerId)
        val current = cloudModel.trim()
        var holdsOtherDefault = false
        for (other in CloudAsrProviders.PROVIDERS) {
            if (other.id != providerId && other.defaultModel == current) {
                holdsOtherDefault = true
            }
        }
        if (current.isEmpty() || holdsOtherDefault) {
            cloudModel = provider.defaultModel
        }
    }

    private fun saveCloudAsr() {
        val providerId = cloudProviderIds[maxOf(0, state.cloudProviderIndex)]
        val url = cloudUrl.trim()
        val model = cloudModel.trim()
        val key = cloudKey.trim()
        writeConfig(MarkerStore.CLOUD_ASR_PROVIDER, providerId)
        writeConfig(MarkerStore.CLOUD_ASR_API_URL, url)
        writeConfig(MarkerStore.CLOUD_ASR_MODEL, model)
        state = state.copy(
            cloudKeyError = if (key.isEmpty()) {
                getString(R.string.models_cloud_asr_key_required)
            } else {
                null
            }
        )
        val settings = SettingsManager(this)
        settings.setCloudAsrApiKey(key, Executor { runnable -> runOnUiThread(runnable) }) { saved ->
            if (!isFinishing && !isDestroyed) {
                if (saved) {
                    snackbar(getString(R.string.models_cloud_asr_saved))
                } else {
                    state = state.copy(
                        cloudKeyError = getString(R.string.pp_api_key_save_failed)
                    )
                }
            }
        }
    }

    private fun reloadAfterConfigChange() {
        state = state.copy(statusText = getString(R.string.models_loading))
        reloadModelNative(this)
    }

    private fun currentLanguageTag(): String {
        val stored = readConfig(MarkerStore.MODEL_LANGUAGE)
        return if (stored.isEmpty() || stored.equals("auto", ignoreCase = true)) {
            Locale.getDefault().toLanguageTag()
        } else {
            stored
        }
    }

    private fun modelsDir(): File {
        val dir = File(filesDir, "models")
        dir.mkdirs()
        return dir
    }

    private fun readConfig(name: String): String = configCache[name] ?: ""

    private fun writeConfig(name: String, value: String) {
        configCache[name] = value
        MarkerIo.writeStringAsync(this, name, value)
    }

    /**
     * Rebuilds the installed-model rows. The marker read, the directory
     * listing and the file sizes are gathered on the shared marker-io
     * lane; only the row data is built on the UI thread.
     */
    private fun refreshList() {
        MarkerIo.executor().execute {
            var active = MarkerFileHelper.readString(this, MarkerStore.ACTIVE_MODEL, "") ?: ""

            val names = ArrayList<String>()
            val sizes = HashMap<String, Long>()
            val files = modelsDir().listFiles { _, name ->
                name.lowercase(Locale.ROOT).endsWith(".gguf")
            }
            if (files != null) {
                for (file in files) {
                    names.add(file.name)
                    sizes[file.name] = file.length()
                }
            }
            names.sortWith(String.CASE_INSENSITIVE_ORDER)

            if (active.isNotEmpty() && active !in names) {
                MarkerFileHelper.writeString(this, MarkerStore.ACTIVE_MODEL, "")
                active = ""
            }

            // Surface/device badges make changing models later as guided as
            // the first-run chooser: the rows say which model serves the
            // bubble, which serves the keyboard, and which one this phone
            // recommends. Computed once per refresh.
            val deviceKey = ModelRecommendation.modelKeyFor(
                ModelRecommendation.recommendForDevice(this)
            )

            // The active pack, when the running pair is one: the two
            // active pieces must be a pack's pair and the local provider
            // must be the selected stage — a pack is a pipeline
            // configuration, so a pair left behind by a provider switch
            // is a manual assembly, not the active pack.
            val settings = SettingsManager(this)
            val activeLlm = if (SettingsManager.PROVIDER_LOCAL_LLM == settings.providerId) {
                LocalLlmModelStore(filesDir).activeModelName
            } else {
                ""
            }
            val activePackId = ModelPacks.activePack(
                active, activeLlm, settings.deviceRamTier
            )

            val activeFinal = active
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    configCache[MarkerStore.ACTIVE_MODEL] = activeFinal
                    // Only real files get a row. There is no built-in model:
                    // the APK ships no GGUF (AGENTS.md §5), the first-run
                    // chooser says so ("No model is included") and downloads
                    // the picked model into this same directory, where it
                    // shows up as an ordinary file row with its truthful
                    // badges. An empty marker checks no row: no model is
                    // active until one is downloaded or imported.
                    state = state.copy(
                        models = names.map { name ->
                            ModelRowState(
                                fileName = name,
                                sizeLabel = Formatter.formatShortFileSize(
                                    this, sizes[name] ?: 0L
                                ),
                                badgeLine = modelBadgeLine(
                                    ModelSurfaceRecommendation.keyForFileName(name), deviceKey
                                ),
                                active = name == activeFinal,
                            )
                        },
                        activePackLine = if (activePackId != null) {
                            getString(
                                R.string.modelpack_active_line,
                                getString(packTitleRes(activePackId)),
                            )
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    /**
     * Badge line for an installed-model row ("Best for the floating
     * bubble · Recommended"), or null when the model carries no badge.
     * Only the two surface models resolve from a file name (see
     * [ModelSurfaceRecommendation]); other imports stay unbadged
     * rather than guessed.
     */
    private fun modelBadgeLine(modelKey: String?, deviceKey: String?): String? {
        val badges = ModelSurfaceRecommendation.badgesFor(modelKey, deviceKey)
        if (badges.isEmpty()) return null
        val line = StringBuilder()
        for (badge in badges) {
            if (line.isNotEmpty()) line.append(" · ")
            line.append(
                getString(
                    when (badge) {
                        ModelSurfaceRecommendation.Badge.FOR_BUBBLE ->
                            R.string.model_badge_bubble
                        ModelSurfaceRecommendation.Badge.FOR_KEYBOARD ->
                            R.string.model_badge_keyboard
                        else -> R.string.model_badge_recommended
                    }
                )
            )
        }
        return line.toString()
    }

    private fun selectModel(fileNameOrNull: String?) {
        val value = fileNameOrNull ?: ""
        configCache[MarkerStore.ACTIVE_MODEL] = value
        MarkerIo.writeStringAsync(this, MarkerStore.ACTIVE_MODEL, value) { written ->
            // The refresh and the native reload follow the write's
            // outcome (B16): reloading over a selection the disk
            // never took would affirm a model that is not active.
            if (!written) {
                Log.w(TAG, "selectModel: active-model write not confirmed; not reloading")
            } else if (!isFinishing && !isDestroyed) {
                refreshList()
                state = state.copy(statusText = getString(R.string.models_loading))
                reloadModelNative(this)
            }
        }
    }

    private fun confirmDelete(fileName: String) {
        deleteTarget = fileName
    }

    /**
     * Deletes one model file off the UI thread (a GGUF can be hundreds of MB
     * on slow storage) and surfaces a failure instead of refreshing the list
     * as if the file were gone.
     */
    private fun deleteModelFile(fileName: String) {
        Thread({
            val target = File(modelsDir(), fileName)
            val deleted = target.delete() || !target.exists()
            if (deleted) VerifiedInstalls.clearMark(target)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    if (!deleted) {
                        snackbar(getString(R.string.models_delete_failed, fileName))
                        refreshList()
                    } else if (fileName == readConfig(MarkerStore.ACTIVE_MODEL)) {
                        selectModel(null)
                    } else {
                        refreshList()
                    }
                }
            }
        }, "model-delete").start()
    }

    private fun showLinksDialog() {
        val languageTag = currentLanguageTag()
        val recommendedKey = ModelRecommendation.modelKeyFor(
            ModelRecommendation.recommendForDevice(this)
        )
        linksDialog = MODEL_LINKS.map { link ->
            val entry = link.catalogKey?.let { ModelDownloadCatalog.forKey(it) }
            LinkRowState(
                name = link.name,
                sizeLabel = link.size,
                desc = getString(link.descRes),
                gradeLine = ModelLanguageGrades.formatGradeLine(
                    resources, languageTag, link.catalogKey, recommendedKey
                ),
                // The card's ring reads the same criterion the
                // download entry point itself applies: the file is
                // here with the catalogue entry's exact size.
                installed = entry != null && File(modelsDir(), entry.fileName)
                    .let { it.isFile && it.length() == entry.sizeBytes },
                showRing = entry != null,
            )
        }
    }

    private fun onLinkClicked(index: Int) {
        linksDialog = null
        val link = MODEL_LINKS[index]
        val entry = ModelDownloadCatalog.forKey(link.catalogKey)
        if (entry != null) {
            startCatalogDownload(entry, link.name)
        } else {
            // The organisation page (models the catalog does
            // not carry) is the one row that still browses.
            openUrl(BROWSE_URL)
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: android.content.ActivityNotFoundException) {
            snackbar(getString(R.string.models_no_browser))
        }
    }

    // Real packs: one speech model + its companion LLM

    private fun computePackStates(): PackStates {
        val tier = SettingsManager(this).deviceRamTier
        val defs = ModelPacks.defs()
        val states = Array(defs.size) { index ->
            evaluatePack(ModelPacks.resolve(defs[index].id, tier))
        }
        return PackStates(states, ModelPacks.recommendedPackForTier(tier))
    }

    /** Evaluates one resolved pack (or variant) against the phone. */
    private fun evaluatePack(resolved: ModelPacks.ResolvedPack): ModelPacks.PackState {
        return ModelPacks.evaluate(
            resolved, dirFileSizes(modelsDir()), llmFileSizes(),
            verifiedAsrFiles(), verifiedLlmFiles(),
        )
    }

    /**
     * The one recommendations dialog: the real packs first (one row per
     * pack from [ModelPacks], with both pieces named, the pair's
     * total size, the per-piece state and — for this phone's tier — the
     * honest form of the pack; tapping an installed pack activates it in
     * place), then the loose-model picks under their own header.
     */
    private fun showRecommendationsDialog() {
        // The pack evaluation lists two directories, reads the
        // verification marks and sizes every model: disk I/O that
        // ran on the click, on the main thread (B10). It runs on
        // the I/O lane now; only the state publication returns to
        // the UI thread.
        llmIoExecutor.execute {
            val packs = computePackStates()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    showRecommendationsDialogComputed(packs)
                }
            }
        }
    }

    private fun showRecommendationsDialogComputed(packs: PackStates) {
        val languageTag = currentLanguageTag()
        val recommendedKey = ModelRecommendation.modelKeyFor(
            ModelRecommendation.recommendForDevice(this)
        )
        recommendationPackStates = packs.states.toList()
        val packRows = packs.states.map { packState ->
            val asr = ModelDownloadCatalog.forKey(packState.resolved.def.asrKey)
            val llm = LlmDownloadCatalog.forKey(packState.resolved.llmKey)
            val asrName = asr?.let { asrDisplayName(it) } ?: packState.resolved.def.asrKey
            val llmName = llm?.displayName ?: packState.resolved.llmKey ?: ""
            var status = packStatusText(packState)
            if (packState.resolved.def.id == packs.recommendedId) {
                status = getString(R.string.modelpack_recommended_line, status)
            }
            val completeness = ModelRingPolicy.packCompleteness(
                packState.speechSatisfied(),
                packState.llmState == ModelPacks.PieceState.INSTALLED,
            )
            PackRowState(
                title = getString(packTitleRes(packState.resolved.def.id)),
                sizeLabel = Formatter.formatShortFileSize(this, packRowBytes(packState)),
                desc = packDescText(packState, asrName, llmName),
                statusLine = status,
                cardState = ModelRingPolicy.packState(
                    packState.allInstalled(), completeness
                ),
                completeness = completeness,
            )
        }
        val pickRows = RECOMMENDED_PACKS.map { pack ->
            val link = linkForKey(pack.modelKey)
            val entry = ModelDownloadCatalog.forKey(pack.modelKey)
            PickRowState(
                name = link?.name ?: getString(pack.titleRes),
                sizeLabel = link?.size ?: "",
                desc = getString(pack.descRes),
                gradeLine = if (link != null) {
                    ModelLanguageGrades.formatGradeLine(
                        resources, languageTag, pack.modelKey, recommendedKey
                    )
                } else {
                    null
                },
                installed = entry != null && File(modelsDir(), entry.fileName)
                    .let { it.isFile && it.length() == entry.sizeBytes },
                showRing = !pack.isPostProcessSettings,
            )
        }
        recommendationsDialog = RecommendationsRows(packRows, pickRows)
    }

    /**
     * The size a pack row advertises: the full resolution's total,
     * except a choice pack standing on a single installed engine,
     * whose honest size is that engine plus the companion.
     */
    private fun packRowBytes(state: ModelPacks.PackState): Long {
        if (state.resolved.def.extraAsrKey != null &&
            state.speechSatisfied() && !state.allAsrInstalled()
        ) {
            val installedKey = state.installedAsrKey()
            val asr = if (installedKey == null) {
                null
            } else {
                ModelDownloadCatalog.forKey(installedKey)
            }
            val llm = LlmDownloadCatalog.forKey(state.resolved.llmKey)
            if (asr != null && llm != null) return asr.sizeBytes + llm.sizeBytes
        }
        return state.resolved.totalBytes()
    }

    private fun packDescText(
        state: ModelPacks.PackState,
        asrName: String,
        llmName: String,
    ): String {
        val text: StringBuilder
        if (state.resolved.def.extraAsrKey != null && state.speechSatisfied() &&
            !state.allAsrInstalled()
        ) {
            // Standing on one engine: name the pieces it actually has,
            // not the dual it did not download.
            val installedKey = state.installedAsrKey()
            val installed = if (installedKey == null) {
                null
            } else {
                ModelDownloadCatalog.forKey(installedKey)
            }
            val installedName = installed?.let { asrDisplayName(it) } ?: asrName
            text = StringBuilder(getString(R.string.modelpack_pieces, installedName, llmName))
        } else if (state.resolved.def.extraAsrKey != null) {
            val extra = ModelDownloadCatalog.forKey(state.resolved.def.extraAsrKey)
            val extraName = extra?.let { asrDisplayName(it) } ?: state.resolved.def.extraAsrKey
            text = StringBuilder(
                getString(R.string.modelpack_pieces_dual, asrName, extraName, llmName)
            )
            if (!state.speechSatisfied()) {
                // Before the choice is made, say it exists: one of the
                // two speech models is enough to install the pack.
                text.append(' ').append(getString(R.string.modelpack_standard_choice_note))
            }
        } else if (state.resolved.llmKey == null) {
            text = StringBuilder(getString(R.string.modelpack_pieces_solo, asrName))
        } else {
            text = StringBuilder(getString(R.string.modelpack_pieces, asrName, llmName))
        }
        // What the pair is for, not just what it contains: the gain
        // (live or finished-phrase dictation, cleanup strength) is the
        // reason to pick one pack over another. A single-engine
        // Standard skips its why line: the dual text promises both
        // surfaces, and this install only carries one of them.
        val singleEngine = state.resolved.def.extraAsrKey != null &&
            state.speechSatisfied() && !state.allAsrInstalled()
        if (!singleEngine) {
            text.append(' ').append(getString(packWhyRes(state.resolved.def.id)))
        }
        if (state.resolved.availability == ModelPacks.Availability.AVAILABLE_DEGRADED) {
            // Said before installing, never after a silent failure.
            text.append(' ').append(getString(R.string.modelpack_degraded_note, llmName))
        }
        if (state.resolved.def.id == ModelPacks.PackId.SUPER_LITE) {
            text.append(' ').append(getString(R.string.modelpack_superlite_coverage_note))
        }
        return text.toString()
    }

    /**
     * True when a choice pack's full form does not fit this phone but
     * a single-engine variant does — the pack is then installable in
     * that form, and its row must not claim it needs a higher tier.
     */
    private fun anySingleVariantInstallable(state: ModelPacks.PackState): Boolean {
        if (state.resolved.def.extraAsrKey == null) return false
        val tier = SettingsManager(this).deviceRamTier
        for (key in state.resolved.def.asrKeys()) {
            val variant = ModelPacks.resolveVariant(state.resolved.def.id, tier, key)
            if (variant != null && variant.installable()) return true
        }
        return false
    }

    private fun packStatusText(state: ModelPacks.PackState): String {
        if (state.allInstalled()) {
            return getString(R.string.modelpack_status_installed)
        }
        if (!state.resolved.installable() && !anySingleVariantInstallable(state)) {
            return getString(
                R.string.modelpack_status_needs_tier,
                getString(tierNameRes(state.resolved.def.minTier)),
            )
        }
        if (state.anyUnverified()) {
            // Said out loud instead of silently overwritten: a file
            // with a piece's name is here, but it is not the verified
            // catalog file, and installing replaces it.
            return getString(R.string.modelpack_status_unverified)
        }
        if (state.speechSatisfied()) {
            return getString(
                R.string.modelpack_status_missing_llm,
                Formatter.formatShortFileSize(this, state.missingBytes),
            )
        }
        if (state.llmState == ModelPacks.PieceState.INSTALLED) {
            return getString(
                R.string.modelpack_status_missing_asr,
                Formatter.formatShortFileSize(this, state.missingBytes),
            )
        }
        return getString(R.string.modelpack_status_install)
    }

    private fun onPackTapped(state: ModelPacks.PackState) {
        val title = getString(packTitleRes(state.resolved.def.id))
        if (state.allInstalled()) {
            activatePackLocally(state.resolved, state)
            snackbar(getString(R.string.pack_activated, title))
            refreshList()
            return
        }
        if (!state.resolved.installable() && !anySingleVariantInstallable(state)) {
            snackbar(
                getString(
                    R.string.modelpack_status_needs_tier,
                    getString(tierNameRes(state.resolved.def.minTier)),
                )
            )
            return
        }
        if (state.anyUnverified()) {
            // The one state whose tap used to surprise: a piece is here
            // under the right name but is not the verified catalog
            // file, and installing replaces it. Name the action and ask
            // first instead of replacing on a bare tap.
            pendingUnverifiedPack = state
            pendingUnverifiedTitle = title
            unverifiedPackTitle = title
            return
        }
        beginPackInstall(state, title)
    }

    private fun confirmUnverifiedPack() {
        val pack = pendingUnverifiedPack
        val title = pendingUnverifiedTitle
        unverifiedPackTitle = null
        pendingUnverifiedPack = null
        if (pack != null) beginPackInstall(pack, title)
    }

    /**
     * Routes a pack install: a choice pack with no working speech
     * model yet asks which engine to install (one, the other, or
     * both); a choice pack already standing on one engine completes
     * as that engine's variant; anything else installs as resolved.
     */
    private fun beginPackInstall(state: ModelPacks.PackState, title: String) {
        if (state.resolved.def.extraAsrKey != null && !state.speechSatisfied()) {
            showEngineChoiceDialog(state, title)
            return
        }
        var effective = state.resolved
        var effectiveState = state
        if (state.resolved.def.extraAsrKey != null && !state.allAsrInstalled()) {
            // One engine is already here: complete the pack around
            // it instead of downloading the other engine unasked.
            val tier = SettingsManager(this).deviceRamTier
            val variant = ModelPacks.resolveVariant(
                state.resolved.def.id, tier, state.installedAsrKey()
            )
            if (variant != null) {
                effective = variant
                effectiveState = evaluatePack(variant)
            }
        }
        startPackInstallChecked(effectiveState, effective, title)
    }

    /**
     * The Standard pack's engine choice: each speech model alone
     * (with its size and the surface it serves) or both together.
     * Only forms that fit this phone are offered.
     */
    private fun showEngineChoiceDialog(state: ModelPacks.PackState, title: String) {
        val tier = SettingsManager(this).deviceRamTier
        val options = ArrayList<ModelPacks.ResolvedPack>()
        val labels = ArrayList<String>()
        for (key in state.resolved.def.asrKeys()) {
            val variant = ModelPacks.resolveVariant(state.resolved.def.id, tier, key)
            if (variant == null || !variant.installable()) continue
            val entry = ModelDownloadCatalog.forKey(key) ?: continue
            options.add(variant)
            labels.add(
                asrDisplayName(entry) + " · " +
                    Formatter.formatShortFileSize(this, variant.totalBytes()) +
                    " — " + getString(
                        if (key == ModelLanguageGrades.NEMOTRON) {
                            R.string.modelpack_engine_trait_live
                        } else {
                            R.string.modelpack_engine_trait_phrases
                        }
                    )
            )
        }
        if (state.resolved.installable()) {
            options.add(state.resolved)
            labels.add(
                getString(R.string.modelpack_engine_both) + " · " +
                    Formatter.formatShortFileSize(this, state.resolved.totalBytes())
            )
        }
        if (options.isEmpty()) {
            snackbar(
                getString(
                    R.string.modelpack_status_needs_tier,
                    getString(tierNameRes(state.resolved.def.minTier)),
                )
            )
            return
        }
        engineOptionPacks = options
        enginePackTitle = title
        engineOptionsDialog = labels
    }

    private fun onEngineOptionSelected(index: Int) {
        val chosen = engineOptionPacks[index]
        engineOptionsDialog = null
        startPackInstallChecked(evaluatePack(chosen), chosen, enginePackTitle)
    }

    private fun startPackInstallChecked(
        state: ModelPacks.PackState,
        resolved: ModelPacks.ResolvedPack,
        title: String,
    ) {
        val snapshot = ModelDownloadService.snapshot()
        if (snapshot.isActive) {
            snackbar(getString(R.string.model_download_busy, snapshot.displayName))
            return
        }
        startPackInstall(state, resolved, title)
    }

    private fun startPackInstall(
        state: ModelPacks.PackState,
        resolved: ModelPacks.ResolvedPack,
        title: String,
    ) {
        val asr = ModelDownloadCatalog.forKey(resolved.primaryAsrKey())
        val extraAsr = if (resolved.asrKeys.size < 2) {
            null
        } else {
            ModelDownloadCatalog.forKey(resolved.asrKeys[1])
        }
        val llm = LlmDownloadCatalog.forKey(resolved.llmKey)
        val asrKey = if (state.asrState == ModelPacks.PieceState.INSTALLED) {
            null
        } else {
            resolved.primaryAsrKey()
        }
        val extraAsrKey = if (extraAsr == null ||
            state.extraAsrState == ModelPacks.PieceState.INSTALLED
        ) {
            null
        } else {
            resolved.asrKeys[1]
        }
        val llmKey = if (state.llmState == ModelPacks.PieceState.INSTALLED) {
            null
        } else {
            resolved.llmKey
        }
        val start = Runnable {
            ModelDownloadService.startPackDownload(
                this, title,
                asrKey, asr?.let { asrDisplayName(it) },
                extraAsrKey, extraAsr?.let { asrDisplayName(it) },
                llmKey, llm?.displayName,
                asr?.fileName, llm?.fileName,
            )
        }
        packDownloadPermission.startOrRequest(this, packNotificationPermissionLauncher, start)
    }

    /** Activates an already-installed pack without downloading anything. */
    private fun activatePackLocally(
        resolved: ModelPacks.ResolvedPack,
        state: ModelPacks.PackState?,
    ) {
        // The activation writes markers with fsync; on the click
        // thread that was main-thread disk I/O (B10). The writes
        // are order-independent state publications, so they run on
        // the I/O lane.
        llmIoExecutor.execute { activatePackLocallyOnIoLane(resolved, state) }
    }

    private fun activatePackLocallyOnIoLane(
        resolved: ModelPacks.ResolvedPack,
        state: ModelPacks.PackState?,
    ) {
        // The model activation writes is an installed speech piece of
        // the pack: the primary when it is here, the other engine
        // when a single-engine install stands on it alone.
        var activateKey = state?.installedAsrKey()
        if (activateKey == null) activateKey = resolved.primaryAsrKey()
        val asr = ModelDownloadCatalog.forKey(activateKey)
        val llm = LlmDownloadCatalog.forKey(resolved.llmKey)
        if (asr != null) selectModel(asr.fileName)
        if (llm != null) {
            LocalLlmModelStore(filesDir).setActiveModel(llm.fileName)
            val settings = SettingsManager(this)
            settings.setProviderId(SettingsManager.PROVIDER_LOCAL_LLM)
            // Same contract as ModelDownloadService.activatePack:
            // selecting the companion and the local provider is not
            // enough on its own — post-processing also has to be
            // switched on, or the pack silently behaves like a plain
            // model download.
            settings.setPostProcessEnabled(true)
        }
    }

    private fun asrDisplayName(entry: ModelDownloadCatalog.Entry): String =
        entry.displayName

    /**
     * Catalog speech models whose file on disk carries a valid
     * verified-install mark. Reading the marks is cheap (a few dozen
     * bytes each); hashing the models here would not be.
     */
    private fun verifiedAsrFiles(): Set<String> {
        val verified = HashSet<String>()
        val dir = modelsDir()
        for (entry in ModelDownloadCatalog.entries()) {
            if (VerifiedInstalls.hasValidMark(File(dir, entry.fileName), entry.sha256)) {
                verified.add(entry.fileName)
            }
        }
        return verified
    }

    /** Same mark check for the companion catalog and its directory. */
    private fun verifiedLlmFiles(): Set<String> {
        val verified = HashSet<String>()
        val dir = File(filesDir, LocalLlmModelStore.LLM_MODELS_DIR)
        for (entry in LlmDownloadCatalog.entries()) {
            if (VerifiedInstalls.hasValidMark(File(dir, entry.fileName), entry.sha256)) {
                verified.add(entry.fileName)
            }
        }
        return verified
    }

    private fun llmFileSizes(): Map<String, Long> {
        val sizes = HashMap<String, Long>()
        for (entry in LocalLlmModelStore(filesDir).listModels()) {
            sizes[entry.name] = entry.sizeBytes
        }
        return sizes
    }

    private fun onRecommendedPackTapped(pack: RecommendedPack) {
        if (pack.isPostProcessSettings) {
            startActivity(Intent(this, PostProcessSettingsActivity::class.java))
            return
        }
        val entry = ModelDownloadCatalog.forKey(pack.modelKey)
        val link = linkForKey(pack.modelKey)
        if (entry != null && link != null) {
            startCatalogDownload(entry, link.name)
        }
    }

    private fun handleModelImportUri(uri: Uri) {
        val rawName = queryDisplayName(uri)
        val size = querySize(uri)

        if (rawName == null || !rawName.lowercase(Locale.ROOT).endsWith(".gguf")) {
            showImportBadDialog()
            return
        }
        val name = sanitizeModelFileName(rawName)
        if (name == null || size > ModelImportHelper.MAX_MODEL_SIZE_BYTES) {
            showImportBadDialog()
            return
        }
        if (size > 0 &&
            DeviceStorage.availableBytes(this, filesDir) < size + FREE_SPACE_MARGIN
        ) {
            snackbar(getString(R.string.models_import_no_space))
            return
        }
        importModel(uri, name, size)
    }

    private fun showImportBadDialog() {
        importBadVisible = true
    }

    private fun importModel(uri: Uri, name: String, size: Long) {
        state = state.copy(
            importEnabled = false,
            importVisible = true,
            importIndeterminate = size <= 0,
            importPercent = 0,
            importText = getString(R.string.models_importing, name),
        )

        val dest = File(modelsDir(), name)
        val tmp = File(modelsDir(), name + ".part" + System.currentTimeMillis())
        val weak = WeakReference(this)
        val appContext = applicationContext

        Thread({
            var notGguf = false
            val result: ModelImportHelper.ImportResult = try {
                val input = appContext.contentResolver.openInputStream(uri)
                if (input == null) {
                    ModelImportHelper.ImportResult.error("Failed to open model stream")
                } else {
                    input.use { stream ->
                        // The same GGUF magic check the LLM import already
                        // applies (LocalLlmModelStore): a renamed file of any
                        // other kind is refused up front instead of failing
                        // later, inside the engine, without context. The
                        // header bytes are prepended back for the copy.
                        val header = ByteArray(4)
                        var headerRead = 0
                        while (headerRead < header.size) {
                            val read = stream.read(header, headerRead, header.size - headerRead)
                            if (read < 0) break
                            headerRead += read
                        }
                        if (!LocalLlmModelStore.isValidGgufMagic(
                                if (headerRead == header.size) header else null
                            )
                        ) {
                            notGguf = true
                            ModelImportHelper.ImportResult.error(
                                "File is not a valid GGUF model (missing GGUF magic)"
                            )
                        } else {
                            val full = SequenceInputStream(ByteArrayInputStream(header), stream)
                            ModelImportHelper.copyAndPromote(full, dest, tmp, size) { copied, declared ->
                                if (declared > 0) {
                                    val pct = minOf(100L, copied * 100 / declared).toInt()
                                    postOnUi(weak) { activity ->
                                        activity.state = activity.state.copy(importPercent = pct)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Model import failed", e)
                ModelImportHelper.ImportResult.error(
                    "Failed to open or process model stream: " + e.message
                )
            }

            val success = result.success
            val badFile = notGguf
            postOnUi(weak) { activity ->
                activity.state = activity.state.copy(importEnabled = true, importVisible = false)
                if (success) {
                    // A manual import is not verified and must not
                    // inherit the mark of a verified file it replaced.
                    VerifiedInstalls.clearMark(dest)
                    activity.snackbar(activity.getString(R.string.models_import_done, name))
                    activity.refreshList()
                } else if (badFile) {
                    activity.showImportBadDialog()
                } else {
                    activity.snackbar(activity.getString(R.string.models_import_failed))
                }
            }
        }, "model-import").start()
    }

    private fun queryDisplayName(uri: Uri): String? {
        val name = ModelImportHelper.queryDisplayName(contentResolver, uri)
        return name ?: uri.lastPathSegment
    }

    private fun querySize(uri: Uri): Long {
        return ModelImportHelper.queryFileSize(contentResolver, uri)
    }

    private fun snackbar(message: String) {
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show()
    }

    fun onStatusUpdate(status: String) {
        // The engine's status strings are free-form English; only the
        // known happy states are fit to show. Errors and anything
        // unrecognised become one friendly line (ModelStatusText), and
        // the raw status goes to the log instead of the screen.
        val kind = ModelStatusText.classify(status)
        if (kind == ModelStatusText.Kind.PROBLEM) {
            Log.w(TAG, "Engine reported a model problem: $status")
        }
        val resId = when (kind) {
            ModelStatusText.Kind.READY -> R.string.status_ready
            ModelStatusText.Kind.LOADING -> R.string.models_loading
            else -> R.string.models_status_problem
        }
        runOnUiThread {
            state = state.copy(statusText = getString(resId))
        }
    }

    private external fun reloadModelNative(activity: ModelsActivity)

    // LocalModelSettings.Host

    override fun context(): Context = this

    override fun ioExecutor(): ExecutorService = llmIoExecutor

    override fun mainHandler(): Handler = llmMainHandler

    override fun isGone(): Boolean = isFinishing || isDestroyed

    override fun setManageEnabled(enabled: Boolean) {
        state = state.copy(llmManageEnabled = enabled)
    }

    override fun launchModelPicker() {
        pickLlmLauncher.launch(arrayOf("*/*"))
    }

    override fun startDownloadWithPermission(start: Runnable) {
        llmDownloadPermission.startOrRequest(this, llmNotificationPermissionLauncher, start)
    }

    override fun onModelSummary(summary: String, hasValidModel: Boolean) {
        state = state.copy(llmSummary = summary)
    }

    override fun onModelProgressText(text: String) {
        state = state.copy(llmSummary = text)
    }

    /**
     * Display rows of the downloads dialog. The rows carry no URL: each
     * row names its [ModelDownloadCatalog] key explicitly in
     * [catalogKey] and the downloadable models resolve through
     * the catalog, which is the single source for display name, URL,
     * file name, size and pinned SHA-256, so a row can never drift
     * from what the in-app download fetches and verifies — and
     * renaming a display name can no longer break the join in
     * silence. Only the last row — the
     * Hugging Face organisation page, for models the catalog does not
     * carry — still opens the browser.
     */
    private class ModelLink(
        val name: String,
        /** Catalog key of the model, or null for the browse row. */
        val catalogKey: String?,
        val descRes: Int,
        val size: String,
    )

    /**
     * One loose-model entry of the recommendations dialog. Model entries are keyed
     * by their [ModelLanguageGrades] key and resolved against
     * [MODEL_LINKS] for name and size (and against
     * [ModelDownloadCatalog] for the download itself), so the
     * packs can never drift from the downloads table (the old pack
     * table duplicated two URLs by hand). The two surface picks come first
     * (bubble, then keyboard), then the size/accuracy packs, then the
     * post-processing shortcut, which is not a model at all and keeps
     * its own title/description instead of a link's.
     */
    private class RecommendedPack(
        val modelKey: String?,
        val titleRes: Int,
        val descRes: Int,
        val isPostProcessSettings: Boolean,
    )

    /** The pack states for this phone, with its tier's recommended id. */
    private class PackStates(
        val states: Array<ModelPacks.PackState>,
        val recommendedId: ModelPacks.PackId,
    )

    companion object {
        private const val TAG = "ModelsActivity"
        private const val FREE_SPACE_MARGIN = 64L * 1024 * 1024

        /**
         * Intent extra (boolean): apply this phone's recommended
         * pack on open — the Settings «recommended» preset (Miguel's
         * design, 2026-12-25). The application goes through the
         * same [onPackTapped] path as a tap on the pack's own card:
         * an installed pack activates in place, a missing one
         * downloads through the service, an unverified piece asks
         * first.
         */
        const val EXTRA_APPLY_RECOMMENDED_PACK = "apply_recommended_pack"

        init {
            NativeLibraries.ensureAsrLoaded(TAG, true)
        }

        private val CONFIG_KEYS = arrayOf(
            MarkerStore.MODEL_LANGUAGE,
            MarkerStore.MODEL_TRANSLATE,
            MarkerStore.STREAM_CONTEXT_RIGHT,
            MarkerStore.MODEL_THREADS,
            MarkerStore.HARDWARE_BACKEND,
            MarkerStore.ACTIVE_MODEL,
            MarkerStore.CLOUD_ASR_ENGINE,
            MarkerStore.CLOUD_ASR_PROVIDER,
            MarkerStore.CLOUD_ASR_API_URL,
            MarkerStore.CLOUD_ASR_MODEL,
        )

        private val LANGUAGE_TAGS = arrayOf(
            "", "bg-BG", "hr-HR", "cs-CZ", "da-DK", "nl-NL", "en-US", "en-GB",
            "et-EE", "fi-FI", "fr-FR", "de-DE", "el-GR", "hu-HU", "it-IT",
            "lv-LV", "lt-LT", "mt-MT", "pl-PL", "pt-PT", "pt-BR", "ro-RO",
            "ru-RU", "sk-SK", "sl-SI", "es-ES", "sv-SE", "uk-UA",
            "ar-SA", "zh-CN", "hi-IN", "ja-JP", "ko-KR", "tr-TR",
        )

        private val LATENCY_VALUES = listOf("13", "6", "1", "0")

        private const val BROWSE_URL = "https://huggingface.co/handy-computer"

        private val MODEL_LINKS = arrayOf(
            modelLink(ModelLanguageGrades.PARAKEET_110M, R.string.model_desc_parakeet110m, "135 MB"),
            modelLink(ModelLanguageGrades.CANARY_180M, R.string.model_desc_canary_180m, "139 MB"),
            modelLink(ModelLanguageGrades.SENSEVOICE, R.string.model_desc_sensevoice, "241 MB"),
            modelLink(ModelLanguageGrades.WHISPER_SMALL, R.string.model_desc_whisper_small, "257 MB"),
            modelLink(ModelLanguageGrades.NEMOTRON, R.string.model_desc_nemotron, "496 MB"),
            modelLink(ModelLanguageGrades.PARAKEET_V3, R.string.model_desc_parakeet_v3_q8, "485 MB"),
            modelLink(ModelLanguageGrades.QWEN3_ASR, R.string.model_desc_qwen3_asr, "850 MB"),
            modelLink(ModelLanguageGrades.COHERE, R.string.model_desc_cohere_transcribe, "284 MB"),
            ModelLink("huggingface.co/handy-computer", null, R.string.model_desc_browse, ""),
        )

        /** A model row: its name is the catalogue's own display
         *  name for the key, so the rows can never drift from the
         *  table the downloads resolve through. */
        private fun modelLink(key: String, descRes: Int, size: String): ModelLink =
            ModelLink(
                ModelDownloadCatalog.forKey(key)?.displayName ?: key, key, descRes, size
            )

        private val RECOMMENDED_PACKS = arrayOf(
            RecommendedPack(
                ModelSurfaceRecommendation.BUBBLE_MODEL_KEY, 0, R.string.pack_bubble_desc, false
            ),
            RecommendedPack(
                ModelSurfaceRecommendation.KEYBOARD_MODEL_KEY, 0, R.string.pack_keyboard_desc, false
            ),
            RecommendedPack(
                ModelLanguageGrades.CANARY_180M, 0, R.string.pack_ultralight_desc, false
            ),
            RecommendedPack(
                null, R.string.pack_pro_title, R.string.pack_pro_desc, true
            ),
        )

        /** A loose companion (LLM) download, not a pack and not an ASR model. */
        private fun isLlmSnapshot(snapshot: ModelDownloadService.Snapshot): Boolean {
            return snapshot.kind == ModelDownloadService.Kind.LLM && snapshot.packTitle == null
        }

        private fun deviceLanguageTag(): String {
            return Locale.getDefault().toLanguageTag()
        }

        /** Display row for a catalog model key, or null when absent. */
        private fun linkForKey(modelKey: String?): ModelLink? {
            if (modelKey == null) return null
            for (link in MODEL_LINKS) {
                if (modelKey == link.catalogKey) return link
            }
            return null
        }

        private fun dirFileSizes(dir: File): Map<String, Long> {
            val sizes = HashMap<String, Long>()
            val files = dir.listFiles { _, name ->
                name.lowercase(Locale.ROOT).endsWith(".gguf")
            }
            if (files != null) {
                for (file in files) sizes[file.name] = file.length()
            }
            return sizes
        }

        private fun packWhyRes(id: ModelPacks.PackId): Int {
            return when (id) {
                ModelPacks.PackId.SUPER_LITE -> R.string.modelpack_why_superlite
                ModelPacks.PackId.STANDARD -> R.string.modelpack_why_standard
            }
        }

        private fun packTitleRes(id: ModelPacks.PackId): Int {
            return when (id) {
                ModelPacks.PackId.SUPER_LITE -> R.string.modelpack_superlite_title
                ModelPacks.PackId.STANDARD -> R.string.modelpack_standard_title
            }
        }

        private fun tierNameRes(tier: DeviceMemoryPolicy.RamTier): Int {
            return when (tier) {
                DeviceMemoryPolicy.RamTier.MID_6GB -> R.string.modelpack_tier_mid
                DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS -> R.string.modelpack_tier_high
                DeviceMemoryPolicy.RamTier.BASELINE_4GB -> R.string.modelpack_tier_baseline
            }
        }

        private fun sanitizeModelFileName(name: String?): String? {
            if (name == null) return null
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
            for (c in trimmed) {
                if (c == '/' || c == '\\' || c.code < 0x20 || c.code == 0x7f) return null
            }
            return trimmed
        }

        private fun postOnUi(
            weak: WeakReference<ModelsActivity>,
            action: (ModelsActivity) -> Unit,
        ) {
            val activity = weak.get() ?: return
            if (activity.isFinishing || activity.isDestroyed) return
            activity.runOnUiThread {
                if (weak.get() === activity && !activity.isFinishing && !activity.isDestroyed) {
                    action(activity)
                }
            }
        }
    }
}
