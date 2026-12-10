# Tap the bubble, get the capsule (branch doc)

> Branch: `feat/bubble-tap-to-capsule` (from `main` `4c5df72`). No push,
> no PR, no tag. This doc amends the session-start rows of
> `docs/ui/wispr-bubble.md` §3 and `docs/ui/bubble-capsule-first.md` §2:
> a session no longer starts on the card in any mode, and an idle tap no
> longer opens the card at all. Everything else in those docs — and in
> `docs/ui/bubble-three-piece.md` / `docs/ui/bubble-single-appearance.md`
> — stands.

## 1. What Miguel saw

Testing the PR #44 build on `A059` (2026-12-10 00:52, three captures):
the resting bubble is now right — the square with the Aura mark and the
badge, docked at the edge. But *using* it still produced "esta forma
antigua": tapping the bubble opened the card in its "Listo" state (the
mic circle, "Toca para dictar · mantén la burbuja para hablar", and with
the chevron the action strip: Corrección IA, the mode button, the X).
No dictation started. What he asked for, in his words: the bubble
"partida en tres con la X, el gráfico que se mueve con el hablar y el
check" — Wispr Flow's behaviour, where touching the bubble starts
dictating on the three-piece capsule `[X] · live waveform · [✓]`.

## 2. The tap flow before this change

A tap is classified in `OverlayGestures.onRelease` and dispatched in
`FloatingOverlayService.onUp`:

| Tap lands on | Classification | Handler | Result |
|---|---|---|---|
| Pill docked at rest (`mIsResting` / resting-in-place) when the finger went down | `RESTING_TAP` | `onRestingPillTap()` | Starts a session — on the capsule in compact mode, **card-first if the stored mode was `expanded`** (`opensCardAtSessionStart`). |
| Pill visible but **not** flagged resting | `PILL_TAP` | `onPillTap()` → `togglePanel()` | **Opens the card on its "Listo" (`floating_status_ready`) state. No recording.** Mid-session (recording, card closed) the same path was the documented expand. |

The second row is Miguel's path. Since PR #44 the idle pill always
*looks* like the resting square, but the `mIsResting` flag is only set
when the inactivity timer (2.5 s) docks it or the saved-position edge
shortcut applies; focus changes and keyboard events call
`leaveRestingState`, so a tap that lands while the pill is merely shown
— the common case right after tapping into a field — was a `PILL_TAP`
and opened the "Listo" card. His third capture also rules out the
stored marker as his cause: the mode button reads "Tarjeta expandida",
which is the mode it switches *to*, so his stored mode was already
`compact`. (For an install with a stored `expanded`, even a
`RESTING_TAP` would have opened the card first — the other half of
this fix.)

The other session starts, unchanged by this doc: the card's record row
(start/stop inside an already-open card) and push-to-talk (hold
≥ 200 ms on the pill, release submits), which already recorded with the
capsule on screen.

## 3. The tap flow now

- **Any tap on the idle pill starts dictating on the capsule.**
  `onRestingPillTap()` and the idle branch of `onPillTap()` both call
  `startRecordingSession()` directly; the surface is the three-piece
  capsule. The "Listo" card is no longer a possible outcome of touching
  the idle bubble, docked or not.
- **The stored mode cannot resurrect the card at session start.**
  `OverlayBubbleMode.opensCardAtSessionStart` is now `false` in both
  modes. The marker, its parsing and the mode button are untouched: a
  stored `expanded` still parses as `EXPANDED`, still drives the
  button's label, and switching to expanded *during* a session still
  opens the card on the partials so far (and back to compact still
  collapses it). The preference now only governs that mid-session
  switch — never the next session's starting surface.
- **Mid-session expand is unchanged.** A tap on the capsule body while
  recording still toggles the card (`onPillTap` → `togglePanel()`),
  partials retained, exactly as PR #43 left it.
- **Pending states are unchanged.** `handlePendingResult()` still runs
  first in both tap handlers: a result in flight opens the card with
  its spinner and Cancel; a transcript waiting on the clipboard retries
  the paste, then opens the card with Insert.
- **Push-to-talk is unchanged** (hold to record, release submits, drag
  cancels the hold).
