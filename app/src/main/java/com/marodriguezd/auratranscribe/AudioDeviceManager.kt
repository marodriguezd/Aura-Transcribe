package com.marodriguezd.auratranscribe

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.util.Arrays
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Consumer

object AudioDeviceManager {
    private const val TAG = "AudioDeviceManager"

    const val MIC_MODE_AUTO = "auto"
    const val MIC_MODE_BLUETOOTH_ONLY = "bluetooth"
    const val MIC_MODE_BUILTIN_ONLY = "builtin"
    const val SAMPLE_RATE = 16000
    const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
    const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

    /** Route ownership (tanda C M8): the first holder routes,
     *  the last release restores, a non-holder's release is a
     *  no-op. The policy lives in [MicRouteArbiter] (AGENTS §18);
     *  the pre-warm below is a speculative holder of the same
     *  route, under its own token. */
    private val routeArbiter = MicRouteArbiter()

    private val PREWARM_OWNER = Any()

    private var savedAudioMode: Int? = null

    private val MIC_MODE_LOCK = Any()

    private val MIC_MODE_READER: ExecutorService =
        Executors.newSingleThreadExecutor { r ->
            val t = Thread(r, "mic-mode-reader")
            t.isDaemon = true
            t
        }

    private val MIC_MODE_WAITERS: MutableList<Consumer<String>> = ArrayList()

    @Volatile
    private var sMicMode: String? = null

    private var sMicModeLoading = false

    @JvmStatic
    fun isRoutingActive(): Boolean {
        return routeArbiter.isHeld()
    }

    @JvmStatic
    fun isPrewarmed(): Boolean {
        return routeArbiter.isHeldBy(PREWARM_OWNER)
    }

