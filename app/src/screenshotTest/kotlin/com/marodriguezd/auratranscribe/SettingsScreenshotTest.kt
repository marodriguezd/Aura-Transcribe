package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.settings.SettingsScreen
import com.marodriguezd.auratranscribe.ui.settings.SettingsState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * The Settings destination at rest for the UX review baseline
 * (2026-12-21): voice ready, the bubble on, a model status line —
 * the first screenful as the user meets it, in the dark Verdigrís
 * theme. Same harness contract as the Home golden.
 */
@PreviewTest
@Preview(
    name = "Settings top, dark Verdigris",
    showBackground = true,
    widthDp = 393,
    heightDp = 851,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun SettingsTopDarkScreenshotTest() {
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            SettingsScreen(
                state = SettingsState(
                    voiceReady = true,
                    voiceMessage = "Voice recognition is ready.",
                    voiceTryEnabled = true,
                    floatingEnabled = true,
                    modelStatus = "Cohere Transcribe 2 Nano",
                    localLlmName = "Qwen3-0.6B",
                ),
                micLevel = 0f,
                onThemeChange = {},
                onLanguageChange = {},
                onVoiceGrantClick = {},
                onVoiceTryClick = {},
                onVoiceHelpClick = {},
                onFloatingChange = {},
                onOverlayPermissionClick = {},
                onAccessibilityPermissionClick = {},
                onFieldScopeChange = {},
                onMicModeChange = {},
                onMicTestClick = {},
                onSubsStartClick = {},
                onModelsClick = {},
                onPostProcessClick = {},
                onIdleUnloadChange = {},
                onImeSettingsClick = {},
                onAutoRecordChange = {},
                onPauseAudioChange = {},
                onSelectTranscriptionChange = {},
                onRecordBackgroundChange = {},
                onAutoStopChange = {},
                onCleanupChange = {},
                onSubtitleLinesChange = {},
                onBackupExportClick = {},
                onBackupImportClick = {},
                onAboutClick = {},
            )
        }
    }
}
