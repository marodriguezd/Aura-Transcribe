package dev.notune.transcribe;

/**
 * Tabs of the MainActivity settings area (feat/settings-tabs).
 *
 * <p>The home screen used to be one long scroll with every settings card
 * stacked after the Wispr-style home (stats, start, Today). The tabs show
 * one settings group at a time instead, so the page stays short on a phone.
 * Each tab owns the settings cards that belong to it; a card lives in
 * exactly one tab and the tab only changes which cards are visible — it
 * never changes what any card does inside.
 *
 * <p>Mapping to the real settings (there is no database or semantic-index
 * section in Aura, so those names from the first sketch became the real
 * remaining groups):
 * <ul>
 *   <li>APPEARANCE — theme + language (the default tab).</li>
 *   <li>VOICE — voice input, floating dictation bubble, custom words
 *       (dictation vocabulary) and audio input / microphones.</li>
 *   <li>SUBTITLES — live subtitles.</li>
 *   <li>AI — speech model and AI post-processing (local LLM or BYOK).</li>
 *   <li>GENERAL — voice keyboard entry point and the general switches
 *       (auto-record, pause audio, select transcription, record in
 *       background, auto-stop, subtitle lines).</li>
 * </ul>
 *
 * <p>Pure logic (no Android calls) so it is unit-testable on the JVM.
 */
public final class SettingsTabs {

    public enum Tab {
        APPEARANCE(R.string.settings_tab_appearance,
                new int[]{R.id.card_appearance}),
        VOICE(R.string.settings_tab_voice,
                new int[]{R.id.card_voice, R.id.card_floating,
                        R.id.card_dictionary, R.id.card_audio_input}),
        SUBTITLES(R.string.settings_tab_subtitles,
                new int[]{R.id.card_subtitles}),
        AI(R.string.settings_tab_ai,
                new int[]{R.id.card_models, R.id.card_post_process}),
        GENERAL(R.string.settings_tab_general,
                new int[]{R.id.card_ime, R.id.card_settings});

        /** Short title shown on the tab. */
        public final int titleRes;
        /** Settings cards shown while this tab is selected, in file order. */
        public final int[] cardIds;

        Tab(int titleRes, int[] cardIds) {
            this.titleRes = titleRes;
            this.cardIds = cardIds;
        }
    }

    /** The tab shown when the screen opens. */
    public static final Tab DEFAULT = Tab.APPEARANCE;

    private SettingsTabs() {
    }

    /** Ordinal back to a tab; anything unknown falls back to {@link #DEFAULT}. */
    public static Tab fromOrdinal(int ordinal) {
        Tab[] tabs = Tab.values();
        if (ordinal < 0 || ordinal >= tabs.length) {
            return DEFAULT;
        }
        return tabs[ordinal];
    }
}
