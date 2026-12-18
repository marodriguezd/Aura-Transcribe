package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type

/**
 * The working-state panel of the visual phase: the layout that
 * paints [AuraStateGrammar] on the bubble's card and the IME's
 * dictation panel (their V5/V6 passes adopt it; V0 ships the
 * contract). One row, three regions:
 *
 * ```
 * [ cancel slot 48dp ] [ state word / signal ] [ confirm slot 48dp ]
 * ```
 *
 * Both slots are composed in every state — filled per
 * [AuraStatePresentation] or left as empty space of the same
 * size — so the X and the check never move when a discrete state
 * (REFINING above all) enters or leaves. The word swaps in place
 * at its register; the signal composable underneath it is the
 * caller's and is the only element on the surface that animates
 * (DV-4: the signal is data; the chrome is still).
 *
 * The word arrives already localised by the caller, exactly as
 * the surfaces resolve their strings today (§11.5): the panel
 * owns presentation, never resources. The surface behind the
 * panel is the caller's — on glass surfaces it is an
 * [AuraGlassSurface] the panel is placed inside.
 */
@Composable
fun AuraStatePanel(
    state: AuraWorkState,
    word: String,
    modifier: Modifier = Modifier,
    signal: @Composable () -> Unit,
    cancelAction: @Composable () -> Unit,
    confirmAction: @Composable () -> Unit,
) {
    val presentation = AuraStateGrammar.presentation(state)
    val accent = accentColor(presentation.accent)
    val wordStyle = when (presentation.wordRegister) {
        AuraStateWordRegister.QUIET -> MaterialTheme.typography.titleMedium
        AuraStateWordRegister.PROTAGONIST -> AuraT3Type.StateWord
    }
    Row(
        modifier = modifier.heightIn(min = AuraStateGeometry.PanelMinHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Slot(filled = presentation.showsCancel) { cancelAction() }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = word, style = wordStyle, color = accent)
            Spacer(Modifier.height(AuraStateGeometry.WordSignalSpacing))
            signal()
        }
        Slot(filled = presentation.showsConfirm) { confirmAction() }
    }
}

/** One fixed action slot: always [AuraStateGeometry.ActionSlot]
 * square; its content is composed only when the state fills it. */
@Composable
private fun Slot(filled: Boolean, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.size(AuraStateGeometry.ActionSlot),
        contentAlignment = Alignment.Center,
    ) {
        if (filled) content()
    }
}

/** The accent role of the grammar, resolved against the scheme. */
@Composable
private fun accentColor(accent: AuraStateAccent): Color = when (accent) {
    AuraStateAccent.QUIET -> MaterialTheme.colorScheme.onSurfaceVariant
    AuraStateAccent.PRIMARY -> MaterialTheme.colorScheme.primary
    AuraStateAccent.SECONDARY -> MaterialTheme.colorScheme.secondary
    AuraStateAccent.TERTIARY -> MaterialTheme.colorScheme.tertiary
}
