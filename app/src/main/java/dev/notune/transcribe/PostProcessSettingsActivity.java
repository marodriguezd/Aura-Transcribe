package dev.notune.transcribe;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.format.Formatter;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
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

    private final ActivityResultLauncher<String[]> pickLocalModelLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    importLocalModelUri(uri);
                }
            });

    private final ExecutorService localModelExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "local-llm-models-io");
                t.setDaemon(true);
                return t;
            });
    private SettingsManager settings;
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
    private Button btnManageLocalModels;
    private EditText editApiUrl;
    private EditText editApiKey;
    private AutoCompleteTextView editModel;
    private EditText editPrompt;
    private Button btnRefreshModels;
    private Button btnSave;
    private Button btnTestConnection;
    private boolean hasValidLocalModel;
    private boolean apiKeyUnreadable;
    private Handler mainHandler;
    private String selectedProviderId;

    private final List<String> promptProfileIds = new ArrayList<>();
    private String selectedPromptId;

    private final Map<String, String> storedPromptBodies = new HashMap<>();

    private final Map<String, String> draftPromptBodies = new HashMap<>();
    private boolean suppressEnableChecks;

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

        View rootView = findViewById(R.id.post_process_root);
        if (rootView != null) {
            ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
                Insets insets = windowInsets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
                );
                v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
                return windowInsets;
            });
        }

        settings = new SettingsManager(this);
        mainHandler = new Handler(Looper.getMainLooper());

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) {
            toolbar.setNavigationOnClickListener(v -> finish());
        }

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
        editApiUrl = findViewById(R.id.edit_api_url);
        editApiKey = findViewById(R.id.edit_api_key);
        editModel = findViewById(R.id.edit_model);
        editPrompt = findViewById(R.id.edit_prompt);
        btnRefreshModels = findViewById(R.id.btn_refresh_models);
        btnManageLocalModels.setOnClickListener(v -> showLocalModelsDialog());
        String[] labels = new String[SettingsManager.PROVIDERS.length];
        for (int i = 0; i < SettingsManager.PROVIDERS.length; i++) {
            labels[i] = SettingsManager.PROVIDERS[i].label;
        }
        dropdownProvider.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, labels));

        dropdownProvider.setOnItemClickListener((parent, view, position, id) -> {
            SettingsManager.Provider p = SettingsManager.PROVIDERS[position];
            selectedProviderId = p.id;
            updateProviderUi(p, true);
        });

        dropdownPromptProfile.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= promptProfileIds.size()) return;
            selectPrompt(promptProfileIds.get(position));
        });
        btnPromptNew.setOnClickListener(v -> createPromptProfile());
        btnPromptDelete.setOnClickListener(v -> deleteOrResetSelectedPrompt());
        btnAppProfileRules.setOnClickListener(v -> showAppRulesDialog());

        switchEnabled.setEnabled(false);
        switchEnabled.setChecked(false);
        switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressEnableChecks) return;
            if (SettingsManager.PROVIDER_LOCAL_LLM.equals(selectedProviderId)) {
                layoutApiKey.setError(null);
                if (isChecked && !hasValidLocalModel) {
                    Toast.makeText(this, R.string.pp_local_model_required, Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if (isChecked) {
                String currentKey = editApiKey.getText().toString().trim();
                if (currentKey.isEmpty()) {
                    layoutApiKey.setError(getString(R.string.pp_api_key_required));
                }
            } else if (!apiKeyUnreadable || !editApiKey.getText().toString().trim().isEmpty()) {
                layoutApiKey.setError(null);
            }
        });

        btnRefreshModels.setOnClickListener(v -> fetchModels());

        btnSave = findViewById(R.id.btn_save);
        btnSave.setOnClickListener(v -> saveAndClose());

        btnTestConnection = findViewById(R.id.btn_test_connection);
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
        for (String id : profileIds) {
            bodies.put(id, settings.getPromptBody(id));
        }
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
        if (bodies != null) {
            storedPromptBodies.putAll(bodies);
        }
        promptProfileIds.clear();
        if (profileIds != null) {
            promptProfileIds.addAll(profileIds);
        }
        if (promptProfileIds.isEmpty()) {
            promptProfileIds.add(SettingsManager.PROMPT_DEFAULT_ID);
        }

        String[] labels = new String[promptProfileIds.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = promptLabel(promptProfileIds.get(i));
        }
        dropdownPromptProfile.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, labels));

        selectedPromptId = promptProfileIds.contains(selectId)
                ? selectId : SettingsManager.PROMPT_DEFAULT_ID;
        dropdownPromptProfile.setText(promptLabel(selectedPromptId), false);
        editPrompt.setText(promptBodyFor(selectedPromptId));
        updatePromptActions();
    }

    private void selectPrompt(String id) {
        if (id == null || id.equals(selectedPromptId)) return;
        stashPromptDraft();
        selectedPromptId = id;
        dropdownPromptProfile.setText(promptLabel(id), false);
        editPrompt.setText(promptBodyFor(id));
        updatePromptActions();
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
                        Toast.makeText(this, R.string.pp_prompt_name_required,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    stashPromptDraft();

                    String body = editPrompt.getText().toString();
                    if (body.trim().isEmpty()) body = settings.getDefaultPrompt();
                    final String finalBody = body;
                    btnPromptNew.setEnabled(false);
                    localModelExecutor.execute(() -> {
                        final String created = settings.createPromptProfile(name, finalBody);
                        final List<String> refreshedIds;
                        final Map<String, String> refreshedBodies;
                        if (created != null) {
                            settings.setActivePromptProfileId(created);
                            refreshedIds = settings.getPromptProfileIds();
                            refreshedBodies = readPromptBodies(refreshedIds);
                        } else {
                            refreshedIds = null;
                            refreshedBodies = null;
                        }
                        mainHandler.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            btnPromptNew.setEnabled(true);
                            if (created == null) {
                                Toast.makeText(this, R.string.pp_prompt_create_failed,
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            draftPromptBodies.remove(created);
                            applyLoadedPrompts(refreshedIds, refreshedBodies, created);
                            Toast.makeText(this, R.string.pp_prompt_created,
                                    Toast.LENGTH_SHORT).show();
                        });
                    });
                })
                .show();
    }

    private void deleteOrResetSelectedPrompt() {
        final String id = selectedPromptId;
        if (PromptProfiles.isBuiltInId(id)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.pp_prompt_reset_title)
                    .setMessage(getString(R.string.pp_prompt_reset_message, promptLabel(id)))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.pp_prompt_reset, (dialog, which) -> {
                        if (isFinishing() || isDestroyed()) return;

                        btnPromptDelete.setEnabled(false);
                        localModelExecutor.execute(() -> {
                            settings.savePromptBody(id, "");
                            settings.setActivePromptProfileId(id);
                            final List<String> refreshedIds = settings.getPromptProfileIds();
                            final Map<String, String> refreshedBodies = readPromptBodies(refreshedIds);
                            mainHandler.post(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                btnPromptDelete.setEnabled(true);
                                draftPromptBodies.remove(id);
                                applyLoadedPrompts(refreshedIds, refreshedBodies, id);
                                Toast.makeText(this, R.string.pp_prompt_reset_done,
                                        Toast.LENGTH_SHORT).show();
                            });
                        });
                    })
                    .show();
            return;
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_prompt_delete_title)
                .setMessage(getString(R.string.pp_prompt_delete_message, id))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_delete, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    btnPromptDelete.setEnabled(false);
                    localModelExecutor.execute(() -> {
                        final boolean deleted = settings.deletePromptProfile(id);
                        final List<String> refreshedIds;
                        final Map<String, String> refreshedBodies;
                        if (deleted) {
                            settings.setActivePromptProfileId(SettingsManager.PROMPT_DEFAULT_ID);
                            refreshedIds = settings.getPromptProfileIds();
                            refreshedBodies = readPromptBodies(refreshedIds);
                        } else {
                            refreshedIds = null;
                            refreshedBodies = null;
                        }
                        mainHandler.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            btnPromptDelete.setEnabled(true);
                            if (!deleted) {
                                Toast.makeText(this, R.string.pp_prompt_delete_failed,
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            draftPromptBodies.remove(id);
                            applyLoadedPrompts(refreshedIds, refreshedBodies,
                                    SettingsManager.PROMPT_DEFAULT_ID);
                            Toast.makeText(this, R.string.pp_prompt_deleted,
                                    Toast.LENGTH_SHORT).show();
                        });
                    });
                })
                .show();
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
                        if (which >= 0 && which < packages.length) {
                            confirmDeleteAppRule(packages[which]);
                        }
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
                            Toast.makeText(this, R.string.pp_app_rule_deleted,
                                    Toast.LENGTH_SHORT).show();
                            showAppRulesDialog();
                        });
                    });
                })
                .show();
    }

    private void showAddAppRuleDialog() {
        final List<String> availableIds = new ArrayList<>(promptProfileIds);
        if (availableIds.isEmpty()) {
            availableIds.add(SettingsManager.PROMPT_DEFAULT_ID);
        }
        String[] profileLabels = new String[availableIds.size()];
        for (int i = 0; i < availableIds.size(); i++) {
            profileLabels[i] = promptLabel(availableIds.get(i));
        }

        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        int gap = (int) (12 * getResources().getDisplayMetrics().density);
        int minTarget = getResources().getDimensionPixelSize(R.dimen.min_touch_target);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(padding, gap, padding, 0);

        AutoCompleteTextView pkgInput = new AutoCompleteTextView(this);
        pkgInput.setHint(R.string.pp_app_rule_package_hint);
        pkgInput.setSingleLine(true);
        pkgInput.setMinHeight(minTarget);
        pkgInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        pkgInput.setThreshold(1);
        pkgInput.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, COMMON_APP_PACKAGES));
        container.addView(pkgInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Spinner profileSpinner = new Spinner(this);
        profileSpinner.setMinimumHeight(minTarget);
        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, profileLabels);
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        profileSpinner.setAdapter(spinnerAdapter);
        LinearLayout.LayoutParams spinnerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spinnerLp.topMargin = gap;
        container.addView(profileSpinner, spinnerLp);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_app_rule_add_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_save, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    final String pkg = pkgInput.getText().toString().trim();
                    if (!AppProfileRules.isValidPackageName(pkg)) {
                        Toast.makeText(this, R.string.pp_app_rule_invalid_package,
                                Toast.LENGTH_SHORT).show();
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
                            Toast.makeText(this, R.string.pp_app_rule_saved,
                                    Toast.LENGTH_SHORT).show();
                            showAppRulesDialog();
                        });
                    });
                })
                .show();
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
        localModelExecutor.execute(() -> {
            LocalLlmModelStore store = settings.getLocalLlmModelStore();
            File active = store.resolveActiveModelFile();
            boolean valid = active != null;
            DeviceMemoryPolicy.RamTier tier = settings.getDeviceRamTier();
            String summary;
            if (valid) {
                DeviceMemoryPolicy.ModelFit fit =
                        DeviceMemoryPolicy.evaluateModelFit(tier, active.length());
                String base = getString(R.string.pp_local_model_label) + ": " + active.getName()
                        + " (" + Formatter.formatShortFileSize(this, active.length()) + ")";
                String fitNote = formatModelFitNote(fit);
                summary = fitNote.isEmpty() ? base : base + "\n" + fitNote;
            } else {
                summary = getString(R.string.pp_local_model_none);
            }
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                hasValidLocalModel = valid;
                txtLocalModelSummary.setText(summary);
            });
        });
    }

    private String formatModelFitNote(DeviceMemoryPolicy.ModelFit fit) {
        if (fit == DeviceMemoryPolicy.ModelFit.TIGHT_WARNING) {
            return getString(R.string.pp_local_model_fit_tight);
        }
        if (fit == DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
            return getString(R.string.pp_local_model_fit_too_large);
        }
        return "";
    }

    private void showLocalModelsDialog() {
        localModelExecutor.execute(() -> {
            LocalLlmModelStore store = settings.getLocalLlmModelStore();
            List<LocalLlmModelStore.ModelEntry> models = store.listModels();
            String activeName = store.getActiveModelName();
            DeviceMemoryPolicy.RamTier tier = settings.getDeviceRamTier();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.pp_local_models_title)
                        .setPositiveButton(R.string.pp_local_models_import, (d, w) -> {
                            if (isFinishing() || isDestroyed()) return;
                            pickLocalModelLauncher.launch(new String[]{"*/*"});
                        })
                        .setNeutralButton(R.string.pp_local_models_recommended, (d, w) -> {
                            if (isFinishing() || isDestroyed()) return;
                            showRecommendedLocalModelsDialog();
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
                                + Formatter.formatShortFileSize(this, entry.sizeBytes) + ")";
                        String fitNote = formatModelFitNote(
                                DeviceMemoryPolicy.evaluateModelFit(tier, entry.sizeBytes));
                        items[i] = fitNote.isEmpty() ? line : line + "\n" + fitNote;
                    }
                    builder.setItems(items, (d, which) -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (which >= 0 && which < models.size()) {
                            showLocalModelActionsDialog(models.get(which).name);
                        }
                    });
                }
                builder.show();
            });
        });
    }

    private void showLocalModelActionsDialog(final String fileName) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(fileName)
                .setPositiveButton(R.string.pp_local_model_use, (d, w) ->
                        localModelExecutor.execute(() -> {
                            settings.getLocalLlmModelStore().setActiveModel(fileName);
                            mainHandler.post(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                Toast.makeText(this,
                                        getString(R.string.pp_local_model_selected, fileName),
                                        Toast.LENGTH_SHORT).show();
                                refreshLocalModelSummaryAsync();
                            });
                        }))
                .setNegativeButton(R.string.pp_prompt_delete, (d, w) ->
                        confirmDeleteLocalModel(fileName))
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmDeleteLocalModel(final String fileName) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_local_model_delete_title)
                .setMessage(getString(R.string.pp_local_model_delete_message, fileName))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pp_prompt_delete, (d, w) ->
                        localModelExecutor.execute(() -> {
                            LocalLlmModelStore store = settings.getLocalLlmModelStore();
                            boolean wasActive = fileName.equals(store.getActiveModelName());
                            if (wasActive) {
                                LocalLlmBridge.unloadIfLoaded();
                            }
                            store.deleteModel(fileName);
                            mainHandler.post(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                Toast.makeText(this, R.string.pp_local_model_deleted,
                                        Toast.LENGTH_SHORT).show();
                                refreshLocalModelSummaryAsync();
                            });
                        }))
                .show();
    }

    private void showRecommendedLocalModelsDialog() {
        CharSequence[] items = new CharSequence[RECOMMENDED_LOCAL_MODELS.length];
        for (int i = 0; i < RECOMMENDED_LOCAL_MODELS.length; i++) {
            LocalModelLink link = RECOMMENDED_LOCAL_MODELS[i];
            items[i] = link.name + "\n" + getString(link.descRes);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_local_models_recommended_title)
                .setItems(items, (d, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (which >= 0 && which < RECOMMENDED_LOCAL_MODELS.length) {
                        Intent view = new Intent(Intent.ACTION_VIEW,
                                Uri.parse(RECOMMENDED_LOCAL_MODELS[which].url));
                        try {
                            startActivity(view);
                        } catch (android.content.ActivityNotFoundException e) {
                            Toast.makeText(this, R.string.models_no_browser,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void importLocalModelUri(final Uri uri) {
        btnManageLocalModels.setEnabled(false);

        localModelExecutor.execute(() -> {
            final String displayName = querySafDisplayName(uri);
            final long declaredSize = querySafFileSize(uri);
            if (!LocalLlmModelStore.isValidFileName(displayName)) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    btnManageLocalModels.setEnabled(true);
                    Toast.makeText(this,
                            getString(R.string.pp_local_model_import_failed,
                                    "invalid .gguf filename"),
                            Toast.LENGTH_LONG).show();
                });
                return;
            }
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this, R.string.pp_local_model_importing, Toast.LENGTH_SHORT).show();
            });
            ModelImportHelper.ImportResult result;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                LocalLlmModelStore store = settings.getLocalLlmModelStore();
                result = store.importFromStream(in, displayName, declaredSize, null);
                if (result.success) {
                    store.setActiveModel(displayName);
                }
            } catch (Exception e) {
                result = ModelImportHelper.ImportResult.error(
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
            final ModelImportHelper.ImportResult finalResult = result;
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnManageLocalModels.setEnabled(true);
                if (finalResult.success) {
                    Toast.makeText(this,
                            getString(R.string.pp_local_model_imported, displayName),
                            Toast.LENGTH_LONG).show();
                    refreshLocalModelSummaryAsync();
                } else {
                    String err = finalResult.errorMessage != null
                            ? finalResult.errorMessage : "unknown error";
                    Toast.makeText(this,
                            getString(R.string.pp_local_model_import_failed, err),
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private String querySafDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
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
        try (Cursor cursor = getContentResolver().query(
                uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return cursor.getLong(idx);
                }
            }
        } catch (Exception ignored) {
        }
        return -1L;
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
                Toast.makeText(PostProcessSettingsActivity.this,
                        getString(R.string.pp_models_loaded) + " (" + models.size() + ")",
                        Toast.LENGTH_SHORT).show();
                editModel.showDropDown();
            }

            @Override
            public void onError(String error) {
                btnRefreshModels.setEnabled(true);
                String detail = PostProcessor.MISSING_API_KEY_ERROR.equals(error)
                        ? getString(R.string.pp_api_key_required) : error;
                Toast.makeText(PostProcessSettingsActivity.this,
                        getString(R.string.pp_models_error) + ": " + detail,
                        Toast.LENGTH_LONG).show();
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
                Toast.makeText(PostProcessSettingsActivity.this,
                        getString(R.string.pp_test_success), Toast.LENGTH_LONG).show();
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
                Toast.makeText(PostProcessSettingsActivity.this,
                        getString(R.string.pp_test_error, detail), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void saveAndClose() {
        persistSettings(saved -> {
            if (!saved) return;
            Toast.makeText(this, R.string.pp_saved, Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, R.string.pp_api_key_required, Toast.LENGTH_SHORT).show();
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
            boolean promptsSaved = true;
            final List<String> savedDraftKeys = new ArrayList<>();
            final Map<String, String> updatedBodies = new HashMap<>();
            for (Map.Entry<String, String> entry : draftsSnapshot.entrySet()) {
                if (settings.savePromptBody(entry.getKey(), entry.getValue())) {
                    savedDraftKeys.add(entry.getKey());
                    updatedBodies.put(entry.getKey(), settings.getPromptBody(entry.getKey()));
                } else {
                    promptsSaved = false;
                }
            }
            settings.setActivePromptProfileId(promptIdToSave);
            final boolean allPromptsSaved = promptsSaved;

            if (isLocalLlm) {
                final boolean validModel = settings.getLocalLlmModelStore().hasValidActiveModel();
                final boolean nativeOk = LocalLlmBridge.isNativeAvailable();
                final boolean effectiveEnabled = requestedEnabled && validModel && nativeOk;
                settings.setPostProcessEnabled(effectiveEnabled);
                mainHandler.post(() -> {
                    setSaving(false);
                    if (isFinishing() || isDestroyed()) return;
                    for (String key : savedDraftKeys) {
                        draftPromptBodies.remove(key);
                    }
                    storedPromptBodies.putAll(updatedBodies);
                    if (!allPromptsSaved) {
                        Toast.makeText(this, R.string.pp_prompt_save_failed,
                                Toast.LENGTH_LONG).show();
                    }
                    hasValidLocalModel = validModel;
                    if (requestedEnabled && !effectiveEnabled) {
                        suppressEnableChecks = true;
                        try {
                            switchEnabled.setChecked(false);
                        } finally {
                            suppressEnableChecks = false;
                        }
                        Toast.makeText(this,
                                !validModel ? R.string.pp_local_model_required
                                        : R.string.pp_local_engine_unavailable,
                                Toast.LENGTH_LONG).show();
                    }
                    if (wasEnabled && !effectiveEnabled) {
                        PostProcessor.cancelAll();
                        Intent cancelIntent = new Intent(PostProcessor.CANCEL_ACTION);
                        cancelIntent.setPackage(getPackageName());
                        sendBroadcast(cancelIntent);
                    }
                    if (afterPersist != null) afterPersist.onPersisted(true);
                });
                return;
            }

            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                for (String key : savedDraftKeys) {
                    draftPromptBodies.remove(key);
                }
                storedPromptBodies.putAll(updatedBodies);
                if (!allPromptsSaved) {
                    Toast.makeText(this, R.string.pp_prompt_save_failed, Toast.LENGTH_LONG).show();
                }

                settings.setApiKey(apiKey, mainHandler::post, saved -> {
                    setSaving(false);
                    if (isFinishing() || isDestroyed()) return;
                    boolean effectiveEnabled = requestedEnabled && saved;
                    settings.setPostProcessEnabledAsync(effectiveEnabled);
                    if (saved) {
                        apiKeyUnreadable = false;
                    }

                    layoutApiKey.setError(apiKey.isEmpty() && effectiveEnabled
                            ? getString(R.string.pp_api_key_required) : null);
                    if (!saved) {
                        switchEnabled.setChecked(false);
                        layoutApiKey.setError(getString(R.string.pp_api_key_save_failed));
                        Toast.makeText(this, R.string.pp_api_key_save_failed,
                                Toast.LENGTH_LONG).show();
                    }

                    if (wasEnabled && !effectiveEnabled) {
                        PostProcessor.cancelAll();
                        Intent cancelIntent = new Intent(PostProcessor.CANCEL_ACTION);
                        cancelIntent.setPackage(getPackageName());
                        sendBroadcast(cancelIntent);
                    }

                    if (afterPersist != null) afterPersist.onPersisted(saved);
                });
            });
        });
    }

    private void setSaving(boolean saving) {
        if (btnSave != null) btnSave.setEnabled(!saving);
    }
}
