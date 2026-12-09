# M3 home polish (feat/m3-home-polish)

## The problem (A059, 9 Dec 2026)

On all five settings tabs the three home cards (stats, start dictating,
Today) always came back to the top, taking more than half of the screen,
and the tab's own settings only showed in a small zone below. The layout
was already a single `ScrollView`, so the cards did scroll away while
scrolling — but `MainActivity.showSettingsTab()` ended with
`scroll.scrollTo(0, 0)`, so every tap on a tab yanked the scroll back to
the top and re-imposed the home cards. The settings-tabs doc already said
the home cards "scroll away like before"; the reset was defeating that.

## What changed

**1. One scroll column, tabs fixed on top (the fix).**
`showSettingsTab()` no longer forces the scroll to the top. Tapping a
tab (or re-tapping it) now smooth-scrolls the `ScrollView` so the tab's
first settings card sits at the top of the viewport, just under the fixed
`TabLayout`; the home cards scroll away above and stay reachable by
scrolling back up. The first launch does not scroll: the home is the
landing screen. Rotation does not scroll either: the restored tab is
applied with scrolling suppressed, so the position the `ScrollView`
restores itself stands (`suppressTabScroll` in `MainActivity`).

**2. Edge-to-edge, verified already wired.** `MainActivity` already calls
`EdgeToEdge.enable(this)` and `SystemBars.pad(main_root)`, which applies
the status-bar, navigation-bar and display-cutout insets as padding on
the root. The `ScrollView` bottom padding (24dp) sits on top of the
navigation-bar inset, so the last card's buttons always end above the
gesture bar. No code change was needed here; it is recorded so the next
person does not re-add a second inset layer.

**3. Compact home header (M3 foundations).** The stats number goes from
`textAppearanceHeadlineLarge` to `textAppearanceHeadlineMedium`: a
compact card should not carry display-sized type. The welcome subtitle
bottom margin goes from 20dp to 12dp, and the start-card steps bottom
margin from 16dp to 12dp. The three cards keep their `AuraCard` chrome
(outlined, no elevation) and the CTA keeps its emphasis; nothing about
the product changes.

## M3 references (skill `material-design-3`)

- `references/design-foundations.md`: "Avoid oversized display
  typography inside compact panels, dialogs, cards, settings, or
  dashboards"; "Avoid multiple independent vertical scrollers"; keep one
  dominant action per task region.
- `references/android.md` (Insets and Edge to Edge): enable edge-to-edge
  once, inset critical controls with the relevant `WindowInsets`, never
  apply the same inset to parent and child.
- `references/adaptive-accessibility.md`: preserve scroll position,
  selection and navigation during resize or posture change; 48dp targets
  unchanged (all buttons, switches and radio rows keep their 48dp
  minimums).

## What was deliberately not changed

- The three home cards stay cards: flattening them into plain sections
  would be a redesign, not a polish.
- The `TabLayout` stays scrollable with the same five tabs; the selected
  tab still survives rotation through the saved instance state.
- No new strings, so no locale work was needed. No IME, JNI, engine or
  theme changes.

## A059 checklist (not verifiable without the device)

- [ ] Open the app: the home shows as before (stats, start, Today).
- [ ] Tap Voz: the view glides to the voice card; the home cards are
      above, reachable by scrolling up.
- [ ] Tap each other tab: same — the tab's first card fills the view,
      the tab bar stays fixed on top.
- [ ] Re-tap the current tab: it returns to that tab's first card.
- [ ] Scroll up and down inside a tab, then switch tabs: no jump back
      to the top except the glide to the new tab's card.
- [ ] Rotate with a tab open: the scroll position survives, no jump.
- [ ] Scroll to the very bottom of General: the last buttons clear the
      gesture bar with room to spare.
- [ ] Narrow screen / large font: tab labels still readable, no clipped
      buttons.
- [ ] Light theme: same behaviour, no contrast regression.
