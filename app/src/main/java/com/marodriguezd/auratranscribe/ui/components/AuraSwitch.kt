package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleBadge
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChip
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

// The language's switch (LENGUAJE.md §2.8, kit item 6): a
// squircle track of 52×30 dp (AuraSquircleChip — its 18 dp span
// capped at half the height, a true squircle at its limit)
// carrying a squircle thumb of 22×22 dp (AuraSquircleBadge).
// ON is the deep affirmative register, common to both schemes:
// the track paints Affirmative.Container (#224434) and the thumb
// the affirmative content of the scheme (#C4EEB2 dark / #E6F8DE
// light — 8.34:1 / 9.69:1 AAA, §2.7). OFF rests on the quiet
// steps: the acoustic well (#13191D) on the dark scheme, the
// highest container (#E2EAE4) on the light, ringed by the
// outline hairline at 1.5 dp the design fixes for the off state,
// with the thumb in onSurfaceVariant — §2.1 names no off-thumb
// role, so the thumb takes the scheme's quiet content step.
// Disabled, the track falls to surfaceContainerHighest and the
// thumb keeps the quiet step, inert. The hit area is the house
// minimum: the component stands 48 dp tall with the track
// centred in it (§2.5), and the switch role rides the toggleable
// semantics, so TalkBack speaks it as every switch before it.
@Composable
fun AuraSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val dark = LocalAuraDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val trackColor = when {
        !enabled -> scheme.surfaceContainerHighest
        checked -> AuraDesignTokens.Affirmative.Container
        dark -> AuraDesignTokens.Acoustic.Well
        else -> scheme.surfaceContainerHigh
    }
    val thumbColor = when {
        !enabled -> scheme.onSurfaceVariant
        checked -> if (dark) {
            AuraDesignTokens.Affirmative.ContentDark
        } else {
            AuraDesignTokens.Affirmative.ContentLight
        }
        else -> scheme.onSurfaceVariant
    }
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 26.dp else 4.dp,
        animationSpec = tween(durationMillis = 180),
        label = "auraSwitchThumb",
    )
    Box(
        modifier = modifier
            .size(width = 52.dp, height = 48.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 52.dp, height = 30.dp)
                .background(color = trackColor, shape = AuraSquircleChip)
                .then(
                    if (!checked && enabled) {
                        Modifier.border(
                            BorderStroke(1.5.dp, scheme.outline),
                            AuraSquircleChip,
                        )
                    } else {
                        Modifier
                    }
                ),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = thumbOffset)
                    .size(22.dp)
                    .background(color = thumbColor, shape = AuraSquircleBadge),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AuraSwitchLightPreview() {
    AuraTheme(darkTheme = false) {
        Column(Modifier.padding(16.dp)) {
            AuraSwitch(checked = true, onCheckedChange = {})
            AuraSwitch(checked = false, onCheckedChange = {})
            AuraSwitch(checked = true, onCheckedChange = {}, enabled = false)
        }
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuraSwitchDarkPreview() {
    AuraTheme(darkTheme = true) {
        Column(Modifier.padding(16.dp)) {
            AuraSwitch(checked = true, onCheckedChange = {})
            AuraSwitch(checked = false, onCheckedChange = {})
            AuraSwitch(checked = false, onCheckedChange = {}, enabled = false)
        }
    }
}
