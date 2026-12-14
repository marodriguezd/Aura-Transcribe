package com.marodriguezd.auratranscribe;

import android.inputmethodservice.InputMethodService;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.inputmethod.EditorInfo;
import android.content.res.ColorStateList;
import android.view.ContextThemeWrapper;
import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;

import com.marodriguezd.auratranscribe.BuildConfig;

public class RustInputMethodService extends InputMethodService {
    private static final String TAG = "OfflineVoiceInput";

    static {
        NativeLibraries.ensureAsrLoaded(TAG, false);
    }

    private static volatile boolean sWindowVisible = false;

    public static boolean isWindowVisible() {
        return sWindowVisible;
    }

    private TextView statusView;
    private TextView hintView;
    private ScrollView partialScroll;
    private TextView partialTextView;
    private View recordContainer;
    private android.widget.ImageView micIcon;
    private ProgressBar progressBar;
    private Button cancelButton;
    private com.google.android.material.materialswitch.MaterialSwitch ppToggle;
    private String lastRawTranscript = null;
    private DictationContext sessionDictationContext = DictationContext.EMPTY;
    private CorrectionLearner.ObservationWindow editObservation = null;
    private final Runnable editDebounceRunnable = this::flushEditObservation;
    private final ExecutorService learningExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ime-correction-learner");
        t.setDaemon(true);
        return t;
    });
    private View backspaceButton;
    private View spaceButton;
    private View enterButton;
    private View switchKeyboardButton;
    private View inputView;
    private MicLevelView micLevelView;
    private View recordCircle;
    private boolean viewIsNight = false;
    private Handler mainHandler;
    private boolean isRecording = false;
    private boolean resultPending = false;
    private volatile int currentSessionId = 0;
    private boolean pendingSwitchBack = false;
    private String lastStatus = "Initializing...";
    private static final long REPEAT_INITIAL_DELAY = 400;
    private static final long REPEAT_INTERVAL = 50;
    private Runnable backspaceRepeatRunnable;
    private Runnable spaceRepeatRunnable;
    private final AudioFocusPauser audioPauser = new AudioFocusPauser();
    private boolean pauseAudioActive = false;
    private boolean inputActive = false;
    private boolean windowVisible = false;
    private String pendingCommitText = null;
    private volatile boolean isDestroyed = false;

    /** Snippet cache for {@link #commitFinalText}: the same pattern the
     * bubble keeps — loaded off the main thread by
     * {@link #refreshSnippetsAsync()} and reloaded whenever the
     * {@code snippets} marker changes on disk, so the commit path never
     * does file I/O. */
    private volatile List<SnippetStore.Snippet> mSnippets = Collections.emptyList();
    private volatile long mSnippetsLoadedMtime = -1L;

    private final BroadcastReceiver cancelReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Log.d(TAG, "Received cross-process cancel, aborting in-flight PP calls");
            PostProcessor.cancelAll();

            mainHandler.post(() -> {
                if (!isRecording && statusView != null) {
                    String current = statusView.getText().toString();
                    if (getString(R.string.ime_refining).equals(current)
                            || getString(R.string.ime_processing).equals(current)) {
                        statusView.setText(getString(R.string.ime_tap_to_record));
                        if (hintView != null) hintView.setText(getString(R.string.ime_tap_to_record));
                        if (recordContainer != null) {
                            recordContainer.setEnabled(true);
                            recordContainer.setAlpha(1.0f);
                        }

                        resultPending = false;
                        if (cancelButton != null) cancelButton.setVisibility(View.GONE);
                    }
                }
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        Log.d(TAG, "Service onCreate");
        try {
            initNative(this);
        } catch (Throwable t) {
            Log.e(TAG, "Error in initNative", t);
        }
        refreshSnippetsAsync();

        IntentFilter cancelFilter = new IntentFilter(PostProcessor.CANCEL_ACTION);
        ContextCompat.registerReceiver(this, cancelReceiver, cancelFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public View onCreateInputView() {
        Log.d(TAG, "onCreateInputView");
        try {
            View view = buildInputView();
            wireInputListeners();
            tintRecordButton(false);
            updateUiState();
            return view;
        } catch (Exception e) {
            Log.e(TAG, "Error in onCreateInputView", e);
            TextView errorView = new TextView(this);
            errorView.setText(getString(R.string.ime_error_loading_keyboard, e.getMessage()));
            return errorView;
        }
    }

    private View buildInputView() {
        Context night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this));
        viewIsNight = ThemePrefs.isNight(night);
        Context themed = DynamicColors.wrapContextIfAvailable(
                new ContextThemeWrapper(night, R.style.AppTheme));

        // Root must stay null: the input view is attached by the IME system,
        // not to a parent that exists at inflation time.
        View view = LayoutInflater.from(themed).inflate(R.layout.ime_layout, null);
        inputView = view;

        final int basePaddingBottom = view.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout());
            v.setPaddingRelative(
                    v.getPaddingStart(),
                    v.getPaddingTop(),
                    v.getPaddingEnd(),
                    basePaddingBottom + bars.bottom);
            return insets;
        });

        statusView = view.findViewById(R.id.ime_status_text);
        progressBar = view.findViewById(R.id.ime_progress);
        cancelButton = view.findViewById(R.id.ime_cancel);
        recordContainer = view.findViewById(R.id.ime_record_container);
        micIcon = view.findViewById(R.id.ime_mic_icon);
        micLevelView = view.findViewById(R.id.ime_mic_level);
        recordCircle = view.findViewById(R.id.ime_record_circle);
        hintView = view.findViewById(R.id.ime_hint);
        partialScroll = view.findViewById(R.id.ime_partial_scroll);
        partialTextView = view.findViewById(R.id.ime_partial_text);
        backspaceButton = view.findViewById(R.id.ime_backspace);
        spaceButton = view.findViewById(R.id.ime_space);
        enterButton = view.findViewById(R.id.ime_enter);
        switchKeyboardButton = view.findViewById(R.id.ime_switch_keyboard);
        ppToggle = view.findViewById(R.id.ime_pp_toggle);
        return view;
    }

    private void wireInputListeners() {
        wirePostProcessToggle();
        wireKeyboardListeners();
    }

    private void wirePostProcessToggle() {
        if (ppToggle != null) {
            ppToggle.setEnabled(false);
            ppToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (suppressPpToggle) return;
                final SettingsManager settingsManager =
                        new SettingsManager(RustInputMethodService.this);
                if (!isChecked) {
                    settingsManager.setPostProcessEnabledAsync(false);
                    if (!isRecording && statusView != null
                            && getString(R.string.ime_refining).equals(statusView.getText().toString())) {
                        currentSessionId++;
                        PostProcessor.cancelAllFor(RustInputMethodService.this);
                        if (lastRawTranscript != null && !lastRawTranscript.trim().isEmpty()) {
                            commitFinalText(lastRawTranscript);
                        }
                    }
                    return;
                }

                settingsManager.readPostProcessConfigured(mainHandler::post, usable -> {
                    if (isDestroyed) return;
                    if (!buttonView.isChecked()) return;
                    if (!usable) {
                        suppressPpToggle = true;
                        try {
                            buttonView.setChecked(false);
                        } finally {
                            suppressPpToggle = false;
                        }
                        settingsManager.setPostProcessEnabledAsync(false);
                        int guidanceRes = SettingsManager.PROVIDER_LOCAL_LLM.equals(
                                settingsManager.getProviderId())
                                ? R.string.pp_local_model_required
                                : R.string.pp_not_configured_prompt;
                        UiNotify.longToast(RustInputMethodService.this, guidanceRes);
                        return;
                    }
                    settingsManager.setPostProcessEnabledAsync(true);
                });
            });
            syncPostProcessToggle();
        }
    }


    private void wireKeyboardListeners() {
        switchKeyboardButton.setOnClickListener(v -> onSwitchKeyboardTapped());

        backspaceRepeatRunnable = newRepeatRunnable(
                () -> sendKey(getCurrentInputConnection(), KeyEvent.KEYCODE_DEL));
        spaceRepeatRunnable = newRepeatRunnable(
                () -> commitSpace(getCurrentInputConnection()));
        installRepeatKey(backspaceButton, backspaceRepeatRunnable,
                () -> sendKey(getCurrentInputConnection(), KeyEvent.KEYCODE_DEL));
        installRepeatKey(spaceButton, spaceRepeatRunnable,
                () -> commitSpace(getCurrentInputConnection()));

        enterButton.setOnClickListener(v -> sendEnterOrEditorAction());

        cancelButton.setOnClickListener(v -> cancelCurrentTranscription());

        recordContainer.setOnClickListener(v -> onRecordTapped());
    }

    private void onSwitchKeyboardTapped() {
        if (isRecording) {
            pendingSwitchBack = true;
            resultPending = true;
            AudioDeviceManager.releaseMicrophone(this);
            stopRecording();
            abandonPauseAudio();
            updateRecordButtonUI(false);
        } else {
            switchToPreviousInputMethodSafe();
        }
    }

    private void onRecordTapped() {
        if (!recordContainer.isEnabled()) return;

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            if (statusView != null) statusView.setText(getString(R.string.ime_no_mic_permission));
            if (hintView != null) hintView.setText(getString(R.string.ime_open_app_for_permission));
            return;
        }

        if (isRecording) {
            AudioDeviceManager.releaseMicrophone(this);
            stopRecording();
            abandonPauseAudio();

            resultPending = true;
            updateRecordButtonUI(false);
            return;
        }

        beginRecordingSession(isAutoStopEnabled(), isPauseAudioEnabled());
    }

    private boolean beginRecordingSession(boolean autoStop, boolean pause) {
        if (pause) {
            audioPauser.request(this);
            pauseAudioActive = true;
        }
        if (!AudioDeviceManager.acquireMicrophone(this, new SettingsManager(this).getMicMode())) {
            abandonPauseAudio();
            AudioDeviceManager.releaseMicrophone(this);
            if (statusView != null) statusView.setText(getString(R.string.mic_bluetooth_unavailable));
            return false;
        }
        cancelEditObservation();
        sessionDictationContext = captureDictationContext();
        try {
            setEphemeralContext(sessionDictationContext.toEphemeralContextText());
        } catch (Throwable ignored) { }
        startRecording(autoStop, ++currentSessionId);
        updateRecordButtonUI(true);
        return true;
    }

    private Runnable newRepeatRunnable(Runnable keyAction) {
        return new Runnable() {
            @Override
            public void run() {
                keyAction.run();
                mainHandler.postDelayed(this, REPEAT_INTERVAL);
            }
        };
    }

    private void installRepeatKey(View button, Runnable repeat, Runnable keyAction) {
        button.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    keyAction.run();
                    mainHandler.postDelayed(repeat, REPEAT_INITIAL_DELAY);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.performClick();
                    mainHandler.removeCallbacks(repeat);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    mainHandler.removeCallbacks(repeat);
                    return true;
                default:
                    return false;
            }
        });
    }

    private static void sendKey(InputConnection ic, int keyCode) {
        if (ic == null) return;
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }

    private static void commitSpace(InputConnection ic) {
        if (ic != null) ic.commitText(" ", 1);
    }

    private void sendEnterOrEditorAction() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        EditorInfo editorInfo = getCurrentInputEditorInfo();
        if (editorInfo == null) {
            sendKey(ic, KeyEvent.KEYCODE_ENTER);
            return;
        }
        int imeOptions = editorInfo.imeOptions;
        int action = imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean noEnterAction = (imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;

        if (!noEnterAction && (
                action == EditorInfo.IME_ACTION_GO ||
                action == EditorInfo.IME_ACTION_SEARCH ||
                action == EditorInfo.IME_ACTION_SEND ||
                action == EditorInfo.IME_ACTION_NEXT)) {
            ic.performEditorAction(action);
        } else {
            sendKey(ic, KeyEvent.KEYCODE_ENTER);
        }
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        boolean wasVisible = windowVisible;
        windowVisible = true;
        sWindowVisible = true;
        SettingsManager sm = new SettingsManager(this);
        AudioDeviceManager.prewarmMicrophone(this, sm.getMicMode());

        if (isRecording) {
            updateRecordButtonUI(true);
            return;
        }
        if (wasVisible) return;
        new Thread(() -> {
            final boolean autoRecord = new File(getFilesDir(), "auto_record").exists();
            final boolean pause = autoRecord && isPauseAudioEnabled();
            final boolean autoStop = autoRecord && isAutoStopEnabled();
            if (mainHandler != null) mainHandler.post(() -> {
                if (isDestroyed || !windowVisible || isRecording) return;
                if (!autoRecord) return;
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) return;
                beginRecordingSession(autoStop, pause);
            });
        }, "marker-read").start();
    }

    @Override
    public void onWindowHidden() {
        super.onWindowHidden();
        windowVisible = false;
        sWindowVisible = false;
        if (isRecording) {
            if (isStopOnHideEnabled()) {
                try {
                    currentSessionId++;
                    cancelRecording();
                } catch (Throwable t) {
                    Log.w(TAG, "cancelRecording failed, falling back to stopRecording", t);
                    try { stopRecording(); } catch (Throwable ignored) { }
                }
                AudioDeviceManager.releaseMicrophone(this);
                resultPending = false;
                updateRecordButtonUI(false);
            } else {
                return;
            }
        } else {
            AudioDeviceManager.cancelPrewarm(this);
        }
        abandonPauseAudio();
    }

    @Override
    public void onStartInput(EditorInfo attribute, boolean restarting) {
        super.onStartInput(attribute, restarting);
        inputActive = true;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        inputActive = true;
        if (ppToggle != null) syncPostProcessToggle();

        if (inputView != null
                && ThemePrefs.isNight(ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))) != viewIsNight) {
            setInputView(onCreateInputView());
        }

        flushPendingText();
    }

    @Override
    public void onFinishInput() {
        flushEditObservation();
        super.onFinishInput();
        inputActive = false;
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd,
                                  int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                candidatesStart, candidatesEnd);
        if (editObservation == null || isRecording || isDestroyed) return;
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei != null && isSensitiveInputType(ei.inputType)) {
            cancelEditObservation();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (editObservation.isExpired(now)) {
            cancelEditObservation();
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        String observed = readSurroundingTextSafely(ic);
        if (!observed.isEmpty() && editObservation.onEdit(observed, now) && mainHandler != null) {
            mainHandler.removeCallbacks(editDebounceRunnable);
            mainHandler.postDelayed(editDebounceRunnable, CorrectionLearner.DEBOUNCE_MS);
        }
    }

    private void abandonPauseAudio() {
        if (pauseAudioActive) {
            audioPauser.abandon(this);
            pauseAudioActive = false;
        }
    }

    private void updateRecordButtonUI(boolean recording) {
        isRecording = recording;

        if (inputView != null) inputView.setKeepScreenOn(recording);
        tintRecordButton(recording);
        if (recording) {
            resultPending = false;
            lastRawTranscript = null;
            statusView.setText(getString(R.string.ime_listening));
            hintView.setText(getString(R.string.ime_tap_to_stop));

            if (cancelButton != null) {
                cancelButton.setVisibility(View.VISIBLE);
                cancelButton.setEnabled(!isDestroyed);
            }
        } else {
            statusView.setText(getString(R.string.ime_processing));
            hintView.setText(getString(R.string.ime_tap_to_record));

            if (cancelButton != null) {
                cancelButton.setVisibility(resultPending ? View.VISIBLE : View.GONE);
                cancelButton.setEnabled(!isDestroyed);
            }
            if (micLevelView != null) micLevelView.setLevel(0f);
            clearPartialText();
        }
    }

    private void tintRecordButton(boolean recording) {
        int circleAttr = recording
                ? androidx.appcompat.R.attr.colorError
                : com.google.android.material.R.attr.colorPrimaryContainer;
        int iconAttr = recording
                ? com.google.android.material.R.attr.colorOnError
                : com.google.android.material.R.attr.colorOnPrimaryContainer;
        if (recordCircle != null) {
            recordCircle.setBackgroundTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(recordCircle, circleAttr)));
        }
        if (micIcon != null) {
            boolean isBt = AudioDeviceManager.shouldShowHeadsetIcon(this);
            micIcon.setImageResource(isBt ? R.drawable.ic_headset : R.drawable.ic_mic);
            micIcon.setColorFilter(MaterialColors.getColor(micIcon, iconAttr));
        }
    }

    private void switchToPreviousInputMethodSafe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) switchToPreviousInputMethod();
    }

    @Override
    public void onDestroy() {
        currentSessionId++;
        windowVisible = false;
        sWindowVisible = false;
        sessionDictationContext = DictationContext.EMPTY;
        cancelEditObservation();
        learningExecutor.shutdown();
        if (isRecording || resultPending) {
            isRecording = false;
            resultPending = false;
            try { cancelRecording(); } catch (Throwable ignored) { }
            AudioDeviceManager.releaseMicrophone(this);
        }
        if (mainHandler != null) {
            if (backspaceRepeatRunnable != null) mainHandler.removeCallbacks(backspaceRepeatRunnable);
            if (spaceRepeatRunnable != null) mainHandler.removeCallbacks(spaceRepeatRunnable);
        }
        super.onDestroy();
        isDestroyed = true;

        try { cleanupNative(); } catch (Throwable ignored) { }
        abandonPauseAudio();

        PostProcessor.cancelAllFor(this);
        try { unregisterReceiver(cancelReceiver); } catch (Throwable ignored) { }
    }

    private native void initNative(RustInputMethodService service);
    private native void cleanupNative();
    private native void setEphemeralContext(String context);
    private native void startRecording(boolean autoStop, int sessionId);
    private native void stopRecording();
    private native void cancelRecording();

    public void onAutoStop(int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId || isDestroyed) return;
            if (isRecording) {
                AudioDeviceManager.releaseMicrophone(RustInputMethodService.this);
                stopRecording();
                abandonPauseAudio();
                resultPending = true;
                updateRecordButtonUI(false);
            }
        });
    }

    public void onStatusUpdate(String status) {
        mainHandler.post(() -> {
            if (isDestroyed) return;
            applyStatus(status);
        });
    }

    public void onStatusUpdate(String status, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId || isDestroyed) return;
            applyStatus(status);
        });
    }

    private void applyStatus(String status) {
        Log.d(TAG, "Status: " + status);
        lastStatus = status;

        if (NativeSessionPolicy.shouldCancelOnTerminalError(status, isRecording, resultPending)) {
            currentSessionId++;
            try { cancelRecording(); } catch (Throwable ignored) { }
        }

        if (status != null && status.startsWith("Error")) {
            resultPending = false;
            if (isRecording) {
                AudioDeviceManager.releaseMicrophone(this);
                updateRecordButtonUI(false);
            }
        }
        updateUiState();
        if (pendingSwitchBack && status != null && status.startsWith("Error")) {
            pendingSwitchBack = false;
            switchToPreviousInputMethodSafe();
        }
        if (status != null && status.startsWith("Error")) abandonPauseAudio();
    }

    private void updateUiState() {
        boolean isLoading = lastStatus.contains("Loading") || lastStatus.contains("Initializing");
        boolean isWaiting = lastStatus.contains("Waiting");
        boolean isTranscribing = lastStatus.contains("Transcribing") || lastStatus.contains("Processing");
        boolean isError = lastStatus.startsWith("Error");
        boolean isReady = lastStatus.equals("Ready");

        if (statusView != null && !isRecording) {
            if (isError) {
                // lastStatus is the raw engine "Error: ..." string, which
                // ModelStatusText classifies as a problem: the keyboard
                // shows the localised problem line, the raw text goes to
                // the log.
                Log.w(TAG, "Engine reported a problem: " + lastStatus);
                statusView.setText(getString(R.string.ime_status_problem));
            } else if (isTranscribing || isWaiting) {
                statusView.setText(getString(R.string.ime_processing));
            } else {
                statusView.setText(getString(R.string.ime_tap_to_record));
            }
        }

        if (progressBar != null) progressBar.setVisibility(View.GONE);

        if (recordContainer != null) {
            boolean disable = !isRecording && (isTranscribing || isWaiting || isError);
            recordContainer.setEnabled(!disable);
            recordContainer.setAlpha(disable ? 0.5f : 1.0f);
        }
        if (cancelButton != null) {
            cancelButton.setVisibility(isRecording || resultPending ? View.VISIBLE : View.GONE);
            cancelButton.setEnabled(!isDestroyed);
        }

        if (hintView != null && !isRecording) hintView.setText(getString(R.string.ime_tap_to_record));
    }

    public void onPartialText(String text, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId || isDestroyed) return;
            if (isRecording && partialTextView != null && partialScroll != null
                && text != null && !text.trim().isEmpty()) {
                partialTextView.setText(text);
                partialScroll.setVisibility(View.VISIBLE);
                partialScroll.post(() -> partialScroll.fullScroll(View.FOCUS_DOWN));
            }
        });
    }

    private void clearPartialText() {
        if (partialTextView != null) partialTextView.setText("");
        if (partialScroll != null) partialScroll.setVisibility(View.GONE);
    }

    private void cancelCurrentTranscription() {
        currentSessionId++;
        lastStatus = "Canceled";
        resultPending = false;
        lastRawTranscript = null;
        sessionDictationContext = DictationContext.EMPTY;
        try { cancelRecording(); } catch (Throwable ignored) { }
        AudioDeviceManager.releaseMicrophone(this);
        PostProcessor.cancelAllFor(this);
        abandonPauseAudio();
        updateRecordButtonUI(false);
        if (statusView != null) statusView.setText(getString(R.string.ime_cancelled));
        if (hintView != null) hintView.setText(getString(R.string.ime_tap_to_record));
        if (recordContainer != null) {
            recordContainer.setEnabled(true);
            recordContainer.setAlpha(1.0f);
        }
        if (cancelButton != null) cancelButton.setVisibility(View.GONE);
    }

    public void onTextTranscribed(String text, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId || isDestroyed) return;
            if (text == null || text.trim().isEmpty()) {
                handleEmptyTranscript();
                return;
            }
            lastRawTranscript = text;
            final DictationContext dictationContext = sessionDictationContext;
            SettingsManager settings = new SettingsManager(this);
            if (settings.isPostProcessSwitchedOn()) {
                refineTranscript(text, dictationContext, settings, sessionId);
            } else {
                commitFinalText(text);
            }
        });
    }

    private void handleEmptyTranscript() {
        resultPending = false;
        lastRawTranscript = null;
        sessionDictationContext = DictationContext.EMPTY;
        updateRecordButtonUI(false);
        if (statusView != null) statusView.setText(getString(R.string.ime_tap_to_record));
        abandonPauseAudio();
        if (pendingSwitchBack) {
            pendingSwitchBack = false;
            switchToPreviousInputMethodSafe();
        }
    }

    private void refineTranscript(String text, DictationContext dictationContext,
                                  SettingsManager settings, int sessionId) {
        lastStatus = "Processing...";
        if (statusView != null) statusView.setText(getString(R.string.ime_refining));
        if (hintView != null) hintView.setText("");
        if (cancelButton != null) {
            cancelButton.setVisibility(View.VISIBLE);
            cancelButton.setEnabled(!isDestroyed);
        }

        final int processingSessionId = sessionId;
        new PostProcessor(settings, mainHandler,
                () -> processingSessionId == currentSessionId && !isDestroyed,
                this)
                .process(text, dictationContext, new PostProcessor.PostProcessCallback() {
            @Override
            public void onSuccess(String refinedText) {
                if (processingSessionId != currentSessionId) return;
                String result = refinedText != null && !refinedText.trim().isEmpty()
                        ? refinedText : text;
                commitFinalText(result);
            }

            @Override
            public void onError(String error) {
                if (processingSessionId != currentSessionId) return;
                if (BuildConfig.DEBUG) Log.w(TAG, "Post-processing failed, delivering raw transcript: " + error);
                commitFinalText(text);
            }
        });
    }

    private boolean suppressPpToggle;

    private void syncPostProcessToggle() {
        final android.widget.CompoundButton toggle = ppToggle;
        if (toggle == null) return;
        final SettingsManager settingsManager = new SettingsManager(this);
        settingsManager.readPostProcessEnabled(mainHandler::post, enabled -> {
            if (toggle != ppToggle || isDestroyed) return;
            suppressPpToggle = true;
            try {
                toggle.setChecked(enabled);
            } finally {
                suppressPpToggle = false;
            }
            toggle.setEnabled(true);
        });
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * {@code snippets} file changed since the last load (a {@code stat}
     * per call, never a read on the main thread). The dictation being
     * committed right now still expands against the previous cache; an
     * edit made in the Snippets screen is picked up by the next dictation
     * at the latest — the same semantics as the bubble's cache.
     */
    private void refreshSnippetsAsync() {
        MarkerIo.executor().execute(() -> {
            File file = new File(getFilesDir(), MarkerStore.SNIPPETS);
            if (file.lastModified() == mSnippetsLoadedMtime) return;
            List<SnippetStore.Snippet> loaded = SnippetStore.load(getFilesDir());
            mSnippets = loaded;
            mSnippetsLoadedMtime = file.lastModified();
        });
    }

    private void commitFinalText(String text) {
        // The final dictionary stage runs first, here, on the finished
        // text: every commit path converges on this method (raw
        // transcript, post-processing success, post-processing error and
        // the post-processing toggle-off retry of the raw transcript),
        // so the dictionary is the last word on every one of them,
        // after any refinement — the same stage the bubble's
        // deliverFinalText applies.
        text = FinalDictionaryStage.apply(text);
        // Snippets expand exactly once, here, on the final dictated
        // text: expanding after the dictionary stage and any
        // post-processing — the same stages the bubble's
        // deliverFinalText applies — keeps the saved text verbatim, so
        // neither a model nor the corrector ever rewrites an expansion.
        // Partials never pass through here, so they are never expanded.
        // The expansion runs before the trailing space is appended and
        // before the edit-observation window opens, so the learner
        // compares against the text that was actually inserted.
        // flushPendingText re-commits the already-expanded
        // pendingCommitText without re-entering this method, so nothing
        // can expand twice.
        refreshSnippetsAsync();
        text = SnippetExpander.expand(text, mSnippets);
        resultPending = false;
        lastRawTranscript = null;
        boolean replacingSelection = sessionDictationContext != null
                && !sessionDictationContext.getSelectedText().isEmpty();
        sessionDictationContext = DictationContext.EMPTY;

        String committed = replacingSelection ? text : (text + " ");
        InputConnection ic = getCurrentInputConnection();
        if (inputActive && ic != null) {
            commitTranscribedText(ic, committed);
            startEditObservation(text);
        } else {
            pendingCommitText = committed;
        }
        abandonPauseAudio();
        updateRecordButtonUI(false);
        if (statusView != null) statusView.setText(getString(R.string.ime_tap_to_record));
        if (pendingSwitchBack) {
            pendingSwitchBack = false;
            switchToPreviousInputMethodSafe();
        }
    }

    private void commitTranscribedText(InputConnection ic, String committed) {
        try {
            ic.beginBatchEdit();
            try {
                ic.commitText(committed, 1);

                if (!pendingSwitchBack && new File(getFilesDir(), "select_transcription").exists()) {
                    android.view.inputmethod.ExtractedText et = ic.getExtractedText(
                        new android.view.inputmethod.ExtractedTextRequest(), 0);
                    if (et != null) {
                        int end = et.selectionStart;
                        int start = end - committed.length();
                        if (start >= 0) ic.setSelection(start, end);
                    }
                }
            } finally {
                ic.endBatchEdit();
            }
        } catch (Exception e) {
            Log.w(TAG, "commitText failed for final transcript", e);
            pendingCommitText = committed;
        }
    }

    private void flushPendingText() {
        if (pendingCommitText == null) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            String text = pendingCommitText;
            pendingCommitText = null;
            commitTranscribedText(ic, text);
        }
    }
    public void onAudioLevel(float level, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId == currentSessionId && !isDestroyed && micLevelView != null) micLevelView.setLevel(level);
        });
    }

    public void onAudioLevel(float level) {
        onAudioLevel(level, currentSessionId);
    }

    private DictationContext captureDictationContext() {
        try {
            EditorInfo editorInfo = getCurrentInputEditorInfo();
            String appPackage = editorInfo != null ? editorInfo.packageName : "";
            InputConnection ic = getCurrentInputConnection();
            if (ic == null) return DictationContext.of(appPackage, "", "");
            CharSequence before = null;
            CharSequence selected = null;
            try {
                before = ic.getTextBeforeCursor(
                        DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH, 0);
            } catch (RuntimeException ignored) {
            }
            try {
                selected = ic.getSelectedText(0);
            } catch (RuntimeException ignored) {
            }
            return DictationContext.of(
                    appPackage,
                    before != null ? before.toString() : "",
                    selected != null ? selected.toString() : "");
        } catch (RuntimeException e) {
            return DictationContext.EMPTY;
        }
    }

    static boolean isSensitiveInputType(int inputType) {
        int inputClass = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        if (inputClass == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        }
        if (inputClass == InputType.TYPE_CLASS_NUMBER) return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        return false;
    }

    private void startEditObservation(String insertedText) {
        cancelEditObservation();
        if (insertedText == null || insertedText.trim().isEmpty()) return;
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei == null || isSensitiveInputType(ei.inputType)) return;
        String pkg = ei.packageName != null ? ei.packageName : "";
        editObservation = new CorrectionLearner.ObservationWindow(
                insertedText, pkg, SystemClock.elapsedRealtime());
    }

    private void flushEditObservation() {
        if (mainHandler != null) mainHandler.removeCallbacks(editDebounceRunnable);
        final CorrectionLearner.ObservationWindow window = editObservation;
        editObservation = null;
        if (window == null) return;
        final String observed = window.consumeForEvaluation();
        if (observed == null || learningExecutor.isShutdown()) return;
        final String original = window.getOriginalInserted();
        final Context appContext = getApplicationContext();
        try {
            learningExecutor.execute(() -> {
                if (new SettingsManager(appContext).isAutoLearnWordsEnabled()) {
                    new CorrectionLearner(appContext.getFilesDir())
                            .recordObservation(original, observed);
                }
            });
        } catch (RuntimeException ignored) {
        }
    }

    private void cancelEditObservation() {
        if (mainHandler != null) mainHandler.removeCallbacks(editDebounceRunnable);
        if (editObservation != null) {
            editObservation.cancel();
            editObservation = null;
        }
    }

    private static String readSurroundingTextSafely(InputConnection ic) {
        CharSequence before = null;
        CharSequence after = null;
        try {
            before = ic.getTextBeforeCursor(DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH, 0);
        } catch (RuntimeException ignored) {
        }
        try {
            after = ic.getTextAfterCursor(DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH, 0);
        } catch (RuntimeException ignored) {
        }
        String b = before != null ? before.toString() : "";
        String a = after != null ? after.toString() : "";
        return b + a;
    }

    private boolean isPauseAudioEnabled() {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_PAUSE_AUDIO);
    }

    private boolean isAutoStopEnabled() {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_AUTO_STOP);
    }

    private boolean isStopOnHideEnabled() {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_STOP_ON_HIDE);
    }
}
