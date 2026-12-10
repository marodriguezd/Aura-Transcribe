# One resting bubble: the idle pill has a single appearance (branch doc)

> Branch: `feat/bubble-single-appearance` (from `main` `07e2aef`). No push,
> no PR, no tag. This doc amends `docs/ui/bubble-capsule-first.md` §3: the
> resting square it introduced was only a *sometimes* appearance. The
> mechanics and invariants of `docs/ui/wispr-bubble.md` and
> `docs/ui/bubble-three-piece.md` stand.

## 1. What Miguel saw

Testing the PR #43 build on `A059` (2026-12-09 23:37): the new mark is
right when it shows — "muy parecido cuando funciona" — but the bubble
kept flipping between the old bubble (the 56×48 pill with the live
waveform) and the new one (the 56×56 square with the Aura mark). His
ask: only the new bubble may exist, and we keep refining that one.

## 2. Root cause

The resting square was not the pill's idle appearance; it was a
temporary state reached only through `enterRestingState()` — the
2.5 s inactivity timer (`INACTIVITY_REST_DELAY_MS`) — or the
saved-position edge shortcut in `applySavedBubblePosition`. At every
other moment the idle pill wore the **active** appearance:
`applyPillAppearance()` (`bg_dictation_pill`, 48 dp row, live breathing
waveform, MIC glyph), which is pixel-for-pixel the pre-#43 resting
bubble. And `updatePillGlyph()` keyed its glyph rule on the docked
`mIsResting` flag, so in those windows the glyph was the active
precedence too (wave, or even the "!" warning) — never the mark.

The paths that painted the old look while idle:

| Path | Where | Why |
|---|---|---|
| Service start | `setupOverlayView` | The view inflates with the layout defaults (capsule row, mic + waveform) and `updatePillGlyph()` ran with `mIsResting == false`. Only a saved position landing exactly on an edge swapped the square in; otherwise the old look stayed until the timer fired. |
| Every wake | `leaveRestingState` | It unconditionally called `applyPillAppearance()`: session start (legitimate), but also focus change, keyboard-open, panel expand, drag begin, rotation, mic-routing failure and stop. After any of them the idle pill wore the old look until the timer re-rested it. |
| Session end | stop → delivery (confirm / paste), cancel, terminal error | Nothing re-applied the resting appearance; the pill kept the capsule row and only the 2.5 s timer restored the square. The most visible flip: dictate → old pill → (2.5 s) → square. |
| Drag release | `snapToNearestEdge` | No glyph/surface re-derivation on completion: old look for 2.5 s after every drag. |
| Return to saved spot | `returnToSavedSpot` | The pill slid home wearing the capsule row it had picked up while anchored; square only via the timer. |
| Caret anchor | `anchorToCaret` | An idle pill parked at the caret kept the capsule row indefinitely when no timer was pending (e.g. scope already visible, so `OverlayScopeController.show` never re-ran). |
| Snooze / scope return | `leaveSnooze`, `OverlayScopeController.show` | `mScope.apply()` only toggles visibility and schedules the timer; the pill came back wearing whatever surface it was hidden in. |
| Theme re-inflation | `reapplyTheme` | Re-inflates from the layout defaults; when not docked-resting, nothing re-derived a resting look — there was none to derive. |

Two appearances of the same idle bubble, alternating on a timer, is
exactly the flip Miguel recorded.

## 3. The fix: idleness picks the surface, one painter paints it

- **One pure rule** — `OverlayPillPolicy.restingSurface(recording,
  resultPending, panelOpen)`: the pill has exactly two surfaces, the
  active capsule row while a session runs or the card is open, and the
  resting square at every other time. Idleness, not the docked flag,
  decides.
- **One derivation point** — `FloatingOverlayService.updatePillGlyph()`
  (now package-private so the scope controller can re-derive on show)
  computes `restSurface` from the live state on every call and drives
  **both** the glyph (`restingGlyph` vs the active precedence) **and**
  the painted surface from it. The paste-pending state keeps its glyph,
  but on the resting surface and geometry: visually it is always the
  same bubble.
- **Two painters, one tracker** — the visual bodies of the old
  `applyRestingAppearance` / `applyPillAppearance` are now
  `paintRestingSurface()` / `paintCapsuleSurface()`; they only paint
  and record the result in `mSurfaceResting`. `updatePillGlyph()`
  repaints through them whenever the painted surface disagrees with
  the state (and pushes the window layout via `syncBubbleWindowWrap`
  when attached; before attachment the paint alone lands at
  `addView`). `bindOverlayViews()` resets the tracker on every
  (re)inflation, because a fresh view wears the layout's capsule row.
  The background of the centre piece is now set in exactly two places.
- **Return paths re-derive immediately** instead of waiting for the
  timer: snap completion (`snapToNearestEdge`, both branches),
  `returnToSavedSpot`, `anchorToCaret`, `leaveSnooze`, and
  `OverlayScopeController.show` (every reappearance). Session-end paths
  were already covered because they all funnel through
  `applyOverlayIconTints()` → `updatePillGlyph()` (stop, cancel,
  error reset, delivery).
