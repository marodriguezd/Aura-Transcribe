package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

// The four top-level destinations, mirroring MainDestinations and
// @menu/nav_main. Labels reuse the existing nav_* string keys; the
// icons are the frames' set (the Dictionary glyph is the bookmark of
// the Figma frames, not the book of the old XML drawable).
enum class AuraDestination(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    HOME(R.string.nav_home, Icons.Filled.Home),
    DICTIONARY(R.string.nav_dictionary, Icons.Filled.Bookmark),
    STYLE(R.string.nav_style, Icons.Filled.Title),
    SETTINGS(R.string.nav_settings, Icons.Filled.Settings),
}

// The bottom bar of the frames: a surfaceContainerHigh bar (#222528 in
// the dark scheme) whose selected destination carries the Verdigris
// pill indicator (the default NavigationBarItem colours resolve it to
// secondaryContainer/onSecondaryContainer).
@Composable
fun AuraBottomBar(
    selected: AuraDestination,
    onSelect: (AuraDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBar(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        AuraDestination.entries.forEach { destination ->
            NavigationBarItem(
                selected = destination == selected,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = stringResource(destination.labelRes),
                    )
                },
                label = { Text(stringResource(destination.labelRes)) },
            )
        }
    }
}

@Preview
@Composable
private fun AuraBottomBarLightPreview() {
    AuraTheme(darkTheme = false) {
        AuraBottomBar(selected = AuraDestination.HOME, onSelect = {})
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuraBottomBarDarkPreview() {
    AuraTheme(darkTheme = true) {
        AuraBottomBar(selected = AuraDestination.HOME, onSelect = {})
    }
}
