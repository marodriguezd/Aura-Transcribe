package com.marodriguezd.auratranscribe

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.marodriguezd.auratranscribe.ui.home.HomePipelineState
import com.marodriguezd.auratranscribe.ui.home.HomeScreen
import com.marodriguezd.auratranscribe.ui.home.HomeSetupState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Piece R1's first golden: the Home destination at rest — setup
 * complete, the pipeline's slim status line lit, the stats row and two
 * history cards below the hero — in the dark Verdigrís theme, rendered
 * on the JVM by Paparazzi (layoutlib). The render proves composition,
 * colour and typography; the glass material itself stays judged on
 * the device (progress.md §2.JX records the limit).
 *
 * Determinism: the screen formats entry times and the stats count
 * through the platform's locale/timezone-sensitive formatters, so the
 * test pins both before rendering, and the entries carry fixed
 * timestamps — the same golden must verify on any host.
 */
class HomeScreenRenderTest {

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    @Before
    fun pinFormatters() {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @Test
    fun homeReadyDark() {
        paparazzi.snapshot {
            AuraTheme(darkTheme = true) {
                HomeScreen(
                    setup = HomeSetupState(
                        modelDone = true,
                        overlayDone = true,
                        accessibilityDone = true,
                    ),
                    pipeline = HomePipelineState(
                        statusRes = R.string.home_pipeline_cleaned,
                        cleaned = true,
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
                    onStartDictating = {},
                    onPipelineFixClick = {},
                    onNotesClick = {},
                    onCopyEntry = {},
                    onDeleteEntry = {},
                    onClearHistory = {},
                )
            }
        }
    }

    private companion object {
        // 2025-12-19 09:41 and 08:17 UTC.
        const val ENTRY_ONE_MS = 1_766_137_260_000L
        const val ENTRY_TWO_MS = 1_766_132_220_000L
    }
}
