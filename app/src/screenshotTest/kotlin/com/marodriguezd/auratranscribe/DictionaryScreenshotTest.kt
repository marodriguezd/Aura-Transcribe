package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.dictionary.DictionaryScreen
import com.marodriguezd.auratranscribe.ui.dictionary.DictionaryState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * The Dictionary destination at rest for the UX review baseline
 * (2026-12-21): auto-learn on, three terms as chips, one learned
 * candidate waiting, and the words list below — the screen as the
 * user actually meets it, in the dark Verdigrís theme. Same
 * harness contract as the Home golden: layoutlib proves
 * composition, colour and typography; the glass stays judged on
 * the device.
 */
@PreviewTest
@Preview(
    name = "Dictionary populated, dark Verdigris",
    showBackground = true,
    widthDp = 393,
    heightDp = 851,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun DictionaryPopulatedDarkScreenshotTest() {
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            DictionaryScreen(
                state = DictionaryState(
                    loaded = true,
                    autoLearn = true,
                    words = listOf("mullidito", "verdigris"),
                    candidates = listOf("astel"),
                    terms = listOf("Kiri", "Clara", "Project Mountain"),
                ),
                onAutoLearnChange = {},
                onSaveWord = { _, _ -> },
                onDeleteWord = {},
                onSaveTerm = { _, _ -> },
                onDeleteTerm = {},
                onAcceptCandidate = {},
                onDiscardCandidate = {},
                onSnippetsClick = {},
            )
        }
    }
}
