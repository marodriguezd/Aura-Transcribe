package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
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
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChip
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

// The design's chip, in the chips' own squircle (the visual
// correction pass, 2026-12-19: clickables are squircles, not
// capsules; the finesse pass, 2026-12-23, D5: at 12 dp, clear
// of the capsule boundary the 16 dp radius touched at 32 dp).
// Selected it is the sampled Verdigris register — the
// primaryContainer surface (#3B6328 in the dark scheme) with its mint
// onPrimaryContainer label; unselected it rests on surfaceContainerHigh.
// With an onClick it is a selectable FilterChip; with a null onClick it
// is the static status chip of the frames (e.g. "Activada").
@Composable
fun AuraChip(
    label: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (onClick != null) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = { Text(label) },
            modifier = modifier,
            shape = AuraSquircleChip,
            colors = FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                selectedBorderColor = Color.Transparent,
            ),
        )
    } else {
        Surface(
            modifier = modifier,
            shape = AuraSquircleChip,
            color = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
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
