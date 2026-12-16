package com.marodriguezd.auratranscribe;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    private static final String KEY_DESTINATION = "destination";

    /**
     * Intent extra naming a {@link MainDestinations.Destination} to open
     * on (e.g. the post-processing screen's "Open the Style tab" link).
     * Applied on a fresh create and on {@link #onNewIntent} when the
     * existing instance is reused via CLEAR_TOP/SINGLE_TOP.
     */
    public static final String EXTRA_DESTINATION =
            "com.marodriguezd.auratranscribe.extra.DESTINATION";
    /** A backup of words + markers + prompts is a few hundred KB at most. */
    private static final long BACKUP_MAX_BYTES = 4L << 20;
    private MainDestinations.Destination selectedDestination = MainDestinations.DEFAULT;
    private boolean pendingFloatingStart = false;
    private boolean pendingFirstRunDownload = false;
    /** Catalog key chosen in the first-run chooser, or null. */
    private String selectedModelKey;
    /** First-run download this screen is waiting on, or null. */
    private String pendingFirstRunKey;
    /** Pack chosen in the first-run chooser, awaiting its start, or null. */
    private ModelPacks.ResolvedPack selectedFirstRunPack;
    /** Title of the first-run pack download this screen waits on, or null. */
    private String pendingFirstRunPackTitle;
    private boolean modelChooserShowing;

    private final ActivityResultLauncher<Intent> voiceTestLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    ArrayList<String> results =
                            result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                    String heard = (results != null && !results.isEmpty()) ? results.get(0) : null;
                    snackbar(heard != null && !heard.trim().isEmpty()
                            ? getString(R.string.voice_test_ok, heard)
                            : getString(R.string.voice_test_empty));
                }
                updateVoiceInputStatus();
            });

    private final ActivityResultLauncher<String[]> permissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                updateVoiceInputStatus();
                updateConnectedMicsList();
            });

    private final ActivityResultLauncher<String[]> floatingMicPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (pendingFloatingStart) {
                    pendingFloatingStart = false;
                    Boolean granted = result.get(android.Manifest.permission.RECORD_AUDIO);
                    if (Boolean.TRUE.equals(granted)) {
                        MaterialSwitch switchFloating = findViewById(R.id.switch_floating_mode);
                        if (switchFloating != null) {
                            switchFloating.setChecked(true);
                        } else {
                            startFloatingService();
                        }
                    } else {
                        snackbar(getString(R.string.floating_need_mic_body));
                    }
                }
            });

    private final ActivityResultLauncher<String[]> downloadNotificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (pendingFirstRunDownload) {
                    pendingFirstRunDownload = false;

                    Boolean granted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ? result.get(android.Manifest.permission.POST_NOTIFICATIONS)
                            : null;
                    if (Boolean.FALSE.equals(granted)) snackbar(getString(R.string.debug_model_notification_denied));
                    startFirstRunDownload();
                }
            });

    /** First-run download states: completion loads the engine, as before. */
    private final ModelDownloadService.Listener firstRunDownloadListener = snapshot -> {
        onFirstRunDownloadState(snapshot);
        onFirstRunPackState(snapshot);
    };

    /** Backup export (Settings card): the user picks the destination
     *  document; the JSON is built and written off the UI thread. */
    private final ActivityResultLauncher<Intent> backupExportLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null
                        || result.getData().getData() == null) return;
                final Uri target = result.getData().getData();
                new Thread(() -> {
                    boolean ok = false;
                    try {
                        String json = BackupArchive.exportJson(
                                getFilesDir(), System.currentTimeMillis());
                        try (java.io.OutputStream out =
                                     getContentResolver().openOutputStream(target, "wt")) {
                            if (out == null) throw new java.io.IOException("no output stream");
                            out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        ok = true;
                    } catch (Exception e) {
                        Log.w(TAG, "Backup export failed", e);
                    }
                    final boolean written = ok;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        UiNotify.shortToast(this, written
                                ? R.string.backup_export_done : R.string.backup_io_error);
                    });
                }, "backup-export").start();
            });

    /** Backup import (Settings card): the document is read with a size
     *  cap, fully validated by BackupArchive.parse, and only then
     *  applied — a malformed file changes nothing. */
    private final ActivityResultLauncher<Intent> backupImportLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null
                        || result.getData().getData() == null) return;
                final Uri source = result.getData().getData();
                new Thread(() -> {
                    int outcome;
                    try (java.io.InputStream in = getContentResolver().openInputStream(source)) {
                        if (in == null) throw new java.io.IOException("no input stream");
                        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                        BoundedSourceCopy.copy(in, buffer, BACKUP_MAX_BYTES, -1);
                        String json = buffer.toString(
                                java.nio.charset.StandardCharsets.UTF_8.name());
                        BackupArchive.apply(getFilesDir(), BackupArchive.parse(json));
                        outcome = R.string.backup_import_done;
                    } catch (BackupArchive.BackupFormatException e) {
                        outcome = R.string.backup_import_invalid;
                    } catch (Exception e) {
                        Log.w(TAG, "Backup import failed", e);
                        outcome = R.string.backup_io_error;
                    }
                    final int message = outcome;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        UiNotify.shortToast(this, message);
                        if (message == R.string.backup_import_done) {
                            // Imported markers drive switches, style rules
                            // and switches bound once in onCreate; the
                            // screen is recreation-safe by design, so
                            // rebuild it over the restored state.
                            recreate();
                        }
                    });
                }, "backup-import").start();
            });

    private final AtomicInteger modelProbeGeneration = new AtomicInteger();
    private boolean modelProbeInFlight;

    static {
        NativeLibraries.ensureAsrLoaded(TAG, true);
    }

    private TextView statusText;
    private TextView voiceStatusText;
    private ImageView voiceStatusIcon;
    private Button voiceGrantButton;
    private Button voiceTryButton;
    private Button startSubsButton;

    /** Dictionary card: pending CorrectionLearner candidates count. */
    private TextView dictCandidatesText;

    // Wispr-style home (feat/wispr-home): stats card + Today list.
    private TextView homeStatsWordsText;
    private TextView homeStatsDetailText;
    // Pipeline status line (Wispr-parity Block 1): refined or as-is.
    private TextView homePipelineStatusText;
    private Button homePipelineFixButton;
    private final java.util.concurrent.atomic.AtomicInteger homePipelineGeneration =
            new java.util.concurrent.atomic.AtomicInteger();
    private LinearLayout homeHistoryList;
    private TextView homeHistoryEmptyText;
    private EditText homeHistorySearch;
    /** Full, unfiltered history as last loaded; the list renders a
     *  search-filtered, day-grouped view of it (feat/history-complete). */
    private List<DictationHistory.Entry> historyEntries = new ArrayList<>();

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
    private SettingsManager styleSettings;
    private StyleContexts styleContexts;
    private final Map<String, String> styleRules = new HashMap<>();
    private final List<String> promptProfileIds = new ArrayList<>();
    private String activePromptProfileId;
    private String selectedStyleContext = StyleContexts.PERSONAL;
    private String activeStyleContext;
    private boolean styleContextAuto;
    private boolean styleLoaded;
    private MaterialButtonToggleGroup toggleStyleContext;
    private TextView txtStyleApplies;
    private TextView txtStyleActive;
    private Button btnStyleUse;
    private Button btnStyleAuto;
    private LinearLayout layoutPresetCards;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        applyEdgeToEdgeInsets();
        bindHeaderActions();
        setupBottomNav(savedInstanceState);
        setupStyleSection();
        bindHomeHistory();
        bindHomePipeline();
        bindSetupCard();
        bindMarkerSwitches();
        setupSubtitleLines();
        setupLanguageSpinner();
        setupThemeGroup();

        updateVoiceInputStatus();
        bindFloatingModeControls();
        bindMicModeControls();
        setupMicDiagnostics();

        ModelDownloadService.addListener(firstRunDownloadListener);
        maybeDownloadDebugModel();
        loadStyleSection();
    }

    private void applyEdgeToEdgeInsets() {
        SystemBars.pad(findViewById(R.id.main_root));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_DESTINATION, selectedDestination.ordinal());
    }

    /**
     * Bottom navigation (feat/bottom-nav): four destinations, one ScrollView
     * each. Switching only changes which ScrollView is visible; every
     * ScrollView keeps its own scroll position, and rotation restores the
     * selected destination plus each ScrollView's position through the
     * saved instance state. Supersedes the top TabLayout (feat/settings-tabs)
     * and its scroll-to-tab behaviour (feat/m3-home-polish): there is no
     * tab tap to scroll for any more, the destination itself is the view.
     */
    private void setupBottomNav(Bundle savedInstanceState) {
        BottomNavigationView nav = findViewById(R.id.nav_main);
        if (nav == null) {
            return;
        }
        nav.setOnItemSelectedListener(item -> {
            showDestination(MainDestinations.fromMenuItemId(item.getItemId()));
            return true;
        });
        int selected = MainDestinations.DEFAULT.ordinal();
        if (savedInstanceState != null) {
            selected = savedInstanceState.getInt(KEY_DESTINATION, selected);
        } else {
            MainDestinations.Destination requested =
                    destinationFromIntent(getIntent());
            if (requested != null) selected = requested.ordinal();
        }
        MainDestinations.Destination initial = MainDestinations.fromOrdinal(selected);
        nav.setSelectedItemId(initial.menuItemId);
        // Apply explicitly: setSelectedItemId fires no listener when the
        // item is already selected, e.g. Home on first launch.
        showDestination(initial);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        MainDestinations.Destination requested = destinationFromIntent(intent);
        if (requested == null) return;
        BottomNavigationView nav = findViewById(R.id.nav_main);
        if (nav != null) nav.setSelectedItemId(requested.menuItemId);
        showDestination(requested);
    }

    private static MainDestinations.Destination destinationFromIntent(Intent intent) {
        if (intent == null) return null;
        String name = intent.getStringExtra(EXTRA_DESTINATION);
        if (name == null) return null;
        try {
            return MainDestinations.Destination.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void showDestination(MainDestinations.Destination destination) {
        selectedDestination = destination;
        for (MainDestinations.Destination candidate
                : MainDestinations.Destination.values()) {
            View scroll = findViewById(candidate.scrollViewId);
            if (scroll != null) {
                scroll.setVisibility(candidate == destination ? View.VISIBLE : View.GONE);
            }
        }
    }

    private void setupStyleSection() {
        styleSettings = new SettingsManager(this);
        styleContexts = new StyleContexts(getFilesDir());
        toggleStyleContext = findViewById(R.id.toggle_style_context);
        txtStyleApplies = findViewById(R.id.txt_style_applies);
        txtStyleActive = findViewById(R.id.txt_style_active);
        btnStyleUse = findViewById(R.id.btn_style_use);
        btnStyleAuto = findViewById(R.id.btn_style_auto);
        layoutPresetCards = findViewById(R.id.layout_preset_cards);
        if (toggleStyleContext == null) {
            return;
        }
        toggleStyleContext.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            String context = contextForButtonId(checkedId);
            if (context == null || context.equals(selectedStyleContext)) return;
            selectedStyleContext = context;
            refreshStyleCard();
            rebuildStyleCards();
        });
        btnStyleUse.setOnClickListener(v -> toggleActiveStyleContext());
        if (btnStyleAuto != null) {
            btnStyleAuto.setOnClickListener(v -> toggleStyleAuto());
        }
    }

    /** Marker-file I/O for the Style destination, off the main thread. */
    private void runStyleIo(Runnable io) {
        new Thread(io, "style-io").start();
    }

    /** Loads prompt profiles, per-context rules and the active context. */
    private void loadStyleSection() {
        if (styleSettings == null || styleContexts == null) {
            return;
        }
        runStyleIo(() -> {
            final List<String> ids = styleSettings.getPromptProfileIds();
            final Map<String, String> rules = styleContexts.loadAll();
            final String activeContext = styleContexts.getActiveContext();
            final boolean autoContext = styleContexts.isAutoActive();
            final String activeProfile = styleSettings.getActivePromptProfileId();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                promptProfileIds.clear();
                if (ids != null) promptProfileIds.addAll(ids);
                if (promptProfileIds.isEmpty()) {
                    promptProfileIds.add(SettingsManager.PROMPT_DEFAULT_ID);
                }
                styleRules.clear();
                if (rules != null) styleRules.putAll(rules);
                activeStyleContext = activeContext;
                styleContextAuto = autoContext;
                activePromptProfileId = activeProfile;
                if (activeContext != null && StyleContexts.isValidContext(activeContext)) {
                    selectedStyleContext = activeContext;
                    if (toggleStyleContext != null) {
                        toggleStyleContext.check(buttonIdForContext(activeContext));
                    }
                }
                refreshStyleCard();
                rebuildStyleCards();
                styleLoaded = true;
            });
        });
    }

    private String contextForButtonId(int checkedId) {
        if (checkedId == R.id.btn_style_work) return StyleContexts.WORK;
        if (checkedId == R.id.btn_style_email) return StyleContexts.EMAIL;
        if (checkedId == R.id.btn_style_other) return StyleContexts.OTHER;
        if (checkedId == R.id.btn_style_personal) return StyleContexts.PERSONAL;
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
     * or off again when it is already active. Browsing tabs never changes
     * the active context on its own; only this explicit action does.
     */
    private void toggleActiveStyleContext() {
        final String context = selectedStyleContext;
        final boolean turningOff = context.equals(activeStyleContext);
        btnStyleUse.setEnabled(false);
        runStyleIo(() -> {
            final boolean saved = turningOff
                    ? styleContexts.setActiveContext(null)
                    : styleContexts.setActiveContext(context);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnStyleUse.setEnabled(true);
                if (saved) {
                    activeStyleContext = turningOff ? null : context;
                    // Pinning (or clearing) a context replaces Automatic:
                    // both live in the same marker.
                    if (!turningOff) styleContextAuto = false;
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

    /**
     * Turns the Automatic context mode on or off. Automatic stores the
     * {@code auto} value in the same active-context marker, so turning a
     * context on by hand replaces it and the resolution classifies each
     * dictation's target app instead (see {@link AppCategoryClassifier}).
     */
    private void toggleStyleAuto() {
        final boolean turningOff = styleContextAuto;
        btnStyleAuto.setEnabled(false);
        runStyleIo(() -> {
            final boolean saved = turningOff
                    ? styleContexts.setActiveContext(null)
                    : styleContexts.setActiveAuto();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnStyleAuto.setEnabled(true);
                if (saved) {
                    styleContextAuto = !turningOff;
                    if (!turningOff) activeStyleContext = null;
                    refreshStyleCard();
                    UiNotify.shortToast(this, turningOff
                            ? getString(R.string.pp_style_deactivated)
                            : getString(R.string.pp_style_auto_activated));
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

    private String promptLabel(String id) {
        return styleSettings.getPromptProfileLabel(id);
    }

    /**
     * The slim context card: what the viewed context is for, which context
     * (if any) is active for dictation, and the Use/Stop button label.
     * The style itself is shown — and picked — in the card list
     * ({@link #rebuildStyleCards()}), so this card no longer repeats the
     * resolved profile's name, description or example.
     */
    private void refreshStyleCard() {
        if (txtStyleApplies == null || promptProfileIds.isEmpty()) return;
        txtStyleApplies.setText(styleAppliesRes(selectedStyleContext));
        if (btnStyleAuto != null) {
            btnStyleAuto.setText(styleContextAuto
                    ? R.string.pp_style_stop_auto
                    : R.string.pp_style_use_auto);
        }
        if (styleContextAuto) {
            txtStyleActive.setText(R.string.pp_style_active_auto);
            btnStyleUse.setText(R.string.pp_style_use_context);
        } else if (activeStyleContext == null) {
            txtStyleActive.setText(R.string.pp_style_active_none);
            btnStyleUse.setText(R.string.pp_style_use_context);
        } else {
            txtStyleActive.setText(getString(R.string.pp_style_active_for,
                    styleContextLabel(activeStyleContext)));
            btnStyleUse.setText(activeStyleContext.equals(selectedStyleContext)
                    ? R.string.pp_style_stop_using_context
                    : R.string.pp_style_use_context);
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
    private void rebuildStyleCards() {
        if (layoutPresetCards == null) return;
        layoutPresetCards.removeAllViews();
        if (promptProfileIds.isEmpty()) return;
        String resolvedId = StyleContexts.resolveProfileId(styleRules, selectedStyleContext,
                activePromptProfileId, new HashSet<>(promptProfileIds));
        LayoutInflater inflater = LayoutInflater.from(this);
        float density = getResources().getDisplayMetrics().density;
        for (String id : promptProfileIds) {
            final String profileId = id;
            View cardView = inflater.inflate(R.layout.item_preset_card, layoutPresetCards, false);
            MaterialCardView card = (MaterialCardView) cardView;
            boolean selected = profileId.equals(resolvedId);
            card.setStrokeWidth((int) (density * (selected ? 2 : 1) + 0.5f));
            card.setStrokeColor(ColorStateList.valueOf(MaterialColors.getColor(card,
                    selected ? androidx.appcompat.R.attr.colorPrimary
                            : com.google.android.material.R.attr.colorOutlineVariant)));
            card.setContentDescription(promptLabel(profileId));
            ((TextView) cardView.findViewById(R.id.txt_preset_title))
                    .setText(promptLabel(profileId));
            ((TextView) cardView.findViewById(R.id.txt_preset_desc))
                    .setText(styleDescRes(profileId));
            ((TextView) cardView.findViewById(R.id.txt_preset_example))
                    .setText(styleExampleRes(profileId));
            ImageView check = cardView.findViewById(R.id.img_preset_selected);
            ImageViewCompat.setImageTintList(check, ColorStateList.valueOf(
                    MaterialColors.getColor(check,
                            androidx.appcompat.R.attr.colorPrimary)));
            check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            cardView.setOnClickListener(v -> applyStyleCardToContext(profileId));
            layoutPresetCards.addView(cardView);
        }
    }

    /**
     * Writes the tapped card's profile as the viewed context's rule, at
     * once (no Save button on this screen). A context that only resolves
     * through the global fallback gets its own explicit rule this way;
     * tapping the card the context already points to does nothing.
     */
    private void applyStyleCardToContext(final String profileId) {
        if (profileId == null || profileId.equals(styleRules.get(selectedStyleContext))) {
            return;
        }
        final String context = selectedStyleContext;
        runStyleIo(() -> {
            final boolean saved = styleContexts.putRule(context, profileId);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved) {
                    styleRules.put(context, profileId);
                    rebuildStyleCards();
                    UiNotify.shortToast(this, getString(
                            R.string.pp_style_saved_for, styleContextLabel(context)));
                } else {
                    UiNotify.shortToast(this, R.string.pp_prompt_save_failed);
                    rebuildStyleCards();
                }
            });
        });
    }

    private void bindHeaderActions() {
        statusText = findViewById(R.id.text_status);
        voiceStatusText = findViewById(R.id.text_voice_status);
        voiceStatusIcon = findViewById(R.id.img_voice_status);
        voiceGrantButton = findViewById(R.id.btn_voice_grant);
        voiceTryButton = findViewById(R.id.btn_voice_try);
        startSubsButton = findViewById(R.id.btn_subs_start);
        Button imeSettingsButton = findViewById(R.id.btn_ime_settings);
        Button voiceHelpButton = findViewById(R.id.btn_voice_help);

        voiceGrantButton.setOnClickListener(v -> checkAndRequestPermissions());
        voiceTryButton.setOnClickListener(v -> launchVoiceTest());
        voiceHelpButton.setOnClickListener(v -> showHelpDialog());
        imeSettingsButton.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        startSubsButton.setOnClickListener(v ->
                startActivity(new Intent(this, LiveSubtitleActivity.class)));

        dictCandidatesText = findViewById(R.id.text_dict_candidates);
        openOnClick(R.id.btn_models, ModelsActivity.class);
        openOnClick(R.id.btn_post_process, PostProcessSettingsActivity.class);
        openOnClick(R.id.btn_custom_words, CustomWordsActivity.class);
        openOnClick(R.id.btn_home_notes, NotesActivity.class);
        openOnClick(R.id.btn_snippets, SnippetsActivity.class);
        bindBackupActions();
    }

    /**
     * The Dictionary card advertises pending learned candidates, so a
     * word the learner is holding never stays invisible until the user
     * happens to open the dictionary screen (piece 3.6; the candidates
     * themselves are reviewed in CustomWordsActivity). The candidates
     * file is read off the UI thread.
     */
    private void refreshDictCandidates() {
        if (dictCandidatesText == null) return;
        new Thread(() -> {
            final int count = new CorrectionLearner(getFilesDir()).loadCandidates().size();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || dictCandidatesText == null) return;
                if (count > 0) {
                    dictCandidatesText.setText(
                            getString(R.string.dict_candidates_pending, count));
                    dictCandidatesText.setVisibility(View.VISIBLE);
                } else {
                    dictCandidatesText.setVisibility(View.GONE);
                }
            });
        }, "dict-candidates").start();
    }

    private void bindBackupActions() {
        View exportButton = findViewById(R.id.btn_backup_export);
        if (exportButton != null) {
            exportButton.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/json");
                intent.putExtra(Intent.EXTRA_TITLE, "aura-backup.json");
                backupExportLauncher.launch(intent);
            });
        }
        View importButton = findViewById(R.id.btn_backup_import);
        if (importButton != null) {
            importButton.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/json");
                backupImportLauncher.launch(intent);
            });
        }
    }

    private void openOnClick(int viewId, Class<?> target) {
        findViewById(viewId).setOnClickListener(v -> startActivity(new Intent(this, target)));
    }

    private void bindMarkerSwitches() {
        bindMarkerSwitch(R.id.switch_auto_record, MarkerStore.AUTO_RECORD, false);
        bindMarkerSwitch(R.id.switch_select_transcription, MarkerStore.SELECT_TRANSCRIPTION, false);
        bindMarkerSwitch(R.id.switch_pause_audio, MarkerStore.PAUSE_AUDIO, false);
        bindMarkerSwitch(R.id.switch_record_background, MarkerStore.STOP_ON_HIDE, true);
        bindMarkerSwitch(R.id.switch_auto_stop, MarkerStore.AUTO_STOP, false);
        bindCleanupSwitch();
    }

    /**
     * The dictation-cleanup switch is a flag marker (absent = on), not an
     * existence marker, so it binds through {@link SettingsManager} like
     * the floating field-scope switch instead of {@link #bindMarkerSwitch}.
     * The Rust engine reads the same marker on every final dictation.
     */
    private void bindCleanupSwitch() {
        MaterialSwitch cleanupSwitch = findViewById(R.id.switch_dictation_cleanup);
        if (cleanupSwitch == null) return;
        cleanupSwitch.setChecked(new SettingsManager(this).isDictationCleanupEnabled());
        cleanupSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                new SettingsManager(this).setDictationCleanupEnabled(isChecked));
    }

    private void setupSubtitleLines() {
        RadioGroup subsLinesGroup = findViewById(R.id.rg_subtitle_lines);
        int subsLines = SubtitlePrefs.getMaxLines(this);
        if (subsLines == 4) {
            subsLinesGroup.check(R.id.rb_subs_4);
        } else if (subsLines == 0) {
            subsLinesGroup.check(R.id.rb_subs_all);
        } else {
            subsLinesGroup.check(R.id.rb_subs_2);
        }
        subsLinesGroup.setOnCheckedChangeListener((group, checkedId) -> {
            int lines = checkedId == R.id.rb_subs_4 ? 4
                    : checkedId == R.id.rb_subs_all ? 0 : 2;
            SubtitlePrefs.setMaxLines(this, lines);
        });
    }

    private void setupLanguageSpinner() {
        android.widget.Spinner languageSpinner = findViewById(R.id.spinner_language);
        if (languageSpinner != null) {
            java.util.List<String> languageTags = new java.util.ArrayList<>();
            languageTags.add(LocalePrefs.AUTO);
            languageTags.addAll(LocalePrefs.SUPPORTED);
            java.util.List<String> languageLabels = new java.util.ArrayList<>();
            for (String tag : languageTags) {
                if (LocalePrefs.AUTO.equals(tag)) {
                    languageLabels.add(getString(R.string.language_auto));
                } else {
                    languageLabels.add(LocalePrefs.nativeName(tag));
                }
            }
            android.widget.ArrayAdapter<String> languageAdapter =
                    new android.widget.ArrayAdapter<>(
                            this,
                            android.R.layout.simple_spinner_item,
                            languageLabels);
            languageAdapter.setDropDownViewResource(
                    android.R.layout.simple_spinner_dropdown_item);
            languageSpinner.setAdapter(languageAdapter);
            String currentTag = LocalePrefs.getTag(this);
            int selected = languageTags.indexOf(currentTag);
            final boolean[] languageInit = {true};
            languageSpinner.setSelection(Math.max(selected, 0), false);
            languageSpinner.setOnItemSelectedListener(
                    new android.widget.AdapterView.OnItemSelectedListener() {
                        @Override
                        public void onItemSelected(
                                android.widget.AdapterView<?> parent,
                                android.view.View view,
                                int position,
                                long id) {
                            if (languageInit[0]) {
                                languageInit[0] = false;
                                return;
                            }
                            String tag = languageTags.get(position);
                            if (!tag.equals(LocalePrefs.getTag(MainActivity.this))) {
                                LocalePrefs.setTag(MainActivity.this, tag);
                            }
                        }

                        @Override
                        public void onNothingSelected(
                                android.widget.AdapterView<?> parent) {}
                    });
        }
    }

    private void setupThemeGroup() {
        RadioGroup themeGroup = findViewById(R.id.rg_theme);
        switch (ThemePrefs.getMode(this)) {
            case AppCompatDelegate.MODE_NIGHT_NO:
                themeGroup.check(R.id.rb_theme_light);
                break;
            case AppCompatDelegate.MODE_NIGHT_YES:
                themeGroup.check(R.id.rb_theme_dark);
                break;
            default:
                themeGroup.check(R.id.rb_theme_system);
                break;
        }
        themeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            int newMode;
            if (checkedId == R.id.rb_theme_light) {
                newMode = AppCompatDelegate.MODE_NIGHT_NO;
            } else if (checkedId == R.id.rb_theme_dark) {
                newMode = AppCompatDelegate.MODE_NIGHT_YES;
            } else {
                newMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
            }
            if (newMode != ThemePrefs.getMode(this)) {
                ThemePrefs.setMode(this, newMode);
                if (isServiceRunning(FloatingOverlayService.class)) {
                    try {
                        startService(new Intent(this, FloatingOverlayService.class));
                    } catch (Throwable ignored) {}
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();

        updateVoiceInputStatus();
        refreshFloatingModeControls();
        refreshSetupCard();
        refreshMicModeControls();
        refreshHistory();
        refreshHomePipeline();
        refreshDictCandidates();

        maybeDownloadDebugModel();
        // A custom prompt created or deleted in the post-processing screen
        // must show up in the Style preset cards on return.
        if (styleLoaded) {
            loadStyleSection();
        }
    }

    // Floating-mode and mic-mode controls (feat/app-layer-dedup): the
    // views are looked up and their listeners created once in the bind
    // step (from onCreate); onResume only re-derives the displayed
    // state through the refresh step. Before this split, onResume ran
    // the full setup — findViewById plus fresh listeners — on every
    // return to the screen.
    private MaterialSwitch switchFloatingMode;
    private MaterialSwitch switchFieldScope;
    private RadioGroup rgMicMode;
    private CompoundButton.OnCheckedChangeListener floatingModeListener;
    private CompoundButton.OnCheckedChangeListener fieldScopeListener;
    private RadioGroup.OnCheckedChangeListener micModeListener;

    private void bindFloatingModeControls() {
        switchFloatingMode = findViewById(R.id.switch_floating_mode);
        Button btnOverlayPerm = findViewById(R.id.btn_floating_overlay_permission);
        Button btnAccessibilityPerm = findViewById(R.id.btn_floating_accessibility_permission);

        if (switchFloatingMode == null) return;

        bindPermissionButtons(btnOverlayPerm, btnAccessibilityPerm);

        floatingModeListener = (buttonView, isChecked) -> {
            if (!isChecked) {
                stopService(new Intent(this, FloatingOverlayService.class));
                return;
            }
            if (!Settings.canDrawOverlays(this)) {
                switchFloatingMode.setChecked(false);
                if (RestrictedSettingsGuide.showIfNeeded(this,
                        RestrictedSettingsGuide.Target.OVERLAY,
                        this::openOverlayPermissionSettings, null)) {
                    return;
                }
                UiNotify.longToast(this, R.string.floating_overlay_permission_msg);
                openOverlayPermissionSettings();
                return;
            }
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                pendingFloatingStart = true;
                switchFloatingMode.setChecked(false);
                floatingMicPermissionLauncher.launch(
                        new String[]{android.Manifest.permission.RECORD_AUDIO});
                return;
            }
            startFloatingService();
        };

        switchFieldScope = findViewById(R.id.switch_floating_field_scope);
        if (switchFieldScope != null) {
            fieldScopeListener = (buttonView, isChecked) -> {
                new SettingsManager(this).setFloatingFieldScopeEnabled(isChecked);
                if (!isServiceRunning(FloatingOverlayService.class)) return;
                try {
                    startService(new Intent(this, FloatingOverlayService.class)
                            .setAction(FloatingOverlayService.ACTION_REFRESH_SCOPE));
                } catch (Throwable t) {
                    Log.e(TAG, "Error refreshing the floating scope", t);
                }
            };
        }

        refreshFloatingModeControls();
    }

    // Set-up checklist on Home (piece 4.5): the model, the overlay
    // permission and — as an optional extra — Accessibility, each row
    // leading to the flow that completes it. The card hides itself
    // once the two essentials are in place; the Accessibility row is
    // an extra offered while the card is up, not a requirement (its
    // permanent home is the floating card in Settings).
    private View setupCard;
    private TextView setupModelBadge;
    private TextView setupOverlayBadge;
    private TextView setupAccessibilityBadge;

    private void bindSetupCard() {
        setupCard = findViewById(R.id.card_home_setup);
        setupModelBadge = findViewById(R.id.badge_setup_model);
        setupOverlayBadge = findViewById(R.id.badge_setup_overlay);
        setupAccessibilityBadge = findViewById(R.id.badge_setup_accessibility);
        if (setupCard == null) return;

        View modelRow = findViewById(R.id.row_setup_model);
        if (modelRow != null) modelRow.setOnClickListener(v -> {
            if (!ModelAvailability.isModelReady(getFilesDir())) {
                startActivity(new Intent(this, ModelsActivity.class));
            }
        });
        View overlayRow = findViewById(R.id.row_setup_overlay);
        if (overlayRow != null) overlayRow.setOnClickListener(v -> {
            if (Settings.canDrawOverlays(this)) return;
            if (RestrictedSettingsGuide.showIfNeeded(this,
                    RestrictedSettingsGuide.Target.OVERLAY,
                    this::openOverlayPermissionSettings, null)) {
                return;
            }
            openOverlayPermissionSettings();
        });
        View accessibilityRow = findViewById(R.id.row_setup_accessibility);
        if (accessibilityRow != null) accessibilityRow.setOnClickListener(v -> {
            if (FloatingDictationAccessibilityService.isEnabled()) return;
            try {
                startActivity(new Intent(this, AccessibilityDisclosureActivity.class));
            } catch (RuntimeException t) {
                Log.e(TAG, "Error opening the accessibility disclosure", t);
            }
        });
        refreshSetupCard();
    }

    private void refreshSetupCard() {
        if (setupCard == null) return;
        boolean modelReady = ModelAvailability.isModelReady(getFilesDir());
        boolean overlayGranted = Settings.canDrawOverlays(this);
        boolean accessibilityOn = FloatingDictationAccessibilityService.isEnabled();
        markSetupRow(setupModelBadge, modelReady, "1");
        markSetupRow(setupOverlayBadge, overlayGranted, "2");
        markSetupRow(setupAccessibilityBadge, accessibilityOn, "3");
        setupCard.setVisibility(modelReady && overlayGranted ? View.GONE : View.VISIBLE);
    }

    private void markSetupRow(TextView badge, boolean done, String number) {
        if (badge != null) badge.setText(done ? "✓" : number);
    }

    private void refreshFloatingModeControls() {
        if (switchFloatingMode == null || floatingModeListener == null) return;

        switchFloatingMode.setOnCheckedChangeListener(null);
        boolean canOverlay = Settings.canDrawOverlays(this);
        switchFloatingMode.setChecked(canOverlay && isServiceRunning(FloatingOverlayService.class));
        switchFloatingMode.setOnCheckedChangeListener(floatingModeListener);

        if (switchFieldScope != null && fieldScopeListener != null) {
            switchFieldScope.setOnCheckedChangeListener(null);
            switchFieldScope.setChecked(new SettingsManager(this).isFloatingFieldScopeEnabled());
            switchFieldScope.setOnCheckedChangeListener(fieldScopeListener);
        }
    }

    private void bindPermissionButtons(Button btnOverlayPerm, Button btnAccessibilityPerm) {
        if (btnOverlayPerm != null) btnOverlayPerm.setOnClickListener(v -> {
            if (RestrictedSettingsGuide.showIfNeeded(this,
                    RestrictedSettingsGuide.Target.OVERLAY,
                    this::openOverlayPermissionSettings, null)) {
                return;
            }
            openOverlayPermissionSettings();
        });
        if (btnAccessibilityPerm != null) {
            btnAccessibilityPerm.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(this, AccessibilityDisclosureActivity.class));
                } catch (RuntimeException t) {
                    Log.e(TAG, "Error opening the accessibility disclosure", t);
                }
            });
        }
    }

    private void openOverlayPermissionSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            Log.e(TAG, "Error opening overlay permission settings", t);
        }
    }

    private void bindMicModeControls() {
        rgMicMode = findViewById(R.id.rg_mic_mode);
        if (rgMicMode == null) return;

        micModeListener = (group, checkedId) -> {
            String newMode;
            if (checkedId == R.id.rb_mic_bluetooth) {
                newMode = AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                                != PackageManager.PERMISSION_GRANTED) {
                    permissionsLauncher.launch(new String[]{android.Manifest.permission.BLUETOOTH_CONNECT});
                }
            } else if (checkedId == R.id.rb_mic_builtin) {
                newMode = AudioDeviceManager.MIC_MODE_BUILTIN_ONLY;
            } else {
                newMode = AudioDeviceManager.MIC_MODE_AUTO;
            }
            new SettingsManager(this).setMicMode(newMode);
            updateConnectedMicsList();
        };
        rgMicMode.setOnCheckedChangeListener(micModeListener);

        refreshMicModeControls();
    }

    private void refreshMicModeControls() {
        if (rgMicMode == null || micModeListener == null) return;

        AudioDeviceManager.withMicMode(this, currentMode -> {
            if (isFinishing() || isDestroyed()) return;
            rgMicMode.setOnCheckedChangeListener(null);
            if (AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY.equals(currentMode)) {
                rgMicMode.check(R.id.rb_mic_bluetooth);
            } else if (AudioDeviceManager.MIC_MODE_AUTO.equals(currentMode)) {
                rgMicMode.check(R.id.rb_mic_auto);
            } else {
                rgMicMode.check(R.id.rb_mic_builtin);
            }
            rgMicMode.setOnCheckedChangeListener(micModeListener);
        });

        updateConnectedMicsList();
    }

    private void updateConnectedMicsList() {
        TextView txtConnected = findViewById(R.id.text_connected_mics);
        if (txtConnected == null) return;

        List<String> connected = AudioDeviceManager.getConnectedInputDevices(this);
        if (!connected.isEmpty()) {
            StringBuilder sb = new StringBuilder(getString(R.string.desc_audio_input));
            sb.append("\n\n").append(getString(R.string.mic_connected_label)).append(" ");
            sb.append(TextUtils.join(", ", connected));
            txtConnected.setText(sb.toString());
        } else {
            txtConnected.setText(R.string.desc_audio_input);
        }
    }

    private final AudioRecordBridge micTestBridge = new AudioRecordBridge();
    private boolean isMicTesting = false;

    private void setupMicDiagnostics() {
        com.google.android.material.button.MaterialButton btnTest = findViewById(R.id.btn_mic_test);
        TextView txtDevice = findViewById(R.id.text_active_mic_device);
        if (btnTest == null) return;

        if (txtDevice != null) {
            String activeName = AudioDeviceManager.getActiveInputDeviceName(this);
            txtDevice.setText(getString(R.string.mic_test_active_device, activeName));
        }

        btnTest.setOnClickListener(v -> {
            if (isMicTesting) {
                stopMicTest();
            } else {
                startMicTest();
            }
        });
    }

    private void startMicTest() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionsLauncher.launch(new String[]{android.Manifest.permission.RECORD_AUDIO});
            return;
        }

        AudioDeviceManager.withMicMode(this, this::startMicTestWithMode);
    }

    private void startMicTestWithMode(String micMode) {
        if (isFinishing() || isDestroyed()) return;

        com.google.android.material.button.MaterialButton btnTest = findViewById(R.id.btn_mic_test);
        MicLevelView levelView = findViewById(R.id.mic_test_level_view);
        ImageView micIcon = findViewById(R.id.mic_test_icon);
        TextView txtDevice = findViewById(R.id.text_active_mic_device);

        boolean started = micTestBridge.start(this, micMode, new AudioRecordBridge.Callback() {
            @Override
            public void onAudioChunk(java.nio.ByteBuffer directBuffer, int bytesRead) {}

            @Override
            public void onAudioLevel(float level) {
                runOnUiThread(() -> {
                    if (levelView != null && isMicTesting) levelView.setLevel(level);
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> stopMicTest());
            }
        });

        if (started) {
            isMicTesting = true;
            if (btnTest != null) btnTest.setText(R.string.mic_test_btn_stop);
            if (txtDevice != null) {
                String activeName = AudioDeviceManager.getActiveInputDeviceName(this);
                txtDevice.setText(getString(R.string.mic_test_active_device, activeName));
            }
            if (micIcon != null) {
                boolean isBt = AudioDeviceManager.shouldShowHeadsetIcon(this);
                micIcon.setImageResource(isBt ? R.drawable.ic_headset : R.drawable.ic_mic);
            }
        } else {
            AudioDeviceManager.releaseMicrophone(this);
        }
    }

    private void stopMicTest() {
        if (!isMicTesting) return;
        isMicTesting = false;
        micTestBridge.stop();
        AudioDeviceManager.releaseMicrophone(this);

        com.google.android.material.button.MaterialButton btnTest = findViewById(R.id.btn_mic_test);
        MicLevelView levelView = findViewById(R.id.mic_test_level_view);
        ImageView micIcon = findViewById(R.id.mic_test_icon);

        if (btnTest != null) btnTest.setText(R.string.mic_test_btn_start);
        if (levelView != null) levelView.setLevel(0f);
        if (micIcon != null) micIcon.setImageResource(R.drawable.ic_mic);
    }

    private void startFloatingService() {
        Intent serviceIntent = new Intent(this, FloatingOverlayService.class)
                .setAction(FloatingOverlayService.ACTION_START);
        ContextCompat.startForegroundService(this, serviceIntent);
    }

    private boolean isServiceRunning(Class<?> serviceClass) {
        if (FloatingOverlayService.class.equals(serviceClass)) return FloatingOverlayService.isRunning();
        return false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopMicTest();
    }

    @Override
    protected void onDestroy() {
        ModelDownloadService.removeListener(firstRunDownloadListener);
        stopMicTest();
        super.onDestroy();
    }

    private void updateVoiceInputStatus() {
        boolean micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;

        if (!micGranted) {
            setVoiceStatus(false, getString(R.string.voice_status_need_mic));
            voiceGrantButton.setVisibility(View.VISIBLE);
            voiceTryButton.setEnabled(false);
            return;
        }

        voiceGrantButton.setVisibility(View.GONE);
        voiceTryButton.setEnabled(true);

        if (isOurAppDefaultRecognizer()) {
            setVoiceStatus(true, getString(R.string.voice_status_ready));
        } else {
            setVoiceStatus(false, getString(R.string.voice_status_almost));
        }
    }

    private boolean isOurAppDefaultRecognizer() {
        Intent recog = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        ResolveInfo resolved = getPackageManager()
                .resolveActivity(recog, PackageManager.MATCH_DEFAULT_ONLY);
        return resolved != null && resolved.activityInfo != null
                && getPackageName().equals(resolved.activityInfo.packageName);
    }

    private void setVoiceStatus(boolean ready, String message) {
        voiceStatusText.setText(message);
        voiceStatusIcon.setImageResource(ready ? R.drawable.ic_check_circle : R.drawable.ic_error);
        int tint = ready
                ? ContextCompat.getColor(this, R.color.status_ok)
                : themeColor(androidx.appcompat.R.attr.colorError);
        ImageViewCompat.setImageTintList(voiceStatusIcon, ColorStateList.valueOf(tint));

        voiceStatusIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private int themeColor(int attrRes) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attrRes, tv, true);
        return tv.resourceId != 0 ? ContextCompat.getColor(this, tv.resourceId) : tv.data;
    }

    private void launchVoiceTest() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        try {
            voiceTestLauncher.launch(intent);
        } catch (android.content.ActivityNotFoundException e) {
            Log.w(TAG, "No RECOGNIZE_SPEECH handler", e);
            snackbar(getString(R.string.voice_test_failed));
        }
    }

    private void showHelpDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.voice_help_title)
                .setMessage(R.string.voice_help_body)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void snackbar(String message) {
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show();
    }

    /**
     * Wispr-style home (feat/wispr-home): the stats card, the "Start
     * dictating!" card and the Today list live above the settings cards.
     * The start button only flips the floating-bubble switch, so the existing
     * overlay/mic permission flow runs unchanged.
     */
    private void bindHomeHistory() {
        homeStatsWordsText = findViewById(R.id.text_home_stats_words);
        homeStatsDetailText = findViewById(R.id.text_home_stats_detail);
        homeHistoryList = findViewById(R.id.layout_home_history);
        homeHistoryEmptyText = findViewById(R.id.text_home_history_empty);
        homeHistorySearch = findViewById(R.id.edit_home_history_search);
        if (homeHistorySearch != null) {
            homeHistorySearch.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    renderHistoryList();
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });
        }

        // Tapping the stats card opens the Insights screen; the card's
        // numbers and the rest of Home behave exactly as before.
        View statsCard = findViewById(R.id.card_home_stats);
        if (statsCard != null) {
            statsCard.setOnClickListener(v -> startActivity(
                    new android.content.Intent(this, InsightsActivity.class)));
        }
        Button startButton = findViewById(R.id.btn_home_start_dictating);
        if (startButton != null) {
            startButton.setOnClickListener(v -> {
                MaterialSwitch floatingSwitch = findViewById(R.id.switch_floating_mode);
                if (floatingSwitch != null) floatingSwitch.setChecked(true);
            });
        }
        View clearButton = findViewById(R.id.btn_home_history_clear);
        if (clearButton != null) clearButton.setOnClickListener(v -> clearHistory());

        // Honest zero state until the first load lands.
        renderHistory(new ArrayList<>());
        refreshHistory();
    }

    private void bindHomePipeline() {
        homePipelineStatusText = findViewById(R.id.text_home_pipeline_status);
        homePipelineFixButton = findViewById(R.id.btn_home_pipeline_fix);
        refreshHomePipeline();
    }

    /**
     * Pipeline status line (Wispr-parity Block 1): the state is whatever
     * {@link SettingsManager#readPostProcessEnabled} resolves — the line
     * never claims refinement the resolver says cannot run. When it
     * resolves off, the fix button either enables the on-device cleanup
     * directly (a usable local model is present) or opens the
     * post-processing screen where a provider can be set up.
     */
    private void refreshHomePipeline() {
        if (homePipelineStatusText == null) return;
        final int generation = homePipelineGeneration.incrementAndGet();
        SettingsManager settings = new SettingsManager(this);
        settings.readPostProcessEnabled(this::runOnUiThread, enabled -> {
            if (isFinishing() || isDestroyed()) return;
            if (generation != homePipelineGeneration.get()) return;
            renderHomePipeline(settings, generation, enabled);
        });
    }

    private void renderHomePipeline(SettingsManager settings, int generation,
                                    boolean enabled) {
        if (homePipelineStatusText == null || homePipelineFixButton == null) return;
        if (enabled) {
            homePipelineStatusText.setText(R.string.home_pipeline_cleaned);
            homePipelineFixButton.setOnClickListener(null);
            homePipelineFixButton.setVisibility(View.GONE);
            return;
        }
        homePipelineStatusText.setText(R.string.home_pipeline_raw);
        homePipelineFixButton.setVisibility(View.GONE);
        // Which fix exists depends on the device: probe off the UI thread,
        // then arm the button (a stale probe never overwrites a newer one).
        new Thread(() -> {
            final String model = RefinementActivation.probeActivatableModel(settings);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (generation != homePipelineGeneration.get()) return;
                if (homePipelineFixButton == null) return;
                if (model != null) {
                    homePipelineFixButton.setText(R.string.home_pipeline_turn_on);
                    homePipelineFixButton.setOnClickListener(v -> {
                        RefinementActivation.activateWithModel(settings, model);
                        UiNotify.longToast(this, R.string.refine_activated_toast);
                        refreshHomePipeline();
                    });
                } else {
                    homePipelineFixButton.setText(R.string.home_pipeline_set_up);
                    homePipelineFixButton.setOnClickListener(v -> startActivity(
                            new Intent(this, PostProcessSettingsActivity.class)));
                }
                homePipelineFixButton.setVisibility(View.VISIBLE);
            });
        }, "home-pipeline-probe").start();
    }

    /** Loads the history off the UI thread; the file is small but disk I/O
     *  never belongs on the main thread (StrictMode, AGENTS.md §7). */
    private void refreshHistory() {
        if (homeStatsWordsText == null) return;
        new Thread(() -> {
            final List<DictationHistory.Entry> entries =
                    DictationHistory.load(getFilesDir());
            runOnUiThread(() -> renderHistory(entries));
        }, "dictation-history-load").start();
    }

    private void renderHistory(List<DictationHistory.Entry> entries) {
        if (homeStatsWordsText == null || homeHistoryList == null) return;
        historyEntries = entries != null ? entries : new ArrayList<>();
        long totalWords = DictationHistory.totalWords(historyEntries);
        homeStatsWordsText.setText(getString(R.string.home_stats_words,
                NumberFormat.getIntegerInstance().format(totalWords)));
        List<DictationHistory.Entry> todayEntries =
                DictationHistory.today(historyEntries, System.currentTimeMillis());
        homeStatsDetailText.setText(getString(R.string.home_stats_detail,
                historyEntries.size(), todayEntries.size()));
        renderHistoryList();
    }

    /**
     * The full history (feat/history-complete): every stored entry, newest
     * first, grouped under day headers (Today / Yesterday / date) and
     * filtered by the search box. Stats above always describe the whole
     * history, never the filtered view.
     */
    private void renderHistoryList() {
        if (homeHistoryList == null || homeHistoryEmptyText == null) return;
        String query = homeHistorySearch != null
                ? homeHistorySearch.getText().toString() : "";
        List<DictationHistory.Entry> visible =
                DictationHistory.search(historyEntries, query);

        homeHistoryList.removeAllViews();
        if (visible.isEmpty()) {
            homeHistoryEmptyText.setText(historyEntries.isEmpty()
                    ? R.string.home_history_empty : R.string.home_history_no_results);
            homeHistoryEmptyText.setVisibility(View.VISIBLE);
            return;
        }
        homeHistoryEmptyText.setVisibility(View.GONE);

        LayoutInflater inflater = getLayoutInflater();
        long now = System.currentTimeMillis();
        long previousDayStamp = Long.MIN_VALUE;
        for (DictationHistory.Entry entry : visible) {
            if (previousDayStamp == Long.MIN_VALUE
                    || !DictationHistory.isSameDay(entry.timestampMillis, previousDayStamp)) {
                previousDayStamp = entry.timestampMillis;
                View header = inflater.inflate(
                        R.layout.item_history_day, homeHistoryList, false);
                ((TextView) header.findViewById(R.id.text_history_day))
                        .setText(historyDayLabel(entry.timestampMillis, now));
                homeHistoryList.addView(header);
            }
            View row = inflater.inflate(R.layout.item_dictation, homeHistoryList, false);
            ((TextView) row.findViewById(R.id.text_dictation_text)).setText(entry.text);
            ((TextView) row.findViewById(R.id.text_dictation_time)).setText(
                    android.text.format.DateFormat.getTimeFormat(this)
                            .format(new java.util.Date(entry.timestampMillis)));
            // Raw comparison (feat/history-raw-final): entries that stored
            // a distinct raw transcript get a toggle that reveals it under
            // the delivered text — what the ASR heard vs what the pipeline
            // delivered. Entries without one render exactly as before.
            TextView rawToggle = row.findViewById(R.id.text_dictation_raw_toggle);
            View rawBlock = row.findViewById(R.id.layout_dictation_raw);
            if (entry.hasRawText() && rawToggle != null && rawBlock != null) {
                ((TextView) row.findViewById(R.id.text_dictation_raw))
                        .setText(entry.rawText);
                rawToggle.setText(R.string.home_history_show_raw);
                rawToggle.setVisibility(View.VISIBLE);
                rawToggle.setOnClickListener(v -> {
                    boolean show = rawBlock.getVisibility() != View.VISIBLE;
                    rawBlock.setVisibility(show ? View.VISIBLE : View.GONE);
                    rawToggle.setText(show ? R.string.home_history_hide_raw
                            : R.string.home_history_show_raw);
                });
            }
            row.setOnClickListener(v -> copyDictation(entry.text));
            View deleteButton = row.findViewById(R.id.btn_dictation_delete);
            if (deleteButton != null) {
                deleteButton.setOnClickListener(v -> deleteHistoryEntry(entry));
            }
            homeHistoryList.addView(row);
        }
    }

    private String historyDayLabel(long timestampMillis, long nowMillis) {
        if (DictationHistory.isSameDay(timestampMillis, nowMillis)) {
            return getString(R.string.home_history_today);
        }
        long yesterday = nowMillis - 24L * 60 * 60 * 1000;
        if (DictationHistory.isSameDay(timestampMillis, yesterday)) {
            return getString(R.string.home_history_yesterday);
        }
        return android.text.format.DateFormat.getDateFormat(this)
                .format(new java.util.Date(timestampMillis));
    }

    /** Per-entry delete: store mutation and reload run off the UI thread. */
    private void deleteHistoryEntry(DictationHistory.Entry entry) {
        new Thread(() -> {
            DictationHistory.deleteEntry(getFilesDir(), entry);
            final List<DictationHistory.Entry> entries =
                    DictationHistory.load(getFilesDir());
            runOnUiThread(() -> renderHistory(entries));
        }, "dictation-history-delete").start();
    }

    private void copyDictation(String text) {
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(
                    android.content.ClipData.newPlainText("dictation", text));
        }
        snackbar(getString(R.string.a11y_copied_to_clipboard));
    }

    private void clearHistory() {
        MarkerIo.executor().execute(() -> {
            MarkerFileHelper.delete(this, DictationHistory.FILE_NAME);
            runOnUiThread(this::refreshHistory);
        });
    }

    private void bindMarkerSwitch(int switchId, String fileName, boolean inverted) {
        CompoundButton sw = findViewById(switchId);
        sw.setChecked(MarkerFileHelper.exists(this, fileName) != inverted);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            boolean shouldExist = isChecked != inverted;
            MarkerIo.setExistsAsync(this, fileName, shouldExist);
        });
    }

    private void checkAndRequestPermissions() {
        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(android.Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                        != PackageManager.PERMISSION_GRANTED) {
            needed.add(android.Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (!needed.isEmpty()) permissionsLauncher.launch(needed.toArray(new String[0]));
    }

    public void onStatusUpdate(String status) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            // The engine's status strings are free-form English; like the
            // Models screen, classify them (ModelStatusText) and show one
            // localised line — the raw string goes to the log, never to
            // this card.
            ModelStatusText.Kind kind = ModelStatusText.classify(status);
            if (kind == ModelStatusText.Kind.PROBLEM) {
                Log.w(TAG, "Engine reported a model problem: " + status);
            }
            switch (kind) {
                case READY:
                    statusText.setText(R.string.status_ready);
                    break;
                case LOADING:
                    statusText.setText(R.string.models_loading);
                    break;
                default:
                    statusText.setText(R.string.models_status_problem);
                    break;
            }

            if (status != null && status.startsWith("Ready")) {
                startSubsButton.setEnabled(true);
            }
        });
    }

    private void maybeDownloadDebugModel() {
        ModelDownloadService.Snapshot snapshot = ModelDownloadService.snapshot();
        if (snapshot.isActive()) {
            // A download is already running: never stack the chooser on
            // top of it. A single speech-model download is adopted as
            // the first-run one, so its completion still loads the
            // engine when this screen comes back (e.g. after rotation).
            statusText.setText(R.string.debug_model_downloading);
            if (snapshot.kind == ModelDownloadService.Kind.ASR
                    && snapshot.packTitle == null) {
                pendingFirstRunKey = snapshot.modelKey;
            } else if (snapshot.packTitle != null) {
                // A pack install is adopted the same way, so its
                // completion still loads the engine when this screen
                // comes back.
                pendingFirstRunPackTitle = snapshot.packTitle;
            }
            if (snapshot.packTitle != null) {
                // A pack install is running (from here or from the
                // Models screen): wait on it the same way, so its
                // completion still loads the engine.
                pendingFirstRunPackTitle = snapshot.packTitle;
            }
            return;
        }
        if (pendingFirstRunDownload) {
            // The notification-permission answer is about to start the
            // chosen download; probing again here would only re-show
            // the chooser on top of it.
            return;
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
            statusText.setText(R.string.debug_model_downloading);
            return;
        }
        if (pendingFirstRunPackTitle != null) {
            // Same asynchronous gap as the loose path, for a pack
            // install handed to the service: its outcome arrives via
            // onFirstRunPackState.
            statusText.setText(R.string.debug_model_downloading);
            return;
        }
        if (modelChooserShowing) return;

        if (modelProbeInFlight) return;
        modelProbeInFlight = true;

        statusText.setText(R.string.status_checking);

        final int generation = modelProbeGeneration.incrementAndGet();

        new Thread(() -> {
            final boolean ready = ModelAvailability.isModelReady(getFilesDir());
            runOnUiThread(() -> {
                modelProbeInFlight = false;

                if (isFinishing() || isDestroyed()) return;

                if (generation != modelProbeGeneration.get()) return;
                if (ready) {
                    initNative(this);
                } else {
                    showModelChooser(null);
                }
            });
        }, "model-probe").start();
    }

    private void showModelChooser(String error) {
        if (modelChooserShowing || isFinishing() || isDestroyed()) return;
        String body = getString(R.string.model_choice_body);
        if (error != null && !error.isEmpty()) body = error + "\n\n" + body;
        View content = getLayoutInflater().inflate(R.layout.dialog_model_choice, null);
        int[] optionIds = { R.id.model_option_parakeet, R.id.model_option_nemotron };
        int[] labelIds = {
                R.id.model_option_parakeet_label, R.id.model_option_nemotron_label
        };
        int[] badgeIds = {
                R.id.model_option_parakeet_badge, R.id.model_option_nemotron_badge
        };
        int[] gradeIds = {
                R.id.model_option_parakeet_grade, R.id.model_option_nemotron_grade
        };
        int[] labelRes = {
                R.string.model_choice_parakeet, R.string.model_choice_nemotron
        };
        String[] modelKeys = {
                ModelLanguageGrades.PARAKEET_V3, ModelLanguageGrades.NEMOTRON
        };
        ModelRecommendation.Choice recommended =
                ModelRecommendation.recommendForDevice(this);
        String languageTag = Locale.getDefault().toLanguageTag();
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.model_choice_title)
                .setMessage(body)
                .setView(content)
                .setNegativeButton(R.string.debug_model_cancel,
                        (d, w) -> statusText.setText(R.string.debug_model_cancelled))
                .setCancelable(false)
                .create();
        dialog.setOnDismissListener(d -> modelChooserShowing = false);
        for (int i = 0; i < modelKeys.length; i++) {
            // Both options resolve from the download catalog: URL, file
            // name, exact size and pinned SHA-256 live only there, so
            // the first run can never drift from the verified pins.
            ModelDownloadCatalog.Entry entry =
                    ModelDownloadCatalog.forKey(modelKeys[i]);
            if (entry == null) continue;
            final String modelKey = modelKeys[i];
            ((TextView) content.findViewById(labelIds[i]))
                    .setText(getString(labelRes[i], formatModelSize(entry.sizeBytes)));
            // The badge line names the surface the model serves (from
            // ModelSurfaceRecommendation), with the device recommendation
            // appended when this phone's pick is this card. It lives on
            // its own line so it is never repeated inside the grade line
            // (pass null as recommendedKey there).
            ModelSurfaceRecommendation.Surface surface =
                    ModelSurfaceRecommendation.surfaceForKey(modelKey);
            String badgeText = getString(surface == ModelSurfaceRecommendation.Surface.BUBBLE
                    ? R.string.model_choice_for_bubble
                    : R.string.model_choice_for_keyboard);
            if (modelKey.equals(ModelRecommendation.modelKeyFor(recommended))) {
                badgeText += " · " + getString(R.string.model_badge_recommended);
            }
            TextView badge = content.findViewById(badgeIds[i]);
            badge.setText(badgeText);
            badge.setVisibility(View.VISIBLE);
            TextView gradeView = content.findViewById(gradeIds[i]);
            String gradeLine = ModelLanguageGrades.formatGradeLine(
                    getResources(), languageTag, modelKeys[i], null);
            if (gradeLine == null) {
                gradeView.setVisibility(View.GONE);
            } else {
                gradeView.setText(gradeLine);
                gradeView.setVisibility(View.VISIBLE);
            }
            content.findViewById(optionIds[i]).setOnClickListener(v -> {
                selectedModelKey = modelKey;
                dialog.dismiss();
                requestNotificationPermissionThenStartDownload();
            });
        }
        bindFirstRunPackOption(content, dialog);
        modelChooserShowing = true;
        dialog.show();
    }

    /**
     * The chooser's pack subsection (Miguel's layout): below the divider,
     * this phone's recommended pack — speech model plus its cleanup
     * companion — choosable in the same popup. The recommendation comes
     * from {@link ModelPacks} for the device tier, never from a second
     * logic here; picking it hands the resolved pack to the same
     * first-run download flow as the Models screen (the service skips
     * pieces already installed in verified form and activates the pair
     * on full success), by way of the style step.
     */
    private void bindFirstRunPackOption(View content, AlertDialog dialog) {
        DeviceMemoryPolicy.RamTier tier = new SettingsManager(this).getDeviceRamTier();
        ModelPacks.ResolvedPack resolved = ModelPacks.resolve(
                ModelPacks.recommendedPackForTier(tier), tier);
        ModelDownloadCatalog.Entry asr = resolved != null
                ? ModelDownloadCatalog.forKey(resolved.def.asrKey) : null;
        LlmDownloadCatalog.Entry llm = resolved != null
                ? LlmDownloadCatalog.forKey(resolved.llmKey) : null;
        if (resolved == null || !resolved.installable() || asr == null || llm == null) {
            // No installable recommended pack for this phone: the whole
            // subsection (divider, header, card) stays out of the popup.
            content.findViewById(R.id.model_choice_divider).setVisibility(View.GONE);
            content.findViewById(R.id.model_choice_pack_header).setVisibility(View.GONE);
            content.findViewById(R.id.model_option_pack).setVisibility(View.GONE);
            return;
        }
        ((TextView) content.findViewById(R.id.model_option_pack_label)).setText(
                getString(packTitleRes(resolved.def.id)) + " · "
                        + formatModelSize(resolved.totalBytes()));
        TextView packBadge = content.findViewById(R.id.model_option_pack_badge);
        packBadge.setText(R.string.model_choice_pack_badge);
        packBadge.setVisibility(View.VISIBLE);
        String desc = getString(R.string.model_choice_pack_desc);
        if (resolved.availability == ModelPacks.Availability.AVAILABLE_DEGRADED) {
            desc += " " + getString(R.string.modelpack_degraded_note, llm.displayName);
        }
        TextView packDesc = content.findViewById(R.id.model_option_pack_desc);
        packDesc.setText(desc);
        packDesc.setVisibility(View.VISIBLE);
        content.findViewById(R.id.model_option_pack).setOnClickListener(v -> {
            if (resolved.def.extraAsrKey != null) {
                // The one pack with an engine choice: ask which
                // speech model(s) to install before the style step.
                showFirstRunEngineChoice(resolved, dialog);
                return;
            }
            selectedFirstRunPack = resolved;
            dialog.dismiss();
            showFirstRunStyleStep();
        });
    }

    /**
     * The first-run form of the Standard pack's engine choice (the
     * same choice the Models screen offers): each speech model alone,
     * with its size and the surface it serves, or both together.
     * Picking one hands that variant to the style step and the
     * download, exactly like picking the pack itself does.
     */
    private void showFirstRunEngineChoice(ModelPacks.ResolvedPack resolved,
                                          AlertDialog chooserDialog) {
        DeviceMemoryPolicy.RamTier tier = new SettingsManager(this).getDeviceRamTier();
        java.util.List<ModelPacks.ResolvedPack> options = new java.util.ArrayList<>();
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (String key : resolved.def.asrKeys()) {
            ModelPacks.ResolvedPack variant =
                    ModelPacks.resolveVariant(resolved.def.id, tier, key);
            if (variant == null || !variant.installable()) continue;
            ModelDownloadCatalog.Entry entry = ModelDownloadCatalog.forKey(key);
            if (entry == null) continue;
            options.add(variant);
            boolean live = key.equals(ModelLanguageGrades.NEMOTRON);
            labels.add(getString(live
                            ? R.string.modelpack_engine_nemotron
                            : R.string.modelpack_engine_parakeet)
                    + " · " + formatModelSize(variant.totalBytes())
                    + " — " + getString(live
                            ? R.string.modelpack_engine_trait_live
                            : R.string.modelpack_engine_trait_phrases));
        }
        options.add(resolved);
        labels.add(getString(R.string.modelpack_engine_both) + " · "
                + formatModelSize(resolved.totalBytes()));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.modelpack_choose_engine_title)
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    selectedFirstRunPack = options.get(which);
                    chooserDialog.dismiss();
                    showFirstRunStyleStep();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }


    /**
     * The first-run step that follows the pack choice: the same style
     * chip row as in Settings (Formal / Casual / Very casual /
     * Custom), with Casual preselected. Continuing applies the checked
     * style and starts the download; skipping leaves the shipped
     * default template as the implicit base. Either way the step costs
     * one tap and never blocks the download the user already chose.
     */
    private void showFirstRunStyleStep() {
        if (isFinishing() || isDestroyed()) {
            requestNotificationPermissionThenStartDownload();
            return;
        }
        View content = getLayoutInflater().inflate(R.layout.dialog_first_run_style, null);
        ChipGroup chips = content.findViewById(R.id.first_run_chip_group_style);
        chips.check(R.id.first_run_chip_casual);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pp_style_chips_label)
                .setMessage(R.string.first_run_style_body)
                .setView(content)
                .setPositiveButton(R.string.first_run_style_continue, (d, w) ->
                        applyFirstRunStyle(StyleChips.firstRunProfile(
                                firstRunStyleTag(chips.getCheckedChipId()), false)))
                .setNegativeButton(R.string.first_run_style_skip, (d, w) ->
                        applyFirstRunStyle(StyleChips.firstRunProfile(null, true)))
                .setCancelable(false)
                .show();
    }

    private static String firstRunStyleTag(int chipId) {
        if (chipId == R.id.first_run_chip_formal) return PromptProfiles.FORMAL_ID;
        if (chipId == R.id.first_run_chip_casual) return PromptProfiles.CASUAL_ID;
        if (chipId == R.id.first_run_chip_very_casual) return PromptProfiles.VERY_CASUAL_ID;
        if (chipId == R.id.first_run_chip_custom) return StyleChips.CUSTOM_TAG;
        return null;
    }

    private void applyFirstRunStyle(String profileId) {
        new SettingsManager(this).setActivePromptProfileId(profileId);
        requestNotificationPermissionThenStartDownload();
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

    private static String formatModelSize(long bytes) {
        return Math.round(bytes / 1_000_000.0) + " MB";
    }

    private void requestNotificationPermissionThenStartDownload() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            pendingFirstRunDownload = true;
            downloadNotificationPermissionLauncher.launch(
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS});
            return;
        }
        startFirstRunDownload();
    }

    /**
     * Hands the chosen model to the download service, which fetches it
     * with the same SHA-256 verification, size cap and free-space rule
     * as every other in-app download and makes it the active model on
     * success; the service's own notification carries progress and the
     * Cancel action.
     */
    private void startFirstRunDownload() {
        if (selectedFirstRunPack != null) {
            startFirstRunPackDownload(selectedFirstRunPack);
            selectedFirstRunPack = null;
            return;
        }
        ModelDownloadCatalog.Entry entry =
                ModelDownloadCatalog.forKey(selectedModelKey);
        if (entry == null) return;
        if (ModelDownloadService.snapshot().isActive()) return;
        pendingFirstRunKey = entry.key;
        statusText.setText(R.string.debug_model_downloading);
        ModelDownloadService.startDownloadAndActivate(this, entry.key, null);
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
    private void startFirstRunPackDownload(ModelPacks.ResolvedPack pack) {
        ModelDownloadCatalog.Entry asr =
                ModelDownloadCatalog.forKey(pack.primaryAsrKey());
        String extraAsrKey = pack.asrKeys.length < 2 ? null : pack.asrKeys[1];
        LlmDownloadCatalog.Entry llm = LlmDownloadCatalog.forKey(pack.llmKey);
        if (asr == null || llm == null) return;
        if (ModelDownloadService.snapshot().isActive()) return;
        pendingFirstRunPackTitle = getString(packTitleRes(pack.def.id));
        statusText.setText(R.string.debug_model_downloading);
        ModelDownloadService.startPackDownload(this, pendingFirstRunPackTitle,
                pack.primaryAsrKey(), null, extraAsrKey, null, pack.llmKey, null,
                asr.fileName, llm.fileName);
    }

    /** States of the first-run download this screen is waiting on. */
    private void onFirstRunDownloadState(ModelDownloadService.Snapshot snapshot) {
        if (pendingFirstRunPackTitle != null) {
            onFirstRunPackState(snapshot);
            return;
        }
        if (isDestroyed() || pendingFirstRunKey == null
                || snapshot.kind != ModelDownloadService.Kind.ASR
                || !pendingFirstRunKey.equals(snapshot.modelKey)) {
            return;
        }
        switch (snapshot.status) {
            case DOWNLOADING:
            case VERIFYING:
                statusText.setText(R.string.debug_model_downloading);
                break;
            case DONE:
                pendingFirstRunKey = null;
                statusText.setText(R.string.debug_model_downloaded);
                initNative(this);
                // A loose first-run model lands the user on the ASR stage
                // alone; when a cleanup model is already on the device,
                // offer to switch refinement on instead of leaving it
                // dormant (Wispr-parity Block 1). Silent when there is
                // nothing to activate with.
                RefinementActivation.offerIfUseful(this, new SettingsManager(this),
                        this::runOnUiThread, this::refreshHomePipeline);
                break;
            case ERROR:
                pendingFirstRunKey = null;
                onModelDownloadFailed(getString(
                        snapshot.failure == ModelDownloadService.Failure.CHECKSUM
                                ? R.string.model_download_checksum_failed
                                : R.string.model_download_failed,
                        snapshot.displayName));
                break;
            case CANCELLED:
                pendingFirstRunKey = null;
                statusText.setText(R.string.debug_model_cancelled);
                break;
            default:
                break;
        }
    }

    /**
     * States of the first-run pack download: the queue's snapshots
     * carry the pack title and walk both pieces (speech model first,
     * companion second), so any snapshot with a pack title belongs to
     * the wait; only the terminal states settle it.
     */
    private void onFirstRunPackState(ModelDownloadService.Snapshot snapshot) {
        if (isDestroyed() || snapshot.packTitle == null) return;
        switch (snapshot.status) {
            case DOWNLOADING:
            case VERIFYING:
                statusText.setText(R.string.debug_model_downloading);
                break;
            case DONE:
                pendingFirstRunPackTitle = null;
                statusText.setText(R.string.debug_model_downloaded);
                initNative(this);
                break;
            case ERROR:
                pendingFirstRunPackTitle = null;
                onModelDownloadFailed(getString(
                        snapshot.failure == ModelDownloadService.Failure.CHECKSUM
                                ? R.string.model_download_checksum_failed
                                : R.string.model_download_failed,
                        snapshot.displayName));
                break;
            case CANCELLED:
                pendingFirstRunPackTitle = null;
                statusText.setText(R.string.debug_model_cancelled);
                break;
            default:
                break;
        }
    }

    private void onModelDownloadFailed(String reason) {
        String message = getString(R.string.debug_model_error, reason);
        statusText.setText(message);
        showModelChooser(message);
    }

    private native void initNative(MainActivity activity);
}
