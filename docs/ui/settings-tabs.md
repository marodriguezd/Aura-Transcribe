# Settings tabs (feat/settings-tabs)

MainActivity used to be one long scroll: the Wispr-style home (stats, start
dictating, Today) followed by every settings card stacked one after another.
On a phone that page never ended. The settings area now has a tab bar on top
and shows one group at a time, Appearance first.

## Tabs and the real settings behind them

Miguel's first sketch named five tabs — Appearance, Voice, Database, AI,
Semantic index — but Aura has no database section and no semantic index, so
those two names were not invented. The tabs map to the settings that really
exist in `activity_main.xml`:

| Tab | Cards shown |
| --- | --- |
| Appearance (default) | Appearance — theme + language |
| Voice | Voice input, Floating dictation & accessibility, Custom words, Audio input & microphones |
| Subtitles | Live subtitles |
| AI | Speech model, AI post-processing |
| General | Voice keyboard entry point, Settings (auto-record, pause audio, select transcription, record in background, auto-stop, subtitle lines) |

The three home cards (stats, start dictating, Today) are not settings: they
stay above the tab content, always visible at the top, and scroll away like
before.

## How it works

- `SettingsTabs.java` is the pure policy: the five tabs in order, each with
  its tab title and the ids of its cards. A card belongs to exactly one tab;
  the default is Appearance; an unknown ordinal falls back to it.
- `activity_main.xml` adds a scrollable `TabLayout` (`tabs_settings`) under
  the toolbar, so the five tabs fit a narrow phone by scrolling instead of
  shrinking. Each of the ten settings cards got an id (`card_voice`,
  `card_floating`, …); every card outside the default tab starts `gone`, so
  the first frame never flashes all groups.
- `MainActivity.setupSettingsTabs` builds the tabs from the policy, shows
  the selected tab's cards and hides the rest, and scrolls back to the top
  on every switch. The selected tab survives rotation through the saved
  instance state (`settings_tab`).
- Nothing inside any card changed: same switches, same listeners, same
  destinations. The tabs only decide which cards are visible.

## Strings

Five new short tab titles (`settings_tab_appearance`, `settings_tab_voice`,
`settings_tab_subtitles`, `settings_tab_ai`, `settings_tab_general`) in all
8 locales.

## Acceptance

- [ ] Opening Ajustes shows the Appearance tab with theme + language only.
- [ ] Each tab shows exactly its cards from the table above, nothing else.
- [ ] Switching tabs scrolls back to the top of the page.
- [ ] Rotating the phone keeps the selected tab.
- [ ] On a narrow phone the tab bar scrolls horizontally; no tab label is
      cut off or wrapped.
- [ ] Every card still does what it did before (permissions, switches,
      opening Models / post-processing / custom words).
