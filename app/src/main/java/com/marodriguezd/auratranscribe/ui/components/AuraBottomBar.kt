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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.theme.AuraBarShape
import com.marodriguezd.auratranscribe.ui.theme.AuraGlass
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.BarUnselectedContentDark
import com.marodriguezd.auratranscribe.ui.theme.BarUnselectedContentLight
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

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

// The floating glass bottom bar of the visual phase (DV-1/DV-2),
// aligned with Project Mountain's bar in the 2026-12-19 passes:
// the kit's tinted glass, lifted off the screen edges and the
// navigation-bar inset, tinted with surfaceContainerHigh —
// Mountain's frosted bar renders at exactly that token (#24282B
// on the dark scheme), where the kit's default containerLow
// read darker and flatter. The corner and the light are the
// bar's own, measured on Mountain's closing captures in the
// similarity pass (SIM-3): the corner is a true circular arc of
// ≈24 dp (AuraBarShape — the house squircle's fuller corner
// read less round, not more), and the body is uniform like
// Mountain's — no top sheen, and an edge line barely over the
// body — asked of the kit through the BAR_* alphas, in the
// backdrop mode and the tint fallback alike. The
// selected destination is the kit's block (AuraSelectedIndicator):
// the dark-green primaryContainer block with the icon over the
// label inside it, vertically centred in the bar (the row's 4 dp
// vertical padding around the fixed 56 dp block is Mountain's
// measured ≈3–4 dp inset). Horizontally the block fills its
// segment and sits ≈3 dp from the glass edge (the row's 3 dp
// padding, no per-column inset) — Miguel's 2026-12-20 equalisation
// to Mountain, replacing the former 12 dp (8 dp row + 4 dp column). The stock NavigationBar is gone; each
// destination is a tab-semantics column whose merged node speaks
// its label and selected state. The unselected destinations ride
// a sampled house literal (BarUnselectedContent* in the theme):
// Mountain's bar paints them #E2E1EC, a register between
// onSurface and onSurfaceVariant that is neither token, and
// Miguel's 2026-12-19 decision adopts the literal rather than
// snapping to a role; the light half is the same relative
// position derived over the light scheme's pair (DV-5 L2).
// The bar is also the kit's first backdrop consumer (polish pass
// P1): it opts into AuraGlassSurface's backdrop mode, and since
// piece P4 the shell floats it over the scrolling destination
// content — out of the Scaffold's in-flow bottomBar slot — so
// the glass frosts the content passing behind it for real, the
// arrangement Mountain's bar measures with. Where the platform
// renders no capture (pre-31, or no source provided), the same
// glass is the tint alone: the pre-P1 rendering, never a fake.
/**
 * The end clearance the destination lists keep now that the bar
 * floats (polish piece P4): the bar's full footprint above the
 * content's bottom edge — 8 dp of top padding, the 64 dp glass
 * (the 56 dp block inside its 4 dp row padding) and 12 dp of
 * bottom padding. The navigation-bar inset cancels out of the
 * arithmetic: the bar pads itself by it (`navigationBarsPadding`
 * below) and the shell insets the content by the same inset, so
 * both measure from the same line. On top of the footprint, the
 * 24 dp end gap the destination lists have always kept: a list
 * scrolled to its end rests its last item exactly where the
 * in-flow seat rested it — 24 dp above the bar's outer top
 * edge — while mid-scroll items pass behind the glass and frost.
 * Every destination's root list carries this as its bottom
 * content padding; the number lives here, next to the geometry
 * it is computed from, so the seat and the clearance cannot
 * drift apart silently — the contract tests pin the value.
 */
val AuraBarClearance: Dp = 108.dp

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
            shape = AuraBarShape,
            shadowElevation = 8.dp,
            backdrop = true,
            tint = MaterialTheme.colorScheme.surfaceContainerHigh,
            edgeAlpha = AuraGlass.BAR_EDGE_ALPHA,
            sheenAlpha = AuraGlass.BAR_HIGHLIGHT_ALPHA,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val unselectedContentColor = if (LocalAuraDarkTheme.current) {
                BarUnselectedContentDark
            } else {
                BarUnselectedContentLight
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 3.dp, vertical = 4.dp)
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
                            .clickable { onSelect(destination) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AuraSelectedIndicator(selected = isSelected) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = null,
                                    tint = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        unselectedContentColor
                                    },
                                    modifier = Modifier.size(24.dp),
                                )
                                Text(
                                    text = stringResource(destination.labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        unselectedContentColor
                                    },
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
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
