# Dictation capsule in three pieces (branch doc)

> Branch: `feat/bubble-three-piece` (from `main` `ea5a13c`). No push, no PR, no tag.
> Normative visual reference: `docs/ui/wispr-bubble.md` and the Wispr Flow
> photos (`~/workspace/user/files/1000007006_0 … 1000007003_8`, suffixes
> `_0`–`_8`): `_7` recording capsule, `_8` processing capsule, `_6`
> resting bubble. The 1.0.5 / 1.0.7 overlay specs stay authoritative for
> the mechanics (glyph derivation, tap dispatch, snooze, caret anchor,
> 5-minute cap, header stop button); this doc only changes the shape of
> the collapsed capsule.

## 1. What changed

The collapsed pill was a single capsule (`bg_dictation_pill` as the root
background, `[X] · waveform · [✓]` inside it). It is now three separate
floating pieces, like Wispr Flow photo `_7`, adapted to Aura's M3 DayNight
+ DynamicColors theme (no lavender/purple palette, no Wispr typeface):

- **Left circle** — `[X]`, 48 dp touch target, filled tonal circle
  (`colorSurfaceContainer`, `onSurfaceVariant` icon). It used to be a
  hairline ring; now it reads as a real control without competing with
  the confirm.
- **Centre pill** — the waveform (and the mic / paste / warning glyph
  when the wave is off), on the same inverse surface as before
  (`bg_dictation_pill`), 48 dp tall.
- **Right circle** — `[✓]`, 48 dp touch target, filled primary circle
  (`colorPrimary`, `onPrimary` check), the single primary action.

Each piece carries 6 dp elevation (`m3_elevation_level3`), so the three
float with gaps (8 dp) and shadows between them instead of reading as one
bar.

## 2. Processing: the spinner takes the confirm's place

Wispr photo `_8` shows the spinner in its own circle on the right, in the
exact spot of the `[✓]`, while the capsule keeps its symmetry. Aura did
the opposite before: an 18 dp spinner next to the mic icon, on the left
of the waveform, with the confirm's spot left empty.

Now the right circle's content is a pure policy,
`OverlayPillPolicy.rightCircle(recording, resultPending)`:

| State | Right circle |
|---|---|
| Recording | `[✓]` (confirm) |
| Result in flight (`resultPending`) | Spinner, 24 dp, `colorOnPrimary`, centred in the same circle |
| Anything else | Hidden, and the capsule is just the centre pill |

The circle wrapper stays visible across the recording → processing
transition; only its content swaps, so the piece never jumps or narrows
mid-session. The waveform stays visible while processing, dimmed to
0.35 alpha, as before.

## 3. The shadow margin (the geometry rework)

The old `bg_dictation_pill` comment said the truth: the overlay window
wrapped the pill exactly, so an elevation shadow would be clipped. The
fix is to stop wrapping it exactly:

- The pill root (`floating_bubble_root`) keeps an 8 dp padding around
  the 48 dp row — the **shadow margin** (`PILL_SHADOW_MARGIN_DP`). The
  window is therefore 16 dp wider and taller than the visible row.
- All geometry that positions the **window** uses the window size, not
  the pill size: `measureBubbleWidth()` measures the padded root,
  `currentBubbleWidth()` / `clampPillToScreen()` / edge snapping /
  caret anchoring all read it, and the resting dock uses the resting
  **window** width (56 dp pill + 16 dp margin = 72 dp).
- The resting pill still sits 8 dp inside the screen edge on either side,
  with its shadow fully visible, instead of flush against it.
- Saved positions (`floating_bubble_pos`) migrate cleanly: an old
  right-docked `x = screenWidth − 56` re-docks to `screenWidth − 72`,
  and an old left-docked `x = 0` stays left.

Pure geometry lives in `OverlayWindowGeometry` so it is unit-testable
without a window:

- `threePieceRowWidth(centreWidth, showCancel, showConfirm, circleSize, gap)`
  — the row width: centre plus one circle and one gap per visible end piece.
- `windowWidthForRow(rowWidth, shadowMargin)` — the window width: the row
  plus the shadow margin on both sides.

## 4. What did not change

- **Resting bubble:** still 56×48 dp, waveform only. The rounder, larger
  resting bubble is a separate task; nothing here resizes it. At rest the
  centre piece is forced to 56 dp wide even when it shows an icon
  (paste / warning) instead of the waveform, so resting always reads as
  the same compact pill.
