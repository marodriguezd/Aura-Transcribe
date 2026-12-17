package com.marodriguezd.auratranscribe

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.util.SparseArray
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.marodriguezd.auratranscribe.ui.components.AuraBottomBar
import com.marodriguezd.auratranscribe.ui.components.AuraDestination
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * The app shell (1.3.0 piece 1.3): a Compose [Scaffold] whose bottom bar
 * is the Compose [AuraBottomBar] and whose content hosts the existing
 * `activity_main` view tree — toolbar plus the four destination
 * ScrollViews — inflated once in [onCreate] and bound exactly as the
 * view-based activity bound it. The destinations' contents stay views
 * until the P2 screen rewrites; only the shell and the bar are Compose.
 *
 * The base class stays [AppCompatActivity] (a ComponentActivity, so
 * [setContent] applies unchanged): the hosted views are inflated through
 * the AppCompat inflater and the Settings theme choice is applied by the
 * AppCompat DayNight delegate, both of which a bare ComponentActivity
 * would silently drop on API 26–32.
 */
class MainActivity : AppCompatActivity() {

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

    /** Catalog key chosen in the first-run chooser, or null. */
    private var selectedModelKey: String? = null

    /** First-run download this screen is waiting on, or null. */
    private var pendingFirstRunKey: String? = null

    /** Pack chosen in the first-run chooser, awaiting its start, or null. */
    private var selectedFirstRunPack: ModelPacks.ResolvedPack? = null

