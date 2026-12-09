package dev.notune.transcribe;

/**
 * Bottom-navigation destinations of MainActivity (feat/bottom-nav).
 *
 * <p>Replaces the five top settings tabs ({@code SettingsTabs}, deleted):
 * the home screen is now four top-level destinations in the Wispr Flow
 * sense — one screen per task, reached from a bottom navigation bar —
 * adapted to Aura (no account, no weekly limit, no upsell, no cloud).
 * Each destination owns one {@link android.widget.ScrollView}, so the
 * scroll position of a destination survives switching away and back, and
 * rotation restores it through the ScrollView's own saved state.
 *
 * <ul>
 *   <li>HOME — the three Wispr-style home cards (stats, start dictating,
 *       Today).</li>
 *   <li>DICTIONARY — the custom-words section, which opens the dictionary
 *       editor.</li>
 *   <li>STYLE — the style contexts (Personal / Work / Email / Other) with
 *       the per-context style card and the preset cards, moved here from
 *       the post-processing screen so the Style destination owns them.</li>
 *   <li>SETTINGS — every remaining settings card, grouped under plain
 *       section headings (Appearance, Voice, Subtitles, AI, General).</li>
 * </ul>
 *
 * <p>Pure logic (no Android calls) so it is unit-testable on the JVM.
 */
public final class MainDestinations {

    public enum Destination {
        HOME(R.string.nav_home, R.drawable.ic_home, R.id.nav_home,
                R.id.scroll_home,
                new int[]{R.id.card_home_stats, R.id.card_home_start,
                        R.id.card_home_today}),
        DICTIONARY(R.string.nav_dictionary, R.drawable.ic_dictionary,
                R.id.nav_dictionary, R.id.scroll_dictionary,
                new int[]{R.id.card_dictionary}),
        STYLE(R.string.nav_style, R.drawable.ic_style, R.id.nav_style,
                R.id.scroll_style,
                new int[]{R.id.toggle_style_context, R.id.card_style,
                        R.id.layout_preset_cards}),
        SETTINGS(R.string.nav_settings, R.drawable.ic_settings,
                R.id.nav_settings, R.id.scroll_settings,
                new int[]{R.id.card_appearance, R.id.card_voice,
                        R.id.card_floating, R.id.card_audio_input,
                        R.id.card_subtitles, R.id.card_models,
                        R.id.card_post_process, R.id.card_ime,
                        R.id.card_settings});

        /** Short label shown under the navigation icon. */
        public final int titleRes;
        /** Icon shown in the navigation bar. */
        public final int iconRes;
        /** Menu item id in {@code @menu/nav_main}. */
        public final int menuItemId;
        /** The ScrollView that holds this destination's content. */
        public final int scrollViewId;
        /** Content views that belong to this destination, in file order. */
        public final int[] contentIds;

        Destination(int titleRes, int iconRes, int menuItemId, int scrollViewId,
                int[] contentIds) {
            this.titleRes = titleRes;
            this.iconRes = iconRes;
            this.menuItemId = menuItemId;
            this.scrollViewId = scrollViewId;
            this.contentIds = contentIds;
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
