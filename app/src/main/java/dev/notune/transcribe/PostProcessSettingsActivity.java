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

/**
 * Settings screen for the AI post-processing layer (fork addition).
 * Lets the user toggle post-processing, pick a provider preset (Groq,
 * OpenAI, Cerebras, ... or Custom), and configure API key, model name and
 * the active prompt. The base-URL field is only shown for Custom; provider
 * presets carry their endpoint template.
 *
 * <p>The prompt is chosen from a list of <b>prompt profiles</b>: the built-in
 * default that ships with the app, the Formal, Casual and Very casual presets
 * (the same cleaning rules with lighter or heavier capitalization and
 * punctuation), plus any prompt the user creates here and can delete again.
 * Editing the text edits the selected profile; switching
 * profiles keeps the unsaved text of the one you leave, so no typing is lost
 * before the Save button persists everything.
 *
 * The model field is an editable dropdown: the refresh button next to it
 * calls the provider's /models endpoint with the current key and fills the
 * dropdown with the available model ids.
 */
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
                    "Qwen 2.5 0.5B Instruct (GGUF)",
                    R.string.pp_local_model_desc_qwen05b,
                    "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF"),
            new LocalModelLink(
                    "Qwen 2.5 1.5B Instruct (GGUF)",
                    R.string.pp_local_model_desc_qwen15b,
                    "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF"),
            new LocalModelLink(
                    "Qwen 2.5 3B Instruct (GGUF)",
                    R.string.pp_local_model_desc_qwen3b,
                    "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF"),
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

    /** True when the last ordered read reported an unreadable stored API key. */
    private boolean apiKeyUnreadable;

    /**
     * Main-thread delivery for the credential-write outcome and for the
     * provider network callbacks (both must touch views).
     */
    private Handler mainHandler;

    /** Provider id currently selected in the dropdown. */
    private String selectedProviderId;

    /**
     * Prompt profile ids in dropdown order: the built-in default first, then the
     * user's own prompts. Ids double as display names (a profile is a file named
     * after the prompt), so the position in this list is what maps a tap to an id.
     */
    private final List<String> promptProfileIds = new ArrayList<>();

    /** The prompt whose text the editor shows. */
    private String selectedPromptId;

    /**
     * Stored bodies loaded off the main thread, keyed by profile id, so
     * switching prompts or stashing drafts never performs disk I/O on the UI thread.
     */
    private final Map<String, String> storedPromptBodies = new HashMap<>();

    /**
     * Unsaved bodies keyed by profile id. Switching prompts stores the editor
     * text here and restores it when you come back, so browsing the list never
     * discards edits; the Save button is what writes them.
     */
    private final Map<String, String> draftPromptBodies = new HashMap<>();

    /**
     * Suppresses the enable-check listener while the screen sets the switch
     * programmatically (initial load, switching to a provider that cannot be
     * enabled). Without it the guard below would fire a toast for a change the
     * user did not make.
     */
    private boolean suppressEnableChecks;

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Cancel this screen's in-flight model-list fetch when it is destroyed
        // (owner-scoped, P0.1), so its UI callbacks cannot touch a torn-down
        // window (e.g. calling editModel.showDropDown() after the activity is
        // gone would throw WindowManager.BadTokenException). A dictation from
        // another surface is left untouched.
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

        // No waiting on the legacy→marker migration is needed: the migration
        // can no longer overwrite an existing marker (see
        // SettingsManager.writeMarkerIfAbsent), so the race this screen used to
        // guard against by blocking the UI thread is now impossible by
        // construction. This used to be App.awaitPostProcessMigration(), a
        // bounded main-thread wait.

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

        // Provider dropdown: maps display labels to stable provider ids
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

        // Prompt list: the built-in default plus the user's own prompts. A tap
        // only switches which body the editor shows; the Save button persists
        // the selection and every edited body (see persistSettings).
        dropdownPromptProfile.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= promptProfileIds.size()) return;
            selectPrompt(promptProfileIds.get(position));
        });
        btnPromptNew.setOnClickListener(v -> createPromptProfile());
        btnPromptDelete.setOnClickListener(v -> deleteOrResetSelectedPrompt());
        btnAppProfileRules.setOnClickListener(v -> showAppRulesDialog());

        // The switch starts off and disabled: the real state (marker AND a usable
        // credential, read on the credential lane) is applied by
        // loadApiKeyAndState() once that ordered read answers, so this screen never
        // derives it from credential I/O on the UI thread.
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

        // Load marker files and prompt profiles off the main thread first,
        // then perform the ordered credential read.
        switchVoiceEdit.setEnabled(false);
        dropdownProvider.setEnabled(false);
        dropdownPromptProfile.setEnabled(false);
        btnPromptNew.setEnabled(false);
        btnPromptDelete.setEnabled(false);
        btnAppProfileRules.setEnabled(false);
        setActionsEnabled(false);
        loadInitialSettingsAsync();
    }

    /** Loads all non-secret settings markers and prompt profiles off the main thread. */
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

    /**
     * Loads the saved credential and the AI-fix state through ordered reads on the
     * credential lane, then applies them on the main thread.
     *
     * <p>Why not read here: the key is encrypted with AndroidKeyStore, so the read
     * is file I/O plus a decrypt, and the lane is what orders it behind the
     * start-up legacy import (a key that lives only in the legacy prefs is
     * therefore found rather than reported missing) and behind any save or deletion
     * already queued.
     *
     * <p>Save, test and fetch stay disabled until the read has answered — they all
     * depend on it — and an unreadable store is reported distinctly from "nothing
     * configured": the field is left empty for re-entry rather than silently
     * pretending there is no credential.
     */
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

    /** Flags the key field when the switch is on or the stored key is unreadable. */
    private void applyApiKeyErrorState() {
        if (SettingsManager.PROVIDER_LOCAL_LLM.equals(selectedProviderId)) {
            layoutApiKey.setError(null);
            return;
        }
        boolean needsKey = (switchEnabled.isChecked() || apiKeyUnreadable)
                && editApiKey.getText().toString().trim().isEmpty();
        layoutApiKey.setError(needsKey ? getString(R.string.pp_api_key_required) : null);
    }

    /**
     * Save, test and fetch all read or depend on the credential, so they stay
     * disabled until the ordered read that loads it has answered.
     */
    private void setActionsEnabled(boolean enabled) {
        if (btnSave != null) btnSave.setEnabled(enabled);
        if (btnTestConnection != null) btnTestConnection.setEnabled(enabled);
        if (btnRefreshModels != null) btnRefreshModels.setEnabled(enabled);
    }

    // Prompt profiles: select, create, delete (or reset the built-in default)

    /** Label shown for a profile: localized for a shipped prompt, the name otherwise. */
    private String promptLabel(String id) {
        return settings.getPromptProfileLabel(id);
    }

    /**
     * Refills the prompt dropdown from an already-loaded profile snapshot and
     * shows {@code selectId} (the default when it no longer exists).
     */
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

    /** Switches the editor to another prompt, keeping the one you leave edited. */
    private void selectPrompt(String id) {
        if (id == null || id.equals(selectedPromptId)) return;
        stashPromptDraft();
        selectedPromptId = id;
        dropdownPromptProfile.setText(promptLabel(id), false);
        editPrompt.setText(promptBodyFor(id));
        updatePromptActions();
    }

    /**
     * The body to show for {@code id}: the unsaved draft first, then the body
     * read when the screen loaded (a preset's shipped text included).
     */
    private String promptBodyFor(String id) {
        String draft = draftPromptBodies.get(id);
        if (draft != null) return draft;
        String stored = storedPromptBodies.get(id);
        return stored != null ? stored : settings.getDefaultPrompt();
    }

    /**
     * Records the editor text as the draft of the selected prompt.
     *
     * <p>A user-created prompt is never stashed empty: an empty body would store
     * nothing and the profile would silently lose its text, so the stored body
     * wins instead. A shipped prompt is the exception — clearing it is a request
     * to go back to the text that ships with the app.
     */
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

    /**
     * "Delete" for a user prompt, "Restore default" for a shipped one: the
     * default and the presets cannot be removed, but an edit applied to them
     * can be discarded.
     */
    private void updatePromptActions() {
        boolean isBuiltIn = PromptProfiles.isBuiltInId(selectedPromptId);
        btnPromptDelete.setText(isBuiltIn
                ? R.string.pp_prompt_reset : R.string.pp_prompt_delete);
    }

    /** Creates a new prompt from the text currently in the editor. */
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
                    // The new prompt starts as a copy of what is on screen, which
                    // is what makes "duplicate and tweak" a two-tap operation. An
                    // empty editor would create nothing (the store refuses empty
                    // bodies), so it starts from the shipped prompt instead.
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

    /** Deletes the selected user prompt, or restores a shipped prompt. */
    private void deleteOrResetSelectedPrompt() {
        final String id = selectedPromptId;
        if (PromptProfiles.isBuiltInId(id)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.pp_prompt_reset_title)
                    .setMessage(getString(R.string.pp_prompt_reset_message, promptLabel(id)))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.pp_prompt_reset, (dialog, which) -> {
                        if (isFinishing() || isDestroyed()) return;
                        // Empty body = drop the override (and the legacy marker),
                        // so the shipped prompt applies again.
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

    /** Shows existing per-app prompt rules with tap-to-remove and an Add action. */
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

    /** Dialog to add or update a {@code packageName -> profileId} mapping. */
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

    /**
     * Shows/hides the base-URL field (Custom only) and, on user-initiated
     * provider switches, pre-fills the model field with the provider's
     * default model when the field is empty or still holds another
     * provider's default (avoids clobbering a hand-edited model).
     */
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

        // Keep the model field consistent with the selected provider.
        //  - userInitiated (provider switch): always adopt the new provider's
        //    default model. A stale model from the previous provider (e.g.
        //    "gpt-4o-mini" after switching OpenAI -> Groq, or any fetched
        //    model like "openai/gpt-oss-120b") is rejected by the new
        //    provider's API, silently defeating post-processing.
        //  - Initial load: only replace a clearly foreign default (another
        //    provider's known default model) or an empty field, so a model
        //    the user hand-typed/customised is preserved.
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
            // Fall through to null.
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
            // Unknown size.
        }
        return -1L;
    }

    /**
     * Fetches the /models list from the currently selected provider using
     * the values in the form (persisting them first, since PostProcessor
     * reads from SettingsManager), and fills the model dropdown.
     *
     * <p>The request only starts once the credential write has completed — not
     * merely been submitted — because the request reads the key back from
     * {@link SettingsManager}. As before, it proceeds even if that write failed:
     * the provider call then reports the missing key, which is the accurate
     * reason.
     */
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

    /** Persists the form, then probes the provider with the stored values. */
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

    /**
     * Save button: persists the form and closes the screen, but only once the
     * credential write has actually succeeded. A failed write is not reported as
     * a successful save, and the screen stays open so the user can retry (the
     * failure itself is already reported by {@link #persistSettings}).
     */
    private void saveAndClose() {
        persistSettings(saved -> {
            if (!saved) return;
            Toast.makeText(this, R.string.pp_saved, Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    /** Continuation of {@link #persistSettings}; receives the credential outcome. */
    private interface PersistCallback {
        void onPersisted(boolean apiKeySaved);
    }

    /**
     * Writes the form.
     *
     * <p>The non-secret settings are marker files and are written synchronously.
     * The API key is deliberately not: it is encrypted with an Android Keystore
     * key, and every credential mutation — including the start-up legacy import —
     * is serialized on {@link SettingsManager}'s credential lane, which must not
     * be entered from the main thread while a migration holds it. The write is
     * therefore submitted asynchronously; the save button is disabled until the
     * outcome arrives, and {@code afterPersist} runs only once the operation has
     * completed, with its durable result.
     */
    private void persistSettings(PersistCallback afterPersist) {
        // The cheap marker state (no credential I/O): it is what every surface
        // consults, and the only thing this needs to know is whether AI fix was on
        // before this save, so turning it off can cancel in-flight calls.
        final boolean wasEnabled = settings.isPostProcessMarkerSet();
        final String providerToSave = selectedProviderId != null
                ? selectedProviderId : SettingsManager.PROVIDERS[0].id;
        final boolean isLocalLlm = SettingsManager.PROVIDER_LOCAL_LLM.equals(providerToSave);
        // Never persist "AI fix is on" for a provider that cannot run. This is
        // the last line of defence: the switch is disabled in the UI, but the
        // marker file is what every surface actually consults, so the decision
        // lives in SettingsManager rather than in this screen's view state.
        boolean nowEnabled = SettingsManager.resolveEnabledOnSave(
                providerToSave, switchEnabled.isChecked());
        final String apiKey = editApiKey.getText().toString().trim();

        if (!isLocalLlm && nowEnabled && apiKey.isEmpty()) {
            nowEnabled = false;
            switchEnabled.setChecked(false);
            layoutApiKey.setError(getString(R.string.pp_api_key_required));
            Toast.makeText(this, R.string.pp_api_key_required, Toast.LENGTH_SHORT).show();
        }
        // The outcome callback runs later, so the validated decision is captured
        // now; only the credential/local-model result can still change it.
        final boolean requestedEnabled = nowEnabled;
        final String apiUrlToSave = editApiUrl.getText().toString().trim();
        final String modelToSave = editModel.getText().toString().trim();
        final boolean voiceEditToSave = switchVoiceEdit.isChecked();

        // Prompt profiles: record what the editor holds for the visible profile,
        // then snapshot every edited body plus the selection for off-main persistence.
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
                // Full-Local mode never touches SecureCredentialStore so any saved
                // encrypted Groq/OpenAI key stays intact for instant Hybrid switching.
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

                    // A failed write stored nothing (there is no plaintext fallback), so
                    // the feature must not claim to be enabled with a key that will not
                    // exist at request time. A previously stored credential, if any, is
                    // left untouched.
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

                    // If post-processing is no longer on, cancel any in-flight LLM calls
                    // in this process and broadcast to the IME component so it cancels its
                    // own calls immediately instead of waiting for them to time out.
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

    /**
     * Disables the save button while a credential write is queued or running, so
     * a second tap cannot submit a second mutation on top of the first.
     */
    private void setSaving(boolean saving) {
        if (btnSave != null) btnSave.setEnabled(!saving);
    }
}