    @JvmStatic
    @Synchronized
    fun prewarmMicrophone(context: Context?, micPreference: String?) {
        if (context == null || routeArbiter.isHeld()) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager? ?: return

        try {
            if (MIC_MODE_BUILTIN_ONLY == micPreference) return

            if (isBluetoothConnected(context)) {
                enterCommunicationMode(am)

                val routed: Boolean
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val target = findCommunicationDevice(am, micPreference)
                    routed = target != null && setCommunicationDeviceVerified(am, target)
                } else {
                    routed = startLegacyBluetoothSco(am)
                }

                if (routed) {
                    routeArbiter.acquire(PREWARM_OWNER)
                    Log.d(TAG, "Bluetooth communication channel pre-warmed successfully")
                } else {
                    Log.w(TAG, "Pre-warm routing was not confirmed by the platform; rolling back")
                    restoreAudioMode(am)
                }
            }
        } catch (t: Exception) {
            Log.w(TAG, "Error pre-warming microphone routing", t)
            restoreAudioMode(am)
        }
    }

    @JvmStatic
    @Synchronized
    fun cancelPrewarm(context: Context?) {
        // Release only the pre-warm's own hold, and restore only
        // if it was the last one (MicRouteArbiter semantics): a
        // capture that took the route over is not the pre-warm's
        // to tear down.
        if (context != null && routeArbiter.release(PREWARM_OWNER)) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager?
            if (am != null) releaseRoutingState(am)
        }
    }

    @JvmStatic
    @Synchronized
    fun acquireMicrophone(context: Context?, micPreference: String?, owner: Any): Boolean {
        if (context == null) return false
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager? ?: return false

        // A capture already holding the route keeps the first
        // holder's routing: registering is enough. The one
        // exception is the speculative pre-warm, whose hold a real
        // acquirer takes over so its own preference is routed.
        val prewarmOnly = routeArbiter.isHeldBy(PREWARM_OWNER) && routeArbiter.holdersCount() == 1
        if (!prewarmOnly && !routeArbiter.acquire(owner)) return true
        if (prewarmOnly) routeArbiter.replaceHolder(PREWARM_OWNER, owner)

        try {
            val ok: Boolean
            if (MIC_MODE_BUILTIN_ONLY == micPreference) {
                routeToBuiltinMic(am)
                ok = true
            } else if (MIC_MODE_BLUETOOTH_ONLY == micPreference) {
                ok = routeToBluetoothMic(context, am)
            } else {
                ok = routeAuto(context, am)
            }
            if (!ok) {
                routeArbiter.release(owner)
                if (!routeArbiter.isHeld()) releaseRoutingState(am)
            }
            return ok
        } catch (t: Exception) {
            Log.e(TAG, "Error acquiring microphone routing", t)
            routeArbiter.release(owner)
            if (!routeArbiter.isHeld()) releaseRoutingState(am)
            return false
        }
    }

    @JvmStatic
    @Synchronized
    fun releaseMicrophone(context: Context?, owner: Any) {
        // Only the last holder restores the routing; a release
        // from an owner that holds nothing (or while others still
        // capture) leaves the route exactly as it is.
        if (!routeArbiter.release(owner)) return
        if (context == null) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager? ?: return
        releaseRoutingState(am)
    }

    private fun releaseRoutingState(am: AudioManager) {
        try {
            clearBluetoothRouting(am)
            restoreAudioMode(am)
        } catch (t: Exception) {
            Log.e(TAG, "Error releasing microphone routing", t)
        } finally {
            savedAudioMode = null
        }
    }

    private fun enterCommunicationMode(am: AudioManager) {
        rememberAudioMode(am)
        am.setMode(AudioManager.MODE_IN_COMMUNICATION)
        try {
            am.setSpeakerphoneOn(false)
        } catch (ignored: Exception) {
        }
    }

    private fun rememberAudioMode(am: AudioManager) {
        if (savedAudioMode != null) return
        try {
            savedAudioMode = am.getMode()
        } catch (t: Exception) {
            Log.w(TAG, "Could not read current audio mode", t)
        }
    }

    private fun restoreAudioMode(am: AudioManager) {
        val mode = savedAudioMode ?: AudioManager.MODE_NORMAL
        try {
            am.setMode(mode)
        } catch (t: Exception) {
            Log.w(TAG, "Error restoring audio mode " + mode, t)
        }
    }

    @JvmStatic
    fun findTargetDevice(context: Context?, micPreference: String?): AudioDeviceInfo? {
        if (context == null || MIC_MODE_BUILTIN_ONLY == micPreference) return null
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager? ?: return null

            val candidates = toCandidates(am.getDevices(AudioManager.GET_DEVICES_INPUTS))
            val auto = MIC_MODE_AUTO == micPreference
            val selected = AudioRoutingPolicy.selectInputCandidate(candidates, true, auto)
                ?: return null
            return findInputDeviceById(am, selected.id)
        } catch (t: Exception) {
            Log.w(TAG, "Error finding target audio device", t)
        }
        return null
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun findCommunicationDevice(am: AudioManager, micPreference: String?): AudioDeviceInfo? {
        return selectCommunicationTarget(am, MIC_MODE_AUTO == micPreference)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun selectCommunicationTarget(am: AudioManager, auto: Boolean): AudioDeviceInfo? {
        val selected = AudioRoutingPolicy.selectCommunicationCandidate(
            toCandidates(am.getAvailableCommunicationDevices()), true, auto
        )
        return if (selected == null) null else findCommunicationDeviceById(am, selected.id)
    }

    private fun toCandidates(devices: Array<AudioDeviceInfo>?): List<AudioRoutingPolicy.Candidate> {
        return toCandidates(devices?.let { Arrays.asList(*it) })
    }

    private fun toCandidates(devices: List<AudioDeviceInfo>?): List<AudioRoutingPolicy.Candidate> {
        val result = ArrayList<AudioRoutingPolicy.Candidate>()
        if (devices == null) return result
        for (d in devices) {
            if (d == null) continue
            result.add(AudioRoutingPolicy.Candidate(d.getType(), d.isSource(), d.getId()))
        }
        return result
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun findCommunicationDeviceById(am: AudioManager, id: Int): AudioDeviceInfo? {
        val devices = am.getAvailableCommunicationDevices() ?: return null
        for (d in devices) if (d != null && d.getId() == id) return d
        return null
    }

    private fun findInputDeviceById(am: AudioManager, id: Int): AudioDeviceInfo? {
        val devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS) ?: return null
        for (d in devices) if (d != null && d.getId() == id) return d
        return null
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun setCommunicationDeviceVerified(am: AudioManager, target: AudioDeviceInfo): Boolean {
        try {
            val set = am.setCommunicationDevice(target)
            val name = target.getProductName()?.toString() ?: "null"
            Log.d(TAG, "setCommunicationDevice(" + name + ") -> " + set)
            return set
        } catch (t: Exception) {
            Log.w(TAG, "setCommunicationDevice failed", t)
            return false
        }
    }

    private fun startLegacyBluetoothSco(am: AudioManager): Boolean {
        try {
            am.startBluetoothSco()
            am.setBluetoothScoOn(true)
            return true
        } catch (t: Exception) {
            Log.w(TAG, "Error starting Bluetooth SCO", t)
            return false
        }
    }

    @JvmStatic
    fun createAudioRecord(context: Context?, micPreference: String?): AudioRecord? {
        if (!canRecordAudio(context)) return null
        val bufferSize = captureBufferSize()

        val useVoiceComm = MIC_MODE_BUILTIN_ONLY != micPreference && isBluetoothConnected(context)
        val primarySource = if (useVoiceComm) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
        val fallbackSource = if (useVoiceComm) {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        } else {
            MediaRecorder.AudioSource.MIC
        }

        val target = findTargetDevice(context, micPreference)
        var record: AudioRecord? = null
        try {
            val built = buildRecord(primarySource, bufferSize)
            record = built
            if (target != null) built.setPreferredDevice(target)
            Log.i(
                "BluetoothSCO", "AudioRecord initialized with source=" + sourceName(primarySource)
                    + " target=" + (if (target != null) target.getId() else "default")
            )
        } catch (t: Exception) {
            Log.e(TAG, "Error creating AudioRecord with primary source " + primarySource, t)
        }

        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            if (record != null) {
                try {
                    record.release()
                } catch (ignored: Exception) {
                }
            }
            try {
                val built = buildRecord(fallbackSource, bufferSize)
                record = built
                if (target != null) built.setPreferredDevice(target)
                Log.i(
                    "BluetoothSCO", "AudioRecord fallback initialized with source="
                        + sourceName(fallbackSource)
                )
            } catch (t: Exception) {
                Log.e(TAG, "Error creating AudioRecord fallback with source " + fallbackSource, t)
            }
        }

        return record
    }

    private fun canRecordAudio(context: Context?): Boolean {
        if (context != null
            && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        Log.w(TAG, "RECORD_AUDIO not granted; refusing to create an AudioRecord")
        return false
    }

    private fun captureBufferSize(): Int {
        var minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBuf <= 0) minBuf = 4096
        return Math.max(minBuf * 4, 8192)
    }

    // Every caller checks canRecordAudio first, which lint cannot follow across methods.
    @SuppressLint("MissingPermission")
    private fun buildRecord(source: Int, bufferSize: Int): AudioRecord {
        return AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AUDIO_FORMAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(CHANNEL_CONFIG)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .build()
    }

    private fun sourceName(source: Int): String {
        if (source == MediaRecorder.AudioSource.VOICE_COMMUNICATION) return "VOICE_COMMUNICATION"
        if (source == MediaRecorder.AudioSource.VOICE_RECOGNITION) return "VOICE_RECOGNITION"
        return "MIC"
    }

    @JvmStatic
    fun isBluetoothCapturing(context: Context?): Boolean {
        if (!routeArbiter.isHeld()) return false
        return isBluetoothConnected(context)
    }

    @JvmStatic
    fun getActiveInputDeviceName(context: Context?): String {
        if (context == null) return "Unknown"
        try {
            val connected = getConnectedInputDevices(context)
            if (!connected.isEmpty()) {
                for (dev in connected) if (dev.contains("Bluetooth")) return dev
                return connected[0]
            }
        } catch (ignored: Exception) {
        }
        return "📱 " + context.getString(R.string.mic_active_builtin)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun clearCommunicationDeviceApi31(am: AudioManager) {
        try {
            am.clearCommunicationDevice()
        } catch (t: Exception) {
            Log.w(TAG, "Error clearing communication device on API 31+", t)
        }
    }

    private fun routeAuto(context: Context, am: AudioManager): Boolean {
        if (isBluetoothConnected(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return routeAutoApi31(am)

            rememberAudioMode(am)
            am.setMode(AudioManager.MODE_IN_COMMUNICATION)
            return startLegacyBluetoothSco(am)
        }
        routeToBuiltinMic(am)
        return true
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun routeAutoApi31(am: AudioManager): Boolean {
        try {
            val selected = AudioRoutingPolicy.selectCommunicationCandidate(
                toCandidates(am.getAvailableCommunicationDevices()), true, true
            )
            if (selected != null) {
                rememberAudioMode(am)
                am.setMode(AudioManager.MODE_IN_COMMUNICATION)
                val target = findCommunicationDeviceById(am, selected.id)
                val set = target != null && setCommunicationDeviceVerified(am, target)
                if (set) return true

                Log.w(TAG, "AUTO routing to communication device rejected; falling back to built-in mic")
                routeToBuiltinMic(am)
                return true
            }
            routeToBuiltinMic(am)
            return true
        } catch (t: Exception) {
            Log.e(TAG, "Error in routeAutoApi31", t)
            routeToBuiltinMic(am)
            return true
        }
    }

    private fun routeToBluetoothMic(context: Context, am: AudioManager): Boolean {
        val candidateFound = isBluetoothConnected(context)
        if (!candidateFound) {
            Log.w(TAG, "Bluetooth-only mode requested but no Bluetooth input device is connected")
            return false
        }
        enterCommunicationMode(am)

        val routed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            routeToBluetoothMicApi31(am)
        } else {
            startLegacyBluetoothSco(am)
        }
        if (!AudioRoutingPolicy.bluetoothRoutingSucceeded(true, routed)) return false
        return true
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun routeToBluetoothMicApi31(am: AudioManager): Boolean {
        return try {
            val target = selectCommunicationTarget(am, false)
            target != null && setCommunicationDeviceVerified(am, target)
        } catch (t: Exception) {
            Log.e(TAG, "Error in routeToBluetoothMicApi31", t)
            false
        }
    }

    private fun routeToBuiltinMic(am: AudioManager?) {
        if (am == null) return
        try {
            clearBluetoothRouting(am)
            am.setMode(AudioManager.MODE_NORMAL)
        } catch (t: Exception) {
            Log.w(TAG, "Error routing to built-in mic", t)
        }
    }

    private fun clearBluetoothRouting(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) clearCommunicationDeviceApi31(am)
        try {
            am.stopBluetoothSco()
        } catch (ignored: Exception) {
        }
        try {
            am.setBluetoothScoOn(false)
        } catch (ignored: Exception) {
        }
        try {
            am.setSpeakerphoneOn(false)
        } catch (ignored: Exception) {
        }
    }

    @JvmStatic
    fun isBluetoothConnected(context: Context?): Boolean {
        if (context == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }

        try {
            try {
                val adapter = BluetoothAdapter.getDefaultAdapter()
                if (adapter != null && adapter.isEnabled()
                    && adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
                    == BluetoothAdapter.STATE_CONNECTED
                ) {
                    return true
                }
            } catch (ignored: Exception) {
            }

            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager? ?: return false

            if (am.isBluetoothScoOn()) return true

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (AudioRoutingPolicy.hasBluetoothCommunicationDevice(
                        toCandidates(am.getAvailableCommunicationDevices())
                    )
                ) {
                    return true
                }
            }

            return AudioRoutingPolicy.hasBluetoothInput(
                toCandidates(am.getDevices(AudioManager.GET_DEVICES_INPUTS))
            )
        } catch (t: Exception) {
            Log.w(TAG, "Error checking bluetooth microphone state", t)
        }
        return false
    }

    /**
     * Reads the microphone preference once, off the main thread, and keeps it in
     * memory: the icon is cosmetic, so the first caller may briefly see the
     * default until the background read lands instead of blocking the UI on disk.
     */
    @JvmStatic
    fun primeMicMode(context: Context?) {
        if (context == null) return
        val app = context.applicationContext
        synchronized(MIC_MODE_LOCK) {
            if (sMicMode != null || sMicModeLoading) return
            sMicModeLoading = true
        }
        MIC_MODE_READER.execute {
            var mode: String = MIC_MODE_BUILTIN_ONLY
            try {
                mode = SettingsManager(app).getMicMode()
            } catch (t: RuntimeException) {
                Log.w(TAG, "Could not read the microphone mode", t)
            }
            val (waiters, loaded) = synchronized(MIC_MODE_LOCK) {
                if (sMicMode == null) sMicMode = mode
                val loadedNow: String = sMicMode ?: mode
                sMicModeLoading = false
                val snapshot = ArrayList(MIC_MODE_WAITERS)
                MIC_MODE_WAITERS.clear()
                snapshot to loadedNow
            }
            if (waiters.isEmpty()) return@execute
            Handler(Looper.getMainLooper()).post {
                for (waiter in waiters) waiter.accept(loaded)
            }
        }
    }

    /** Keeps the in-memory copy in step when the user changes the preference. */
    @JvmStatic
    fun onMicModeChanged(mode: String?) {
        val value = if (mode != null && !mode.trim().isEmpty()) {
            mode.trim()
        } else {
            MIC_MODE_BUILTIN_ONLY
        }
        synchronized(MIC_MODE_LOCK) {
            sMicMode = value
        }
    }

    /**
     * Delivers the microphone preference without touching disk on the caller's
     * thread: synchronously from the in-memory cache when it is known, or on the
     * main thread once the background read lands.
     */
    @JvmStatic
    fun withMicMode(context: Context?, callback: Consumer<String>?) {
        if (callback == null) return
        var cached = sMicMode
        if (cached != null) {
            callback.accept(cached)
            return
        }
        if (context == null) {
            callback.accept(MIC_MODE_BUILTIN_ONLY)
            return
        }
        primeMicMode(context)
        val ready = synchronized(MIC_MODE_LOCK) {
            val current = sMicMode
            if (current == null) {
                MIC_MODE_WAITERS.add(callback)
            }
            current
        }
        if (ready == null) return
        callback.accept(ready)
    }

    @JvmStatic
    fun shouldShowHeadsetIcon(context: Context?): Boolean {
        if (context == null) return false
        primeMicMode(context)
        var micPreference = sMicMode
        if (micPreference == null) micPreference = MIC_MODE_BUILTIN_ONLY
        return AudioRoutingPolicy.showsHeadsetIcon(micPreference, isBluetoothConnected(context))
    }

    /**
     * Delivers the headset decision once the microphone preference is known.
     * The callback runs on the caller's thread when the value is cached, and on
     * the main thread when it arrives from the background read.
     */
    @JvmStatic
    fun shouldShowHeadsetIconAsync(context: Context?, callback: Consumer<Boolean>?) {
        if (callback == null) return
        if (context == null) {
            callback.accept(false)
            return
        }
        var cached = sMicMode
        if (cached != null) {
            callback.accept(
                AudioRoutingPolicy.showsHeadsetIcon(cached, isBluetoothConnected(context))
            )
            return
        }
        primeMicMode(context)
        synchronized(MIC_MODE_LOCK) {
            cached = sMicMode
            if (cached == null) {
                MIC_MODE_WAITERS.add { mode ->
                    callback.accept(
                        AudioRoutingPolicy.showsHeadsetIcon(
                            mode, isBluetoothConnected(context.applicationContext)
                        )
                    )
                }
                return
            }
        }
        callback.accept(
            AudioRoutingPolicy.showsHeadsetIcon(cached, isBluetoothConnected(context))
        )
    }

    @JvmStatic
    fun getConnectedInputDevices(context: Context?): List<String> {
        val result = ArrayList<String>()
        if (context == null) return result
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager? ?: return result

            val devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS) ?: return result
            val builtinLabel = context.getString(R.string.mic_active_builtin)
            for (d in devices) {
                if (d == null) continue
                var label = "Audio Device"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        val name = d.getProductName()
                        if (name != null && name.length > 0) label = name.toString()
                    } catch (ignored: Exception) {
                    }
                }
                val type = d.getType()
                if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            type == AudioDeviceInfo.TYPE_HEARING_AID))
                ) {
                    val entry = "🎧 " + label + " (Bluetooth)"
                    if (!result.contains(entry)) result.add(entry)
                } else if (type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    type == AudioDeviceInfo.TYPE_USB_DEVICE
                ) {
                    val entry = "🎙️ " + label + " (USB)"
                    if (!result.contains(entry)) result.add(entry)
                } else if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                    val entry = "🎧 " + label + " (Wired)"
                    if (!result.contains(entry)) result.add(entry)
                } else if (type == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                    val entry = "📱 " + label + " (" + builtinLabel + ")"
                    if (!result.contains(entry)) result.add(entry)
                }
            }
        } catch (t: Exception) {
            Log.e(TAG, "Error querying connected input devices", t)
        }
        return result
    }
}
