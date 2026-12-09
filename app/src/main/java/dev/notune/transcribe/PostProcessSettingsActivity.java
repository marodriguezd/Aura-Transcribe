package dev.notune.transcribe;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PostProcessSettingsActivity extends AppCompatActivity {
    private static final String[] COMMON_APP_PACKAGES = new String[] {
            "com.whatsapp",
            "org.telegram.messenger",
            "com.google.android.gm",
            "com.Slack",
            "com.discord",
            "com.microsoft.teams",
            "md.obsidian",
            "com.notion.id",
            "com.termux",
            "com.github.android"
    };

    final ActivityResultLauncher<String[]> pickLocalModelLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) PostProcessSettingsActivity.this.localModels.importUri(uri);
            });

    final ExecutorService localModelExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "local-llm-models-io");
                t.setDaemon(true);
                return t;
            });
    private SettingsManager settings;
    private LocalModelSettings localModels;
    private MaterialSwitch switchEnabled;
    private MaterialSwitch switchVoiceEdit;
    private AutoCompleteTextView dropdownProvider;
    private AutoCompleteTextView dropdownPromptProfile;
    private Button btnPromptNew;
    private Button btnPromptDelete;
    private Button btnAppProfileRules;
    private TextInputLayout layoutApiUrl;
    private TextInputLayout layoutApiKey;
    private TextInputLayout layoutModel;
    private View rowCloudModel;
    private View layoutLocalModel;
    private TextView txtLocalModelSummary;
    Button btnManageLocalModels;
    private EditText editApiUrl;
    private EditText editApiKey;
    private AutoCompleteTextView editModel;
    private EditText editPrompt;
    private Button btnRefreshModels;
    private Button btnSave;
    private Button btnTestConnection;
    private boolean hasValidLocalModel;
    private boolean apiKeyUnreadable;
    Handler mainHandler;
    private String selectedProviderId;

    private final List<String> promptProfileIds = new ArrayList<>();
    private String selectedPromptId;

    private StyleContexts styleContexts;
    private Map<String, String> styleRules = new HashMap<>();
    private String selectedStyleContext = StyleContexts.PERSONAL;
    private String activeStyleContext;
    private MaterialButtonToggleGroup toggleStyleContext;
    private TextView txtStyleTitle;
    private TextView txtStyleDesc;
    private TextView txtStyleApplies;
    private TextView txtStyleExample;
    private TextView txtStyleActive;
    private Button btnStyleUse;
    private AutoCompleteTextView dropdownStyleProfile;
    private LinearLayout layoutPresetCards;

    private final Map<String, String> storedPromptBodies = new HashMap<>();

    private final Map<String, String> draftPromptBodies = new HashMap<>();
    private boolean suppressEnableChecks;

    boolean isGone() {
        return isFinishing() || isDestroyed();
    }

    void setLocalModelSummary(String summary, boolean hasValidModel) {
        hasValidLocalModel = hasValidModel;
        txtLocalModelSummary.setText(summary);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        PostProcessor.cancelAllFor(this);
        localModelExecutor.shutdownNow();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_post_process_settings);
        applyInsets();

        settings = new SettingsManager(this);
        styleContexts = new StyleContexts(getFilesDir());
        localModels = new LocalModelSettings(settings, this);
        mainHandler = new Handler(Looper.getMainLooper());

        bindViews();
        setupProviderDropdown();
        setupPromptDropdown();
        setupStyleSection();
        setupEnableSwitch();
        setupActions();
    }

    private void applyInsets() {
        SystemBars.pad(findViewById(R.id.post_process_root));
    }

    private void bindViews() {
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());
        switchEnabled = findViewById(R.id.switch_pp_enabled);
        switchVoiceEdit = findViewById(R.id.switch_pp_voice_edit);
        dropdownProvider = findViewById(R.id.dropdown_provider);
        dropdownPromptProfile = findViewById(R.id.dropdown_prompt_profile);
        btnPromptNew = findViewById(R.id.btn_prompt_new);
        btnPromptDelete = findViewById(R.id.btn_prompt_delete);
        btnAppProfileRules = findViewById(R.id.btn_app_profile_rules);
        layoutApiUrl = findViewById(R.id.layout_api_url);
        layoutApiKey = findViewById(R.id.layout_api_key);
        layoutModel = findViewById(R.id.layout_model);
        rowCloudModel = findViewById(R.id.row_cloud_model);
        layoutLocalModel = findViewById(R.id.layout_local_model);
        txtLocalModelSummary = findViewById(R.id.txt_local_model_summary);
        btnManageLocalModels = findViewById(R.id.btn_manage_local_models);
        toggleStyleContext = findViewById(R.id.toggle_style_context);
        txtStyleTitle = findViewById(R.id.txt_style_title);
        txtStyleDesc = findViewById(R.id.txt_style_desc);
        txtStyleApplies = findViewById(R.id.txt_style_applies);
        txtStyleExample = findViewById(R.id.txt_style_example);
        txtStyleActive = findViewById(R.id.txt_style_active);
        btnStyleUse = findViewById(R.id.btn_style_use);
        dropdownStyleProfile = findViewById(R.id.dropdown_style_profile);
        layoutPresetCards = findViewById(R.id.layout_preset_cards);
        editApiUrl = findViewById(R.id.edit_api_url);
        editApiKey = findViewById(R.id.edit_api_key);
        editModel = findViewById(R.id.edit_model);
        editPrompt = findViewById(R.id.edit_prompt);
        btnRefreshModels = findViewById(R.id.btn_refresh_models);
        btnSave = findViewById(R.id.btn_save);
        btnTestConnection = findViewById(R.id.btn_test_connection);
        btnManageLocalModels.setOnClickListener(v -> localModels.showModelsDialog());
    }

    private void setupProviderDropdown() {
        String[] labels = new String[SettingsManager.PROVIDERS.length];
        for (int i = 0; i < SettingsManager.PROVIDERS.length; i++) labels[i] = SettingsManager.PROVIDERS[i].label;
        dropdownProvider.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, labels));
        dropdownProvider.setOnItemClickListener((parent, view, position, id) -> {
            SettingsManager.Provider p = SettingsManager.PROVIDERS[position];
            selectedProviderId = p.id;
            updateProviderUi(p, true);
        });
    }

    private void setupPromptDropdown() {
        dropdownPromptProfile.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= promptProfileIds.size()) return;
            selectPrompt(promptProfileIds.get(position));
        });
        btnPromptNew.setOnClickListener(v -> createPromptProfile());
        btnPromptDelete.setOnClickListener(v -> deleteOrResetSelectedPrompt());
        btnAppProfileRules.setOnClickListener(v -> showAppRulesDialog());
    }

    private void setupStyleSection() {
        dropdownStyleProfile.setEnabled(false);
        toggleStyleContext.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            String context = contextForButtonId(checkedId);
            if (context == null || context.equals(selectedStyleContext)) return;
            selectedStyleContext = context;
            refreshStyleCard();
        });
        btnStyleUse.setOnClickListener(v -> toggleActiveStyleContext());
        dropdownStyleProfile.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= promptProfileIds.size()) return;
            final String profileId = promptProfileIds.get(position);
            final String context = selectedStyleContext;
            localModelExecutor.execute(() -> {
                final boolean saved = styleContexts.putRule(context, profileId);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (saved) {
                        styleRules.put(context, profileId);
                        refreshStyleCard();
                        UiNotify.shortToast(this, getString(
                                R.string.pp_style_saved_for, styleContextLabel(context)));
                    } else {
                        UiNotify.shortToast(this, R.string.pp_prompt_save_failed);
                        refreshStyleCard();
                    }
                });
            });
        });
    }

    private String contextForButtonId(int checkedId) {
        if (checkedId == R.id.btn_style_personal) return StyleContexts.PERSONAL;
        if (checkedId == R.id.btn_style_work) return StyleContexts.WORK;
        if (checkedId == R.id.btn_style_email) return StyleContexts.EMAIL;
        if (checkedId == R.id.btn_style_other) return StyleContexts.OTHER;
        return null;
    }

    private int buttonIdForContext(String context) {
        if (StyleContexts.WORK.equals(context)) return R.id.btn_style_work;
        if (StyleContexts.EMAIL.equals(context)) return R.id.btn_style_email;
        if (StyleContexts.OTHER.equals(context)) return R.id.btn_style_other;
        return R.id.btn_style_personal;
    }

    /**
     * Turns the selected tab's context on as the active dictation context,
     or off again when it is already active. Browsing tabs never changes
     the active context on its own; only this explicit action does.
     */
    private void toggleActiveStyleContext() {
        final String context = selectedStyleContext;
        final boolean turningOff = context.equals(activeStyleContext);
        btnStyleUse.setEnabled(false);
        localModelExecutor.execute(() -> {
            final boolean saved = turningOff
                    ? styleContexts.setActiveContext(null)
                    : styleContexts.setActiveContext(context);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnStyleUse.setEnabled(true);
                if (saved) {
                    activeStyleContext = turningOff ? null : context;
                    refreshStyleCard();
                    UiNotify.shortToast(this, turningOff
                            ? getString(R.string.pp_style_deactivated)
                            : getString(R.string.pp_style_activated_for,
                                    styleContextLabel(context)));
                } else {
                    UiNotify.shortToast(this, R.string.pp_prompt_save_failed);
                    refreshStyleCard();
                }
            });
        });
    }

    private String styleContextLabel(String context) {
        if (StyleContexts.WORK.equals(context)) return getString(R.string.pp_style_context_work);
        if (StyleContexts.EMAIL.equals(context)) return getString(R.string.pp_style_context_email);
        if (StyleContexts.OTHER.equals(context)) return getString(R.string.pp_style_context_other);
        return getString(R.string.pp_style_context_personal);
    }

    private int styleAppliesRes(String context) {
        if (StyleContexts.WORK.equals(context)) return R.string.pp_style_applies_work;
        if (StyleContexts.EMAIL.equals(context)) return R.string.pp_style_applies_email;
        if (StyleContexts.OTHER.equals(context)) return R.string.pp_style_applies_other;
        return R.string.pp_style_applies_personal;
    }

    private int styleDescRes(String profileId) {
        if (SettingsManager.PROMPT_FORMAL_ID.equals(profileId)) return R.string.pp_style_desc_formal;
        if (SettingsManager.PROMPT_CASUAL_ID.equals(profileId)) return R.string.pp_style_desc_casual;
        if (SettingsManager.PROMPT_VERY_CASUAL_ID.equals(profileId)) {
            return R.string.pp_style_desc_very_casual;
        }
        if (SettingsManager.PROMPT_DEFAULT_ID.equals(profileId)) return R.string.pp_style_desc_default;
        return R.string.pp_style_desc_custom;
    }

    private int styleExampleRes(String profileId) {
        if (SettingsManager.PROMPT_FORMAL_ID.equals(profileId)) {
            return R.string.pp_style_example_formal;
        }
        if (SettingsManager.PROMPT_CASUAL_ID.equals(profileId)) {
            return R.string.pp_style_example_casual;
        }
        if (SettingsManager.PROMPT_VERY_CASUAL_ID.equals(profileId)) {
            return R.string.pp_style_example_very_casual;
        }
        return R.string.pp_style_example_default;
    }

    private void refreshStyleCard() {
        if (txtStyleTitle == null || promptProfileIds.isEmpty()) return;
        String resolvedId = StyleContexts.resolveProfileId(styleRules, selectedStyleContext,
                selectedPromptId, new HashSet<>(promptProfileIds));
        txtStyleTitle.setText(promptLabel(resolvedId));
        txtStyleDesc.setText(styleDescRes(resolvedId));
        txtStyleApplies.setText(styleAppliesRes(selectedStyleContext));
        txtStyleExample.setText(styleExampleRes(resolvedId));
        if (activeStyleContext == null) {
            txtStyleActive.setText(R.string.pp_style_active_none);
            btnStyleUse.setText(R.string.pp_style_use_context);
        } else {
            txtStyleActive.setText(getString(R.string.pp_style_active_for,
                    styleContextLabel(activeStyleContext)));
            btnStyleUse.setText(activeStyleContext.equals(selectedStyleContext)
                    ? R.string.pp_style_stop_using_context
                    : R.string.pp_style_use_context);
        }
        dropdownStyleProfile.setText(promptLabel(resolvedId), false);
        dropdownStyleProfile.setEnabled(true);
    }

    /**
     * One radio card per prompt profile (built-ins first, then the user's
     * own prompts), each with its name, short description and the same
     * example sentence formatted in that style — the Wispr Flow Personal
     * Style screen, adapted. Tapping a card selects that profile exactly
     * like the dropdown does; saving still happens with the Save button.
     */
    private void rebuildPresetCards() {
        if (layoutPresetCards == null) return;
        layoutPresetCards.removeAllViews();
        if (promptProfileIds.isEmpty()) return;
        LayoutInflater inflater = LayoutInflater.from(this);
        float density = getResources().getDisplayMetrics().density;
        for (String id : promptProfileIds) {
            final String profileId = id;
            View cardView = inflater.inflate(R.layout.item_preset_card, layoutPresetCards, false);
            MaterialCardView card = (MaterialCardView) cardView;
            boolean selected = profileId.equals(selectedPromptId);
            card.setStrokeWidth((int) (density * (selected ? 2 : 1) + 0.5f));
            card.setContentDescription(promptLabel(profileId));
            ((TextView) cardView.findViewById(R.id.txt_preset_title))
                    .setText(promptLabel(profileId));
            ((TextView) cardView.findViewById(R.id.txt_preset_desc))
                    .setText(styleDescRes(profileId));
            ((TextView) cardView.findViewById(R.id.txt_preset_example))
                    .setText(styleExampleRes(profileId));
            ((RadioButton) cardView.findViewById(R.id.radio_preset_selected))
                    .setChecked(selected);
            cardView.setOnClickListener(v -> selectPrompt(profileId));
            layoutPresetCards.addView(cardView);
        }
    }

    private void rebuildStyleDropdown() {
        String[] labels = new String[promptProfileIds.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = promptLabel(promptProfileIds.get(i));
        dropdownStyleProfile.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, labels));
    }

    private void setupEnableSwitch() {
        switchEnabled.setEnabled(false);
        switchEnabled.setChecked(false);
        switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressEnableChecks) return;
            if (SettingsManager.PROVIDER_LOCAL_LLM.equals(selectedProviderId)) {
                layoutApiKey.setError(null);
                if (isChecked && !hasValidLocalModel) UiNotify.shortToast(this, R.string.pp_local_model_required);
                return;
            }
            if (isChecked) {
                String currentKey = editApiKey.getText().toString().trim();
                if (currentKey.isEmpty()) layoutApiKey.setError(getString(R.string.pp_api_key_required));
            } else if (!apiKeyUnreadable || !editApiKey.getText().toString().trim().isEmpty()) {
                layoutApiKey.setError(null);
            }
        });
    }

    private void setupActions() {
        btnRefreshModels.setOnClickListener(v -> fetchModels());
        btnSave.setOnClickListener(v -> saveAndClose());
        btnTestConnection.setOnClickListener(v -> testConnection(btnTestConnection));
        switchVoiceEdit.setEnabled(false);
        dropdownProvider.setEnabled(false);
        dropdownPromptProfile.setEnabled(false);
        btnPromptNew.setEnabled(false);
        btnPromptDelete.setEnabled(false);
        btnAppProfileRules.setEnabled(false);
        setActionsEnabled(false);
        loadInitialSettingsAsync();
    }

    private void loadInitialSettingsAsync() {
        localModelExecutor.execute(() -> {
            final String storedProviderId = settings.getProviderId();
            final String apiUrl = settings.getApiUrl();
            final String modelName = settings.getModelName();
            final boolean voiceEdit = settings.isVoiceEditEnabled();
            final String activeProfileId = settings.getActivePromptProfileId();
            final List<String> profileIds = settings.getPromptProfileIds();
            final Map<String, String> bodies = readPromptBodies(profileIds);
            final Map<String, String> rules = styleContexts.loadAll();
            final String activeContext = styleContexts.getActiveContext();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                SettingsManager.Provider current = SettingsManager.isProviderAvailable(storedProviderId)
                        ? SettingsManager.providerById(storedProviderId)
                        : SettingsManager.PROVIDERS[0];
                selectedProviderId = current.id;
                dropdownProvider.setText(current.label, false);
                dropdownProvider.setEnabled(true);
                switchVoiceEdit.setChecked(voiceEdit);
                switchVoiceEdit.setEnabled(true);
                editApiUrl.setText(apiUrl);
                editModel.setText(modelName);
                applyLoadedPrompts(profileIds, bodies, activeProfileId);
                styleRules.clear();
                if (rules != null) styleRules.putAll(rules);
                activeStyleContext = activeContext;
                if (activeContext != null && StyleContexts.isValidContext(activeContext)) {
                    selectedStyleContext = activeContext;
                    toggleStyleContext.check(buttonIdForContext(activeContext));
                }
                rebuildStyleDropdown();
                refreshStyleCard();
                dropdownPromptProfile.setEnabled(true);
                btnPromptNew.setEnabled(true);
                btnPromptDelete.setEnabled(true);
                btnAppProfileRules.setEnabled(true);
                updateProviderUi(current, false);
                loadApiKeyAndState();
            });
        });
    }

    private Map<String, String> readPromptBodies(List<String> profileIds) {
        Map<String, String> bodies = new HashMap<>();
        for (String id : profileIds) bodies.put(id, settings.getPromptBody(id));
        return bodies;
    }

    private void loadApiKeyAndState() {
        setActionsEnabled(false);
        settings.readApiKey(mainHandler::post, read -> {
            if (isFinishing() || isDestroyed()) return;
            apiKeyUnreadable = (read.status() == ApiKeyRead.Status.UNREADABLE);
            if (read.status() == ApiKeyRead.Status.LOADED) {
                editApiKey.setText(read.key());
            } else {
                editApiKey.setText("");
            }
            settings.readPostProcessEnabled(mainHandler::post, enabled -> {
                if (isFinishing() || isDestroyed()) return;
                suppressEnableChecks = true;
                try {
                    switchEnabled.setChecked(enabled);
                } finally {
                    suppressEnableChecks = false;
                }
                switchEnabled.setEnabled(true);
                applyApiKeyErrorState();
                setActionsEnabled(true);
            });
        });
    }

    private void applyApiKeyErrorState() {
        if (SettingsManager.PROVIDER_LOCAL_LLM.equals(selectedProviderId)) {
            layoutApiKey.setError(null);
            return;
        }
        boolean needsKey = (switchEnabled.isChecked() || apiKeyUnreadable)
                && editApiKey.getText().toString().trim().isEmpty();
        layoutApiKey.setError(needsKey ? getString(R.string.pp_api_key_required) : null);
    }

    private void setActionsEnabled(boolean enabled) {
        if (btnSave != null) btnSave.setEnabled(enabled);
        if (btnTestConnection != null) btnTestConnection.setEnabled(enabled);
        if (btnRefreshModels != null) btnRefreshModels.setEnabled(enabled);
    }

    private String promptLabel(String id) {
        return settings.getPromptProfileLabel(id);
    }

    private void applyLoadedPrompts(List<String> profileIds,
                                    Map<String, String> bodies,
                                    String selectId) {
        storedPromptBodies.clear();
        if (bodies != null) storedPromptBodies.putAll(bodies);
        promptProfileIds.clear();
        if (profileIds != null) promptProfileIds.addAll(profileIds);
        if (promptProfileIds.isEmpty()) promptProfileIds.add(SettingsManager.PROMPT_DEFAULT_ID);

        String[] labels = new String[promptProfileIds.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = promptLabel(promptProfileIds.get(i));
        dropdownPromptProfile.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, labels));

        selectedPromptId = promptProfileIds.contains(selectId)
                ? selectId : SettingsManager.PROMPT_DEFAULT_ID;
        dropdownPromptProfile.setText(promptLabel(selectedPromptId), false);
        editPrompt.setText(promptBodyFor(selectedPromptId));
        updatePromptActions();
        rebuildStyleDropdown();
        rebuildPresetCards();
        refreshStyleCard();
    }

    private void selectPrompt(String id) {
        if (id == null || id.equals(selectedPromptId)) return;
        stashPromptDraft();
        selectedPromptId = id;
        dropdownPromptProfile.setText(promptLabel(id), false);
        editPrompt.setText(promptBodyFor(id));
        updatePromptActions();
        rebuildPresetCards();
        refreshStyleCard();
    }

    private String promptBodyFor(String id) {
        String draft = draftPromptBodies.get(id);
        if (draft != null) return draft;
        String stored = storedPromptBodies.get(id);
        return stored != null ? stored : settings.getDefaultPrompt();
    }

    private void stashPromptDraft() {
        if (selectedPromptId == null) return;
        String body = editPrompt.getText().toString();
        String stored = storedPromptBodies.get(selectedPromptId);
        String baseline = stored != null ? stored : settings.getDefaultPrompt();
        if (body.equals(baseline)) {
            draftPromptBodies.remove(selectedPromptId);
        } else if (body.trim().isEmpty()
                && !PromptProfiles.isBuiltInId(selectedPromptId)) {
            draftPromptBodies.remove(selectedPromptId);
        } else {
            draftPromptBodies.put(selectedPromptId, body);
        }
    }

    private void updatePromptActions() {
        boolean isBuiltIn = PromptProfiles.isBuiltInId(selectedPromptId);
        btnPromptDelete.setText(isBuiltIn
                ? R.string.pp_prompt_reset : R.string.pp_prompt_delete);
    }

    private void createPromptProfile() {
        EditText input = new EditText(this);
        input.setHint(R.string.pp_prompt_name_hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(this);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_prompt_new_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_new, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    String name = PromptProfiles.sanitizeName(input.getText().toString());
                    if (name == null) {
                        UiNotify.shortToast(this, R.string.pp_prompt_name_required);
                        return;
                    }
                    stashPromptDraft();

                    String body = editPrompt.getText().toString();
                    if (body.trim().isEmpty()) body = settings.getDefaultPrompt();
                    final String finalBody = body;
                    runPromptMutation(btnPromptNew, null,
                            R.string.pp_prompt_create_failed, R.string.pp_prompt_created,
                            () -> {
                                final String created = settings.createPromptProfile(name, finalBody);
                                if (created != null) settings.setActivePromptProfileId(created);
                                return created;
                            });
                })
                .show();
    }

    private void deleteOrResetSelectedPrompt() {
        final String id = selectedPromptId;
        if (PromptProfiles.isBuiltInId(id)) {
            resetBuiltInPrompt(id);
        } else {
            deletePromptProfile(id);
        }
    }

    private void resetBuiltInPrompt(final String id) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_prompt_reset_title)
                .setMessage(getString(R.string.pp_prompt_reset_message, promptLabel(id)))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_reset, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;

                    runPromptMutation(btnPromptDelete, id, 0, R.string.pp_prompt_reset_done, () -> {
                        settings.savePromptBody(id, "");
                        settings.setActivePromptProfileId(id);
                        return id;
                    });
                })
                .show();
    }

    private void deletePromptProfile(final String id) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_prompt_delete_title)
                .setMessage(getString(R.string.pp_prompt_delete_message, id))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_delete, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    runPromptMutation(btnPromptDelete, id,
                            R.string.pp_prompt_delete_failed, R.string.pp_prompt_deleted, () -> {
                                if (!settings.deletePromptProfile(id)) return null;
                                settings.setActivePromptProfileId(SettingsManager.PROMPT_DEFAULT_ID);
                                return SettingsManager.PROMPT_DEFAULT_ID;
                            });
                })
                .show();
    }

    private void runPromptMutation(Button button, String removeDraftId, int failMsg, int successMsg,
                                   java.util.function.Supplier<String> mutation) {
        button.setEnabled(false);
        localModelExecutor.execute(() -> {
            final String selected = mutation.get();
            final List<String> refreshedIds;
            final Map<String, String> refreshedBodies;
            if (selected != null) {
                refreshedIds = settings.getPromptProfileIds();
                refreshedBodies = readPromptBodies(refreshedIds);
            } else {
                refreshedIds = null;
                refreshedBodies = null;
            }
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                button.setEnabled(true);
                if (selected == null) {
                    if (failMsg != 0) UiNotify.longToast(this, failMsg);
                    return;
                }
                if (removeDraftId != null) draftPromptBodies.remove(removeDraftId);
                applyLoadedPrompts(refreshedIds, refreshedBodies, selected);
                UiNotify.shortToast(this, successMsg);
            });
        });
    }

    private void showAppRulesDialog() {
        localModelExecutor.execute(() -> {
            final Map<String, String> rules = settings.getAppProfileRules().loadAll();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.pp_app_rules_title)
                        .setPositiveButton(R.string.pp_app_rules_add, (dialog, which) -> {
                            if (isFinishing() || isDestroyed()) return;
                            showAddAppRuleDialog();
                        })
                        .setNegativeButton(android.R.string.ok, null);

                if (rules.isEmpty()) {
                    builder.setMessage(R.string.pp_app_rules_empty);
                } else {
                    final String[] packages = new String[rules.size()];
                    final CharSequence[] items = new CharSequence[rules.size()];
                    int i = 0;
                    for (Map.Entry<String, String> entry : rules.entrySet()) {
                        packages[i] = entry.getKey();
                        items[i] = entry.getKey() + " \u2192 " + promptLabel(entry.getValue());
                        i++;
                    }
                    builder.setItems(items, (dialog, which) -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (which >= 0 && which < packages.length) confirmDeleteAppRule(packages[which]);
                    });
                }
                builder.show();
            });
        });
    }

    private void confirmDeleteAppRule(final String appPackage) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_app_rule_delete_title)
                .setMessage(getString(R.string.pp_app_rule_delete_message, appPackage))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_delete, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    localModelExecutor.execute(() -> {
                        settings.getAppProfileRules().removeRule(appPackage);
                        mainHandler.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            UiNotify.shortToast(this, R.string.pp_app_rule_deleted);
                            showAppRulesDialog();
                        });
                    });
                })
                .show();
    }

    private void showAddAppRuleDialog() {
        final List<String> availableIds = new ArrayList<>(promptProfileIds);
        if (availableIds.isEmpty()) availableIds.add(SettingsManager.PROMPT_DEFAULT_ID);

        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        int gap = (int) (12 * getResources().getDisplayMetrics().density);
        int minTarget = getResources().getDimensionPixelSize(R.dimen.min_touch_target);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(padding, gap, padding, 0);
        AutoCompleteTextView pkgInput = newPackageInput(minTarget);
        container.addView(pkgInput, matchParentWrap());
        Spinner profileSpinner = newProfileSpinner(availableIds, minTarget);
        LinearLayout.LayoutParams spinnerLp = matchParentWrap();
        spinnerLp.topMargin = gap;
        container.addView(profileSpinner, spinnerLp);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_app_rule_add_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_save,
                        (dialog, which) -> saveAppRule(pkgInput, profileSpinner, availableIds))
                .show();
    }

    private AutoCompleteTextView newPackageInput(int minTarget) {
        AutoCompleteTextView pkgInput = new AutoCompleteTextView(this);
        pkgInput.setHint(R.string.pp_app_rule_package_hint);
        pkgInput.setSingleLine(true);
        pkgInput.setMinHeight(minTarget);
        pkgInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        pkgInput.setThreshold(1);
        pkgInput.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, COMMON_APP_PACKAGES));
        return pkgInput;
    }

    private Spinner newProfileSpinner(List<String> availableIds, int minTarget) {
        String[] labels = new String[availableIds.size()];
        for (int i = 0; i < availableIds.size(); i++) labels[i] = promptLabel(availableIds.get(i));
        Spinner profileSpinner = new Spinner(this);
        profileSpinner.setMinimumHeight(minTarget);
        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        profileSpinner.setAdapter(spinnerAdapter);
        return profileSpinner;
    }

    private LinearLayout.LayoutParams matchParentWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void saveAppRule(AutoCompleteTextView pkgInput, Spinner profileSpinner,
                             List<String> availableIds) {
        if (isFinishing() || isDestroyed()) return;
        final String pkg = pkgInput.getText().toString().trim();
        if (!AppProfileRules.isValidPackageName(pkg)) {
            UiNotify.shortToast(this, R.string.pp_app_rule_invalid_package);
            return;
        }
        int pos = profileSpinner.getSelectedItemPosition();
        final String targetId = (pos >= 0 && pos < availableIds.size())
                ? availableIds.get(pos)
                : SettingsManager.PROMPT_DEFAULT_ID;
        localModelExecutor.execute(() -> {
            settings.getAppProfileRules().putRule(pkg, targetId);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                UiNotify.shortToast(this, R.string.pp_app_rule_saved);
                showAppRulesDialog();
            });
        });
    }

    private void updateProviderUi(SettingsManager.Provider p, boolean userInitiated) {
        boolean isLocalLlm = SettingsManager.PROVIDER_LOCAL_LLM.equals(p.id);
        boolean isCustom = !isLocalLlm && p.baseUrl == null;

        layoutLocalModel.setVisibility(isLocalLlm ? View.VISIBLE : View.GONE);
        layoutApiUrl.setVisibility(isCustom ? View.VISIBLE : View.GONE);
        layoutApiKey.setVisibility(isLocalLlm ? View.GONE : View.VISIBLE);
        rowCloudModel.setVisibility(isLocalLlm ? View.GONE : View.VISIBLE);
        layoutModel.setVisibility(isLocalLlm ? View.GONE : View.VISIBLE);
        btnRefreshModels.setVisibility(isLocalLlm ? View.GONE : View.VISIBLE);

        if (isLocalLlm) {
            layoutApiKey.setError(null);
            refreshLocalModelSummaryAsync();
            return;
        }
        applyApiKeyErrorState();

        if (p.defaultModel != null && !p.defaultModel.isEmpty()) {
            String currentModel = editModel.getText().toString().trim();
            boolean belongsToAnotherProvider = false;
            if (!currentModel.isEmpty()) {
                for (SettingsManager.Provider q : SettingsManager.PROVIDERS) {
                    if (!q.id.equals(p.id) && currentModel.equals(q.defaultModel)) {
                        belongsToAnotherProvider = true;
                        break;
                    }
                }
            }
            if (userInitiated) {
                editModel.setText(p.defaultModel);
            } else if (currentModel.isEmpty() || belongsToAnotherProvider) {
                editModel.setText(p.defaultModel);
            }
        }
    }

    private void refreshLocalModelSummaryAsync() {
        localModels.showSummaryAsync();
    }

    private void fetchModels() {
        persistSettings(saved -> requestModels());
    }

    private void requestModels() {
        btnRefreshModels.setEnabled(false);
        new PostProcessor(settings, mainHandler,
                () -> !isFinishing() && !isDestroyed(), this)
                .fetchModels(new PostProcessor.ModelsCallback() {
            @Override
            public void onSuccess(List<String> models) {
                btnRefreshModels.setEnabled(true);
                editModel.setAdapter(new ArrayAdapter<>(
                        PostProcessSettingsActivity.this,
                        android.R.layout.simple_list_item_1, models));
                UiNotify.shortToast(PostProcessSettingsActivity.this,
                getString(R.string.pp_models_loaded) + " (" + models.size() + ")");
                editModel.showDropDown();
            }

            @Override
            public void onError(String error) {
                btnRefreshModels.setEnabled(true);
                String detail = PostProcessor.MISSING_API_KEY_ERROR.equals(error)
                        ? getString(R.string.pp_api_key_required) : error;
                UiNotify.longToast(PostProcessSettingsActivity.this,
                getString(R.string.pp_models_error) + ": " + detail);
            }
        });
    }

    private void testConnection(Button button) {
        button.setEnabled(false);
        persistSettings(saved -> requestConnection(button));
    }

    private void requestConnection(Button button) {
        new PostProcessor(settings, mainHandler,
                () -> !isFinishing() && !isDestroyed(), this)
                .testConnection(new PostProcessor.PostProcessCallback() {
            @Override
            public void onSuccess(String refinedText) {
                button.setEnabled(true);
                UiNotify.longToast(PostProcessSettingsActivity.this, getString(R.string.pp_test_success));
            }

            @Override
            public void onError(String error) {
                button.setEnabled(true);
                String detail;
                if (PostProcessor.MISSING_API_KEY_ERROR.equals(error)) {
                    detail = getString(R.string.pp_api_key_required);
                } else if (PostProcessor.MISSING_LOCAL_MODEL_ERROR.equals(error)) {
                    detail = getString(R.string.pp_local_model_required);
                } else if (PostProcessor.LOCAL_ENGINE_UNAVAILABLE_ERROR.equals(error)) {
                    detail = getString(R.string.pp_local_engine_unavailable);
                } else if (PostProcessor.LOCAL_MODEL_TOO_LARGE_ERROR.equals(error)) {
                    detail = getString(R.string.pp_local_model_too_large_error);
                } else {
                    detail = error;
                }
                UiNotify.longToast(PostProcessSettingsActivity.this, getString(R.string.pp_test_error, detail));
            }
        });
    }

    private void saveAndClose() {
        persistSettings(saved -> {
            if (!saved) return;
            UiNotify.shortToast(this, R.string.pp_saved);
            finish();
        });
    }

    private interface PersistCallback {
        void onPersisted(boolean apiKeySaved);
    }

    private void persistSettings(PersistCallback afterPersist) {
        final boolean wasEnabled = settings.isPostProcessMarkerSet();
        final String providerToSave = selectedProviderId != null
                ? selectedProviderId : SettingsManager.PROVIDERS[0].id;
        final boolean isLocalLlm = SettingsManager.PROVIDER_LOCAL_LLM.equals(providerToSave);
        boolean nowEnabled = SettingsManager.resolveEnabledOnSave(
                providerToSave, switchEnabled.isChecked());
        final String apiKey = editApiKey.getText().toString().trim();
        if (!isLocalLlm && nowEnabled && apiKey.isEmpty()) {
            nowEnabled = false;
            switchEnabled.setChecked(false);
            layoutApiKey.setError(getString(R.string.pp_api_key_required));
            UiNotify.shortToast(this, R.string.pp_api_key_required);
        }
        final boolean requestedEnabled = nowEnabled;
        final String apiUrlToSave = editApiUrl.getText().toString().trim();
        final String modelToSave = editModel.getText().toString().trim();
        final boolean voiceEditToSave = switchVoiceEdit.isChecked();

        stashPromptDraft();
        final Map<String, String> draftsSnapshot = new HashMap<>(draftPromptBodies);
        final String promptIdToSave = selectedPromptId;

        setSaving(true);
        localModelExecutor.execute(() -> {
            settings.setProviderId(providerToSave);
            settings.setApiUrl(apiUrlToSave);
            settings.setModelName(modelToSave);
            settings.setVoiceEditEnabled(voiceEditToSave);
            PromptSave saved = saveDrafts(draftsSnapshot);
            settings.setActivePromptProfileId(promptIdToSave);
            if (isLocalLlm) {
                finishLocalLlmSave(wasEnabled, requestedEnabled, saved, afterPersist);
            } else {
                finishCloudSave(wasEnabled, requestedEnabled, apiKey, saved, afterPersist);
            }
        });
    }

    private static final class PromptSave {
        final List<String> keys = new ArrayList<>();
        final Map<String, String> bodies = new HashMap<>();
        boolean allSaved = true;
    }

    private PromptSave saveDrafts(Map<String, String> drafts) {
        PromptSave result = new PromptSave();
        for (Map.Entry<String, String> entry : drafts.entrySet()) {
            if (settings.savePromptBody(entry.getKey(), entry.getValue())) {
                result.keys.add(entry.getKey());
                result.bodies.put(entry.getKey(), settings.getPromptBody(entry.getKey()));
            } else {
                result.allSaved = false;
            }
        }
        return result;
    }

    private void finishLocalLlmSave(boolean wasEnabled, boolean requestedEnabled,
                                    PromptSave saved, PersistCallback afterPersist) {
        final boolean validModel = settings.getLocalLlmModelStore().hasValidActiveModel();
        final boolean nativeOk = LocalLlmBridge.isNativeAvailable();
        final boolean effectiveEnabled = requestedEnabled && validModel && nativeOk;
        settings.setPostProcessEnabled(effectiveEnabled);
        mainHandler.post(() -> {
            setSaving(false);
            if (isFinishing() || isDestroyed()) return;
            applySavedDrafts(saved);
            hasValidLocalModel = validModel;
            if (requestedEnabled && !effectiveEnabled) {
                suppressEnableChecks = true;
                try {
                    switchEnabled.setChecked(false);
                } finally {
                    suppressEnableChecks = false;
                }
                UiNotify.longToast(this, !validModel
                        ? R.string.pp_local_model_required : R.string.pp_local_engine_unavailable);
            }
            if (wasEnabled && !effectiveEnabled) cancelRunningPostProcess();
            if (afterPersist != null) afterPersist.onPersisted(true);
        });
    }

    private void finishCloudSave(boolean wasEnabled, boolean requestedEnabled, String apiKey,
                                 PromptSave saved, PersistCallback afterPersist) {
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            applySavedDrafts(saved);
            settings.setApiKey(apiKey, mainHandler::post, apiKeySaved -> {
                setSaving(false);
                if (isFinishing() || isDestroyed()) return;
                boolean effectiveEnabled = requestedEnabled && apiKeySaved;
                settings.setPostProcessEnabledAsync(effectiveEnabled);
                if (apiKeySaved) apiKeyUnreadable = false;
                layoutApiKey.setError(apiKey.isEmpty() && effectiveEnabled
                        ? getString(R.string.pp_api_key_required) : null);
                if (!apiKeySaved) {
                    switchEnabled.setChecked(false);
                    layoutApiKey.setError(getString(R.string.pp_api_key_save_failed));
                    UiNotify.longToast(this, R.string.pp_api_key_save_failed);
                }
                if (wasEnabled && !effectiveEnabled) cancelRunningPostProcess();
                if (afterPersist != null) afterPersist.onPersisted(apiKeySaved);
            });
        });
    }

    private void applySavedDrafts(PromptSave saved) {
        for (String key : saved.keys) draftPromptBodies.remove(key);
        storedPromptBodies.putAll(saved.bodies);
        if (!saved.allSaved) UiNotify.longToast(this, R.string.pp_prompt_save_failed);
    }

    private void cancelRunningPostProcess() {
        PostProcessor.cancelAll();
        Intent cancelIntent = new Intent(PostProcessor.CANCEL_ACTION);
        cancelIntent.setPackage(getPackageName());
        sendBroadcast(cancelIntent);
    }

    private void setSaving(boolean saving) {
        if (btnSave != null) btnSave.setEnabled(!saving);
    }
}
