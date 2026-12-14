package com.marodriguezd.auratranscribe;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.util.Log;
import android.view.WindowManager;
import android.widget.ImageView;
import com.marodriguezd.auratranscribe.BuildConfig;
import android.widget.TextView;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RecognizeActivity extends AppCompatActivity {
    private static final String TAG = "OfflineVoiceInput";

    static {
        NativeLibraries.ensureAsrLoaded(TAG, false);
    }

    private TextView status;
    private boolean isRecording = false;
    private boolean resultPending = false;
    private volatile int currentSessionId = 0;
    private MicLevelView micLevel;
    private final AudioFocusPauser audioPauser = new AudioFocusPauser();
    private boolean pauseAudioActive = false;

    /** Snippet cache for {@link #deliverResult}: the same pattern the
     * bubble keeps — loaded off the UI thread by
     * {@link #refreshSnippetsAsync()} and reloaded whenever the
     * {@code snippets} marker changes on disk, so the delivery path
     * never does file I/O. */
    private volatile List<SnippetStore.Snippet> mSnippets = Collections.emptyList();
    private volatile long mSnippetsLoadedMtime = -1L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.recognize_activity);

        SystemBars.pad(findViewById(R.id.root));

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        refreshSnippetsAsync();

        micLevel = findViewById(R.id.mic_level);
        status = findViewById(R.id.txt_status);

        ImageView micIcon = findViewById(R.id.mic_icon);
        AudioDeviceManager.shouldShowHeadsetIconAsync(this, isBt -> {
            if (micIcon != null && !isFinishing() && !isDestroyed()) {
                micIcon.setImageResource(isBt ? R.drawable.ic_headset : R.drawable.ic_mic);
            }
        });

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
            try { cancelRecording(); } catch (Throwable ignored) { }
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
        try { cleanupNative(); } catch (Throwable ignored) { }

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
        } else if ("Transcribing...".equals(s) || "Processing...".equals(s)) {
            shown = getString(R.string.rec_processing);
        } else if ("Canceled".equals(s)) {
            shown = getString(R.string.rec_cancelled);
        } else {
            // Engine load states and errors: classify like the Models
            // screen (ModelStatusText) — a known load state gets its
            // localised line, and anything else, including the raw
            // "Error: ..." text, becomes the friendly problem line while
            // the raw string goes to the log.
            ModelStatusText.Kind kind = ModelStatusText.classify(s);
            if (kind == ModelStatusText.Kind.LOADING) {
                shown = getString(R.string.models_loading);
            } else if (kind == ModelStatusText.Kind.READY) {
                shown = getString(R.string.status_ready);
            } else {
                if (s != null) Log.w(TAG, "Engine reported a problem: " + s);
                shown = getString(R.string.models_status_problem);
            }
        }
        status.setText(shown);
    }

    public void onAudioLevel(float level, int sessionId) {
        if (sessionId != currentSessionId) return;
        runOnUiThread(() -> {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) return;
            if (micLevel != null) micLevel.setLevel(level);
        });
    }

    public void onAudioLevel(float level) {
        onAudioLevel(level, currentSessionId);
    }

    public void onPartialText(String text, int sessionId) {
        if (sessionId != currentSessionId) return;
        runOnUiThread(() -> {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) return;
            if (isRecording && text != null && !text.trim().isEmpty()) status.setText(text);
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
                        deliverResult(out, text);
                    }

                    @Override
                    public void onError(String error) {
                        if (sessionId != currentSessionId) return;
                        if (BuildConfig.DEBUG) Log.w(TAG, "Post-processing failed, delivering raw text: " + error);
                        deliverResult(text, text);
                    }
                });
            } else {
                deliverResult(text, text);
            }
        });
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * {@code snippets} file changed since the last load (a {@code stat}
     * per call, never a read on the UI thread). The dictation being
     * delivered right now still expands against the previous cache; an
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

    /**
     * @param rawText the transcript exactly as onTextTranscribed received
     *        it from the engine, before post-processing, the dictionary
     *        stage and snippet expansion; recorded alongside the result
     *        so the history can show what the pipeline changed.
     */
    private void deliverResult(String text, String rawText) {
        resultPending = false;
        if (text == null || text.trim().isEmpty()) {
            setResult(Activity.RESULT_CANCELED);
            finish();
            return;
        }
        // The final dictionary stage runs first, here, on the finished
        // text: every delivery path converges on this method (raw
        // transcript, post-processing success, post-processing error),
        // so the dictionary is the last word on every one of them,
        // after any refinement.
        text = FinalDictionaryStage.apply(text);
        // Snippets expand exactly once, here, on the finished text:
        // expanding after the dictionary stage and any post-processing
        // — the same stages the bubble's deliverFinalText applies —
        // keeps the saved text verbatim, so the history record below
        // and the delivered result both carry the expanded text.
        refreshSnippetsAsync();
        text = SnippetExpander.expand(text, mSnippets);
        // The popup feeds the same on-device history as the bubble
        // (feat/history-complete); record() is asynchronous and O(1) here.
        DictationHistory.record(getApplicationContext(), text,
                DictationHistory.SURFACE_POPUP, DictationHistory.UNKNOWN_DURATION_MS,
                rawText);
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