- **The delivery confirm lands on the square**: `deliverFinalText`
  (CONFIRM on the pill) and `retryPillPaste` (INSERTED) call
  `updatePillGlyph()` before `showPillDeliveryConfirmation()`, so the
  ✓ swaps onto the resting square's icon instead of the capsule row
  the session just left; the hold-end restore re-derives the mark.
- **What the timer still does**: docking semantics only — the edge
  snap, `mIsResting` / `mIsRestingInPlace` flags, tap routing
  (`onRestingPillTap`), saved positions. `enterRestingState` /
  `shrinkToRestingState` are unchanged; they now re-apply an appearance
  the pill is already wearing.

## 4. Cleanup

- `updatePillGlyph()` no longer branches on `mIsResting` for glyph,
  badge or surface; the flag is back to its mechanical meaning
  (docked / in-place) only.
- The duplicated visual bodies of the two `apply*Appearance` methods
  live once each, as the painters; both wrappers keep their flag +
  sync behaviour for their existing callers.
- Nothing else became dead: `bg_dictation_pill` is still the active
  capsule's surface, the waveform's idle breathing still drives the
  wave whenever it is on screen in active states, and the active glyph
  precedence (including the WARNING rule, now reachable only while the
  card is open over the hidden pill) is untouched.

## 5. What did not change

- Mechanics and invariants: capsule-first sessions (PR #43),
  processing on the capsule, card only on expand or final-text review,
  push-to-talk, 5-minute cap with 1-minute warning, 10-minute snooze,
  caret anchor, refusal of password / digital fields, header stop as
  the card's single stop surface, tap on the transcript never stops
  the session, honest Parakeet states.
- The docked-rest geometry and behaviour: 56×56 square, 72×72 window,
  edge dock, resting-in-place at the caret, saved positions.
- IME frozen and untouched; `bg_dictation_card.xml` never edited. No
  JNI, no engine, no global theme changes. Java 17, no Kotlin, no
  Compose, 48 dp targets. No new strings, so no locale changes.

## 6. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayPillPolicy.java` | New pure rule `restingSurface(recording, resultPending, panelOpen)`. |
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | `mSurfaceResting` tracker (reset in `bindOverlayViews`); `updatePillGlyph()` derives surface + glyph + badge from idleness and repaints on disagreement; `paintRestingSurface()` / `paintCapsuleSurface()` extracted as the only painters; immediate re-derivation on snap completion, `returnToSavedSpot`, `anchorToCaret`, `leaveSnooze`, and before the pill delivery confirmation. |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayScopeController.java` | `show()` re-derives the pill glyph/surface on every reappearance. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayPillPolicyTest.java` | New cases: the resting surface is the only idle surface (all idle combinations), the capsule owns every active state, and the idle glyph always comes from the resting rule (mark, or paste on the same surface). |
| `docs/ui/bubble-single-appearance.md` | This doc. |
| `progress.md` | §1 / §2.K / §6. |

Deliberately untouched: `RustInputMethodService.java`, `ime_layout.xml`,
`bg_ime_key.xml`, `bg_ime_record.xml`, `bg_dictation_card.xml`,
`overlay_floating_dictation.xml` (layout defaults are corrected
synchronously by the first `updatePillGlyph()` before the first frame),
`OverlayWindowGeometry`, `OverlayBubbleMode`, `WaveformView` /
`WaveformEnvelope`.

## 7. Verification

Local (this host has no Java/Rust toolchain, so the JUnit run goes
through CI):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- `OverlayPillPolicyTest` — 3 new `restingSurface` cases (run in CI;
  `javac` is not available on this host).
- Brace/paren balance verified on the edited Java files; no
  `List.of()`/`Set.of()` introduced.

Pending (not done here): CI green on the branch, device smoke on `A059`:

1. Start the service (and toggle it off/on): the bubble is the square
   with the Aura mark from the first frame — no pill-with-wave at
   startup, not even briefly.
2. Dictate and stop (field insert and clipboard cases): on delivery the
   pill is the square (✓ confirm on the square, then the mark; paste
   glyph on the square when the text waits on the clipboard). No
   2.5 s of the old pill after any session, cancel or error.
3. Drag the bubble to the other edge and release: it lands as the
   square at once; drag it back; same.
4. Tap into a text field and out again without dictating (accessibility
   on): the square follows the caret and returns to its spot still
   wearing the square.
5. Snooze by drag and bring it back (notification and field focus):
   it returns as the square.
6. Rotate and toggle the theme (light/dark) at rest and mid-session:
   the resting bubble stays the square, the capsule stays the capsule,
   no old-look frame after re-inflation.
7. Wake the bubble (tap a field) and just look at it for a minute:
   it never changes its look on its own — the only transitions are
   session start (capsule) and session end (square).
