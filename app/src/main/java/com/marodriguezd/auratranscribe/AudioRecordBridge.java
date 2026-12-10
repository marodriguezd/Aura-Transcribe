package com.marodriguezd.auratranscribe;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Process;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

public class AudioRecordBridge {
    private static final String TAG = "AudioRecordBridge";
    public static final int SAMPLE_RATE = 16000;
    public static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    public static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;
    public static final int SAMPLES_PER_CHUNK = 1600;
    public static final int CHUNK_SIZE_BYTES = SAMPLES_PER_CHUNK * 2;

    public interface Callback {
        void onAudioChunk(ByteBuffer directBuffer, int bytesRead);
        void onAudioLevel(float level);
        void onError(String message);
    }

    private volatile AudioRecord audioRecord;
    private Thread captureThread;
    private final AtomicBoolean isRecording = new AtomicBoolean(false);
    private ByteBuffer directBuffer;

    public synchronized boolean start(Context context, String micPreference, Callback callback) {
        if (isRecording.get()) stop();
        if (context == null
                || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "RECORD_AUDIO not granted; refusing to start audio capture");
            if (callback != null) callback.onError("microphone permission not granted");
            return false;
        }
        try {
            if (!AudioDeviceManager.acquireMicrophone(context, micPreference)) {
                return fail(context, callback, "Bluetooth-only routing failed; refusing to capture from another device",
                        "Bluetooth microphone requested but unavailable");
            }
            audioRecord = AudioDeviceManager.createAudioRecord(context, micPreference);
            if (audioRecord == null || audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "Failed to initialize AudioRecord");
                if (audioRecord != null) {
                    try {
                        audioRecord.release();
                    } catch (RuntimeException ignored) {
                        // The record was already released on the capture path.
                    }
                    audioRecord = null;
                }
                if (callback != null) callback.onError("Failed to initialize AudioRecord");
                AudioDeviceManager.releaseMicrophone(context);
                return false;
            }
            directBuffer = ByteBuffer.allocateDirect(CHUNK_SIZE_BYTES).order(ByteOrder.nativeOrder());
            audioRecord.startRecording();
            if (audioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "AudioRecord failed to start recording");
                if (callback != null) callback.onError("AudioRecord failed to start recording");
                stop();
                AudioDeviceManager.releaseMicrophone(context);
                return false;
            }
            isRecording.set(true);
            final ByteBuffer nativeBuffer = directBuffer;
            final ShortBuffer nativeShortBuffer = nativeBuffer.asShortBuffer();
            captureThread = new Thread(
                () -> captureLoop(nativeBuffer, nativeShortBuffer, callback),
                "AudioRecordCaptureThread");
            captureThread.start();
            return true;
        } catch (Exception t) {
            Log.e(TAG, "Error starting AudioRecord capture", t);
            if (callback != null) callback.onError(t.getMessage());
            stop();
            AudioDeviceManager.releaseMicrophone(context);
            return false;
        }
    }

    private static boolean fail(Context context, Callback callback, String logMessage, String userMessage) {
        Log.e(TAG, logMessage);
        if (callback != null) callback.onError(userMessage);
        AudioDeviceManager.releaseMicrophone(context);
        return false;
    }

    private void captureLoop(ByteBuffer nativeBuffer, ShortBuffer nativeShortBuffer, Callback callback) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        short[] pcmBuffer = new short[SAMPLES_PER_CHUNK];
        try {
            while (isRecording.get() && !Thread.currentThread().isInterrupted()) {
                AudioRecord record = audioRecord;
                if (record == null || record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) break;
                int samplesRead = record.read(pcmBuffer, 0, pcmBuffer.length);
                if (samplesRead > 0) {
                    int bytesRead = samplesRead * 2;
                    nativeShortBuffer.clear();
                    nativeShortBuffer.put(pcmBuffer, 0, samplesRead);
                    nativeBuffer.position(0);
                    nativeBuffer.limit(bytesRead);
                    float rms = calculateRms(pcmBuffer, samplesRead);
                    if (callback != null && isRecording.get()) {
                        callback.onAudioLevel(rms);
                        callback.onAudioChunk(nativeBuffer, bytesRead);
                    }
                } else if (samplesRead < 0) {
                    Log.w(TAG, "AudioRecord read error: " + samplesRead);
                    if (callback != null && isRecording.get()) {
                        callback.onError("AudioRecord read error: " + samplesRead);
                    }
                    break;
                }
            }
        } catch (Exception t) {
            Log.w(TAG, "Exception in AudioRecord capture thread", t);
            if (callback != null && isRecording.get()) callback.onError(t.getMessage());
        } finally {
            isRecording.set(false);
        }
    }

    public synchronized void stop() {
        isRecording.set(false);
        if (captureThread != null) captureThread.interrupt();
        if (audioRecord != null) {
            try {
                if (audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) audioRecord.stop();
            } catch (RuntimeException ignored) {}
        }
        boolean threadStopped = true;
        if (captureThread != null) {
            try { captureThread.join(500); }
            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            threadStopped = !captureThread.isAlive();
            if (threadStopped) captureThread = null;
        }
        if (threadStopped && audioRecord != null) {
            try { audioRecord.release(); } catch (RuntimeException ignored) {}
            audioRecord = null;
        }
        directBuffer = null;
    }

    public boolean isRecording() { return isRecording.get(); }

    public static float calculateRms(short[] buffer, int samplesRead) {
        if (buffer == null || samplesRead <= 0) return 0f;
        double sum = 0.0;
        for (int i = 0; i < samplesRead; i++) { double norm = buffer[i] / 32768.0; sum += norm * norm; }
        return scaledRms(sum, samplesRead);
    }

    public static float calculateRms(ByteBuffer buffer, int bytesRead) {
        if (buffer == null || bytesRead < 2) return 0f;
        int samples = bytesRead / 2, oldPos = buffer.position();
        buffer.position(0);
        double sum = 0.0;
        for (int i = 0; i < samples; i++) { double norm = buffer.getShort() / 32768.0; sum += norm * norm; }
        buffer.position(oldPos);
        return scaledRms(sum, samples);
    }

    private static float scaledRms(double sum, int samples) {
        return (float) Math.min(1.0, Math.sqrt(sum / samples) * 5.0);
    }
}