    /** Title of the first-run pack download this screen waits on, or null. */
    private var pendingFirstRunPackTitle: String? = null
    private var modelChooserShowing = false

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
                    val switchFloating =
                        contentRoot.findViewById<MaterialSwitch>(R.id.switch_floating_mode)
                    if (switchFloating != null) {
                        switchFloating.isChecked = true
                    } else {
                        startFloatingService()
                    }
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
            }
        }

    /** First-run download states: completion loads the engine, as before. */
    private val firstRunDownloadListener = ModelDownloadService.Listener { snapshot ->
        onFirstRunDownloadState(snapshot)
        onFirstRunPackState(snapshot)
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
                        BackupArchive.apply(filesDir, BackupArchive.parse(json))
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

    private lateinit var statusText: TextView
    private lateinit var voiceStatusText: TextView
    private lateinit var voiceStatusIcon: ImageView
    private lateinit var voiceGrantButton: Button
    private lateinit var voiceTryButton: Button
    private lateinit var startSubsButton: Button

    /** Dictionary card: pending CorrectionLearner candidates count. */
    private var dictCandidatesText: TextView? = null

    // Wispr-style home (feat/wispr-home): stats card + Today list.
    private var homeStatsWordsText: TextView? = null
    private var homeStatsDetailText: TextView? = null

    // Pipeline status line (Wispr-parity Block 1): refined or as-is.
    private var homePipelineStatusText: TextView? = null
    private var homePipelineFixButton: Button? = null
    private val homePipelineGeneration = AtomicInteger()
    private var homeHistoryList: LinearLayout? = null
    private var homeHistoryEmptyText: TextView? = null
    private var homeHistorySearch: EditText? = null

    /** Full, unfiltered history as last loaded; the list renders a
     *  search-filtered, day-grouped view of it (feat/history-complete). */
    private var historyEntries: List<DictationHistory.Entry> = ArrayList()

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
    // resolved one marked with a primary stroke and a check. Tapping a
    // card writes the viewed context's rule at once (MainActivity has no
    // Save button; this is the direct write the old "Change style"
    // dropdown performed — the dropdown is gone). Before this branch the
    // cards instead set the global profile; the global profile is now
    // only the fallback a context without a rule resolves to, and it is
    // still picked in the post-processing screen's prompt editor.
    private var styleSettings: SettingsManager? = null
    private var styleContexts: StyleContexts? = null
    private val styleRules = HashMap<String, String>()
    private val promptProfileIds = ArrayList<String>()
    private var activePromptProfileId: String? = null
    private var selectedStyleContext = StyleContexts.PERSONAL
    private var activeStyleContext: String? = null
    private var styleContextAuto = false
    private var styleLoaded = false
    private var toggleStyleContext: MaterialButtonToggleGroup? = null
    private var txtStyleApplies: TextView? = null
    private var txtStyleActive: TextView? = null
    private var btnStyleUse: Button? = null
    private var btnStyleAuto: Button? = null
    private var layoutPresetCards: LinearLayout? = null

    /** Direct-use lookup on the hosted root (the layout guarantees the
     *  view, exactly as the old Activity.findViewById call sites did). */
    @Suppress("UNCHECKED_CAST")
    private fun <T : View> find(id: Int): T = contentRoot.findViewById(id) as T

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        contentRoot = layoutInflater.inflate(R.layout.activity_main, null) as LinearLayout
        contentRoot.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        )

        bindHeaderActions()
        setupBottomNav(savedInstanceState)
        setupStyleSection()
        bindHomeHistory()
        bindHomePipeline()
        bindSetupCard()
        bindMarkerSwitches()
        setupSubtitleLines()
        setupLanguageSpinner()
        setupThemeGroup()

        updateVoiceInputStatus()
        bindFloatingModeControls()
        bindMicModeControls()
        setupMicDiagnostics()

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
                Scaffold(
                    bottomBar = {
                        AuraBottomBar(
                            selected = barDestination,
                            onSelect = { showDestination(it.toMainDestination()) }
                        )
                    },
                    contentWindowInsets =
                        WindowInsets.systemBars.union(WindowInsets.displayCutout)
                ) { padding ->
                    AndroidView(
                        factory = { contentRoot },
                        modifier = Modifier.padding(padding).fillMaxSize()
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

    private fun setupStyleSection() {
        styleSettings = SettingsManager(this)
        styleContexts = StyleContexts(filesDir)
        toggleStyleContext =
            contentRoot.findViewById(R.id.toggle_style_context)
        txtStyleApplies = contentRoot.findViewById(R.id.txt_style_applies)
        txtStyleActive = contentRoot.findViewById(R.id.txt_style_active)
        btnStyleUse = contentRoot.findViewById(R.id.btn_style_use)
        btnStyleAuto = contentRoot.findViewById(R.id.btn_style_auto)
        layoutPresetCards = contentRoot.findViewById(R.id.layout_preset_cards)
        val toggle = toggleStyleContext ?: return
        toggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val context = contextForButtonId(checkedId)
            if (context == null || context == selectedStyleContext) {
                return@addOnButtonCheckedListener
            }
            selectedStyleContext = context
            refreshStyleCard()
            rebuildStyleCards()
        }
        btnStyleUse?.setOnClickListener { toggleActiveStyleContext() }
        btnStyleAuto?.setOnClickListener { toggleStyleAuto() }
    }

    /** Marker-file I/O for the Style destination, off the main thread. */
    private fun runStyleIo(io: Runnable) {
        Thread(io, "style-io").start()
    }

    /** Loads prompt profiles, per-context rules and the active context. */
    private fun loadStyleSection() {
        val settings = styleSettings ?: return
        val contexts = styleContexts ?: return
        runStyleIo {
            val ids = settings.promptProfileIds
            val rules = contexts.loadAll()
            val activeContext = contexts.activeContext
            val autoContext = contexts.isAutoActive
            val activeProfile = settings.activePromptProfileId
            runOnUiThread {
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
                    toggleStyleContext?.check(buttonIdForContext(activeContext))
                }
                refreshStyleCard()
                rebuildStyleCards()
                styleLoaded = true
            }
        }
    }

    private fun contextForButtonId(checkedId: Int): String? {
        if (checkedId == R.id.btn_style_work) return StyleContexts.WORK
        if (checkedId == R.id.btn_style_email) return StyleContexts.EMAIL
        if (checkedId == R.id.btn_style_other) return StyleContexts.OTHER
        if (checkedId == R.id.btn_style_personal) return StyleContexts.PERSONAL
        return null
    }

    private fun buttonIdForContext(context: String): Int {
        if (StyleContexts.WORK == context) return R.id.btn_style_work
        if (StyleContexts.EMAIL == context) return R.id.btn_style_email
        if (StyleContexts.OTHER == context) return R.id.btn_style_other
        return R.id.btn_style_personal
    }

    /**
     * Turns the selected tab's context on as the active dictation context,
     * or off again when it is already active. Browsing tabs never changes
     * the active context on its own; only this explicit action does.
     */
    private fun toggleActiveStyleContext() {
        val context = selectedStyleContext
        val turningOff = context == activeStyleContext
        btnStyleUse?.isEnabled = false
        val contexts = styleContexts ?: return
        runStyleIo {
            val saved = if (turningOff) {
                contexts.setActiveContext(null)
            } else {
                contexts.setActiveContext(context)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnStyleUse?.isEnabled = true
                if (saved) {
                    activeStyleContext = if (turningOff) null else context
                    // Pinning (or clearing) a context replaces Automatic:
                    // both live in the same marker.
                    if (!turningOff) styleContextAuto = false
                    refreshStyleCard()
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
                    refreshStyleCard()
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
        btnStyleAuto?.isEnabled = false
        val contexts = styleContexts ?: return
        runStyleIo {
            val saved = if (turningOff) {
                contexts.setActiveContext(null)
            } else {
                contexts.setActiveAuto()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnStyleAuto?.isEnabled = true
                if (saved) {
                    styleContextAuto = !turningOff
                    if (!turningOff) activeStyleContext = null
                    refreshStyleCard()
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
                    refreshStyleCard()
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
        return R.string.pp_style_example_default
    }

    private fun promptLabel(id: String): String? = styleSettings?.getPromptProfileLabel(id)

    /**
     * The slim context card: what the viewed context is for, which context
     * (if any) is active for dictation, and the Use/Stop button label.
     * The style itself is shown — and picked — in the card list
     * ([rebuildStyleCards]), so this card no longer repeats the
     * resolved profile's name, description or example.
     */
    private fun refreshStyleCard() {
        val applies = txtStyleApplies ?: return
        if (promptProfileIds.isEmpty()) return
        applies.setText(styleAppliesRes(selectedStyleContext))
        btnStyleAuto?.setText(
            if (styleContextAuto) R.string.pp_style_stop_auto else R.string.pp_style_use_auto
        )
        if (styleContextAuto) {
            txtStyleActive?.setText(R.string.pp_style_active_auto)
            btnStyleUse?.setText(R.string.pp_style_use_context)
        } else if (activeStyleContext == null) {
            txtStyleActive?.setText(R.string.pp_style_active_none)
            btnStyleUse?.setText(R.string.pp_style_use_context)
        } else {
            txtStyleActive?.setText(
                getString(R.string.pp_style_active_for, styleContextLabel(activeStyleContext!!))
            )
            btnStyleUse?.setText(
                if (activeStyleContext == selectedStyleContext) {
                    R.string.pp_style_stop_using_context
                } else {
                    R.string.pp_style_use_context
                }
            )
        }
    }

    /**
     * The single style choice surface: one card per prompt profile
     * (built-ins first, then the user's own prompts), each with its name,
     * short description and the same example sentence formatted in that
     * style — the Wispr Flow Personal Style screen, adapted. The cards
     * belong to the context being viewed: the card for the profile that
     * context resolves to (its own rule, else the global profile) is
     * marked with a primary stroke and a check, and tapping a card
     * writes that context's rule at once — the direct write the removed
     * "Change style" dropdown used to perform.
     */
    private fun rebuildStyleCards() {
        val cards = layoutPresetCards ?: return
        cards.removeAllViews()
        if (promptProfileIds.isEmpty()) return
        val resolvedId = StyleContexts.resolveProfileId(
            styleRules, selectedStyleContext,
            activePromptProfileId, HashSet(promptProfileIds)
        )
        val inflater = LayoutInflater.from(this)
        val density = resources.displayMetrics.density
        for (id in promptProfileIds) {
            val profileId = id
            val cardView = inflater.inflate(R.layout.item_preset_card, cards, false)
            val card = cardView as MaterialCardView
            val selected = profileId == resolvedId
            card.strokeWidth = (density * (if (selected) 2 else 1) + 0.5f).toInt()
            card.setStrokeColor(
                ColorStateList.valueOf(
                    MaterialColors.getColor(
                        card,
                        if (selected) {
                            androidx.appcompat.R.attr.colorPrimary
                        } else {
                            com.google.android.material.R.attr.colorOutlineVariant
                        }
                    )
                )
            )
            card.contentDescription = promptLabel(profileId)
            cardView.findViewById<TextView>(R.id.txt_preset_title)
                .setText(promptLabel(profileId))
            cardView.findViewById<TextView>(R.id.txt_preset_desc)
                .setText(styleDescRes(profileId))
            cardView.findViewById<TextView>(R.id.txt_preset_example)
                .setText(styleExampleRes(profileId))
            val check = cardView.findViewById<ImageView>(R.id.img_preset_selected)
            ImageViewCompat.setImageTintList(
                check, ColorStateList.valueOf(
                    MaterialColors.getColor(check, androidx.appcompat.R.attr.colorPrimary)
                )
            )
            check.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            cardView.setOnClickListener { applyStyleCardToContext(profileId) }
            cards.addView(cardView)
        }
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
                    rebuildStyleCards()
                    UiNotify.shortToast(
                        this,
                        getString(R.string.pp_style_saved_for, styleContextLabel(context))
                    )
                } else {
                    UiNotify.shortToast(this, R.string.pp_prompt_save_failed)
                    rebuildStyleCards()
                }
            }
        }
    }

    private fun bindHeaderActions() {
        statusText = find(R.id.text_status)
        voiceStatusText = find(R.id.text_voice_status)
        voiceStatusIcon = find(R.id.img_voice_status)
        voiceGrantButton = find(R.id.btn_voice_grant)
        voiceTryButton = find(R.id.btn_voice_try)
        startSubsButton = find(R.id.btn_subs_start)
        val imeSettingsButton = find<Button>(R.id.btn_ime_settings)
        val voiceHelpButton = find<Button>(R.id.btn_voice_help)

        voiceGrantButton.setOnClickListener { checkAndRequestPermissions() }
        voiceTryButton.setOnClickListener { launchVoiceTest() }
        voiceHelpButton.setOnClickListener { showHelpDialog() }
        imeSettingsButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        startSubsButton.setOnClickListener {
            startActivity(Intent(this, LiveSubtitleActivity::class.java))
        }

        dictCandidatesText = contentRoot.findViewById(R.id.text_dict_candidates)
        openOnClick(R.id.btn_models, ModelsActivity::class.java)
        openOnClick(R.id.btn_post_process, PostProcessSettingsActivity::class.java)
        openOnClick(R.id.btn_custom_words, CustomWordsActivity::class.java)
        openOnClick(R.id.btn_home_notes, NotesActivity::class.java)
        openOnClick(R.id.btn_snippets, SnippetsActivity::class.java)
        bindBackupActions()
    }

    /**
     * The Dictionary card advertises pending learned candidates, so a
     * word the learner is holding never stays invisible until the user
     * happens to open the dictionary screen (piece 3.6; the candidates
     * themselves are reviewed in CustomWordsActivity). The candidates
     * file is read off the UI thread.
     */
    private fun refreshDictCandidates() {
        if (dictCandidatesText == null) return
        Thread({
            val count = CorrectionLearner(filesDir).loadCandidates().size
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val current = dictCandidatesText ?: return@runOnUiThread
                if (count > 0) {
                    current.text = getString(R.string.dict_candidates_pending, count)
                    current.visibility = View.VISIBLE
                } else {
                    current.visibility = View.GONE
                }
            }
        }, "dict-candidates").start()
    }

    private fun bindBackupActions() {
        val exportButton = contentRoot.findViewById<View>(R.id.btn_backup_export)
        if (exportButton != null) {
            exportButton.setOnClickListener {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                intent.type = "application/json"
                intent.putExtra(Intent.EXTRA_TITLE, "aura-backup.json")
                backupExportLauncher.launch(intent)
            }
        }
        val importButton = contentRoot.findViewById<View>(R.id.btn_backup_import)
        if (importButton != null) {
            importButton.setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                intent.type = "application/json"
                backupImportLauncher.launch(intent)
            }
        }
    }

    private fun openOnClick(viewId: Int, target: Class<*>) {
        find<View>(viewId).setOnClickListener {
            startActivity(Intent(this, target))
        }
    }

    private fun bindMarkerSwitches() {
        bindMarkerSwitch(R.id.switch_auto_record, MarkerStore.AUTO_RECORD, false)
        bindMarkerSwitch(R.id.switch_select_transcription, MarkerStore.SELECT_TRANSCRIPTION, false)
        bindMarkerSwitch(R.id.switch_pause_audio, MarkerStore.PAUSE_AUDIO, false)
        bindMarkerSwitch(R.id.switch_record_background, MarkerStore.STOP_ON_HIDE, true)
        bindMarkerSwitch(R.id.switch_auto_stop, MarkerStore.AUTO_STOP, false)
        bindCleanupSwitch()
    }

    /**
     * The dictation-cleanup switch is a flag marker (absent = on), not an
     * existence marker, so it binds through [SettingsManager] like
     * the floating field-scope switch instead of [bindMarkerSwitch].
     * The Rust engine reads the same marker on every final dictation.
     */
    private fun bindCleanupSwitch() {
        val cleanupSwitch =
            contentRoot.findViewById<MaterialSwitch>(R.id.switch_dictation_cleanup) ?: return
        cleanupSwitch.isChecked = SettingsManager(this).isDictationCleanupEnabled
        cleanupSwitch.setOnCheckedChangeListener { _, isChecked ->
            SettingsManager(this).setDictationCleanupEnabled(isChecked)
        }
    }

    private fun setupSubtitleLines() {
        val subsLinesGroup = find<RadioGroup>(R.id.rg_subtitle_lines)
        val subsLines = SubtitlePrefs.getMaxLines(this)
        if (subsLines == 4) {
            subsLinesGroup.check(R.id.rb_subs_4)
        } else if (subsLines == 0) {
            subsLinesGroup.check(R.id.rb_subs_all)
        } else {
            subsLinesGroup.check(R.id.rb_subs_2)
        }
        subsLinesGroup.setOnCheckedChangeListener { _, checkedId ->
            val lines = if (checkedId == R.id.rb_subs_4) 4
            else if (checkedId == R.id.rb_subs_all) 0 else 2
            SubtitlePrefs.setMaxLines(this, lines)
        }
    }

    private fun setupLanguageSpinner() {
        val languageSpinner = contentRoot.findViewById<Spinner>(R.id.spinner_language)
        if (languageSpinner != null) {
            val languageTags = ArrayList<String>()
            languageTags.add(LocalePrefs.AUTO)
            languageTags.addAll(LocalePrefs.SUPPORTED)
            val languageLabels = ArrayList<String>()
            for (tag in languageTags) {
                if (LocalePrefs.AUTO == tag) {
                    languageLabels.add(getString(R.string.language_auto))
                } else {
                    languageLabels.add(LocalePrefs.nativeName(tag))
                }
            }
            val languageAdapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_item,
                languageLabels
            )
            languageAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
            )
            languageSpinner.adapter = languageAdapter
            val currentTag = LocalePrefs.getTag(this)
            val selected = languageTags.indexOf(currentTag)
            var languageInit = true
            languageSpinner.setSelection(Math.max(selected, 0), false)
            languageSpinner.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long
                    ) {
                        if (languageInit) {
                            languageInit = false
                            return
                        }
                        val tag = languageTags[position]
                        if (tag != LocalePrefs.getTag(this@MainActivity)) {
                            LocalePrefs.setTag(this@MainActivity, tag)
                        }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
        }
    }

    private fun setupThemeGroup() {
        val themeGroup = find<RadioGroup>(R.id.rg_theme)
        when (ThemePrefs.getMode(this)) {
            AppCompatDelegate.MODE_NIGHT_NO -> themeGroup.check(R.id.rb_theme_light)
            AppCompatDelegate.MODE_NIGHT_YES -> themeGroup.check(R.id.rb_theme_dark)
            else -> themeGroup.check(R.id.rb_theme_system)
        }
        themeGroup.setOnCheckedChangeListener { _, checkedId ->
            val newMode = when (checkedId) {
                R.id.rb_theme_light -> AppCompatDelegate.MODE_NIGHT_NO
                R.id.rb_theme_dark -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            if (newMode != ThemePrefs.getMode(this)) {
                ThemePrefs.setMode(this, newMode)
                if (isServiceRunning(FloatingOverlayService::class.java)) {
                    try {
                        startService(Intent(this, FloatingOverlayService::class.java))
                    } catch (ignored: Throwable) {
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()

        updateVoiceInputStatus()
        refreshFloatingModeControls()
        refreshSetupCard()
        refreshMicModeControls()
        refreshHistory()
        refreshHomePipeline()
        refreshDictCandidates()

        maybeDownloadDebugModel()
        // A custom prompt created or deleted in the post-processing screen
        // must show up in the Style preset cards on return.
        if (styleLoaded) {
            loadStyleSection()
        }
    }

    // Floating-mode and mic-mode controls (feat/app-layer-dedup): the
    // views are looked up and their listeners created once in the bind
    // step (from onCreate); onResume only re-derives the displayed
    // state through the refresh step. Before this split, onResume ran
    // the full setup — findViewById plus fresh listeners — on every
    // return to the screen.
    private var switchFloatingMode: MaterialSwitch? = null
    private var switchFieldScope: MaterialSwitch? = null
    private var rgMicMode: RadioGroup? = null
    private var floatingModeListener: CompoundButton.OnCheckedChangeListener? = null
    private var fieldScopeListener: CompoundButton.OnCheckedChangeListener? = null
    private var micModeListener: RadioGroup.OnCheckedChangeListener? = null

    private fun bindFloatingModeControls() {
        switchFloatingMode = contentRoot.findViewById(R.id.switch_floating_mode)
        val btnOverlayPerm =
            contentRoot.findViewById<Button>(R.id.btn_floating_overlay_permission)
        val btnAccessibilityPerm =
            contentRoot.findViewById<Button>(R.id.btn_floating_accessibility_permission)

        val floatingSwitch = switchFloatingMode ?: return

        bindPermissionButtons(btnOverlayPerm, btnAccessibilityPerm)

        floatingModeListener = CompoundButton.OnCheckedChangeListener { _, isChecked ->
            if (!isChecked) {
                stopService(Intent(this, FloatingOverlayService::class.java))
            } else if (!Settings.canDrawOverlays(this)) {
                floatingSwitch.isChecked = false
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
                floatingSwitch.isChecked = false
                floatingMicPermissionLauncher.launch(
                    arrayOf(Manifest.permission.RECORD_AUDIO)
                )
            } else {
                startFloatingService()
            }
        }

        switchFieldScope = contentRoot.findViewById(R.id.switch_floating_field_scope)
        if (switchFieldScope != null) {
            fieldScopeListener = CompoundButton.OnCheckedChangeListener { _, isChecked ->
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
        }

        refreshFloatingModeControls()
    }

    // Set-up checklist on Home (piece 4.5): the model, the overlay
    // permission and — as an optional extra — Accessibility, each row
    // leading to the flow that completes it. The card hides itself
    // once the two essentials are in place; the Accessibility row is
    // an extra offered while the card is up, not a requirement (its
    // permanent home is the floating card in Settings).
    private var setupCard: View? = null
    private var setupModelBadge: TextView? = null
    private var setupOverlayBadge: TextView? = null
    private var setupAccessibilityBadge: TextView? = null

    private fun bindSetupCard() {
        setupCard = contentRoot.findViewById(R.id.card_home_setup)
        setupModelBadge = contentRoot.findViewById(R.id.badge_setup_model)
        setupOverlayBadge = contentRoot.findViewById(R.id.badge_setup_overlay)
        setupAccessibilityBadge = contentRoot.findViewById(R.id.badge_setup_accessibility)
        if (setupCard == null) return

        val modelRow = contentRoot.findViewById<View>(R.id.row_setup_model)
        if (modelRow != null) {
            modelRow.setOnClickListener {
                if (!ModelAvailability.isModelReady(filesDir)) {
                    startActivity(Intent(this, ModelsActivity::class.java))
                }
            }
        }
        val overlayRow = contentRoot.findViewById<View>(R.id.row_setup_overlay)
        if (overlayRow != null) {
            overlayRow.setOnClickListener {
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
            }
        }
        val accessibilityRow = contentRoot.findViewById<View>(R.id.row_setup_accessibility)
        if (accessibilityRow != null) {
            accessibilityRow.setOnClickListener {
                if (!FloatingDictationAccessibilityService.isEnabled()) {
                    try {
                        startActivity(Intent(this, AccessibilityDisclosureActivity::class.java))
                    } catch (t: RuntimeException) {
                        Log.e(TAG, "Error opening the accessibility disclosure", t)
                    }
                }
            }
        }
        refreshSetupCard()
    }

    private fun refreshSetupCard() {
        val card = setupCard ?: return
        val modelReady = ModelAvailability.isModelReady(filesDir)
        val overlayGranted = Settings.canDrawOverlays(this)
        val accessibilityOn = FloatingDictationAccessibilityService.isEnabled()
        markSetupRow(setupModelBadge, modelReady, "1")
        markSetupRow(setupOverlayBadge, overlayGranted, "2")
        markSetupRow(setupAccessibilityBadge, accessibilityOn, "3")
        card.visibility = if (modelReady && overlayGranted) View.GONE else View.VISIBLE
    }

    private fun markSetupRow(badge: TextView?, done: Boolean, number: String) {
        badge?.text = if (done) "✓" else number
    }

    private fun refreshFloatingModeControls() {
        val floatingSwitch = switchFloatingMode ?: return
        val listener = floatingModeListener ?: return

        floatingSwitch.setOnCheckedChangeListener(null)
        val canOverlay = Settings.canDrawOverlays(this)
        floatingSwitch.isChecked =
            canOverlay && isServiceRunning(FloatingOverlayService::class.java)
        floatingSwitch.setOnCheckedChangeListener(listener)

        val fieldScope = switchFieldScope
        val scopeListener = fieldScopeListener
        if (fieldScope != null && scopeListener != null) {
            fieldScope.setOnCheckedChangeListener(null)
            fieldScope.isChecked = SettingsManager(this).isFloatingFieldScopeEnabled
            fieldScope.setOnCheckedChangeListener(scopeListener)
        }
    }

    private fun bindPermissionButtons(btnOverlayPerm: Button?, btnAccessibilityPerm: Button?) {
        if (btnOverlayPerm != null) {
            btnOverlayPerm.setOnClickListener {
                if (!RestrictedSettingsGuide.showIfNeeded(
                        this,
                        RestrictedSettingsGuide.Target.OVERLAY,
                        this::openOverlayPermissionSettings, null
                    )
                ) {
                    openOverlayPermissionSettings()
                }
            }
        }
        if (btnAccessibilityPerm != null) {
            btnAccessibilityPerm.setOnClickListener {
                try {
                    startActivity(Intent(this, AccessibilityDisclosureActivity::class.java))
                } catch (t: RuntimeException) {
                    Log.e(TAG, "Error opening the accessibility disclosure", t)
                }
            }
        }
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

    private fun bindMicModeControls() {
        rgMicMode = contentRoot.findViewById(R.id.rg_mic_mode)
        val group = rgMicMode ?: return

        micModeListener = RadioGroup.OnCheckedChangeListener { _, checkedId ->
            val newMode: String
            if (checkedId == R.id.rb_mic_bluetooth) {
                newMode = AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionsLauncher.launch(
                        arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
                    )
                }
            } else if (checkedId == R.id.rb_mic_builtin) {
                newMode = AudioDeviceManager.MIC_MODE_BUILTIN_ONLY
            } else {
                newMode = AudioDeviceManager.MIC_MODE_AUTO
            }
            SettingsManager(this).setMicMode(newMode)
            updateConnectedMicsList()
        }
        group.setOnCheckedChangeListener(micModeListener)

        refreshMicModeControls()
    }

    private fun refreshMicModeControls() {
        val group = rgMicMode ?: return
        val listener = micModeListener ?: return

        AudioDeviceManager.withMicMode(this) { currentMode ->
            if (isFinishing || isDestroyed) return@withMicMode
            group.setOnCheckedChangeListener(null)
            if (AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY == currentMode) {
                group.check(R.id.rb_mic_bluetooth)
            } else if (AudioDeviceManager.MIC_MODE_AUTO == currentMode) {
                group.check(R.id.rb_mic_auto)
            } else {
                group.check(R.id.rb_mic_builtin)
            }
            group.setOnCheckedChangeListener(listener)
        }

        updateConnectedMicsList()
    }

    private fun updateConnectedMicsList() {
        val txtConnected = contentRoot.findViewById<TextView>(R.id.text_connected_mics)
            ?: return

        val connected = AudioDeviceManager.getConnectedInputDevices(this)
        if (connected.isNotEmpty()) {
            val sb = StringBuilder(getString(R.string.desc_audio_input))
            sb.append("\n\n").append(getString(R.string.mic_connected_label)).append(" ")
            sb.append(TextUtils.join(", ", connected))
            txtConnected.text = sb.toString()
        } else {
            txtConnected.setText(R.string.desc_audio_input)
        }
    }

    private val micTestBridge = AudioRecordBridge()
    private var isMicTesting = false

    private fun setupMicDiagnostics() {
        val btnTest = contentRoot.findViewById<MaterialButton>(R.id.btn_mic_test)
        val txtDevice = contentRoot.findViewById<TextView>(R.id.text_active_mic_device)
        if (btnTest == null) return

        if (txtDevice != null) {
            val activeName = AudioDeviceManager.getActiveInputDeviceName(this)
            txtDevice.text = getString(R.string.mic_test_active_device, activeName)
        }

        btnTest.setOnClickListener {
            if (isMicTesting) {
                stopMicTest()
            } else {
                startMicTest()
            }
        }
    }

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

        val btnTest = contentRoot.findViewById<MaterialButton>(R.id.btn_mic_test)
        val levelView = contentRoot.findViewById<MicLevelView>(R.id.mic_test_level_view)
        val micIcon = contentRoot.findViewById<ImageView>(R.id.mic_test_icon)
        val txtDevice = contentRoot.findViewById<TextView>(R.id.text_active_mic_device)

        val started = micTestBridge.start(this, micMode, object : AudioRecordBridge.Callback {
            override fun onAudioChunk(directBuffer: ByteBuffer, bytesRead: Int) {}

            override fun onAudioLevel(level: Float) {
                runOnUiThread {
                    if (levelView != null && isMicTesting) levelView.setLevel(level)
                }
            }

            override fun onError(message: String) {
                runOnUiThread { stopMicTest() }
            }
        })

        if (started) {
            isMicTesting = true
            if (btnTest != null) btnTest.setText(R.string.mic_test_btn_stop)
            if (txtDevice != null) {
                val activeName = AudioDeviceManager.getActiveInputDeviceName(this)
                txtDevice.text = getString(R.string.mic_test_active_device, activeName)
            }
            if (micIcon != null) {
                val isBt = AudioDeviceManager.shouldShowHeadsetIcon(this)
                micIcon.setImageResource(if (isBt) R.drawable.ic_headset else R.drawable.ic_mic)
            }
        } else {
            AudioDeviceManager.releaseMicrophone(this)
        }
    }

    private fun stopMicTest() {
        if (!isMicTesting) return
        isMicTesting = false
        micTestBridge.stop()
        AudioDeviceManager.releaseMicrophone(this)

        val btnTest = contentRoot.findViewById<MaterialButton>(R.id.btn_mic_test)
        val levelView = contentRoot.findViewById<MicLevelView>(R.id.mic_test_level_view)
        val micIcon = contentRoot.findViewById<ImageView>(R.id.mic_test_icon)

        if (btnTest != null) btnTest.setText(R.string.mic_test_btn_start)
        if (levelView != null) levelView.setLevel(0f)
        if (micIcon != null) micIcon.setImageResource(R.drawable.ic_mic)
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
        super.onDestroy()
    }

    private fun updateVoiceInputStatus() {
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        if (!micGranted) {
            setVoiceStatus(false, getString(R.string.voice_status_need_mic))
            voiceGrantButton.visibility = View.VISIBLE
            voiceTryButton.isEnabled = false
            return
        }

        voiceGrantButton.visibility = View.GONE
        voiceTryButton.isEnabled = true

        if (isOurAppDefaultRecognizer()) {
            setVoiceStatus(true, getString(R.string.voice_status_ready))
        } else {
            setVoiceStatus(false, getString(R.string.voice_status_almost))
        }
    }

    private fun isOurAppDefaultRecognizer(): Boolean {
        val recog = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        val resolved = packageManager.resolveActivity(recog, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved != null && resolved.activityInfo != null &&
            packageName == resolved.activityInfo.packageName
    }

    private fun setVoiceStatus(ready: Boolean, message: String) {
        voiceStatusText.text = message
        voiceStatusIcon.setImageResource(
            if (ready) R.drawable.ic_check_circle else R.drawable.ic_error
        )
        val tint = if (ready) {
            ContextCompat.getColor(this, R.color.status_ok)
        } else {
            themeColor(androidx.appcompat.R.attr.colorError)
        }
        ImageViewCompat.setImageTintList(voiceStatusIcon, ColorStateList.valueOf(tint))

        voiceStatusIcon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun themeColor(attrRes: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attrRes, tv, true)
        return if (tv.resourceId != 0) ContextCompat.getColor(this, tv.resourceId) else tv.data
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
     * Wispr-style home (feat/wispr-home): the stats card, the "Start
     * dictating!" card and the Today list live above the settings cards.
     * The start button only flips the floating-bubble switch, so the existing
     * overlay/mic permission flow runs unchanged.
     */
    private fun bindHomeHistory() {
        homeStatsWordsText = contentRoot.findViewById(R.id.text_home_stats_words)
        homeStatsDetailText = contentRoot.findViewById(R.id.text_home_stats_detail)
        homeHistoryList = contentRoot.findViewById(R.id.layout_home_history)
        homeHistoryEmptyText = contentRoot.findViewById(R.id.text_home_history_empty)
        homeHistorySearch = contentRoot.findViewById(R.id.edit_home_history_search)
        homeHistorySearch?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderHistoryList()
            }

            override fun afterTextChanged(s: Editable?) {
            }
        })

        // Tapping the stats card opens the Insights screen; the card's
        // numbers and the rest of Home behave exactly as before.
        val statsCard = contentRoot.findViewById<View>(R.id.card_home_stats)
        if (statsCard != null) {
            statsCard.setOnClickListener {
                startActivity(Intent(this, InsightsActivity::class.java))
            }
        }
        val startButton = contentRoot.findViewById<Button>(R.id.btn_home_start_dictating)
        if (startButton != null) {
            startButton.setOnClickListener {
                val floatingSwitch =
                    contentRoot.findViewById<MaterialSwitch>(R.id.switch_floating_mode)
                if (floatingSwitch != null) floatingSwitch.isChecked = true
            }
        }
        val clearButton = contentRoot.findViewById<View>(R.id.btn_home_history_clear)
        if (clearButton != null) clearButton.setOnClickListener { clearHistory() }

        // Honest zero state until the first load lands.
        renderHistory(ArrayList())
        refreshHistory()
    }

    private fun bindHomePipeline() {
        homePipelineStatusText = contentRoot.findViewById(R.id.text_home_pipeline_status)
        homePipelineFixButton = contentRoot.findViewById(R.id.btn_home_pipeline_fix)
        refreshHomePipeline()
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
        if (homePipelineStatusText == null) return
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

    private fun renderHomePipeline(settings: SettingsManager, generation: Int, enabled: Boolean) {
        if (homePipelineStatusText == null || homePipelineFixButton == null) return
        if (enabled) {
            homePipelineStatusText?.setText(R.string.home_pipeline_cleaned)
            homePipelineFixButton?.setOnClickListener(null)
            homePipelineFixButton?.visibility = View.GONE
            return
        }
        homePipelineStatusText?.setText(R.string.home_pipeline_raw)
        homePipelineFixButton?.visibility = View.GONE
        // Which fix exists depends on the device: probe off the UI thread,
        // then arm the button (a stale probe never overwrites a newer one).
        Thread({
            val model = RefinementActivation.probeActivatableModel(settings)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (generation != homePipelineGeneration.get()) return@runOnUiThread
                val fixButton = homePipelineFixButton ?: return@runOnUiThread
                if (model != null) {
                    fixButton.setText(R.string.home_pipeline_turn_on)
                    fixButton.setOnClickListener {
                        RefinementActivation.activateWithModel(settings, model)
                        UiNotify.longToast(this, R.string.refine_activated_toast)
                        refreshHomePipeline()
                    }
                } else {
                    fixButton.setText(R.string.home_pipeline_set_up)
                    fixButton.setOnClickListener {
                        startActivity(Intent(this, PostProcessSettingsActivity::class.java))
                    }
                }
                fixButton.visibility = View.VISIBLE
            }
        }, "home-pipeline-probe").start()
    }

    /** Loads the history off the UI thread; the file is small but disk I/O
     *  never belongs on the main thread (StrictMode, AGENTS.md §7). */
    private fun refreshHistory() {
        if (homeStatsWordsText == null) return
        Thread({
            val entries = DictationHistory.load(filesDir)
            runOnUiThread { renderHistory(entries) }
        }, "dictation-history-load").start()
    }

    private fun renderHistory(entries: List<DictationHistory.Entry>?) {
        if (homeStatsWordsText == null || homeHistoryList == null) return
        historyEntries = entries ?: ArrayList()
        val totalWords = DictationHistory.totalWords(historyEntries)
        homeStatsWordsText?.text = getString(
            R.string.home_stats_words,
            NumberFormat.getIntegerInstance().format(totalWords)
        )
        val todayEntries = DictationHistory.today(historyEntries, System.currentTimeMillis())
        homeStatsDetailText?.text = getString(
            R.string.home_stats_detail,
            historyEntries.size, todayEntries.size
        )
        renderHistoryList()
    }

    /**
     * The full history (feat/history-complete): every stored entry, newest
     * first, grouped under day headers (Today / Yesterday / date) and
     * filtered by the search box. Stats above always describe the whole
     * history, never the filtered view.
     */
    private fun renderHistoryList() {
        val list = homeHistoryList ?: return
        val emptyText = homeHistoryEmptyText ?: return
        val query = homeHistorySearch?.text?.toString() ?: ""
        val visible = DictationHistory.search(historyEntries, query)

        list.removeAllViews()
        if (visible.isEmpty()) {
            emptyText.setText(
                if (historyEntries.isEmpty()) {
                    R.string.home_history_empty
                } else {
                    R.string.home_history_no_results
                }
            )
            emptyText.visibility = View.VISIBLE
            return
        }
        emptyText.visibility = View.GONE

        val inflater = layoutInflater
        val now = System.currentTimeMillis()
        var previousDayStamp = Long.MIN_VALUE
        for (entry in visible) {
            if (previousDayStamp == Long.MIN_VALUE ||
                !DictationHistory.isSameDay(entry.timestampMillis, previousDayStamp)
            ) {
                previousDayStamp = entry.timestampMillis
                val header = inflater.inflate(R.layout.item_history_day, list, false)
                header.findViewById<TextView>(R.id.text_history_day)
                    .setText(historyDayLabel(entry.timestampMillis, now))
                list.addView(header)
            }
            val row = inflater.inflate(R.layout.item_dictation, list, false)
            row.findViewById<TextView>(R.id.text_dictation_text).setText(entry.text)
            row.findViewById<TextView>(R.id.text_dictation_time).setText(
                android.text.format.DateFormat.getTimeFormat(this)
                    .format(Date(entry.timestampMillis))
            )
            // Raw comparison (feat/history-raw-final): entries that stored
            // a distinct raw transcript get a toggle that reveals it under
            // the delivered text — what the ASR heard vs what the pipeline
            // delivered. Entries without one render exactly as before.
            val rawToggle = row.findViewById<TextView>(R.id.text_dictation_raw_toggle)
            val rawBlock = row.findViewById<View>(R.id.layout_dictation_raw)
            if (entry.hasRawText() && rawToggle != null && rawBlock != null) {
                row.findViewById<TextView>(R.id.text_dictation_raw).setText(entry.rawText)
                rawToggle.setText(R.string.home_history_show_raw)
                rawToggle.visibility = View.VISIBLE
                rawToggle.setOnClickListener {
                    val show = rawBlock.visibility != View.VISIBLE
                    rawBlock.visibility = if (show) View.VISIBLE else View.GONE
                    rawToggle.setText(
                        if (show) {
                            R.string.home_history_hide_raw
                        } else {
                            R.string.home_history_show_raw
                        }
                    )
                }
            }
            row.setOnClickListener { copyDictation(entry.text) }
            val deleteButton = row.findViewById<View>(R.id.btn_dictation_delete)
            if (deleteButton != null) {
                deleteButton.setOnClickListener { deleteHistoryEntry(entry) }
            }
            list.addView(row)
        }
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
        Thread({
            DictationHistory.deleteEntry(filesDir, entry)
            val entries = DictationHistory.load(filesDir)
            runOnUiThread { renderHistory(entries) }
        }, "dictation-history-delete").start()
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

    private fun bindMarkerSwitch(switchId: Int, fileName: String, inverted: Boolean) {
        val sw = find<CompoundButton>(switchId)
        sw.isChecked = MarkerFileHelper.exists(this, fileName) != inverted
        sw.setOnCheckedChangeListener { _, isChecked ->
            val shouldExist = isChecked != inverted
            MarkerIo.setExistsAsync(this, fileName, shouldExist)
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
                ModelStatusText.Kind.READY -> statusText.setText(R.string.status_ready)
                ModelStatusText.Kind.LOADING -> statusText.setText(R.string.models_loading)
                else -> statusText.setText(R.string.models_status_problem)
            }

            if (status != null && status.startsWith("Ready")) {
                startSubsButton.isEnabled = true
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
            statusText.setText(R.string.debug_model_downloading)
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
            statusText.setText(R.string.debug_model_downloading)
            return
        }
        if (pendingFirstRunPackTitle != null) {
            // Same asynchronous gap as the loose path, for a pack
            // install handed to the service: its outcome arrives via
            // onFirstRunPackState.
            statusText.setText(R.string.debug_model_downloading)
            return
        }
        if (modelChooserShowing) return

        if (modelProbeInFlight) return
        modelProbeInFlight = true

        statusText.setText(R.string.status_checking)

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
        val content = layoutInflater.inflate(R.layout.dialog_model_choice, null)
        val optionIds = intArrayOf(R.id.model_option_parakeet, R.id.model_option_nemotron)
        val labelIds = intArrayOf(
            R.id.model_option_parakeet_label, R.id.model_option_nemotron_label
        )
        val badgeIds = intArrayOf(
            R.id.model_option_parakeet_badge, R.id.model_option_nemotron_badge
        )
        val gradeIds = intArrayOf(
            R.id.model_option_parakeet_grade, R.id.model_option_nemotron_grade
        )
        val labelRes = intArrayOf(
            R.string.model_choice_parakeet, R.string.model_choice_nemotron
        )
        val modelKeys = arrayOf(
            ModelLanguageGrades.PARAKEET_V3, ModelLanguageGrades.NEMOTRON
        )
        val recommended = ModelRecommendation.recommendForDevice(this)
        val languageTag = Locale.getDefault().toLanguageTag()
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.model_choice_title)
            .setMessage(body)
            .setView(content)
            .setNegativeButton(R.string.debug_model_cancel) { _, _ ->
                statusText.setText(R.string.debug_model_cancelled)
            }
            .setCancelable(false)
            .create()
        dialog.setOnDismissListener { modelChooserShowing = false }
        for (i in modelKeys.indices) {
            // Both options resolve from the download catalog: URL, file
            // name, exact size and pinned SHA-256 live only there, so
            // the first run can never drift from the verified pins.
            val entry = ModelDownloadCatalog.forKey(modelKeys[i]) ?: continue
            val modelKey = modelKeys[i]
            content.findViewById<TextView>(labelIds[i])
                .setText(getString(labelRes[i], formatModelSize(entry.sizeBytes)))
            // The badge line names the surface the model serves (from
            // ModelSurfaceRecommendation), with the device recommendation
            // appended when this phone's pick is this card. It lives on
            // its own line so it is never repeated inside the grade line
            // (pass null as recommendedKey there).
            val surface = ModelSurfaceRecommendation.surfaceForKey(modelKey)
            var badgeText = getString(
                if (surface == ModelSurfaceRecommendation.Surface.BUBBLE) {
                    R.string.model_choice_for_bubble
                } else {
                    R.string.model_choice_for_keyboard
                }
            )
            if (modelKey == ModelRecommendation.modelKeyFor(recommended)) {
                badgeText += " · " + getString(R.string.model_badge_recommended)
            }
            val badge = content.findViewById<TextView>(badgeIds[i])
            badge.setText(badgeText)
            badge.visibility = View.VISIBLE
            val gradeView = content.findViewById<TextView>(gradeIds[i])
            val gradeLine = ModelLanguageGrades.formatGradeLine(
                resources, languageTag, modelKeys[i], null
            )
            if (gradeLine == null) {
                gradeView.visibility = View.GONE
            } else {
                gradeView.setText(gradeLine)
                gradeView.visibility = View.VISIBLE
            }
            content.findViewById<View>(optionIds[i]).setOnClickListener {
                selectedModelKey = modelKey
                dialog.dismiss()
                requestNotificationPermissionThenStartDownload()
            }
        }
        bindFirstRunPackOption(content, dialog)
        modelChooserShowing = true
        dialog.show()
    }

    /**
     * The chooser's pack subsection (Miguel's layout): below the divider,
     * this phone's recommended pack — speech model plus its cleanup
     * companion — choosable in the same popup. The recommendation comes
     * from [ModelPacks] for the device tier, never from a second
     * logic here; picking it hands the resolved pack to the same
     * first-run download flow as the Models screen (the service skips
     * pieces already installed in verified form and activates the pair
     * on full success), by way of the style step.
     */
    private fun bindFirstRunPackOption(
        content: View,
        dialog: AlertDialog
    ) {
        val tier = SettingsManager(this).deviceRamTier
        val resolved = ModelPacks.resolve(ModelPacks.recommendedPackForTier(tier), tier)
        val asr = if (resolved != null) ModelDownloadCatalog.forKey(resolved.def.asrKey) else null
        val llm = if (resolved != null) LlmDownloadCatalog.forKey(resolved.llmKey) else null
        if (resolved == null || !resolved.installable() || asr == null || llm == null) {
            // No installable recommended pack for this phone: the whole
            // subsection (divider, header, card) stays out of the popup.
            content.findViewById<View>(R.id.model_choice_divider).visibility = View.GONE
            content.findViewById<View>(R.id.model_choice_pack_header).visibility = View.GONE
            content.findViewById<View>(R.id.model_option_pack).visibility = View.GONE
            return
        }
        content.findViewById<TextView>(R.id.model_option_pack_label).setText(
            getString(packTitleRes(resolved.def.id)) + " · " +
                formatModelSize(resolved.totalBytes())
        )
        val packBadge = content.findViewById<TextView>(R.id.model_option_pack_badge)
        packBadge.setText(R.string.model_choice_pack_badge)
        packBadge.visibility = View.VISIBLE
        var desc = getString(R.string.model_choice_pack_desc)
        if (resolved.availability == ModelPacks.Availability.AVAILABLE_DEGRADED) {
            desc += " " + getString(R.string.modelpack_degraded_note, llm.displayName)
        }
        val packDesc = content.findViewById<TextView>(R.id.model_option_pack_desc)
        packDesc.setText(desc)
        packDesc.visibility = View.VISIBLE
        content.findViewById<View>(R.id.model_option_pack).setOnClickListener {
            if (resolved.def.extraAsrKey != null) {
                // The one pack with an engine choice: ask which
                // speech model(s) to install before the style step.
                showFirstRunEngineChoice(resolved, dialog)
                return@setOnClickListener
            }
            selectedFirstRunPack = resolved
            dialog.dismiss()
            showFirstRunStyleStep()
        }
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
        chooserDialog: AlertDialog
    ) {
        val tier = SettingsManager(this).deviceRamTier
        val options = ArrayList<ModelPacks.ResolvedPack>()
        val labels = ArrayList<CharSequence>()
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
                        R.string.modelpack_engine_parakeet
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
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.modelpack_choose_engine_title)
            .setItems(labels.toTypedArray()) { _, which ->
                selectedFirstRunPack = options[which]
                chooserDialog.dismiss()
                showFirstRunStyleStep()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * The first-run step that follows the pack choice: the same style
     * chip row as in Settings (Formal / Casual / Very casual /
     * Custom), with Casual preselected. Continuing applies the checked
     * style and starts the download; skipping leaves the shipped
     * default template as the implicit base. Either way the step costs
     * one tap and never blocks the download the user already chose.
     */
    private fun showFirstRunStyleStep() {
        if (isFinishing || isDestroyed) {
            requestNotificationPermissionThenStartDownload()
            return
        }
        val content = layoutInflater.inflate(R.layout.dialog_first_run_style, null)
        val chips = content.findViewById<ChipGroup>(R.id.first_run_chip_group_style)
        chips.check(R.id.first_run_chip_casual)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pp_style_chips_label)
            .setMessage(R.string.first_run_style_body)
            .setView(content)
            .setPositiveButton(R.string.first_run_style_continue) { _, _ ->
                applyFirstRunStyle(
                    StyleChips.firstRunProfile(
                        firstRunStyleTag(chips.checkedChipId), false
                    )
                )
            }
            .setNegativeButton(R.string.first_run_style_skip) { _, _ ->
                applyFirstRunStyle(StyleChips.firstRunProfile(null, true))
            }
            .setCancelable(false)
            .show()
    }

    private fun firstRunStyleTag(chipId: Int): String? {
        if (chipId == R.id.first_run_chip_formal) return PromptProfiles.FORMAL_ID
        if (chipId == R.id.first_run_chip_casual) return PromptProfiles.CASUAL_ID
        if (chipId == R.id.first_run_chip_very_casual) return PromptProfiles.VERY_CASUAL_ID
        if (chipId == R.id.first_run_chip_custom) return StyleChips.CUSTOM_TAG
        return null
    }

    private fun applyFirstRunStyle(profileId: String?) {
        SettingsManager(this).setActivePromptProfileId(profileId)
        requestNotificationPermissionThenStartDownload()
    }

    private fun packTitleRes(id: ModelPacks.PackId): Int {
        return when (id) {
            ModelPacks.PackId.LIGHT -> R.string.modelpack_light_title
            ModelPacks.PackId.STANDARD -> R.string.modelpack_standard_title
            ModelPacks.PackId.QUALITY -> R.string.modelpack_quality_title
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
        statusText.setText(R.string.debug_model_downloading)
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
        statusText.setText(R.string.debug_model_downloading)
        ModelDownloadService.startPackDownload(
            this, pendingFirstRunPackTitle,
            pack.primaryAsrKey(), null, extraAsrKey, null, pack.llmKey, null,
            asr.fileName, llm.fileName
        )
    }

    /** States of the first-run download this screen is waiting on. */
    private fun onFirstRunDownloadState(snapshot: ModelDownloadService.Snapshot) {
        if (pendingFirstRunPackTitle != null) {
            onFirstRunPackState(snapshot)
            return
        }
        if (isDestroyed || pendingFirstRunKey == null
            || snapshot.kind != ModelDownloadService.Kind.ASR
            || pendingFirstRunKey != snapshot.modelKey
        ) {
            return
        }
        when (snapshot.status) {
            ModelDownloadService.Status.DOWNLOADING,
            ModelDownloadService.Status.VERIFYING ->
                statusText.setText(R.string.debug_model_downloading)

            ModelDownloadService.Status.DONE -> {
                pendingFirstRunKey = null
                statusText.setText(R.string.debug_model_downloaded)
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
                statusText.setText(R.string.debug_model_cancelled)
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
                statusText.setText(R.string.debug_model_downloading)

            ModelDownloadService.Status.DONE -> {
                pendingFirstRunPackTitle = null
                statusText.setText(R.string.debug_model_downloaded)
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
                statusText.setText(R.string.debug_model_cancelled)
            }

            else -> {}
        }
    }

    private fun onModelDownloadFailed(reason: String) {
        val message = getString(R.string.debug_model_error, reason)
        statusText.setText(message)
        showModelChooser(message)
    }

    private external fun initNative(activity: MainActivity)
}
