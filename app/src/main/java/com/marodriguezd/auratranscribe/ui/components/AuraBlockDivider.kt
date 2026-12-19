package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The hairline that separates sibling rows inside a grouped
 * block — the line Settings' Appearance group has always drawn
 * between its Tema and Idioma rows, factored into the kit by
 * the refinement pass of 2026-12-19 (RF-1) so every grouped
 * block speaks the same separation. The values are that line's
 * own, unchanged: Material3's [HorizontalDivider] at its 1 dp
 * default thickness (stated explicitly so the value is pinned,
 * not inherited by accident) in the scheme's `outlineVariant`,
 * with no insets of its own — the line spans the block's
 * content width, and the host block's own content padding is
 * what insets it, exactly as the Appearance card's 16 dp column
 * padding insets the original.
 *
 * The rule of application, from the maintainer's verdict on
 * 1.3.8 and from Project Mountain's grouped cards as measured
 * on its closing captures (its settings card hairlines the
 * stacked rows — theme grid, «Material You» switch, «Cristal
 * esmerilado» switch — and the action rows of its demo-data
 * card, while single-row cards carry none): a hairline goes
 * between consecutive sibling rows of one block — picker and
 * value rows, switch rows, step rows, candidate rows. It does
 * not go between headed sub-sections (the heading separates),
 * around filled buttons or text fields (they carry their own
 * containers), between prose paragraphs (the shared spacing
 * rhythm separates those), between items that are already
 * separate cards or chips, or between the options of a single
 * radio control. Where a seat needs air around the line, the
 * caller passes it through [modifier] — the mic-test seat in
 * Settings keeps the 12 dp above and below it has always had.
 */
@Composable
fun AuraBlockDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
