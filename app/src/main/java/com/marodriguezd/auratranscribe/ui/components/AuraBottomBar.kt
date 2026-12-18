package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleLarge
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

// The floating glass bottom bar of the visual phase (DV-1/DV-2):
// the kit's tinted glass on the large squircle, lifted off the
// screen edges and the navigation-bar inset, with the selected
// destination carried by the kit's squircle indicator
// (AuraSelectedIndicator) and its label in the primary voice. The
// stock NavigationBar is gone; each destination is a tab-semantics
// column whose merged node speaks its label and selected state.
@Composable
fun AuraBottomBar(
    selected: AuraDestination,
    onSelect: (AuraDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 12.dp)
    ) {
        AuraGlassSurface(
            shape = AuraSquircleLarge,
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                AuraDestination.entries.forEach { destination ->
                    val isSelected = destination == selected
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .semantics(mergeDescendants = true) {
                                role = Role.Tab
                                this.selected = isSelected
                            }
                            .clickable { onSelect(destination) }
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AuraSelectedIndicator(selected = isSelected) {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = null,
                                tint = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Text(
                            text = stringResource(destination.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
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
