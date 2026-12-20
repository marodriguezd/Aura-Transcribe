package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.bubble.BubblePill
import com.marodriguezd.auratranscribe.ui.bubble.BubblePillState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone

/**
 * The R1 harness on the M8 piece: the floating bubble's resting pill
 * inside its post-delivery copy window — the copy circle at the left
 * of the brand square, exactly the state `OverlayPillPolicy` derives
 * for the five seconds after a delivery lands. The pill is a pure
 * composable of its snapshot, so the golden pins the M8 affordance's
 * geometry and register without the overlay service.
 *
 * The render proves composition and colour; the glass material
 * itself stays judged on the device (the R1 plan records the limit).
 * The preview is sized to the pill, not the phone: the resting row is
 * the copy circle, its gap and the 56 dp square inside the pill's
 * own 8 dp margin.
 */
@PreviewTest
@Preview(
    name = "Bubble pill resting with copy offer, dark Verdigris",
    showBackground = true,
    widthDp = 180,
    heightDp = 110,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun BubblePillCopyOfferScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BubblePill(
                    state = BubblePillState.RESTING.copy(
                        copyAction = OverlayPillPolicy.CopyAction.OFFER,
                    ),
                    level = 0f,
                    waveformActive = false,
                )
            }
        }
    }
}
