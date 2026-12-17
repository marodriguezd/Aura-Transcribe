package com.marodriguezd.auratranscribe;

/**
 * Bottom-navigation destinations of MainActivity (feat/bottom-nav).
 *
 * <p>Replaces the five top settings tabs ({@code SettingsTabs}, deleted):
 * the home screen is now four top-level destinations in the Wispr Flow
 * sense — one screen per task, reached from a bottom navigation bar —
 * adapted to Aura (no account, no weekly limit, no upsell, no cloud).
 * Each destination owns one container view, so the scroll position of
 * a destination survives switching away and back, and rotation restores
 * it through the container's own saved state.
 *
 * <ul>
 *   <li>HOME — the three Wispr-style home cards (stats, start dictating,
 *       Today).</li>
 *   <li>DICTIONARY — the dictionary editor itself (words and pairs,
 *       pending learned candidates, terms), in Compose since the P2
 *       dictionary piece.</li>
 *   <li>STYLE — the style contexts (Personal / Work / Email / Other) with
 *       the per-context style card and the preset cards, moved here from
 *       the post-processing screen so the Style destination owns them.</li>
 *   <li>SETTINGS — every remaining settings card, grouped under plain
 *       section headings (Appearance, Voice, Subtitles, AI, General).</li>
 * </ul>
 *
 * <p>Pure logic (no Android calls) so it is unit-testable on the JVM.
 *
 * <p>Each destination carries only what the navigation logic reads —
 * its menu item id and its ScrollView id. The labels and icons live in
 * {@code @menu/nav_main} (the bar renders them, this class never did),
 * and the content views belong to the layout; earlier revisions also
 * carried {@code titleRes}/{@code iconRes}/{@code contentIds} copies
 * that only the unit test read (removed in feat/app-layer-dedup).
 */
public final class MainDestinations {

    public enum Destination {
        HOME(R.id.nav_home, R.id.scroll_home),
        DICTIONARY(R.id.nav_dictionary, R.id.scroll_dictionary),
        STYLE(R.id.nav_style, R.id.scroll_style),
        SETTINGS(R.id.nav_settings, R.id.scroll_settings);

        /** Menu item id in {@code @menu/nav_main}. */
        public final int menuItemId;
        /** The container view that holds this destination's content
         *  (a ScrollView, or a ComposeView for the destinations already
         *  rewritten — Home, Dictionary and Style). */
        public final int scrollViewId;

        Destination(int menuItemId, int scrollViewId) {
            this.menuItemId = menuItemId;
            this.scrollViewId = scrollViewId;
        }
    }

    /** The destination shown when the screen opens. */
    public static final Destination DEFAULT = Destination.HOME;

    private MainDestinations() {
    }

    /** Ordinal back to a destination; anything unknown falls back to {@link #DEFAULT}. */
    public static Destination fromOrdinal(int ordinal) {
        Destination[] destinations = Destination.values();
        if (ordinal < 0 || ordinal >= destinations.length) {
            return DEFAULT;
        }
        return destinations[ordinal];
    }

    /** Navigation menu item id back to a destination; unknown ids fall back to {@link #DEFAULT}. */
    public static Destination fromMenuItemId(int menuItemId) {
        for (Destination destination : Destination.values()) {
            if (destination.menuItemId == menuItemId) {
                return destination;
            }
        }
        return DEFAULT;
    }
}
