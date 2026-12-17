package com.marodriguezd.auratranscribe

/**
 * Bottom-navigation destinations of MainActivity (feat/bottom-nav).
 *
 * Replaces the five top settings tabs (`SettingsTabs`, deleted): the home
 * screen is now four top-level destinations in the Wispr Flow sense — one
 * screen per task, reached from a bottom navigation bar — adapted to Aura
 * (no account, no weekly limit, no upsell, no cloud). Each destination owns
 * one container view, so the scroll position of a destination survives
 * switching away and back, and rotation restores it through the container's
 * own saved state.
 *
 * - HOME — the three Wispr-style home cards (stats, start dictating, Today).
 * - DICTIONARY — the dictionary editor itself (words and pairs, pending
 *   learned candidates, terms), in Compose since the P2 dictionary piece.
 * - STYLE — the style contexts (Personal / Work / Email / Other) with the
 *   per-context style card and the preset cards, moved here from the
 *   post-processing screen so the Style destination owns them.
 * - SETTINGS — every remaining settings card, grouped under plain section
 *   headings (Appearance, Voice, Subtitles, AI, General).
 *
 * Pure logic (no Android calls) so it is unit-testable on the JVM.
 *
 * Each destination carries only what the navigation logic reads — its menu
 * item id and its ScrollView id. The labels and icons live in
 * `@menu/nav_main` (the bar renders them, this class never did), and the
 * content views belong to the layout; earlier revisions also carried
 * `titleRes`/`iconRes`/`contentIds` copies that only the unit test read
 * (removed in feat/app-layer-dedup).
 */
class MainDestinations private constructor() {

    enum class Destination(
        /** Menu item id in `@menu/nav_main`. */
        @JvmField val menuItemId: Int,
        /** The container view that holds this destination's content
         *  (a ScrollView, or a ComposeView for the destinations already
         *  rewritten — Home, Dictionary and Style). */
        @JvmField val scrollViewId: Int,
    ) {
        HOME(R.id.nav_home, R.id.scroll_home),
        DICTIONARY(R.id.nav_dictionary, R.id.scroll_dictionary),
        STYLE(R.id.nav_style, R.id.scroll_style),
        SETTINGS(R.id.nav_settings, R.id.scroll_settings),
    }

    companion object {
        /** The destination shown when the screen opens. */
        @JvmField
        val DEFAULT: Destination = Destination.HOME

        /** Ordinal back to a destination; anything unknown falls back to [DEFAULT]. */
        @JvmStatic
        fun fromOrdinal(ordinal: Int): Destination {
            val destinations = Destination.entries
            if (ordinal < 0 || ordinal >= destinations.size) {
                return DEFAULT
            }
            return destinations[ordinal]
        }

        /** Navigation menu item id back to a destination; unknown ids fall back to [DEFAULT]. */
        @JvmStatic
        fun fromMenuItemId(menuItemId: Int): Destination {
            for (destination in Destination.entries) {
                if (destination.menuItemId == menuItemId) {
                    return destination
                }
            }
            return DEFAULT
        }
    }
}
