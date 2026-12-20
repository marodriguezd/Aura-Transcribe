package com.marodriguezd.auratranscribe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.material.snackbar.Snackbar
import com.marodriguezd.auratranscribe.ui.subtitles.LiveSubtitleScreen
import com.marodriguezd.auratranscribe.ui.subtitles.LiveSubtitleState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale

/**
 * The live-subtitles start screen: the source-language and
 * translation pickers, the start flow (overlay permission, then the
 * MediaProjection consent whose result starts [LiveSubtitleService]),
 * the offer to save the last session's .srt, and the advanced
 * PROJECT_MEDIA help. The activity owns the picker state, the flow
 * state and every action; [LiveSubtitleScreen] only renders. The
 * subtitle pipeline itself — service, capture, translation — is
 * untouched: the service is started with the same intent, action and
 * extras as before.
 */
class LiveSubtitleActivity : AppCompatActivity() {
    private lateinit var projectionManager: MediaProjectionManager
    private var prewarmTranslator: OnDeviceSubtitleTranslator? = null
    private var waitingForOverlayPermission = false
    private var projectionStarted = false

    private var state by mutableStateOf(LiveSubtitleState())
    private var advancedCommands by mutableStateOf<Pair<String, String>?>(null)

    private val projectionLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK || result.data == null) {
                UiNotify.shortToast(this, getString(R.string.subs_screen_capture_denied))
                finish()
                return@registerForActivityResult
            }

            val serviceIntent = Intent(this, LiveSubtitleService::class.java)
            serviceIntent.action = LiveSubtitleService.ACTION_START
            serviceIntent.putExtra("code", result.resultCode)
            serviceIntent.putExtra("data", result.data)

            startForegroundService(serviceIntent)
            finish()
        }

    private val srtSaveLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) writeStoredSrtTo(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Restore the flow state across recreation (rotation while the user
        // is in the system overlay settings, or while the screen-capture
        // consent is up): without it onResume would never resume the pending
        // overlay wait, and the projection consent could be launched twice.
        if (savedInstanceState != null) {
            waitingForOverlayPermission =
                savedInstanceState.getBoolean(STATE_WAITING_OVERLAY, false)
            projectionStarted =
                savedInstanceState.getBoolean(STATE_PROJECTION_STARTED, false)
        }

        projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val sourceTags = ArrayList(SubtitleTranslationTargets.SOURCE_TAGS)
        val targetTags = ArrayList(SubtitleTranslationTargets.TAGS)
        state = LiveSubtitleState(
            sourceTags = sourceTags,
            sourceLabels = languageLabels(sourceTags, R.string.subtitle_source_language_auto),
            sourceIndex = maxOf(
                0,
                sourceTags.indexOf(SubtitlePrefs.getSourceLanguage(this)),
            ),
            targetTags = targetTags,
            targetLabels = languageLabels(targetTags, R.string.subtitle_translation_auto),
            targetIndex = maxOf(
                0,
                targetTags.indexOf(SubtitlePrefs.getTranslationTarget(this)),
            ),
        )
        setContent {
            AuraTheme {
                LiveSubtitleScreen(
                    state = state,
                    advancedCommands = advancedCommands,
                    onSourceSelected = { onSourceSelected(it) },
                    onTargetSelected = { onTargetSelected(it) },
                    onStartClick = { beginSubtitleFlow() },
                    onSaveSrtClick = { srtSaveLauncher.launch("subtitles.srt") },
                    onAdvancedClick = { showSubsAdvancedDialog() },
                    onCopyAllowCommand = { copyAllowCommand() },
                    onAdvancedDismiss = { advancedCommands = null },
                )
            }
        }
        prewarmTranslator(false)
    }

    /** The old spinners' labels: the localised "automatic" entry, then
     *  each tag's display name with the tag itself in parentheses. */
    private fun languageLabels(tags: List<String>, autoRes: Int): List<String> =
        tags.map { tag ->
            if (SubtitleTranslationTargets.AUTO == tag) {
                getString(autoRes)
            } else {
                Locale.forLanguageTag(tag).displayName + " (" + tag + ")"
            }
        }

    private fun onSourceSelected(index: Int) {
        val tag = state.sourceTags[index]
        if (tag == SubtitlePrefs.getSourceLanguage(this)) return
        SubtitlePrefs.setSourceLanguage(this, tag)
        state = state.copy(sourceIndex = index)
        Snackbar.make(
            findViewById(android.R.id.content),
            getString(R.string.subtitle_source_language_saved),
            Snackbar.LENGTH_LONG,
        ).show()
        prewarmTranslator(false)
    }

    private fun onTargetSelected(index: Int) {
        val tag = state.targetTags[index]
        if (tag == SubtitlePrefs.getTranslationTarget(this)) return
        SubtitlePrefs.setTranslationTarget(this, tag)
        state = state.copy(targetIndex = index)
        Snackbar.make(
            findViewById(android.R.id.content),
            getString(R.string.subtitle_translation_saved),
            Snackbar.LENGTH_LONG,
        ).show()
        prewarmTranslator(true)
    }

    /**
     * The PROJECT_MEDIA appops help lives here, next to the session it
     * belongs to, so every subtitle control sits on this one screen
     * (the Settings card only keeps the entry point).
     */
    private fun showSubsAdvancedDialog() {
        val allowCmd = "adb shell appops set --user 0 " + packageName +
            " PROJECT_MEDIA allow"
        val resetCmd = "adb shell appops set --user 0 " + packageName +
            " PROJECT_MEDIA default"
        advancedCommands = allowCmd to resetCmd
    }

    private fun copyAllowCommand() {
        val allowCmd = advancedCommands?.first ?: return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager?
        clipboard?.setPrimaryClip(ClipData.newPlainText("adb", allowCmd))
        Snackbar.make(
            findViewById(android.R.id.content),
            getString(R.string.subs_advanced_copied),
            Snackbar.LENGTH_LONG,
        ).show()
        advancedCommands = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_WAITING_OVERLAY, waitingForOverlayPermission)
        outState.putBoolean(STATE_PROJECTION_STARTED, projectionStarted)
    }

    private fun beginSubtitleFlow() {
        if (Settings.canDrawOverlays(this)) {
            startProjection()
        } else if (RestrictedSettingsGuide.showIfNeeded(
                this,
                RestrictedSettingsGuide.Target.OVERLAY,
                {
                    waitingForOverlayPermission = true
                    openOverlaySettings()
                },
                { waitingForOverlayPermission = false },
            )
        ) {
            // Guide shown: the flow resumes from onResume when the
            // user continues to the permission screen and grants it.
        } else {
            waitingForOverlayPermission = true
            openOverlaySettings()
        }
    }

    private fun openOverlaySettings() {
        UiNotify.longToast(this, getString(R.string.subs_grant_overlay_permission))

        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + packageName),
            )
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open overlay settings", e)

            try {
                val appSettings = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + packageName),
                )
                appSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(appSettings)
                UiNotify.longToast(this, getString(R.string.subs_enable_overlay_app_settings))
            } catch (e2: Exception) {
                Log.e(TAG, "Failed to open app settings", e2)
                UiNotify.shortToast(this, getString(R.string.subs_enable_overlay_settings))
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()

        // The save offer reflects the most recent finished session: the
        // service stores its .srt when a session ends, and this screen is
        // where the user comes back to afterwards.
        state = state.copy(srtAvailable = SubtitleSrtStore.hasSession(this))

        if (waitingForOverlayPermission) {
            waitingForOverlayPermission = false
            if (Settings.canDrawOverlays(this)) {
                startProjection()
            } else {
                UiNotify.shortToast(this, getString(R.string.subs_overlay_required))
            }
        }
    }

    /**
     * Warms the ML Kit language pack for the selected source/target
     * pair so the first live captions are already translated. With an
     * automatic source the two likeliest sources (English, Chinese)
     * are warmed. `notify` surfaces the pack's visible states
     * (downloading / ready / failed) as snackbars; it is set for the
     * user-initiated target change and left off for the silent warm on
     * screen open and on source changes.
     */
    private fun prewarmTranslator(notify: Boolean) {
        val target = SubtitlePrefs.getTranslationTarget(this)
        val targetCode = SubtitleTranslationTargets.languageCode(target) ?: return

        val source = SubtitlePrefs.getSourceLanguage(this)
        val sourceCode: String? = SubtitleTranslationTargets.primaryTag(source)
        val translator = prewarmTranslatorInstance()
        if (sourceCode == null) {
            translator.prewarm("en", targetCode, if (notify) translationStatusCallback() else null)
            translator.prewarm("zh", targetCode, null)
        } else {
            translator.prewarm(
                sourceCode,
                targetCode,
                if (notify) translationStatusCallback() else null,
            )
        }
    }

    private fun prewarmTranslatorInstance(): OnDeviceSubtitleTranslator {
        val existing = prewarmTranslator
        if (existing != null) return existing
        val created = OnDeviceSubtitleTranslator()
        prewarmTranslator = created
        return created
    }

    private fun translationStatusCallback(): OnDeviceSubtitleTranslator.PrewarmCallback =
        object : OnDeviceSubtitleTranslator.PrewarmCallback {
            override fun onReady() {
                showTranslationStatus(R.string.subtitle_translation_ready)
            }

            override fun onUnavailable() {
                showTranslationStatus(R.string.subtitle_translation_download_failed)
            }

            override fun onDownloading() {
                showTranslationStatus(R.string.subtitle_translation_downloading)
            }
        }

    private fun showTranslationStatus(stringRes: Int) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            Snackbar.make(
                findViewById(android.R.id.content),
                getString(stringRes),
                Snackbar.LENGTH_LONG,
            ).show()
        }
    }

    override fun onDestroy() {
        val translator = prewarmTranslator
        if (translator != null) {
            translator.cancelAll()
            prewarmTranslator = null
        }
        super.onDestroy()
    }

    /** Copies the stored session .srt into the document the user picked. */
    private fun writeStoredSrtTo(uri: Uri) {
        Thread({
            var ok = false
            val source = SubtitleSrtStore.file(this)
            try {
                FileInputStream(source).use { input ->
                    val out: OutputStream = contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("No output stream for $uri")
                    out.use { output ->
                        val buffer = ByteArray(8192)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                        }
                    }
                }
                ok = true
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the session subtitles", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not save the session subtitles", e)
            }
            val saved = ok
            runOnUiThread {
                UiNotify.shortToast(
                    this,
                    getString(if (saved) R.string.srt_saved else R.string.srt_save_failed),
                )
            }
        }, "subtitle-srt-export").start()
    }

    private fun startProjection() {
        if (projectionStarted) return
        projectionStarted = true
        try {
            projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
        } catch (t: RuntimeException) {
            // A failed launch must not latch the flow shut (B7):
            // the flag was set before launching, so a throw left
            // every later tap returning silently at the guard.
            projectionStarted = false
            Log.w(TAG, "Screen capture launch failed", t)
        }
    }

    companion object {
        private const val TAG = "LiveSubtitleActivity"
        private const val STATE_WAITING_OVERLAY = "state_waiting_overlay_permission"
        private const val STATE_PROJECTION_STARTED = "state_projection_started"
    }
}
