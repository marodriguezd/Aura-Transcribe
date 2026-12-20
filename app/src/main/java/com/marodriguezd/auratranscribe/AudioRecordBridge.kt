package com.marodriguezd.auratranscribe

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Process
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.concurrent.atomic.AtomicBoolean

class AudioRecordBridge {

    interface Callback {
        fun onAudioChunk(directBuffer: ByteBuffer, bytesRead: Int)
        fun onAudioLevel(level: Float)
        fun onError(message: String)
    }

    @Volatile
    private var audioRecord: AudioRecord? = null

    private var captureThread: Thread? = null

    private val recording = AtomicBoolean(false)

    private var directBuffer: ByteBuffer? = null

    // Token of the live capture session. Each capture loop owns one instance
    // and consults only its own: stop() flips it to end that loop, and a loop
    // that somehow outlives its stop() can never observe or disturb a later
    // session, because it holds no reference to the newer token.
    @Volatile
    private var activeSession: AtomicBoolean? = null

    @Synchronized
    fun start(context: Context?, micPreference: String?, callback: Callback?): Boolean {
        // Always quiesce the previous session first, even when isRecording is
        // already false: a capture thread that survived an earlier stop()
        // must be dead before any field below is replaced.
        stop()
        if (context == null
            || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO not granted; refusing to start audio capture")
            if (callback != null) callback.onError("microphone permission not granted")
            return false
        }
        try {
            if (!AudioDeviceManager.acquireMicrophone(context, micPreference, this)) {
                return fail(
                    context, callback,
                    "Bluetooth-only routing failed; refusing to capture from another device",
                    "Bluetooth microphone requested but unavailable"
                )
            }
            val record = AudioDeviceManager.createAudioRecord(context, micPreference)
            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "Failed to initialize AudioRecord")
                if (record != null) {
                    try {
                        record.release()
                    } catch (ignored: RuntimeException) {
                        // The record was already released on the capture path.
                    }
                }
                if (callback != null) callback.onError("Failed to initialize AudioRecord")
                AudioDeviceManager.releaseMicrophone(context, this)
                return false
            }
            audioRecord = record
            val buffer = ByteBuffer.allocateDirect(CHUNK_SIZE_BYTES).order(ByteOrder.nativeOrder())
            directBuffer = buffer
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "AudioRecord failed to start recording")
                if (callback != null) callback.onError("AudioRecord failed to start recording")
                stop()
                AudioDeviceManager.releaseMicrophone(context, this)
                return false
            }
            val session = AtomicBoolean(true)
            activeSession = session
            recording.set(true)
            val nativeBuffer = buffer
            val nativeShortBuffer = nativeBuffer.asShortBuffer()
            val thread = Thread(
                { captureLoop(record, nativeBuffer, nativeShortBuffer, callback, session) },
                "AudioRecordCaptureThread"
            )
            captureThread = thread
            thread.start()
            return true
        } catch (t: Exception) {
            Log.e(TAG, "Error starting AudioRecord capture", t)
            if (callback != null) callback.onError(t.message ?: "")
            stop()
            AudioDeviceManager.releaseMicrophone(context, this)
            return false
        }
    }

    // The loop works only on the references captured for its own session —
    // its AudioRecord, its buffers, its callback and its session token — and
    // never re-reads the bridge's mutable fields. A loop that outlives its
    // stop() therefore keeps reading (at most) its own stopped record and
    // delivering to its own callback, never the next session's record.
    private fun captureLoop(
        record: AudioRecord,
        nativeBuffer: ByteBuffer,
        nativeShortBuffer: ShortBuffer,
        callback: Callback?,
        session: AtomicBoolean
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val pcmBuffer = ShortArray(SAMPLES_PER_CHUNK)
        try {
            while (session.get() && !Thread.currentThread().isInterrupted) {
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) break
                val samplesRead = record.read(pcmBuffer, 0, pcmBuffer.size)
                if (samplesRead > 0) {
                    val bytesRead = samplesRead * 2
                    nativeShortBuffer.clear()
                    nativeShortBuffer.put(pcmBuffer, 0, samplesRead)
                    nativeBuffer.position(0)
                    nativeBuffer.limit(bytesRead)
                    val rms = calculateRms(pcmBuffer, samplesRead)
                    if (callback != null && session.get()) {
                        callback.onAudioLevel(rms)
                        callback.onAudioChunk(nativeBuffer, bytesRead)
                    }
                } else if (samplesRead < 0) {
                    Log.w(TAG, "AudioRecord read error: " + samplesRead)
                    if (callback != null && session.get()) {
                        callback.onError("AudioRecord read error: " + samplesRead)
                    }
                    break
                }
            }
        } catch (t: Exception) {
            Log.w(TAG, "Exception in AudioRecord capture thread", t)
            if (callback != null && session.get()) callback.onError(t.message ?: "")
        } finally {
            // Only the loop that still owns the bridge may clear the shared
            // flag: a stale loop must never mark a newer session as stopped.
            if (activeSession === session) {
                recording.set(false)
            }
        }
    }

    @Synchronized
    fun stop() {
        recording.set(false)
        val session = activeSession
        if (session != null) session.set(false)
        val thread = captureThread
        if (thread != null) thread.interrupt()
        val record = audioRecord
        if (record != null) {
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
            } catch (ignored: RuntimeException) {
            }
        }
        if (thread === Thread.currentThread()) {
            // A capture-thread callback asked for this stop: the thread
            // cannot join itself. Its loop is already ending because the
            // session token is off; the next stop()/start() from another
            // thread performs the release below once this thread is dead.
            return
        }
        if (thread != null) {
            // Wait until the capture thread is really dead before releasing
            // the record or letting a later start() replace the fields. The
            // old timed join could leave the thread behind, and it then read
            // the next session's record through the mutable field. The wait
            // is bounded in practice by record.stop() above, which makes a
            // blocked read() return.
            var interrupted = false
            while (thread.isAlive) {
                try {
                    thread.join()
                } catch (e: InterruptedException) {
                    interrupted = true
                }
            }
            if (interrupted) Thread.currentThread().interrupt()
            captureThread = null
        }
        if (record != null) {
            try {
                record.release()
            } catch (ignored: RuntimeException) {
            }
            if (audioRecord === record) audioRecord = null
        }
        if (activeSession === session) activeSession = null
        directBuffer = null
    }

    fun isRecording(): Boolean = recording.get()

    companion object {
        private const val TAG = "AudioRecordBridge"

        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        const val SAMPLES_PER_CHUNK = 1600
        const val CHUNK_SIZE_BYTES = SAMPLES_PER_CHUNK * 2

        private fun fail(
            context: Context?,
            callback: Callback?,
            logMessage: String,
            userMessage: String
        ): Boolean {
            Log.e(TAG, logMessage)
            if (callback != null) callback.onError(userMessage)
            AudioDeviceManager.releaseMicrophone(context, this)
            return false
        }

        @JvmStatic
        fun calculateRms(buffer: ShortArray?, samplesRead: Int): Float {
            if (buffer == null || samplesRead <= 0) return 0f
            var sum = 0.0
            for (i in 0 until samplesRead) {
                val norm = buffer[i] / 32768.0
                sum += norm * norm
            }
            return scaledRms(sum, samplesRead)
        }

        @JvmStatic
        fun calculateRms(buffer: ByteBuffer?, bytesRead: Int): Float {
            if (buffer == null || bytesRead < 2) return 0f
            val samples = bytesRead / 2
            val oldPos = buffer.position()
            buffer.position(0)
            var sum = 0.0
            for (i in 0 until samples) {
                val norm = buffer.getShort() / 32768.0
                sum += norm * norm
            }
            buffer.position(oldPos)
            return scaledRms(sum, samples)
        }

        private fun scaledRms(sum: Double, samples: Int): Float {
            return (Math.min(1.0, Math.sqrt(sum / samples) * 5.0)).toFloat()
        }
    }
}
