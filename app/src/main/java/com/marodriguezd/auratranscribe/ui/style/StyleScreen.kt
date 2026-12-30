package com.marodriguezd.auratranscribe.ui.style

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.StyleContexts
import com.marodriguezd.auratranscribe.ui.components.AuraBarClearance
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleMedium
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

/** One profile card as MainActivity renders it: a prompt profile
 *  with its label and the two pinned texts (the short description
 *  and the example sentence in that style). [resolved] marks the
 *  profile the viewed context resolves to — its own rule, else the
 *  global one. [custom] marks the user's own profiles, the ones
 *  whose card carries the Edit action into the prompt editor. */
data class StyleProfileItem(
    val id: String,
    val label: String,
    @StringRes val descRes: Int,
    @StringRes val exampleRes: Int,
    val resolved: Boolean,
    val custom: Boolean = false,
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

// The Style destination in the Wispr schema, re-skinned by the
// visual phase (DV-6.3 · E1 «Perfiles como tarjetas»): the title in
// the T3 rest register, the context tabs as one segmented pill bar,
// the viewed context's applies line, the context card in the kit's
// tinted glass (its inventory and behaviour untouched), and one
// glass card per profile — name in large type, the one-line
// description, and the fixed before → after example strip at the
// foot. The resolved profile's card is the protagonist: since
// wave 6 (§3.4) its selection reads three ways — the house
// selection register, the primaryContainer fill the bottom
// bar's selected block wears, the affirmative hairline at
// 1 dp, and the small check beside the name — where redesign A
// let the fill speak alone. A custom
// profile's card carries its Edit action, and the new-profile entry
// sits quietly below the stack. The state and every action stay in
// MainActivity; this is rendering only, and the lambdas run the old
// binds' exact writes.
@Composable
fun StyleScreen(
    state: StyleState,
    onSelectContext: (String) -> Unit,
    onUseClick: () -> Unit,
    onAutoClick: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onEditProfile: (String) -> Unit,
    onNewProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalAuraDarkTheme.current
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = AuraBarClearance),
    ) {
        item {
            Text(
                text = stringResource(R.string.nav_style),
                style = AuraT3Type.ScreenHeadline,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
        }
        item { ContextTabs(state.selectedContext, onSelectContext) }
        item {
            val resolvedProfile = state.profiles.firstOrNull { it.resolved }
            val contextLabel = CONTEXT_LABELS
                .firstOrNull { it.first == state.selectedContext }
                ?.second?.let { stringResource(it) }
            // The active band (§3.4, wave 6): the selection
            // fill with the affirmative hairline at 1 dp and
            // the centred check — the state reads by frame as
            // well as by fill.
            AuraSurface(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                tier = AuraSurfaceTier.MonolithFlow,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                borderBrush = Brush.verticalGradient(
                    if (dark) {
                        AuraDesignTokens.Affirmative.Border
                    } else {
                        AuraDesignTokens.Affirmative.BorderLight
                    }
                ),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (resolvedProfile != null && contextLabel != null) {
                                "$contextLabel \u2192 ${resolvedProfile.label}"
                            } else {
                                state.activeText
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        val subtitle = state.appliesRes?.let { stringResource(it) }
                            ?: state.activeText.takeIf {
                                resolvedProfile != null && contextLabel != null
                            }
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                AuraTextButton(
                    onClick = onUseClick,
                    enabled = state.useEnabled,
                ) {
                    Text(stringResource(state.useLabelRes))
                }
                AuraTextButton(
                    onClick = onAutoClick,
                    enabled = state.autoEnabled,
                ) {
                    Text(stringResource(state.autoLabelRes))
                }
            }
        }
        items(state.profiles, key = { it.id }) { profile ->
            StylePresetCard(
                profile = profile,
                onClick = { onSelectProfile(profile.id) },
                onEditClick = { onEditProfile(profile.id) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onNewProfile)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.pp_style_new_profile),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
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
    // The native segmented control (finesse pass, 2026-12-23,
    // D2): SingleChoiceSegmentedButtonRow replaces the hand-built
    // slab of Surfaces. The connected native grammar — one outline,
    // divided segments — takes over the look; the house keeps its
    // selection register (the active segment fills primaryContainer
    // with onPrimaryContainer, the bottom bar's block colours; the
    // inactive step is surfaceContainerLow, §3.4) and
    // its curve family (the row's outer shape is the medium
    // squircle, its inner corners squared by itemShape).
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        CONTEXT_LABELS.forEachIndexed { index, (context, labelRes) ->
            val selected = context == selectedContext
            SegmentedButton(
                selected = selected,
                onClick = { onSelectContext(context) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = CONTEXT_LABELS.size,
                    baseShape = AuraSquircleMedium,
                ),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    activeBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                label = {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelLarge,
                    )
                },
            )
        }
    }
}

// One profile as an E1 card in the kit's tinted glass: the name in
// large type, the one-line description under it, the Edit action
// on a custom profile's card, and at the foot
// the example strip — the one raw dictation line and what this
// profile makes of it. The strip is a fixed factory example (the
// same sentence every card shares, rendered in the profile's own
// tone), never a live run of the user's dictation. The whole card
// keeps the old tap: it writes the profile as the viewed context's
// rule. The glass paints no pointer node of its own (the kit's
// contract), so the clickable lives on the content, the caller's
// deliberate choice as in Inicio's history cards.
//
// The card the viewed context resolves to is the stack's
// protagonist. Redesign A (2026-12-21) seated it by fill alone
// — the scheme's primaryContainer, the house selection
// register, the fill the bottom bar's selected block wears
// (#295017 on the dark scheme) — with no ring around the card
// and no badge on top of the fill, in Mountain's measured
// language that selection is a container fill. The closed
// design (§3.4) supersedes that reading in wave 6: the card is
// the elevated monolith — the unresolved cards ride the tier's
// own fill, no role override — and the resolved one keeps the
// primaryContainer fill and adds the affirmative hairline at
// 1 dp and a small 18 dp check beside its name, so the state
// never depends on colour alone (§2.6). Its content colour
// resolves to onPrimaryContainer through the fill. The
// example strip sinks into the well (§3.4: the acoustic well
// on dark, the container step #EBF1EC on light) with its arrow
// in primary, as before.
@Composable
private fun StylePresetCard(
    profile: StyleProfileItem,
    onClick: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalAuraDarkTheme.current
    AuraSurface(
        modifier = modifier,
        containerColor = if (profile.resolved) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Unspecified
        },
        borderBrush = if (profile.resolved) {
            Brush.verticalGradient(
                if (dark) {
                    AuraDesignTokens.Affirmative.Border
                } else {
                    AuraDesignTokens.Affirmative.BorderLight
                }
            )
        } else {
            null
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // A card title takes title-medium, Mountain's
                    // card register — never the display face
                    // (VC-3, 2026-12-19).
                    text = profile.label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (profile.resolved) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (profile.custom) {
                    AuraTextButton(
                        onClick = onEditClick,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(stringResource(R.string.pp_style_edit))
                    }
                }
            }
            Text(
                text = stringResource(profile.descRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .background(
                        color = if (dark) {
                            AuraDesignTokens.Acoustic.Well
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        shape = AuraSquircleSmall,
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.pp_style_example_raw),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .size(16.dp),
                )
                Text(
                    text = stringResource(profile.exampleRes),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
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
