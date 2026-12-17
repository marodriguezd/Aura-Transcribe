package com.marodriguezd.auratranscribe.ui.style

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.StyleContexts
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraCard
import com.marodriguezd.auratranscribe.ui.components.AuraChip
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/** One preset card as MainActivity renders it: a prompt profile with
 *  its label and the two pinned texts (the short description and the
 *  example sentence in that style). [resolved] marks the profile the
 *  viewed context resolves to — its own rule, else the global one. */
data class StyleProfileItem(
    val id: String,
    val label: String,
    @StringRes val descRes: Int,
    @StringRes val exampleRes: Int,
    val resolved: Boolean,
)

/** The Style destination as MainActivity renders it: the viewed
 *  context, its applies line, which context (if any) is active for
 *  dictation, the Use/Automatic button labels and enabled states (a
 *  button rests while its own write is in flight, as the view binds
 *  did), and the preset cards. Before the first load lands, the
 *  applies line and the active line are empty and the buttons carry
 *  their default labels, exactly as the old layout started out. */
data class StyleState(
    val selectedContext: String = StyleContexts.PERSONAL,
    @StringRes val appliesRes: Int? = null,
    val activeText: String = "",
    @StringRes val useLabelRes: Int = R.string.pp_style_use_context,
    @StringRes val autoLabelRes: Int = R.string.pp_style_use_auto,
    val useEnabled: Boolean = true,
    val autoEnabled: Boolean = true,
    val profiles: List<StyleProfileItem> = emptyList(),
)

private val CONTEXT_LABELS: List<Pair<String, Int>> = listOf(
    StyleContexts.PERSONAL to R.string.pp_style_context_personal,
    StyleContexts.WORK to R.string.pp_style_context_work,
    StyleContexts.EMAIL to R.string.pp_style_context_email,
    StyleContexts.OTHER to R.string.pp_style_context_other,
)

// The Style destination in the Wispr schema of the Figma frame: the
// title, the context tabs as one segmented pill bar, the viewed
// context's applies line and the preset cards — the resolved one
// expanded with its description as the Verdigris chip and its example
// sentence, the rest folded to title, description and a chevron. The
// context card the frame does not draw (which context is active, the
// Use and Automatic actions, the Automatic explanation) keeps its old
// order and behaviour between the applies line and the cards, and the
// frame's closing note ends the screen. The state and every action
// stay in MainActivity; this is rendering only, and the lambdas run
// the old binds' exact writes.
@Composable
fun StyleScreen(
    state: StyleState,
    onSelectContext: (String) -> Unit,
    onUseClick: () -> Unit,
    onAutoClick: () -> Unit,
    onSelectProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.nav_style),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
        }
        item { ContextTabs(state.selectedContext, onSelectContext) }
        if (state.appliesRes != null) {
            item {
                Text(
                    text = stringResource(state.appliesRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        item {
            AuraCard(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = state.activeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AuraButton(
                        onClick = onUseClick,
                        enabled = state.useEnabled,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    ) {
                        Text(stringResource(state.useLabelRes))
                    }
                    AuraTextButton(
                        onClick = onAutoClick,
                        enabled = state.autoEnabled,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Text(stringResource(state.autoLabelRes))
                    }
                    Text(
                        text = stringResource(R.string.pp_style_auto_explains),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        items(state.profiles, key = { it.id }) { profile ->
            StylePresetCard(
                profile = profile,
                onClick = { onSelectProfile(profile.id) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        item {
            Text(
                text = stringResource(R.string.pp_style_footer_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun ContextTabs(
    selectedContext: String,
    onSelectContext: (String) -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(4.dp)) {
            for ((context, labelRes) in CONTEXT_LABELS) {
                val selected = context == selectedContext
                Surface(
                    onClick = { onSelectContext(context) },
                    shape = CircleShape,
                    color = if (selected) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        Color.Transparent
                    },
                    contentColor = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StylePresetCard(
    profile: StyleProfileItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AuraCard(onClick = onClick, modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = profile.label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (profile.resolved) {
                    AuraChip(
                        label = stringResource(profile.descRes),
                        selected = true,
                        onClick = null,
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (profile.resolved) {
                Text(
                    text = stringResource(profile.exampleRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else {
                Text(
                    text = stringResource(profile.descRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun StyleScreenLightPreview() {
    AuraTheme(darkTheme = false) {
        StyleScreenPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StyleScreenDarkPreview() {
    AuraTheme(darkTheme = true) {
        StyleScreenPreviewContent()
    }
}

@Composable
private fun StyleScreenPreviewContent() {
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
            ),
        ),
        onSelectContext = {},
        onUseClick = {},
        onAutoClick = {},
        onSelectProfile = {},
    )
}
