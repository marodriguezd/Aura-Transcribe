package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleLarge
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

// The design's card: a flat surfaceContainerLow panel with the
// house's large squircle corner (the finesse pass, 2026-12-23,
// aligned it from the circular 24 dp radius of the early Figma
// frames to the furniture's squircle family). A non-null onClick
// makes the whole card the tap target.
@Composable
fun AuraCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )
    val elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier,
            shape = AuraSquircleLarge,
            colors = colors,
            elevation = elevation,
            content = content,
        )
    } else {
        Card(
            modifier = modifier,
            shape = AuraSquircleLarge,
            colors = colors,
            elevation = elevation,
            content = content,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun AuraCardLightPreview() {
    AuraTheme(darkTheme = false) {
        AuraCard(Modifier.padding(16.dp)) {
            Text(
                text = "Limpieza con IA",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuraCardDarkPreview() {
    AuraTheme(darkTheme = true) {
        AuraCard(Modifier.padding(16.dp)) {
            Text(
                text = "Limpieza con IA",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
