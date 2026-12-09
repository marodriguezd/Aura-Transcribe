# Bottom navigation (feat/bottom-nav)

The top settings tabs (`TabLayout`, feat/settings-tabs) are gone. The home
screen now has a Material 3 bottom navigation bar with four destinations,
in the Wispr Flow shape — Home / Dictionary / Style / Snippets — adapted
to Aura: Inicio / Diccionario / Estilo / Ajustes. Nothing of Wispr's
account, weekly limit or upsell is copied; Aura stays 100% offline and
free. This supersedes `docs/ui/settings-tabs.md` (deleted) and the
tab-tap scroll of `docs/ui/m3-home-polish.md`: there is no tab tap to
scroll for any more, the destination itself is the view.

## Destinations and the real screens behind them

| Destination (default: Inicio) | Content |
| --- | --- |
| Inicio | The three Wispr-style home cards: stats, "¡Empieza a dictar!", Today |
| Diccionario | The custom-words section (opens the dictionary editor) |
| Estilo | Style contexts Personal / Trabajo / Email / Other, the per-context style card and the preset cards (Formal / Casual / Muy casual + customs, same example sentence) |
| Ajustes | Every remaining settings card, grouped under plain section headings: Apariencia, Voz, Subtítulos, IA, General |

The ten settings cards did not change inside: same switches, same
listeners, same destinations. Only their grouping changed — the old tab
mapping (Apariencia / Voz / Subtítulos / IA / General) survives as the
section headings inside Ajustes, so no setting moved to a surprising
place.

## How it works

- `MainDestinations.java` is the pure policy: the four destinations in
  order, each with its nav label, icon, menu item id, ScrollView id and
  the ids of its content views. A content view belongs to exactly one
  destination; the default is Inicio; an unknown ordinal or menu id
  falls back to it.
- `activity_main.xml` holds one `ScrollView` per destination inside a
  `FrameLayout`, plus a `BottomNavigationView` (`nav_main`,
  `@menu/nav_main`) under it. Switching destinations only toggles which
  ScrollView is visible, so each destination keeps its own scroll
  position when you leave and come back, and rotation restores the
  selected destination plus each ScrollView's position through the saved
  instance state (`destination`).
- The bar sits above the gesture bar: `SystemBars.pad(main_root)` already
  applies the navigation-bar inset as root padding, so no inset is
  applied to the bar itself.
- `MainActivity.setupBottomNav` builds the bar from the policy and
  `showDestination` switches ScrollViews. Nothing else in `MainActivity`
  changed except the Style section below.

## Style moved to its own destination

The style section (context toggle, Style card, preset cards) moved from
`PostProcessSettingsActivity` to the Estilo destination, so Style owns
it — one owner, no duplication. The post-processing screen keeps
provider, API key, prompt editor and local LLM only. The state lives in
the same marker files as before (`pp_style_contexts`,
`pp_active_style_context`, `pp_prompts`), and the resolution chain
(`SettingsManager.resolvePromptId`: per-app rule → active context →
global profile) is untouched.

One behaviour changed with the move: in the post-processing screen a
preset card only selected the prompt being edited and the Save button
persisted it. MainActivity has no Save button, so tapping a preset card
in Estilo applies that profile at once as the global active profile
(`setActivePromptProfileId`, off the main thread); the radio marks the
active profile. The per-context dropdown and "Use this style" keep
their previous direct-write behaviour, and browsing contexts still
never activates one on its own.

Style data (profiles, rules, active context) loads off the main thread
(`style-load` / `style-io`) and reloads in `onResume` when returning
from the post-processing screen, so a custom prompt created or deleted
there shows up in the preset cards.

## Strings and icons

Four new short nav labels (`nav_home`, `nav_dictionary`, `nav_style`,
`nav_settings`) in all 8 locales. The old tab titles
(`settings_tab_appearance`, …) are reused as the plain section headings
inside Ajustes. Two new icons in the existing `ic_*` style:
`ic_home` and `ic_style` (Material icons, Apache 2.0).

## Acceptance

- [ ] Opening the app shows Inicio with the three home cards only.
- [ ] Each destination shows exactly its content from the table above.
- [ ] Switching destinations keeps each destination's scroll position
      when coming back.
- [ ] Rotating the phone keeps the selected destination and the scroll
      position.
- [ ] The bar stays above the gesture bar; the last card's buttons are
      reachable on the final destination.
- [ ] In Estilo: browsing contexts changes the card, "Use this style"
      activates it, tapping a preset card applies it at once, and the
      active context still drives dictation (same as before the move).
- [ ] Every card still does what it did before (permissions, switches,
      opening Models / post-processing / custom words).
- [ ] The post-processing screen still opens, saves and tests without
      the style section.
