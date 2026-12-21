package com.marodriguezd.auratranscribe

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log

/**
 * Requests transient audio focus while a dictation is captured,
 * so other apps duck or pause theirs. It pauses nothing of
 * Aura's — the old name (AudioFocusRequester) promised a behaviour
 * that does not exist and misled every reader (audit B26).
 */
class AudioFocusRequester {
    private var focusRequest: AudioFocusRequest? = null

    private val listener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                Log.d(TAG, "Audio focus lost (code " + focusChange + ")")
            AudioManager.AUDIOFOCUS_GAIN ->
                Log.d(TAG, "Audio focus gained")
            else ->
                Log.d(TAG, "Audio focus change: " + focusChange)
        }
    }

    fun request(ctx: Context?) {
        val am = audioManager(ctx) ?: return

        try {
            abandon(ctx)

            val playbackAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(playbackAttributes)
                .setOnAudioFocusChangeListener(listener)
                .setWillPauseWhenDucked(true)
                .setAcceptsDelayedFocusGain(false)
                .build()
            focusRequest = request
            val result = am.requestAudioFocus(request)
            if (result == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
                Log.d(TAG, "Audio focus request was not granted; continuing without it")
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not request audio focus", e)
        }
    }

    fun abandon(ctx: Context?) {
        val am = audioManager(ctx) ?: return

        try {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not abandon audio focus", e)
        }
    }

    private fun audioManager(ctx: Context?): AudioManager? {
        if (ctx == null) return null
        return ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager?
    }

    private companion object {
        private const val TAG = "AudioFocusRequester"
    }
}