- **Rejected fields are unchanged.** The refusal of password / digital
  fields lives in the layers this change does not touch — the
  accessibility heuristic never reports them as usable fields (so the
  pill never anchors to them and delivery refuses them), and both tap
  routes already converged on the same `startRecordingSession()` /
  delivery paths. No new recording path was added.
- **No accessibility is unchanged.** A tap starts on the capsule just
  the same; the final text goes to the clipboard and opens the review
  card (`opensCardOnFinalText`, PR #43); the resting badge stays.

## 4. What remains of the card's "Listo" state

The card is not deleted and neither is its idle state — it just lost
its last *unsolicited* entrance. `expandPanel()` still puts
`floating_status_ready` ("Listo") on the card when it opens with no
session, no result in flight and no transcript, and `resetIdleChrome`
still returns an open card to "Listo" after a session ends or fails
with the card open. The card still appears only where it was already
justified:

- expanding mid-session (capsule-body tap while recording, or the mode
  button switched to expanded during a session),
- a result in flight tapped on the pill (spinner + Cancel),
- the final text needing review (clipboard / failed delivery, Insert),
- a failed paste retry from the pill.

And once the card is open, its record row remains an in-card way to
start and stop a session, exactly as before. No layout, drawable or
string changed: `bg_dictation_card.xml` (shared with the IME) and the
floating card's own `bg_floating_card.xml` are byte-identical.

## 5. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | `onRestingPillTap()` no longer opens the card in expanded mode; `onPillTap()` starts a session on the capsule when idle and keeps the mid-session expand only while recording; `toggleBubbleMode()` javadoc updated (the choice no longer decides the next session's start). |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayBubbleMode.java` | `opensCardAtSessionStart` is now `false` in both modes; class and method javadoc record that the stored mode governs only the mode button and its mid-session apply. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayBubbleModeTest.java` | `onlyExpandedOpensTheCardAtSessionStart` → `noModeOpensTheCardAtSessionStart`; the stored-`expanded` case now asserts the value still parses as an explicit choice but no longer opens the card at session start. |
| `docs/ui/bubble-tap-to-capsule.md` | This doc. |
| `progress.md` | §1 / §2.L / §6. |

Deliberately untouched: `OverlayGestures` (the release classification
is unchanged — both tap classes now converge on the same start),
`OverlayPillPolicy`, `OverlayScopeController`, the layouts and
drawables, `RustInputMethodService.java`, `ime_layout.xml`,
`bg_ime_key.xml`, `bg_ime_record.xml`, `bg_dictation_card.xml`. No JNI,
no engine, no global theme changes. Java 17, no Kotlin, no Compose,
48 dp targets. No new strings, so no locale changes.

## 6. Verification

Local (this host has no Java/Rust toolchain, so the JUnit run goes
through CI):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- `OverlayBubbleModeTest` — updated session-start cases (run in CI;
  `javac` is not available on this host).

Pending (not done here): CI green on the branch, device smoke on `A059`:

1. From the Home screen (no field focused), tap the resting square:
   dictation starts at once on the three-piece capsule — [X] tonal,
   live waveform, [✓] primary — and no card appears at any point.
2. Tap into a text field (pill shown, not yet docked) and tap the
   bubble immediately: same capsule start, no "Listo" card.
3. With a stored `expanded` mode (switch to "Tarjeta expandida" in the
   card's strip, close the card, start again): the session still starts
   on the capsule; switching to expanded *during* that session opens
   the card on the partials.
4. Mid-session: tap the capsule body — the card expands on the
   partials (Nemotron); tap again / close — back to the capsule,
   session uninterrupted.
5. Push-to-talk: hold the bubble, speak, release — session on the
   capsule, text delivered, no card (field) or review card (clipboard).
6. No accessibility: tap starts on the capsule; on stop, the spinner
   sits in the right circle; the final text opens the review card with
   Insert; the resting badge is still on the square afterwards.
7. Password / numeric field focused: no dictation is offered into it,
   exactly as before this change.
8. Parakeet: tap → waveform capsule → dimmed wave + spinner → card
   only if the text needs review.
