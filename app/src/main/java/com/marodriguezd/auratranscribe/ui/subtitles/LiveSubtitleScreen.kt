package com.marodriguezd.auratranscribe.ui.subtitles

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.SubtitleModelGate
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraDestructiveButton
import com.marodriguezd.auratranscribe.ui.components.AuraDialog
import com.marodriguezd.auratranscribe.ui.components.AuraSecondaryButton
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.ErrorTextDark
import com.marodriguezd.auratranscribe.ui.theme.ErrorTextLight
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

/**
 * The subtitle screen's render state: the two language pickers (tags
 * and their display labels, built by the activity exactly as the old
 * spinners built them), whether a finished session's .srt waits to
 * be saved, the model gate's dialog face and the downloaded
 * translation packs' management face. The activity owns the state
 * and every action; [LiveSubtitleScreen] only renders.
 */
data class LiveSubtitleState(
    val sourceTags: List<String> = emptyList(),
    val sourceLabels: List<String> = emptyList(),
    val sourceIndex: Int = 0,
    val targetTags: List<String> = emptyList(),
    val targetLabels: List<String> = emptyList(),
    val targetIndex: Int = 0,
    val srtAvailable: Boolean = false,
    val modelGate: SubtitleGateUi? = null,
    val packs: SubtitlePacksUi? = null,
)

/**
 * The model gate's dialog face (Pieza 5): the evaluated
 * [SubtitleModelGate.State], the Nemotron's display name and its
 * name-and-size label, and the active model's display name (the
 * batch fallback the dialog declares), all resolved by the activity
 * so the screen only renders. [downloading] is the in-flight face:
 * a gate download the flow is waiting on, whose progress and cancel
 * live in the download notification. [SubtitleGateUi.activeModelName]
 * is null when the catalogue has no name for the active file (an
 * imported model): the dialog then speaks its no-name body variant
 * rather than a placeholder (D-3).
 */
data class SubtitleGateUi(
    val gateState: SubtitleModelGate.State,
    val modelName: String,
    val modelLabel: String,
    val activeModelName: String?,
    val downloading: Boolean = false,
)

/**
 * The downloaded translation packs' face (Pieza 6b): the entries
 * the store currently holds, resolved by the activity (the policy
 * filtered the store's raw report; the labels are the pickers'
 * language names). [loading] with no entries is the first read;
 * [failed] with no entries is the store's unreadable state — with
 * entries present, a failed refresh simply keeps the last list.
 * [sessionActive] disables the delete actions and shows the
 * session note: a pack is never deleted from under a live session.
 */
data class SubtitlePacksUi(
    val entries: List<SubtitlePackEntryUi> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val sessionActive: Boolean = false,
)

/** One downloaded pack's row: its language code and display name. */
data class SubtitlePackEntryUi(
    val code: String,
    val label: String,
)

/** Which of the screen's two language pickers is open, if any. */
private enum class SubtitlePicker { SOURCE, TARGET }

