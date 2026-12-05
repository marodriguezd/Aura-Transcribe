package dev.notune.transcribe;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;
import android.util.Log;

import dev.notune.transcribe.BuildConfig;

import java.util.ArrayList;

public class VoiceRecognitionService extends RecognitionService {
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

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Callback mCallback;
    private volatile int currentSessionId = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            initNative(this);
        } catch (Throwable t) {
            Log.e(TAG, "initNative failed", t);
        }
    }

    @Override
    protected void onStartListening(Intent recognizerIntent, Callback callback) {
        currentSessionId++;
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
            startListening(this, currentSessionId);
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
        currentSessionId++;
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
        currentSessionId++;
        try {
            destroyNative();
        } catch (Throwable t) {
            Log.e(TAG, "destroyNative failed", t);
        }
        super.onDestroy();
    }

    public void onReadyForSpeech(int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId) return;
            Callback cb = mCallback;
            if (cb == null) return;
            try { cb.readyForSpeech(new Bundle()); } catch (RemoteException ignored) {}
        });
    }

    public void onBeginningOfSpeech(int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId) return;
            Callback cb = mCallback;
            if (cb == null) return;
            try { cb.beginningOfSpeech(); } catch (RemoteException ignored) {}
        });
    }

    public void onRmsChanged(float rmsdB, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId) return;
            Callback cb = mCallback;
            if (cb == null) return;
            try { cb.rmsChanged(rmsdB); } catch (RemoteException ignored) {}
        });
    }

    public void onEndOfSpeech(int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId) return;
            Callback cb = mCallback;
            if (cb == null) return;
            try { cb.endOfSpeech(); } catch (RemoteException ignored) {}
        });
    }

    public void onPartialText(String text, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId) return;
            Callback cb = mCallback;
            if (cb == null || text == null || text.trim().isEmpty()) return;
            ArrayList<String> hypotheses = new ArrayList<>();
            hypotheses.add(text);
            Bundle bundle = new Bundle();
            bundle.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, hypotheses);
            try { cb.partialResults(bundle); } catch (RemoteException ignored) {}
        });
    }

    public void onResults(String text, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId) return;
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
                    () -> sessionId == currentSessionId,
                    this)
                    .process(text, new PostProcessor.PostProcessCallback() {
                @Override
                public void onSuccess(String refinedText) {
                    if (sessionId != currentSessionId) return;
                    String out = (refinedText != null && !refinedText.trim().isEmpty())
                            ? refinedText : text;
                    postResults(cb, out);
                }

                @Override
                public void onError(String error) {
                    if (sessionId != currentSessionId) return;

                    if (BuildConfig.DEBUG) {
                        Log.w(TAG, "Post-process failed, delivering raw text: " + error);
                    }
                    postResults(cb, text);
                }
            });
        } else {
            postResults(cb, text);
        }
    }

    private void postResults(Callback cb, String text) {
        ArrayList<String> hypotheses = new ArrayList<>();
        hypotheses.add(text);
        Bundle bundle = new Bundle();
        bundle.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, hypotheses);
        try { cb.results(bundle); } catch (RemoteException ignored) {}
    }

    public void onError(int errorCode, int sessionId) {
        if (sessionId != currentSessionId) return;
        mainHandler.post(() -> {
            if (sessionId != currentSessionId) return;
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
