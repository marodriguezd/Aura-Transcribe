package dev.notune.transcribe;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.util.Log;

public class AudioFocusPauser {
    private static final String TAG = "AudioFocusPauser";
    private AudioFocusRequest focusRequest = null;

    private final AudioManager.OnAudioFocusChangeListener listener = focusChange -> {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_LOSS:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                Log.d(TAG, "Audio focus lost (code " + focusChange + ")");
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                Log.d(TAG, "Audio focus gained");
                break;
            default:
                Log.d(TAG, "Audio focus change: " + focusChange);
                break;
        }
    };

    public void request(Context ctx) {
        AudioManager am = audioManager(ctx);
        if (am == null) return;

        try {
            abandon(ctx);

            AudioAttributes playbackAttributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(playbackAttributes)
                    .setOnAudioFocusChangeListener(listener)

                    .setWillPauseWhenDucked(true)
                    .setAcceptsDelayedFocusGain(false)
                    .build();
            int result = am.requestAudioFocus(focusRequest);
            if (result == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
                Log.d(TAG, "Audio focus request was not granted; continuing without it");
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not request audio focus", e);
        }
    }

    public void abandon(Context ctx) {
        AudioManager am = audioManager(ctx);
        if (am == null) return;

        try {
            if (focusRequest != null) {
                am.abandonAudioFocusRequest(focusRequest);
            }
            focusRequest = null;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not abandon audio focus", e);
        }
    }

    private AudioManager audioManager(Context ctx) {
        if (ctx == null) return null;
        return (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
    }
}
