package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The one rhythm vocabulary for vertical air (the visual
 * correction pass, 2026-12-19). Mountain's screens breathe on
 * a measured step scale — its design tokens run 4 / 8 / 12 /
 * 16 / 24 / 32 / 48 — and the steps below adopt that scale so
 * a screen's paragraphs and sections state their air in the
 * shared steps instead of per-screen magic numbers:
 *
 * - [Xs] and [S] bind elements of one group (a header to its
 *   own subtitle, a label to its description's first line).
 * - [M] separates the paragraphs of one block and a header
 *   from the body that belongs to it.
 * - [L] is the working gap inside a group of rows or cards.
 * - [Xl] closes a lead paragraph or a full block.
 * - [Xxl] opens a new section: the chapter break.
 * - [Huge] is the held breath of an empty state.
 *
 * Card interiors keep their own padding; this scale governs
 * the air between blocks on the canvas, where a wall of text
 * otherwise stacks at one density.
 */
object AuraSpacing {

    /** 4 dp — the tightest binding inside one group. */
    val Xs: Dp = 4.dp

    /** 8 dp — a header to its own subtitle. */
    val S: Dp = 8.dp

    /** 12 dp — paragraph to paragraph; header to its body. */
    val M: Dp = 12.dp

    /** 16 dp — the working gap inside a group. */
    val L: Dp = 16.dp

    /** 24 dp — the close of a lead or a block. */
    val Xl: Dp = 24.dp

    /** 32 dp — the chapter break before a section. */
    val Xxl: Dp = 32.dp

    /** 48 dp — an empty state's held breath. */
    val Huge: Dp = 48.dp
}
