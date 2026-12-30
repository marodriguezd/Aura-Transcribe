package com.marodriguezd.auratranscribe.ui.firstrun

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.marodriguezd.auratranscribe.PromptProfiles
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.StyleChips
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.components.AuraChip
import com.marodriguezd.auratranscribe.ui.components.AuraDialog
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraAcousticChamber
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChip
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChipWell
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * The first-run flow's render state (LENGUAJE.md §3.17, Fase B):
 * which of its dialogs is up, carrying exactly the strings the
 * classic dialogs bound — the activity computes every label from
 * the catalogues and the recommendation logic, as it did for the
 * XML views, so the flow can never drift from the verified pins;
 * this file only renders. The two steps keep the shipped shape:
 * the chooser (two speech models, and below the divider the
 * recommended pack), the engine choice the one dual-engine pack
 * asks before the style step, and the style step itself.
 */
sealed interface FirstRunDialog {

    /** One speech-model card of the chooser: its catalogue key
     *  and the three lines the classic card showed (label with
     *  size, badge, and the language-grade line when the model
     *  carries one). */
    data class ModelOption(
        val key: String,
        val label: String,
        val badge: String,
        val gradeLine: String?,
    )

    /** The recommended pack's card: title with total size, the
     *  badge and the description line. */
    data class PackOption(
        val label: String,
        val badge: String,
        val desc: String,
    )

    data class Chooser(
        val body: String,
        val models: List<ModelOption>,
        val pack: PackOption?,
    ) : FirstRunDialog

    /** The engine choice, stacked over the chooser it came from:
     *  cancelling returns to [chooser], as the classic list dialog
     *  closed back onto the chooser popup. */
    data class EngineChoice(
        val labels: List<String>,
        val chooser: Chooser,
    ) : FirstRunDialog

    data object Style : FirstRunDialog
}

/**
 * Renders the first-run dialog [dialog] names, or nothing. The
 * callbacks are the activity's own flow functions — a pick, a
 * cancel, a continue — so every state transition keeps the
 * classic flow's order and side effects.
 */
@Composable
fun FirstRunDialogHost(
    dialog: FirstRunDialog?,
    onModelPicked: (String) -> Unit,
    onPackPicked: () -> Unit,
    onChooserCancelled: () -> Unit,
    onEnginePicked: (Int) -> Unit,
    onEngineDismissed: () -> Unit,
    onStyleContinue: (String?) -> Unit,
    onStyleSkip: () -> Unit,
) {
    when (dialog) {
        is FirstRunDialog.Chooser -> FirstRunChooserDialog(
            chooser = dialog,
            onModelPicked = onModelPicked,
            onPackPicked = onPackPicked,
            onCancelled = onChooserCancelled,
        )
        is FirstRunDialog.EngineChoice -> FirstRunEngineChoiceDialog(
            labels = dialog.labels,
            onPicked = onEnginePicked,
            onDismiss = onEngineDismissed,
        )
        FirstRunDialog.Style -> FirstRunStyleDialog(
            onContinue = onStyleContinue,
            onSkip = onStyleSkip,
        )
        null -> Unit
    }
}

/** §3.17's mini brand header: the Aura mark in its acoustic
 *  well at 40×40 dp — the mini-bubble build of the Home hero
 *  (§2.3's chip row: inset 3.5 dp, the mark at 18 dp). */
@Composable
private fun FirstRunBrandMark() {
    AuraAcousticChamber(
        modifier = Modifier.size(40.dp),
        wellInset = 3.5.dp,
        outerShape = AuraSquircleChip,
        wellShape = AuraSquircleChipWell,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_aura_mark),
            contentDescription = null,
            tint = AuraDesignTokens.Acoustic.MarkAndWave,
            modifier = Modifier
                .size(18.dp)
                .align(Alignment.Center),
        )
    }
}

