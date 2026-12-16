package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ModelsActivity extends AppCompatActivity
        implements LocalModelSettings.Host {
    private static final String TAG = "ModelsActivity";
    private static final long FREE_SPACE_MARGIN = 64L * 1024 * 1024;

    private final ActivityResultLauncher<String[]> pickModelLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                handleModelImportUri(uri);
            });

    static {
        NativeLibraries.ensureAsrLoaded(TAG, true);
    }

    /**
     * Display rows of the downloads dialog. The rows carry no URL: each
     * row names its {@link ModelDownloadCatalog} key explicitly in
     * {@code catalogKey} and the downloadable models resolve through
     * the catalog, which is the single source for URL, file name, size
     * and pinned SHA-256, so a row can never drift from what the in-app
     * download fetches and verifies — and renaming a display name can
     * no longer break the join in silence. Only the last row — the
     * Hugging Face organisation page, for models the catalog does not
     * carry — still opens the browser.
     */
    private static final class ModelLink {
        final String name;
        /** Catalog key of the model, or null for the browse row. */
        final String catalogKey;
        final int descRes;
        final String size;

        ModelLink(String name, String catalogKey, int descRes, String size) {
            this.name = name;
            this.catalogKey = catalogKey;
            this.descRes = descRes;
            this.size = size;
        }
    }

    private static final String BROWSE_URL = "https://huggingface.co/handy-computer";

    private static final ModelLink[] MODEL_LINKS = {
            new ModelLink("Parakeet TDT 110M", ModelLanguageGrades.PARAKEET_110M, R.string.model_desc_parakeet110m, "135 MB"),
            new ModelLink("Canary 180M Flash", ModelLanguageGrades.CANARY_180M, R.string.model_desc_canary_180m, "210 MB"),
            new ModelLink("SenseVoice Small", ModelLanguageGrades.SENSEVOICE, R.string.model_desc_sensevoice, "241 MB"),
            new ModelLink("Whisper Small", ModelLanguageGrades.WHISPER_SMALL, R.string.model_desc_whisper_small, "257 MB"),

            new ModelLink("Nemotron 3.5 Streaming 0.6B", ModelLanguageGrades.NEMOTRON, R.string.model_desc_nemotron, "496 MB"),
            new ModelLink("Parakeet TDT 0.6B v3 Q4", ModelLanguageGrades.PARAKEET_V3, R.string.model_desc_parakeet_v3_q8, "485 MB"),
            new ModelLink("Whisper Large-v3-Turbo", ModelLanguageGrades.WHISPER_TURBO, R.string.model_desc_whisper_turbo, "845 MB"),

            new ModelLink("Qwen3-ASR 0.6B", ModelLanguageGrades.QWEN3_ASR, R.string.model_desc_qwen3_asr, "850 MB"),
            new ModelLink("Cohere Transcribe 03-2026", ModelLanguageGrades.COHERE, R.string.model_desc_cohere_transcribe, "1.6 GB"),
            new ModelLink("huggingface.co/handy-computer", null, R.string.model_desc_browse, ""),
    };

    /**
     * One loose-model entry of the recommendations dialog. Model entries are keyed
     * by their {@link ModelLanguageGrades} key and resolved against
     * {@link #MODEL_LINKS} for name and size (and against
     * {@link ModelDownloadCatalog} for the download itself), so the
     * packs can never drift from the downloads table (the old pack
     * table duplicated two URLs by hand). The two surface picks come first
     * (bubble, then keyboard), then the size/accuracy packs, then the
     * post-processing shortcut, which is not a model at all and keeps
     * its own title/description instead of a link's.
     */
    private static final class RecommendedPack {
        final String modelKey;
        final int titleRes;
        final int descRes;
        final boolean isPostProcessSettings;

        RecommendedPack(String modelKey, int descRes) {
            this.modelKey = modelKey;
            this.titleRes = 0;
            this.descRes = descRes;
            this.isPostProcessSettings = false;
        }

        RecommendedPack(int titleRes, int descRes) {
            this.modelKey = null;
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.isPostProcessSettings = true;
        }
    }

    private static final RecommendedPack[] RECOMMENDED_PACKS = {
            new RecommendedPack(
                    ModelSurfaceRecommendation.BUBBLE_MODEL_KEY,
                    R.string.pack_bubble_desc
            ),
            new RecommendedPack(
                    ModelSurfaceRecommendation.KEYBOARD_MODEL_KEY,
                    R.string.pack_keyboard_desc
            ),
            new RecommendedPack(
                    ModelLanguageGrades.CANARY_180M,
                    R.string.pack_ultralight_desc
            ),
            new RecommendedPack(
                    ModelLanguageGrades.WHISPER_TURBO,
                    R.string.pack_multilingual_desc
            ),
            new RecommendedPack(
                    R.string.pack_pro_title,
                    R.string.pack_pro_desc
            )
    };

    private final Map<String, String> configCache = new HashMap<>();

    private LinearLayout modelList;
    private TextView statusText;
    private View importArea;
    private ProgressBar importBar;
    private TextView importText;
    private Button importButton;
    private Spinner languageSpinner;
    private View downloadArea;
    private ProgressBar downloadBar;
    private TextView downloadText;

    private ModelDownloadService.Status lastDownloadStatus = ModelDownloadService.Status.IDLE;

    private final NotificationPermissionFlow catalogDownloadPermission =
            new NotificationPermissionFlow();
    private final ActivityResultLauncher<String[]> downloadNotificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> {
                        Runnable start = catalogDownloadPermission.takePending();
                        if (start == null) return;
                        if (NotificationPermissionFlow.wasDenied(result)) {
                            snackbar(getString(R.string.debug_model_notification_denied));
                        }
                        start.run();
                    });

    private final NotificationPermissionFlow packDownloadPermission =
            new NotificationPermissionFlow();
    private final ActivityResultLauncher<String[]> packNotificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> {
                        Runnable start = packDownloadPermission.takePending();
                        if (start == null) return;
                        if (NotificationPermissionFlow.wasDenied(result)) {
                            snackbar(getString(R.string.debug_model_notification_denied));
                        }
                        start.run();
                    });

    private final ModelDownloadService.Listener downloadListener = this::applyDownloadSnapshot;

    // ------------------------------------------------ local LLM hosting
    //
    // The Models screen also hosts the local language-model management
    // (LocalModelSettings) since 1.2: it is a model, and this is where
    // users look for it. The post-processing screen keeps its own host
    // instance as the secondary access.

    private final ExecutorService llmIoExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "local-llm-models-io");
        t.setDaemon(true);
        return t;
    });
    private final Handler llmMainHandler = new Handler(Looper.getMainLooper());

    private final NotificationPermissionFlow llmDownloadPermission =
            new NotificationPermissionFlow();
    private final ActivityResultLauncher<String[]> llmNotificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> {
                        Runnable start = llmDownloadPermission.takePending();
                        if (start == null) return;
                        if (NotificationPermissionFlow.wasDenied(result)) {
                            snackbar(getString(R.string.debug_model_notification_denied));
                        }
                        start.run();
                    });

    private LocalModelSettings localModels;

    private final ActivityResultLauncher<String[]> pickLlmLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null && localModels != null) localModels.importUri(uri);
            });

    private TextView txtLlmSummary;
    private View btnManageLlm;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_models);

        SystemBars.pad(findViewById(R.id.models_root));

        modelList = findViewById(R.id.model_list);
        statusText = findViewById(R.id.txt_model_status);
        importArea = findViewById(R.id.import_area);
        importBar = findViewById(R.id.import_progress);
        importText = findViewById(R.id.txt_import);
        importButton = findViewById(R.id.btn_import);
        languageSpinner = findViewById(R.id.spinner_language);

        com.google.android.material.appbar.MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());

        importButton.setOnClickListener(v -> {
            pickModelLauncher.launch(new String[]{"*/*"});
        });

        downloadArea = findViewById(R.id.download_area);
        downloadBar = findViewById(R.id.download_progress);
        downloadText = findViewById(R.id.txt_download);
        findViewById(R.id.btn_download_cancel).setOnClickListener(
                v -> ModelDownloadService.cancelDownload(this));

        findViewById(R.id.btn_model_links).setOnClickListener(v -> showLinksDialog());
        View btnRecommendations = findViewById(R.id.btn_recommendations);
        if (btnRecommendations != null) {
            btnRecommendations.setOnClickListener(v -> showRecommendationsDialog());
        }

        localModels = new LocalModelSettings(new SettingsManager(this), this);
        txtLlmSummary = findViewById(R.id.txt_llm_summary);
        btnManageLlm = findViewById(R.id.btn_manage_llm);
        if (btnManageLlm != null) {
            btnManageLlm.setOnClickListener(v -> localModels.showModelsDialog());
        }

        loadConfigAndSetup();
    }

    @Override
    protected void onDestroy() {
        llmIoExecutor.shutdownNow();
        super.onDestroy();
    }

    private static final String[] CONFIG_KEYS = {
            MarkerStore.MODEL_LANGUAGE,
            MarkerStore.MODEL_TRANSLATE,
            MarkerStore.STREAM_CONTEXT_RIGHT,
            MarkerStore.MODEL_THREADS,
            MarkerStore.HARDWARE_BACKEND,
            MarkerStore.ACTIVE_MODEL,
            MarkerStore.CLOUD_ASR_ENGINE,
            MarkerStore.CLOUD_ASR_PROVIDER,
            MarkerStore.CLOUD_ASR_API_URL,
            MarkerStore.CLOUD_ASR_MODEL
    };

    /**
     * Reads this screen's marker config once on the shared marker-io lane
     * (the values used to be read, and fsynced, on the UI thread), then
     * sets the controls up on the UI thread. {@link #readConfig} serves
     * the loaded snapshot and {@link #writeConfig} keeps it current, so
     * the listeners below never touch the disk themselves.
     */
    private void loadConfigAndSetup() {
        MarkerIo.executor().execute(() -> {
            Map<String, String> snapshot = new HashMap<>();
            for (String key : CONFIG_KEYS) {
                snapshot.put(key, MarkerFileHelper.readString(this, key, ""));
            }
            // The engine implements only the CPU backend, and the
            // Models card now says so as plain text instead of offering
            // a selector that cannot change anything. The marker itself
            // is still normalized here because Rust reads it directly.
            if (!"cpu".equals(snapshot.get(MarkerStore.HARDWARE_BACKEND))) {
                MarkerFileHelper.writeString(this, MarkerStore.HARDWARE_BACKEND, "cpu");
                snapshot.put(MarkerStore.HARDWARE_BACKEND, "cpu");
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                configCache.putAll(snapshot);
                setupLanguageSpinner();
                setupThreadsSpinner();
                setupStreamLatencySpinner();
                setupCloudAsrControls();

                com.google.android.material.materialswitch.MaterialSwitch translateSwitch =
                        findViewById(R.id.switch_translate);
                translateSwitch.setChecked(!readConfig(MarkerStore.MODEL_TRANSLATE).isEmpty());
                translateSwitch.setOnCheckedChangeListener((btn, checked) -> {
                    writeConfig(MarkerStore.MODEL_TRANSLATE, checked ? "1" : "");
                    statusText.setText(getString(R.string.models_loading));
                    reloadModelNative(this);
                });

                refreshList();
            });
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        ModelDownloadService.addListener(downloadListener);
        // Re-apply the current state: a download may have started or
        // finished while this screen was not visible.
        ModelDownloadService.Snapshot snapshot = ModelDownloadService.snapshot();
        lastDownloadStatus = snapshot.status;
        if (isLlmSnapshot(snapshot)) {
            // A loose companion download belongs to the LLM section;
            // seed it silently, like the post-processing screen does.
            if (localModels != null) localModels.onDownloadState(snapshot, true);
        } else {
            applyDownloadSnapshot(snapshot);
        }
        if (snapshot.status == ModelDownloadService.Status.DONE) refreshList();
        if (localModels != null) localModels.showSummaryAsync();
    }

    /** A loose companion (LLM) download, not a pack and not an ASR model. */
    private static boolean isLlmSnapshot(ModelDownloadService.Snapshot snapshot) {
        return snapshot.kind == ModelDownloadService.Kind.LLM && snapshot.packTitle == null;
    }

    @Override
    protected void onStop() {
        ModelDownloadService.removeListener(downloadListener);
        super.onStop();
    }

    /**
     * Entry point of the in-app download for a catalog model, shared by
     * the downloads dialog and the recommended packs. Refuses honestly
     * when the file is already here or another download is running.
     */
    private void startCatalogDownload(ModelDownloadCatalog.Entry entry, String displayName) {
        File existing = new File(modelsDir(), entry.fileName);
        if (existing.isFile() && existing.length() == entry.sizeBytes) {
            snackbar(getString(R.string.model_download_already_have, displayName));
            refreshList();
            return;
        }
        // A file with the catalog's name but any other size is not the
        // catalog model: fall through and let the service download and
        // replace it — the same criterion the service itself applies,
        // instead of refusing with "already downloaded" forever.
        ModelDownloadService.Snapshot snapshot = ModelDownloadService.snapshot();
        if (snapshot.isActive()) {
            snackbar(getString(R.string.model_download_busy, snapshot.displayName));
            return;
        }
        catalogDownloadPermission.startOrRequest(this, downloadNotificationPermissionLauncher,
                () -> ModelDownloadService.startDownload(this, entry.key, displayName));
    }

    /** Renders the download service state; snackbars fire on transitions. */
    private void applyDownloadSnapshot(ModelDownloadService.Snapshot snapshot) {
        if (downloadArea == null) return;
        ModelDownloadService.Status previousStatus = lastDownloadStatus;
        if (isLlmSnapshot(snapshot)) {
            lastDownloadStatus = snapshot.status;
            if (localModels != null) localModels.onDownloadState(snapshot, false);
            return;
        }
        boolean transition = snapshot.status != previousStatus;
        lastDownloadStatus = snapshot.status;
        switch (snapshot.status) {
            case DOWNLOADING:
                downloadArea.setVisibility(View.VISIBLE);
                downloadBar.setIndeterminate(snapshot.percent < 0);
                downloadBar.setMax(100);
                if (snapshot.percent >= 0) downloadBar.setProgress(snapshot.percent);
                downloadText.setText(snapshot.percent >= 0
                        ? getString(R.string.model_download_progress,
                                snapshot.displayName, snapshot.percent)
                        : getString(R.string.model_download_downloading, snapshot.displayName));
                break;
            case VERIFYING:
                downloadArea.setVisibility(View.VISIBLE);
                downloadBar.setIndeterminate(true);
                downloadText.setText(
                        getString(R.string.model_download_verifying, snapshot.displayName));
                break;
            case DONE:
                downloadArea.setVisibility(View.GONE);
                if (transition) {
                    if (snapshot.packTitle != null) {
                        // A finished pack already activated its two
                        // pieces in the service; say so and reload.
                        snackbar(getString(R.string.pack_installed, snapshot.packTitle));
                        statusText.setText(getString(R.string.models_loading));
                        reloadModelNative(this);
                    } else {
                        snackbar(getString(R.string.model_download_done, snapshot.displayName));
                        if ((previousStatus == ModelDownloadService.Status.DOWNLOADING
                                || previousStatus == ModelDownloadService.Status.VERIFYING)
                                && snapshot.kind == ModelDownloadService.Kind.ASR) {
                            // A loose model install just finished in front
                            // of the user: when a cleanup model is already
                            // on the device, offer to switch refinement on
                            // (Wispr-parity Block 1). A DONE state that was
                            // already there on entry never reaches this —
                            // onStart pre-seeds the status, so no nag.
                            RefinementActivation.offerIfUseful(
                                    this, new SettingsManager(this),
                                    this::runOnUiThread, null);
                        }
                    }
                    refreshList();
                }
                break;
            case ERROR:
                downloadArea.setVisibility(View.GONE);
                if (transition) {
                    if (snapshot.packTitle != null
                            && snapshot.failure != ModelDownloadService.Failure.CHECKSUM) {
                        snackbar(getString(R.string.pack_install_failed, snapshot.packTitle));
                    } else {
                        snackbar(getString(snapshot.failure == ModelDownloadService.Failure.CHECKSUM
                                        ? R.string.model_download_checksum_failed
                                        : snapshot.failure == ModelDownloadService.Failure.SPACE
                                                ? R.string.model_download_no_space
                                                : R.string.model_download_failed,
                                snapshot.displayName));
                    }
                }
                break;
            case CANCELLED:
                downloadArea.setVisibility(View.GONE);
                if (transition) {
                    snackbar(getString(R.string.model_download_cancelled, snapshot.displayName));
                }
                break;
            case IDLE:
            default:
                downloadArea.setVisibility(View.GONE);
                break;
        }
    }

    private static final String[] LANGUAGE_TAGS = {
            "", "bg-BG", "hr-HR", "cs-CZ", "da-DK", "nl-NL", "en-US", "en-GB",
            "et-EE", "fi-FI", "fr-FR", "de-DE", "el-GR", "hu-HU", "it-IT",
            "lv-LV", "lt-LT", "mt-MT", "pl-PL", "pt-PT", "pt-BR", "ro-RO",
            "ru-RU", "sk-SK", "sl-SI", "es-ES", "sv-SE", "uk-UA",
            "ar-SA", "zh-CN", "hi-IN", "ja-JP", "ko-KR", "tr-TR",
    };

    private void setupLanguageSpinner() {
        String stored = readConfig(MarkerStore.MODEL_LANGUAGE);

        if (stored.isEmpty() || stored.equalsIgnoreCase("auto")) stored = "";

        List<String> tags = new ArrayList<>(Arrays.asList(LANGUAGE_TAGS));

        if (!stored.isEmpty() && !tags.contains(stored)) tags.add(stored);

        List<String> labels = new ArrayList<>(tags.size());
        for (String tag : tags) {
            labels.add(tag.isEmpty()
                    ? getString(R.string.models_language_auto)
                    : Locale.forLanguageTag(tag).getDisplayName() + " (" + tag + ")");
        }

        languageSpinner.setAdapter(spinnerAdapter(labels));
        languageSpinner.setSelection(Math.max(0, tags.indexOf(stored)), false);
        languageSpinner.setOnItemSelectedListener(new OnChoiceSelected() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String tag = tags.get(position);
                String current = readConfig(MarkerStore.MODEL_LANGUAGE);
                if (current.equalsIgnoreCase("auto")) current = "";
                if (tag.equals(current)) return;
                writeConfig(MarkerStore.MODEL_LANGUAGE, tag.isEmpty() ? "auto" : tag);
                if (tag.isEmpty()) writeConfig(MarkerStore.DEVICE_LANGUAGE, deviceLanguageTag());
                snackbar(getString(R.string.models_language_saved));
                reloadAfterConfigChange();
            }
        });
    }

    private abstract static class OnChoiceSelected implements AdapterView.OnItemSelectedListener {
        @Override
        public void onNothingSelected(AdapterView<?> parent) {
        }
    }

    private ArrayAdapter<String> spinnerAdapter(List<String> labels) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private void reloadAfterConfigChange() {
        statusText.setText(getString(R.string.models_loading));
        reloadModelNative(this);
    }

    private static String deviceLanguageTag() {
        return Locale.getDefault().toLanguageTag();
    }

    private void setupStreamLatencySpinner() {
        Spinner spinner = findViewById(R.id.spinner_stream_latency);

        String stored = readConfig(MarkerStore.STREAM_CONTEXT_RIGHT);
        if (stored.isEmpty()) stored = "13";

        List<String> values = new ArrayList<>(Arrays.asList("13", "6", "1", "0"));
        int[] labelRes = {
                R.string.models_stream_latency_balanced,
                R.string.models_stream_latency_fast,
                R.string.models_stream_latency_faster,
                R.string.models_stream_latency_lowest,
        };

        List<String> labels = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) labels.add(getString(labelRes[i]));

        spinner.setAdapter(spinnerAdapter(labels));
        spinner.setSelection(Math.max(0, values.indexOf(stored)), false);
        spinner.setOnItemSelectedListener(new OnChoiceSelected() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String value = values.get(position);
                String current = readConfig(MarkerStore.STREAM_CONTEXT_RIGHT);
                if (current.isEmpty()) current = "13";
                if (value.equals(current)) return;
                writeConfig(MarkerStore.STREAM_CONTEXT_RIGHT, value);
                reloadAfterConfigChange();
            }
        });
    }

    private void setupThreadsSpinner() {
        Spinner spinner = findViewById(R.id.spinner_threads);
        String stored = readConfig(MarkerStore.MODEL_THREADS);

        List<String> values = new ArrayList<>(
                Arrays.asList("", "1", "2", "3", "4", "5", "6", "8"));
        if (!stored.isEmpty() && !values.contains(stored)) values.add(stored);

        List<String> labels = new ArrayList<>(values.size());
        for (String v : values) labels.add(v.isEmpty() ? getString(R.string.models_threads_auto) : v);

        spinner.setAdapter(spinnerAdapter(labels));
        spinner.setSelection(Math.max(0, values.indexOf(stored)), false);
        spinner.setOnItemSelectedListener(new OnChoiceSelected() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String value = values.get(position);
                if (value.equals(readConfig(MarkerStore.MODEL_THREADS))) return;
                writeConfig(MarkerStore.MODEL_THREADS, value);
                reloadAfterConfigChange();
            }
        });
    }

    /**
     * Wires the optional cloud transcription (BYOK) card. This screen is
     * its home because it is a transcription-engine choice, next to the
     * on-device model it replaces for the surfaces that support it. The
     * engine spinner takes effect immediately (through the marker-io
     * lane, like every other control here); provider, endpoint, model
     * and API key are staged in the fields and persisted by the Save
     * button, the key through the encrypted credential lane. Local is
     * the default: the engine marker stays empty unless the user picks
     * cloud here, and the disclosure line above the spinner states
     * plainly that cloud sends audio off the device.
     */
    private void setupCloudAsrControls() {
        Spinner engineSpinner = findViewById(R.id.spinner_cloud_engine);
        if (engineSpinner == null) return;
        // The cloud engine's only consumer is file transcription: link
        // straight to it from the card that configures it.
        View openFile = findViewById(R.id.btn_cloud_open_file);
        if (openFile != null) {
            openFile.setOnClickListener(v ->
                    startActivity(new Intent(this, TranscribeFileActivity.class)));
        }
        View cloudArea = findViewById(R.id.cloud_asr_area);
        Spinner providerSpinner = findViewById(R.id.spinner_cloud_provider);
        TextInputLayout urlLayout = findViewById(R.id.layout_cloud_api_url);
        TextInputEditText urlEdit = findViewById(R.id.edit_cloud_api_url);
        TextInputEditText modelEdit = findViewById(R.id.edit_cloud_model);
        TextInputLayout keyLayout = findViewById(R.id.layout_cloud_api_key);
        TextInputEditText keyEdit = findViewById(R.id.edit_cloud_api_key);

        List<String> engineLabels = new ArrayList<>(Arrays.asList(
                getString(R.string.models_cloud_asr_engine_local),
                getString(R.string.models_cloud_asr_engine_cloud)));
        engineSpinner.setAdapter(spinnerAdapter(engineLabels));
        boolean cloud = SettingsManager.CLOUD_ASR_ENGINE_CLOUD.equals(
                readConfig(MarkerStore.CLOUD_ASR_ENGINE));
        engineSpinner.setSelection(cloud ? 1 : 0, false);
        cloudArea.setVisibility(cloud ? View.VISIBLE : View.GONE);
        engineSpinner.setOnItemSelectedListener(new OnChoiceSelected() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                boolean wantCloud = position == 1;
                boolean isCloud = SettingsManager.CLOUD_ASR_ENGINE_CLOUD.equals(
                        readConfig(MarkerStore.CLOUD_ASR_ENGINE));
                cloudArea.setVisibility(wantCloud ? View.VISIBLE : View.GONE);
                if (wantCloud == isCloud) return;
                writeConfig(MarkerStore.CLOUD_ASR_ENGINE,
                        wantCloud ? SettingsManager.CLOUD_ASR_ENGINE_CLOUD : "");
            }
        });

        List<String> providerIds = new ArrayList<>();
        List<String> providerLabels = new ArrayList<>();
        for (CloudAsrProviders.Provider p : CloudAsrProviders.PROVIDERS) {
            providerIds.add(p.id);
            providerLabels.add(p.label);
        }
        providerSpinner.setAdapter(spinnerAdapter(providerLabels));
        String storedProvider = readConfig(MarkerStore.CLOUD_ASR_PROVIDER);
        if (storedProvider.isEmpty()) storedProvider = CloudAsrProviders.PROVIDER_OPENAI;
        int providerIndex = Math.max(0, providerIds.indexOf(storedProvider));
        providerSpinner.setSelection(providerIndex, false);
        applyCloudProviderVisibility(providerIds.get(providerIndex), urlLayout);
        providerSpinner.setOnItemSelectedListener(new OnChoiceSelected() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String providerId = providerIds.get(position);
                applyCloudProviderVisibility(providerId, urlLayout);
                // Stage the newly picked provider's default model when the
                // field is empty or still holds another provider's default.
                CloudAsrProviders.Provider provider =
                        CloudAsrProviders.providerById(providerId);
                String current = modelEdit.getText() != null
                        ? modelEdit.getText().toString().trim() : "";
                boolean holdsOtherDefault = false;
                for (CloudAsrProviders.Provider p : CloudAsrProviders.PROVIDERS) {
                    if (!p.id.equals(providerId) && p.defaultModel.equals(current)) {
                        holdsOtherDefault = true;
                    }
                }
                if (current.isEmpty() || holdsOtherDefault) {
                    modelEdit.setText(provider.defaultModel);
                }
            }
        });

        urlEdit.setText(readConfig(MarkerStore.CLOUD_ASR_API_URL));
        String storedModel = readConfig(MarkerStore.CLOUD_ASR_MODEL);
        modelEdit.setText(storedModel.isEmpty()
                ? CloudAsrProviders.providerById(providerIds.get(providerIndex)).defaultModel
                : storedModel);

        SettingsManager settings = new SettingsManager(this);
        settings.readCloudAsrApiKey(this::runOnUiThread, read -> {
            if (isFinishing() || isDestroyed()) return;
            // An unreadable stored key leaves the field empty: saving a
            // fresh key over it is the recovery, as in post-processing.
            keyEdit.setText(read.status() == ApiKeyRead.Status.LOADED ? read.key() : "");
        });

        findViewById(R.id.btn_cloud_save).setOnClickListener(v -> {
            int selected = providerSpinner.getSelectedItemPosition();
            String providerId = providerIds.get(Math.max(0, selected));
            String url = urlEdit.getText() != null ? urlEdit.getText().toString().trim() : "";
            String model = modelEdit.getText() != null
                    ? modelEdit.getText().toString().trim() : "";
            String key = keyEdit.getText() != null ? keyEdit.getText().toString().trim() : "";
            writeConfig(MarkerStore.CLOUD_ASR_PROVIDER, providerId);
            writeConfig(MarkerStore.CLOUD_ASR_API_URL, url);
            writeConfig(MarkerStore.CLOUD_ASR_MODEL, model);
            keyLayout.setError(key.isEmpty()
                    ? getString(R.string.models_cloud_asr_key_required) : null);
            settings.setCloudAsrApiKey(key, this::runOnUiThread, saved -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved) {
                    snackbar(getString(R.string.models_cloud_asr_saved));
                } else {
                    keyLayout.setError(getString(R.string.pp_api_key_save_failed));
                }
            });
        });
    }

    private void applyCloudProviderVisibility(String providerId, TextInputLayout urlLayout) {
        boolean custom = CloudAsrProviders.PROVIDER_CUSTOM.equals(providerId);
        urlLayout.setVisibility(custom ? View.VISIBLE : View.GONE);
    }

    private String currentLanguageTag() {
        String stored = readConfig(MarkerStore.MODEL_LANGUAGE);
        if (stored.isEmpty() || stored.equalsIgnoreCase("auto")) {
            return Locale.getDefault().toLanguageTag();
        }
        return stored;
    }

    private File modelsDir() {
        File dir = new File(getFilesDir(), "models");
        dir.mkdirs();
        return dir;
    }

    private String readConfig(String name) {
        String value = configCache.get(name);
        return value != null ? value : "";
    }

    private void writeConfig(String name, String value) {
        configCache.put(name, value);
        MarkerIo.writeStringAsync(this, name, value);
    }

    /**
     * Rebuilds the installed-model rows. The marker read, the directory
     * listing and the file sizes are gathered on the shared marker-io
     * lane; only the row views are built on the UI thread.
     */
    private void refreshList() {
        MarkerIo.executor().execute(() -> {
            String active = MarkerFileHelper.readString(this, MarkerStore.ACTIVE_MODEL, "");

            List<String> names = new ArrayList<>();
            Map<String, Long> sizes = new HashMap<>();
            File[] files = modelsDir().listFiles(
                    (dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".gguf"));
            if (files != null) {
                for (File f : files) {
                    names.add(f.getName());
                    sizes.put(f.getName(), f.length());
                }
            }
            names.sort(String.CASE_INSENSITIVE_ORDER);

            if (!active.isEmpty() && !names.contains(active)) {
                MarkerFileHelper.writeString(this, MarkerStore.ACTIVE_MODEL, "");
                active = "";
            }

            // Surface/device badges make changing models later as guided as
            // the first-run chooser: the rows say which model serves the
            // bubble, which serves the keyboard, and which one this phone
            // recommends. Computed once per refresh.
            String deviceKey = ModelRecommendation.modelKeyFor(
                    ModelRecommendation.recommendForDevice(this));

            // The active pack, when the running pair is one: the two
            // active pieces must be a pack's pair and the local provider
            // must be the selected stage — a pack is a pipeline
            // configuration, so a pair left behind by a provider switch
            // is a manual assembly, not the active pack.
            SettingsManager settings = new SettingsManager(this);
            String activeLlm = SettingsManager.PROVIDER_LOCAL_LLM.equals(
                    settings.getProviderId())
                    ? new LocalLlmModelStore(getFilesDir()).getActiveModelName() : "";
            ModelPacks.PackId activePackId = ModelPacks.activePack(
                    active, activeLlm, settings.getDeviceRamTier());

            final ModelPacks.PackId activePackFinal = activePackId;
            final String activeFinal = active;
            final List<String> namesFinal = names;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                configCache.put(MarkerStore.ACTIVE_MODEL, activeFinal);
                modelList.removeAllViews();
                // Only real files get a row. There is no built-in model: the
                // APK ships no GGUF (AGENTS.md §3), the first-run chooser says
                // so ("No model is included") and downloads the picked model
                // into this same directory, where it shows up as an ordinary
                // file row with its truthful badges. The old synthetic
                // "Included in the app" Nemotron row claimed possession of a
                // model that is not on the phone — and with an empty
                // active_model marker the engine's bundled-asset fallback has
                // nothing to load — so it is gone. An empty marker now checks
                // no row: no model is active until one is downloaded or
                // imported, which is what the screen (and the first-run probe
                // in MainActivity) should say.
                for (String name : namesFinal) {
                    String size = Formatter.formatShortFileSize(this, sizes.get(name));
                    addModelRow(name, size,
                            modelBadgeLine(
                                    ModelSurfaceRecommendation.keyForFileName(name), deviceKey),
                            name, name.equals(activeFinal));
                }
                TextView packView = findViewById(R.id.txt_active_pack);
                if (activePackFinal != null) {
                    packView.setText(getString(R.string.modelpack_active_line,
                            getString(packTitleRes(activePackFinal))));
                    packView.setVisibility(View.VISIBLE);
                } else {
                    packView.setVisibility(View.GONE);
                }
            });
        });
    }

    /**
     * Badge line for an installed-model row ("Best for the floating
     * bubble · Recommended"), or null when the model carries no badge.
     * Only the two surface models resolve from a file name (see
     * {@link ModelSurfaceRecommendation}); other imports stay unbadged
     * rather than guessed.
     */
    private String modelBadgeLine(String modelKey, String deviceKey) {
        java.util.EnumSet<ModelSurfaceRecommendation.Badge> badges =
                ModelSurfaceRecommendation.badgesFor(modelKey, deviceKey);
        if (badges.isEmpty()) return null;
        StringBuilder line = new StringBuilder();
        for (ModelSurfaceRecommendation.Badge badge : badges) {
            if (line.length() > 0) line.append(" · ");
            line.append(getString(badge == ModelSurfaceRecommendation.Badge.FOR_BUBBLE
                    ? R.string.model_badge_bubble
                    : badge == ModelSurfaceRecommendation.Badge.FOR_KEYBOARD
                            ? R.string.model_badge_keyboard
                            : R.string.model_badge_recommended));
        }
        return line.toString();
    }

    private void addModelRow(String title, String subtitle, String badgeLine,
                             String fileName, boolean checked) {
        View row = getLayoutInflater().inflate(R.layout.item_model, modelList, false);
        ((TextView) row.findViewById(R.id.txt_model_name)).setText(title);
        ((TextView) row.findViewById(R.id.txt_model_sub)).setText(subtitle);
        TextView badgeView = row.findViewById(R.id.txt_model_badge);
        if (badgeLine != null) {
            badgeView.setText(badgeLine);
            badgeView.setVisibility(View.VISIBLE);
        } else {
            badgeView.setVisibility(View.GONE);
        }

        RadioButton radio = row.findViewById(R.id.radio_model);
        radio.setChecked(checked);
        row.setOnClickListener(v -> {
            if (!checked) selectModel(fileName);
        });

        ImageButton delete = row.findViewById(R.id.btn_model_delete);
        if (fileName != null) {
            delete.setOnClickListener(v -> confirmDelete(fileName));
        } else {
            delete.setVisibility(View.GONE);
        }

        modelList.addView(row);
    }

    private void selectModel(String fileNameOrNull) {
        final String value = fileNameOrNull == null ? "" : fileNameOrNull;
        configCache.put(MarkerStore.ACTIVE_MODEL, value);
        MarkerIo.writeStringAsync(this, MarkerStore.ACTIVE_MODEL, value, () -> {
            if (isFinishing() || isDestroyed()) return;
            refreshList();
            statusText.setText(getString(R.string.models_loading));
            reloadModelNative(this);
        });
    }

    private void confirmDelete(String fileName) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.models_delete)
                .setMessage(getString(R.string.models_delete_confirm, fileName))
                .setPositiveButton(android.R.string.ok, (d, w) -> deleteModelFile(fileName))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * Deletes one model file off the UI thread (a GGUF can be hundreds of MB
     * on slow storage) and surfaces a failure instead of refreshing the list
     * as if the file were gone.
     */
    private void deleteModelFile(String fileName) {
        new Thread(() -> {
            File target = new File(modelsDir(), fileName);
            boolean deleted = target.delete() || !target.exists();
            if (deleted) VerifiedInstalls.clearMark(target);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!deleted) {
                    snackbar(getString(R.string.models_delete_failed, fileName));
                    refreshList();
                } else if (fileName.equals(readConfig(MarkerStore.ACTIVE_MODEL))) {
                    selectModel(null);
                } else {
                    refreshList();
                }
            });
        }, "model-delete").start();
    }

    /** Display row for a catalog model key, or null when absent. */
    private static ModelLink linkForKey(String modelKey) {
        if (modelKey == null) return null;
        for (ModelLink link : MODEL_LINKS) {
            if (modelKey.equals(link.catalogKey)) {
                return link;
            }
        }
        return null;
    }

    private interface LinkRowBinder {
        void bind(View row, int position);
    }

    private <T> ArrayAdapter<T> linkAdapter(T[] items, LinkRowBinder binder) {
        return new ArrayAdapter<T>(this, R.layout.item_model_link, items) {
            @Override
            public View getView(int position, View convertView, android.view.ViewGroup parent) {
                View row = convertView != null ? convertView
                        : getLayoutInflater().inflate(R.layout.item_model_link, parent, false);
                binder.bind(row, position);
                return row;
            }
        };
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (android.content.ActivityNotFoundException e) {
            snackbar(getString(R.string.models_no_browser));
        }
    }

    private void showLinksDialog() {
        String languageTag = currentLanguageTag();
        String recommendedKey = ModelRecommendation.modelKeyFor(
                ModelRecommendation.recommendForDevice(this));
        ArrayAdapter<ModelLink> adapter = linkAdapter(MODEL_LINKS, (row, position) -> {
            ModelLink link = MODEL_LINKS[position];
            ((TextView) row.findViewById(R.id.txt_link_name)).setText(link.name);
            ((TextView) row.findViewById(R.id.txt_link_size)).setText(link.size);
            ((TextView) row.findViewById(R.id.txt_link_desc)).setText(link.descRes);
            TextView gradeView = row.findViewById(R.id.txt_link_grade);
            String gradeLine = ModelLanguageGrades.formatGradeLine(
                    getResources(), languageTag, link.catalogKey, recommendedKey);
            if (gradeLine == null) {
                gradeView.setVisibility(View.GONE);
            } else {
                gradeView.setText(gradeLine);
                gradeView.setVisibility(View.VISIBLE);
            }
        });
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.models_links_title)
                .setAdapter(adapter, (d, which) -> {
                    ModelLink link = MODEL_LINKS[which];
                    ModelDownloadCatalog.Entry entry =
                            ModelDownloadCatalog.forKey(link.catalogKey);
                    if (entry != null) {
                        startCatalogDownload(entry, link.name);
                    } else {
                        // The organisation page (models the catalog does
                        // not carry) is the one row that still browses.
                        openUrl(BROWSE_URL);
                    }
                })
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // --- Real packs: one speech model + its companion LLM -------------

    /** The pack states for this phone, with its tier's recommended id. */
    private static final class PackStates {
        final ModelPacks.PackState[] states;
        final ModelPacks.PackId recommendedId;

        PackStates(ModelPacks.PackState[] states, ModelPacks.PackId recommendedId) {
            this.states = states;
            this.recommendedId = recommendedId;
        }
    }

    private PackStates computePackStates() {
        DeviceMemoryPolicy.RamTier tier = new SettingsManager(this).getDeviceRamTier();
        ModelPacks.PackDef[] defs = ModelPacks.defs();
        ModelPacks.PackState[] states = new ModelPacks.PackState[defs.length];
        for (int i = 0; i < defs.length; i++) {
            states[i] = evaluatePack(ModelPacks.resolve(defs[i].id, tier));
        }
        return new PackStates(states, ModelPacks.recommendedPackForTier(tier));
    }

    /** Evaluates one resolved pack (or variant) against the phone. */
    private ModelPacks.PackState evaluatePack(ModelPacks.ResolvedPack resolved) {
        return ModelPacks.evaluate(resolved, dirFileSizes(modelsDir()), llmFileSizes(),
                verifiedAsrFiles(), verifiedLlmFiles());
    }

    /**
     * The one recommendations dialog: the real packs first (one row per
     * pack from {@link ModelPacks}, with both pieces named, the pair's
     * total size, the per-piece state and — for this phone's tier — the
     * honest form of the pack; tapping an installed pack activates it in
     * place), then the loose-model picks under their own header. It
     * replaces the two near-homonym dialogs whose titles collided: the
     * "Recommended packs" button opened a dialog titled "Model packs",
     * and the "Recommended models" button opened one titled
     * "Recommended packs" — one button, one dialog, no collision.
     */
    private void showRecommendationsDialog() {
        PackStates packs = computePackStates();
        String languageTag = currentLanguageTag();
        String recommendedKey = ModelRecommendation.modelKeyFor(
                ModelRecommendation.recommendForDevice(this));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.models_recommendations)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        content.addView(recommendationHeader(R.string.modelpack_dialog_title));
        for (ModelPacks.PackState state : packs.states) {
            View row = getLayoutInflater().inflate(
                    R.layout.item_model_link, content, false);
            bindPackRow(row, state, state.resolved.def.id == packs.recommendedId);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                onPackTapped(state);
            });
            content.addView(row);
        }
        content.addView(recommendationHeader(R.string.models_recommended_models));
        for (RecommendedPack pack : RECOMMENDED_PACKS) {
            View row = getLayoutInflater().inflate(
                    R.layout.item_model_link, content, false);
            bindRecommendedRow(row, pack, languageTag, recommendedKey);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                onRecommendedPackTapped(pack);
            });
            content.addView(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        dialog.setView(scroll);
        dialog.show();
    }

    private View recommendationHeader(int textRes) {
        TextView header = (TextView) getLayoutInflater().inflate(
                R.layout.item_recommendation_header, null);
        header.setText(textRes);
        return header;
    }

    private void bindPackRow(View row, ModelPacks.PackState state, boolean recommended) {
        ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(state.resolved.def.asrKey);
        LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(state.resolved.llmKey);
        String asrName = asr != null ? asrDisplayName(asr) : state.resolved.def.asrKey;
        String llmName = llm != null ? llm.displayName : state.resolved.llmKey;
        ((TextView) row.findViewById(R.id.txt_link_name))
                .setText(packTitleRes(state.resolved.def.id));
        ((TextView) row.findViewById(R.id.txt_link_size))
                .setText(Formatter.formatShortFileSize(this, packRowBytes(state)));
        ((TextView) row.findViewById(R.id.txt_link_desc))
                .setText(packDescText(state, asrName, llmName));
        TextView gradeView = row.findViewById(R.id.txt_link_grade);
        String status = packStatusText(state);
        if (recommended) {
            status = getString(R.string.modelpack_recommended_line, status);
        }
        gradeView.setText(status);
        gradeView.setVisibility(View.VISIBLE);
    }

    /**
     * The size a pack row advertises: the full resolution's total,
     * except a choice pack standing on a single installed engine,
     * whose honest size is that engine plus the companion.
     */
    private long packRowBytes(ModelPacks.PackState state) {
        if (state.resolved.def.extraAsrKey != null
                && state.speechSatisfied() && !state.allAsrInstalled()) {
            String installedKey = state.installedAsrKey();
            ModelDownloadCatalog.Entry asr = installedKey == null
                    ? null : ModelDownloadCatalog.forKey(installedKey);
            LlmDownloadCatalog.Entry llm =
                    LlmDownloadCatalog.forKey(state.resolved.llmKey);
            if (asr != null && llm != null) return asr.sizeBytes + llm.sizeBytes;
        }
        return state.resolved.totalBytes();
    }

    private String packDescText(ModelPacks.PackState state, String asrName, String llmName) {
        StringBuilder text;
        if (state.resolved.def.extraAsrKey != null && state.speechSatisfied()
                && !state.allAsrInstalled()) {
            // Standing on one engine: name the pieces it actually has,
            // not the dual it did not download.
            String installedKey = state.installedAsrKey();
            ModelDownloadCatalog.Entry installed = installedKey == null
                    ? null : ModelDownloadCatalog.forKey(installedKey);
            String installedName = installed != null
                    ? asrDisplayName(installed) : asrName;
            text = new StringBuilder(
                    getString(R.string.modelpack_pieces, installedName, llmName));
        } else if (state.resolved.def.extraAsrKey != null) {
            ModelDownloadCatalog.Entry extra =
                    ModelDownloadCatalog.forKey(state.resolved.def.extraAsrKey);
            String extraName = extra != null
                    ? asrDisplayName(extra) : state.resolved.def.extraAsrKey;
            text = new StringBuilder(getString(
                    R.string.modelpack_pieces_dual, asrName, extraName, llmName));
            if (!state.speechSatisfied()) {
                // Before the choice is made, say it exists: one of the
                // two speech models is enough to install the pack.
                text.append(' ').append(getString(R.string.modelpack_standard_choice_note));
            }
        } else {
            text = new StringBuilder(
                    getString(R.string.modelpack_pieces, asrName, llmName));
        }
        // What the pair is for, not just what it contains: the gain
        // (live or finished-phrase dictation, cleanup strength) is the
        // reason to pick one pack over another. A single-engine
        // Standard skips its why line: the dual text promises both
        // surfaces, and this install only carries one of them.
        boolean singleEngine = state.resolved.def.extraAsrKey != null
                && state.speechSatisfied() && !state.allAsrInstalled();
        if (!singleEngine) {
            text.append(' ').append(getString(packWhyRes(state.resolved.def.id)));
        }
        if (state.resolved.availability == ModelPacks.Availability.AVAILABLE_DEGRADED) {
            // Said before installing, never after a silent failure.
            text.append(' ').append(getString(R.string.modelpack_degraded_note, llmName));
        }
        if (state.resolved.def.id == ModelPacks.PackId.QUALITY) {
            text.append(' ').append(getString(R.string.modelpack_quality_no_german));
        }
        return text.toString();
    }

    /**
     * True when a choice pack's full form does not fit this phone but
     * a single-engine variant does — the pack is then installable in
     * that form, and its row must not claim it needs a higher tier.
     */
    private boolean anySingleVariantInstallable(ModelPacks.PackState state) {
        if (state.resolved.def.extraAsrKey == null) return false;
        DeviceMemoryPolicy.RamTier tier = new SettingsManager(this).getDeviceRamTier();
        for (String key : state.resolved.def.asrKeys()) {
            ModelPacks.ResolvedPack variant =
                    ModelPacks.resolveVariant(state.resolved.def.id, tier, key);
            if (variant != null && variant.installable()) return true;
        }
        return false;
    }

    private String packStatusText(ModelPacks.PackState state) {
        if (state.allInstalled()) {
            return getString(R.string.modelpack_status_installed);
        }
        if (!state.resolved.installable() && !anySingleVariantInstallable(state)) {
            return getString(R.string.modelpack_status_needs_tier,
                    getString(tierNameRes(state.resolved.def.minTier)));
        }
        if (state.anyUnverified()) {
            // Said out loud instead of silently overwritten: a file
            // with a piece's name is here, but it is not the verified
            // catalog file, and installing replaces it.
            return getString(R.string.modelpack_status_unverified);
        }
        if (state.speechSatisfied()) {
            return getString(R.string.modelpack_status_missing_llm,
                    Formatter.formatShortFileSize(this, state.missingBytes));
        }
        if (state.llmState == ModelPacks.PieceState.INSTALLED) {
            return getString(R.string.modelpack_status_missing_asr,
                    Formatter.formatShortFileSize(this, state.missingBytes));
        }
        return getString(R.string.modelpack_status_install);
    }

    private void onPackTapped(ModelPacks.PackState state) {
        String title = getString(packTitleRes(state.resolved.def.id));
        if (state.allInstalled()) {
            activatePackLocally(state.resolved, state);
            snackbar(getString(R.string.pack_activated, title));
            refreshList();
            return;
        }
        if (!state.resolved.installable() && !anySingleVariantInstallable(state)) {
            snackbar(getString(R.string.modelpack_status_needs_tier,
                    getString(tierNameRes(state.resolved.def.minTier))));
            return;
        }
        if (state.anyUnverified()) {
            // The one state whose tap used to surprise: a piece is here
            // under the right name but is not the verified catalog
            // file, and installing replaces it. Name the action and ask
            // first instead of replacing on a bare tap.
            new MaterialAlertDialogBuilder(this)
                    .setTitle(title)
                    .setMessage(R.string.modelpack_unverified_confirm)
                    .setPositiveButton(R.string.modelpack_redownload,
                            (d, w) -> beginPackInstall(state, title))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        beginPackInstall(state, title);
    }

    /**
     * Routes a pack install: a choice pack with no working speech
     * model yet asks which engine to install (one, the other, or
     * both); a choice pack already standing on one engine completes
     * as that engine's variant; anything else installs as resolved.
     */
    private void beginPackInstall(ModelPacks.PackState state, String title) {
        if (state.resolved.def.extraAsrKey != null && !state.speechSatisfied()) {
            showEngineChoiceDialog(state, title);
            return;
        }
        ModelPacks.ResolvedPack effective = state.resolved;
        ModelPacks.PackState effectiveState = state;
        if (state.resolved.def.extraAsrKey != null && !state.allAsrInstalled()) {
            // One engine is already here: complete the pack around
            // it instead of downloading the other engine unasked.
            DeviceMemoryPolicy.RamTier tier =
                    new SettingsManager(this).getDeviceRamTier();
            ModelPacks.ResolvedPack variant = ModelPacks.resolveVariant(
                    state.resolved.def.id, tier, state.installedAsrKey());
            if (variant != null) {
                effective = variant;
                effectiveState = evaluatePack(variant);
            }
        }
        startPackInstallChecked(effectiveState, effective, title);
    }

    /**
     * The Standard pack's engine choice: each speech model alone
     * (with its size and the surface it serves) or both together.
     * Only forms that fit this phone are offered.
     */
    private void showEngineChoiceDialog(ModelPacks.PackState state, String title) {
        DeviceMemoryPolicy.RamTier tier = new SettingsManager(this).getDeviceRamTier();
        java.util.List<ModelPacks.ResolvedPack> options = new java.util.ArrayList<>();
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (String key : state.resolved.def.asrKeys()) {
            ModelPacks.ResolvedPack variant =
                    ModelPacks.resolveVariant(state.resolved.def.id, tier, key);
            if (variant == null || !variant.installable()) continue;
            ModelDownloadCatalog.Entry entry = ModelDownloadCatalog.forKey(key);
            if (entry == null) continue;
            options.add(variant);
            labels.add(asrDisplayName(entry) + " · "
                    + Formatter.formatShortFileSize(this, variant.totalBytes())
                    + " — " + getString(key.equals(ModelLanguageGrades.NEMOTRON)
                            ? R.string.modelpack_engine_trait_live
                            : R.string.modelpack_engine_trait_phrases));
        }
        if (state.resolved.installable()) {
            options.add(state.resolved);
            labels.add(getString(R.string.modelpack_engine_both) + " · "
                    + Formatter.formatShortFileSize(this, state.resolved.totalBytes()));
        }
        if (options.isEmpty()) {
            snackbar(getString(R.string.modelpack_status_needs_tier,
                    getString(tierNameRes(state.resolved.def.minTier))));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.modelpack_choose_engine_title)
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    ModelPacks.ResolvedPack chosen = options.get(which);
                    startPackInstallChecked(evaluatePack(chosen), chosen, title);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void startPackInstallChecked(ModelPacks.PackState state,
                                         ModelPacks.ResolvedPack resolved,
                                         String title) {
        ModelDownloadService.Snapshot snapshot = ModelDownloadService.snapshot();
        if (snapshot.isActive()) {
            snackbar(getString(R.string.model_download_busy, snapshot.displayName));
            return;
        }
        startPackInstall(state, resolved, title);
    }

    private void startPackInstall(ModelPacks.PackState state,
                                  ModelPacks.ResolvedPack resolved, String title) {
        ModelDownloadCatalog.Entry asr =
                ModelDownloadCatalog.forKey(resolved.primaryAsrKey());
        ModelDownloadCatalog.Entry extraAsr = resolved.asrKeys.length < 2
                ? null : ModelDownloadCatalog.forKey(resolved.asrKeys[1]);
        LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(resolved.llmKey);
        String asrKey = state.asrState == ModelPacks.PieceState.INSTALLED
                ? null : resolved.primaryAsrKey();
        String extraAsrKey = extraAsr == null
                || state.extraAsrState == ModelPacks.PieceState.INSTALLED
                ? null : resolved.asrKeys[1];
        String llmKey = state.llmState == ModelPacks.PieceState.INSTALLED
                ? null : resolved.llmKey;
        Runnable start = () -> ModelDownloadService.startPackDownload(
                this, title,
                asrKey, asr != null ? asrDisplayName(asr) : null,
                extraAsrKey, extraAsr != null ? asrDisplayName(extraAsr) : null,
                llmKey, llm != null ? llm.displayName : null,
                asr != null ? asr.fileName : null,
                llm != null ? llm.fileName : null);
        packDownloadPermission.startOrRequest(this, packNotificationPermissionLauncher, start);
    }

    /** Activates an already-installed pack without downloading anything. */
    private void activatePackLocally(ModelPacks.ResolvedPack resolved,
                                     ModelPacks.PackState state) {
        // The model activation writes is an installed speech piece of
        // the pack: the primary when it is here, the other engine
        // when a single-engine install stands on it alone.
        String activateKey = state != null ? state.installedAsrKey() : null;
        if (activateKey == null) activateKey = resolved.primaryAsrKey();
        ModelDownloadCatalog.Entry asr = ModelDownloadCatalog.forKey(activateKey);
        LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(resolved.llmKey);
        if (asr != null) selectModel(asr.fileName);
        if (llm != null) {
            new LocalLlmModelStore(getFilesDir()).setActiveModel(llm.fileName);
            SettingsManager settings = new SettingsManager(this);
            settings.setProviderId(SettingsManager.PROVIDER_LOCAL_LLM);
            // Same contract as ModelDownloadService.activatePack:
            // selecting the companion and the local provider is not
            // enough on its own — post-processing also has to be
            // switched on, or the pack silently behaves like a plain
            // model download.
            settings.setPostProcessEnabled(true);
        }
    }

    private String asrDisplayName(ModelDownloadCatalog.Entry entry) {
        ModelLink link = linkForKey(entry.key);
        return link != null ? link.name : entry.fileName;
    }

    private static java.util.Map<String, Long> dirFileSizes(File dir) {
        java.util.Map<String, Long> sizes = new java.util.HashMap<>();
        File[] files = dir.listFiles(
                (d, name) -> name.toLowerCase(Locale.ROOT).endsWith(".gguf"));
        if (files != null) {
            for (File file : files) sizes.put(file.getName(), file.length());
        }
        return sizes;
    }

    /**
     * Catalog speech models whose file on disk carries a valid
     * verified-install mark. Reading the marks is cheap (a few dozen
     * bytes each); hashing the models here would not be.
     */
    private java.util.Set<String> verifiedAsrFiles() {
        java.util.Set<String> verified = new java.util.HashSet<>();
        File dir = modelsDir();
        for (ModelDownloadCatalog.Entry entry : ModelDownloadCatalog.entries()) {
            if (VerifiedInstalls.hasValidMark(
                    new File(dir, entry.fileName), entry.sha256)) {
                verified.add(entry.fileName);
            }
        }
        return verified;
    }

    /** Same mark check for the companion catalog and its directory. */
    private java.util.Set<String> verifiedLlmFiles() {
        java.util.Set<String> verified = new java.util.HashSet<>();
        File dir = new File(getFilesDir(), LocalLlmModelStore.LLM_MODELS_DIR);
        for (LlmDownloadCatalog.Entry entry : LlmDownloadCatalog.entries()) {
            if (VerifiedInstalls.hasValidMark(
                    new File(dir, entry.fileName), entry.sha256)) {
                verified.add(entry.fileName);
            }
        }
        return verified;
    }

    private java.util.Map<String, Long> llmFileSizes() {
        java.util.Map<String, Long> sizes = new java.util.HashMap<>();
        for (LocalLlmModelStore.ModelEntry entry
                : new LocalLlmModelStore(getFilesDir()).listModels()) {
            sizes.put(entry.name, entry.sizeBytes);
        }
        return sizes;
    }

    private static int packWhyRes(ModelPacks.PackId id) {
        switch (id) {
            case LIGHT:
                return R.string.modelpack_why_light;
            case STANDARD:
                return R.string.modelpack_why_standard;
            case QUALITY:
            default:
                return R.string.modelpack_why_quality;
        }
    }

    private static int packTitleRes(ModelPacks.PackId id) {
        switch (id) {
            case LIGHT:
                return R.string.modelpack_light_title;
            case STANDARD:
                return R.string.modelpack_standard_title;
            case QUALITY:
            default:
                return R.string.modelpack_quality_title;
        }
    }

    private static int tierNameRes(DeviceMemoryPolicy.RamTier tier) {
        switch (tier) {
            case MID_6GB:
                return R.string.modelpack_tier_mid;
            case HIGH_8GB_PLUS:
                return R.string.modelpack_tier_high;
            case BASELINE_4GB:
            default:
                return R.string.modelpack_tier_baseline;
        }
    }

    /** Binds one loose-model pick of the recommendations dialog. */
    private void bindRecommendedRow(View row, RecommendedPack pack,
                                    String languageTag, String recommendedKey) {
        ModelLink link = linkForKey(pack.modelKey);
        TextView nameView = row.findViewById(R.id.txt_link_name);
        TextView sizeView = row.findViewById(R.id.txt_link_size);
        TextView gradeView = row.findViewById(R.id.txt_link_grade);
        if (link != null) {
            nameView.setText(link.name);
            sizeView.setText(link.size);
        } else {
            nameView.setText(pack.titleRes);
            sizeView.setText("");
        }
        ((TextView) row.findViewById(R.id.txt_link_desc)).setText(pack.descRes);
        // Model picks carry the same grade line as the download links
        // (surface picks included); the post-processing shortcut is not
        // a model and gets none.
        String gradeLine = link != null
                ? ModelLanguageGrades.formatGradeLine(
                        getResources(), languageTag, pack.modelKey, recommendedKey)
                : null;
        if (gradeLine == null) {
            gradeView.setVisibility(View.GONE);
        } else {
            gradeView.setText(gradeLine);
            gradeView.setVisibility(View.VISIBLE);
        }
    }

    private void onRecommendedPackTapped(RecommendedPack pack) {
        if (pack.isPostProcessSettings) {
            startActivity(new Intent(this, PostProcessSettingsActivity.class));
            return;
        }
        ModelDownloadCatalog.Entry entry = ModelDownloadCatalog.forKey(pack.modelKey);
        ModelLink link = linkForKey(pack.modelKey);
        if (entry != null && link != null) {
            startCatalogDownload(entry, link.name);
        }
    }

    private void handleModelImportUri(Uri uri) {
        String name = queryDisplayName(uri);
        long size = querySize(uri);

        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".gguf")) {
            showImportBadDialog();
            return;
        }
        name = sanitizeModelFileName(name);
        if (name == null || size > ModelImportHelper.MAX_MODEL_SIZE_BYTES) {
            showImportBadDialog();
            return;
        }
        if (size > 0 && DeviceStorage.availableBytes(this, getFilesDir()) < size + FREE_SPACE_MARGIN) {
            snackbar(getString(R.string.models_import_no_space));
            return;
        }
        importModel(uri, name, size);
    }

    private void showImportBadDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.models_import_bad_title)
                .setMessage(R.string.models_import_bad_body)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void importModel(Uri uri, String name, long size) {
        importButton.setEnabled(false);
        importArea.setVisibility(View.VISIBLE);
        importBar.setIndeterminate(size <= 0);
        importBar.setMax(100);
        importBar.setProgress(0);
        importText.setText(getString(R.string.models_importing, name));

        File dest = new File(modelsDir(), name);
        File tmp = new File(modelsDir(), name + ".part" + System.currentTimeMillis());

        final java.lang.ref.WeakReference<ModelsActivity> weak = new java.lang.ref.WeakReference<>(this);

        final android.content.Context appContext = getApplicationContext();
        final String finalName = name;

        new Thread(() -> {
            ModelImportHelper.ImportResult result;
            boolean notGguf = false;
            try (InputStream in = appContext.getContentResolver().openInputStream(uri)) {
                // The same GGUF magic check the LLM import already
                // applies (LocalLlmModelStore): a renamed file of any
                // other kind is refused up front instead of failing
                // later, inside the engine, without context. The
                // header bytes are prepended back for the copy.
                byte[] header = new byte[4];
                int headerRead = 0;
                if (in != null) {
                    while (headerRead < header.length) {
                        int r = in.read(header, headerRead, header.length - headerRead);
                        if (r < 0) break;
                        headerRead += r;
                    }
                }
                if (in == null) {
                    result = ModelImportHelper.ImportResult.error(
                            "Failed to open model stream");
                } else if (!LocalLlmModelStore.isValidGgufMagic(
                        headerRead == header.length ? header : null)) {
                    notGguf = true;
                    result = ModelImportHelper.ImportResult.error(
                            "File is not a valid GGUF model (missing GGUF magic)");
                } else {
                    InputStream full = new java.io.SequenceInputStream(
                            new java.io.ByteArrayInputStream(header), in);
                    result = ModelImportHelper.copyAndPromote(
                            full, dest, tmp, size,
                            (copied, declared) -> {
                                if (declared > 0) {
                                    final int pct = (int) Math.min(100L, copied * 100 / declared);
                                    postOnUi(weak, activity -> activity.importBar.setProgress(pct));
                                }
                            });
                }
            } catch (Exception e) {
                Log.e(TAG, "Model import failed", e);
                result = ModelImportHelper.ImportResult.error(
                    "Failed to open or process model stream: " + e.getMessage());
            }

            final boolean success = result.success;
            final boolean badFile = notGguf;
            postOnUi(weak, activity -> {
                activity.importButton.setEnabled(true);
                activity.importArea.setVisibility(View.GONE);
                if (success) {
                    // A manual import is not verified and must not
                    // inherit the mark of a verified file it replaced.
                    VerifiedInstalls.clearMark(dest);
                    activity.snackbar(activity.getString(R.string.models_import_done, finalName));
                    activity.refreshList();
                } else if (badFile) {
                    activity.showImportBadDialog();
                } else {
                    activity.snackbar(activity.getString(R.string.models_import_failed));
                }
            });
        }, "model-import").start();
    }

    private static void postOnUi(java.lang.ref.WeakReference<ModelsActivity> weak,
                                 java.util.function.Consumer<ModelsActivity> action) {
        final ModelsActivity activity = weak.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        activity.runOnUiThread(() -> {
            if (weak.get() == activity && !activity.isFinishing() && !activity.isDestroyed()) action.accept(activity);
        });
    }

    private String queryDisplayName(Uri uri) {
        String name = ModelImportHelper.queryDisplayName(getContentResolver(), uri);
        return name != null ? name : uri.getLastPathSegment();
    }

    private long querySize(Uri uri) {
        return ModelImportHelper.queryFileSize(getContentResolver(), uri);
    }

    private static String sanitizeModelFileName(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.equals(".") || trimmed.equals("..")) return null;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '/' || c == '\\' || c < 0x20 || c == 0x7f) return null;
        }
        return trimmed;
    }

    private void snackbar(String message) {
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show();
    }

    public void onStatusUpdate(String status) {
        // The engine's status strings are free-form English; only the
        // known happy states are fit to show. Errors and anything
        // unrecognised become one friendly line (ModelStatusText), and
        // the raw status goes to the log instead of the screen.
        ModelStatusText.Kind kind = ModelStatusText.classify(status);
        if (kind == ModelStatusText.Kind.PROBLEM) {
            Log.w(TAG, "Engine reported a model problem: " + status);
        }
        final int resId;
        switch (kind) {
            case READY:
                resId = R.string.status_ready;
                break;
            case LOADING:
                resId = R.string.models_loading;
                break;
            default:
                resId = R.string.models_status_problem;
                break;
        }
        runOnUiThread(() -> statusText.setText(resId));
    }

    private native void reloadModelNative(ModelsActivity activity);

    // ------------------------------------------------ LocalModelSettings.Host

    @Override
    public Context context() {
        return this;
    }

    @Override
    public ExecutorService ioExecutor() {
        return llmIoExecutor;
    }

    @Override
    public Handler mainHandler() {
        return llmMainHandler;
    }

    @Override
    public boolean isGone() {
        return isFinishing() || isDestroyed();
    }

    @Override
    public void setManageEnabled(boolean enabled) {
        if (btnManageLlm != null) btnManageLlm.setEnabled(enabled);
    }

    @Override
    public void launchModelPicker() {
        pickLlmLauncher.launch(new String[]{"*/*"});
    }

    @Override
    public void startDownloadWithPermission(Runnable start) {
        llmDownloadPermission.startOrRequest(this, llmNotificationPermissionLauncher, start);
    }

    @Override
    public void onModelSummary(String summary, boolean hasValidModel) {
        if (txtLlmSummary != null) txtLlmSummary.setText(summary);
    }

    @Override
    public void onModelProgressText(String text) {
        if (txtLlmSummary != null) txtLlmSummary.setText(text);
    }
}
