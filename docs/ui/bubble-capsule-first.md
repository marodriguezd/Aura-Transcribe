# Capsule-first bubble and the Aura mark at rest (branch doc)

> Branch: `feat/bubble-capsule-first` (from `main` `e2286f5`). No push, no PR, no tag.
> Visual reference: Miguel's live Wispr Flow captures of 2026-12-09 22:59
> (`~/workspace/user/files/1000007052_10_4xsb.png` — resting;
> `1000007053_11_xx2y.png` — recording) and his four Aura captures of
> 22:57 (`1000007048_6_9y1i.png` … `1000007051_9_a8je.png`). This doc
> supersedes two points of `docs/ui/wispr-bubble.md` §3 (the default mode
> and the card opening on processing) and the resting-bubble paragraph of
> `docs/ui/bubble-three-piece.md` §4 (resting size and glyph). Everything
> else in those docs — mechanics, honesty rules, invariants — stands.

## 1. What Miguel saw, and what Wispr actually does

His Aura captures showed the problem plainly: starting a dictation opened
the big "Escuchando..." card, because the expanded card was the default
surface; and the resting bubble showed a "!" because accessibility is
disabled on his phone, so the warning glyph owned the pill. His Wispr
captures (he dictated the message with Wispr Flow itself) show the
opposite: at rest, a light rounded square docked at the right edge
carrying only the brand glyph; while recording, the three-piece capsule
`[X] · waveform · [✓]` and nothing else — there is no card.

One correction from Miguel (23:00) shaped §3 below: the Wispr resting
glyph is **not** a waveform, it is the brand's "W". So Aura's resting
glyph is Aura's own brand mark, not the generic live wave.

## 2. Capsule-first: the capsule is the recording surface

- **Session start.** A session (tap or push-to-talk) now starts on the
  three-piece capsule from PR #42 in both the default flow and compact
  mode. The expanded card appears only when the user taps the capsule
  body to expand it (the existing mid-session expand, partials retained),
  or when the final text needs review (§2, third bullet). The card's
  mode button still offers the expanded flow as an explicit choice.