@Composable
private fun FirstRunChooserDialog(
    chooser: FirstRunDialog.Chooser,
    onModelPicked: (String) -> Unit,
    onPackPicked: () -> Unit,
    onCancelled: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onCancelled,
        // The classic popup was not cancelable: the choice (or its
        // Cancel button) is the only way out.
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        icon = { FirstRunBrandMark() },
        title = { Text(stringResource(R.string.model_choice_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(chooser.body)
                Column(
                    modifier = Modifier.padding(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (option in chooser.models) {
                        FirstRunOptionCard(
                            label = option.label,
                            badge = option.badge,
                            detail = option.gradeLine,
                            onClick = { onModelPicked(option.key) },
                        )
                    }
                }
                if (chooser.pack != null) {
                    AuraBlockDivider(
                        modifier = Modifier.padding(top = 16.dp, bottom = 12.dp),
                    )
                    Text(
                        text = stringResource(R.string.model_choice_pack_header),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    FirstRunOptionCard(
                        label = chooser.pack.label,
                        badge = chooser.pack.badge,
                        detail = chooser.pack.desc,
                        onClick = onPackPicked,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            AuraTextButton(onClick = onCancelled) {
                Text(stringResource(R.string.debug_model_cancel))
            }
        },
    )
}

/** One chooser card (§3.17 Fase B): the elevated monolith with
 *  the option's label on its 48 dp line, the badge carried by a
 *  static [AuraChip] and the quiet detail line under it — the
 *  three lines of the classic `AuraCard.Pack`, re-seated. */
@Composable
private fun FirstRunOptionCard(
    label: String,
    badge: String,
    detail: String?,
    onClick: () -> Unit,
) {
    AuraSurface(
        modifier = Modifier.fillMaxWidth(),
        tier = AuraSurfaceTier.MonolithElevated,
    ) {
        Column(
            Modifier
                .clickable(onClick = onClick)
                .padding(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            AuraChip(
                label = badge,
                selected = false,
                onClick = null,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun FirstRunEngineChoiceDialog(
    labels: List<String>,
    onPicked: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.modelpack_choose_engine_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                labels.forEachIndexed { index, label ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onPicked(index) },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/** One style chip of the first-run step: its label resource and
 *  the tag the classic chip row's id map produced for it. */
private data class FirstRunStyleOption(val labelRes: Int, val tag: String?)

private val FIRST_RUN_STYLE_OPTIONS = listOf(
    FirstRunStyleOption(R.string.pp_prompt_formal_name, PromptProfiles.FORMAL_ID),
    FirstRunStyleOption(R.string.pp_prompt_casual_name, PromptProfiles.CASUAL_ID),
    FirstRunStyleOption(
        R.string.pp_prompt_very_casual_name, PromptProfiles.VERY_CASUAL_ID
    ),
    FirstRunStyleOption(R.string.pp_prompt_excited_name, PromptProfiles.EXCITED_ID),
    FirstRunStyleOption(R.string.pp_style_chip_custom, StyleChips.CUSTOM_TAG),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FirstRunStyleDialog(
    onContinue: (String?) -> Unit,
    onSkip: () -> Unit,
) {
    // Casual preselected, as the classic chip group checked it.
    var selectedTag by remember {
        mutableStateOf<String?>(PromptProfiles.CASUAL_ID)
    }
    AuraDialog(
        onDismissRequest = onSkip,
        // The classic step was not cancelable either: Continue or
        // Skip, never a dismissal into nothing.
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        icon = { FirstRunBrandMark() },
        title = { Text(stringResource(R.string.pp_style_chips_label)) },
        text = {
            Column {
                Text(stringResource(R.string.first_run_style_body))
                FlowRow(
                    modifier = Modifier.padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (option in FIRST_RUN_STYLE_OPTIONS) {
                        AuraChip(
                            label = stringResource(option.labelRes),
                            selected = selectedTag == option.tag,
                            onClick = { selectedTag = option.tag },
                        )
                    }
                }
            }
        },
        confirmButton = {
            AuraTextButton(onClick = { onContinue(selectedTag) }) {
                Text(stringResource(R.string.first_run_style_continue))
            }
        },
        dismissButton = {
            AuraTextButton(onClick = onSkip) {
                Text(stringResource(R.string.first_run_style_skip))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun FirstRunChooserLightPreview() {
    AuraTheme(darkTheme = false) {
        FirstRunChooserPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FirstRunChooserDarkPreview() {
    AuraTheme(darkTheme = true) {
        FirstRunChooserPreviewContent()
    }
}

@Composable
private fun FirstRunChooserPreviewContent() {
    FirstRunChooserDialog(
        chooser = FirstRunDialog.Chooser(
            body = "No model is included. Pick a speech model for " +
                "how you dictate, or the recommended pack to get " +
                "speech and AI cleanup together.",
            models = listOf(
                FirstRunDialog.ModelOption(
                    key = "canary",
                    label = "Canary 180M Flash · 139 MB",
                    badge = "Lite — the lightest download",
                    gradeLine = "Spanish A · English A · German B",
                ),
                FirstRunDialog.ModelOption(
                    key = "cohere",
                    label = "Cohere Transcribe · 504 MB",
                    badge = "For the bubble · Recommended",
                    gradeLine = "Spanish A · English A · French A",
                ),
            ),
            pack = FirstRunDialog.PackOption(
                label = "Standard pack · 990 MB",
                badge = "Recommended for your phone",
                desc = "Speech model plus the on-device cleanup " +
                    "companion, activated together.",
            ),
        ),
        onModelPicked = {},
        onPackPicked = {},
        onCancelled = {},
    )
}

@Preview(showBackground = true)
@Composable
private fun FirstRunStyleLightPreview() {
    AuraTheme(darkTheme = false) {
        FirstRunStyleDialog(onContinue = {}, onSkip = {})
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FirstRunStyleDarkPreview() {
    AuraTheme(darkTheme = true) {
        FirstRunStyleDialog(onContinue = {}, onSkip = {})
    }
}