- **Expanded card and bubble modes:** untouched; only the capsule changed.
- **Mechanics:** push-to-talk (200 ms hold, release submits, drag
  cancels the hold), 5-minute session cap with 1-minute warning,
  10-minute snooze by dragging to the dismiss target, caret anchor
  (120 ms coalescence, 200 ms slide, inside the system bars), refusal
  of password / digital fields, header stop as the single stop surface,
  tap on the transcript never stops the session, glyph precedence
  `BUSY > MIC > PASTE > WARNING`, honest Parakeet states (no invented
  partials; the engine is the truth via `supports_streaming`).
- **IME:** frozen, untouched. `bg_dictation_card.xml` (shared with the
  IME) was never edited; the floating card keeps its own
  `bg_floating_card.xml`.
- No new strings (the wrappers reuse `action_cancel` / `action_stop`),
  so no locale changes. Java 17, no Kotlin, no Compose, 48 dp targets.

## 5. Files changed

| File | Change |
|---|---|
| `app/src/main/res/layout/overlay_floating_dictation.xml` | Pill section restructured: `floating_pill_cancel_wrap` / `floating_bubble_center` / `floating_pill_confirm_wrap` with 8 dp gaps, 8 dp root padding, 6 dp elevation; spinner moved into the right circle (24 dp, `colorOnPrimary`); click listeners and content descriptions moved from the icons to the circle wrappers. |
| `app/src/main/res/drawable/bg_pill_action_cancel.xml` | Hairline ring → filled tonal circle (`colorSurfaceContainer`). |
| `app/src/main/res/drawable/bg_pill_action_confirm.xml` | Comment only: filled primary circle, now also the spinner's home while processing. |
| `app/src/main/res/drawable/bg_dictation_pill.xml` | Comment only: it is the centre piece now; the shadow margin replaces the old "no shadow" note. |
| `app/src/main/res/values/dimens.xml` | `m3_elevation_level3` (6 dp) added. |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayPillPolicy.java` | `RightCircle` enum (`HIDDEN` / `CONFIRM` / `SPINNER`) + `rightCircle(recording, resultPending)`. |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayWindowGeometry.java` | `threePieceRowWidth` + `windowWidthForRow`. |
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | `PILL_ROW_HEIGHT_DP` / `PILL_SHADOW_MARGIN_DP` / `PILL_PIECE_GAP_DP` constants; new view bindings; listeners on the wrappers; `updatePillActions` drives both circles + gaps from the policy; `updatePillGlyph` no longer owns the spinner; `applyRestingAppearance` / `applyPillAppearance` use window sizes and force the centre piece to 56 dp at rest; `measureBubbleWidth` measures the padded root; saved-position parsing and resting dock use the window width. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayPillPolicyTest.java` | 3 new tests: right circle per state. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayWindowGeometryTest.java` | 3 new tests: row width per visible piece, window width with shadow margin, resting window dock. |
| `docs/ui/bubble-three-piece.md` | This doc. |
| `progress.md` | §1 / §2.I / §6. |

Deliberately untouched: `RustInputMethodService.java`, `ime_layout.xml`,
`bg_ime_key.xml`, `bg_ime_record.xml`, `bg_dictation_card.xml`,
`OverlayPillPolicy.glyph` / `showsCancel` / `showsConfirm`,
`OverlaySnoozeController`, `OverlayDismissTarget`, `OverlayGestures`,
`OverlayAnchorPolicy`, `WaveformView` / `WaveformEnvelope`, `MainActivity.java`.

## 6. Verification

Local (this host has no Java/Rust toolchain, so the JUnit run goes
through CI):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- `OverlayPillPolicyTest` + `OverlayWindowGeometryTest` — 6 new cases
  (run in CI; `javac` is not available on this host).

Pending (not done here): CI green on the branch, device smoke on `A059`:

1. Resting bubble: 56 dp pill with the wave, 8 dp from the edge, shadow
   visible around it; drag it to the other edge and it docks the same way.
2. Start a session (Nemotron): three pieces appear with gaps and shadows;
   `[X]` tonal, `[✓]` primary; drag the capsule — the three pieces move
   as one and the shadow stays attached.
3. Stop (`[✓]`): the right circle swaps to the spinner in the same spot,
   waveform dimmed, capsule keeps its width and symmetry; card opens on
   the spinner + Cancel; final text lands.
4. Same with Parakeet (no partials): wave → dimmed wave + spinner in the
   right circle → final text in the card.
5. Cancel (`[X]`) while recording and while processing: session cancelled,
   capsule collapses back to the centre pill.
6. Rotate mid-session: the three pieces survive, no clipped shadow, no
   piece off-screen; TalkBack announces the two circles as buttons.
7. Light theme: tonal `[X]` readable, primary `[✓]` readable, shadows
   visible on a light wallpaper too.
