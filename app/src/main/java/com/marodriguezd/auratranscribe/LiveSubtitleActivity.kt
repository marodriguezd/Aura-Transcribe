package com.marodriguezd.auratranscribe

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import com.marodriguezd.auratranscribe.ui.subtitles.LiveSubtitleScreen
import com.marodriguezd.auratranscribe.ui.subtitles.LiveSubtitleState
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitleGateUi
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitlePackEntryUi
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitlePacksUi
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale

/**
 * The live-subtitles start screen: the source-language and
 * translation pickers, the start flow (the model gate, the overlay
 * permission, then the MediaProjection consent whose result starts
 * [LiveSubtitleService]), the offer to save the last session's .srt,
 * and the advanced PROJECT_MEDIA help. The activity owns the picker
 * state, the flow state and every action; [LiveSubtitleScreen] only
 * renders. The subtitle pipeline itself — service, capture,
 * translation — is untouched: the service is started with the same
 * intent, action and extras as before.
 *
 * The model gate (live-subtitles design, Pieza 5) runs first in the
 * start flow: [SubtitleModelGate] evaluates the installed models
 * and the `active_model` marker, and any state but READY is
 * explained and resolved inside the flow — download and/or activate
 * the Nemotron through [ModelDownloadService], or continue in batch
 * on the active model with that regime declared — before any system
 * permission is asked for. A gate download the user hides detaches
 * the flow from it; the download itself keeps its own notification
 * and is never cancelled from here.
 *
 * The screen also carries the downloaded translation packs'
 * management (Pieza 6b; grill T4): the packs ML Kit holds on the
 * device, listed through the [SubtitlePackStore] seam with
 * [SubtitlePackPolicy] deciding what is listed, and deletable one
 * by one behind a confirmation — never while a session is active.
 * Downloads themselves stay on the translator's first-use path and
 * this screen's prewarm; nothing here downloads on demand.
 */
class LiveSubtitleActivity : AppCompatActivity() {
    private lateinit var projectionManager: MediaProjectionManager
    private var prewarmTranslator: OnDeviceSubtitleTranslator? = null
    private val packStore: SubtitlePackStore = MlKitSubtitlePackStore()
    private var waitingForOverlayPermission = false
    private var projectionStarted = false

    /** A gate job (download and/or activation) this flow waits on. */
    private var pendingGateJob = false

    /**
     * The gate download flavor parked behind the notification
     * permission request: true = download and activate, false =
     * download only, null = nothing parked.
     */
    private var pendingGateDownloadActivate: Boolean? = null

    private var state by mutableStateOf(LiveSubtitleState())
    private var advancedCommands by mutableStateOf<Pair<String, String>?>(null)

