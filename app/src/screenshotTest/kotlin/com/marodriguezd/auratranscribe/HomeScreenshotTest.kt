package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.home.HomePipelineState
import com.marodriguezd.auratranscribe.ui.home.HomeScreen
import com.marodriguezd.auratranscribe.ui.home.HomeSetupState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone

/**
 * Piece R1's first golden, route A: the Home destination at rest —
 * setup complete, the pipeline's slim status line lit, the stats row
 * and two history cards below the hero — in the dark Verdigrís theme,
 * rendered on the host by the official Compose Preview Screenshot
 * Testing tool (layoutlib). The render proves composition, colour and
 * typography; the glass material itself stays judged on the device
 * (the R1 plan records the limit).
 *
 * The harness: previews marked @PreviewTest in this source set are
 * the tests. `updateDebugScreenshotTest` (re)generates the reference
 * PNG under `src/screenshotTestDebug/reference/` — a deliberate visual
 * change regenerates its goldens in the same PR — and
 * `validateDebugScreenshotTest` renders again and fails on drift.
 * The preview's size is the Pixel 5 logical size (1080×2340 at
 * 440 dpi) the blocked Paparazzi attempt targeted (PR #234).
 *
 * Determinism: the screen formats entry times and the stats count
 * through the platform's locale/timezone-sensitive formatters, so the
 * preview pins both before composing, and the entries carry fixed
 * timestamps — the same golden must verify on any host. The preview
 * name stays pure ASCII: it becomes a file name in the tool's report
 * tree, and a non-ASCII name fails report generation on hosts whose
 * file encoding is not UTF-8 (measured on this harness's first run).
 */
@PreviewTest
@Preview(
    name = "Home ready, dark Verdigris",
    showBackground = true,
    widthDp = 393,
    heightDp = 851,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun HomeReadyDarkScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        // The screen itself paints no canvas — in the app the window's
        // aura_canvas register sits behind it — so the golden wraps it
        // in the theme background to render the register the device
        // shows, not the preview tool's white default.
        Surface(color = MaterialTheme.colorScheme.background) {
            HomeScreen(
                setup = HomeSetupState(
                    modelDone = true,
                    overlayDone = true,
                    accessibilityDone = true,
                ),
                pipeline = HomePipelineState(
                    statusRes = R.string.home_pipeline_cleaned,
                    cleaned = true,
                    modelName = "Cohere Transcribe 2 Nano",
                ),
                entries = listOf(
                    DictationHistory.Entry(
                        ENTRY_ONE_MS,
                        "Esto es una nota de prueba para ver cómo queda el historial.",
                    ),
                    DictationHistory.Entry(
                        ENTRY_TWO_MS,
                        "Recuerda que mañana hay que revisar la presentación.",
                        null,
                        DictationHistory.UNKNOWN_DURATION_MS,
                        "recuerda que mañana hay que revisar la presentacion",
                    ),
                ),
                historyDayLabel = { "Hoy" },
                onModelStepClick = {},
                onOverlayStepClick = {},
                onAccessibilityStepClick = {},
                onStatsClick = {},
                onModelsClick = {},
                onPipelineFixClick = {},
                onNotesClick = {},
                onDictateClick = {},
                bubbleEnabled = true,
                onBubbleToggle = {},
                onCopyEntry = {},
                onDeleteEntry = {},
                onClearHistory = {},
            )
        }
    }
}

/**
 * Wave 4's second Home golden: the setup state — the checklist
 * incomplete and the pipeline's fix armed, so the status zone is
 * the two amber protagonist cards (§3.2's amber register with
 * its hairline and the squircle step numbers) under the header
 * badge. The ready golden above cannot show this family: with
 * setup complete the zone collapses to the slim band. Same
 * determinism pins as the ready preview.
 */
@PreviewTest
@Preview(
    name = "Home setup, dark Verdigris",
    showBackground = true,
    widthDp = 393,
    heightDp = 851,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun HomeSetupDarkScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            HomeScreen(
                setup = HomeSetupState(
                    modelDone = false,
                    overlayDone = false,
                    accessibilityDone = false,
                ),
                pipeline = HomePipelineState(
                    statusRes = R.string.home_pipeline_raw,
                    cleaned = false,
                    fixLabelRes = R.string.home_pipeline_turn_on,
                ),
                entries = emptyList(),
                historyDayLabel = { "Hoy" },
                onModelStepClick = {},
                onOverlayStepClick = {},
                onAccessibilityStepClick = {},
                onStatsClick = {},
                onModelsClick = {},
                onPipelineFixClick = {},
                onNotesClick = {},
                onDictateClick = {},
                bubbleEnabled = false,
                onBubbleToggle = {},
                onCopyEntry = {},
                onDeleteEntry = {},
                onClearHistory = {},
            )
        }
    }
}

// 2025-12-19 09:41 and 08:17 UTC.
private const val ENTRY_ONE_MS = 1_766_137_260_000L
private const val ENTRY_TWO_MS = 1_766_132_220_000L
