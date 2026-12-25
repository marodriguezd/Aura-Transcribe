package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.models.ModelRowState
import com.marodriguezd.auratranscribe.ui.models.ModelsScreen
import com.marodriguezd.auratranscribe.ui.models.ModelsState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone

/**
 * The R1 harness on the M3 piece: the Models screen as the Nano
 * migration leaves it — the Cohere Transcribe 2 Nano installed and
 * active (the catalogue's real file name and byte count, shown at
 * the size the fixture formats), the Parakeet v3 installed beside it
 * as the downloadable alternative D-M1 keeps, and the local-LLM
 * summary naming the Qwen3.5 0.8B. No dialog is open: the golden pins
 * the screen's resting composition, its flat cards and the active
 * model's ring.
 *
 * The render proves composition, colour and typography; the glass
 * material itself stays judged on the device (the R1 plan records
 * the limit). Display strings in the fixture state are the fixture's
 * own, in the screen's Spanish-first voice like the Home golden's
 * entries; file names and sizes are the catalogue's real ones.
 */
@PreviewTest
@Preview(
    name = "Models with Nano active, dark Verdigris",
    showBackground = true,
    widthDp = 393,
    heightDp = 851,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun ModelsNanoActiveScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ModelsScreen(
                state = ModelsState(
                    statusText = "Cohere Transcribe 2 Nano activo",
                    models = listOf(
                        ModelRowState(
                            fileName = "cohere-transcribe-2-nano-q4_k.gguf",
                            sizeLabel = "271 MB",
                            badgeLine = null,
                            active = true,
                        ),
                        ModelRowState(
                            fileName = "parakeet-tdt-0.6b-v3-Q4_K_M.gguf",
                            sizeLabel = "463 MB",
                            badgeLine = null,
                            active = false,
                        ),
                    ),
                    llmSummary = "Qwen3.5 0.8B · instalado",
                    languageLabels = listOf("Español", "English", "Deutsch"),
                    languageIndex = 0,
                    latencyLabels = listOf("Equilibrado"),
                    latencyIndex = 0,
                    threadsLabels = listOf("4"),
                    threadsIndex = 0,
                ),
                cloudUrl = "",
                cloudModel = "",
                cloudKey = "",
                links = null,
                recommendations = null,
                engineOptions = null,
                deleteTarget = null,
                importBadVisible = false,
                unverifiedPackTitle = null,
                onBack = {},
                onModelSelect = {},
                onModelDelete = {},
                onDeleteConfirm = {},
                onDeleteDismiss = {},
                onDownloadCancel = {},
                onRecommendationsClick = {},
                onPackClick = {},
                onPickClick = {},
                onRecommendationsDismiss = {},
                onImportClick = {},
                onImportBadDismiss = {},
                onLinksClick = {},
                onLinkClick = {},
                onLinksDismiss = {},
                onEngineOptionClick = {},
                onEngineOptionsDismiss = {},
                onUnverifiedConfirm = {},
                onUnverifiedDismiss = {},
                onManageLlmClick = {},
                onLanguageSelect = {},
                onTranslateChange = {},
                onLatencySelect = {},
                onThreadsSelect = {},
                onBackendSelect = {},
                onCloudEngineSelect = {},
                onCloudProviderSelect = {},
                onCloudUrlChange = {},
                onCloudModelChange = {},
                onCloudKeyChange = {},
                onCloudSaveClick = {},
                onCloudOpenFileClick = {},
            )
        }
    }
}
