package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.ime.ImeCallbacks
import com.marodriguezd.auratranscribe.ui.ime.ImeKeyboard
import com.marodriguezd.auratranscribe.ui.ime.ImeUiState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone

/**
 * The R1 harness on the register-selector piece: the IME panel at
 * rest with AI Fix on and the Very casual chip selected — Miguel's
 * lived register — pinning the selector's centred seat under the
 * status row and its selected register (the house selection
 * colours) against the panel's glass sheet.
 *
 * The render proves composition and colour; the glass material
 * itself stays judged on the device (the R1 plan records the
 * limit). The state is a plain snapshot, as the service pushes it:
 * status and hint arrive already resolved, so the preview passes
 * the English words the service would hand it.
 */
@PreviewTest
@Preview(
    name = "IME panel with register selector, dark Verdigris",
    showBackground = true,
    widthDp = 360,
    heightDp = 420,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun ImeKeyboardScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ImeKeyboard(
                state = ImeUiState.INITIAL.copy(
                    statusText = "Tap to dictate",
                    hintText = "Tap the circle and speak",
                    ppChecked = true,
                    ppEnabled = true,
                    register = PromptProfiles.VERY_CASUAL_ID,
                ),
                audioLevel = 0f,
                windowVisible = true,
                callbacks = ImeCallbacks(
                    onRecordTap = {},
                    onCancel = {},
                    onSwitchKeyboard = {},
                    onBackspace = {},
                    onSpace = {},
                    onEnter = {},
                    onPpToggle = {},
                    onRegisterSelected = {},
                ),
            )
        }
    }
}