// The live-subtitles start screen: the title and description, the
// card with the source-language and translation pickers, the start
// button, the save-last-session button (only while a stored .srt
// exists) and the advanced text button — the old layout's rows in the
// house's Compose language, with the old layout's spacing. The
// pickers follow the Settings screen's shape: a value row that opens
// a radio dialog and applies on tap, the write the spinner's listener
// made the moment a choice landed.
@Composable
fun LiveSubtitleScreen(
    state: LiveSubtitleState,
    advancedCommands: Pair<String, String>?,
    onSourceSelected: (Int) -> Unit,
    onTargetSelected: (Int) -> Unit,
    onStartClick: () -> Unit,
    onSaveSrtClick: () -> Unit,
    onAdvancedClick: () -> Unit,
    onCopyAllowCommand: () -> Unit,
    onAdvancedDismiss: () -> Unit,
    onGateDownloadAndActivate: () -> Unit,
    onGateDownloadOnly: () -> Unit,
    onGateActivate: () -> Unit,
    onGateContinueBatch: () -> Unit,
    onGateDismiss: () -> Unit,
    onDeletePack: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picker by remember { mutableStateOf<SubtitlePicker?>(null) }
    var packPendingDelete by remember { mutableStateOf<SubtitlePackEntryUi?>(null) }
    Scaffold(
        modifier = modifier,
        // Transparent over the shell's canvas (the activity hosts
        // the screen in AuraAuroraShell, like every other shell):
        // the N0 canvas with its zenithal breath shows through —
        // a flat opaque scaffold hid the breath entirely (Neon
        // subtitle audit, D-6). The content colour is named, as
        // on the About screen's scaffold: a transparent container
        // establishes none of its own.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.live_subs_title),
                    style = AuraT3Type.ScreenHeadline,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            item {
                Text(
                    text = stringResource(R.string.live_subs_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }
            item {
                AuraSurface(
                    modifier = Modifier.fillMaxWidth(),
                    tier = AuraSurfaceTier.MonolithFlow,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.setting_subtitle_source_language),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(
                                R.string.setting_subtitle_source_language_desc
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        SelectorRow(
                            label = state.sourceLabels.getOrNull(state.sourceIndex) ?: "",
                            onClick = { picker = SubtitlePicker.SOURCE },
                            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                        )
                        Text(
                            text = stringResource(R.string.setting_subtitle_translation),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.setting_subtitle_translation_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        SelectorRow(
                            label = state.targetLabels.getOrNull(state.targetIndex) ?: "",
                            onClick = { picker = SubtitlePicker.TARGET },
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            val packs = state.packs
            if (packs != null) {
                item {
                    AuraSurface(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        tier = AuraSurfaceTier.MonolithFlow,
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                text = stringResource(R.string.subs_packs_title),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(R.string.subs_packs_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                            )
                            when {
                                packs.entries.isNotEmpty() -> {
                                    for (entry in packs.entries) {
                                        PackRow(
                                            entry = entry,
                                            deleteEnabled = !packs.sessionActive,
                                            onDelete = { packPendingDelete = entry },
                                        )
                                    }
                                    if (packs.sessionActive) {
                                        Text(
                                            text = stringResource(
                                                R.string.subs_packs_session_note
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color =
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 8.dp),
                                        )
                                    }
                                }
                                packs.loading -> Text(
                                    text = stringResource(R.string.subs_packs_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                packs.failed -> Text(
                                    text = stringResource(R.string.subs_packs_error),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                else -> Text(
                                    text = stringResource(R.string.subs_packs_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            item {
                AuraButton(
                    onClick = onStartClick,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                ) {
                    Text(stringResource(R.string.btn_subs_start))
                }
            }
            if (state.srtAvailable) {
                item {
                    AuraSecondaryButton(
                        onClick = onSaveSrtClick,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Text(stringResource(R.string.subs_save_last_session_srt))
                    }
                }
            }
            item {
                AuraTextButton(
                    onClick = onAdvancedClick,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text(stringResource(R.string.btn_subs_advanced))
                }
            }
        }
    }
    when (picker) {
        SubtitlePicker.SOURCE -> PickerDialog(
            titleRes = R.string.setting_subtitle_source_language,
            options = state.sourceLabels,
            selectedIndex = state.sourceIndex,
            onSelect = { index ->
                picker = null
                onSourceSelected(index)
            },
            onDismiss = { picker = null },
        )
        SubtitlePicker.TARGET -> PickerDialog(
            titleRes = R.string.setting_subtitle_translation,
            options = state.targetLabels,
            selectedIndex = state.targetIndex,
            onSelect = { index ->
                picker = null
                onTargetSelected(index)
            },
            onDismiss = { picker = null },
        )
        null -> Unit
    }
    if (advancedCommands != null) {
        AdvancedDialog(
            commands = advancedCommands,
            onCopy = onCopyAllowCommand,
            onDismiss = onAdvancedDismiss,
        )
    }
    val gate = state.modelGate
    if (gate != null) {
        ModelGateDialog(
            gate = gate,
            onDownloadAndActivate = onGateDownloadAndActivate,
            onDownloadOnly = onGateDownloadOnly,
            onActivate = onGateActivate,
            onContinueBatch = onGateContinueBatch,
            onDismiss = onGateDismiss,
        )
    }
    val packPending = packPendingDelete
    if (packPending != null) {
        PackDeleteDialog(
            entry = packPending,
            onConfirm = {
                packPendingDelete = null
                onDeletePack(packPending.code)
            },
            onDismiss = { packPendingDelete = null },
        )
    }
}

/** One downloaded pack's row: its language name and the delete
 *  action on a 48 dp row, in the pickers' register. The action is
 *  disabled while a session is active (the card's note says why). */
@Composable
private fun PackRow(
    entry: SubtitlePackEntryUi,
    deleteEnabled: Boolean,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = entry.label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        AuraTextButton(onClick = onDelete, enabled = deleteEnabled) {
            // The destructive row action speaks the error tone
            // (Neon subtitle audit, D-1) — never the primary it
            // inherited from the text button; disabled (a session
            // is live) it dims to the 38 % the kit's disabled
            // register uses. Running error text takes the theme's
            // errorText step (ErrorTextDark/Light), not the error
            // role itself, which is for fills and glyphs.
            val dark = LocalAuraDarkTheme.current
            val errorText = if (dark) ErrorTextDark else ErrorTextLight
            Text(
                stringResource(R.string.subs_packs_delete),
                color = if (deleteEnabled) {
                    errorText
                } else {
                    errorText.copy(alpha = 0.38f)
                },
            )
        }
    }
}

/** The destructive hairline of LENGUAJE §2.2, in the values the
 *  audit's D-1 correction states: the error tone falling
 *  38 % → 12 % on the dark scheme and 30 % → 12 % on the light,
 *  drawn around the contained destructive button. The kit's
 *  AuraDestructiveButton carries no border of its own, so the
 *  seat draws it on the button's small squircle. */
@Composable
private fun destructiveHairlineBrush(): Brush {
    val dark = LocalAuraDarkTheme.current
    return Brush.verticalGradient(
        if (dark) {
            listOf(Color(0x61F2746B), Color(0x1FF2746B))
        } else {
            listOf(Color(0x4DAF302B), Color(0x1FAF302B))
        }
    )
}

/** The pack deletion's confirmation, in the house dialog's shape
 *  (the dictionary's delete dialog): the pack is named, the
 *  consequence is stated — it leaves the device and downloads
 *  again on the next first use — and nothing happens until the
 *  confirm tap. */
@Composable
private fun PackDeleteDialog(
    entry: SubtitlePackEntryUi,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subs_packs_delete_title)) },
        text = {
            Text(stringResource(R.string.subs_packs_delete_body, entry.label))
        },
        confirmButton = {
            // The destructive confirm (Neon subtitle audit,
            // D-1): the kit's contained destructive button —
            // errorContainer over onErrorContainer — never the
            // green primary it replaced, wearing the norm's
            // destructive hairline on its squircle and the
            // 48 dp touch floor on THIS button (the kit
            // component's own register is untouched; the
            // shared floor is a separate call).
            AuraDestructiveButton(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .border(1.dp, destructiveHairlineBrush(), AuraSquircleSmall),
            ) {
                Text(stringResource(R.string.subs_packs_delete))
            }
        },
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/** The old spinner's face: the selected label and the drop-down arrow
 *  on a 48 dp row; tapping opens the picker dialog. */
@Composable
private fun SelectorRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Filled.ArrowDropDown,
            contentDescription = null,
        )
    }
}

// The picker's dialog, in the Settings screen's shape: the same
// options in the same order the spinner offered, applied on tap. The
// list scrolls — the source list is longer than the Settings pickers'.
// Since wave 7 (§3.9) it is the house dialog, opaque, with the
// Settings pickers' radio tint.
@Composable
private fun PickerDialog(
    @StringRes titleRes: Int,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { index, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(index) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = index == selectedIndex,
                            onClick = { onSelect(index) },
                            colors = RadioButtonDefaults.colors(
                                unselectedColor =
                                    MaterialTheme.colorScheme.outline,
                            ),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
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

// The model gate's dialog (Pieza 5): the house dialog carrying the
// gate state's explanation and exactly the offers the policy lists
// for it — the recommended action as the primary button, the
// alternative stacked under it in the body (the dialog's button row
// holds only the cancel), and every regime declared in the body
// before its tap: activation names its dictation consequence, the
// batch continuation names the model it would run on. While a gate
// download is in flight the dialog shows its progress face: the
// download itself lives in its notification, and Hide only detaches
// this flow from it — the download is never silently cancelled.
@Composable
private fun ModelGateDialog(
    gate: SubtitleGateUi,
    onDownloadAndActivate: () -> Unit,
    onDownloadOnly: () -> Unit,
    onActivate: () -> Unit,
    onContinueBatch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val titleRes = when (gate.gateState) {
        SubtitleModelGate.State.NO_MODEL -> R.string.subs_gate_no_model_title
        SubtitleModelGate.State.NEMOTRON_MISSING -> R.string.subs_gate_missing_title
        SubtitleModelGate.State.NEMOTRON_INACTIVE_WITH_BATCH,
        SubtitleModelGate.State.NEMOTRON_INACTIVE_NO_BATCH ->
            R.string.subs_gate_inactive_title
        SubtitleModelGate.State.READY -> R.string.subs_gate_no_model_title
    }
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column {
                if (gate.downloading) {
                    Text(
                        stringResource(
                            R.string.subs_gate_downloading_body, gate.modelName
                        )
                    )
                } else {
                    Text(
                        when (gate.gateState) {
                            SubtitleModelGate.State.NO_MODEL -> stringResource(
                                R.string.subs_gate_no_model_body, gate.modelLabel
                            )
                            // The gate bodies name the active model
                            // when the catalogue has a name for it;
                            // an imported file has none, and the
                            // no-name variants speak without one —
                            // the old placeholder ("the current
                            // model") read as a tautology (D-3).
                            SubtitleModelGate.State.NEMOTRON_MISSING -> {
                                val activeName = gate.activeModelName
                                if (activeName != null) {
                                    stringResource(
                                        R.string.subs_gate_missing_body,
                                        activeName,
                                        gate.modelLabel,
                                    )
                                } else {
                                    stringResource(
                                        R.string.subs_gate_missing_body_noname,
                                        gate.modelLabel,
                                    )
                                }
                            }
                            SubtitleModelGate.State.NEMOTRON_INACTIVE_WITH_BATCH -> {
                                val activeName = gate.activeModelName
                                if (activeName != null) {
                                    stringResource(
                                        R.string.subs_gate_inactive_body,
                                        gate.modelName,
                                        activeName,
                                    )
                                } else {
                                    stringResource(
                                        R.string.subs_gate_inactive_body_noname,
                                        gate.modelName,
                                    )
                                }
                            }
                            SubtitleModelGate.State.NEMOTRON_INACTIVE_NO_BATCH ->
                                stringResource(
                                    R.string.subs_gate_inactive_no_batch_body,
                                    gate.modelName,
                                )
                            SubtitleModelGate.State.READY -> ""
                        }
                    )
                    Column(
                        modifier = Modifier.padding(top = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (offer in SubtitleModelGate.offers(gate.gateState)) {
                            when (offer) {
                                SubtitleModelGate.Offer.DOWNLOAD_AND_ACTIVATE ->
                                    AuraButton(
                                        onClick = onDownloadAndActivate,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            stringResource(
                                                R.string.subs_gate_download_activate
                                            )
                                        )
                                    }
                                SubtitleModelGate.Offer.ACTIVATE ->
                                    AuraButton(
                                        onClick = onActivate,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(stringResource(R.string.subs_gate_activate))
                                    }
                                SubtitleModelGate.Offer.DOWNLOAD_ONLY ->
                                    AuraSecondaryButton(
                                        onClick = onDownloadOnly,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            stringResource(
                                                R.string.subs_gate_download_only
                                            )
                                        )
                                    }
                                SubtitleModelGate.Offer.CONTINUE_IN_BATCH ->
                                    AuraSecondaryButton(
                                        onClick = onContinueBatch,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            stringResource(
                                                R.string.subs_gate_continue_batch
                                            )
                                        )
                                    }
                                SubtitleModelGate.Offer.START_NOW -> Unit
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(
                    stringResource(
                        if (gate.downloading) {
                            R.string.subs_gate_hide
                        } else {
                            android.R.string.cancel
                        }
                    )
                )
            }
        },
    )
}

/** The PROJECT_MEDIA appops help: the house dialog's title, body
 *  and its two actions — OK closes, Copy puts the allow command on
 *  the clipboard. Since wave 7 (§3.9) the two adb commands rest in
 *  their own surfaceWell blocks in the MonoLicense register; the
 *  body string is split around the commands it interpolates, so
 *  the words are the shipped ones, in the shipped order. */
@Composable
private fun AdvancedDialog(
    commands: Pair<String, String>,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subs_advanced_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AdvancedBody(commands = commands)
            }
        },
        confirmButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            AuraTextButton(onClick = onCopy) {
                Text(stringResource(R.string.subs_advanced_copy))
            }
        },
    )
}

/** The advanced help's body: prose in the dialog's register, the
 *  two commands lifted into well blocks. A command the formatted
 *  body does not contain (it always contains both) leaves the
 *  whole body as one prose block — the fallback changes nothing. */
@Composable
private fun AdvancedBody(commands: Pair<String, String>) {
    val body = stringResource(
        R.string.subs_advanced_body, commands.first, commands.second
    )
    val firstAt = body.indexOf(commands.first)
    val secondAt = if (firstAt >= 0) {
        body.indexOf(commands.second, firstAt + commands.first.length)
    } else {
        -1
    }
    if (firstAt < 0 || secondAt < 0) {
        Text(body)
        return
    }
    val segments = listOf(
        body.substring(0, firstAt).trim(),
        body.substring(firstAt + commands.first.length, secondAt).trim(),
        body.substring(secondAt + commands.second.length).trim(),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (segments[0].isNotEmpty()) Text(segments[0])
        AdvancedCommandBlock(commands.first)
        if (segments[1].isNotEmpty()) Text(segments[1])
        AdvancedCommandBlock(commands.second)
        if (segments[2].isNotEmpty()) Text(segments[2])
    }
}

/** One adb command in its well (§3.9): the acoustic well on dark,
 *  the container step on light, the small squircle, MonoLicense. */
@Composable
private fun AdvancedCommandBlock(command: String) {
    val dark = LocalAuraDarkTheme.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (dark) {
                    AuraDesignTokens.Acoustic.Well
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
                shape = AuraSquircleSmall,
            )
            .padding(12.dp),
    ) {
        Text(
            text = command,
            style = AuraT3Type.MonoLicense,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun LiveSubtitleScreenLightPreview() {
    AuraTheme(darkTheme = false) {
        LiveSubtitleScreenPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun LiveSubtitleScreenDarkPreview() {
    AuraTheme(darkTheme = true) {
        LiveSubtitleScreenPreviewContent()
    }
}

@Composable
private fun LiveSubtitleScreenPreviewContent() {
    val labels = listOf("Automatic", "English (United States)", "Español (España)")
    // The shell wraps the screen as the activity hosts it, so the
    // preview shows the device canvas (D-6).
    AuraAuroraShell {
        LiveSubtitleScreen(
            state = LiveSubtitleState(
                sourceTags = listOf("auto", "en-US", "es-ES"),
                sourceLabels = labels,
                sourceIndex = 0,
                targetTags = listOf("auto", "en-US", "es-ES"),
                targetLabels = labels,
                targetIndex = 1,
                srtAvailable = true,
                packs = SubtitlePacksUi(
                    entries = listOf(
                        SubtitlePackEntryUi("en", "English"),
                        SubtitlePackEntryUi("es", "Español"),
                    ),
                    loading = false,
                ),
            ),
            advancedCommands = null,
            onSourceSelected = {},
            onTargetSelected = {},
            onStartClick = {},
            onSaveSrtClick = {},
            onAdvancedClick = {},
            onCopyAllowCommand = {},
            onAdvancedDismiss = {},
            onGateDownloadAndActivate = {},
            onGateDownloadOnly = {},
            onGateActivate = {},
            onGateContinueBatch = {},
            onGateDismiss = {},
            onDeletePack = {},
        )
    }
}
