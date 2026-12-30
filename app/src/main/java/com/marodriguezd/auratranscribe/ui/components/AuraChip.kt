package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChip
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

// The design's chip, in the chips' own squircle (the visual
// correction pass, 2026-12-19: clickables are squircles, not
// capsules; the finesse pass, 2026-12-23, D5: at 12 dp, clear
// of the capsule boundary the 16 dp radius touched at 32 dp).
// Selected it is the Verdigris selection register — the
// primaryContainer surface with its onPrimaryContainer label —
// ringed by the affirmative hairline of §2.2 (the gradient's
// head stop read solid, the classic bridge's own reading of the
// same hairline: #A5D48B at 36 % on dark; on light, the primary
// ink at 28 %), so a selection never reads by colour alone
// (§2.6); unselected it rests on surfaceContainer, the step
// §2.1 assigns the inactive chips, with the outlineVariant
// hairline. With an onClick it is a selectable FilterChip; with
// a null onClick it is the static status chip of the frames
// (e.g. "Activada"), wearing the same fills and rings. A static
// caller whose seat enumerates its own fills — the Models state
// pills of §3.6 (installed / partial / available), which the
// binary pair cannot express — may hand its pair in through
// [containerColor] and [contentColor]; the defaults keep the
// selected/unselected pair above, and the interactive
// FilterChip route ignores both.
@Composable
fun AuraChip(
    label: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
) {
    val dark = LocalAuraDarkTheme.current
    val selectedBorderColor = if (dark) {
        AuraDesignTokens.Affirmative.Border[0]
    } else {
        AuraDesignTokens.Affirmative.BorderLight[0]
    }
    if (onClick != null) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = { Text(label) },
            modifier = modifier,
            shape = AuraSquircleChip,
            colors = FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = MaterialTheme.colorScheme.outlineVariant,
                selectedBorderColor = selectedBorderColor,
            ),
        )
    } else {
        Surface(
            modifier = modifier,
            shape = AuraSquircleChip,
            color = if (containerColor != Color.Unspecified) {
                containerColor
            } else if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            contentColor = if (contentColor != Color.Unspecified) {
                contentColor
            } else if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            border = BorderStroke(
                1.dp,
                if (selected) {
                    selectedBorderColor
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
            ),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AuraChipLightPreview() {
    AuraTheme(darkTheme = false) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AuraChip(label = "Activada", selected = true, onClick = null)
            AuraChip(label = "Estándar", selected = false, onClick = {})
            AuraChip(label = "Calidad", selected = true, onClick = {})
        }
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuraChipDarkPreview() {
    AuraTheme(darkTheme = true) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AuraChip(label = "Activada", selected = true, onClick = null)
            AuraChip(label = "Estándar", selected = false, onClick = {})
            AuraChip(label = "Calidad", selected = true, onClick = {})
        }
    }
}
