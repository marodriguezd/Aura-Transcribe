package com.marodriguezd.auratranscribe

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputLayout
import com.marodriguezd.auratranscribe.ui.theme.DialogGlassFrost
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Supplier

class PostProcessSettingsActivity : AppCompatActivity(), LocalModelSettings.Host {

    val pickLocalModelLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) localModels?.importUri(uri)
        }

    val localModelExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { r ->
            val t = Thread(r, "local-llm-models-io")
            t.isDaemon = true
            t
        }

    private lateinit var settings: SettingsManager
    private var localModels: LocalModelSettings? = null
    private lateinit var switchEnabled: MaterialSwitch
    private lateinit var switchVoiceEdit: MaterialSwitch
    private lateinit var dropdownProvider: AutoCompleteTextView
    private var chipGroupStyle: ChipGroup? = null
    private var layoutPromptProfile: View? = null
    private var rowPromptButtons: View? = null
    private var layoutPromptEditor: View? = null
    private var progressPromptBudget: LinearProgressIndicator? = null
    private var txtPromptBudget: TextView? = null
    private lateinit var dropdownPromptProfile: AutoCompleteTextView
    private lateinit var btnPromptNew: Button
    private lateinit var btnPromptDelete: Button
    private lateinit var btnAppProfileRules: Button
    private lateinit var layoutApiUrl: TextInputLayout
    private lateinit var layoutApiKey: TextInputLayout
    private lateinit var layoutModel: TextInputLayout
    private lateinit var rowCloudModel: View
    private lateinit var layoutLocalModel: View
    private var txtLocalModelSummary: TextView? = null
    var btnManageLocalModels: Button? = null
    private var spinnerIdleUnload: Spinner? = null
    private var spinnerLiteRtBackend: Spinner? = null
    private lateinit var editApiUrl: EditText
    private lateinit var editApiKey: EditText
    private lateinit var editModel: AutoCompleteTextView
    private lateinit var editPrompt: EditText
    private var btnRefreshModels: Button? = null
    private var btnSave: Button? = null
    private var btnTestConnection: Button? = null
    private var hasValidLocalModel = false
    private var apiKeyUnreadable = false
    lateinit var mainHandler: Handler
    private var selectedProviderId: String? = null

    private val promptProfileIds: MutableList<String> = ArrayList()
    private var selectedPromptId: String? = null
    private var syncingStyleChips = false

    private val storedPromptBodies: MutableMap<String, String> = HashMap()

    private val draftPromptBodies: MutableMap<String, String> = HashMap()
    private var suppressEnableChecks = false

    private val llmDownloadPermission = NotificationPermissionFlow()
    private val localNetworkPermissionLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted: Boolean? ->
            if (granted != true) {
                UiNotify.longToast(this, R.string.pp_lan_permission_denied)
            }
        }

    private val llmNotificationPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val start = llmDownloadPermission.takePending()
            if (start != null) {
                if (NotificationPermissionFlow.wasDenied(result)) {
                    UiNotify.shortToast(this, R.string.debug_model_notification_denied)
                }
                start.run()
            }
        }

    private val llmDownloadListener = ModelDownloadService.Listener { snapshot ->
        runOnUiThread {
            localModels?.onDownloadState(snapshot, false)
        }
    }

    /**
     * Starts a companion download, asking for the notification
     * permission first when needed (the download runs either way; the
     * permission only controls its progress notification).
     */
    fun startLlmDownloadWithPermission(start: Runnable) {
        llmDownloadPermission.startOrRequest(this, llmNotificationPermissionLauncher, start)
    }

    // LocalModelSettings.Host

    override fun context(): Context {
        return this
    }

    override fun ioExecutor(): ExecutorService {
        return localModelExecutor
    }

    override fun mainHandler(): Handler {
        return mainHandler
    }

    override fun setManageEnabled(enabled: Boolean) {
        btnManageLocalModels?.isEnabled = enabled
    }

    override fun launchModelPicker() {
        pickLocalModelLauncher.launch(arrayOf("*/*"))
    }

    override fun startDownloadWithPermission(start: Runnable) {
        startLlmDownloadWithPermission(start)
    }

    override fun onModelSummary(summary: String, hasValidModel: Boolean) {
        setLocalModelSummary(summary, hasValidModel)
    }

    override fun onModelProgressText(text: String) {
        setLocalModelProgressText(text)
    }

    /** Progress text only; never touches the model's validity flag. */
    fun setLocalModelProgressText(text: String) {
        txtLocalModelSummary?.text = text
    }

    override fun onStart() {
        super.onStart()
        ModelDownloadService.addListener(llmDownloadListener)
        localModels?.onDownloadState(ModelDownloadService.snapshot(), true)
    }

    override fun onStop() {
        ModelDownloadService.removeListener(llmDownloadListener)
        super.onStop()
    }

    override fun isGone(): Boolean {
        return isFinishing || isDestroyed
    }

    fun setLocalModelSummary(summary: String, hasValidModel: Boolean) {
        hasValidLocalModel = hasValidModel
        txtLocalModelSummary?.setText(summary)
    }

    override fun onDestroy() {
        super.onDestroy()

        PostProcessor.cancelAllFor(this)
        localModelExecutor.shutdownNow()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_post_process_settings)
        applyInsets()

        settings = SettingsManager(this)
        localModels = LocalModelSettings(settings, this)
        mainHandler = Handler(Looper.getMainLooper())

        bindViews()
        setupProviderDropdown()
        setupPromptDropdown()
        setupPromptBudget()
        setupEnableSwitch()
        setupActions()
        setupIdleUnloadSpinner()
        setupLiteRtBackendSpinner()
    }

    /**
     * The idle-unload window applies at once (like the model choice
     * above it, it is a plain marker, not part of the staged Save
     * flow): the next local refinement reads the stored value when it
     * finishes and schedules — or, for NEVER, skips — its unload.
     */
    private fun setupIdleUnloadSpinner() {
        val spinner = spinnerIdleUnload ?: return
        val labelRes = intArrayOf(
            R.string.pp_idle_unload_auto,
            R.string.pp_idle_unload_immediate,
            R.string.pp_idle_unload_2min,
            R.string.pp_idle_unload_5min,
            R.string.pp_idle_unload_never
        )
        val labels = ArrayList<String>(labelRes.size)
        for (res in labelRes) labels.add(getString(res))
        val adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, labels
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(
            idleUnloadIndex(settings.idleUnloadPreference), false
        )
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?, view: View?, position: Int, id: Long
            ) {
                if (position < 0 || position >= IDLE_UNLOAD_ORDER.size) return
                val chosen = IDLE_UNLOAD_ORDER[position]
                if (chosen == settings.idleUnloadPreference) return
                settings.setIdleUnloadPreference(chosen)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
            }
        }
    }

    /**
     * Bench-only M5 backend switch (Residency front, design
     * §0.1/§3.5): applies at once, like the idle-unload spinner
     * above — the next `.litertlm` load reads the stored marker
     * when it builds its engine settings. The shipped preference
     * is CPU; GPU exists so the M5 pass can measure the path the
     * shipped settings never request.
     */
    private fun setupLiteRtBackendSpinner() {
        val spinner = spinnerLiteRtBackend ?: return
        val labelRes = intArrayOf(
            R.string.models_backend_litert_cpu,
            R.string.models_backend_litert_gpu
        )
        val labels = ArrayList<String>(labelRes.size)
        for (res in labelRes) labels.add(getString(res))
        val adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, labels
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(
            liteRtBackendIndex(settings.liteRtBackendPreference), false
        )
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?, view: View?, position: Int, id: Long
            ) {
                if (position < 0 || position >= LITERT_BACKEND_ORDER.size) return
                val chosen = LITERT_BACKEND_ORDER[position]
                if (chosen == settings.liteRtBackendPreference) return
                settings.setLiteRtBackendPreference(chosen)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
            }
        }
    }

    private fun applyInsets() {
        SystemBars.pad(findViewById(R.id.post_process_root))
    }

    private fun bindViews() {
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        if (toolbar != null) toolbar.setNavigationOnClickListener { finish() }
        switchEnabled = findViewById(R.id.switch_pp_enabled)
        switchVoiceEdit = findViewById(R.id.switch_pp_voice_edit)
        dropdownProvider = findViewById(R.id.dropdown_provider)
        chipGroupStyle = findViewById(R.id.chip_group_style)
        layoutPromptProfile = findViewById(R.id.layout_prompt_profile)
        rowPromptButtons = findViewById(R.id.row_prompt_buttons)
        layoutPromptEditor = findViewById(R.id.layout_prompt_editor)
        progressPromptBudget = findViewById(R.id.progress_prompt_budget)
        progressPromptBudget?.max = BUDGET_BAR_MAX
        txtPromptBudget = findViewById(R.id.txt_prompt_budget)
        dropdownPromptProfile = findViewById(R.id.dropdown_prompt_profile)
        btnPromptNew = findViewById(R.id.btn_prompt_new)
        btnPromptDelete = findViewById(R.id.btn_prompt_delete)
        btnAppProfileRules = findViewById(R.id.btn_app_profile_rules)
        layoutApiUrl = findViewById(R.id.layout_api_url)
        layoutApiKey = findViewById(R.id.layout_api_key)
        layoutModel = findViewById(R.id.layout_model)
        rowCloudModel = findViewById(R.id.row_cloud_model)
        layoutLocalModel = findViewById(R.id.layout_local_model)
        txtLocalModelSummary = findViewById(R.id.txt_local_model_summary)
        btnManageLocalModels = findViewById(R.id.btn_manage_local_models)
        spinnerIdleUnload = findViewById(R.id.spinner_idle_unload)
        spinnerLiteRtBackend = findViewById(R.id.spinner_litert_backend)
        editApiUrl = findViewById(R.id.edit_api_url)
        editApiKey = findViewById(R.id.edit_api_key)
        editModel = findViewById(R.id.edit_model)
        editPrompt = findViewById(R.id.edit_prompt)
        btnRefreshModels = findViewById(R.id.btn_refresh_models)
        btnSave = findViewById(R.id.btn_save)
        btnTestConnection = findViewById(R.id.btn_test_connection)
        btnManageLocalModels?.setOnClickListener { localModels?.showModelsDialog() }
    }

    private fun setupProviderDropdown() {
        val labels = Array(SettingsManager.PROVIDERS.size) { i ->
            SettingsManager.PROVIDERS[i].label
        }
        dropdownProvider.setAdapter(
            ArrayAdapter(
                this, android.R.layout.simple_list_item_1, labels
            )
        )
        dropdownProvider.setOnItemClickListener { _, _, position, _ ->
            val p = SettingsManager.PROVIDERS[position]
            selectedProviderId = p.id
            updateProviderUi(p, true)
        }
    }

    private fun setupPromptDropdown() {
        dropdownPromptProfile.setOnItemClickListener { _, _, position, _ ->
            if (position >= 0 && position < promptProfileIds.size) {
                selectPrompt(promptProfileIds[position])
                syncStyleChips()
            }
        }
        val btnOpenStyle = findViewById<View>(R.id.btn_open_style)
        if (btnOpenStyle != null) {
            btnOpenStyle.setOnClickListener {
                val intent = Intent(this, MainActivity::class.java)
                intent.putExtra(
                    MainActivity.EXTRA_DESTINATION,
                    MainDestinations.Destination.STYLE.name
                )
                intent.addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                        or Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                startActivity(intent)
            }
        }
        btnPromptNew.setOnClickListener { createPromptProfile() }
        btnPromptDelete.setOnClickListener { deleteOrResetSelectedPrompt() }
        btnAppProfileRules.setOnClickListener { showAppRulesDialog() }
        setupStyleChips()
    }

    private fun setupStyleChips() {
        chipGroupStyle?.setOnCheckedStateChangeListener { _, checkedIds ->
            if (!syncingStyleChips && !checkedIds.isEmpty()) {
                onStyleChipChecked(styleChipTag(checkedIds[0]))
            }
        }
    }

    /**
     * A style preset chip selects its profile through the same path
     * as the dropdown and folds the custom-profile management away;
     * the Custom chip unfolds that management and lands the editor on
     * a custom profile or, when none exists yet, on the default
     * template every custom profile is born from.
     */
    private fun onStyleChipChecked(tag: String?) {
        if (tag == null) return
        if (StyleChips.isCustomTag(tag)) {
            val entry = StyleChips.customEntrySelection(selectedPromptId, promptProfileIds)
            if (entry != selectedPromptId) selectPrompt(entry)
            setCustomManagementVisible(true)
        } else {
            selectPrompt(tag)
            setCustomManagementVisible(false)
        }
    }

    /** Reflects the current selection in the chip row and the fold. */
    private fun syncStyleChips() {
        val group = chipGroupStyle ?: return
        var chip = StyleChips.chipForProfile(selectedPromptId)
        if (chip == null) chip = StyleChips.CUSTOM_TAG
        val chipId = styleChipId(chip)
        syncingStyleChips = true
        try {
            if (chipId != -1 && group.checkedChipId != chipId) {
                group.check(chipId)
            }
        } finally {
            syncingStyleChips = false
        }
        setCustomManagementVisible(StyleChips.showsCustomManagement(chip))
    }

    private fun setCustomManagementVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        layoutPromptProfile?.visibility = visibility
        rowPromptButtons?.visibility = visibility
        layoutPromptEditor?.visibility = visibility
        progressPromptBudget?.visibility = visibility
        txtPromptBudget?.visibility = visibility
    }

    /**
     * The D3 budget meter under the prompt editor: a calm bar that
     * warms toward the cap, driven live by [PromptBudget] — the
     * write path's own worst-case computation over the text as
     * typed, so the meter can never promise room the store would
     * refuse. It folds with the custom management like the editor
     * it measures, and every editor fill (initial load, profile
     * switch) reaches it through the text watcher.
     */
    private fun setupPromptBudget() {
        editPrompt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?, start: Int, count: Int, after: Int
            ) {
            }

            override fun onTextChanged(
                s: CharSequence?, start: Int, before: Int, count: Int
            ) {
            }

            override fun afterTextChanged(s: Editable?) {
                updatePromptBudget()
            }
        })
        updatePromptBudget()
    }

    private fun updatePromptBudget() {
        val bar = progressPromptBudget ?: return
        val label = txtPromptBudget ?: return
        val body = editPrompt.text?.toString()
        bar.progress = (PromptBudget.fraction(body) * BUDGET_BAR_MAX).toInt()
        val colorAttr = when (PromptBudget.band(body)) {
            PromptBudget.Band.WARM -> com.google.android.material.R.attr.colorTertiary
            PromptBudget.Band.OVER -> androidx.appcompat.R.attr.colorError
            PromptBudget.Band.CALM -> androidx.appcompat.R.attr.colorPrimary
        }
        bar.setIndicatorColor(MaterialColors.getColor(bar, colorAttr, Color.BLACK))
        label.text = getString(
            R.string.pp_prompt_budget,
            PromptBudget.worstCaseTokens(body), PromptBudget.CAP_TOKENS
        )
    }

    private fun setStyleChipsEnabled(enabled: Boolean) {
        val group = chipGroupStyle ?: return
        for (i in 0 until group.childCount) {
            group.getChildAt(i).isEnabled = enabled
        }
    }

    private fun setupEnableSwitch() {
        switchEnabled.isEnabled = false
        switchEnabled.isChecked = false
        switchEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressEnableChecks) {
                if (SettingsManager.PROVIDER_LOCAL_LLM == selectedProviderId) {
                    layoutApiKey.error = null
                    if (isChecked && !hasValidLocalModel) {
                        UiNotify.shortToast(this, R.string.pp_local_model_required)
                    }
                } else if (isChecked) {
                    val currentKey = editApiKey.text.toString().trim()
                    if (currentKey.isEmpty()) {
                        layoutApiKey.error = getString(R.string.pp_api_key_required)
                    }
                } else if (!apiKeyUnreadable
                    || editApiKey.text.toString().trim().isNotEmpty()
                ) {
                    layoutApiKey.error = null
                }
            }
        }
    }

    private fun setupActions() {
        btnRefreshModels?.setOnClickListener { fetchModels() }
        btnSave?.setOnClickListener { saveAndClose() }
        btnTestConnection?.let { btn ->
            btn.setOnClickListener { testConnection(btn) }
        }
        switchVoiceEdit.isEnabled = false
        dropdownProvider.isEnabled = false
        setStyleChipsEnabled(false)
        dropdownPromptProfile.isEnabled = false
        btnPromptNew.isEnabled = false
        btnPromptDelete.isEnabled = false
        btnAppProfileRules.isEnabled = false
        setActionsEnabled(false)
        loadInitialSettingsAsync()
    }

    private fun loadInitialSettingsAsync() {
        localModelExecutor.execute {
            val storedProviderId = settings.providerId
            val apiUrl = settings.getApiUrl()
            val modelName = settings.getModelName()
            val voiceEdit = settings.isVoiceEditEnabled()
            val activeProfileId = settings.activePromptProfileId
            val profileIds = settings.promptProfileIds
            val bodies = readPromptBodies(profileIds)
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    val current = if (SettingsManager.isProviderAvailable(storedProviderId))
                        SettingsManager.providerById(storedProviderId)
                    else
                        SettingsManager.PROVIDERS[0]
                    selectedProviderId = current.id
                    dropdownProvider.setText(current.label, false)
                    dropdownProvider.isEnabled = true
                    switchVoiceEdit.isChecked = voiceEdit
                    switchVoiceEdit.isEnabled = true
                    editApiUrl.setText(apiUrl)
                    editModel.setText(modelName)
                    applyLoadedPrompts(
                        profileIds, bodies,
                        StyleChips.editorEntrySelection(
                            activeProfileId,
                            intent.getStringExtra(EXTRA_PROMPT_PROFILE_ID),
                            intent.getBooleanExtra(EXTRA_PROMPT_OPEN_CUSTOM, false),
                            profileIds
                        )
                    )
                    setStyleChipsEnabled(true)
                    dropdownPromptProfile.isEnabled = true
                    btnPromptNew.isEnabled = true
                    btnPromptDelete.isEnabled = true
                    btnAppProfileRules.isEnabled = true
                    updateProviderUi(current, false)
                    loadApiKeyAndState()
                }
            }
        }
    }

    private fun readPromptBodies(profileIds: List<String>): Map<String, String> {
        val bodies = HashMap<String, String>()
        for (id in profileIds) bodies[id] = settings.getPromptBody(id)
        return bodies
    }

    private fun loadApiKeyAndState() {
        setActionsEnabled(false)
        settings.readApiKey({ r -> mainHandler.post(r) }, { read ->
            if (!isFinishing && !isDestroyed) {
                apiKeyUnreadable = read.status() == ApiKeyRead.Status.UNREADABLE
                if (read.status() == ApiKeyRead.Status.LOADED) {
                    editApiKey.setText(read.key())
                } else {
                    editApiKey.setText("")
                }
                settings.readPostProcessEnabled({ r -> mainHandler.post(r) }, { enabled ->
                    if (!isFinishing && !isDestroyed) {
                        suppressEnableChecks = true
                        try {
                            switchEnabled.isChecked = enabled
                        } finally {
                            suppressEnableChecks = false
                        }
                        switchEnabled.isEnabled = true
                        applyApiKeyErrorState()
                        setActionsEnabled(true)
                    }
                })
            }
        })
    }

    private fun applyApiKeyErrorState() {
        if (SettingsManager.PROVIDER_LOCAL_LLM == selectedProviderId) {
            layoutApiKey.error = null
            return
        }
        val needsKey = (switchEnabled.isChecked || apiKeyUnreadable)
            && editApiKey.text.toString().trim().isEmpty()
        layoutApiKey.error = if (needsKey)
            getString(R.string.pp_api_key_required)
        else
            null
    }

    private fun setActionsEnabled(enabled: Boolean) {
        btnSave?.isEnabled = enabled
        btnTestConnection?.isEnabled = enabled
        btnRefreshModels?.isEnabled = enabled
    }

    private fun promptLabel(id: String?): String? {
        return settings.getPromptProfileLabel(id)
    }

    private fun applyLoadedPrompts(
        profileIds: List<String>?,
        bodies: Map<String, String>?,
        selectId: String?
    ) {
        storedPromptBodies.clear()
        if (bodies != null) storedPromptBodies.putAll(bodies)
        promptProfileIds.clear()
        if (profileIds != null) promptProfileIds.addAll(profileIds)
        if (promptProfileIds.isEmpty()) {
            promptProfileIds.add(SettingsManager.PROMPT_DEFAULT_ID)
        }

        val labels = Array(promptProfileIds.size) { i ->
            promptLabel(promptProfileIds[i])
        }
        dropdownPromptProfile.setAdapter(
            ArrayAdapter(
                this, android.R.layout.simple_list_item_1, labels
            )
        )

        selectedPromptId = if (selectId != null && promptProfileIds.contains(selectId))
            selectId
        else
            SettingsManager.PROMPT_DEFAULT_ID
        dropdownPromptProfile.setText(promptLabel(selectedPromptId), false)
        editPrompt.setText(promptBodyFor(selectedPromptId))
        updatePromptActions()
        syncStyleChips()
    }

    private fun selectPrompt(id: String?) {
        if (id == null || id == selectedPromptId) return
        stashPromptDraft()
        selectedPromptId = id
        dropdownPromptProfile.setText(promptLabel(id), false)
        editPrompt.setText(promptBodyFor(id))
        updatePromptActions()
    }

    private fun promptBodyFor(id: String?): String {
        if (id != null) {
            val draft = draftPromptBodies[id]
            if (draft != null) return draft
            val stored = storedPromptBodies[id]
            if (stored != null) return stored
        }
        return settings.getDefaultPrompt()
    }

    private fun stashPromptDraft() {
        val currentId = selectedPromptId ?: return
        val body = editPrompt.text.toString()
        val stored = storedPromptBodies[currentId]
        val baseline = stored ?: settings.getDefaultPrompt()
        if (body == baseline) {
            draftPromptBodies.remove(currentId)
        } else if (body.trim().isEmpty()
            && !PromptProfiles.isBuiltInId(currentId)
        ) {
            draftPromptBodies.remove(currentId)
        } else {
            draftPromptBodies[currentId] = body
        }
    }

    private fun updatePromptActions() {
        val isBuiltIn = PromptProfiles.isBuiltInId(selectedPromptId)
        btnPromptDelete.setText(
            if (isBuiltIn) R.string.pp_prompt_reset else R.string.pp_prompt_delete
        )
    }

    private fun createPromptProfile() {
        val input = EditText(this)
        input.setHint(R.string.pp_prompt_name_hint)
        input.setSingleLine(true)
        input.inputType = InputType.TYPE_CLASS_TEXT
        val padding = (24 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(this)
        container.setPadding(padding, padding / 2, padding, 0)
        container.addView(
            input, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pp_prompt_new_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pp_prompt_new) { _, _ ->
                if (!isFinishing && !isDestroyed) {
                    val name = PromptProfiles.sanitizeName(input.text.toString())
                    if (name == null) {
                        UiNotify.shortToast(this, R.string.pp_prompt_name_required)
                    } else {
                        stashPromptDraft()

                        var body = editPrompt.text.toString()
                        if (body.trim().isEmpty()) body = settings.getDefaultPrompt()
                        val finalBody = body
                        runPromptMutation(
                            btnPromptNew, null,
                            R.string.pp_prompt_create_failed,
                            R.string.pp_prompt_created
                        ) {
                            val created = settings.createPromptProfile(name, finalBody)
                            if (created != null) {
                                settings.setActivePromptProfileId(created)
                            }
                            created
                        }
                    }
                }
            }
            .show()
        DialogGlassFrost.apply(this, dialog.window)
    }

    private fun deleteOrResetSelectedPrompt() {
        val id = selectedPromptId
        if (PromptProfiles.isBuiltInId(id)) {
            resetBuiltInPrompt(id)
        } else {
            deletePromptProfile(id)
        }
    }

    private fun resetBuiltInPrompt(id: String?) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pp_prompt_reset_title)
            .setMessage(getString(R.string.pp_prompt_reset_message, promptLabel(id)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pp_prompt_reset) { _, _ ->
                if (!isFinishing && !isDestroyed) {
                    runPromptMutation(
                        btnPromptDelete, id, 0, R.string.pp_prompt_reset_done
                    ) {
                        settings.savePromptBody(id, "")
                        settings.setActivePromptProfileId(id)
                        id
                    }
                }
            }
            .show()
        DialogGlassFrost.apply(this, dialog.window)
    }

    private fun deletePromptProfile(id: String?) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pp_prompt_delete_title)
            .setMessage(getString(R.string.pp_prompt_delete_message, id))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pp_prompt_delete) { _, _ ->
                if (!isFinishing && !isDestroyed) {
                    runPromptMutation(
                        btnPromptDelete, id,
                        R.string.pp_prompt_delete_failed,
                        R.string.pp_prompt_deleted
                    ) {
                        if (!settings.deletePromptProfile(id)) {
                            null
                        } else {
                            settings.setActivePromptProfileId(
                                SettingsManager.PROMPT_DEFAULT_ID
                            )
                            SettingsManager.PROMPT_DEFAULT_ID
                        }
                    }
                }
            }
            .show()
        DialogGlassFrost.apply(this, dialog.window)
    }

    private fun runPromptMutation(
        button: Button,
        removeDraftId: String?,
        failMsg: Int,
        successMsg: Int,
        mutation: Supplier<String?>
    ) {
        button.isEnabled = false
        localModelExecutor.execute {
            val selected = mutation.get()
            val refreshedIds: List<String>?
            val refreshedBodies: Map<String, String>?
            if (selected != null) {
                refreshedIds = settings.promptProfileIds
                refreshedBodies = readPromptBodies(refreshedIds)
            } else {
                refreshedIds = null
                refreshedBodies = null
            }
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    button.isEnabled = true
                    if (selected == null) {
                        if (failMsg != 0) UiNotify.longToast(this, failMsg)
                    } else {
                        if (removeDraftId != null) {
                            draftPromptBodies.remove(removeDraftId)
                        }
                        applyLoadedPrompts(refreshedIds, refreshedBodies, selected)
                        UiNotify.shortToast(this, successMsg)
                    }
                }
            }
        }
    }

    private fun showAppRulesDialog() {
        localModelExecutor.execute {
            val rules = settings.getAppProfileRules().loadAll()
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    val builder = MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.pp_app_rules_title)
                        .setPositiveButton(R.string.pp_app_rules_add) { _, _ ->
                            if (!isFinishing && !isDestroyed) {
                                showAddAppRuleDialog()
                            }
                        }
                        .setNegativeButton(android.R.string.ok, null)

                    if (rules.isEmpty()) {
                        builder.setMessage(R.string.pp_app_rules_empty)
                    } else {
                        val packages = Array(rules.size) { "" }
                        val items = Array<CharSequence>(rules.size) { "" }
                        var i = 0
                        for ((key, value) in rules) {
                            packages[i] = key
                            items[i] = key + " → " + promptLabel(value)
                            i++
                        }
                        builder.setItems(items) { _, which ->
                            if (!isFinishing && !isDestroyed
                                && which >= 0 && which < packages.size
                            ) {
                                confirmDeleteAppRule(packages[which])
                            }
                        }
                    }
                    val dialog = builder.show()
                    DialogGlassFrost.apply(this, dialog.window)
                }
            }
        }
    }

    private fun confirmDeleteAppRule(appPackage: String?) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pp_app_rule_delete_title)
            .setMessage(getString(R.string.pp_app_rule_delete_message, appPackage))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pp_prompt_delete) { _, _ ->
                if (!isFinishing && !isDestroyed) {
                    localModelExecutor.execute {
                        settings.getAppProfileRules().removeRule(appPackage)
                        mainHandler.post {
                            if (!isFinishing && !isDestroyed) {
                                UiNotify.shortToast(
                                    this, R.string.pp_app_rule_deleted
                                )
                                showAppRulesDialog()
                            }
                        }
                    }
                }
            }
            .show()
        DialogGlassFrost.apply(this, dialog.window)
    }

    private fun showAddAppRuleDialog() {
        val availableIds = ArrayList(promptProfileIds)
        if (availableIds.isEmpty()) {
            availableIds.add(SettingsManager.PROMPT_DEFAULT_ID)
        }

        val padding = (24 * resources.displayMetrics.density).toInt()
        val gap = (12 * resources.displayMetrics.density).toInt()
        val minTarget = resources.getDimensionPixelSize(R.dimen.min_touch_target)

        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        container.setPadding(padding, gap, padding, 0)
        val pkgInput = newPackageInput(minTarget)
        container.addView(pkgInput, matchParentWrap())
        val profileSpinner = newProfileSpinner(availableIds, minTarget)
        val spinnerLp = matchParentWrap()
        spinnerLp.topMargin = gap
        container.addView(profileSpinner, spinnerLp)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pp_app_rule_add_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pp_save) { _, _ ->
                saveAppRule(pkgInput, profileSpinner, availableIds)
            }
            .show()
        DialogGlassFrost.apply(this, dialog.window)
    }

    private fun newPackageInput(minTarget: Int): AutoCompleteTextView {
        val pkgInput = AutoCompleteTextView(this)
        pkgInput.setHint(R.string.pp_app_rule_package_hint)
        pkgInput.setSingleLine(true)
        pkgInput.minHeight = minTarget
        pkgInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        pkgInput.threshold = 1
        pkgInput.setAdapter(
            ArrayAdapter(
                this, android.R.layout.simple_dropdown_item_1line,
                COMMON_APP_PACKAGES
            )
        )
        return pkgInput
    }

    private fun newProfileSpinner(
        availableIds: List<String>,
        minTarget: Int
    ): Spinner {
        val labels = Array(availableIds.size) { i ->
            promptLabel(availableIds[i])
        }
        val profileSpinner = Spinner(this)
        profileSpinner.minimumHeight = minTarget
        val spinnerAdapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, labels
        )
        spinnerAdapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        )
        profileSpinner.adapter = spinnerAdapter
        return profileSpinner
    }

    private fun matchParentWrap(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun saveAppRule(
        pkgInput: AutoCompleteTextView,
        profileSpinner: Spinner,
        availableIds: List<String>
    ) {
        if (isFinishing || isDestroyed) return
        val pkg = pkgInput.text.toString().trim()
        if (!AppProfileRules.isValidPackageName(pkg)) {
            UiNotify.shortToast(this, R.string.pp_app_rule_invalid_package)
            return
        }
        val pos = profileSpinner.selectedItemPosition
        val targetId = if (pos >= 0 && pos < availableIds.size)
            availableIds[pos]
        else
            SettingsManager.PROMPT_DEFAULT_ID
        localModelExecutor.execute {
            settings.getAppProfileRules().putRule(pkg, targetId)
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    UiNotify.shortToast(this, R.string.pp_app_rule_saved)
                    showAppRulesDialog()
                }
            }
        }
    }

    private fun updateProviderUi(p: SettingsManager.Provider, userInitiated: Boolean) {
        val isLocalLlm = SettingsManager.PROVIDER_LOCAL_LLM == p.id
        val isCustom = !isLocalLlm && p.baseUrl == null

        layoutLocalModel.visibility = if (isLocalLlm) View.VISIBLE else View.GONE
        layoutApiUrl.visibility = if (isCustom) View.VISIBLE else View.GONE
        layoutApiKey.visibility = if (isLocalLlm) View.GONE else View.VISIBLE
        rowCloudModel.visibility = if (isLocalLlm) View.GONE else View.VISIBLE
        layoutModel.visibility = if (isLocalLlm) View.GONE else View.VISIBLE
        btnRefreshModels?.visibility = if (isLocalLlm) View.GONE else View.VISIBLE

        if (isLocalLlm) {
            layoutApiKey.error = null
            refreshLocalModelSummaryAsync()
            return
        }
        applyApiKeyErrorState()

        if (p.defaultModel != null && p.defaultModel.isNotEmpty()) {
            val currentModel = editModel.text.toString().trim()
            var belongsToAnotherProvider = false
            if (currentModel.isNotEmpty()) {
                for (q in SettingsManager.PROVIDERS) {
                    if (q.id != p.id && currentModel == q.defaultModel) {
                        belongsToAnotherProvider = true
                        break
                    }
                }
            }
            if (userInitiated) {
                editModel.setText(p.defaultModel)
            } else if (currentModel.isEmpty() || belongsToAnotherProvider) {
                editModel.setText(p.defaultModel)
            }
        }
    }

    private fun refreshLocalModelSummaryAsync() {
        localModels?.showSummaryAsync()
    }

    private fun fetchModels() {
        // On a failed save the request would run against the
        // previous configuration and could validate a key the user
        // did not just type (B8); the save path already surfaced
        // the failure, so the action simply does not run.
        persistSettings { saved -> if (saved) requestModels() }
    }

    private fun requestModels() {
        btnRefreshModels?.isEnabled = false
        PostProcessor(settings, mainHandler, { !isFinishing && !isDestroyed }, this)
            .fetchModels(object : PostProcessor.ModelsCallback {
                override fun onSuccess(models: List<String>) {
                    btnRefreshModels?.isEnabled = true
                    editModel.setAdapter(
                        ArrayAdapter(
                            this@PostProcessSettingsActivity,
                            android.R.layout.simple_list_item_1, models
                        )
                    )
                    UiNotify.shortToast(
                        this@PostProcessSettingsActivity,
                        getString(R.string.pp_models_loaded)
                            + " (" + models.size + ")"
                    )
                    editModel.showDropDown()
                }

                override fun onError(error: String) {
                    btnRefreshModels?.isEnabled = true
                    val detail = if (PostProcessor.MISSING_API_KEY_ERROR == error)
                        getString(R.string.pp_api_key_required)
                    else
                        error
                    UiNotify.longToast(
                        this@PostProcessSettingsActivity,
                        getString(R.string.pp_models_error) + ": " + detail
                    )
                }
            })
    }

    private fun testConnection(button: Button) {
        button.isEnabled = false
        persistSettings { saved ->
            if (saved) {
                requestConnection(button)
            } else {
                // Same B8 rule as fetchModels; the button re-enables
                // so the user can fix the save and retry.
                button.isEnabled = true
            }
        }
    }

    private fun requestConnection(button: Button) {
        PostProcessor(settings, mainHandler, { !isFinishing && !isDestroyed }, this)
            .testConnection(object : PostProcessor.PostProcessCallback {
                override fun onSuccess(refinedText: String) {
                    button.isEnabled = true
                    UiNotify.longToast(
                        this@PostProcessSettingsActivity,
                        getString(R.string.pp_test_success)
                    )
                }

                override fun onError(error: String) {
                    button.isEnabled = true
                    val detail: String
                    if (PostProcessor.MISSING_API_KEY_ERROR == error) {
                        detail = getString(R.string.pp_api_key_required)
                    } else if (PostProcessor.MISSING_LOCAL_MODEL_ERROR == error) {
                        detail = getString(R.string.pp_local_model_required)
                    } else if (PostProcessor.LOCAL_ENGINE_UNAVAILABLE_ERROR == error) {
                        detail = getString(R.string.pp_local_engine_unavailable)
                    } else if (PostProcessor.LOCAL_MODEL_TOO_LARGE_ERROR == error) {
                        detail = getString(R.string.pp_local_model_too_large_error)
                    } else {
                        detail = error
                    }
                    UiNotify.longToast(
                        this@PostProcessSettingsActivity,
                        getString(R.string.pp_test_error, detail)
                    )
                }
            })
    }

    private fun saveAndClose() {
        persistSettings { saved ->
            if (saved) {
                UiNotify.shortToast(this, R.string.pp_saved)
                finish()
            }
        }
    }

    /**
     * Android 17 gates connections to LAN addresses behind the
     * ACCESS_LOCAL_NETWORK runtime permission. It is requested only here,
     * from this screen, and only when the base URL about to be saved is
     * the effective one and points at the local network — never at app
     * start, never for loopback (exempt), never for public endpoints.
     * Saving proceeds either way; the permission only decides whether
     * the OS lets the request reach the LAN server.
     */
    private fun maybeRequestLocalNetworkPermission(
        providerId: String,
        customUrl: String
    ) {
        if (Build.VERSION.SDK_INT < LanEndpointPolicy.LOCAL_NETWORK_PERMISSION_API) {
            return
        }
        val provider = SettingsManager.providerById(providerId)
        val effectiveUrl = provider.baseUrl ?: customUrl
        if (!LanEndpointPolicy.isLocalNetworkUrl(effectiveUrl)) return
        if (ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.ACCESS_LOCAL_NETWORK
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        localNetworkPermissionLauncher.launch(
            android.Manifest.permission.ACCESS_LOCAL_NETWORK
        )
    }

    private fun interface PersistCallback {
        fun onPersisted(apiKeySaved: Boolean)
    }

    private fun persistSettings(afterPersist: PersistCallback?) {
        val wasEnabled = settings.isPostProcessMarkerSet()
        val providerToSave = selectedProviderId
            ?: SettingsManager.PROVIDERS[0].id
        val isLocalLlm = SettingsManager.PROVIDER_LOCAL_LLM == providerToSave
        var nowEnabled = SettingsManager.resolveEnabledOnSave(
            providerToSave, switchEnabled.isChecked
        )
        val apiKey = editApiKey.text.toString().trim()
        if (!isLocalLlm && nowEnabled && apiKey.isEmpty()) {
            nowEnabled = false
            switchEnabled.isChecked = false
            layoutApiKey.error = getString(R.string.pp_api_key_required)
            UiNotify.shortToast(this, R.string.pp_api_key_required)
        }
        val requestedEnabled = nowEnabled
        val apiUrlToSave = editApiUrl.text.toString().trim()
        maybeRequestLocalNetworkPermission(providerToSave, apiUrlToSave)
        val modelToSave = editModel.text.toString().trim()
        val voiceEditToSave = switchVoiceEdit.isChecked

        stashPromptDraft()
        val draftsSnapshot = HashMap(draftPromptBodies)
        val promptIdToSave = selectedPromptId

        setSaving(true)
        localModelExecutor.execute {
            settings.setProviderId(providerToSave)
            settings.setApiUrl(apiUrlToSave)
            settings.setModelName(modelToSave)
            settings.setVoiceEditEnabled(voiceEditToSave)
            val saved = saveDrafts(draftsSnapshot)
            settings.setActivePromptProfileId(promptIdToSave)
            if (isLocalLlm) {
                finishLocalLlmSave(
                    wasEnabled, requestedEnabled, saved, afterPersist
                )
            } else {
                finishCloudSave(
                    wasEnabled, requestedEnabled, apiKey, saved, afterPersist
                )
            }
        }
    }

    private class PromptSave {
        @JvmField
        val keys: MutableList<String> = ArrayList()

        @JvmField
        val bodies: MutableMap<String, String> = HashMap()

        @JvmField
        var allSaved: Boolean = true
    }

    private fun saveDrafts(drafts: Map<String, String>): PromptSave {
        val result = PromptSave()
        for ((key, value) in drafts) {
            if (settings.savePromptBody(key, value)) {
                result.keys.add(key)
                result.bodies[key] = settings.getPromptBody(key)
            } else {
                result.allSaved = false
            }
        }
        return result
    }

    private fun finishLocalLlmSave(
        wasEnabled: Boolean,
        requestedEnabled: Boolean,
        saved: PromptSave,
        afterPersist: PersistCallback?
    ) {
        val validModel = settings.getLocalLlmModelStore().hasValidActiveModel()
        val nativeOk = LocalLlmRouter.PRODUCTION.isAvailable()
        val effectiveEnabled = requestedEnabled && validModel && nativeOk
        settings.setPostProcessEnabledAsync(effectiveEnabled)
        mainHandler.post {
            setSaving(false)
            if (!isFinishing && !isDestroyed) {
                applySavedDrafts(saved)
                hasValidLocalModel = validModel
                if (requestedEnabled && !effectiveEnabled) {
                    suppressEnableChecks = true
                    try {
                        switchEnabled.isChecked = false
                    } finally {
                        suppressEnableChecks = false
                    }
                    UiNotify.longToast(
                        this,
                        if (!validModel)
                            R.string.pp_local_model_required
                        else
                            R.string.pp_local_engine_unavailable
                    )
                }
                if (wasEnabled && !effectiveEnabled) cancelRunningPostProcess()
                afterPersist?.onPersisted(true)
            }
        }
    }

    private fun finishCloudSave(
        wasEnabled: Boolean,
        requestedEnabled: Boolean,
        apiKey: String,
        saved: PromptSave,
        afterPersist: PersistCallback?
    ) {
        mainHandler.post {
            if (!isFinishing && !isDestroyed) {
                applySavedDrafts(saved)
                settings.setApiKey(apiKey, { r -> mainHandler.post(r) }, { apiKeySaved ->
                    setSaving(false)
                    if (!isFinishing && !isDestroyed) {
                        val effectiveEnabled = requestedEnabled && apiKeySaved
                        settings.setPostProcessEnabledAsync(effectiveEnabled)
                        if (apiKeySaved) apiKeyUnreadable = false
                        layoutApiKey.error =
                            if (apiKey.isEmpty() && effectiveEnabled)
                                getString(R.string.pp_api_key_required)
                            else
                                null
                        if (!apiKeySaved) {
                            switchEnabled.isChecked = false
                            layoutApiKey.error =
                                getString(R.string.pp_api_key_save_failed)
                            UiNotify.longToast(
                                this, R.string.pp_api_key_save_failed
                            )
                        }
                        if (wasEnabled && !effectiveEnabled) {
                            cancelRunningPostProcess()
                        }
                        afterPersist?.onPersisted(apiKeySaved)
                    }
                })
            }
        }
    }

    private fun applySavedDrafts(saved: PromptSave) {
        for (key in saved.keys) draftPromptBodies.remove(key)
        storedPromptBodies.putAll(saved.bodies)
        if (!saved.allSaved) {
            UiNotify.longToast(this, R.string.pp_prompt_save_failed)
        }
    }

    private fun cancelRunningPostProcess() {
        PostProcessor.cancelAll()
        val cancelIntent = Intent(PostProcessor.CANCEL_ACTION)
        cancelIntent.setPackage(packageName)
        sendBroadcast(cancelIntent)
    }

    private fun setSaving(saving: Boolean) {
        btnSave?.isEnabled = !saving
    }

    companion object {

        /** The Style screen's Edit entry: open the editor on this
         *  profile id (honoured only while the profile exists). */
        const val EXTRA_PROMPT_PROFILE_ID = "extra_prompt_profile_id"

        /** The Style screen's new-profile entry: open the editor on
         *  its Custom fold, where the New action lives. */
        const val EXTRA_PROMPT_OPEN_CUSTOM = "extra_prompt_open_custom"

        /** Resolution of the budget meter's bar. */
        private const val BUDGET_BAR_MAX = 1000

        private val COMMON_APP_PACKAGES = arrayOf(
            "com.whatsapp",
            "org.telegram.messenger",
            "com.google.android.gm",
            "com.slack",
            "com.discord",
            "com.microsoft.teams",
            "md.obsidian",
            "com.notion.id",
            "com.termux",
            "com.github.android"
        )

        /** Spinner order for the idle-unload choices; index 0 is UNSET,
         *  the automatic per-tier policy. */
        private val IDLE_UNLOAD_ORDER = arrayOf(
            DeviceMemoryPolicy.IdleUnloadPreference.UNSET,
            DeviceMemoryPolicy.IdleUnloadPreference.IMMEDIATE,
            DeviceMemoryPolicy.IdleUnloadPreference.TWO_MINUTES,
            DeviceMemoryPolicy.IdleUnloadPreference.FIVE_MINUTES,
            DeviceMemoryPolicy.IdleUnloadPreference.NEVER
        )

        private fun idleUnloadIndex(
            preference: DeviceMemoryPolicy.IdleUnloadPreference
        ): Int {
            for (i in IDLE_UNLOAD_ORDER.indices) {
                if (IDLE_UNLOAD_ORDER[i] == preference) return i
            }
            return 0
        }

        /** Spinner order for the bench-only LiteRT-LM backend
         *  switch; index 0 is the shipped CPU preference. */
        private val LITERT_BACKEND_ORDER = arrayOf(
            LiteRtEngineSettings.BackendPreference.CPU,
            LiteRtEngineSettings.BackendPreference.GPU
        )

        private fun liteRtBackendIndex(
            preference: LiteRtEngineSettings.BackendPreference
        ): Int {
            for (i in LITERT_BACKEND_ORDER.indices) {
                if (LITERT_BACKEND_ORDER[i] == preference) return i
            }
            return 0
        }

        private fun styleChipTag(chipId: Int): String? {
            if (chipId == R.id.chip_style_formal) return PromptProfiles.FORMAL_ID
            if (chipId == R.id.chip_style_casual) return PromptProfiles.CASUAL_ID
            if (chipId == R.id.chip_style_very_casual) {
                return PromptProfiles.VERY_CASUAL_ID
            }
            if (chipId == R.id.chip_style_custom) return StyleChips.CUSTOM_TAG
            return null
        }

        private fun styleChipId(tag: String?): Int {
            if (PromptProfiles.FORMAL_ID == tag) return R.id.chip_style_formal
            if (PromptProfiles.CASUAL_ID == tag) return R.id.chip_style_casual
            if (PromptProfiles.VERY_CASUAL_ID == tag) {
                return R.id.chip_style_very_casual
            }
            if (StyleChips.CUSTOM_TAG == tag) return R.id.chip_style_custom
            return -1
        }
    }
}