- **The default flipped, existing installs included.** `OverlayBubbleMode
  .parse` now maps an absent, blank or unknown marker to `COMPACT`. The
  mechanism that distinguishes "never chose" from "chose expanded": the
  `floating_bubble_mode` marker is only ever written by
  `toggleBubbleMode()` (the card's mode button) via `saveBubbleMode()`.
  So a stored `expanded` can only exist if the user deliberately picked
  it, and it is respected as-is; an install that never touched the button
  (Miguel's) has no marker, and the absence itself now means
  capsule-first. Nothing is written or migrated on load.
- **Processing stays on the capsule.** `opensCardOnProcessing` is now
  `false` in both modes. On stop (✓, [X] is cancel, header stop,
  auto-stop, 5-minute cap) the capsule shows the dimmed waveform plus the
  spinner in the right circle (PR #42), and [X] cancels the pending
  result — the card no longer opens on the spinner.
- **Final text.** `opensCardOnFinalText(kind)`: a transcript that landed
  in the field (`INSERTED`) confirms on the pill itself, as before, and
  never opens the card. Anything else — `COPIED` (clipboard, the
  no-accessibility case) or `FAILED` — needs review, so
  `deliverFinalText` opens the card on the final text with its Insert
  action. That is the card's first appearance in the capsule-first flow.
  A tap on the capsule while the result is in flight still expands the
  card on demand and never starts a new session.

## 3. Rest: the Aura mark, a badge, and a square

- **The mark.** `ic_aura_mark.xml` is a new vector drawable: a stylised
  "A" built from five vertical voice bars — the bar tops trace the A's
  silhouette (low, mid, peak, mid, low) and every bar is split by the
  same horizontal gap, which reads as the A's crossbar in negative
  space. The letter and the sound are the same drawing. It is Aura's own
  mark: no Wispr "W", no lavender/purple palette; it is tinted
  `colorOnSurfaceInverse` on the pill's inverse surface, like the glyphs
  it replaces.
- **Resting glyph policy.** `OverlayPillPolicy.restingGlyph` /
  `showsRestingBadge` are the pure rules, applied only while
  `mIsResting`: the mark owns the resting pill, and a missing
  accessibility service becomes a small error dot in the top-end corner
  of the square (`floating_resting_badge`, `bg_resting_badge`) instead
  of a warning glyph evicting the mark. The full warning is still one
  tap away — the card's hint keeps saying results go to the clipboard —
  and TalkBack still announces it: with the badge up, the bubble's
  content description stays `floating_bubble_no_accessibility`. The one
  exception is a transcript waiting on the clipboard, which keeps the
  paste glyph at rest: something is waiting for the user, so the pill is
  not a pure brand surface. Active-state glyph precedence is untouched
  (`BUSY > MIC > PASTE > WARNING`); only rest changed.
- **No idle wave at rest.** The live waveform is functional only: it
  stays in the capsule's centre piece while recording and dimmed while
  processing. At rest there is no waveform and no breathing animation —
  the mark is static, like the brand glyph it answers to. (The idle
  breathing loop still drives the waveform whenever the waveform itself
  is on screen in active states.)
- **Squarer rest.** The resting piece goes from 56×48 to 56×56 dp
  (`RESTING_PILL_HEIGHT_DP`), with a dedicated rounded-square surface
  (`bg_resting_pill`, 16 dp radius, same inverse fill and hairline)
  swapped in by `applyRestingAppearance` and swapped out by
  `applyPillAppearance`. The mark renders at 26 dp inside it.
- **Geometry.** The resting window is now 72×72 dp (56 + 8 dp shadow
  margin on each side); the width was already 72, so saved positions and
  the edge dock are unchanged horizontally, and
  `restingWindowHeightPx()` now derives from the resting height. Height
  fallbacks for the *active* capsule (caret anchor, panel centring, IME
  avoidance, edge snap) use the new `pillWindowHeightPx()` (48 dp row +
  margin = 64), which is what `restingWindowHeightPx()` coincidentally
  returned before this change; the saved-position parse keeps the
  resting height, since it clamps the resting window.

The mark is used only on the resting bubble in this change. The expanded
card's header keeps its status dot + waveform; giving the card the mark
too is an obvious follow-up, deliberately left out of this scope.

## 4. What did not change

- Mechanics and invariants: push-to-talk (200 ms hold, release submits,
  drag cancels the hold), 5-minute cap with 1-minute warning, 10-minute
  snooze by drag, caret anchor, refusal of password / digital fields,
  header stop as the card's single stop surface, tap on the transcript
  never stops the session, honest Parakeet states (no invented partials;
  the engine is the truth via `supports_streaming`), a tap on the
  capsule during processing never starts a session.
- The three-piece capsule itself (PR #42): pieces, gaps, shadows,
  spinner in the right circle.
- IME frozen and untouched; `bg_dictation_card.xml` never edited; the
  floating card keeps `bg_floating_card.xml`. No JNI, no engine, no
  global theme changes. Java 17, no Kotlin, no Compose, 48 dp targets.
- No new strings, so no locale changes: the badge reuses the existing
  content descriptions.

## 5. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayBubbleMode.java` | Default flips to `COMPACT` (absent/blank/unknown); `opensCardOnProcessing` now false in both modes; new `opensCardOnFinalText`; javadoc documents the explicit-choice mechanism (the marker is written only by the mode button). |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayPillPolicy.java` | `Glyph.MARK`; new `restingGlyph` + `showsRestingBadge`. Active `glyph` precedence untouched. |
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | `mBubbleMode` defaults to `COMPACT`; `deliverFinalText` opens the card on a final text that needs review; resting glyph + badge wiring in `updatePillGlyph` / `updatePillDescription`; `RESTING_PILL_HEIGHT_DP`, row-height and surface swap in `applyRestingAppearance` / `applyPillAppearance`; `pillWindowHeightPx()` for the active-capsule height fallbacks. |
| `app/src/main/res/drawable/ic_aura_mark.xml` | **New.** The Aura mark: an "A" of voice bars. |
| `app/src/main/res/drawable/bg_resting_pill.xml` | **New.** Rounded-square (16 dp) inverse surface for the resting piece. |
| `app/src/main/res/drawable/bg_resting_badge.xml` | **New.** Error dot with an inverse-surface ring. |
| `app/src/main/res/layout/overlay_floating_dictation.xml` | `floating_resting_badge` view in the centre piece. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayBubbleModeTest.java` | Defaults updated to the new contract; new cases: stored `expanded` is an explicit choice, processing never opens the card, final text opens it only when it needs review. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayPillPolicyTest.java` | New cases: resting glyph is the mark, paste survives at rest, badge only with the mark + missing accessibility. |
| `docs/ui/bubble-capsule-first.md` | This doc. |
| `progress.md` | §1 / §2.J / §6. |

Deliberately untouched: `RustInputMethodService.java`, `ime_layout.xml`,
`bg_ime_key.xml`, `bg_ime_record.xml`, `bg_dictation_card.xml`,
`bg_dictation_pill.xml` (still the active capsule's surface),
`OverlayWindowGeometry`, `OverlayDelivery`, `WaveformView` /
`WaveformEnvelope`, `MainActivity.java`.

## 6. Verification

Local (this host has no Java/Rust toolchain, so the JUnit run goes
through CI):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- `OverlayBubbleModeTest` + `OverlayPillPolicyTest` — new and updated
  cases (run in CI; `javac` is not available on this host).

Pending (not done here): CI green on the branch, device smoke on `A059`:

1. Resting bubble: 56×56 rounded square with the Aura mark, docked at
   the edge with its shadow; with accessibility disabled, the small
   error dot sits in the top corner and the mark stays — no "!".
2. Tap (or hold) the bubble with accessibility disabled: the session
   starts on the three-piece capsule, no card; [X] tonal, wave live,
   [✓] primary.
3. Stop with [✓]: the right circle swaps to the spinner in the same
   spot, the card does **not** open; when the text lands on the
   clipboard, the card opens on the final text with Insert; the card's
   hint says accessibility is disabled and results go to the clipboard.
4. Dictate into a focused field with accessibility enabled: text
   inserts directly, pill shows the confirm check, no card at any point.
5. Expand mid-session: tap the capsule body — the card opens on the
   partials received so far (Nemotron); collapse returns to the capsule.
6. Mode button: switch to "Expanded card" — the next session opens the
   card at start (explicit choice respected); switch back to compact.
7. Parakeet: wave → dimmed wave + spinner in the right circle → card
   only if the text needs review.
8. Rotate at rest and mid-session: the square and the capsule keep
   their shapes, no clipped shadow; TalkBack announces the resting
   bubble with the no-accessibility description while the badge is up.
9. Light theme: mark and badge readable, shadows visible.
