package dev.notune.transcribe;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    private static final int REQ_DOWNLOAD_NOTIFICATIONS = 303;
    private static final String KEY_SETTINGS_TAB = "settings_tab";
    private SettingsTabs.Tab selectedSettingsTab = SettingsTabs.DEFAULT;
    // M3 home polish: true while setupSettingsTabs applies the restored tab,
    // so a rotation never scrolls away from the position the ScrollView
    // restores itself; only the user's own taps scroll to the tab content.
    private boolean suppressTabScroll;
    private boolean pendingFloatingStart = false;
    private boolean pendingDebugModelDownload = false;
    private volatile boolean debugDownloadChannelCreated = false;
    private static final String ACTION_CANCEL_DEBUG_DOWNLOAD =
            "dev.notune.transcribe.CANCEL_DEBUG_DOWNLOAD";
    private static final String DEBUG_DOWNLOAD_CHANNEL_ID = "DebugModelDownload";
    private static final int DEBUG_DOWNLOAD_NOTIFICATION_ID = 30303;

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
                if (pendingDebugModelDownload) {
                    pendingDebugModelDownload = false;

                    Boolean granted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ? result.get(android.Manifest.permission.POST_NOTIFICATIONS)
                            : null;
                    if (Boolean.FALSE.equals(granted)) snackbar(getString(R.string.debug_model_notification_denied));
                    startDebugModelDownload();
                }
            });

    private static final class ModelChoice {
        final String name;
        final String sha256;
        final String url;
        final long sizeBytes;
        final int labelRes;

        ModelChoice(String name, String sha256, String url, long sizeBytes, int labelRes) {
            this.name = name;
            this.sha256 = sha256;
            this.url = url;
            this.sizeBytes = sizeBytes;
            this.labelRes = labelRes;
        }
    }

    private static final ModelChoice PARAKEET_V3 = new ModelChoice(
            "parakeet-tdt-0.6b-v3-Q4_K_M.gguf",
            "b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181",
            "https://huggingface.co/handy-computer/parakeet-tdt-0.6b-v3-gguf/resolve/d8d8c32cb2017c57e5307767343e97870f8a7f53/parakeet-tdt-0.6b-v3-Q4_K_M.gguf?download=true",
            485425504L,
            R.string.model_choice_parakeet);

    private static final ModelChoice NEMOTRON = new ModelChoice(
            "nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf",
            "41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd",
            "https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf/resolve/53ce288f69326b415aeef030cfcb02a08a8096dd/nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf?download=true",
            495831520L,
            R.string.model_choice_nemotron);

    private static final ModelChoice[] RECOMMENDED_DOWNLOADS = { PARAKEET_V3, NEMOTRON };
    private static volatile ModelChoice selectedModel;

    private static final AtomicBoolean isDownloadingDebugModel = new AtomicBoolean(false);
    private static final AtomicBoolean cancelDebugModelDownload = new AtomicBoolean(false);
    private static final Object debugModelFinalizationLock = new Object();
    private static volatile okhttp3.Call debugModelCall;

    private static volatile java.lang.ref.WeakReference<MainActivity> sActiveInstance =
            new java.lang.ref.WeakReference<>(null);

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

    // Wispr-style home (feat/wispr-home): stats card + Today list.
    private TextView homeStatsWordsText;
    private TextView homeStatsDetailText;
    private LinearLayout homeHistoryList;
    private TextView homeHistoryEmptyText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        applyEdgeToEdgeInsets();
        bindHeaderActions();
        setupSettingsTabs(savedInstanceState);
        bindHomeHistory();
        bindMarkerSwitches();
        setupSubtitleLines();
        setupLanguageSpinner();
        setupThemeGroup();

        handleDownloadIntent(getIntent());

        updateVoiceInputStatus();
        setupFloatingModeControls();
        setupMicModeControls();
        setupMicDiagnostics();

        maybeDownloadDebugModel();
    }

    private void applyEdgeToEdgeInsets() {
        SystemBars.pad(findViewById(R.id.main_root));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_SETTINGS_TAB, selectedSettingsTab.ordinal());
    }

    /**
     * Settings tabs (feat/settings-tabs): one settings group at a time,
     * Appearance first. Only changes which cards are visible; every card
     * keeps its own wiring untouched. The selected tab survives rotation
     * through the saved instance state.
     */
    private void setupSettingsTabs(Bundle savedInstanceState) {
        TabLayout tabs = findViewById(R.id.tabs_settings);
        if (tabs == null) {
            return;
        }
        for (SettingsTabs.Tab tab : SettingsTabs.Tab.values()) {
            tabs.addTab(tabs.newTab().setText(tab.titleRes));
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                SettingsTabs.Tab selected = SettingsTabs.fromOrdinal(tab.getPosition());
                showSettingsTab(selected);
                if (!suppressTabScroll) {
                    scrollToTabContent(selected);
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                SettingsTabs.Tab selected = SettingsTabs.fromOrdinal(tab.getPosition());
                showSettingsTab(selected);
                if (!suppressTabScroll) {
                    scrollToTabContent(selected);
                }
            }
        });
        int selected = SettingsTabs.DEFAULT.ordinal();
        if (savedInstanceState != null) {
            selected = savedInstanceState.getInt(KEY_SETTINGS_TAB, selected);
        }
        suppressTabScroll = true;
        TabLayout.Tab initialTab = tabs.getTabAt(SettingsTabs.fromOrdinal(selected).ordinal());
        if (initialTab != null) {
            initialTab.select();
        }
        // Apply explicitly: select() is a no-op (and fires no listener) when
        // the tab is already selected, e.g. the first tab after addTab.
        showSettingsTab(SettingsTabs.fromOrdinal(selected));
        suppressTabScroll = false;
    }

    private void showSettingsTab(SettingsTabs.Tab tab) {
        selectedSettingsTab = tab;
        for (SettingsTabs.Tab candidate : SettingsTabs.Tab.values()) {
            for (int cardId : candidate.cardIds) {
                View card = findViewById(cardId);
                if (card != null) {
                    card.setVisibility(candidate == tab ? View.VISIBLE : View.GONE);
                }
            }
        }
    }

    /**
     * M3 home polish: tapping a tab brings that tab's settings into view.
     * The home cards (stats, start, Today) stay at the top of the single
     * scroll column and scroll away above; the tab bar stays fixed. The
     * scroll position is never forced back to the top, so the home cards
     * cannot snap back over the settings on every tab switch, and rotation
     * keeps the position the ScrollView restores itself. The first launch
     * does not scroll: the home is the landing screen.
     */
    private void scrollToTabContent(SettingsTabs.Tab tab) {
        if (tab.cardIds.length == 0) {
            return;
        }
        ScrollView scroll = findViewById(R.id.scroll_main);
        View firstCard = findViewById(tab.cardIds[0]);
        if (scroll == null || firstCard == null) {
            return;
        }
        scroll.post(() -> scroll.smoothScrollTo(0, firstCard.getTop()));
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

        findViewById(R.id.btn_subs_advanced).setOnClickListener(v -> showSubsAdvancedDialog());
        openOnClick(R.id.btn_models, ModelsActivity.class);
        openOnClick(R.id.btn_post_process, PostProcessSettingsActivity.class);
        openOnClick(R.id.btn_custom_words, CustomWordsActivity.class);
    }

    private void openOnClick(int viewId, Class<?> target) {
        findViewById(viewId).setOnClickListener(v -> startActivity(new Intent(this, target)));
    }

    private void bindMarkerSwitches() {
        bindMarkerSwitch(R.id.switch_auto_record, "auto_record", false);
        bindMarkerSwitch(R.id.switch_select_transcription, "select_transcription", false);
        bindMarkerSwitch(R.id.switch_pause_audio, "pause_audio", false);
        bindMarkerSwitch(R.id.switch_record_background, "stop_on_hide", true);
        bindMarkerSwitch(R.id.switch_auto_stop, "auto_stop", false);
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
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDownloadIntent(intent);
    }

    private void handleDownloadIntent(Intent intent) {
        if (intent != null && ACTION_CANCEL_DEBUG_DOWNLOAD.equals(intent.getAction())) {
            cancelDebugModelDownload();
            intent.setAction(null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        sActiveInstance = new java.lang.ref.WeakReference<>(this);

        updateVoiceInputStatus();
        setupFloatingModeControls();
        setupMicModeControls();
        refreshHistory();

        maybeDownloadDebugModel();
    }

    private void setupFloatingModeControls() {
        MaterialSwitch switchFloating = findViewById(R.id.switch_floating_mode);
        Button btnOverlayPerm = findViewById(R.id.btn_floating_overlay_permission);
        Button btnAccessibilityPerm = findViewById(R.id.btn_floating_accessibility_permission);

        if (switchFloating == null) return;

        bindPermissionButtons(btnOverlayPerm, btnAccessibilityPerm);
        setupFieldScopeSwitch();

        switchFloating.setOnCheckedChangeListener(null);
        boolean canOverlay = Settings.canDrawOverlays(this);
        switchFloating.setChecked(canOverlay && isServiceRunning(FloatingOverlayService.class));
        switchFloating.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!isChecked) {
                stopService(new Intent(this, FloatingOverlayService.class));
                return;
            }
            if (!Settings.canDrawOverlays(this)) {
                UiNotify.longToast(this, R.string.floating_overlay_permission_msg);
                openOverlayPermissionSettings();
                switchFloating.setChecked(false);
                return;
            }
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                pendingFloatingStart = true;
                switchFloating.setChecked(false);
                floatingMicPermissionLauncher.launch(
                        new String[]{android.Manifest.permission.RECORD_AUDIO});
                return;
            }
            startFloatingService();
        });
    }

    private void bindPermissionButtons(Button btnOverlayPerm, Button btnAccessibilityPerm) {
        if (btnOverlayPerm != null) btnOverlayPerm.setOnClickListener(v -> openOverlayPermissionSettings());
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

    private void setupFieldScopeSwitch() {
        MaterialSwitch switchFieldScope = findViewById(R.id.switch_floating_field_scope);
        if (switchFieldScope == null) return;
        switchFieldScope.setOnCheckedChangeListener(null);
        switchFieldScope.setChecked(new SettingsManager(this).isFloatingFieldScopeEnabled());
        switchFieldScope.setOnCheckedChangeListener((buttonView, isChecked) -> {
            new SettingsManager(this).setFloatingFieldScopeEnabled(isChecked);
            if (!isServiceRunning(FloatingOverlayService.class)) return;
            try {
                startService(new Intent(this, FloatingOverlayService.class)
                        .setAction(FloatingOverlayService.ACTION_REFRESH_SCOPE));
            } catch (Throwable t) {
                Log.e(TAG, "Error refreshing the floating scope", t);
            }
        });
    }

    private void setupMicModeControls() {
        RadioGroup rgMic = findViewById(R.id.rg_mic_mode);
        if (rgMic == null) return;

        SettingsManager sm = new SettingsManager(this);
        RadioGroup.OnCheckedChangeListener listener = (group, checkedId) -> {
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
            sm.setMicMode(newMode);
            updateConnectedMicsList();
        };
        rgMic.setOnCheckedChangeListener(listener);
        AudioDeviceManager.withMicMode(this, currentMode -> {
            if (isFinishing() || isDestroyed()) return;
            rgMic.setOnCheckedChangeListener(null);
            if (AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY.equals(currentMode)) {
                rgMic.check(R.id.rb_mic_bluetooth);
            } else if (AudioDeviceManager.MIC_MODE_AUTO.equals(currentMode)) {
                rgMic.check(R.id.rb_mic_auto);
            } else {
                rgMic.check(R.id.rb_mic_builtin);
            }
            rgMic.setOnCheckedChangeListener(listener);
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

        if (sActiveInstance.get() == this) sActiveInstance = new java.lang.ref.WeakReference<>(null);
    }

    @Override
    protected void onDestroy() {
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

    private void showSubsAdvancedDialog() {
        String allowCmd = "adb shell appops set --user 0 " + getPackageName()
                + " PROJECT_MEDIA allow";
        String resetCmd = "adb shell appops set --user 0 " + getPackageName()
                + " PROJECT_MEDIA default";
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.subs_advanced_title)
                .setMessage(getString(R.string.subs_advanced_body, allowCmd, resetCmd))
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.subs_advanced_copy, (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("adb", allowCmd));
                    snackbar(getString(R.string.subs_advanced_copied));
                })
                .show();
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
        long totalWords = DictationHistory.totalWords(entries);
        homeStatsWordsText.setText(getString(R.string.home_stats_words,
                NumberFormat.getIntegerInstance().format(totalWords)));
        List<DictationHistory.Entry> todayEntries =
                DictationHistory.today(entries, System.currentTimeMillis());
        homeStatsDetailText.setText(getString(R.string.home_stats_detail,
                entries.size(), todayEntries.size()));

        homeHistoryList.removeAllViews();
        homeHistoryEmptyText.setVisibility(
                todayEntries.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = getLayoutInflater();
        for (DictationHistory.Entry entry : todayEntries) {
            View row = inflater.inflate(R.layout.item_dictation, homeHistoryList, false);
            ((TextView) row.findViewById(R.id.text_dictation_text)).setText(entry.text);
            ((TextView) row.findViewById(R.id.text_dictation_time)).setText(
                    android.text.format.DateFormat.getTimeFormat(this)
                            .format(new java.util.Date(entry.timestampMillis)));
            row.setOnClickListener(v -> copyDictation(entry.text));
            homeHistoryList.addView(row);
        }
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
        new Thread(() -> {
            MarkerFileHelper.delete(this, DictationHistory.FILE_NAME);
            runOnUiThread(this::refreshHistory);
        }, "dictation-history-clear").start();
    }

    private void bindMarkerSwitch(int switchId, String fileName, boolean inverted) {
        CompoundButton sw = findViewById(switchId);
        sw.setChecked(MarkerFileHelper.exists(this, fileName) != inverted);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            boolean shouldExist = isChecked != inverted;
            new Thread(() -> MarkerFileHelper.setExists(this, fileName, shouldExist),
                    "marker-write").start();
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
            statusText.setText(status);

            if (status.startsWith("Ready")) startSubsButton.setEnabled(true);
        });
    }

    private void maybeDownloadDebugModel() {
        if (isDownloadingDebugModel.get()) {
            statusText.setText(R.string.debug_model_downloading);
            return;
        }

        if (modelProbeInFlight) return;
        modelProbeInFlight = true;

        statusText.setText(R.string.status_checking);

        final int generation = modelProbeGeneration.incrementAndGet();
        final AssetManager assets = getAssets();

        new Thread(() -> {
            final boolean ready = ModelAvailability.isModelReady(assets, getFilesDir());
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
        for (int i = 0; i < RECOMMENDED_DOWNLOADS.length; i++) {
            ModelChoice choice = RECOMMENDED_DOWNLOADS[i];
            ((TextView) content.findViewById(labelIds[i]))
                    .setText(getString(choice.labelRes, formatModelSize(choice.sizeBytes)));
            // The "Recommended" badge lives on its own line so it is never
            // repeated inside the grade line (pass null as recommendedKey).
            boolean isRecommended = (i == 0 && recommended == ModelRecommendation.Choice.PARAKEET)
                    || (i == 1 && recommended == ModelRecommendation.Choice.NEMOTRON);
            TextView badge = content.findViewById(badgeIds[i]);
            if (isRecommended) {
                badge.setText(R.string.model_badge_recommended);
                badge.setVisibility(View.VISIBLE);
            } else {
                badge.setVisibility(View.GONE);
            }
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
                selectedModel = choice;
                dialog.dismiss();
                requestNotificationPermissionThenStartDownload();
            });
        }
        dialog.show();
    }

    private static String formatModelSize(long bytes) {
        return Math.round(bytes / 1_000_000.0) + " MB";
    }

    private void requestNotificationPermissionThenStartDownload() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            pendingDebugModelDownload = true;
            downloadNotificationPermissionLauncher.launch(
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS});
            return;
        }
        startDebugModelDownload();
    }

    private void startDebugModelDownload() {
        if (selectedModel == null) return;
        boolean started = isDownloadingDebugModel.compareAndSet(false, true);
        statusText.setText(R.string.debug_model_downloading);
        if (!started) return;
        cancelDebugModelDownload.set(false);
        showDebugDownloadNotification(0, -1, -1);
        final Context appContext = getApplicationContext();
        new Thread(() -> runDebugModelDownload(appContext), "debug-model-download").start();
    }

    private void runDebugModelDownload(Context appContext) {
        ModelChoice choice = selectedModel;
        if (choice == null) return;
        File tmp = null;
        try {
            File modelsDir = prepareModelDirectory(appContext);
            if (modelsDir == null) return;

            File dest = new File(modelsDir, choice.name);
            tmp = new File(modelsDir, choice.name + ".tmp");
            if (tmp.exists()) tmp.delete();

            downloadToTemp(appContext, tmp, choice);
            installDownloadedModel(appContext, tmp, dest, choice);

            postToUi(ui -> {
                ui.statusText.setText(R.string.debug_model_downloaded);
                ui.initNative(ui);
            });
        } catch (CancellationException e) {
            deleteQuietly(tmp);
            postToUi(ui -> ui.statusText.setText(R.string.debug_model_cancelled));
        } catch (Exception e) {
            deleteQuietly(tmp);
            if (cancelDebugModelDownload.get()) {
                postToUi(ui -> ui.statusText.setText(R.string.debug_model_cancelled));
                return;
            }
            Log.e(TAG, "Debug model download failed", e);
            final String reason = e.getMessage() != null ? e.getMessage()
                    : appContext.getString(R.string.debug_model_unknown_reason);
            postToUi(ui -> ui.onModelDownloadFailed(reason));
        } finally {
            debugModelCall = null;
            cancelDebugDownloadNotification();
            isDownloadingDebugModel.set(false);
        }
    }

    /** Creates the models directory and checks the free space it needs. */
    private File prepareModelDirectory(Context appContext) {
        File modelsDir = new File(appContext.getFilesDir(), "models");
        if (!modelsDir.exists() && !modelsDir.mkdirs()) {
            postToUi(ui -> ui.onModelDownloadFailed(
                    ui.getString(R.string.debug_model_cannot_create_dir)));
            return null;
        }
        if (!ModelDownloadProgress.hasEnoughSpace(
                DeviceStorage.availableBytes(appContext, appContext.getFilesDir()))) {
            postToUi(ui -> ui.onModelDownloadFailed(ui.getString(R.string.debug_model_no_space)));
            return null;
        }
        return modelsDir;
    }

    private void downloadToTemp(Context appContext, File tmp, ModelChoice choice) throws IOException {
        String url = choice.url;

        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(180, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        Request request = new Request.Builder().url(url).build();
        debugModelCall = client.newCall(request);
        try (Response response = debugModelCall.execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException(appContext.getString(R.string.debug_model_http_error,
                        response.code()));
            }
            long totalBytes = response.body().contentLength();
            long downloadedBytes = 0;
            int lastPercent = -1;
            try (InputStream is = response.body().byteStream();
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = is.read(buffer)) != -1) {
                    if (cancelDebugModelDownload.get()) throw new CancellationException();
                    fos.write(buffer, 0, read);
                    downloadedBytes += read;
                    int percent = ModelDownloadProgress.percent(downloadedBytes, totalBytes);
                    if (ModelDownloadProgress.shouldNotify(percent, lastPercent)) {
                        lastPercent = percent;
                        showDebugDownloadNotification(percent, downloadedBytes, totalBytes);
                    }
                }
            }
            if (cancelDebugModelDownload.get()) throw new CancellationException();
        }
    }

    /** Verifies the downloaded file and promotes it to the active model. */
    private void installDownloadedModel(Context appContext, File tmp, File dest, ModelChoice choice)
            throws IOException {
        String actualHash = FileSha256.sha256Hex(tmp);
        if (cancelDebugModelDownload.get()) {
            tmp.delete();
            throw new CancellationException();
        }
        if (!choice.sha256.equalsIgnoreCase(actualHash)) {
            tmp.delete();
            throw new IOException(appContext.getString(R.string.debug_model_checksum_mismatch,
                    choice.sha256, actualHash));
        }

        synchronized (debugModelFinalizationLock) {
            if (cancelDebugModelDownload.get()) throw new CancellationException();
            if (!tmp.renameTo(dest)) throw new IOException(appContext.getString(R.string.debug_model_rename_failed));

            MarkerFileHelper.writeString(appContext, "active_model", choice.name);
            if (cancelDebugModelDownload.get()) {
                MarkerFileHelper.delete(appContext, "active_model");
                dest.delete();
                throw new CancellationException();
            }
            if (!choice.name.equals(
                    MarkerFileHelper.readString(appContext, "active_model", ""))) {
                dest.delete();
                throw new IOException(appContext.getString(R.string.debug_model_rename_failed));
            }
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null) file.delete();
    }

    private void showDebugDownloadNotification(int percent, long downloadedBytes, long totalBytes) {
        android.content.Context context = getApplicationContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context,
                        android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (!debugDownloadChannelCreated) {
            NotificationChannel channel = new NotificationChannel(DEBUG_DOWNLOAD_CHANNEL_ID,
                    context.getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(context.getString(R.string.debug_model_downloading));
            manager.createNotificationChannel(channel);
            debugDownloadChannelCreated = true;
        }

        Intent cancelIntent = new Intent(context, MainActivity.class);
        cancelIntent.setAction(ACTION_CANCEL_DEBUG_DOWNLOAD);
        PendingIntent cancelPendingIntent = PendingIntent.getActivity(context, REQ_DOWNLOAD_NOTIFICATIONS,
                cancelIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String progressText;
        if (percent >= 0 && totalBytes > 0) {
            progressText = context.getString(R.string.debug_model_downloading) + " " + percent + "%";
        } else if (downloadedBytes > 0) {
            progressText = context.getString(R.string.debug_model_downloading) + " ("
                    + formatBytes(downloadedBytes) + ")";
        } else {
            progressText = context.getString(R.string.debug_model_downloading);
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, DEBUG_DOWNLOAD_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(progressText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, Math.max(0, percent), percent < 0)
                .addAction(0, context.getString(R.string.debug_model_cancel), cancelPendingIntent);
        manager.notify(DEBUG_DOWNLOAD_NOTIFICATION_ID, builder.build());
    }

    private static void postToUi(Consumer<MainActivity> action) {
        MainActivity ui = sActiveInstance.get();
        if (ui == null) return;
        ui.runOnUiThread(() -> {
            if (ui.isFinishing() || ui.isDestroyed()) return;
            action.accept(ui);
        });
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private void cancelDebugDownloadNotification() {
        NotificationManager manager = (NotificationManager)
                getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(DEBUG_DOWNLOAD_NOTIFICATION_ID);
    }

    private void cancelDebugModelDownload() {
        if (!isDownloadingDebugModel.get()) return;
        cancelDebugModelDownload.set(true);
        synchronized (debugModelFinalizationLock) {
            okhttp3.Call call = debugModelCall;
            if (call != null) call.cancel();
        }
    }

    private void onModelDownloadFailed(String reason) {
        String message = getString(R.string.debug_model_error, reason);
        statusText.setText(message);
        showModelChooser(message);
    }

    private native void initNative(MainActivity activity);
}
