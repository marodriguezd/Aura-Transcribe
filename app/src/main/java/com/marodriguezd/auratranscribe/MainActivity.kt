package com.marodriguezd.auratranscribe

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.TextUtils
import android.util.Log
import android.util.SparseArray
import android.view.View
import android.widget.LinearLayout
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.marodriguezd.auratranscribe.ui.components.AuraBottomBar
import com.marodriguezd.auratranscribe.ui.components.AuraDestination
import com.marodriguezd.auratranscribe.ui.dictionary.DictionaryScreen
import com.marodriguezd.auratranscribe.ui.dictionary.DictionaryState
import com.marodriguezd.auratranscribe.ui.firstrun.FirstRunDialog
import com.marodriguezd.auratranscribe.ui.firstrun.FirstRunDialogHost
import com.marodriguezd.auratranscribe.ui.home.HomePipelineState
import com.marodriguezd.auratranscribe.ui.home.HomeScreen
import com.marodriguezd.auratranscribe.ui.home.HomeSetupState
import com.marodriguezd.auratranscribe.ui.settings.SettingsScreen
import com.marodriguezd.auratranscribe.ui.settings.SettingsState
import com.marodriguezd.auratranscribe.ui.style.StyleProfileItem
import com.marodriguezd.auratranscribe.ui.style.StyleScreen
import com.marodriguezd.auratranscribe.ui.style.StyleState
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * The app shell (1.3.0 piece 1.3): a Compose [Scaffold] whose content
 * hosts the existing `activity_main` view tree — toolbar plus the four
 * destination containers — inflated once in [onCreate] and bound exactly
 * as the view-based activity bound it, with the Compose [AuraBottomBar]
 * floating over that content (polish piece P4: out of the Scaffold's
 * in-flow bottomBar slot, so destination content scrolls behind its
 * glass). Home's container is a [ComposeView]
 * running [HomeScreen] since the P2 home piece, Dictionary's runs
 * DictionaryScreen since the P2 dictionary piece, Style's runs
 * StyleScreen since the P2 style piece and Settings' runs
 * SettingsScreen since the P2 settings piece: every destination is
 * Compose now, and only the toolbar above them stays a view.
 *
 * The base class stays [AppCompatActivity] (a ComponentActivity, so
 * [setContent] applies unchanged): the hosted views are inflated through
 * the AppCompat inflater and the Settings theme choice is applied by the
 * AppCompat DayNight delegate, both of which a bare ComponentActivity
 * would silently drop on API 26–32.
 */
class MainActivity : AppCompatActivity() {

    /** This surface's microphone-route hold (tanda C M8). */
    private val micRouteOwner = Any()

    companion object {
        private const val TAG = "MainActivity"
        private const val KEY_DESTINATION = "destination"
        private const val KEY_CONTENT_STATE = "content_state"

        /**
         * Intent extra naming a [MainDestinations.Destination] to open
         * on (e.g. the post-processing screen's "Open the Style tab"
         * link). Applied on a fresh create and on [onNewIntent] when the
         * existing instance is reused via singleTask.
         */
        const val EXTRA_DESTINATION =
            "com.marodriguezd.auratranscribe.extra.DESTINATION"

        /** A backup of words + markers + prompts is a few hundred KB at most. */
        private const val BACKUP_MAX_BYTES = 4_194_304L

        init {
            NativeLibraries.ensureAsrLoaded(TAG, true)
        }

        private fun destinationFromIntent(intent: Intent?): MainDestinations.Destination? {
            val name = intent?.getStringExtra(EXTRA_DESTINATION) ?: return null
            return try {
                MainDestinations.Destination.valueOf(name)
            } catch (e: IllegalArgumentException) {
                null
            }
        }
    }

    /** The hosted `activity_main` root, inflated once in [onCreate]. */
    private lateinit var contentRoot: LinearLayout

    private var selectedDestination = MainDestinations.DEFAULT

    /** Compose mirror of [selectedDestination] for the bottom bar. */
    private var barDestination by mutableStateOf(AuraDestination.HOME)

    private var pendingFloatingStart = false
    private var pendingFirstRunDownload = false

    /** Settings streaming-model download waiting on the notification
     *  permission answer. */
    private var pendingStreamingDownload = false

    /** Catalog key chosen in the first-run chooser, or null. */
    private var selectedModelKey: String? = null

    /** First-run download this screen is waiting on, or null. */
    private var pendingFirstRunKey: String? = null

    /** Pack chosen in the first-run chooser, awaiting its start, or null. */
    private var selectedFirstRunPack: ModelPacks.ResolvedPack? = null

    /** Title of the first-run pack download this screen waits on, or null. */
    private var pendingFirstRunPackTitle: String? = null
    private var modelChooserShowing = false

    /** The first-run dialog up on the shell, or null (wave 7: the
     *  flow renders in Compose — see [FirstRunDialogHost]). */
    private var firstRunDialog by mutableStateOf<FirstRunDialog?>(null)

    /** The chooser's resolved recommended pack, kept beside its
     *  rendered card for the pick. */
    private var firstRunChooserPack: ModelPacks.ResolvedPack? = null

    /** The engine choice's resolved variants, in label order. */
    private var firstRunEnginePacks: List<ModelPacks.ResolvedPack> = emptyList()

