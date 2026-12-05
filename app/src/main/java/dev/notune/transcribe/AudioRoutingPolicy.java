package dev.notune.transcribe;

import java.util.List;

public final class AudioRoutingPolicy {
    public static final int TYPE_WIRED_HEADSET = 3;
    public static final int TYPE_BLUETOOTH_SCO = 7;
    public static final int TYPE_USB_DEVICE = 11;
    public static final int TYPE_BUILTIN_MIC = 15;
    public static final int TYPE_USB_HEADSET = 22;
    public static final int TYPE_HEARING_AID = 23;
    public static final int TYPE_BLE_HEADSET = 26;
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

    private AudioRoutingPolicy() {
    }

    public static boolean isBluetoothInputType(int type) {
        return type == TYPE_BLUETOOTH_SCO
                || type == TYPE_BLE_HEADSET
                || type == TYPE_HEARING_AID;
    }

    public static boolean isWiredOrUsbInputType(int type) {
        return type == TYPE_WIRED_HEADSET
                || type == TYPE_USB_HEADSET
                || type == TYPE_USB_DEVICE;
    }

    public static Candidate selectInputCandidate(
            List<Candidate> devices, boolean bluetoothAllowed, boolean wiredUsbAllowed) {
        if (devices == null || devices.isEmpty()) return null;
        if (bluetoothAllowed) {
            for (Candidate c : devices) {
                if (c != null && c.source && isBluetoothInputType(c.type)) return c;
            }
        }
        if (wiredUsbAllowed) {
            for (Candidate c : devices) {
                if (c != null && c.source && isWiredOrUsbInputType(c.type)) return c;
            }
        }
        return null;
    }

    public static boolean hasBluetoothInput(List<Candidate> devices) {
        return selectInputCandidate(devices, true, false) != null;
    }

    public static Candidate selectCommunicationCandidate(
            List<Candidate> devices, boolean bluetoothAllowed, boolean wiredUsbAllowed) {
        if (devices == null || devices.isEmpty()) return null;
        if (bluetoothAllowed) {
            for (Candidate c : devices) {
                if (c != null && isBluetoothInputType(c.type)) return c;
            }
        }
        if (wiredUsbAllowed) {
            for (Candidate c : devices) {
                if (c != null && isWiredOrUsbInputType(c.type)) return c;
            }
        }
        return null;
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
