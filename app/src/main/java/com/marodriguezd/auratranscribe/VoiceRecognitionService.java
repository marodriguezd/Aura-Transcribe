package com.marodriguezd.auratranscribe;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;
import android.util.Log;

import com.marodriguezd.auratranscribe.BuildConfig;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public class VoiceRecognitionService extends RecognitionService {
    private static final String TAG = "OfflineVoiceInput";

    static {
        NativeLibraries.ensureAsrLoaded(TAG, false);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Callback mCallback;
    private final RecognitionSessionPolicy session = new RecognitionSessionPolicy();

    /** Snippet cache for {@link #postResults}: the same pattern the
     * bubble keeps — loaded off the main thread by
     * {@link #refreshSnippetsAsync()} and reloaded whenever the
     * {@code snippets} marker changes on disk, so the delivery path
     * never does file I/O. */
    private volatile List<SnippetStore.Snippet> mSnippets = Collections.emptyList();
    private volatile long mSnippetsLoadedMtime = -1L;

    @Override
    public void onCreate() {
        super.onCreate();
        refreshSnippetsAsync();
        try {
            initNative(this);
        } catch (Throwable t) {
            Log.e(TAG, "initNative failed", t);
        }
    }

    @Override
    protected void onStartListening(Intent recognizerIntent, Callback callback) {
        int sessionId = session.begin();
        mCallback = callback;

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO not granted — open the app to grant it");
            safeError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS);
            return;
        }

        try {
            SettingsManager sm = new SettingsManager(this);
            if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode())) {
                Log.w(TAG, "Bluetooth-only routing failed; aborting recognition start");
                AudioDeviceManager.releaseMicrophone(this);
                safeError(SpeechRecognizer.ERROR_CLIENT);
                return;
            }
            startListening(this, sessionId);
        } catch (Throwable t) {
            Log.e(TAG, "startListening failed", t);
            AudioDeviceManager.releaseMicrophone(this);
            safeError(SpeechRecognizer.ERROR_CLIENT);
        }
    }

    @Override
    protected void onStopListening(Callback callback) {
        AudioDeviceManager.releaseMicrophone(this);
        try {
            stopListening();
        } catch (Throwable t) {
            Log.e(TAG, "stopListening failed", t);
        }
    }

    @Override
    protected void onCancel(Callback callback) {
        AudioDeviceManager.releaseMicrophone(this);
        PostProcessor.cancelAllFor(this);
        session.cancel();
        try {
            cancelNative();
        } catch (Throwable t) {
            Log.e(TAG, "cancel failed", t);
        }
    }

    @Override
    public void onDestroy() {
        AudioDeviceManager.releaseMicrophone(this);
        PostProcessor.cancelAllFor(this);
        session.cancel();
        try {
            destroyNative();
        } catch (Throwable t) {
            Log.e(TAG, "destroyNative failed", t);
        }
        super.onDestroy();
    }

    private void dispatch(int sessionId, Consumer<Callback> action) {
        if (!session.accepts(sessionId)) return;
        mainHandler.post(() -> {
            if (!session.accepts(sessionId)) return;
            Callback cb = mCallback;
            if (cb == null) return;
            action.accept(cb);
        });
    }

    private static Bundle hypothesisBundle(String text) {
        ArrayList<String> hypotheses = new ArrayList<>();
        hypotheses.add(text);
        Bundle bundle = new Bundle();
        bundle.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, hypotheses);
        return bundle;
    }

    public void onReadyForSpeech(int sessionId) {
        dispatch(sessionId, cb -> {
            try { cb.readyForSpeech(new Bundle()); } catch (RemoteException ignored) {}
        });
    }

    public void onBeginningOfSpeech(int sessionId) {
        dispatch(sessionId, cb -> {
            try { cb.beginningOfSpeech(); } catch (RemoteException ignored) {}
        });
    }

    public void onRmsChanged(float rmsdB, int sessionId) {
        dispatch(sessionId, cb -> {
            try { cb.rmsChanged(rmsdB); } catch (RemoteException ignored) {}
        });
    }

    public void onEndOfSpeech(int sessionId) {
        dispatch(sessionId, cb -> {
            try { cb.endOfSpeech(); } catch (RemoteException ignored) {}
        });
    }

    public void onPartialText(String text, int sessionId) {
        dispatch(sessionId, cb -> {
            if (!RecognitionSessionPolicy.isUsablePartial(text)) return;
            try { cb.partialResults(hypothesisBundle(text)); } catch (RemoteException ignored) {}
        });
    }

    public void onResults(String text, int sessionId) {
        if (!session.accepts(sessionId)) return;
        mainHandler.post(() -> {
            if (!session.accepts(sessionId)) return;
            AudioDeviceManager.releaseMicrophone(VoiceRecognitionService.this);
            Callback cb = mCallback;
            if (cb == null) return;

            deliverResults(cb, text, sessionId);
            mCallback = null;
        });
    }

    private void deliverResults(Callback cb, String text, int sessionId) {
        SettingsManager settings = new SettingsManager(this);

        if (settings.isPostProcessSwitchedOn()) {
            new PostProcessor(settings, mainHandler,
                    () -> session.accepts(sessionId),
                    this)
                    .process(text, new PostProcessor.PostProcessCallback() {
                @Override
                public void onSuccess(String refinedText) {
                    if (!session.accepts(sessionId)) return;
                    postResults(cb, RecognitionSessionPolicy.preferredText(refinedText, text),
                            text);
                }

                @Override
                public void onError(String error) {
                    if (!session.accepts(sessionId)) return;

                    if (BuildConfig.DEBUG) Log.w(TAG, "Post-process failed, delivering raw text: " + error);
                    postResults(cb, text, text);
                }
            });
        } else {
            postResults(cb, text, text);
        }
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * {@code snippets} file changed since the last load (a {@code stat}
     * per call, never a read on the main thread). The dictation being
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
     * @param rawText the transcript exactly as onResults received it from
     *        the engine, before post-processing, the dictionary stage and
     *        snippet expansion; recorded alongside the result so the
     *        history can show what the pipeline changed.
     */
    private void postResults(Callback cb, String text, String rawText) {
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
        // and the delivered results both carry the expanded text.
        refreshSnippetsAsync();
        text = SnippetExpander.expand(text, mSnippets);
        // The recognition service feeds the same on-device history as the
        // bubble (feat/history-complete); record() is asynchronous and
        // ignores blank text.
        DictationHistory.record(this, text,
                DictationHistory.SURFACE_SERVICE, DictationHistory.UNKNOWN_DURATION_MS,
                rawText);
        try { cb.results(hypothesisBundle(text)); } catch (RemoteException ignored) {}
    }

    public void onError(int errorCode, int sessionId) {
        if (!session.accepts(sessionId)) return;
        mainHandler.post(() -> {
            if (!session.accepts(sessionId)) return;
            AudioDeviceManager.releaseMicrophone(VoiceRecognitionService.this);
            Callback cb = mCallback;
            if (cb == null) return;
            try { cb.error(errorCode); } catch (RemoteException ignored) {}
            mCallback = null;
        });
    }

    public void onStatusUpdate(String status) {
        Log.d(TAG, "engine: " + status);
    }

    private void safeError(int errorCode) {
        Callback cb = mCallback;
        if (cb == null) return;
        try { cb.error(errorCode); } catch (RemoteException ignored) {}
        mCallback = null;
    }

    private native void initNative(VoiceRecognitionService service);
    private native void startListening(VoiceRecognitionService service, int sessionId);
    private native void stopListening();
    private native void cancelNative();
    private native void destroyNative();
}
