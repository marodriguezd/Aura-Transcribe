package com.marodriguezd.auratranscribe

object AudioRoutingPolicy {
    const val TYPE_WIRED_HEADSET = 3
    const val TYPE_BLUETOOTH_SCO = 7
    const val TYPE_USB_DEVICE = 11
    const val TYPE_BUILTIN_MIC = 15
    const val TYPE_USB_HEADSET = 22
    const val TYPE_HEARING_AID = 23
    const val TYPE_BLE_HEADSET = 26

    // LE Audio speakers are output-only, so they are never an input candidate.
    const val TYPE_BLE_SPEAKER = 27

    class Candidate(
        @JvmField val type: Int,
        @JvmField val source: Boolean,
        @JvmField val id: Int,
    )

    @JvmStatic
    fun isBluetoothInputType(type: Int): Boolean =
        type == TYPE_BLUETOOTH_SCO || type == TYPE_BLE_HEADSET || type == TYPE_HEARING_AID

    @JvmStatic
    fun isWiredOrUsbInputType(type: Int): Boolean =
        type == TYPE_WIRED_HEADSET || type == TYPE_USB_HEADSET || type == TYPE_USB_DEVICE

    private fun select(
        devices: List<Candidate?>?,
        bluetoothAllowed: Boolean,
        wiredUsbAllowed: Boolean,
        requireSource: Boolean,
    ): Candidate? {
        if (devices.isNullOrEmpty()) return null
        if (bluetoothAllowed) {
            val bluetooth = firstMatching(devices, requireSource, true)
            if (bluetooth != null) return bluetooth
        }
        if (wiredUsbAllowed) return firstMatching(devices, requireSource, false)
        return null
    }

    private fun firstMatching(
        devices: List<Candidate?>,
        requireSource: Boolean,
        bluetooth: Boolean,
    ): Candidate? {
        for (candidate in devices) {
            if (candidate == null) continue
            if (requireSource && !candidate.source) continue
            val matches = if (bluetooth) {
                isBluetoothInputType(candidate.type)
            } else {
                isWiredOrUsbInputType(candidate.type)
            }
            if (matches) return candidate
        }
        return null
    }

    @JvmStatic
    fun selectInputCandidate(
        devices: List<Candidate?>?,
        bluetoothAllowed: Boolean,
        wiredUsbAllowed: Boolean,
    ): Candidate? = select(devices, bluetoothAllowed, wiredUsbAllowed, true)

    @JvmStatic
    fun selectCommunicationCandidate(
        devices: List<Candidate?>?,
        bluetoothAllowed: Boolean,
        wiredUsbAllowed: Boolean,
    ): Candidate? = select(devices, bluetoothAllowed, wiredUsbAllowed, false)

    @JvmStatic
    fun hasBluetoothInput(devices: List<Candidate?>?): Boolean =
        selectInputCandidate(devices, true, false) != null

    /** Whether the microphone glyph should become a headset glyph. */
    @JvmStatic
    fun showsHeadsetIcon(micPreference: String?, bluetoothConnected: Boolean): Boolean {
        if (AudioDeviceManager.MIC_MODE_BUILTIN_ONLY == micPreference) return false
        return bluetoothConnected
    }

    @JvmStatic
    fun hasBluetoothCommunicationDevice(devices: List<Candidate?>?): Boolean =
        selectCommunicationCandidate(devices, true, false) != null

    @JvmStatic
    fun builtinFallbackAllowed(micPreference: String?): Boolean =
        AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY != micPreference

    @JvmStatic
    fun bluetoothRoutingSucceeded(
        candidateFound: Boolean,
        platformReportedSuccess: Boolean,
    ): Boolean = candidateFound && platformReportedSuccess
}