    private val projectionLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK || result.data == null) {
                UiNotify.shortToast(this, getString(R.string.subs_screen_capture_denied))
                finish()
                return@registerForActivityResult
            }

            val serviceIntent = Intent(this, LiveSubtitleService::class.java)
            serviceIntent.action = LiveSubtitleService.ACTION_START
            serviceIntent.putExtra("code", result.resultCode)
            serviceIntent.putExtra("data", result.data)

            startForegroundService(serviceIntent)
            finish()
        }

    private val srtSaveLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) writeStoredSrtTo(uri)
        }

    /**
     * The gate's ear on the download service: while this flow waits
     * on a Nemotron job, its terminal states settle the wait — DONE
     * re-evaluates the gate (and continues the flow when READY),
     * ERROR/CANCELLED surface the failure and start nothing.
     */
    private val gateDownloadListener = ModelDownloadService.Listener { snapshot ->
        if (!pendingGateJob) return@Listener
        if (snapshot.modelKey != ModelLanguageGrades.NEMOTRON) return@Listener
        when (snapshot.status) {
            ModelDownloadService.Status.DONE -> {
                pendingGateJob = false
                onGateJobSettled(success = true)
            }
            ModelDownloadService.Status.ERROR,
            ModelDownloadService.Status.CANCELLED -> {
                pendingGateJob = false
                onGateJobSettled(success = false)
            }
            else -> Unit
        }
    }

    /**
     * MainActivity's notification-permission step, mirrored for the
     * gate's downloads: the permission is asked for first, and the
     * download starts when the answer returns — granted or not (a
     * denial is announced; the download runs without its progress
     * notification, as the first-run flow does).
     */
    private val gateNotificationPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val activate = pendingGateDownloadActivate
                ?: return@registerForActivityResult
            pendingGateDownloadActivate = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && result[Manifest.permission.POST_NOTIFICATIONS] == false
            ) {
                UiNotify.longToast(this, getString(R.string.debug_model_notification_denied))
            }
            startGateDownloadNow(activate)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Restore the flow state across recreation (rotation while the user
        // is in the system overlay settings, or while the screen-capture
        // consent is up): without it onResume would never resume the pending
        // overlay wait, and the projection consent could be launched twice.
        var restoredGateName: String? = null
        var restoredGateDownloading = false
        if (savedInstanceState != null) {
            waitingForOverlayPermission =
                savedInstanceState.getBoolean(STATE_WAITING_OVERLAY, false)
            projectionStarted =
                savedInstanceState.getBoolean(STATE_PROJECTION_STARTED, false)
            pendingGateJob =
                savedInstanceState.getBoolean(STATE_GATE_JOB_PENDING, false)
            pendingGateDownloadActivate =
                when (savedInstanceState.getString(STATE_GATE_DOWNLOAD_FLAVOR)) {
                    FLAVOR_ACTIVATE -> true
                    FLAVOR_PLAIN -> false
                    else -> null
                }
            restoredGateName = savedInstanceState.getString(STATE_GATE)
            restoredGateDownloading =
                savedInstanceState.getBoolean(STATE_GATE_DOWNLOADING, false)
        }

        projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val sourceTags = ArrayList(SubtitleTranslationTargets.SOURCE_TAGS)
        val targetTags = ArrayList(SubtitleTranslationTargets.TAGS)
        state = LiveSubtitleState(
            sourceTags = sourceTags,
            sourceLabels = languageLabels(sourceTags, R.string.subtitle_source_language_auto),
            sourceIndex = maxOf(
                0,
                sourceTags.indexOf(SubtitlePrefs.getSourceLanguage(this)),
            ),
            targetTags = targetTags,
            targetLabels = languageLabels(targetTags, R.string.subtitle_translation_auto),
            targetIndex = maxOf(
                0,
                targetTags.indexOf(SubtitlePrefs.getTranslationTarget(this)),
            ),
        )
        val gateName = restoredGateName
        if (gateName != null) {
            val gate = runCatching {
                SubtitleModelGate.State.valueOf(gateName)
            }.getOrNull()
            if (gate != null && gate != SubtitleModelGate.State.READY) {
                showModelGate(gate)
                if (restoredGateDownloading) {
                    state = state.copy(
                        modelGate = state.modelGate?.copy(downloading = true)
                    )
                }
            }
        }
        ModelDownloadService.addListener(gateDownloadListener)
        setContent {
            AuraTheme {
                AuraAuroraShell {
                    LiveSubtitleScreen(
                        state = state,
                        advancedCommands = advancedCommands,
                        onSourceSelected = { onSourceSelected(it) },
                        onTargetSelected = { onTargetSelected(it) },
                        onStartClick = { beginSubtitleFlow() },
                        onSaveSrtClick = { srtSaveLauncher.launch("subtitles.srt") },
                        onAdvancedClick = { showSubsAdvancedDialog() },
                        onCopyAllowCommand = { copyAllowCommand() },
                        onAdvancedDismiss = { advancedCommands = null },
                        onGateDownloadAndActivate = { startGateDownload(activate = true) },
                        onGateDownloadOnly = { startGateDownload(activate = false) },
                        onGateActivate = { startGateDownload(activate = true) },
                        onGateContinueBatch = {
                            hideModelGate()
                            continueSubtitleFlow()
                        },
                        onGateDismiss = {
                            // Detach this flow from any gate job still
                            // running: the download keeps its own
                            // notification and is not cancelled.
                            pendingGateJob = false
                            hideModelGate()
                        },
                        onDeletePack = { deleteDownloadedPack(it) },
                    )
                }
            }
        }
        prewarmTranslator(false)
        refreshDownloadedPacks()
    }

    /** The old spinners' labels, in the register the audit fixed
     *  (Neon subtitle audit, D-7): the localised "automatic" entry,
     *  then each tag's display name with its first letter
     *  capitalised and NO tag suffix — the platform's locale data
     *  lowercases the first letter in some UI locales ("inglés
     *  (Estados Unidos)"), which read as a different register
     *  next to the pack list's names and the Chinese string. The
     *  pickers and the pack rows share the one derivation
     *  ([capitalizedDisplayName]), so the two controls can no
     *  longer drift apart. Chinese is the one explicit label: the
     *  tag is zh-CN (Simplified), while the platform's locale data
     *  names plain "zh" as Traditional — the entry says
     *  Simplified, which is what the tag and the engine both
     *  serve (Pieza 6a). */
    private fun languageLabels(tags: List<String>, autoRes: Int): List<String> =
        tags.map { tag ->
            if (SubtitleTranslationTargets.AUTO == tag) {
                getString(autoRes)
            } else if (tag == "zh-CN") {
                getString(R.string.subtitle_language_zh_simplified)
            } else {
                capitalizedDisplayName(tag)
            }
        }

    /** A tag's platform display name with its first letter
     *  capitalised in the UI locale — the one label derivation
     *  every language name on this screen goes through. */
    private fun capitalizedDisplayName(tag: String): String =
        Locale.forLanguageTag(tag).displayName.replaceFirstChar {
            it.titlecase(Locale.getDefault())
        }

    private fun onSourceSelected(index: Int) {
        val tag = state.sourceTags[index]
        if (tag == SubtitlePrefs.getSourceLanguage(this)) return
        SubtitlePrefs.setSourceLanguage(this, tag)
        state = state.copy(sourceIndex = index)
        Snackbar.make(
            findViewById(android.R.id.content),
            getString(R.string.subtitle_source_language_saved),
            Snackbar.LENGTH_LONG,
        ).show()
        prewarmTranslator(false)
    }

    private fun onTargetSelected(index: Int) {
        val tag = state.targetTags[index]
        if (tag == SubtitlePrefs.getTranslationTarget(this)) return
        SubtitlePrefs.setTranslationTarget(this, tag)
        state = state.copy(targetIndex = index)
        Snackbar.make(
            findViewById(android.R.id.content),
            getString(R.string.subtitle_translation_saved),
            Snackbar.LENGTH_LONG,
        ).show()
        prewarmTranslator(true)
    }

    /**
     * The PROJECT_MEDIA appops help lives here, next to the session it
     * belongs to, so every subtitle control sits on this one screen
     * (the Settings card only keeps the entry point).
     */
    private fun showSubsAdvancedDialog() {
        val allowCmd = "adb shell appops set --user 0 " + packageName +
            " PROJECT_MEDIA allow"
        val resetCmd = "adb shell appops set --user 0 " + packageName +
            " PROJECT_MEDIA default"
        advancedCommands = allowCmd to resetCmd
    }

    private fun copyAllowCommand() {
        val allowCmd = advancedCommands?.first ?: return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager?
        clipboard?.setPrimaryClip(ClipData.newPlainText("adb", allowCmd))
        Snackbar.make(
            findViewById(android.R.id.content),
            getString(R.string.subs_advanced_copied),
            Snackbar.LENGTH_LONG,
        ).show()
        advancedCommands = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_WAITING_OVERLAY, waitingForOverlayPermission)
        outState.putBoolean(STATE_PROJECTION_STARTED, projectionStarted)
        outState.putString(STATE_GATE, state.modelGate?.gateState?.name)
        outState.putBoolean(
            STATE_GATE_DOWNLOADING, state.modelGate?.downloading == true
        )
        outState.putBoolean(STATE_GATE_JOB_PENDING, pendingGateJob)
        outState.putString(
            STATE_GATE_DOWNLOAD_FLAVOR,
            when (pendingGateDownloadActivate) {
                true -> FLAVOR_ACTIVATE
                false -> FLAVOR_PLAIN
                null -> null
            },
        )
    }

    private fun beginSubtitleFlow() {
        // The model gate runs before everything else in the flow:
        // a state that is not READY is explained and resolved here,
        // inside the flow, instead of surfacing later as a session
        // with no engine or on the wrong pipeline.
        val gate = evaluateModelGate()
        if (gate != SubtitleModelGate.State.READY) {
            showModelGate(gate)
            return
        }
        continueSubtitleFlow()
    }

    /** The pre-gate start flow, unchanged: overlay, then consent. */
    private fun continueSubtitleFlow() {
        if (Settings.canDrawOverlays(this)) {
            startProjection()
        } else if (RestrictedSettingsGuide.showIfNeeded(
                this,
                RestrictedSettingsGuide.Target.OVERLAY,
                {
                    waitingForOverlayPermission = true
                    openOverlaySettings()
                },
                { waitingForOverlayPermission = false },
            )
        ) {
            // Guide shown: the flow resumes from onResume when the
            // user continues to the permission screen and grants it.
        } else {
            waitingForOverlayPermission = true
            openOverlaySettings()
        }
    }

    // --- The model gate (Pieza 5) ---------------------------------

    /** The gate's verdict over the models directory and the marker. */
    private fun evaluateModelGate(): SubtitleModelGate.State {
        val active = MarkerFileHelper.readString(
            this, MarkerStore.ACTIVE_MODEL, ""
        ) ?: ""
        return SubtitleModelGate.evaluate(
            ModelDownloadCatalog.entries(), installedModelSizes(), active
        )
    }

    /** The models directory as file name → length (`.gguf` only,
     *  the listing [ModelPacks.pieceState] judges), gathered the
     *  way ModelsActivity gathers it. */
    private fun installedModelSizes(): Map<String, Long> {
        val sizes = HashMap<String, Long>()
        val files = File(filesDir, "models").listFiles { _, name ->
            name.lowercase(Locale.ROOT).endsWith(".gguf")
        }
        if (files != null) {
            for (file in files) sizes[file.name] = file.length()
        }
        return sizes
    }

    /** The house size format (MainActivity's): decimal MB, rounded. */
    private fun formatModelSize(bytes: Long): String =
        Math.round(bytes / 1_000_000.0).toString() + " MB"

    private fun showModelGate(gate: SubtitleModelGate.State) {
        val entry = ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON)
            ?: return
        state = state.copy(
            modelGate = SubtitleGateUi(
                gateState = gate,
                modelName = entry.displayName,
                modelLabel = entry.displayName + " · " + formatModelSize(entry.sizeBytes),
                // The catalogue's name for the active model, or
                // null when it has none (an imported file): the
                // dialog then speaks its no-name body instead of
                // the old placeholder, which read as a tautology
                // ("the active model is the current model" —
                // Neon subtitle audit, D-3).
                activeModelName = ModelAvailability.activeModelDisplayName(filesDir),
            )
        )
    }

    private fun hideModelGate() {
        state = state.copy(modelGate = null)
    }

    private fun setGateDownloading() {
        state = state.copy(
            modelGate = state.modelGate?.copy(downloading = true)
        )
    }

    /**
     * Starts the gate's download offers — and the activation offer,
     * which rides the same service entry: for an installed file the
     * job verifies it in place and completes without downloading
     * (the service's verified-install short-circuit), then writes
     * `active_model`. A job already running is joined when it is the
     * Nemotron's and refused with an explanation when it is another
     * model's: the service runs one download at a time.
     */
    private fun startGateDownload(activate: Boolean) {
        val snapshot = ModelDownloadService.snapshot()
        if (snapshot.isActive) {
            if (snapshot.modelKey == ModelLanguageGrades.NEMOTRON) {
                pendingGateJob = true
                setGateDownloading()
            } else {
                UiNotify.shortToast(
                    this, getString(R.string.subs_gate_download_busy)
                )
            }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingGateDownloadActivate = activate
            gateNotificationPermissionLauncher.launch(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS)
            )
            return
        }
        startGateDownloadNow(activate)
    }

    private fun startGateDownloadNow(activate: Boolean) {
        val entry = ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON)
            ?: return
        pendingGateJob = true
        setGateDownloading()
        if (activate) {
            ModelDownloadService.startDownloadAndActivate(
                this, entry.key, entry.displayName
            )
        } else {
            ModelDownloadService.startDownload(this, entry.key, entry.displayName)
        }
    }

    /**
     * A gate job this flow waited on has settled. Failure is
     * announced and starts nothing — the user stays on this screen
     * and can try again. Success re-evaluates the gate: READY
     * continues the start flow; anything else (a download-only job
     * lands on the activation offer) is presented as it now stands.
     */
    private fun onGateJobSettled(success: Boolean) {
        if (isFinishing || isDestroyed) return
        if (!success) {
            hideModelGate()
            UiNotify.shortToast(
                this, getString(R.string.subs_gate_download_failed)
            )
            return
        }
        // An activation only wrote the marker: release an idle
        // engine so the session loads the model the marker now
        // names instead of the one a warm process loaded earlier.
        // Best effort — a busy engine keeps its model for now, and
        // the marker rules from its next load on.
        AsrEngineBridge.unloadIfIdle()
        val gate = evaluateModelGate()
        if (gate == SubtitleModelGate.State.READY) {
            hideModelGate()
            continueSubtitleFlow()
        } else {
            showModelGate(gate)
        }
    }

    /**
     * The listener only sees publishes made while it is registered;
     * a job that settled across a recreation is reconciled here
     * against the service's current snapshot.
     */
    private fun reconcileGateJob() {
        if (!pendingGateJob) return
        val snapshot = ModelDownloadService.snapshot()
        if (snapshot.isActive) return
        if (snapshot.modelKey == ModelLanguageGrades.NEMOTRON) {
            when (snapshot.status) {
                ModelDownloadService.Status.DONE -> {
                    pendingGateJob = false
                    onGateJobSettled(success = true)
                }
                ModelDownloadService.Status.ERROR,
                ModelDownloadService.Status.CANCELLED -> {
                    pendingGateJob = false
                    onGateJobSettled(success = false)
                }
                else -> Unit
            }
        } else if (snapshot.status == ModelDownloadService.Status.IDLE) {
            // The job is gone without a trace (the process died
            // with it): drop the wait and present the gate as it
            // now stands.
            pendingGateJob = false
            val gate = evaluateModelGate()
            if (gate == SubtitleModelGate.State.READY) {
                hideModelGate()
            } else {
                showModelGate(gate)
            }
        }
    }

    private fun openOverlaySettings() {
        UiNotify.longToast(this, getString(R.string.subs_grant_overlay_permission))

        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + packageName),
            )
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open overlay settings", e)

            try {
                val appSettings = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + packageName),
                )
                appSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(appSettings)
                UiNotify.longToast(this, getString(R.string.subs_enable_overlay_app_settings))
            } catch (e2: Exception) {
                Log.e(TAG, "Failed to open app settings", e2)
                UiNotify.shortToast(this, getString(R.string.subs_enable_overlay_settings))
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()

        // The save offer reflects the most recent finished session: the
        // service stores its .srt when a session ends, and this screen is
        // where the user comes back to afterwards.
        state = state.copy(srtAvailable = SubtitleSrtStore.hasSession(this))

        // The pack list likewise reflects the store as it now
        // stands (a session may have downloaded a pack, or one may
        // have been deleted elsewhere, since the screen was left).
        refreshDownloadedPacks()

        reconcileGateJob()

        if (waitingForOverlayPermission) {
            waitingForOverlayPermission = false
            if (Settings.canDrawOverlays(this)) {
                startProjection()
            } else {
                UiNotify.shortToast(this, getString(R.string.subs_overlay_required))
            }
        }
    }

    /**
     * Warms the ML Kit language pack for the selected source/target
     * pair so the first live captions are already translated. With an
     * automatic source the two likeliest sources (English, Chinese)
     * are warmed. `notify` surfaces the pack's visible states
     * (downloading / ready / failed) as snackbars; it is set for the
     * user-initiated target change and left off for the silent warm on
     * screen open and on source changes.
     */
    private fun prewarmTranslator(notify: Boolean) {
        val target = SubtitlePrefs.getTranslationTarget(this)
        val targetCode = SubtitleTranslationTargets.languageCode(target) ?: return

        val source = SubtitlePrefs.getSourceLanguage(this)
        val sourceCode: String? = SubtitleTranslationTargets.primaryTag(source)
        val translator = prewarmTranslatorInstance()
        if (sourceCode == null) {
            translator.prewarm(
                "en", targetCode,
                if (notify) translationStatusCallback() else packsRefreshCallback()
            )
            translator.prewarm("zh", targetCode, packsRefreshCallback())
        } else {
            translator.prewarm(
                sourceCode,
                targetCode,
                if (notify) translationStatusCallback() else packsRefreshCallback(),
            )
        }
    }

    private fun prewarmTranslatorInstance(): OnDeviceSubtitleTranslator {
        val existing = prewarmTranslator
        if (existing != null) return existing
        val created = OnDeviceSubtitleTranslator()
        prewarmTranslator = created
        return created
    }

    private fun translationStatusCallback(): OnDeviceSubtitleTranslator.PrewarmCallback =
        object : OnDeviceSubtitleTranslator.PrewarmCallback {
            override fun onReady() {
                refreshDownloadedPacks()
                showTranslationStatus(R.string.subtitle_translation_ready)
            }

            override fun onUnavailable() {
                showTranslationStatus(R.string.subtitle_translation_download_failed)
            }

            override fun onDownloading() {
                showTranslationStatus(R.string.subtitle_translation_downloading)
            }
        }

    private fun showTranslationStatus(stringRes: Int) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            Snackbar.make(
                findViewById(android.R.id.content),
                getString(stringRes),
                Snackbar.LENGTH_LONG,
            ).show()
        }
    }

    /**
     * A silent prewarm ear (Pieza 6b): a pack that lands while this
     * screen is open joins the management list without a snackbar —
     * the list must never lag the store it manages.
     */
    private fun packsRefreshCallback(): OnDeviceSubtitleTranslator.PrewarmCallback =
        object : OnDeviceSubtitleTranslator.PrewarmCallback {
            override fun onReady() {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) refreshDownloadedPacks()
                }
            }
        }

    // --- Downloaded pack management (Pieza 6b) -------------------

    /**
     * Reloads the downloaded-pack list from the store: the raw
     * codes the store reports pass through
     * [SubtitlePackPolicy.listableCodes] — what is listed is the
     * policy's call — and each survivor gets its display label.
     * Runs on open, on resume, after a deletion settles and when a
     * prewarm lands a pack, so the list never names a pack the
     * store no longer holds. A failed read keeps the last list and
     * only surfaces as the error state when there is none.
     */
    private fun refreshDownloadedPacks() {
        val current = state.packs ?: SubtitlePacksUi()
        state = state.copy(
            packs = current.copy(
                loading = true,
                sessionActive = LiveSubtitleService.isSessionActive,
            )
        )
        packStore.downloadedLanguages { codes, error ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val base = state.packs ?: SubtitlePacksUi()
                state = if (error != null || codes == null) {
                    state.copy(
                        packs = base.copy(
                            loading = false,
                            failed = true,
                            sessionActive = LiveSubtitleService.isSessionActive,
                        )
                    )
                } else {
                    state.copy(
                        packs = SubtitlePacksUi(
                            entries = SubtitlePackPolicy.listableCodes(codes)
                                .map { code ->
                                    SubtitlePackEntryUi(code, packLabel(code))
                                },
                            loading = false,
                            failed = false,
                            sessionActive = LiveSubtitleService.isSessionActive,
                        )
                    )
                }
            }
        }
    }

    /** A downloaded pack's display name: the pickers' label for
     *  the language, through the same derivation ([languageLabels]
     *  via [capitalizedDisplayName]) — Chinese keeps its explicit
     *  Simplified name, as there. */
    private fun packLabel(code: String): String {
        if (code == "zh") return getString(R.string.subtitle_language_zh_simplified)
        val tag = SubtitleTranslationTargets.TAGS.firstOrNull {
            SubtitleTranslationTargets.languageCode(it) == code
        }
        return if (tag != null) capitalizedDisplayName(tag) else code
    }

    /**
     * Deletes one downloaded pack through the store and refreshes
     * the list from the store's new state. The gate is the
     * policy's: never while a session is active — the surface
     * declares the block (the same note the card shows) instead of
     * pulling model files from under the session's own translator.
     * After a successful deletion the prewarm translator is
     * dropped: its bookkeeping would still name the pack
     * downloaded, while a fresh instance re-downloads on first
     * use — T4's rule — instead of reporting the pack ready.
     */
    private fun deleteDownloadedPack(code: String) {
        if (!SubtitlePackPolicy.deletionAllowed(LiveSubtitleService.isSessionActive)) {
            UiNotify.shortToast(this, getString(R.string.subs_packs_session_note))
            refreshDownloadedPacks()
            return
        }
        packStore.deleteLanguage(code) { success, _ ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (success) {
                    prewarmTranslator?.cancelAll()
                    prewarmTranslator = null
                    UiNotify.shortToast(this, getString(R.string.subs_packs_deleted))
                } else {
                    UiNotify.shortToast(
                        this, getString(R.string.subs_packs_delete_failed)
                    )
                }
                refreshDownloadedPacks()
            }
        }
    }

    override fun onDestroy() {
        ModelDownloadService.removeListener(gateDownloadListener)
        val translator = prewarmTranslator
        if (translator != null) {
            translator.cancelAll()
            prewarmTranslator = null
        }
        super.onDestroy()
    }

    /** Copies the stored session .srt into the document the user picked. */
    private fun writeStoredSrtTo(uri: Uri) {
        Thread({
            var ok = false
            val source = SubtitleSrtStore.file(this)
            try {
                FileInputStream(source).use { input ->
                    val out: OutputStream = contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("No output stream for $uri")
                    out.use { output ->
                        val buffer = ByteArray(8192)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                        }
                    }
                }
                ok = true
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the session subtitles", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not save the session subtitles", e)
            }
            val saved = ok
            runOnUiThread {
                UiNotify.shortToast(
                    this,
                    getString(if (saved) R.string.srt_saved else R.string.srt_save_failed),
                )
            }
        }, "subtitle-srt-export").start()
    }

    private fun startProjection() {
        if (projectionStarted) return
        projectionStarted = true
        try {
            projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
        } catch (t: RuntimeException) {
            // A failed launch must not latch the flow shut (B7):
            // the flag was set before launching, so a throw left
            // every later tap returning silently at the guard.
            projectionStarted = false
            Log.w(TAG, "Screen capture launch failed", t)
        }
    }

    companion object {
        private const val TAG = "LiveSubtitleActivity"
        private const val STATE_WAITING_OVERLAY = "state_waiting_overlay_permission"
        private const val STATE_PROJECTION_STARTED = "state_projection_started"
        private const val STATE_GATE = "state_model_gate"
        private const val STATE_GATE_DOWNLOADING = "state_model_gate_downloading"
        private const val STATE_GATE_JOB_PENDING = "state_model_gate_job_pending"
        private const val STATE_GATE_DOWNLOAD_FLAVOR = "state_model_gate_download_flavor"
        private const val FLAVOR_ACTIVATE = "activate"
        private const val FLAVOR_PLAIN = "plain"
    }
}
