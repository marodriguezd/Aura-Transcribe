package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import android.annotation.SuppressLint;

import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class AudioDeviceManager {
    private static final String TAG = "AudioDeviceManager";
    public static final String MIC_MODE_AUTO = "auto";
    public static final String MIC_MODE_BLUETOOTH_ONLY = "bluetooth";
    public static final String MIC_MODE_BUILTIN_ONLY = "builtin";
    public static final int SAMPLE_RATE = 16000;
    public static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    public static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;
    private static volatile boolean isRoutingActive = false;
    private static volatile boolean isPrewarmed = false;
    private static Integer savedAudioMode = null;

    private static final Object MIC_MODE_LOCK = new Object();
    private static final ExecutorService MIC_MODE_READER =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "mic-mode-reader");
                t.setDaemon(true);
                return t;
            });
    private static final List<Consumer<String>> MIC_MODE_WAITERS = new ArrayList<>();
    private static volatile String sMicMode = null;
    private static boolean sMicModeLoading = false;

    private AudioDeviceManager() {
    }

    public static boolean isRoutingActive() {
        return isRoutingActive;
    }

    public static boolean isPrewarmed() {
        return isPrewarmed;
    }

    public static synchronized void prewarmMicrophone(Context context, String micPreference) {
        if (context == null || isRoutingActive || isPrewarmed) return;
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;

        try {
            if (MIC_MODE_BUILTIN_ONLY.equals(micPreference)) return;

            if (isBluetoothConnected(context)) {
                enterCommunicationMode(am);

                boolean routed;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioDeviceInfo target = findCommunicationDevice(am, micPreference);
                    routed = target != null && setCommunicationDeviceVerified(am, target);
                } else {
                    routed = startLegacyBluetoothSco(am);
                }

                if (routed) {
                    isPrewarmed = true;
                    Log.d(TAG, "Bluetooth communication channel pre-warmed successfully");
                } else {
                    Log.w(TAG, "Pre-warm routing was not confirmed by the platform; rolling back");
                    restoreAudioMode(am);
                }
            }
        } catch (Exception t) {
            Log.w(TAG, "Error pre-warming microphone routing", t);
            restoreAudioMode(am);
        }
    }

    public static synchronized void cancelPrewarm(Context context) {
        if (isPrewarmed && !isRoutingActive) releaseMicrophone(context);
    }

    public static synchronized boolean acquireMicrophone(Context context, String micPreference) {
        if (context == null) return false;
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return false;

        try {
            boolean ok;
            if (MIC_MODE_BUILTIN_ONLY.equals(micPreference)) {
                routeToBuiltinMic(am);
                ok = true;
            } else if (MIC_MODE_BLUETOOTH_ONLY.equals(micPreference)) {
                ok = routeToBluetoothMic(context, am);
            } else {
                ok = routeAuto(context, am);
            }
            if (ok) {
                isRoutingActive = true;
                isPrewarmed = false;
            } else {
                releaseRoutingState(am);
            }
            return ok;
        } catch (Exception t) {
            Log.e(TAG, "Error acquiring microphone routing", t);
            releaseRoutingState(am);
            return false;
        }
    }

    public static synchronized void releaseMicrophone(Context context) {
        if (context == null) return;
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            isRoutingActive = false;
            isPrewarmed = false;
            savedAudioMode = null;
            return;
        }
        releaseRoutingState(am);
    }

    private static void releaseRoutingState(AudioManager am) {
        try {
            clearBluetoothRouting(am);
            restoreAudioMode(am);
        } catch (Exception t) {
            Log.e(TAG, "Error releasing microphone routing", t);
        } finally {
            isRoutingActive = false;
            isPrewarmed = false;
            savedAudioMode = null;
        }
    }

    private static void enterCommunicationMode(AudioManager am) {
        rememberAudioMode(am);
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        try {
            am.setSpeakerphoneOn(false);
        } catch (Exception ignored) {}
    }

    private static void rememberAudioMode(AudioManager am) {
        if (savedAudioMode != null) return;
        try {
            savedAudioMode = am.getMode();
        } catch (Exception t) {
            Log.w(TAG, "Could not read current audio mode", t);
        }
    }

    private static void restoreAudioMode(AudioManager am) {
        int mode = savedAudioMode != null ? savedAudioMode : AudioManager.MODE_NORMAL;
        try {
            am.setMode(mode);
        } catch (Exception t) {
            Log.w(TAG, "Error restoring audio mode " + mode, t);
        }
    }

    public static AudioDeviceInfo findTargetDevice(Context context, String micPreference) {
        if (context == null || MIC_MODE_BUILTIN_ONLY.equals(micPreference)) return null;
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return null;

            List<AudioRoutingPolicy.Candidate> candidates =
                    toCandidates(am.getDevices(AudioManager.GET_DEVICES_INPUTS));
            boolean auto = MIC_MODE_AUTO.equals(micPreference);
            AudioRoutingPolicy.Candidate selected = AudioRoutingPolicy.selectInputCandidate(
                    candidates,
 true,
 auto);
            if (selected == null) return null;
            return findInputDeviceById(am, selected.id);
        } catch (Exception t) {
            Log.w(TAG, "Error finding target audio device", t);
        }
        return null;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static AudioDeviceInfo findCommunicationDevice(AudioManager am, String micPreference) {
        return selectCommunicationTarget(am, MIC_MODE_AUTO.equals(micPreference));
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static AudioDeviceInfo selectCommunicationTarget(AudioManager am, boolean auto) {
        AudioRoutingPolicy.Candidate selected = AudioRoutingPolicy.selectCommunicationCandidate(
                toCandidates(am.getAvailableCommunicationDevices()), true, auto);
        return selected == null ? null : findCommunicationDeviceById(am, selected.id);
    }

    private static List<AudioRoutingPolicy.Candidate> toCandidates(AudioDeviceInfo[] devices) {
        return toCandidates(devices == null ? null : java.util.Arrays.asList(devices));
    }

    private static List<AudioRoutingPolicy.Candidate> toCandidates(List<AudioDeviceInfo> devices) {
        List<AudioRoutingPolicy.Candidate> result = new ArrayList<>();
        if (devices == null) return result;
        for (AudioDeviceInfo d : devices) {
            if (d == null) continue;
            result.add(new AudioRoutingPolicy.Candidate(d.getType(), d.isSource(), d.getId()));
        }
        return result;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static AudioDeviceInfo findCommunicationDeviceById(AudioManager am, int id) {
        List<AudioDeviceInfo> devices = am.getAvailableCommunicationDevices();
        if (devices == null) return null;
        for (AudioDeviceInfo d : devices) if (d != null && d.getId() == id) return d;
        return null;
    }

    private static AudioDeviceInfo findInputDeviceById(AudioManager am, int id) {
        AudioDeviceInfo[] devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS);
        if (devices == null) return null;
        for (AudioDeviceInfo d : devices) if (d != null && d.getId() == id) return d;
        return null;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static boolean setCommunicationDeviceVerified(AudioManager am, AudioDeviceInfo target) {
        try {
            boolean set = am.setCommunicationDevice(target);
            String name = String.valueOf(target.getProductName());
            Log.d(TAG, "setCommunicationDevice(" + name + ") -> " + set);
            return set;
        } catch (Exception t) {
            Log.w(TAG, "setCommunicationDevice failed", t);
            return false;
        }
    }

    private static boolean startLegacyBluetoothSco(AudioManager am) {
        try {
            am.startBluetoothSco();
            am.setBluetoothScoOn(true);
            return true;
        } catch (Exception t) {
            Log.w(TAG, "Error starting Bluetooth SCO", t);
            return false;
        }
    }

    public static AudioRecord createAudioRecord(Context context, String micPreference) {
        if (!canRecordAudio(context)) return null;
        int bufferSize = captureBufferSize();

        boolean useVoiceComm = !MIC_MODE_BUILTIN_ONLY.equals(micPreference) && isBluetoothConnected(context);
        int primarySource = useVoiceComm
                ? MediaRecorder.AudioSource.VOICE_COMMUNICATION
                : MediaRecorder.AudioSource.VOICE_RECOGNITION;
        int fallbackSource = useVoiceComm ? MediaRecorder.AudioSource.VOICE_RECOGNITION : MediaRecorder.AudioSource.MIC;

        AudioDeviceInfo target = findTargetDevice(context, micPreference);
        AudioRecord record = null;
        try {
            record = buildRecord(primarySource, bufferSize);
            if (target != null && record != null) record.setPreferredDevice(target);
            Log.i("BluetoothSCO", "AudioRecord initialized with source=" + sourceName(primarySource)
                    + " target=" + (target != null ? target.getId() : "default"));
        } catch (Exception t) {
            Log.e(TAG, "Error creating AudioRecord with primary source " + primarySource, t);
        }

        if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED) {
            if (record != null) {
                try { record.release(); } catch (Exception ignored) {}
            }
            try {
                record = buildRecord(fallbackSource, bufferSize);
                if (target != null && record != null) record.setPreferredDevice(target);
                Log.i("BluetoothSCO", "AudioRecord fallback initialized with source="
                        + sourceName(fallbackSource));
            } catch (Exception t) {
                Log.e(TAG, "Error creating AudioRecord fallback with source " + fallbackSource, t);
            }
        }

        return record;
    }

    private static boolean canRecordAudio(Context context) {
        if (context != null
                && ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        Log.w(TAG, "RECORD_AUDIO not granted; refusing to create an AudioRecord");
        return false;
    }

    private static int captureBufferSize() {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);
        if (minBuf <= 0) minBuf = 4096;
        return Math.max(minBuf * 4, 8192);
    }

    // Every caller checks canRecordAudio first, which lint cannot follow across methods.
    @SuppressLint("MissingPermission")
    private static AudioRecord buildRecord(int source, int bufferSize) {
        return new AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(new AudioFormat.Builder()
                .setEncoding(AUDIO_FORMAT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(CHANNEL_CONFIG)
                .build())
            .setBufferSizeInBytes(bufferSize)
            .build();
    }

    private static String sourceName(int source) {
        if (source == MediaRecorder.AudioSource.VOICE_COMMUNICATION) return "VOICE_COMMUNICATION";
        if (source == MediaRecorder.AudioSource.VOICE_RECOGNITION) return "VOICE_RECOGNITION";
        return "MIC";
    }

    public static boolean isBluetoothCapturing(Context context) {
        if (!isRoutingActive && !isPrewarmed) return false;
        return isBluetoothConnected(context);
    }

    public static String getActiveInputDeviceName(Context context) {
        if (context == null) return "Unknown";
        try {
            List<String> connected = getConnectedInputDevices(context);
            if (!connected.isEmpty()) {
                for (String dev : connected) if (dev.contains("Bluetooth")) return dev;
                return connected.get(0);
            }
        } catch (Exception ignored) {}
        return "📱 " + context.getString(R.string.mic_active_builtin);
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static void clearCommunicationDeviceApi31(AudioManager am) {
        try {
            am.clearCommunicationDevice();
        } catch (Exception t) {
            Log.w(TAG, "Error clearing communication device on API 31+", t);
        }
    }

    private static boolean routeAuto(Context context, AudioManager am) {
        if (isBluetoothConnected(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return routeAutoApi31(am);

            rememberAudioMode(am);
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            return startLegacyBluetoothSco(am);
        }
        routeToBuiltinMic(am);
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static boolean routeAutoApi31(AudioManager am) {
        try {
            AudioRoutingPolicy.Candidate selected = AudioRoutingPolicy.selectCommunicationCandidate(
                    toCandidates(am.getAvailableCommunicationDevices()),

 true,
 true);
            if (selected != null) {
                rememberAudioMode(am);
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                AudioDeviceInfo target = findCommunicationDeviceById(am, selected.id);
                boolean set = target != null && setCommunicationDeviceVerified(am, target);
                if (set) return true;

                Log.w(TAG, "AUTO routing to communication device rejected; falling back to built-in mic");
                routeToBuiltinMic(am);
                return true;
            }
            routeToBuiltinMic(am);
            return true;
        } catch (Exception t) {
            Log.e(TAG, "Error in routeAutoApi31", t);
            routeToBuiltinMic(am);
            return true;
        }
    }

    private static boolean routeToBluetoothMic(Context context, AudioManager am) {
        boolean candidateFound = isBluetoothConnected(context);
        if (!candidateFound) {
            Log.w(TAG, "Bluetooth-only mode requested but no Bluetooth input device is connected");
            return false;
        }
        enterCommunicationMode(am);

        boolean routed;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            routed = routeToBluetoothMicApi31(am);
        } else {
            routed = startLegacyBluetoothSco(am);
        }
        if (!AudioRoutingPolicy.bluetoothRoutingSucceeded(true, routed)) return false;
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static boolean routeToBluetoothMicApi31(AudioManager am) {
        try {
            AudioDeviceInfo target = selectCommunicationTarget(am, false);
            return target != null && setCommunicationDeviceVerified(am, target);
        } catch (Exception t) {
            Log.e(TAG, "Error in routeToBluetoothMicApi31", t);
            return false;
        }
    }

    private static void routeToBuiltinMic(AudioManager am) {
        if (am == null) return;
        try {
            clearBluetoothRouting(am);
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception t) {
            Log.w(TAG, "Error routing to built-in mic", t);
        }
    }

    private static void clearBluetoothRouting(AudioManager am) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) clearCommunicationDeviceApi31(am);
        try {
            am.stopBluetoothSco();
        } catch (Exception ignored) {}
        try {
            am.setBluetoothScoOn(false);
        } catch (Exception ignored) {}
        try {
            am.setSpeakerphoneOn(false);
        } catch (Exception ignored) {}
    }

    public static boolean isBluetoothConnected(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }

        try {
            try {
                android.bluetooth.BluetoothAdapter adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
                if (adapter != null && adapter.isEnabled()
                        && adapter.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET)
                                == android.bluetooth.BluetoothAdapter.STATE_CONNECTED) {
                    return true;
                }
            } catch (Exception ignored) {}

            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;

            if (am.isBluetoothScoOn()) return true;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (AudioRoutingPolicy.hasBluetoothCommunicationDevice(
                        toCandidates(am.getAvailableCommunicationDevices()))) {
                    return true;
                }
            }

            return AudioRoutingPolicy.hasBluetoothInput(
                    toCandidates(am.getDevices(AudioManager.GET_DEVICES_INPUTS)));
        } catch (Exception t) {
            Log.w(TAG, "Error checking bluetooth microphone state", t);
        }
        return false;
    }

    /**
     * Reads the microphone preference once, off the main thread, and keeps it in
     * memory: the icon is cosmetic, so the first caller may briefly see the
     * default until the background read lands instead of blocking the UI on disk.
     */
    static void primeMicMode(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        synchronized (MIC_MODE_LOCK) {
            if (sMicMode != null || sMicModeLoading) return;
            sMicModeLoading = true;
        }
        MIC_MODE_READER.execute(() -> {
            String mode = MIC_MODE_BUILTIN_ONLY;
            try {
                mode = new SettingsManager(app).getMicMode();
            } catch (RuntimeException t) {
                Log.w(TAG, "Could not read the microphone mode", t);
            }
            List<Consumer<String>> waiters;
            String loaded;
            synchronized (MIC_MODE_LOCK) {
                if (sMicMode == null) sMicMode = mode;
                loaded = sMicMode;
                sMicModeLoading = false;
                waiters = new ArrayList<>(MIC_MODE_WAITERS);
                MIC_MODE_WAITERS.clear();
            }
            if (waiters.isEmpty()) return;
            new Handler(Looper.getMainLooper()).post(() -> {
                for (Consumer<String> waiter : waiters) waiter.accept(loaded);
            });
        });
    }

    /** Keeps the in-memory copy in step when the user changes the preference. */
    static void onMicModeChanged(String mode) {
        String value = mode != null && !mode.trim().isEmpty()
                ? mode.trim() : MIC_MODE_BUILTIN_ONLY;
        synchronized (MIC_MODE_LOCK) {
            sMicMode = value;
        }
    }

    /**
     * Delivers the microphone preference without touching disk on the caller's
     * thread: synchronously from the in-memory cache when it is known, or on the
     * main thread once the background read lands.
     */
    public static void withMicMode(Context context, Consumer<String> callback) {
        if (callback == null) return;
        String cached = sMicMode;
        if (cached != null) {
            callback.accept(cached);
            return;
        }
        if (context == null) {
            callback.accept(MIC_MODE_BUILTIN_ONLY);
            return;
        }
        primeMicMode(context);
        synchronized (MIC_MODE_LOCK) {
            cached = sMicMode;
            if (cached == null) {
                MIC_MODE_WAITERS.add(callback);
                return;
            }
        }
        callback.accept(cached);
    }

    public static boolean shouldShowHeadsetIcon(Context context) {
        if (context == null) return false;
        primeMicMode(context);
        String micPreference = sMicMode;
        if (micPreference == null) micPreference = MIC_MODE_BUILTIN_ONLY;
        return AudioRoutingPolicy.showsHeadsetIcon(micPreference, isBluetoothConnected(context));
    }

    /**
     * Delivers the headset decision once the microphone preference is known.
     * The callback runs on the caller's thread when the value is cached, and on
     * the main thread when it arrives from the background read.
     */
    public static void shouldShowHeadsetIconAsync(Context context, Consumer<Boolean> callback) {
        if (callback == null) return;
        if (context == null) {
            callback.accept(false);
            return;
        }
        String cached = sMicMode;
        if (cached != null) {
            callback.accept(AudioRoutingPolicy.showsHeadsetIcon(
                    cached, isBluetoothConnected(context)));
            return;
        }
        primeMicMode(context);
        synchronized (MIC_MODE_LOCK) {
            cached = sMicMode;
            if (cached == null) {
                MIC_MODE_WAITERS.add(mode -> callback.accept(AudioRoutingPolicy.showsHeadsetIcon(
                        mode, isBluetoothConnected(context.getApplicationContext()))));
                return;
            }
        }
        callback.accept(AudioRoutingPolicy.showsHeadsetIcon(
                cached, isBluetoothConnected(context)));
    }

    public static List<String> getConnectedInputDevices(Context context) {
        List<String> result = new ArrayList<>();
        if (context == null) return result;
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return result;

            AudioDeviceInfo[] devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS);
            if (devices == null) return result;
            String builtinLabel = context.getString(R.string.mic_active_builtin);
            for (AudioDeviceInfo d : devices) {
                if (d == null) continue;
                String label = "Audio Device";
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        CharSequence name = d.getProductName();
                        if (name != null && name.length() > 0) label = name.toString();
                    } catch (Exception ignored) {}
                }
                int type = d.getType();
                if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                         type == AudioDeviceInfo.TYPE_HEARING_AID))) {
                    String entry = "🎧 " + label + " (Bluetooth)";
                    if (!result.contains(entry)) result.add(entry);
                } else if (type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                           type == AudioDeviceInfo.TYPE_USB_DEVICE) {
                    String entry = "🎙️ " + label + " (USB)";
                    if (!result.contains(entry)) result.add(entry);
                } else if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                    String entry = "🎧 " + label + " (Wired)";
                    if (!result.contains(entry)) result.add(entry);
                } else if (type == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                    String entry = "📱 " + label + " (" + builtinLabel + ")";
                    if (!result.contains(entry)) result.add(entry);
                }
            }
        } catch (Exception t) {
            Log.e(TAG, "Error querying connected input devices", t);
        }
        return result;
    }
}
