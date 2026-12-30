package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.file.TranscribeFileScreen
import com.marodriguezd.auratranscribe.ui.file.TranscribeFileUiState
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone

/**
 * The file-transcription screen at work (wave 8, §3.12 Fase B):
 * the progress seat — spinner in `primary`, the phase on the
 * status line, Cancel as the secondary action — and the finished
 * state, the transcript in the elevated monolith card with its
 * actions stacked vertically (the D-27 stack) and the SRT pair
 * under Copy. The render proves composition and colour; the
 * decode flow itself stays judged on the device (§11.4).
 */
@PreviewTest
@Preview(
    name = "Transcribe file progress, dark Verdigris",
    showBackground = true,
    widthDp = 360,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun TranscribeFileProgressScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        AuraAuroraShell {
            TranscribeFileScreen(
                state = TranscribeFileUiState(
                    statusText = "Transcribing…",
                ),
                onClose = {},
                onCancel = {},
                onCopy = {},
                onSaveSrt = {},
                onShareSrt = {},
                onEngineSettings = {},
            )
        }
    }
}

@PreviewTest
@Preview(
    name = "Transcribe file result, dark Verdigris",
    showBackground = true,
    widthDp = 360,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun TranscribeFileResultScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        AuraAuroraShell {
            TranscribeFileScreen(
                state = TranscribeFileUiState(
                    progressAreaVisible = false,
                    resultVisible = true,
                    resultText = "Cuanto sobre mi frente y solas nubes brillando " +
                        "un punto al sol entre mis sueños desfilaron como " +
                        "aves peregrinas de su canto al compás llevando el vuelo.",
                    srtActionsVisible = true,
                ),
                onClose = {},
                onCancel = {},
                onCopy = {},
                onSaveSrt = {},
                onShareSrt = {},
                onEngineSettings = {},
            )
        }
    }
}
