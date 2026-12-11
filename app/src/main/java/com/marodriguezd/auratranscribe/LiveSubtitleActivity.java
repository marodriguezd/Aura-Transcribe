package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class LiveSubtitleActivity extends AppCompatActivity {
    private static final String TAG = "LiveSubtitleActivity";
    private static final String STATE_WAITING_OVERLAY = "state_waiting_overlay_permission";
    private static final String STATE_PROJECTION_STARTED = "state_projection_started";
    private MediaProjectionManager mProjectionManager;
    private OnDeviceSubtitleTranslator mPrewarmTranslator;
    private boolean mWaitingForOverlayPermission = false;
    private boolean mProjectionStarted = false;

    private final ActivityResultLauncher<Intent> projectionLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) {
                    UiNotify.shortToast(this, getString(R.string.subs_screen_capture_denied));
                    finish();
                    return;
                }

                Intent serviceIntent = new Intent(this, LiveSubtitleService.class);
                serviceIntent.setAction(LiveSubtitleService.ACTION_START);
                serviceIntent.putExtra("code", result.getResultCode());
                serviceIntent.putExtra("data", result.getData());

                startForegroundService(serviceIntent);
                finish();
            });

    private final ActivityResultLauncher<String> srtSaveLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"),
                    uri -> {
                        if (uri != null) writeStoredSrtTo(uri);
                    });

    @Override
    public void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_live_subtitle);

        SystemBars.padKeepingBasePadding(findViewById(R.id.live_subtitle_root));

        // Restore the flow state across recreation (rotation while the user
        // is in the system overlay settings, or while the screen-capture
        // consent is up): without it onResume would never resume the pending
        // overlay wait, and the projection consent could be launched twice.
        if (savedInstanceState != null) {
            mWaitingForOverlayPermission =
                    savedInstanceState.getBoolean(STATE_WAITING_OVERLAY, false);
            mProjectionStarted =
                    savedInstanceState.getBoolean(STATE_PROJECTION_STARTED, false);
        }

        mProjectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);

        setupSubtitleSourceLanguageSpinner(findViewById(R.id.spinner_subtitle_source_language));
        setupSubtitleTranslationSpinner(findViewById(R.id.spinner_subtitle_translation));
        findViewById(R.id.btn_live_subs_start).setOnClickListener(v -> beginSubtitleFlow());
        findViewById(R.id.btn_save_subtitle_srt).setOnClickListener(
                v -> srtSaveLauncher.launch("subtitles.srt"));
        prewarmTranslator();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_WAITING_OVERLAY, mWaitingForOverlayPermission);
        outState.putBoolean(STATE_PROJECTION_STARTED, mProjectionStarted);
    }

    private void beginSubtitleFlow() {
        if (Settings.canDrawOverlays(this)) {
            startProjection();
        } else if (RestrictedSettingsGuide.showIfNeeded(this,
                RestrictedSettingsGuide.Target.OVERLAY,
                () -> {
                    mWaitingForOverlayPermission = true;
                    openOverlaySettings();
                },
                () -> mWaitingForOverlayPermission = false)) {
            // Guide shown: the flow resumes from onResume when the
            // user continues to the permission screen and grants it.
        } else {
            mWaitingForOverlayPermission = true;
            openOverlaySettings();
        }
    }

    private void openOverlaySettings() {
        UiNotify.longToast(this, getString(R.string.subs_grant_overlay_permission));

        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to open overlay settings", e);

            try {
                Intent appSettings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                appSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(appSettings);
                UiNotify.longToast(this, getString(R.string.subs_enable_overlay_app_settings));
            } catch (Exception e2) {
                Log.e(TAG, "Failed to open app settings", e2);
                UiNotify.shortToast(this, getString(R.string.subs_enable_overlay_settings));
                finish();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        // The save offer reflects the most recent finished session: the
        // service stores its .srt when a session ends, and this screen is
        // where the user comes back to afterwards.
        findViewById(R.id.btn_save_subtitle_srt).setVisibility(
                SubtitleSrtStore.hasSession(this) ? View.VISIBLE : View.GONE);

        if (mWaitingForOverlayPermission) {
            mWaitingForOverlayPermission = false;
            if (Settings.canDrawOverlays(this)) {
                startProjection();
            } else {
                UiNotify.shortToast(this, getString(R.string.subs_overlay_required));
            }
        }
    }

    private void prewarmTranslator() {
        String target = SubtitlePrefs.getTranslationTarget(this);
        String targetCode = SubtitleTranslationTargets.mlKitCode(target);
        if (targetCode == null) return;

        String source = SubtitlePrefs.getSourceLanguage(this);
        String sourceCode = SubtitleTranslationTargets.primaryTag(source);
        OnDeviceSubtitleTranslator translator = prewarmTranslatorInstance();
        if (sourceCode == null) {
            translator.prewarm("en", targetCode, null);
            translator.prewarm("zh", targetCode, null);
        } else {
            translator.prewarm(sourceCode, targetCode, null);
        }
    }

    private OnDeviceSubtitleTranslator prewarmTranslatorInstance() {
        if (mPrewarmTranslator == null) mPrewarmTranslator = new OnDeviceSubtitleTranslator();
        return mPrewarmTranslator;
    }

    @Override
    protected void onDestroy() {
        if (mPrewarmTranslator != null) {
            mPrewarmTranslator.cancelAll();
            mPrewarmTranslator = null;
        }
        super.onDestroy();
    }

    /** Copies the stored session .srt into the document the user picked. */
    private void writeStoredSrtTo(Uri uri) {
        new Thread(() -> {
            boolean ok;
            File source = SubtitleSrtStore.file(this);
            try (InputStream in = new FileInputStream(source);
                 OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("No output stream for " + uri);
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                ok = true;
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Could not save the session subtitles", e);
                ok = false;
            }
            boolean saved = ok;
            runOnUiThread(() -> UiNotify.shortToast(this,
                    getString(saved ? R.string.srt_saved : R.string.srt_save_failed)));
        }, "subtitle-srt-export").start();
    }

    private void startProjection() {
        if (mProjectionStarted) return;
        mProjectionStarted = true;
        projectionLauncher.launch(mProjectionManager.createScreenCaptureIntent());
    }

    private void setupSubtitleSourceLanguageSpinner(Spinner spinner) {
        List<String> tags = new ArrayList<>(SubtitleTranslationTargets.SOURCE_TAGS);
        List<String> labels = new ArrayList<>(tags.size());
        for (String tag : tags) {
            labels.add(SubtitleTranslationTargets.AUTO.equals(tag)
                    ? getString(R.string.subtitle_source_language_auto)
                    : Locale.forLanguageTag(tag).getDisplayName() + " (" + tag + ")");
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        String stored = SubtitlePrefs.getSourceLanguage(this);
        spinner.setSelection(Math.max(0, tags.indexOf(stored)), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String tag = tags.get(position);
                if (tag.equals(SubtitlePrefs.getSourceLanguage(LiveSubtitleActivity.this))) return;
                SubtitlePrefs.setSourceLanguage(LiveSubtitleActivity.this, tag);
                Snackbar.make(findViewById(android.R.id.content),
                        getString(R.string.subtitle_source_language_saved), Snackbar.LENGTH_LONG).show();

                prewarmTranslator();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void setupSubtitleTranslationSpinner(Spinner spinner) {
        List<String> tags = new ArrayList<>(SubtitleTranslationTargets.TAGS);
        List<String> labels = new ArrayList<>(tags.size());
        for (String tag : tags) {
            labels.add(SubtitleTranslationTargets.AUTO.equals(tag)
                    ? getString(R.string.subtitle_translation_auto)
                    : Locale.forLanguageTag(tag).getDisplayName() + " (" + tag + ")");
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        String stored = SubtitlePrefs.getTranslationTarget(this);
        spinner.setSelection(Math.max(0, tags.indexOf(stored)), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String tag = tags.get(position);
                if (tag.equals(SubtitlePrefs.getTranslationTarget(LiveSubtitleActivity.this))) return;
                SubtitlePrefs.setTranslationTarget(LiveSubtitleActivity.this, tag);
                Snackbar.make(findViewById(android.R.id.content),
                        getString(R.string.subtitle_translation_saved), Snackbar.LENGTH_LONG).show();
                prewarmTranslator();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }
}
