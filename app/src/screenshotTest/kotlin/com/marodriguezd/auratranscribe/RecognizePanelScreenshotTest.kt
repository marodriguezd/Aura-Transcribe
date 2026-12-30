package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.recognize.RecognizePanel
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone

/**
 * The dictation popup's panel at work (wave 5, §3.11 Fase B):
 * the invariant dark panel over the translucent window — the
 * state word with its language tag, the acoustic chamber with
 * the shared 11-bar waveform mid-dictation, and the family's
 * two tiles. The render proves composition and colour; the
 * overlay's life over other apps stays judged on the device.
 */
@PreviewTest
@Preview(
    name = "Recognize panel listening, dark Verdigris",
    showBackground = true,
    widthDp = 360,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun RecognizePanelScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            RecognizePanel(
                statusText = "Listening… (tap to stop)",
                level = 0.6f,
                recording = true,
                processing = false,
                languageTag = "English",
                onCancel = {},
                onConfirm = {},
            )
        }
    }
}
