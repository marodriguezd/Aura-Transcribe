package com.marodriguezd.auratranscribe;

import java.util.List;

public final class AudioRoutingPolicy {
    public static final int TYPE_WIRED_HEADSET = 3;
    public static final int TYPE_BLUETOOTH_SCO = 7;
    public static final int TYPE_USB_DEVICE = 11;
    public static final int TYPE_BUILTIN_MIC = 15;
    public static final int TYPE_USB_HEADSET = 22;
    public static final int TYPE_HEARING_AID = 23;
    public static final int TYPE_BLE_HEADSET = 26;
    // LE Audio speakers are output-only, so they are never an input candidate.
    public static final int TYPE_BLE_SPEAKER = 27;

    public static final class Candidate {
        public final int type;
        public final boolean source;
        public final int id;

        public Candidate(int type, boolean source, int id) {
            this.type = type;
            this.source = source;
            this.id = id;
        }
    }

    private AudioRoutingPolicy() {}

    public static boolean isBluetoothInputType(int type) {
        return type == TYPE_BLUETOOTH_SCO || type == TYPE_BLE_HEADSET || type == TYPE_HEARING_AID;
    }

    public static boolean isWiredOrUsbInputType(int type) {
        return type == TYPE_WIRED_HEADSET || type == TYPE_USB_HEADSET || type == TYPE_USB_DEVICE;
    }

    private static Candidate select(List<Candidate> devices, boolean bluetoothAllowed,
                                    boolean wiredUsbAllowed, boolean requireSource) {
        if (devices == null || devices.isEmpty()) return null;
        if (bluetoothAllowed) {
            Candidate bluetooth = firstMatching(devices, requireSource, true);
            if (bluetooth != null) return bluetooth;
        }
        if (wiredUsbAllowed) return firstMatching(devices, requireSource, false);
        return null;
    }

    private static Candidate firstMatching(List<Candidate> devices, boolean requireSource,
                                           boolean bluetooth) {
        for (Candidate candidate : devices) {
            if (candidate == null) continue;
            if (requireSource && !candidate.source) continue;
            boolean matches = bluetooth
                    ? isBluetoothInputType(candidate.type)
                    : isWiredOrUsbInputType(candidate.type);
            if (matches) return candidate;
        }
        return null;
    }

    public static Candidate selectInputCandidate(
            List<Candidate> devices, boolean bluetoothAllowed, boolean wiredUsbAllowed) {
        return select(devices, bluetoothAllowed, wiredUsbAllowed, true);
    }

    public static Candidate selectCommunicationCandidate(
            List<Candidate> devices, boolean bluetoothAllowed, boolean wiredUsbAllowed) {
        return select(devices, bluetoothAllowed, wiredUsbAllowed, false);
    }

    public static boolean hasBluetoothInput(List<Candidate> devices) {
        return selectInputCandidate(devices, true, false) != null;
    }

    /** Whether the microphone glyph should become a headset glyph. */
    public static boolean showsHeadsetIcon(String micPreference, boolean bluetoothConnected) {
        if (AudioDeviceManager.MIC_MODE_BUILTIN_ONLY.equals(micPreference)) return false;
        return bluetoothConnected;
    }

    public static boolean hasBluetoothCommunicationDevice(List<Candidate> devices) {
        return selectCommunicationCandidate(devices, true, false) != null;
    }

    public static boolean builtinFallbackAllowed(String micPreference) {
        return !AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY.equals(micPreference);
    }

    public static boolean bluetoothRoutingSucceeded(
            boolean candidateFound, boolean platformReportedSuccess) {
        return candidateFound && platformReportedSuccess;
    }
}
