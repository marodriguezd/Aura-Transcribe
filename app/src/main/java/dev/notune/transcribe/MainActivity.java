package dev.notune.transcribe;

import android.app.ActivityManager;
import android.app.Notification;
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
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    private static final int REQ_DOWNLOAD_NOTIFICATIONS = 303;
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
                    if (Boolean.FALSE.equals(granted)) {
                        snackbar(getString(R.string.debug_model_notification_denied));
                    }
                    startDebugModelDownload();
                }
            });

    private static final String DEBUG_MODEL_NAME =
            "nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf";
    private static final String DEBUG_MODEL_SHA256 =
            "86429e8c4f7fdcf9b3312269ad1ca6669478ba7805331c4aea7a2e33e9910d65";

    private static final AtomicBoolean isDownloadingDebugModel = new AtomicBoolean(false);
    private static final AtomicBoolean cancelDebugModelDownload = new AtomicBoolean(false);
    private static final Object debugModelFinalizationLock = new Object();
    private static volatile okhttp3.Call debugModelCall;

    private static volatile java.lang.ref.WeakReference<MainActivity> sActiveInstance =
            new java.lang.ref.WeakReference<>(null);

    private final AtomicInteger modelProbeGeneration = new AtomicInteger();
    private boolean modelProbeInFlight;

    static {
        try {
            System.loadLibrary("c++_shared");
            System.loadLibrary("android_transcribe_app");
            AsrEngineBridge.markNativeLoaded();
        } catch (Throwable t) {
            try {
                Log.w(TAG, "Failed to load native libraries", t);
            } catch (Throwable ignored) {}
        }
    }

    private TextView statusText;
    private TextView voiceStatusText;
    private ImageView voiceStatusIcon;
    private Button voiceGrantButton;
    private Button voiceTryButton;
    private Button startSubsButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        View rootView = findViewById(R.id.main_root);
        if (rootView != null) {
            ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
                Insets insets = windowInsets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
                );
                v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
                return windowInsets;
            });
        }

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

        imeSettingsButton.setOnClickListener(v -> {
             Intent intent = new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS);
             startActivity(intent);
        });

        startSubsButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, LiveSubtitleActivity.class);
            startActivity(intent);
        });

        findViewById(R.id.btn_subs_advanced).setOnClickListener(v -> showSubsAdvancedDialog());

        findViewById(R.id.btn_models).setOnClickListener(v ->
                startActivity(new Intent(this, ModelsActivity.class)));

        findViewById(R.id.btn_post_process).setOnClickListener(v ->
                startActivity(new Intent(this, PostProcessSettingsActivity.class)));

        findViewById(R.id.btn_custom_words).setOnClickListener(v ->
                startActivity(new Intent(this, CustomWordsActivity.class)));

        bindMarkerSwitch(R.id.switch_auto_record, "auto_record", false);
        bindMarkerSwitch(R.id.switch_select_transcription, "select_transcription", false);

        bindMarkerSwitch(R.id.switch_pause_audio, "pause_audio", false);

        bindMarkerSwitch(R.id.switch_record_background, "stop_on_hide", true);
        bindMarkerSwitch(R.id.switch_auto_stop, "auto_stop", false);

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

        handleDownloadIntent(getIntent());

        updateVoiceInputStatus();
        setupFloatingModeControls();
        setupMicModeControls();
        setupMicDiagnostics();

        maybeDownloadDebugModel();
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

        maybeDownloadDebugModel();
    }

    private void setupFloatingModeControls() {
        MaterialSwitch switchFloating = findViewById(R.id.switch_floating_mode);
        Button btnOverlayPerm = findViewById(R.id.btn_floating_overlay_permission);
        Button btnAccessibilityPerm = findViewById(R.id.btn_floating_accessibility_permission);

        if (switchFloating == null) return;

        if (btnOverlayPerm != null) {
            btnOverlayPerm.setOnClickListener(v -> {
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                } catch (Throwable t) {
                    Log.e(TAG, "Error opening overlay permission settings", t);
                }
            });
        }

        if (btnAccessibilityPerm != null) {
            btnAccessibilityPerm.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(this, AccessibilityDisclosureActivity.class));
                } catch (RuntimeException t) {
                    Log.e(TAG, "Error opening the accessibility disclosure", t);
                }
            });
        }

        MaterialSwitch switchFieldScope = findViewById(R.id.switch_floating_field_scope);
        if (switchFieldScope != null) {
            switchFieldScope.setOnCheckedChangeListener(null);
            SettingsManager scopeSettings = new SettingsManager(this);
            switchFieldScope.setChecked(scopeSettings.isFloatingFieldScopeEnabled());
            switchFieldScope.setOnCheckedChangeListener((buttonView, isChecked) -> {
                new SettingsManager(this).setFloatingFieldScopeEnabled(isChecked);

                if (isServiceRunning(FloatingOverlayService.class)) {
                    try {
                        startService(new Intent(this, FloatingOverlayService.class)
                                .setAction(FloatingOverlayService.ACTION_REFRESH_SCOPE));
                    } catch (Throwable t) {
                        Log.e(TAG, "Error refreshing the floating scope", t);
                    }
                }
            });
        }

        switchFloating.setOnCheckedChangeListener(null);
        boolean canOverlay = Settings.canDrawOverlays(this);
        boolean isFloatingEnabled = canOverlay && isServiceRunning(FloatingOverlayService.class);
        switchFloating.setChecked(isFloatingEnabled);

        switchFloating.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, R.string.floating_overlay_permission_msg, Toast.LENGTH_LONG).show();
                    try {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    } catch (Throwable ignored) { }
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
            } else {
                Intent serviceIntent = new Intent(this, FloatingOverlayService.class);
                stopService(serviceIntent);
            }
        });
    }

    private void setupMicModeControls() {
        RadioGroup rgMic = findViewById(R.id.rg_mic_mode);
        if (rgMic == null) return;

        SettingsManager sm = new SettingsManager(this);
        String currentMode = sm.getMicMode();
        if (AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY.equals(currentMode)) {
            rgMic.check(R.id.rb_mic_bluetooth);
        } else if (AudioDeviceManager.MIC_MODE_AUTO.equals(currentMode)) {
            rgMic.check(R.id.rb_mic_auto);
        } else {
            rgMic.check(R.id.rb_mic_builtin);
        }

        rgMic.setOnCheckedChangeListener((group, checkedId) -> {
            String newMode;
            if (checkedId == R.id.rb_mic_bluetooth) {
                newMode = AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    permissionsLauncher.launch(new String[]{android.Manifest.permission.BLUETOOTH_CONNECT});
                }
            } else if (checkedId == R.id.rb_mic_builtin) {
                newMode = AudioDeviceManager.MIC_MODE_BUILTIN_ONLY;
            } else {
                newMode = AudioDeviceManager.MIC_MODE_AUTO;
            }
            sm.setMicMode(newMode);
            updateConnectedMicsList();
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

        com.google.android.material.button.MaterialButton btnTest = findViewById(R.id.btn_mic_test);
        MicLevelView levelView = findViewById(R.id.mic_test_level_view);
        ImageView micIcon = findViewById(R.id.mic_test_icon);
        TextView txtDevice = findViewById(R.id.text_active_mic_device);

        SettingsManager sm = new SettingsManager(this);
        String micMode = sm.getMicMode();

        boolean started = micTestBridge.start(this, micMode, new AudioRecordBridge.Callback() {
            @Override
            public void onAudioChunk(java.nio.ByteBuffer directBuffer, int bytesRead) {}

            @Override
            public void onAudioLevel(float level) {
                runOnUiThread(() -> {
                    if (levelView != null && isMicTesting) {
                        levelView.setLevel(level);
                    }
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
        if (FloatingOverlayService.class.equals(serviceClass)) {
            return FloatingOverlayService.isRunning();
        }
        return false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopMicTest();

        if (sActiveInstance.get() == this) {
            sActiveInstance = new java.lang.ref.WeakReference<>(null);
        }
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
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(android.Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(android.Manifest.permission.BLUETOOTH_CONNECT);
            }
        }
        if (!needed.isEmpty()) {
            permissionsLauncher.launch(needed.toArray(new String[0]));
        }
    }

    public void onStatusUpdate(String status) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            statusText.setText(status);

            if (status.startsWith("Ready")) {
                startSubsButton.setEnabled(true);
            }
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
        final File filesDir = getFilesDir();

        new Thread(() -> {
            final boolean ready = ModelAvailability.isModelReady(assets, filesDir);
            runOnUiThread(() -> {
                modelProbeInFlight = false;

                if (isFinishing() || isDestroyed()) return;

                if (generation != modelProbeGeneration.get()) return;
                if (ready) {
                    initNative(this);
                } else {
                    showDebugModelDownloadDialog();
                }
            });
        }, "model-probe").start();
    }

    private void showDebugModelDownloadDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.debug_model_title)
                .setMessage(getString(R.string.debug_model_body,
                        getString(R.string.debug_model_size)))
                .setCancelable(false)
                .setPositiveButton(R.string.debug_model_download,
                        (d, w) -> requestNotificationPermissionThenStartDownload())
                .setNegativeButton(R.string.debug_model_cancel,
                        (d, w) -> statusText.setText(R.string.debug_model_cancelled))
                .show();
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
        if (!isDownloadingDebugModel.compareAndSet(false, true)) {
            statusText.setText(R.string.debug_model_downloading);
            return;
        }
        statusText.setText(R.string.debug_model_downloading);
        cancelDebugModelDownload.set(false);
        showDebugDownloadNotification(0, -1, -1);
        final Context appContext = getApplicationContext();

        new Thread(() -> {
            try {
            File modelsDir = new File(appContext.getFilesDir(), "models");
            if (!modelsDir.exists() && !modelsDir.mkdirs()) {
                final MainActivity ui = sActiveInstance.get();
                if (ui != null) {
                    ui.runOnUiThread(() -> {
                        if (ui.isFinishing() || ui.isDestroyed()) return;
                        ui.onModelDownloadFailed(
                                ui.getString(R.string.debug_model_cannot_create_dir));
                    });
                }
                return;
            }

            long requiredBytes = 700L * 1024 * 1024;
            if (DeviceStorage.availableBytes(appContext, appContext.getFilesDir()) < requiredBytes) {
                final MainActivity ui = sActiveInstance.get();
                if (ui != null) {
                    ui.runOnUiThread(() -> {
                        if (ui.isFinishing() || ui.isDestroyed()) return;
                        ui.onModelDownloadFailed(ui.getString(R.string.debug_model_no_space));
                    });
                }
                return;
            }

            File dest = new File(modelsDir, DEBUG_MODEL_NAME);
            File tmp = new File(modelsDir, DEBUG_MODEL_NAME + ".tmp");

            if (tmp.exists()) tmp.delete();
            String url = "https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf/resolve/53ce288f69326b415aeef030cfcb02a08a8096dd/"
                    + DEBUG_MODEL_NAME + "?download=true";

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
                        if (cancelDebugModelDownload.get()) {
                            throw new java.util.concurrent.CancellationException();
                        }
                        fos.write(buffer, 0, read);
                        downloadedBytes += read;
                        int percent = totalBytes > 0
                                ? (int) Math.min(100, downloadedBytes * 100 / totalBytes)
                                : -1;
                        if (percent != lastPercent
                                && (percent < 0 || percent % 2 == 0 || percent == 100)) {
                            lastPercent = percent;
                            showDebugDownloadNotification(percent, downloadedBytes, totalBytes);
                        }
                    }
                }
                if (cancelDebugModelDownload.get()) {
                    throw new java.util.concurrent.CancellationException();
                }

                String actualHash = FileSha256.sha256Hex(tmp);
                if (cancelDebugModelDownload.get()) {
                    tmp.delete();
                    throw new java.util.concurrent.CancellationException();
                }
                if (!DEBUG_MODEL_SHA256.equalsIgnoreCase(actualHash)) {
                    tmp.delete();
                    throw new IOException(appContext.getString(R.string.debug_model_checksum_mismatch,
                            DEBUG_MODEL_SHA256, actualHash));
                }

                synchronized (debugModelFinalizationLock) {
                    if (cancelDebugModelDownload.get()) {
                        throw new java.util.concurrent.CancellationException();
                    }
                    if (!tmp.renameTo(dest)) {
                        throw new IOException(appContext.getString(R.string.debug_model_rename_failed));
                    }

                    MarkerFileHelper.writeString(appContext, "active_model", DEBUG_MODEL_NAME);
                    if (cancelDebugModelDownload.get()) {
                        MarkerFileHelper.delete(appContext, "active_model");
                        dest.delete();
                        throw new java.util.concurrent.CancellationException();
                    }
                    if (!DEBUG_MODEL_NAME.equals(
                            MarkerFileHelper.readString(appContext, "active_model", ""))) {
                        dest.delete();
                        throw new IOException(appContext.getString(R.string.debug_model_rename_failed));
                    }
                }

                final MainActivity ui = sActiveInstance.get();
                if (ui != null) {
                    ui.runOnUiThread(() -> {
                        if (ui.isFinishing() || ui.isDestroyed()) return;
                        ui.statusText.setText(R.string.debug_model_downloaded);
                        ui.initNative(ui);
                    });
                }
            } catch (java.util.concurrent.CancellationException e) {
                tmp.delete();
                final MainActivity ui = sActiveInstance.get();
                if (ui != null) {
                    ui.runOnUiThread(() -> {
                        if (ui.isFinishing() || ui.isDestroyed()) return;
                        ui.statusText.setText(R.string.debug_model_cancelled);
                    });
                }
            } catch (Exception e) {
                if (cancelDebugModelDownload.get()) {
                    tmp.delete();
                    final MainActivity ui = sActiveInstance.get();
                    if (ui != null) {
                        ui.runOnUiThread(() -> {
                            if (ui.isFinishing() || ui.isDestroyed()) return;
                            ui.statusText.setText(R.string.debug_model_cancelled);
                        });
                    }
                    return;
                }
                Log.e(TAG, "Debug model download failed", e);
                tmp.delete();

                final String reason = e.getMessage() != null ? e.getMessage()
                        : appContext.getString(R.string.debug_model_unknown_reason);
                final MainActivity ui = sActiveInstance.get();
                if (ui != null) {
                    ui.runOnUiThread(() -> {
                        if (ui.isFinishing() || ui.isDestroyed()) return;
                        ui.onModelDownloadFailed(reason);
                    });
                }
            }
            } finally {
                debugModelCall = null;
                cancelDebugDownloadNotification();

                isDownloadingDebugModel.set(false);
            }
        }, "debug-model-download").start();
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
        statusText.setText(getString(R.string.debug_model_error, reason));
        showRetryDownloadDialog(reason);
    }

    private void showRetryDownloadDialog(String reason) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.debug_model_title)
                .setMessage(getString(R.string.debug_model_error, reason))
                .setCancelable(false)
                .setPositiveButton(R.string.debug_model_retry,
                        (d, w) -> requestNotificationPermissionThenStartDownload())
                .setNegativeButton(R.string.debug_model_cancel,
                        (d, w) -> statusText.setText(R.string.debug_model_cancelled))
                .show();
    }

    private native void initNative(MainActivity activity);
}
