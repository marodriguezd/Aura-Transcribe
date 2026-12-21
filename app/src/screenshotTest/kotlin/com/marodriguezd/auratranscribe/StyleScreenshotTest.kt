package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.style.StyleProfileItem
import com.marodriguezd.auratranscribe.ui.style.StyleScreen
import com.marodriguezd.auratranscribe.ui.style.StyleState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * The Style destination at rest for the UX review baseline
 * (2026-12-21): the Personal context in view, Formal resolved for
 * it, the built-in profiles and one custom below — the same state
 * the screen's own previews compose. Dark Verdigrís, same harness
 * contract as the Home golden.
 */
@PreviewTest
@Preview(
    name = "Style personal formal, dark Verdigris",
    showBackground = true,
    widthDp = 393,
    heightDp = 851,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun StylePersonalFormalDarkScreenshotTest() {
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            StyleScreen(
                state = StyleState(
                    selectedContext = StyleContexts.PERSONAL,
                    appliesRes = R.string.pp_style_applies_personal,
                    activeText = "Active for dictation: Personal",
                    profiles = listOf(
                        StyleProfileItem(
                            id = "default",
                            label = "Default",
                            descRes = R.string.pp_style_desc_default,
                            exampleRes = R.string.pp_style_example_default,
                            resolved = false,
                        ),
                        StyleProfileItem(
                            id = "formal",
                            label = "Formal",
                            descRes = R.string.pp_style_desc_formal,
                            exampleRes = R.string.pp_style_example_formal,
                            resolved = true,
                        ),
                        StyleProfileItem(
                            id = "casual",
                            label = "Casual",
                            descRes = R.string.pp_style_desc_casual,
                            exampleRes = R.string.pp_style_example_casual,
                            resolved = false,
                        ),
                        StyleProfileItem(
                            id = "very_casual",
                            label = "Very casual",
                            descRes = R.string.pp_style_desc_very_casual,
                            exampleRes = R.string.pp_style_example_very_casual,
                            resolved = false,
                        ),
                        StyleProfileItem(
                            id = "My style",
                            label = "My style",
                            descRes = R.string.pp_style_desc_custom,
                            exampleRes = R.string.pp_style_example_default,
                            resolved = false,
                            custom = true,
                        ),
                    ),
                ),
                onSelectContext = {},
                onUseClick = {},
                onAutoClick = {},
                onSelectProfile = {},
                onEditProfile = {},
                onNewProfile = {},
            )
        }
    }
}
