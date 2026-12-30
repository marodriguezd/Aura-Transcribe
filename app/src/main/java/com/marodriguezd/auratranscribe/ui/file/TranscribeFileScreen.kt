package com.marodriguezd.auratranscribe.ui.file

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraSecondaryButton
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleCardExp
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier

/**
 * The file-transcription screen's render state (§3.12): the
 * writes the classic views took — the status line, the progress
 * area with its spinner and cancel action, the engine note with
 * its settings link, the result card and its stacked actions —
 * as one snapshot. The activity owns the state and every action;
 * [TranscribeFileScreen] only renders.
 */
data class TranscribeFileUiState(
    val statusText: String = "",
    val progressAreaVisible: Boolean = true,
    val progressVisible: Boolean = true,
    val cancelVisible: Boolean = true,
    val resultVisible: Boolean = false,
    val resultText: String = "",
    val srtActionsVisible: Boolean = false,
    val engineNoteVisible: Boolean = false,
    val engineNoteText: String = "",
)

/**
 * The file-transcription screen (§3.12, Fase B): the classic
 * layout's structure on the kit — the close tile at the top end,
 * the centred progress column (spinner in `primary`, the status
 * line under it, Cancel as the secondary action), the engine note
 * with its text-button link, the result in the MonolithElevated
 * card at the CardExp span with the outlineVariant hairline (the
 * seat the classic card's Lamé drawable painted), and the result
 * actions stacked vertically at full width (§2.5's action-block
 * rhythm) — Copy the affirmative action, Save SRT and Share SRT
 * the secondary ones (the D-27 stack: the three labels never fit
 * a horizontal row in any shipped locale).
 *
 * The flow carries no percentage figure to render — progress is
 * the phase the status line names, as the classic indeterminate
 * bar showed it; §3.12's tabular percentage belongs to a
 * determinate seat this surface does not have.
 */
@Composable
fun TranscribeFileScreen(
    state: TranscribeFileUiState,
    onClose: () -> Unit,
    onCancel: () -> Unit,
    onCopy: () -> Unit,
    onSaveSrt: () -> Unit,
    onShareSrt: () -> Unit,
    onEngineSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(24.dp),
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.action_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 48.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.progressAreaVisible) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(bottom = 16.dp),
                ) {
                    if (state.progressVisible) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(48.dp)
                                .padding(bottom = 12.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (state.cancelVisible) {
                        AuraSecondaryButton(
                            onClick = onCancel,
                            modifier = Modifier.padding(top = 12.dp),
                        ) {
                            Text(text = stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
            if (state.engineNoteVisible) {
                Text(
                    text = state.engineNoteText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                AuraTextButton(
                    onClick = onEngineSettings,
                    modifier = Modifier
                        .padding(bottom = 16.dp)
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.file_engine_change))
                }
            }
            if (state.resultVisible) {
                AuraSurface(
                    shape = AuraSquircleCardExp,
                    tier = AuraSurfaceTier.MonolithElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = 16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = state.resultText,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    lineHeight =
                                        MaterialTheme.typography.bodyLarge.lineHeight * 1.3f,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AuraButton(
                        onClick = onCopy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.file_copy_to_clipboard))
                    }
                    if (state.srtActionsVisible) {
                        AuraSecondaryButton(
                            onClick = onSaveSrt,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.file_save_srt))
                        }
                        AuraSecondaryButton(
                            onClick = onShareSrt,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.file_share_srt))
                        }
                    }
                }
            }
        }
    }
}
