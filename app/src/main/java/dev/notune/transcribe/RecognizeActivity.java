package dev.notune.transcribe;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import dev.notune.transcribe.BuildConfig;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;

public class RecognizeActivity extends AppCompatActivity {
    private static final String TAG = "OfflineVoiceInput";

    static {
        try {
            System.loadLibrary("c++_shared");
            System.loadLibrary("android_transcribe_app");
            AsrEngineBridge.markNativeLoaded();
        } catch (Throwable t) {
            try {
                Log.e(TAG, "Failed to load native libraries", t);
            } catch (Throwable ignored) {}
        }
    }

    private TextView status;
    private boolean isRecording = false;
    private boolean resultPending = false;
    private volatile int currentSessionId = 0;
    private MicLevelView micLevel;
    private final AudioFocusPauser audioPauser = new AudioFocusPauser();
    private boolean pauseAudioActive = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.recognize_activity);

        View rootView = findViewById(R.id.root);
        if (rootView != null) {
            ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
                Insets insets = windowInsets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
                );
                v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
                return windowInsets;
            });
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        micLevel = findViewById(R.id.mic_level);
        status = findViewById(R.id.txt_status);

        ImageView micIcon = findViewById(R.id.mic_icon);
        boolean isBt = AudioDeviceManager.shouldShowHeadsetIcon(this);
        if (micIcon != null) {
            micIcon.setImageResource(isBt ? R.drawable.ic_headset : R.drawable.ic_mic);
        }

        findViewById(R.id.btn_close).setOnClickListener(v -> cancelAndClose());

        findViewById(R.id.root).setOnClickListener(v -> finishRecording());

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            status.setText(getString(R.string.rec_mic_permission_required));
            return;
        }

        initNative(this);
        SettingsManager sm = new SettingsManager(this);
        if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode())) {
            status.setText(getString(R.string.mic_bluetooth_unavailable));
            AudioDeviceManager.releaseMicrophone(this);
            setResult(Activity.RESULT_CANCELED);
            finish();
            return;
        }
        isRecording = true;
        status.setText(getString(R.string.rec_listening_tap_stop));
        if (isPauseAudioEnabled()) {
            audioPauser.request(this);
            pauseAudioActive = true;
        }
        startRecording(isAutoStopEnabled(), ++currentSessionId);
    }

    private void cancelAndClose() {
        isRecording = false;
        resultPending = false;
        currentSessionId++;
        try { cancelRecording(); } catch (Throwable ignored) { }
        AudioDeviceManager.releaseMicrophone(this);
        PostProcessor.cancelAllFor(this);
        if (pauseAudioActive) {
            audioPauser.abandon(this);
            pauseAudioActive = false;
        }
        setResult(Activity.RESULT_CANCELED);
        finish();
    }

    private void finishRecording() {
        if (!isRecording) return;
        isRecording = false;
        resultPending = true;
        status.setText(getString(R.string.rec_processing));
        AudioDeviceManager.releaseMicrophone(this);
        stopRecording();
        if (pauseAudioActive) {
            audioPauser.abandon(this);
            pauseAudioActive = false;
        }
    }

    public void onAutoStop(int sessionId) {
        if (sessionId != currentSessionId) return;
        runOnUiThread(() -> {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) return;
            finishRecording();
        });
    }

    @Override
    protected void onStop() {
        super.onStop();

        if (isRecording && !isFinishing()) {
            isRecording = false;
            resultPending = false;
            currentSessionId++;
            try { cancelRecording(); } catch (Throwable t) {
 }
            AudioDeviceManager.releaseMicrophone(this);
            if (pauseAudioActive) {
                audioPauser.abandon(this);
                pauseAudioActive = false;
            }
            setResult(Activity.RESULT_CANCELED);
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        currentSessionId++;
        if (isRecording || resultPending) {
            isRecording = false;
            resultPending = false;
            try { cancelRecording(); } catch (Throwable ignored) { }
            AudioDeviceManager.releaseMicrophone(this);
        }
        super.onDestroy();
        if (pauseAudioActive) {
            audioPauser.abandon(this);
            pauseAudioActive = false;
        }
        try { cleanupNative(); } catch (Throwable t) {
 }

        PostProcessor.cancelAllFor(this);
    }

    public void onStatusUpdate(String s, int sessionId) {
        if (sessionId != currentSessionId) return;
        runOnUiThread(() -> {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) return;
            showStatus(s);
        });
    }

    public void onStatusUpdate(String s) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            showStatus(s);
        });
    }

    private void showStatus(String s) {
        if (s != null && s.startsWith("Error")) {
            if (NativeSessionPolicy.shouldCancelOnTerminalError(s, isRecording, resultPending)) {
                currentSessionId++;
                try { cancelRecording(); } catch (Throwable ignored) { }
            }
            resultPending = false;
            if (isRecording) {
                isRecording = false;
                AudioDeviceManager.releaseMicrophone(this);
            }
            if (pauseAudioActive) {
                audioPauser.abandon(this);
                pauseAudioActive = false;
            }
        }
        final String shown;
        if ("Ready".equals(s)) {
            shown = isRecording ? getString(R.string.rec_listening_tap_stop)
                    : getString(R.string.status_ready);
        } else if ("Listening...".equals(s)) {
            shown = getString(R.string.rec_listening_tap_stop);
        } else {
            shown = s;
        }
        status.setText(shown);
    }

    public void onAudioLevel(float level, int sessionId) {
        if (sessionId != currentSessionId) return;
        runOnUiThread(() -> {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) return;
            if (micLevel != null) {
                micLevel.setLevel(level);
            }
        });
    }

    public void onAudioLevel(float level) {
        onAudioLevel(level, currentSessionId);
    }

    public void onPartialText(String text, int sessionId) {
        if (sessionId != currentSessionId) return;
        runOnUiThread(() -> {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) return;
            if (isRecording && text != null && !text.trim().isEmpty()) {
                status.setText(text);
            }
        });
    }

    public void onTextTranscribed(String text, int sessionId) {
        if (sessionId != currentSessionId) return;
        runOnUiThread(() -> {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) return;
            if (text == null || text.trim().isEmpty()) {
                resultPending = false;
                setResult(Activity.RESULT_CANCELED);
                finish();
                return;
            }

            SettingsManager settings = new SettingsManager(this);

            if (settings.isPostProcessSwitchedOn()) {
                status.setText(getString(R.string.rec_refining));

                if (BuildConfig.DEBUG) {
                    Log.i(TAG, "Post-processing enabled, sending final transcript ("
                            + text.length() + " chars) via provider=" + settings.getProviderId());
                    Log.i(TAG, "PP-RAW: " + text);
                }

                new PostProcessor(settings, new Handler(Looper.getMainLooper()),
                        () -> sessionId == currentSessionId
                                && !isFinishing() && !isDestroyed(), this).process(text,
                        new PostProcessor.PostProcessCallback() {
                    @Override
                    public void onSuccess(String refinedText) {
                        if (sessionId != currentSessionId) return;
                        String out = (refinedText != null && !refinedText.trim().isEmpty())
                                ? refinedText : text;
                        deliverResult(out);
                    }

                    @Override
                    public void onError(String error) {
                        if (sessionId != currentSessionId) return;
                        if (BuildConfig.DEBUG) {
                            Log.w(TAG, "Post-processing failed, delivering raw text: " + error);
                        }
                        deliverResult(text);
                    }
                });
            } else {
                deliverResult(text);
            }
        });
    }

    private void deliverResult(String text) {
        resultPending = false;
        if (text == null || text.trim().isEmpty()) {
            setResult(Activity.RESULT_CANCELED);
            finish();
            return;
        }
        ArrayList<String> results = new ArrayList<>();
        results.add(text);

        Intent data = new Intent();
        data.putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, results);

        setResult(Activity.RESULT_OK, data);
        finish();
    }

    private boolean isPauseAudioEnabled() {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_PAUSE_AUDIO);
    }

    private boolean isAutoStopEnabled() {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_AUTO_STOP);
    }

    private native void initNative(RecognizeActivity activity);
    private native void cleanupNative();
    private native void startRecording(boolean autoStop, int sessionId);
    private native void stopRecording();
    private native void cancelRecording();
}
