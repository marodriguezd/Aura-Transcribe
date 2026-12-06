package dev.notune.transcribe;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Log;

import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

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
            if (MIC_MODE_BUILTIN_ONLY.equals(micPreference)) {
                return;
            }

            if (isBluetoothConnected(context)) {
                rememberAudioMode(am);
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                try {
                    am.setSpeakerphoneOn(false);
                } catch (Exception ignored) {}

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
        if (isPrewarmed && !isRoutingActive) {
            releaseMicrophone(context);
        }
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                clearCommunicationDeviceApi31(am);
            }
            try {
                am.stopBluetoothSco();
            } catch (Exception ignored) {}
            try {
                am.setBluetoothScoOn(false);
            } catch (Exception ignored) {}
            try {
                am.setSpeakerphoneOn(false);
            } catch (Exception ignored) {}
            restoreAudioMode(am);
        } catch (Exception t) {
            Log.e(TAG, "Error releasing microphone routing", t);
        } finally {
            isRoutingActive = false;
            isPrewarmed = false;
            savedAudioMode = null;
        }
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
        if (context == null || MIC_MODE_BUILTIN_ONLY.equals(micPreference)) {
            return null;
        }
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
        boolean auto = MIC_MODE_AUTO.equals(micPreference);
        AudioRoutingPolicy.Candidate selected = AudioRoutingPolicy.selectCommunicationCandidate(
                toCandidates(am.getAvailableCommunicationDevices()),

 true,

 auto);
        if (selected == null) return null;
        return findCommunicationDeviceById(am, selected.id);
    }

    private static List<AudioRoutingPolicy.Candidate> toCandidates(AudioDeviceInfo[] devices) {
        List<AudioRoutingPolicy.Candidate> result = new ArrayList<>();
        if (devices == null) return result;
        for (AudioDeviceInfo d : devices) {
            if (d == null) continue;
            result.add(new AudioRoutingPolicy.Candidate(d.getType(), d.isSource(), d.getId()));
        }
        return result;
    }

    @RequiresApi(Build.VERSION_CODES.S)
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
        for (AudioDeviceInfo d : devices) {
            if (d != null && d.getId() == id) return d;
        }
        return null;
    }

    private static AudioDeviceInfo findInputDeviceById(AudioManager am, int id) {
        AudioDeviceInfo[] devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS);
        if (devices == null) return null;
        for (AudioDeviceInfo d : devices) {
            if (d != null && d.getId() == id) return d;
        }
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
        if (context == null
                || ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO not granted; refusing to create an AudioRecord");
            return null;
        }
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);
        if (minBuf <= 0) {
            minBuf = 4096;
        }
        int bufferSize = Math.max(minBuf * 4, 8192);

        boolean useVoiceComm = !MIC_MODE_BUILTIN_ONLY.equals(micPreference) && isBluetoothConnected(context);
        int primarySource = useVoiceComm ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.VOICE_RECOGNITION;
        int fallbackSource = useVoiceComm ? MediaRecorder.AudioSource.VOICE_RECOGNITION : MediaRecorder.AudioSource.MIC;

        AudioDeviceInfo target = findTargetDevice(context, micPreference);
        AudioRecord record = null;
        try {
            AudioRecord.Builder builder = new AudioRecord.Builder()
                .setAudioSource(primarySource)
                .setAudioFormat(new AudioFormat.Builder()
                    .setEncoding(AUDIO_FORMAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(CHANNEL_CONFIG)
                    .build())
                .setBufferSizeInBytes(bufferSize);
            record = builder.build();
            if (target != null && record != null) {
                record.setPreferredDevice(target);
            }
            Log.i("BluetoothSCO", "AudioRecord initialized with source=" + (primarySource == MediaRecorder.AudioSource.VOICE_COMMUNICATION ? "VOICE_COMMUNICATION" : (primarySource == MediaRecorder.AudioSource.VOICE_RECOGNITION ? "VOICE_RECOGNITION" : "MIC")) + " target=" + (target != null ? target.getId() : "default"));
        } catch (Exception t) {
            Log.e(TAG, "Error creating AudioRecord with primary source " + primarySource, t);
        }

        if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED) {
            if (record != null) {
                try { record.release(); } catch (Exception ignored) {}
            }
            try {
                AudioRecord.Builder builder = new AudioRecord.Builder()
                    .setAudioSource(fallbackSource)
                    .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AUDIO_FORMAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(CHANNEL_CONFIG)
                        .build())
                    .setBufferSizeInBytes(bufferSize);
                record = builder.build();
                if (target != null && record != null) {
                    record.setPreferredDevice(target);
                }
                Log.i("BluetoothSCO", "AudioRecord fallback initialized with source=" + (fallbackSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION ? "VOICE_COMMUNICATION" : (fallbackSource == MediaRecorder.AudioSource.VOICE_RECOGNITION ? "VOICE_RECOGNITION" : "MIC")));
            } catch (Exception t) {
                Log.e(TAG, "Error creating AudioRecord fallback with source " + fallbackSource, t);
            }
        }

        return record;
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
                for (String dev : connected) {
                    if (dev.contains("Bluetooth")) {
                        return dev;
                    }
                }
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return routeAutoApi31(am);
            }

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
                if (set) {
                    return true;
                }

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
        rememberAudioMode(am);
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        try {
            am.setSpeakerphoneOn(false);
        } catch (Exception ignored) {}

        boolean routed;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            routed = routeToBluetoothMicApi31(am);
        } else {
            routed = startLegacyBluetoothSco(am);
        }
        if (!AudioRoutingPolicy.bluetoothRoutingSucceeded(true, routed)) {
            return false;
        }
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static boolean routeToBluetoothMicApi31(AudioManager am) {
        try {
            AudioRoutingPolicy.Candidate selected = AudioRoutingPolicy.selectCommunicationCandidate(
                    toCandidates(am.getAvailableCommunicationDevices()),

 true,
 false);
            if (selected == null) return false;
            AudioDeviceInfo target = findCommunicationDeviceById(am, selected.id);
            return target != null && setCommunicationDeviceVerified(am, target);
        } catch (Exception t) {
            Log.e(TAG, "Error in routeToBluetoothMicApi31", t);
            return false;
        }
    }

    private static void routeToBuiltinMic(AudioManager am) {
        if (am == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                clearCommunicationDeviceApi31(am);
            }
            try {
                am.stopBluetoothSco();
            } catch (Exception ignored) {}
            try {
                am.setBluetoothScoOn(false);
            } catch (Exception ignored) {}
            try {
                am.setSpeakerphoneOn(false);
            } catch (Exception ignored) {}
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception t) {
            Log.w(TAG, "Error routing to built-in mic", t);
        }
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
                if (adapter != null && adapter.isEnabled()) {
                    if (adapter.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET) == android.bluetooth.BluetoothAdapter.STATE_CONNECTED) {
                        return true;
                    }
                }
            } catch (Exception ignored) {}

            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;

            if (am.isBluetoothScoOn()) {
                return true;
            }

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

    public static boolean shouldShowHeadsetIcon(Context context) {
        if (context == null) return false;
        String micPreference = new SettingsManager(context).getMicMode();
        if (MIC_MODE_BUILTIN_ONLY.equals(micPreference)) {
            return false;
        }
        return isBluetoothConnected(context);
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
                        if (name != null && name.length() > 0) {
                            label = name.toString();
                        }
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
