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
    // Token of the live capture session. Each capture loop owns one instance
    // and consults only its own: stop() flips it to end that loop, and a loop
    // that somehow outlives its stop() can never observe or disturb a later
    // session, because it holds no reference to the newer token.
    private volatile AtomicBoolean activeSession;

    public synchronized boolean start(Context context, String micPreference, Callback callback) {
        // Always quiesce the previous session first, even when isRecording is
        // already false: a capture thread that survived an earlier stop()
        // must be dead before any field below is replaced.
        stop();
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
            AudioRecord record = AudioDeviceManager.createAudioRecord(context, micPreference);
            if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "Failed to initialize AudioRecord");
                if (record != null) {
                    try {
                        record.release();
                    } catch (RuntimeException ignored) {
                        // The record was already released on the capture path.
                    }
                }
                if (callback != null) callback.onError("Failed to initialize AudioRecord");
                AudioDeviceManager.releaseMicrophone(context);
                return false;
            }
            audioRecord = record;
            directBuffer = ByteBuffer.allocateDirect(CHUNK_SIZE_BYTES).order(ByteOrder.nativeOrder());
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "AudioRecord failed to start recording");
                if (callback != null) callback.onError("AudioRecord failed to start recording");
                stop();
                AudioDeviceManager.releaseMicrophone(context);
                return false;
            }
            final AtomicBoolean session = new AtomicBoolean(true);
            activeSession = session;
            isRecording.set(true);
            final ByteBuffer nativeBuffer = directBuffer;
            final ShortBuffer nativeShortBuffer = nativeBuffer.asShortBuffer();
            captureThread = new Thread(
                () -> captureLoop(record, nativeBuffer, nativeShortBuffer, callback, session),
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

    // The loop works only on the references captured for its own session —
    // its AudioRecord, its buffers, its callback and its session token — and
    // never re-reads the bridge's mutable fields. A loop that outlives its
    // stop() therefore keeps reading (at most) its own stopped record and
    // delivering to its own callback, never the next session's record.
    private void captureLoop(AudioRecord record, ByteBuffer nativeBuffer, ShortBuffer nativeShortBuffer,
                             Callback callback, AtomicBoolean session) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        short[] pcmBuffer = new short[SAMPLES_PER_CHUNK];
        try {
            while (session.get() && !Thread.currentThread().isInterrupted()) {
                if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) break;
                int samplesRead = record.read(pcmBuffer, 0, pcmBuffer.length);
                if (samplesRead > 0) {
                    int bytesRead = samplesRead * 2;
                    nativeShortBuffer.clear();
                    nativeShortBuffer.put(pcmBuffer, 0, samplesRead);
                    nativeBuffer.position(0);
                    nativeBuffer.limit(bytesRead);
                    float rms = calculateRms(pcmBuffer, samplesRead);
                    if (callback != null && session.get()) {
                        callback.onAudioLevel(rms);
                        callback.onAudioChunk(nativeBuffer, bytesRead);
                    }
                } else if (samplesRead < 0) {
                    Log.w(TAG, "AudioRecord read error: " + samplesRead);
                    if (callback != null && session.get()) {
                        callback.onError("AudioRecord read error: " + samplesRead);
                    }
                    break;
                }
            }
        } catch (Exception t) {
            Log.w(TAG, "Exception in AudioRecord capture thread", t);
            if (callback != null && session.get()) callback.onError(t.getMessage());
        } finally {
            // Only the loop that still owns the bridge may clear the shared
            // flag: a stale loop must never mark a newer session as stopped.
            if (activeSession == session) {
                isRecording.set(false);
            }
        }
    }

    public synchronized void stop() {
        isRecording.set(false);
        AtomicBoolean session = activeSession;
        if (session != null) session.set(false);
        Thread thread = captureThread;
        if (thread != null) thread.interrupt();
        AudioRecord record = audioRecord;
        if (record != null) {
            try {
                if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) record.stop();
            } catch (RuntimeException ignored) {}
        }
        if (thread == Thread.currentThread()) {
            // A capture-thread callback asked for this stop: the thread
            // cannot join itself. Its loop is already ending because the
            // session token is off; the next stop()/start() from another
            // thread performs the release below once this thread is dead.
            return;
        }
        if (thread != null) {
            // Wait until the capture thread is really dead before releasing
            // the record or letting a later start() replace the fields. The
            // old timed join could leave the thread behind, and it then read
            // the next session's record through the mutable field. The wait
            // is bounded in practice by record.stop() above, which makes a
            // blocked read() return.
            boolean interrupted = false;
            while (thread.isAlive()) {
                try { thread.join(); }
                catch (InterruptedException e) { interrupted = true; }
            }
            if (interrupted) Thread.currentThread().interrupt();
            captureThread = null;
        }
        if (record != null) {
            try { record.release(); } catch (RuntimeException ignored) {}
            if (audioRecord == record) audioRecord = null;
        }
        if (activeSession == session) activeSession = null;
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