    private val voiceTestLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                val results =
                    result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                val heard = results?.firstOrNull()
                snackbar(
                    if (!heard.isNullOrBlank()) getString(R.string.voice_test_ok, heard)
                    else getString(R.string.voice_test_empty)
                )
            }
            updateVoiceInputStatus()
        }

    private val permissionsLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            updateVoiceInputStatus()
            updateConnectedMicsList()
        }

    private val floatingMicPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (pendingFloatingStart) {
                pendingFloatingStart = false
                val granted = result[Manifest.permission.RECORD_AUDIO]
                if (granted == true) {
                    // The answer the switch flow was waiting on: run
                    // the turn-on again, now with the mic granted.
                    onFloatingModeChange(true)
                } else {
                    snackbar(getString(R.string.floating_need_mic_body))
                }
            }
        }

    private val downloadNotificationPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (pendingFirstRunDownload) {
                pendingFirstRunDownload = false
                val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    result[Manifest.permission.POST_NOTIFICATIONS]
                } else {
                    null
                }
                if (granted == false) {
                    snackbar(getString(R.string.debug_model_notification_denied))
                }
                startFirstRunDownload()
            } else if (pendingStreamingDownload) {
                pendingStreamingDownload = false
                val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    result[Manifest.permission.POST_NOTIFICATIONS]
                } else {
                    null
                }
                if (granted == false) {
                    snackbar(getString(R.string.debug_model_notification_denied))
                }
                startStreamingDownloadNow()
            }
        }

    /** First-run download states: completion loads the engine, as
     *  before. Each snapshot is routed to exactly one handler — a
     *  pack snapshot belongs to the pack wait, a loose one to the
     *  model wait; feeding both (and letting one delegate to the
     *  other) processed a pack's terminal state twice (tanda C
     *  M10). */
    private val firstRunDownloadListener = ModelDownloadService.Listener { snapshot ->
        if (pendingFirstRunPackTitle != null || snapshot.packTitle != null) {
            onFirstRunPackState(snapshot)
        } else {
            onFirstRunDownloadState(snapshot)
        }
    }

    /** Backup export (Settings card): the user picks the destination
     *  document; the JSON is built and written off the UI thread. */
    private val backupExportLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK || result.data == null
                || result.data?.data == null
            ) {
                return@registerForActivityResult
            }
            val target = result.data?.data ?: return@registerForActivityResult
            Thread({
                var ok = false
                try {
                    val json = BackupArchive.exportJson(filesDir, System.currentTimeMillis())
                    val out: OutputStream? = contentResolver.openOutputStream(target, "wt")
                    if (out == null) throw IOException("no output stream")
                    out.use {
                        it.write(json.toByteArray(StandardCharsets.UTF_8))
                    }
                    ok = true
                } catch (e: Exception) {
                    Log.w(TAG, "Backup export failed", e)
                }
                val written = ok
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    UiNotify.shortToast(
                        this,
                        if (written) R.string.backup_export_done else R.string.backup_io_error
                    )
                }
            }, "backup-export").start()
        }

    /** Backup import (Settings card): the document is read with a size
     *  cap, fully validated by BackupArchive.parse, and only then
     *  applied — a malformed file changes nothing. */
    private val backupImportLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK || result.data == null
                || result.data?.data == null
            ) {
                return@registerForActivityResult
            }
            val source = result.data?.data ?: return@registerForActivityResult
            Thread({
                var outcome: Int
                try {
                    val input: InputStream? = contentResolver.openInputStream(source)
                    if (input == null) throw IOException("no input stream")
                    input.use { stream ->
                        val buffer = ByteArrayOutputStream()
                        BoundedSourceCopy.copy(stream, buffer, BACKUP_MAX_BYTES, -1)
                        val json = buffer.toString(StandardCharsets.UTF_8.name())
                        if (!BackupArchive.apply(filesDir, BackupArchive.parse(json))) {
                            throw IOException("backup apply incomplete")
                        }
                    }
                    outcome = R.string.backup_import_done
                } catch (e: BackupArchive.BackupFormatException) {
                    outcome = R.string.backup_import_invalid
                } catch (e: Exception) {
                    Log.w(TAG, "Backup import failed", e)
                    outcome = R.string.backup_io_error
                }
                val message = outcome
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    UiNotify.shortToast(this, message)
                    if (message == R.string.backup_import_done) {
                        // Imported markers drive switches, style rules
                        // and switches bound once in onCreate; the
                        // screen is recreation-safe by design, so
                        // rebuild it over the restored state.
                        recreate()
                    }
                }
            }, "backup-import").start()
        }

    private val modelProbeGeneration = AtomicInteger()
    private var modelProbeInFlight = false

    // Settings (Compose since the P2 settings piece): the screen
    // renders this state; the activity keeps every load, write and
    // permission flow the view binds ran, with their exact bodies.
    // The engine status line the first-run flows write to is the
    // state's modelStatus field. The mic test's level is its own
    // state: it changes at audio rate, and the screen's level view
    // reads it without re-rendering the whole destination.
    private var settings by mutableStateOf(SettingsState())
    private var micLevel by mutableStateOf(0f)

    // Dictionary (Compose since the P2 dictionary piece): the editor
    // that used to be CustomWordsActivity lives in the destination
    // itself, against its Figma frame. The screen renders this state;
    // the activity keeps the loads, the persistence and every action,
    // with the old screen's exact bodies, all serialized on the same
    // single "custom-words-io" executor the old screen used.
    private var dictionary by mutableStateOf(DictionaryState())
    private lateinit var dictSettings: SettingsManager
    private val dictExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "custom-words-io").apply { isDaemon = true }
    }

    // Home (feat/wispr-home, Compose since the P2 home piece): the
    // screen renders these states; the activity keeps owning the loads,
    // the pipeline probe and every action, exactly as the view binds
    // did. The setup state starts "complete" so the checklist stays
    // hidden until the first refresh lands, as the layout's gone did.
    private var homeSetup by mutableStateOf(
        HomeSetupState(modelDone = true, overlayDone = true, accessibilityDone = false)
    )
    private var homePipeline by mutableStateOf(HomePipelineState())

    /** Whether the floating bubble is live, for Home's quick
     *  card; refreshed with the Settings switch by
     *  [refreshFloatingModeControls], and its toggle runs that
     *  switch's own change flow. */
    private var homeBubbleEnabled by mutableStateOf(false)

    /** The active speech model's catalogue display name for the
     *  Home status line, refreshed off the UI thread by
     *  [refreshHomeModelName]; null while unknown, and for an
     *  active file the catalogue does not carry. Stamped onto the
     *  pipeline state as it changes, so the line can name the
     *  model without the probe owning the derivation. */
    private var homeModelName: String? = null

    /** The pipeline card's armed fix, or null while none is offered. */
    private var homePipelineFixAction: (() -> Unit)? = null
    private val homePipelineGeneration = AtomicInteger()

    /** Load generations for the history and style sections (tanda
     *  C M14): each load captures its generation and only the
     *  latest may paint, the home pipeline's discipline extended
     *  to the two loads that lacked it — two overlapping loads
     *  could otherwise complete out of order and repaint stale
     *  state (a deleted entry briefly resurrected). */
    private val historyGeneration = AtomicInteger()
    private val styleGeneration = AtomicInteger()

    /** Full, unfiltered history as last loaded; the screen renders a
     *  search-filtered view of it (feat/history-complete). */
    private var historyEntries: List<DictationHistory.Entry> by mutableStateOf(ArrayList())

    /** The stored subtitle sessions behind the history's subtitle
     *  entries, by entry timestamp (piece 4, S6): an entry present
     *  here has its sidecar on disk, so its card can expand to the
     *  full text and export the session's .srt; an entry absent
     *  here behaves as a plain dictation. */
    private var subtitleSessions: Map<Long, SubtitleSessionStore.Session> by
        mutableStateOf(emptyMap())

    // Bottom navigation, Style destination (feat/bottom-nav): the style
    // section moved here from PostProcessSettingsActivity so the Style
    // destination owns it. The post-processing screen keeps provider, API
    // key, prompt editor and local LLM only. Style state lives in the same
    // marker files as before (pp_style_contexts, pp_active_style_context,
    // pp_prompts), so both screens used to read one source of truth and
    // now this one does.
    //
    // feat/style-screen-wispr: one choice surface per context. The slim
    // context card only says what the viewed context is for, whether it
    // is the active dictation context, and carries the "Use this style"
    // action; the style itself is picked in the card list below it — one
    // card per profile with the same example sentence in that tone, the
    // resolved one marked. Tapping a card writes the viewed context's
    // rule at once (MainActivity has no Save button; this is the direct
    // write the old "Change style" dropdown performed — the dropdown is
    // gone). Before this branch the cards instead set the global profile;
    // the global profile is now only the fallback a context without a
    // rule resolves to, and it is still picked in the post-processing
    // screen's prompt editor.
    //
    // Compose since the P2 style piece: StyleScreen renders the [style]
    // snapshot; the activity keeps the loads and every write below, with
    // the old binds' exact bodies, and rebuilds the snapshot through
    // refreshStyleState() wherever the binds repainted a view.
    private var style by mutableStateOf(StyleState())
    private var styleSettings: SettingsManager? = null
    private var styleContexts: StyleContexts? = null
    private val styleRules = HashMap<String, String>()
    private val promptProfileIds = ArrayList<String>()
    private var activePromptProfileId: String? = null
    private var selectedStyleContext = StyleContexts.PERSONAL
    private var activeStyleContext: String? = null
    private var styleContextAuto = false
    private var styleLoaded = false
    private var styleUseBusy = false
    private var styleAutoBusy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        contentRoot = layoutInflater.inflate(R.layout.activity_main, null) as LinearLayout
        contentRoot.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        )

        bindSettings()
        setupBottomNav(savedInstanceState)
        bindStyle()
        bindHome()
        bindDictionary()

        updateVoiceInputStatus()

        ModelDownloadService.addListener(firstRunDownloadListener)
        maybeDownloadDebugModel()
        loadStyleSection()

        // The hosted views are not the activity's content view, so the
        // platform's hierarchy restore never reaches them; restore by
        // hand, after the binds, mirroring where the platform restore
        // used to land relative to onCreate (scroll positions, switch
        // and field state of the four ScrollViews).
        if (savedInstanceState != null) {
            @Suppress("DEPRECATION")
            val contentState: SparseArray<Parcelable>? =
                savedInstanceState.getSparseParcelableArray(KEY_CONTENT_STATE)
            if (contentState != null) {
                contentRoot.restoreHierarchyState(contentState)
            }
        }

        setContent {
            AuraTheme {
                // The shell: the bar no longer sits in the
                // Scaffold's bottomBar slot — it floats over the
                // content in this Box (the arrangement the polish
                // pass measured against Mountain, delta B1), now
                // as the opaque MonolithFloating of the Verdigrís
                // Acústico language: destination content scrolls
                // behind a solid monolith, and nothing is captured
                // or blurred for it — the glass kit's behind-window
                // wiring (polish pass P1) left with the glass in
                // wave 1. The Scaffold insets the content by the
                // system bars alone, and the destination lists
                // carry the bar's end clearance themselves
                // (AuraBarClearance), so their last items still
                // rest clear of the bar.
                Box(Modifier.fillMaxSize()) {
                    Scaffold(
                        contentWindowInsets =
                            WindowInsets.systemBars.union(WindowInsets.displayCutout)
                    ) { padding ->
                        AndroidView(
                            factory = { contentRoot },
                            modifier = Modifier
                                .padding(padding)
                                .fillMaxSize()
                        )
                    }
                    AuraBottomBar(
                        selected = barDestination,
                        onSelect = { showDestination(it.toMainDestination()) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    )
                    FirstRunDialogHost(
                        dialog = firstRunDialog,
                        onModelPicked = ::onFirstRunModelPicked,
                        onPackPicked = ::onFirstRunPackPicked,
                        onChooserCancelled = ::onFirstRunChooserCancelled,
                        onEnginePicked = ::onFirstRunEnginePicked,
                        onEngineDismissed = ::onFirstRunEngineDismissed,
                        onStyleContinue = ::onFirstRunStyleContinue,
                        onStyleSkip = ::onFirstRunStyleSkip,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_DESTINATION, selectedDestination.ordinal)
        val contentState = SparseArray<Parcelable>()
        contentRoot.saveHierarchyState(contentState)
        outState.putSparseParcelableArray(KEY_CONTENT_STATE, contentState)
    }

    /**
     * Bottom navigation (feat/bottom-nav): four destinations, one
     * ScrollView each. Switching only changes which ScrollView is
     * visible; every ScrollView keeps its own scroll position, and
     * rotation restores the selected destination plus each ScrollView's
     * position through the saved instance state. Supersedes the top
     * TabLayout (feat/settings-tabs) and its scroll-to-tab behaviour
     * (feat/m3-home-polish): there is no tab tap to scroll for any more,
     * the destination itself is the view.
     */
    private fun setupBottomNav(savedInstanceState: Bundle?) {
        var selected = MainDestinations.DEFAULT.ordinal
        if (savedInstanceState != null) {
            selected = savedInstanceState.getInt(KEY_DESTINATION, selected)
        } else {
            val requested = destinationFromIntent(intent)
            if (requested != null) selected = requested.ordinal
        }
        showDestination(MainDestinations.fromOrdinal(selected))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        this.intent = intent
        val requested = destinationFromIntent(intent) ?: return
        showDestination(requested)
    }

    private fun showDestination(destination: MainDestinations.Destination) {
        selectedDestination = destination
        barDestination = destination.toAuraDestination()
        for (candidate in MainDestinations.Destination.values()) {
            val scroll = contentRoot.findViewById<View>(candidate.scrollViewId)
            if (scroll != null) {
                scroll.visibility = if (candidate == destination) View.VISIBLE else View.GONE
            }
        }
    }

    private fun MainDestinations.Destination.toAuraDestination(): AuraDestination =
        AuraDestination.entries[ordinal]

    private fun AuraDestination.toMainDestination(): MainDestinations.Destination =
        MainDestinations.fromOrdinal(ordinal)

    private fun bindStyle() {
        styleSettings = SettingsManager(this)
        styleContexts = StyleContexts(filesDir)
        val styleView = contentRoot.findViewById<ComposeView>(R.id.scroll_style)
        styleView.setContent {
            AuraTheme {
                AuraAuroraShell {
                    StyleScreen(
                        state = style,
                        onSelectContext = { selectStyleContext(it) },
                        onUseClick = { toggleActiveStyleContext() },
                        onAutoClick = { toggleStyleAuto() },
                        onSelectProfile = { applyStyleCardToContext(it) },
                        onEditProfile = { openPromptEditor(it) },
                        onNewProfile = { openPromptEditorForNew() }
                    )
                }
            }
        }
    }

    /** Browsing the context tabs only changes the viewed context; the
     *  active dictation context changes solely through the Use action
     *  ([toggleActiveStyleContext]), as the toggle group behaved. */
    private fun selectStyleContext(context: String) {
        if (context == selectedStyleContext) return
        selectedStyleContext = context
        refreshStyleState()
    }

    /** Marker-file I/O for the Style destination, off the main thread. */
    private fun runStyleIo(io: Runnable) {
        Thread(io, "style-io").start()
    }

    /** Loads prompt profiles, per-context rules and the active context. */
    private fun loadStyleSection() {
        val settings = styleSettings ?: return
        val contexts = styleContexts ?: return
        val generation = styleGeneration.incrementAndGet()
        runStyleIo {
            val ids = settings.promptProfileIds
            val rules = contexts.loadAll()
            val activeContext = contexts.activeContext
            val autoContext = contexts.isAutoActive
            val activeProfile = settings.activePromptProfileId
            runOnUiThread {
                if (generation != styleGeneration.get()) return@runOnUiThread
                if (isFinishing || isDestroyed) return@runOnUiThread
                promptProfileIds.clear()
                if (ids != null) promptProfileIds.addAll(ids)
                if (promptProfileIds.isEmpty()) {
                    promptProfileIds.add(SettingsManager.PROMPT_DEFAULT_ID)
                }
                styleRules.clear()
                if (rules != null) styleRules.putAll(rules)
                activeStyleContext = activeContext
                styleContextAuto = autoContext
                activePromptProfileId = activeProfile
                if (activeContext != null && StyleContexts.isValidContext(activeContext)) {
                    selectedStyleContext = activeContext
                }
                refreshStyleState()
                styleLoaded = true
            }
        }
    }

    /**
     * Turns the selected tab's context on as the active dictation context,
     * or off again when it is already active. Browsing tabs never changes
     * the active context on its own; only this explicit action does.
     */
    private fun toggleActiveStyleContext() {
        val context = selectedStyleContext
        val turningOff = context == activeStyleContext
        styleUseBusy = true
        refreshStyleState()
        val contexts = styleContexts ?: return
        runStyleIo {
            val saved = if (turningOff) {
                contexts.setActiveContext(null)
            } else {
                contexts.setActiveContext(context)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                styleUseBusy = false
                if (saved) {
                    activeStyleContext = if (turningOff) null else context
                    // Pinning (or clearing) a context replaces Automatic:
                    // both live in the same marker.
                    if (!turningOff) styleContextAuto = false
                    refreshStyleState()
                    UiNotify.shortToast(
                        this,
                        if (turningOff) {
                            getString(R.string.pp_style_deactivated)
                        } else {
                            getString(
                                R.string.pp_style_activated_for,
                                styleContextLabel(context)
                            )
                        }
                    )
                } else {
                    UiNotify.shortToast(this, R.string.pp_prompt_save_failed)
                    refreshStyleState()
                }
            }
        }
    }

    /**
     * Turns the Automatic context mode on or off. Automatic stores the
     * `auto` value in the same active-context marker, so turning a
     * context on by hand replaces it and the resolution classifies each
     * dictation's target app instead (see [AppCategoryClassifier]).
     */
    private fun toggleStyleAuto() {
        val turningOff = styleContextAuto
        styleAutoBusy = true
        refreshStyleState()
        val contexts = styleContexts ?: return
        runStyleIo {
            val saved = if (turningOff) {
                contexts.setActiveContext(null)
            } else {
                contexts.setActiveAuto()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                styleAutoBusy = false
                if (saved) {
                    styleContextAuto = !turningOff
                    if (!turningOff) activeStyleContext = null
                    refreshStyleState()
                    UiNotify.shortToast(
                        this,
                        if (turningOff) {
                            getString(R.string.pp_style_deactivated)
                        } else {
                            getString(R.string.pp_style_auto_activated)
                        }
                    )
                } else {
                    UiNotify.shortToast(this, R.string.pp_prompt_save_failed)
                    refreshStyleState()
                }
            }
        }
    }

    private fun styleContextLabel(context: String): String {
        if (StyleContexts.WORK == context) return getString(R.string.pp_style_context_work)
        if (StyleContexts.EMAIL == context) return getString(R.string.pp_style_context_email)
        if (StyleContexts.OTHER == context) return getString(R.string.pp_style_context_other)
        return getString(R.string.pp_style_context_personal)
    }

    private fun styleAppliesRes(context: String): Int {
        if (StyleContexts.WORK == context) return R.string.pp_style_applies_work
        if (StyleContexts.EMAIL == context) return R.string.pp_style_applies_email
        if (StyleContexts.OTHER == context) return R.string.pp_style_applies_other
        return R.string.pp_style_applies_personal
    }

    private fun styleDescRes(profileId: String?): Int {
        if (SettingsManager.PROMPT_FORMAL_ID == profileId) return R.string.pp_style_desc_formal
        if (SettingsManager.PROMPT_CASUAL_ID == profileId) return R.string.pp_style_desc_casual
        if (SettingsManager.PROMPT_VERY_CASUAL_ID == profileId) {
            return R.string.pp_style_desc_very_casual
        }
        if (SettingsManager.PROMPT_EXCITED_ID == profileId) {
            return R.string.pp_style_desc_excited
        }
        if (SettingsManager.PROMPT_DEFAULT_ID == profileId) {
            return R.string.pp_style_desc_default
        }
        return R.string.pp_style_desc_custom
    }

    private fun styleExampleRes(profileId: String?): Int {
        if (SettingsManager.PROMPT_FORMAL_ID == profileId) {
            return R.string.pp_style_example_formal
        }
        if (SettingsManager.PROMPT_CASUAL_ID == profileId) {
            return R.string.pp_style_example_casual
        }
        if (SettingsManager.PROMPT_VERY_CASUAL_ID == profileId) {
            return R.string.pp_style_example_very_casual
        }
        if (SettingsManager.PROMPT_EXCITED_ID == profileId) {
            return R.string.pp_style_example_excited
        }
        return R.string.pp_style_example_default
    }

    private fun promptLabel(id: String): String? = styleSettings?.getPromptProfileLabel(id)

    /**
     * Rebuilds the screen's snapshot from the loaded fields: the viewed
     * context and its applies line, which context (if any) is active
     * for dictation, the Use/Automatic button labels, and one card item
     * per prompt profile (built-ins first, then the user's own prompts)
     * with the profile the viewed context resolves to — its own rule,
     * else the global profile — marked resolved. This is the single
     * repaint the old refreshStyleCard + rebuildStyleCards pair did.
     */
    private fun refreshStyleState() {
        val resolvedId = StyleContexts.resolveProfileId(
            styleRules, selectedStyleContext,
            activePromptProfileId, HashSet(promptProfileIds)
        )
        val activeText: String
        val useLabelRes: Int
        if (styleContextAuto) {
            activeText = getString(R.string.pp_style_active_auto)
            useLabelRes = R.string.pp_style_use_context
        } else if (activeStyleContext == null) {
            activeText = getString(R.string.pp_style_active_none)
            useLabelRes = R.string.pp_style_use_context
        } else {
            activeText = getString(
                R.string.pp_style_active_for, styleContextLabel(activeStyleContext!!)
            )
            useLabelRes = if (activeStyleContext == selectedStyleContext) {
                R.string.pp_style_stop_using_context
            } else {
                R.string.pp_style_use_context
            }
        }
        style = StyleState(
            selectedContext = selectedStyleContext,
            appliesRes = styleAppliesRes(selectedStyleContext),
            activeText = activeText,
            useLabelRes = useLabelRes,
            autoLabelRes = if (styleContextAuto) {
                R.string.pp_style_stop_auto
            } else {
                R.string.pp_style_use_auto
            },
            useEnabled = !styleUseBusy,
            autoEnabled = !styleAutoBusy,
            profiles = promptProfileIds.map { id ->
                StyleProfileItem(
                    id = id,
                    label = promptLabel(id) ?: "",
                    descRes = styleDescRes(id),
                    exampleRes = styleExampleRes(id),
                    resolved = id == resolvedId,
                    custom = !PromptProfiles.isBuiltInId(id)
                )
            }
        )
    }

    /**
     * Writes the tapped card's profile as the viewed context's rule, at
     * once (no Save button on this screen). A context that only resolves
     * through the global fallback gets its own explicit rule this way;
     * tapping the card the context already points to does nothing.
     */
    private fun applyStyleCardToContext(profileId: String?) {
        if (profileId == null || profileId == styleRules[selectedStyleContext]) {
            return
        }
        val context = selectedStyleContext
        val contexts = styleContexts ?: return
        runStyleIo {
            val saved = contexts.putRule(context, profileId)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (saved) {
                    styleRules[context] = profileId
                    refreshStyleState()
                    UiNotify.shortToast(
                        this,
                        getString(R.string.pp_style_saved_for, styleContextLabel(context))
                    )
                } else {
                    UiNotify.shortToast(this, R.string.pp_prompt_save_failed)
                    refreshStyleState()
                }
            }
        }
    }

    /**
     * The E1 card's Edit action: the prompt editor opens on that very
     * profile, its custom management unfolded — the editor honours
     * the requested id as its initial selection when it still exists.
     */
    private fun openPromptEditor(profileId: String) {
        val intent = Intent(this, PostProcessSettingsActivity::class.java)
        intent.putExtra(
            PostProcessSettingsActivity.EXTRA_PROMPT_PROFILE_ID, profileId
        )
        startActivity(intent)
    }

    /**
     * The E1 new-profile entry below the card stack: the prompt
     * editor opens on its Custom fold, where the New action and its
     * name dialog live, exactly as checking the Custom chip lands.
     */
    private fun openPromptEditorForNew() {
        val intent = Intent(this, PostProcessSettingsActivity::class.java)
        intent.putExtra(PostProcessSettingsActivity.EXTRA_PROMPT_OPEN_CUSTOM, true)
        startActivity(intent)
    }

    /**
     * Settings (Compose since the P2 settings piece): the screen
     * renders the activity's [settings] state and reports every action
     * back here, so the loads, the writes and the permission flows run
     * exactly as the view binds ran them. The initial state is the old
     * binds' initial derivation (the theme group's check, the language
     * spinner's selection, the marker switches' existence reads, the
     * mic test's device line); the refresh steps below then re-derive
     * the floating and mic states, as the binds' own refreshes did.
     */
    private fun bindSettings() {
        val settingsManager = SettingsManager(this)
        settings = SettingsState(
            themeMode = ThemePrefs.getMode(this),
            languageTag = LocalePrefs.getTag(this),
            voiceMessage = getString(R.string.voice_status_ready),
            connectedMicsText = getString(R.string.desc_audio_input),
            micDeviceText = getString(
                R.string.mic_test_active_device,
                AudioDeviceManager.getActiveInputDeviceName(this)
            ),
            modelStatus = getString(R.string.status_checking),
            recommendedPresetLabel = recommendedPresetLabel(),
            streamingModelLabel = streamingModelLabel(),
            idleUnload = settingsManager.idleUnloadPreference,
            autoRecord = MarkerFileHelper.exists(this, MarkerStore.AUTO_RECORD),
            pauseAudio = MarkerFileHelper.exists(this, MarkerStore.PAUSE_AUDIO),
            selectTranscription =
                MarkerFileHelper.exists(this, MarkerStore.SELECT_TRANSCRIPTION),
            recordBackground = !MarkerFileHelper.exists(this, MarkerStore.STOP_ON_HIDE),
            autoStop = MarkerFileHelper.exists(this, MarkerStore.AUTO_STOP),
            dictationCleanup = settingsManager.isDictationCleanupEnabled,
            subtitleLines = SubtitlePrefs.getMaxLines(this),
            subtitleDelay = SubtitlePrefs.getDelayMode(this),
        )
        val settingsView = contentRoot.findViewById<ComposeView>(R.id.scroll_settings)
        settingsView.setContent {
            AuraTheme {
                AuraAuroraShell {
                    SettingsScreen(
                        state = settings,
                        micLevel = micLevel,
                        onThemeChange = { setThemeMode(it) },
                        onLanguageChange = { setLanguageTag(it) },
                        onVoiceGrantClick = { checkAndRequestPermissions() },
                        onVoiceTryClick = { launchVoiceTest() },
                        onVoiceHelpClick = { showHelpDialog() },
                        onFloatingChange = { onFloatingModeChange(it) },
                        onOverlayPermissionClick = {
                            if (!RestrictedSettingsGuide.showIfNeeded(
                                    this,
                                    RestrictedSettingsGuide.Target.OVERLAY,
                                    this::openOverlayPermissionSettings, null
                                )
                            ) {
                                openOverlayPermissionSettings()
                            }
                        },
                        onAccessibilityPermissionClick = {
                            try {
                                startActivity(
                                    Intent(this, AccessibilityDisclosureActivity::class.java)
                                )
                            } catch (t: RuntimeException) {
                                Log.e(TAG, "Error opening the accessibility disclosure", t)
                            }
                        },
                        onFieldScopeChange = { onFieldScopeChange(it) },
                        onMicModeChange = { onMicModeChange(it) },
                        onMicTestClick = {
                            if (isMicTesting) stopMicTest() else startMicTest()
                        },
                        onSubsStartClick = {
                            startActivity(Intent(this, LiveSubtitleActivity::class.java))
                        },
                        onModelsClick = {
                            startActivity(Intent(this, ModelsActivity::class.java))
                        },
                        onRecommendedPresetClick = {
                            startActivity(
                                Intent(this, ModelsActivity::class.java)
                                    .putExtra(
                                        ModelsActivity.EXTRA_APPLY_RECOMMENDED_PACK, true
                                    )
                            )
                        },
                        onStreamingDownloadClick = { startStreamingDownload() },
                        onPostProcessClick = {
                            startActivity(Intent(this, PostProcessSettingsActivity::class.java))
                        },
                        onIdleUnloadChange = { preference ->
                            SettingsManager(this).setIdleUnloadPreference(preference)
                            settings = settings.copy(idleUnload = preference)
                        },
                        onImeSettingsClick = {
                            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                        },
                        onAutoRecordChange = {
                            onMarkerSwitch(MarkerStore.AUTO_RECORD, false, it)
                        },
                        onPauseAudioChange = {
                            onMarkerSwitch(MarkerStore.PAUSE_AUDIO, false, it)
                        },
                        onSelectTranscriptionChange = {
                            onMarkerSwitch(MarkerStore.SELECT_TRANSCRIPTION, false, it)
                        },
                        onRecordBackgroundChange = {
                            onMarkerSwitch(MarkerStore.STOP_ON_HIDE, true, it)
                        },
                        onAutoStopChange = {
                            onMarkerSwitch(MarkerStore.AUTO_STOP, false, it)
                        },
                        onCleanupChange = { checked ->
                            // A flag marker (absent = on), not an existence
                            // marker: it writes through SettingsManager, as
                            // its old bind did. The Rust engine reads the
                            // same marker on every final dictation.
                            SettingsManager(this).setDictationCleanupEnabled(checked)
                            settings = settings.copy(dictationCleanup = checked)
                        },
                        onSubtitleLinesChange = { lines ->
                            SubtitlePrefs.setMaxLines(this, lines)
                            settings = settings.copy(subtitleLines = lines)
                        },
                        onSubtitleDelayChange = { mode ->
                            SubtitlePrefs.setDelayMode(this, mode)
                            settings = settings.copy(subtitleDelay = mode)
                        },
                        onBackupExportClick = {
                            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                            intent.addCategory(Intent.CATEGORY_OPENABLE)
                            intent.type = "application/json"
                            intent.putExtra(Intent.EXTRA_TITLE, "aura-backup.json")
                            backupExportLauncher.launch(intent)
                        },
                        onBackupImportClick = {
                            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                            intent.addCategory(Intent.CATEGORY_OPENABLE)
                            intent.type = "application/json"
                            backupImportLauncher.launch(intent)
                        },
                        onAboutClick = {
                            startActivity(Intent(this@MainActivity, AboutActivity::class.java))
                        }
                    )
                }
            }
        }
        refreshFloatingModeControls()
        refreshMicModeControls()
        refreshModelRows()
    }

    /**
     * The Settings preset row's label: this phone's recommended
     * pack named with its total size, or empty when the pack does
     * not resolve as installable here (the row then stays out).
     * The recommendation is [ModelPacks]' own, never a second logic.
     */
    private fun recommendedPresetLabel(): String {
        val tier = SettingsManager(this).deviceRamTier
        val resolved = ModelPacks.resolve(ModelPacks.recommendedPackForTier(tier), tier)
        if (!resolved.installable()) return ""
        return getString(packTitleRes(resolved.def.id)) + " · " +
            formatModelSize(resolved.totalBytes())
    }

    /**
     * The streaming model's Settings label: its catalog name and
     * size when the verified-size file is on the phone, null when
     * the streaming surface still needs its model. Presence is
     * judged by exact catalog size, the packs' conservative rule.
     */
    private fun streamingModelLabel(): String? {
        val entry = ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON) ?: return null
        val file = File(File(filesDir, "models"), entry.fileName)
        if (!file.isFile || file.length() != entry.sizeBytes) return null
        return entry.displayName + " · " + formatModelSize(entry.sizeBytes)
    }

    /**
     * The subtitles group's streaming download: the Nemotron as a
     * loose catalog download (no activation — it is the streaming
     * surface's engine, and the surfaces pick it up by name), behind
     * the same notification-permission step as the first-run
     * downloads.
     */
    private fun startStreamingDownload() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingStreamingDownload = true
            downloadNotificationPermissionLauncher.launch(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS)
            )
            return
        }
        startStreamingDownloadNow()
    }

    private fun startStreamingDownloadNow() {
        val entry = ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON) ?: return
        ModelDownloadService.startDownload(this, entry.key, entry.displayName)
        setModelStatus(R.string.debug_model_downloading)
    }

    /** One of the general card's existence markers: the switch state
     *  is the marker's existence, inverted for STOP_ON_HIDE (whose
     *  switch reads "record in background"). The write is the old
     *  marker-switch listener's, on the marker-io lane. */
    private fun onMarkerSwitch(fileName: String, inverted: Boolean, checked: Boolean) {
        MarkerIo.setExistsAsync(this, fileName, checked != inverted)
        settings = when (fileName) {
            MarkerStore.AUTO_RECORD -> settings.copy(autoRecord = checked)
            MarkerStore.PAUSE_AUDIO -> settings.copy(pauseAudio = checked)
            MarkerStore.SELECT_TRANSCRIPTION ->
                settings.copy(selectTranscription = checked)
            MarkerStore.STOP_ON_HIDE -> settings.copy(recordBackground = checked)
            MarkerStore.AUTO_STOP -> settings.copy(autoStop = checked)
            else -> settings
        }
    }

    /** The theme radio group's write: a changed mode is stored and a
     *  running overlay service is restarted so it re-reads it. */
    private fun setThemeMode(newMode: Int) {
        if (newMode != ThemePrefs.getMode(this)) {
            ThemePrefs.setMode(this, newMode)
            if (isServiceRunning(FloatingOverlayService::class.java)) {
                try {
                    startService(Intent(this, FloatingOverlayService::class.java))
                } catch (ignored: Throwable) {
                }
            }
        }
        settings = settings.copy(themeMode = newMode)
    }

    /** The language spinner's write (its init guard has no Compose
     *  counterpart: the picker only reports a user's tap). */
    private fun setLanguageTag(tag: String) {
        if (tag != LocalePrefs.getTag(this)) {
            LocalePrefs.setTag(this, tag)
        }
        settings = settings.copy(languageTag = LocalePrefs.getTag(this))
    }

    /** The post-processing row's value: the active local cleanup
     *  model's display name, derived exactly as the Models screen
     *  derives its active pack — the companion counts only while the
     *  local stage is the selected provider. Off the UI thread: the
     *  derivation reads markers and the model store. */
    private fun refreshModelRows() {
        MarkerIo.executor().execute {
            val settingsManager = SettingsManager(this)
            var llmName: String? = null
            if (SettingsManager.PROVIDER_LOCAL_LLM == settingsManager.providerId) {
                val active = LocalLlmModelStore(filesDir).activeModelName
                if (active != null) {
                    llmName = LlmDownloadCatalog.forFileName(active)?.displayName
                }
            }
            val name = llmName
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                settings = settings.copy(localLlmName = name)
            }
        }
    }

    /** The engine status line the models block and the first-run
     *  flows share (the old text_status view). */
    private fun setModelStatus(@StringRes res: Int) {
        settings = settings.copy(modelStatus = getString(res))
    }

    override fun onResume() {
        super.onResume()

        updateVoiceInputStatus()
        refreshFloatingModeControls()
        refreshSetupCard()
        refreshMicModeControls()
        refreshModelRows()
        refreshHistory()
        refreshHomePipeline()
        refreshHomeModelName()
        refreshDictionary()

        maybeDownloadDebugModel()
        // A custom prompt created or deleted in the post-processing screen
        // must show up in the Style preset cards on return.
        if (styleLoaded) {
            loadStyleSection()
        }
    }

    /** The floating switch's change flow, as its view listener ran
     *  it: off stops the service; on needs the overlay permission
     *  first (with the restricted-settings guide on sideloaded
     *  installs), then the microphone permission, and only then
     *  starts. A blocked turn-on leaves the switch off. Home's start
     *  button and the mic permission answer land here too — they used
     *  to flip the switch view so this same flow ran. */
    private fun onFloatingModeChange(isChecked: Boolean) {
        if (!isChecked) {
            settings = settings.copy(floatingEnabled = false)
            stopService(Intent(this, FloatingOverlayService::class.java))
        } else if (!Settings.canDrawOverlays(this)) {
            settings = settings.copy(floatingEnabled = false)
            if (!RestrictedSettingsGuide.showIfNeeded(
                    this,
                    RestrictedSettingsGuide.Target.OVERLAY,
                    this::openOverlayPermissionSettings, null
                )
            ) {
                UiNotify.longToast(this, R.string.floating_overlay_permission_msg)
                openOverlayPermissionSettings()
            }
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingFloatingStart = true
            settings = settings.copy(floatingEnabled = false)
            floatingMicPermissionLauncher.launch(
                arrayOf(Manifest.permission.RECORD_AUDIO)
            )
        } else {
            settings = settings.copy(floatingEnabled = true)
            startFloatingService()
        }
    }

    /** The field-scope switch's write: store it and tell a running
     *  overlay service to re-read it. */
    private fun onFieldScopeChange(isChecked: Boolean) {
        settings = settings.copy(fieldScopeEnabled = isChecked)
        SettingsManager(this).setFloatingFieldScopeEnabled(isChecked)
        if (isServiceRunning(FloatingOverlayService::class.java)) {
            try {
                startService(
                    Intent(this, FloatingOverlayService::class.java)
                        .setAction(FloatingOverlayService.ACTION_REFRESH_SCOPE)
                )
            } catch (t: Throwable) {
                Log.e(TAG, "Error refreshing the floating scope", t)
            }
        }
    }

    // Set-up checklist on Home (piece 4.5): the model, the overlay
    // permission and — as an optional extra — Accessibility. The
    // screen's rows lead to the flows wired in bindHome; this refresh
    // only re-derives the three done flags (the card hides itself once
    // the two essentials are in place; the Accessibility row is an
    // extra offered while the card is up, not a requirement — its
    // permanent home is the floating card in Settings).
    private fun refreshSetupCard() {
        homeSetup = HomeSetupState(
            modelDone = ModelAvailability.isModelReady(filesDir),
            overlayDone = Settings.canDrawOverlays(this),
            accessibilityDone = FloatingDictationAccessibilityService.isEnabled()
        )
    }

    private fun refreshFloatingModeControls() {
        settings = settings.copy(
            floatingEnabled = Settings.canDrawOverlays(this) &&
                isServiceRunning(FloatingOverlayService::class.java),
            fieldScopeEnabled = SettingsManager(this).isFloatingFieldScopeEnabled
        )
        homeBubbleEnabled = settings.floatingEnabled
    }

    private fun openOverlayPermissionSettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Error opening overlay permission settings", t)
        }
    }

    /** The mic-mode radio group's write: choosing Bluetooth asks for
     *  the nearby-devices permission first (API 31+); the mode is
     *  stored either way and the connected-devices line refreshed. */
    private fun onMicModeChange(newMode: String) {
        if (newMode == AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY
            && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsLauncher.launch(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
            )
        }
        SettingsManager(this).setMicMode(newMode)
        settings = settings.copy(micMode = newMode)
        updateConnectedMicsList()
    }

    private fun refreshMicModeControls() {
        AudioDeviceManager.withMicMode(this) { currentMode ->
            if (isFinishing || isDestroyed) return@withMicMode
            settings = settings.copy(micMode = currentMode)
        }

        updateConnectedMicsList()
    }

    private fun updateConnectedMicsList() {
        val connected = AudioDeviceManager.getConnectedInputDevices(this)
        val text = if (connected.isNotEmpty()) {
            val sb = StringBuilder(getString(R.string.desc_audio_input))
            sb.append("\n\n").append(getString(R.string.mic_connected_label)).append(" ")
            sb.append(TextUtils.join(", ", connected))
            sb.toString()
        } else {
            getString(R.string.desc_audio_input)
        }
        settings = settings.copy(connectedMicsText = text)
    }

    private val micTestBridge = AudioRecordBridge()
    private var isMicTesting = false

    private fun startMicTest() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }

        AudioDeviceManager.withMicMode(this, this::startMicTestWithMode)
    }

    private fun startMicTestWithMode(micMode: String) {
        if (isFinishing || isDestroyed) return

        val started = micTestBridge.start(this, micMode, object : AudioRecordBridge.Callback {
            override fun onAudioChunk(directBuffer: ByteBuffer, bytesRead: Int) {}

            override fun onAudioLevel(level: Float) {
                runOnUiThread {
                    if (isMicTesting) micLevel = level
                }
            }

            override fun onError(message: String) {
                runOnUiThread { stopMicTest() }
            }
        })

        if (started) {
            isMicTesting = true
            settings = settings.copy(
                micTesting = true,
                micDeviceText = getString(
                    R.string.mic_test_active_device,
                    AudioDeviceManager.getActiveInputDeviceName(this)
                ),
                micHeadset = AudioDeviceManager.shouldShowHeadsetIcon(this)
            )
        } else {
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        }
    }

    private fun stopMicTest() {
        if (!isMicTesting) return
        isMicTesting = false
        micTestBridge.stop()
        AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        micLevel = 0f
        settings = settings.copy(micTesting = false, micHeadset = false)
    }

    private fun startFloatingService() {
        val serviceIntent = Intent(this, FloatingOverlayService::class.java)
            .setAction(FloatingOverlayService.ACTION_START)
        ContextCompat.startForegroundService(this, serviceIntent)
    }

    private fun isServiceRunning(serviceClass: Class<*>): Boolean {
        if (FloatingOverlayService::class.java == serviceClass) {
            return FloatingOverlayService.isRunning()
        }
        return false
    }

    override fun onPause() {
        super.onPause()
        stopMicTest()
    }

    override fun onDestroy() {
        ModelDownloadService.removeListener(firstRunDownloadListener)
        stopMicTest()
        dictExecutor.shutdown()
        super.onDestroy()
    }

    private fun updateVoiceInputStatus() {
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        if (!micGranted) {
            settings = settings.copy(
                voiceReady = false,
                voiceMessage = getString(R.string.voice_status_need_mic),
                voiceGrantVisible = true,
                voiceTryEnabled = false
            )
            return
        }

        if (isOurAppDefaultRecognizer()) {
            settings = settings.copy(
                voiceReady = true,
                voiceMessage = getString(R.string.voice_status_ready),
                voiceGrantVisible = false,
                voiceTryEnabled = true
            )
        } else {
            settings = settings.copy(
                voiceReady = false,
                voiceMessage = getString(R.string.voice_status_almost),
                voiceGrantVisible = false,
                voiceTryEnabled = true
            )
        }
    }

    private fun isOurAppDefaultRecognizer(): Boolean {
        val recog = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        val resolved = packageManager.resolveActivity(recog, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved != null && resolved.activityInfo != null &&
            packageName == resolved.activityInfo.packageName
    }

    /**
     * The Home hero's door: open the app's own dictation surface
     * explicitly — the recognizer popup other apps call — so the
     * dictation starts on Aura's engine and lands in the history
     * whatever the device's default recognizer is.
     */
    private fun launchHomeDictation() {
        try {
            startActivity(Intent(this, RecognizeActivity::class.java))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not open the dictation surface", e)
            snackbar(getString(R.string.voice_test_failed))
        }
    }

    private fun launchVoiceTest() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        intent.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        try {
            voiceTestLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No RECOGNIZE_SPEECH handler", e)
            snackbar(getString(R.string.voice_test_failed))
        }
    }

    private fun showHelpDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.voice_help_title)
            .setMessage(R.string.voice_help_body)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun snackbar(message: String) {
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show()
    }

    /**
     * Home (feat/wispr-home; Compose since the P2 home piece): the
     * screen renders the activity's home states and reports every tap
     * back here, so the loads, the pipeline probe and the actions run
     * exactly as the view binds ran them. The start button only flips
     * the floating-bubble switch, so the existing overlay/mic
     * permission flow runs unchanged.
     */
    private fun bindHome() {
        val homeView = contentRoot.findViewById<ComposeView>(R.id.scroll_home)
        homeView.setContent {
            AuraTheme {
                AuraAuroraShell {
                    HomeScreen(
                        setup = homeSetup,
                        pipeline = homePipeline,
                        entries = historyEntries,
                        historyDayLabel = { historyDayLabel(it, System.currentTimeMillis()) },
                        onModelStepClick = {
                            if (!ModelAvailability.isModelReady(filesDir)) {
                                startActivity(Intent(this, ModelsActivity::class.java))
                            }
                        },
                        onOverlayStepClick = {
                            if (!Settings.canDrawOverlays(this)) {
                                if (!RestrictedSettingsGuide.showIfNeeded(
                                        this,
                                        RestrictedSettingsGuide.Target.OVERLAY,
                                        this::openOverlayPermissionSettings, null
                                    )
                                ) {
                                    openOverlayPermissionSettings()
                                }
                            }
                        },
                        onAccessibilityStepClick = {
                            if (!FloatingDictationAccessibilityService.isEnabled()) {
                                try {
                                    startActivity(
                                        Intent(this, AccessibilityDisclosureActivity::class.java)
                                    )
                                } catch (t: RuntimeException) {
                                    Log.e(TAG, "Error opening the accessibility disclosure", t)
                                }
                            }
                        },
                        onStatsClick = {
                            startActivity(Intent(this, InsightsActivity::class.java))
                        },
                        onModelsClick = {
                            startActivity(Intent(this, ModelsActivity::class.java))
                        },
                        onPipelineFixClick = { homePipelineFixAction?.invoke() },
                        onNotesClick = {
                            startActivity(Intent(this, NotesActivity::class.java))
                        },
                        onDictateClick = { launchHomeDictation() },
                        bubbleEnabled = homeBubbleEnabled,
                        onBubbleToggle = { checked ->
                            onFloatingModeChange(checked)
                            homeBubbleEnabled = settings.floatingEnabled
                        },
                        onCopyEntry = { copyDictation(it.text) },
                        onDeleteEntry = { deleteHistoryEntry(it) },
                        onClearHistory = { clearHistory() },
                        subtitleSessions = subtitleSessions,
                        onExportSubtitleSession = { exportSubtitleSession(it) }
                    )
                }
            }
        }

        refreshSetupCard()
        refreshHomePipeline()
        refreshHomeModelName()
        // Honest zero state until the first load lands.
        renderHistory(ArrayList())
        refreshHistory()
    }

    /**
     * Dictionary (Compose since the P2 dictionary piece): the screen
     * renders the activity's dictionary state and reports every action
     * back here, so the load, the persistence and the validation run
     * exactly as the old CustomWordsActivity ran them — including the
     * terms migration on load, which may rewrite custom_words before
     * the pairs list shows the result.
     */
    private fun bindDictionary() {
        dictSettings = SettingsManager(this)
        val dictView = contentRoot.findViewById<ComposeView>(R.id.scroll_dictionary)
        dictView.setContent {
            AuraTheme {
                AuraAuroraShell {
                    DictionaryScreen(
                        state = dictionary,
                        onAutoLearnChange = { setAutoLearn(it) },
                        onSaveWord = { existing, typed -> saveWord(existing, typed) },
                        onDeleteWord = { deleteWord(it) },
                        onSaveTerm = { existing, typed -> saveTerm(existing, typed) },
                        onDeleteTerm = { deleteTerm(it) },
                        onAcceptCandidate = { acceptCandidate(it) },
                        onDiscardCandidate = { discardCandidate(it) },
                        onSnippetsClick = {
                            startActivity(Intent(this, SnippetsActivity::class.java))
                        }
                    )
                }
            }
        }
        refreshDictionary()
    }

    private fun refreshDictionary() {
        dictExecutor.execute {
            val autoLearn = dictSettings.isAutoLearnWordsEnabled
            // The terms migration runs first: it may rewrite
            // custom_words, and the pairs list must show the result.
            val loadedTerms = DictionaryTerms(filesDir).migratePlainTerms()
            val loaded = loadCustomWords()
            val parsed = CorrectionLearner.parseCustomWords(loaded)
            val loadedCandidates = CorrectionLearner(filesDir).loadCandidates()
            val loadedOrigins = CorrectionLearner(filesDir).loadLearnedOrigins()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dictionary = DictionaryState(
                    loaded = true,
                    autoLearn = autoLearn,
                    autoLearnStatusRes = autoLearnStatusRes(autoLearn),
                    words = ArrayList(parsed),
                    learnedOrigins = loadedOrigins,
                    candidates = ArrayList(loadedCandidates.keys),
                    terms = ArrayList(loadedTerms)
                )
            }
        }
    }

    /**
     * The honest state of the auto-learn switch: on is not enough — the
     * learner can only watch edits through the accessibility service or
     * the Aura keyboard (plus the app's own Notes), so when neither
     * surface is live the screen says so instead of letting the user
     * believe corrections are being learned.
     */
    private fun autoLearnStatusRes(enabled: Boolean): Int? {
        if (!enabled) return null
        val observing = FloatingDictationAccessibilityService.isEnabled() ||
            isAuraKeyboardSelected()
        return if (observing) {
            R.string.cw_auto_learn_status_active
        } else {
            R.string.cw_auto_learn_status_no_surface
        }
    }

    private fun isAuraKeyboardSelected(): Boolean {
        val current = Settings.Secure.getString(
            contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
        )
        return current != null && current.startsWith(packageName) &&
            current.contains(RustInputMethodService::class.java.simpleName)
    }

    private fun setAutoLearn(enabled: Boolean) {
        dictionary = dictionary.copy(
            autoLearn = enabled,
            autoLearnStatusRes = autoLearnStatusRes(enabled)
        )
        dictExecutor.execute { dictSettings.setAutoLearnWordsEnabled(enabled) }
    }

    /** The word dialog's confirm, with the old dialog's exact checks:
     *  a pair line is normalised to `wrong => right`, a dangling `=>`
     *  and a case-insensitive duplicate are refused with their toasts. */
    private fun saveWord(existing: String?, typedRaw: String) {
        var typed = typedRaw.trim()
        if (typed.isEmpty() || typed.contains("\n")) {
            UiNotify.shortToast(this, R.string.cw_word_empty)
            return
        }
        val pair = CorrectionLearner.parsePair(typed)
        if (pair != null) {
            typed = pair[0] + " => " + pair[1]
        } else if (typed.contains("=>")) {
            UiNotify.shortToast(this, R.string.cw_pair_invalid)
            return
        }
        for (word in dictionary.words) {
            if (word != existing && word.equals(typed, ignoreCase = true)) {
                UiNotify.shortToast(this, R.string.cw_word_duplicate)
                return
            }
        }
        val updated = LinkedHashSet(dictionary.words)
        if (existing != null) updated.remove(existing)
        updated.add(typed)
        persistWords(updated, successToast = R.string.cw_saved)
    }

    private fun deleteWord(word: String) {
        val updated = LinkedHashSet(dictionary.words)
        updated.remove(word)
        // The deleted toast rides the persist success path (B9).
        persistWords(updated, successToast = R.string.cw_word_deleted)
    }

    private fun persistWords(updated: Set<String>, successToast: Int?) {
        val removed = LinkedHashSet(dictionary.words)
        removed.removeAll(updated)
        val content = updated.joinToString("\n")
        dictExecutor.execute {
            val saved = saveCustomWords(content)
            if (saved && removed.isNotEmpty()) {
                val learner = CorrectionLearner(filesDir)
                learner.removeCandidates(removed)
                // A deleted or edited-away entry loses its learned
                // origin with it; its replacement counts as by hand.
                learner.forgetLearnedOrigins(removed)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (saved) {
                    val origins = LinkedHashSet(dictionary.learnedOrigins)
                    origins.removeAll(removed)
                    dictionary = dictionary.copy(
                        words = ArrayList(updated), learnedOrigins = origins
                    )
                    if (successToast != null) {
                        UiNotify.shortToast(this@MainActivity, successToast)
                    }
                } else {
                    UiNotify.shortToast(this@MainActivity, R.string.cw_save_error)
                }
            }
        }
    }

    /** The term dialog's confirm, with the old dialog's exact checks:
     *  a term is only the correct spelling — a `=>` is refused and
     *  pointed at the pairs list above. */
    private fun saveTerm(existing: String?, typedRaw: String) {
        val typed = typedRaw.trim()
        if (typed.isEmpty() || typed.contains("\n")) {
            UiNotify.shortToast(this, R.string.cw_word_empty)
            return
        }
        if (typed.contains("=>")) {
            UiNotify.shortToast(this, R.string.cw_term_invalid)
            return
        }
        for (term in dictionary.terms) {
            if (term != existing && term.equals(typed, ignoreCase = true)) {
                UiNotify.shortToast(this, R.string.cw_word_duplicate)
                return
            }
        }
        val updated = LinkedHashSet(dictionary.terms)
        if (existing != null) updated.remove(existing)
        updated.add(typed)
        persistTerms(updated, successToast = R.string.cw_saved)
    }

    private fun deleteTerm(term: String) {
        val updated = LinkedHashSet(dictionary.terms)
        updated.remove(term)
        // The deleted toast rides the persist success path (B9).
        persistTerms(updated, successToast = R.string.cw_term_deleted)
    }

    private fun persistTerms(updated: Set<String>, successToast: Int?) {
        dictExecutor.execute {
            val saved = DictionaryTerms(filesDir).saveTerms(updated)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (saved) {
                    dictionary = dictionary.copy(terms = ArrayList(updated))
                    if (successToast != null) {
                        UiNotify.shortToast(this@MainActivity, successToast)
                    }
                } else {
                    UiNotify.shortToast(this@MainActivity, R.string.cw_save_error)
                }
            }
        }
    }

    private fun acceptCandidate(candidate: String) {
        dictExecutor.execute {
            val promoted = CorrectionLearner(filesDir).promoteCandidate(candidate)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (promoted) {
                    val words = ArrayList(dictionary.words)
                    if (!words.contains(candidate)) words.add(candidate)
                    val origins = LinkedHashSet(dictionary.learnedOrigins)
                    origins.add(candidate)
                    val candidates = ArrayList(dictionary.candidates)
                    candidates.remove(candidate)
                    dictionary = dictionary.copy(
                        words = words, learnedOrigins = origins, candidates = candidates
                    )
                    UiNotify.shortToast(this@MainActivity, R.string.cw_candidate_accepted)
                } else {
                    UiNotify.shortToast(this@MainActivity, R.string.cw_save_error)
                }
            }
        }
    }

    private fun discardCandidate(candidate: String) {
        dictExecutor.execute {
            val removed = CorrectionLearner(filesDir).removeCandidate(candidate)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (removed) {
                    val candidates = ArrayList(dictionary.candidates)
                    candidates.remove(candidate)
                    dictionary = dictionary.copy(candidates = candidates)
                    UiNotify.shortToast(this@MainActivity, R.string.cw_candidate_discarded)
                } else {
                    UiNotify.shortToast(this@MainActivity, R.string.cw_save_error)
                }
            }
        }
    }

    private fun loadCustomWords(): String =
        MarkerFileHelper.readString(this, MarkerStore.CUSTOM_WORDS, "") ?: ""

    private fun saveCustomWords(content: String): Boolean {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            MarkerFileHelper.delete(this, MarkerStore.CUSTOM_WORDS)
            return MarkerFileHelper.readString(this, MarkerStore.CUSTOM_WORDS, "").isNullOrEmpty()
        }
        MarkerFileHelper.writeString(this, MarkerStore.CUSTOM_WORDS, trimmed)
        return trimmed == MarkerFileHelper.readString(this, MarkerStore.CUSTOM_WORDS, null)
    }

    /**
     * Pipeline status line (Wispr-parity Block 1): the state is whatever
     * [SettingsManager.readPostProcessEnabled] resolves — the line
     * never claims refinement the resolver says cannot run. When it
     * resolves off, the fix button either enables the on-device cleanup
     * directly (a usable local model is present) or opens the
     * post-processing screen where a provider can be set up.
     */
    private fun refreshHomePipeline() {
        val generation = homePipelineGeneration.incrementAndGet()
        val settings = SettingsManager(this)
        settings.readPostProcessEnabled(this::runOnUiThread) { enabled ->
            if (isFinishing || isDestroyed) return@readPostProcessEnabled
            if (generation != homePipelineGeneration.get()) {
                return@readPostProcessEnabled
            }
            renderHomePipeline(settings, generation, enabled)
        }
    }

    /**
     * The Home status line's model name: the active speech model
     * resolved through the download catalogue — the same display
     * name the Models screen shows for it. Off the UI thread (the
     * derivation reads the active-model marker and the models
     * directory); a changed name is stamped onto the current
     * pipeline state, and [renderHomePipeline] carries it into
     * every fresh state it builds. An active file the catalogue
     * does not carry resolves to null: the line stays unnamed
     * rather than showing a name nobody vouches for.
     */
    private fun refreshHomeModelName() {
        MarkerIo.executor().execute {
            val name = ModelAvailability.activeModelDisplayName(filesDir)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (name != homeModelName) {
                    homeModelName = name
                    homePipeline = homePipeline.copy(modelName = name)
                }
            }
        }
    }

    private fun renderHomePipeline(settings: SettingsManager, generation: Int, enabled: Boolean) {
        homePipelineFixAction = null
        if (enabled) {
            homePipeline = HomePipelineState(
                statusRes = R.string.home_pipeline_cleaned, cleaned = true,
                modelName = homeModelName
            )
            return
        }
        homePipeline = HomePipelineState(
            statusRes = R.string.home_pipeline_raw, modelName = homeModelName
        )
        // Which fix exists depends on the device: probe off the UI thread,
        // then arm the button (a stale probe never overwrites a newer one).
        Thread({
            val model = RefinementActivation.probeActivatableModel(settings)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (generation != homePipelineGeneration.get()) return@runOnUiThread
                if (model != null) {
                    homePipelineFixAction = {
                        RefinementActivation.activateWithModel(settings, model)
                        UiNotify.longToast(this, R.string.refine_activated_toast)
                        refreshHomePipeline()
                    }
                    homePipeline =
                        homePipeline.copy(fixLabelRes = R.string.home_pipeline_turn_on)
                } else {
                    homePipelineFixAction = {
                        startActivity(Intent(this, PostProcessSettingsActivity::class.java))
                    }
                    homePipeline =
                        homePipeline.copy(fixLabelRes = R.string.home_pipeline_set_up)
                }
            }
        }, "home-pipeline-probe").start()
    }

    /** Loads the history off the UI thread; the file is small but disk I/O
     *  never belongs on the main thread (StrictMode, AGENTS.md §7). The
     *  load also sweeps orphaned subtitle-session sidecars against the
     *  live entries and reads the surviving sessions (piece 4, S6). */
    private fun refreshHistory() {
        val generation = historyGeneration.incrementAndGet()
        Thread({
            val loaded = loadHistoryAndSessions()
            runOnUiThread {
                if (generation == historyGeneration.get()) {
                    renderHistory(loaded.first, loaded.second)
                }
            }
        }, "dictation-history-load").start()
    }

    /**
     * The history load with its sidecar housekeeping, on a background
     * thread: entries first, then the self-healing sweep (a sidecar
     * whose entry was deleted or evicted is removed), then the
     * surviving sessions read for the home cards.
     */
    private fun loadHistoryAndSessions():
        Pair<List<DictationHistory.Entry>, Map<Long, SubtitleSessionStore.Session>> {
        val entries = DictationHistory.load(filesDir)
        val liveSubtitleTimestamps = ArrayList<Long>()
        for (entry in entries) {
            if (entry.surface == DictationHistory.SURFACE_SUBTITLES) {
                liveSubtitleTimestamps.add(entry.timestampMillis)
            }
        }
        SubtitleSessionStore.sweepOrphans(filesDir, liveSubtitleTimestamps)
        val sessions = HashMap<Long, SubtitleSessionStore.Session>()
        for (entry in entries) {
            if (entry.surface != DictationHistory.SURFACE_SUBTITLES) continue
            val session = SubtitleSessionStore.read(filesDir, entry.timestampMillis)
            if (session != null) sessions[entry.timestampMillis] = session
        }
        return Pair(entries, sessions)
    }

    private fun renderHistory(
        entries: List<DictationHistory.Entry>?,
        sessions: Map<Long, SubtitleSessionStore.Session>? = null
    ) {
        historyEntries = entries ?: ArrayList()
        if (sessions != null) subtitleSessions = sessions
    }

    private fun historyDayLabel(timestampMillis: Long, nowMillis: Long): String {
        if (DictationHistory.isSameDay(timestampMillis, nowMillis)) {
            return getString(R.string.home_history_today)
        }
        val yesterday = nowMillis - 24L * 60 * 60 * 1000
        if (DictationHistory.isSameDay(timestampMillis, yesterday)) {
            return getString(R.string.home_history_yesterday)
        }
        return android.text.format.DateFormat.getDateFormat(this)
            .format(Date(timestampMillis))
    }

    /** Per-entry delete: store mutation and reload run off the UI thread. */
    private fun deleteHistoryEntry(entry: DictationHistory.Entry) {
        val generation = historyGeneration.incrementAndGet()
        Thread({
            DictationHistory.deleteEntry(filesDir, entry)
            val loaded = loadHistoryAndSessions()
            runOnUiThread {
                if (generation == historyGeneration.get()) {
                    renderHistory(loaded.first, loaded.second)
                }
            }
        }, "dictation-history-delete").start()
    }

    /**
     * Shares one stored subtitle session as .srt text (piece 4, S6),
     * the file surface's share shape: the cues come from the session
     * sidecar loaded with the history, so no disk I/O happens here.
     */
    private fun exportSubtitleSession(entry: DictationHistory.Entry) {
        val session = subtitleSessions[entry.timestampMillis] ?: return
        val srt = SrtFormatter.format(session.cues)
        if (srt.isEmpty()) return
        val share = Intent(Intent.ACTION_SEND)
        share.type = "text/plain"
        share.putExtra(Intent.EXTRA_SUBJECT, subtitleSessionFileName(entry))
        share.putExtra(Intent.EXTRA_TEXT, srt)
        startActivity(
            Intent.createChooser(share, getString(R.string.home_history_export_subtitles))
        )
    }

    /** The suggested .srt name of a stored session, from its date. */
    private fun subtitleSessionFileName(entry: DictationHistory.Entry): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT)
            .format(Date(entry.timestampMillis))
        return "aura-subtitles-$stamp.srt"
    }

    private fun copyDictation(text: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("dictation", text))
        }
        snackbar(getString(R.string.a11y_copied_to_clipboard))
    }

    private fun clearHistory() {
        MarkerIo.executor().execute {
            MarkerFileHelper.delete(this, DictationHistory.FILE_NAME)
            runOnUiThread(this::refreshHistory)
        }
    }

    private fun checkAndRequestPermissions() {
        val needed = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (needed.isNotEmpty()) permissionsLauncher.launch(needed.toTypedArray())
    }

    fun onStatusUpdate(status: String?) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            // The engine's status strings are free-form English; like the
            // Models screen, classify them (ModelStatusText) and show one
            // localised line — the raw string goes to the log, never to
            // this card.
            val kind = ModelStatusText.classify(status)
            if (kind == ModelStatusText.Kind.PROBLEM) {
                Log.w(TAG, "Engine reported a model problem: $status")
            }
            when (kind) {
                ModelStatusText.Kind.READY -> setModelStatus(R.string.status_ready)
                ModelStatusText.Kind.LOADING -> setModelStatus(R.string.models_loading)
                else -> setModelStatus(R.string.models_status_problem)
            }

            if (status != null && status.startsWith("Ready")) {
                settings = settings.copy(subsStartEnabled = true)
            }
        }
    }

    private fun maybeDownloadDebugModel() {
        val snapshot = ModelDownloadService.snapshot()
        if (snapshot.isActive) {
            // A download is already running: never stack the chooser on
            // top of it. A single speech-model download is adopted as
            // the first-run one, so its completion still loads the
            // engine when this screen comes back (e.g. after rotation).
            setModelStatus(R.string.debug_model_downloading)
            if (snapshot.kind == ModelDownloadService.Kind.ASR
                && snapshot.packTitle == null
            ) {
                pendingFirstRunKey = snapshot.modelKey
            } else if (snapshot.packTitle != null) {
                // A pack install is adopted the same way, so its
                // completion still loads the engine when this screen
                // comes back.
                pendingFirstRunPackTitle = snapshot.packTitle
            }
            if (snapshot.packTitle != null) {
                // A pack install is running (from here or from the
                // Models screen): wait on it the same way, so its
                // completion still loads the engine.
                pendingFirstRunPackTitle = snapshot.packTitle
            }
            return
        }
        if (pendingFirstRunDownload) {
            // The notification-permission answer is about to start the
            // chosen download; probing again here would only re-show
            // the chooser on top of it.
            return
        }
        if (pendingFirstRunKey != null) {
            // A first-run download has been handed to the service but
            // its first active snapshot has not been published yet:
            // starting the service is asynchronous, so the snapshot
            // above can still read idle in the gap between the
            // permission answer and onResume. The outcome arrives via
            // onFirstRunDownloadState, which clears the key on every
            // terminal state; probing here in the meantime would only
            // re-show the chooser on top of the running download.
            setModelStatus(R.string.debug_model_downloading)
            return
        }
        if (pendingFirstRunPackTitle != null) {
            // Same asynchronous gap as the loose path, for a pack
            // install handed to the service: its outcome arrives via
            // onFirstRunPackState.
            setModelStatus(R.string.debug_model_downloading)
            return
        }
        if (modelChooserShowing) return

        if (modelProbeInFlight) return
        modelProbeInFlight = true

        setModelStatus(R.string.status_checking)

        val generation = modelProbeGeneration.incrementAndGet()

        Thread({
            val ready = ModelAvailability.isModelReady(filesDir)
            runOnUiThread {
                modelProbeInFlight = false

                if (isFinishing || isDestroyed) return@runOnUiThread

                if (generation != modelProbeGeneration.get()) return@runOnUiThread
                if (ready) {
                    initNative(this)
                } else {
                    showModelChooser(null)
                }
            }
        }, "model-probe").start()
    }

    private fun showModelChooser(error: String?) {
        if (modelChooserShowing || isFinishing || isDestroyed) return
        var body = getString(R.string.model_choice_body)
        if (!error.isNullOrEmpty()) body = error + "\n\n" + body
        // The window's three options (Miguel's design, 2026-12-25):
        // Lite is the Canary alone, Standard is the Cohere alone,
        // and below the divider the recommended pack (Cohere with
        // its Qwen companion on phones that fit it). The Nemotron
        // is not here: it is the streaming surface's engine and
        // lives in Settings, downloadable there. Since wave 7 the
        // popup renders in Compose (ui/firstrun); the strings are
        // computed here exactly as the classic binding computed
        // them, so the content cannot drift.
        val labelRes = intArrayOf(
            R.string.model_choice_canary, R.string.model_choice_nano
        )
        val modelKeys = arrayOf(
            ModelLanguageGrades.CANARY_180M, ModelLanguageGrades.COHERE
        )
        val recommended = ModelRecommendation.recommendForDevice(this)
        val languageTag = Locale.getDefault().toLanguageTag()
        val options = ArrayList<FirstRunDialog.ModelOption>()
        for (i in modelKeys.indices) {
            // Both options resolve from the download catalog: URL, file
            // name, exact size and pinned SHA-256 live only there, so
            // the first run can never drift from the verified pins.
            val entry = ModelDownloadCatalog.forKey(modelKeys[i]) ?: continue
            val modelKey = modelKeys[i]
            // The badge line names the surface the model serves (from
            // ModelSurfaceRecommendation), with the device recommendation
            // appended when this phone's pick is this card. It lives on
            // its own line so it is never repeated inside the grade line
            // (pass null as recommendedKey there).
            val surface = ModelSurfaceRecommendation.surfaceForKey(modelKey)
            var badgeText = getString(
                when (surface) {
                    ModelSurfaceRecommendation.Surface.BUBBLE ->
                        R.string.model_choice_for_bubble
                    ModelSurfaceRecommendation.Surface.KEYBOARD ->
                        R.string.model_choice_for_keyboard
                    // No surface claims the Canary: it is the Lite
                    // option, the lightest download for any phone.
                    null -> R.string.model_choice_lite_badge
                }
            )
            if (modelKey == ModelRecommendation.modelKeyFor(recommended)) {
                badgeText += " · " + getString(R.string.model_badge_recommended)
            }
            options.add(
                FirstRunDialog.ModelOption(
                    key = modelKey,
                    label = getString(labelRes[i], formatModelSize(entry.sizeBytes)),
                    badge = badgeText,
                    gradeLine = ModelLanguageGrades.formatGradeLine(
                        resources, languageTag, modelKeys[i], null
                    ),
                )
            )
        }
        firstRunDialog = FirstRunDialog.Chooser(
            body = body,
            models = options,
            pack = firstRunPackOption(),
        )
        modelChooserShowing = true
    }

    /**
     * The chooser's pack subsection (Miguel's layout): below the divider,
     * this phone's recommended pack — speech model plus its cleanup
     * companion — choosable in the same popup. The recommendation comes
     * from [ModelPacks] for the device tier, never from a second
     * logic here; picking it hands the resolved pack to the same
     * first-run download flow as the Models screen (the service skips
     * pieces already installed in verified form and activates the pair
     * on full success), by way of the style step. Returns the card's
     * render data, or null when this phone has no installable
     * recommended pack — the whole subsection then stays out of the
     * popup, as the classic binding hid it.
     */
    private fun firstRunPackOption(): FirstRunDialog.PackOption? {
        val tier = SettingsManager(this).deviceRamTier
        val resolved = ModelPacks.resolve(ModelPacks.recommendedPackForTier(tier), tier)
        val asr = if (resolved != null) ModelDownloadCatalog.forKey(resolved.def.asrKey) else null
        val llm = if (resolved != null) LlmDownloadCatalog.forKey(resolved.llmKey) else null
        if (resolved == null || !resolved.installable() || asr == null) {
            firstRunChooserPack = null
            return null
        }
        firstRunChooserPack = resolved
        var desc = getString(
            if (llm == null) {
                R.string.model_choice_pack_desc_solo
            } else {
                R.string.model_choice_pack_desc
            }
        )
        if (llm != null && resolved.availability == ModelPacks.Availability.AVAILABLE_DEGRADED) {
            desc += " " + getString(R.string.modelpack_degraded_note, llm.displayName)
        }
        return FirstRunDialog.PackOption(
            label = getString(packTitleRes(resolved.def.id)) + " · " +
                formatModelSize(resolved.totalBytes()),
            badge = getString(R.string.model_choice_pack_badge),
            desc = desc,
        )
    }

    /** A speech-model card picked: the classic card's own order —
     *  remember the key, close the popup, and let the notification
     *  permission gate the download's start. */
    private fun onFirstRunModelPicked(key: String) {
        selectedModelKey = key
        firstRunDialog = null
        modelChooserShowing = false
        requestNotificationPermissionThenStartDownload()
    }

    /** The pack card picked: the one pack with an engine choice
     *  asks it first (the chooser stays underneath); every other
     *  pack goes straight to the style step. */
    private fun onFirstRunPackPicked() {
        val resolved = firstRunChooserPack ?: return
        val chooser = firstRunDialog as? FirstRunDialog.Chooser ?: return
        if (resolved.def.extraAsrKey != null) {
            showFirstRunEngineChoice(resolved, chooser)
            return
        }
        selectedFirstRunPack = resolved
        firstRunDialog = null
        modelChooserShowing = false
        showFirstRunStyleStep()
    }

    /** The chooser's Cancel: the status line says so, as the
     *  classic negative button did. */
    private fun onFirstRunChooserCancelled() {
        firstRunDialog = null
        modelChooserShowing = false
        setModelStatus(R.string.debug_model_cancelled)
    }

    /**
     * The first-run form of the Standard pack's engine choice (the
     * same choice the Models screen offers): each speech model alone,
     * with its size and the surface it serves, or both together.
     * Picking one hands that variant to the style step and the
     * download, exactly like picking the pack itself does.
     */
    private fun showFirstRunEngineChoice(
        resolved: ModelPacks.ResolvedPack,
        chooser: FirstRunDialog.Chooser
    ) {
        val tier = SettingsManager(this).deviceRamTier
        val options = ArrayList<ModelPacks.ResolvedPack>()
        val labels = ArrayList<String>()
        for (key in resolved.def.asrKeys()) {
            val variant = ModelPacks.resolveVariant(resolved.def.id, tier, key)
            if (variant == null || !variant.installable()) continue
            if (ModelDownloadCatalog.forKey(key) == null) continue
            options.add(variant)
            val live = key == ModelLanguageGrades.NEMOTRON
            labels.add(
                getString(
                    if (live) {
                        R.string.modelpack_engine_nemotron
                    } else {
                        R.string.modelpack_engine_nano
                    }
                ) + " · " + formatModelSize(variant.totalBytes())
                    + " — " + getString(
                    if (live) {
                        R.string.modelpack_engine_trait_live
                    } else {
                        R.string.modelpack_engine_trait_phrases
                    }
                )
            )
        }
        options.add(resolved)
        labels.add(
            getString(R.string.modelpack_engine_both) + " · "
                + formatModelSize(resolved.totalBytes())
        )
        firstRunEnginePacks = options
        firstRunDialog = FirstRunDialog.EngineChoice(
            labels = labels,
            chooser = chooser,
        )
    }

    /** An engine variant picked: the chooser closes with it (the
     *  classic list dismissed both dialogs) and the style step
     *  follows. */
    private fun onFirstRunEnginePicked(index: Int) {
        selectedFirstRunPack = firstRunEnginePacks[index]
        firstRunDialog = null
        modelChooserShowing = false
        showFirstRunStyleStep()
    }

    /** The engine choice cancelled: back to the chooser it was
     *  stacked over, which never closed. */
    private fun onFirstRunEngineDismissed() {
        val engine = firstRunDialog as? FirstRunDialog.EngineChoice ?: return
        firstRunDialog = engine.chooser
    }

    /**
     * The first-run step that follows the pack choice: the same style
     * chip row as in Settings (Formal / Casual / Very casual /
     * Excited / Custom), with Casual preselected. Continuing applies the checked
     * style and starts the download; skipping leaves the shipped
     * default template as the implicit base. Either way the step costs
     * one tap and never blocks the download the user already chose.
     */
    private fun showFirstRunStyleStep() {
        if (isFinishing || isDestroyed) {
            requestNotificationPermissionThenStartDownload()
            return
        }
        firstRunDialog = FirstRunDialog.Style
    }

    /** The style step's Continue: apply the checked chip's style
     *  (the dialog's chip row carries the same tag map the classic
     *  view ids fed) and start the download behind it. */
    private fun onFirstRunStyleContinue(tag: String?) {
        firstRunDialog = null
        applyFirstRunStyle(StyleChips.firstRunProfile(tag, false))
    }

    /** The style step's Skip: the shipped default template stays
     *  the implicit base, and the download starts all the same. */
    private fun onFirstRunStyleSkip() {
        firstRunDialog = null
        applyFirstRunStyle(StyleChips.firstRunProfile(null, true))
    }

    private fun applyFirstRunStyle(profileId: String?) {
        SettingsManager(this).setActivePromptProfileId(profileId)
        requestNotificationPermissionThenStartDownload()
    }

    private fun packTitleRes(id: ModelPacks.PackId): Int {
        return when (id) {
            ModelPacks.PackId.SUPER_LITE -> R.string.modelpack_superlite_title
            ModelPacks.PackId.STANDARD -> R.string.modelpack_standard_title
        }
    }

    private fun formatModelSize(bytes: Long): String {
        return Math.round(bytes / 1_000_000.0).toString() + " MB"
    }

    private fun requestNotificationPermissionThenStartDownload() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingFirstRunDownload = true
            downloadNotificationPermissionLauncher.launch(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS)
            )
            return
        }
        startFirstRunDownload()
    }

    /**
     * Hands the chosen model to the download service, which fetches it
     * with the same SHA-256 verification, size cap and free-space rule
     * as every other in-app download and makes it the active model on
     * success; the service's own notification carries progress and the
     * Cancel action.
     */
    private fun startFirstRunDownload() {
        if (selectedFirstRunPack != null) {
            startFirstRunPackDownload(selectedFirstRunPack!!)
            selectedFirstRunPack = null
            return
        }
        val entry = ModelDownloadCatalog.forKey(selectedModelKey) ?: return
        if (ModelDownloadService.snapshot().isActive) return
        pendingFirstRunKey = entry.key
        setModelStatus(R.string.debug_model_downloading)
        ModelDownloadService.startDownloadAndActivate(this, entry.key, null)
    }

    /**
     * Hands the chosen pack to the download service: its pieces
     * download in order and, on full success, the service activates
     * the pair and switches local post-processing on (the pack
     * contract). Pieces already on the phone in verified form are
     * skipped by the service itself, so all keys always go in. A
     * single-engine variant carries only its chosen speech key, and
     * that key is the one activation makes active.
     */
    private fun startFirstRunPackDownload(pack: ModelPacks.ResolvedPack) {
        val asr = ModelDownloadCatalog.forKey(pack.primaryAsrKey())
        val extraAsrKey = if (pack.asrKeys.size < 2) null else pack.asrKeys[1]
        val llm = LlmDownloadCatalog.forKey(pack.llmKey)
        if (asr == null || llm == null) return
        if (ModelDownloadService.snapshot().isActive) return
        pendingFirstRunPackTitle = getString(packTitleRes(pack.def.id))
        setModelStatus(R.string.debug_model_downloading)
        ModelDownloadService.startPackDownload(
            this, pendingFirstRunPackTitle,
            pack.primaryAsrKey(), null, extraAsrKey, null, pack.llmKey, null,
            asr.fileName, llm.fileName
        )
    }

    /** States of the first-run download this screen is waiting on. */
    private fun onFirstRunDownloadState(snapshot: ModelDownloadService.Snapshot) {
        if (isDestroyed || pendingFirstRunKey == null
            || snapshot.kind != ModelDownloadService.Kind.ASR
            || pendingFirstRunKey != snapshot.modelKey
        ) {
            return
        }
        when (snapshot.status) {
            ModelDownloadService.Status.DOWNLOADING,
            ModelDownloadService.Status.VERIFYING ->
                setModelStatus(R.string.debug_model_downloading)

            ModelDownloadService.Status.DONE -> {
                pendingFirstRunKey = null
                setModelStatus(R.string.debug_model_downloaded)
                initNative(this)
                // A loose first-run model lands the user on the ASR stage
                // alone; when a cleanup model is already on the device,
                // offer to switch refinement on instead of leaving it
                // dormant (Wispr-parity Block 1). Silent when there is
                // nothing to activate with.
                RefinementActivation.offerIfUseful(
                    this, SettingsManager(this),
                    this::runOnUiThread, this::refreshHomePipeline
                )
            }

            ModelDownloadService.Status.ERROR -> {
                pendingFirstRunKey = null
                onModelDownloadFailed(
                    getString(
                        if (snapshot.failure == ModelDownloadService.Failure.CHECKSUM) {
                            R.string.model_download_checksum_failed
                        } else {
                            R.string.model_download_failed
                        },
                        snapshot.displayName
                    )
                )
            }

            ModelDownloadService.Status.CANCELLED -> {
                pendingFirstRunKey = null
                setModelStatus(R.string.debug_model_cancelled)
            }

            else -> {}
        }
    }

    /**
     * States of the first-run pack download: the queue's snapshots
     * carry the pack title and walk both pieces (speech model first,
     * companion second), so any snapshot with a pack title belongs to
     * the wait; only the terminal states settle it.
     */
    private fun onFirstRunPackState(snapshot: ModelDownloadService.Snapshot) {
        if (isDestroyed || snapshot.packTitle == null) return
        when (snapshot.status) {
            ModelDownloadService.Status.DOWNLOADING,
            ModelDownloadService.Status.VERIFYING ->
                setModelStatus(R.string.debug_model_downloading)

            ModelDownloadService.Status.DONE -> {
                pendingFirstRunPackTitle = null
                setModelStatus(R.string.debug_model_downloaded)
                initNative(this)
            }

            ModelDownloadService.Status.ERROR -> {
                pendingFirstRunPackTitle = null
                onModelDownloadFailed(
                    getString(
                        if (snapshot.failure == ModelDownloadService.Failure.CHECKSUM) {
                            R.string.model_download_checksum_failed
                        } else {
                            R.string.model_download_failed
                        },
                        snapshot.displayName
                    )
                )
            }

            ModelDownloadService.Status.CANCELLED -> {
                pendingFirstRunPackTitle = null
                setModelStatus(R.string.debug_model_cancelled)
            }

            else -> {}
        }
    }

    private fun onModelDownloadFailed(reason: String) {
        val message = getString(R.string.debug_model_error, reason)
        settings = settings.copy(modelStatus = message)
        showModelChooser(message)
    }

    private external fun initNative(activity: MainActivity)
}
