# Floating bubble — Wispr Flow adaptation (branch doc)

> Branch: `feat/wispr-bubble` (from `main` `bdfa3b1`). No push, no PR, no tag.
> Normative visual reference: `docs/ui/wispr-reference.md` (§4 state matrix,
> corrected in `3ed6cd2` on `feat/wispr-reference`) and the 9 Wispr Flow
> photos (`~/workspace/user/files/1000007006_0 … 1000007003_8`, suffixes
> `_0`–`_8`). The 1.0.5 / 1.0.7 overlay specs stay authoritative for the
> mechanics (glyph derivation, tap dispatch, snooze, caret anchor,
> 5-minute cap, header stop button); this doc only adds the two-mode
> bubble behaviour on top of them.

## 1. Model mapping (verified, not assumed)

The first-run chooser strings are the source of truth
(`app/src/main/res/values/strings.xml`, `model_choice_parakeet` /
`model_choice_nemotron`):

| Model | Live streaming? | Best for |
|---|---|---|
| Nemotron 3.5 Q4_K_M | Yes — live streaming | IME and live dictation |
| Parakeet V3 Q4_K_M | No — no live streaming | The floating bubble |

An earlier draft of the reference spec had the two swapped; it was
corrected in `3ed6cd2` and this branch implements the corrected mapping.
The engine is the ground truth at runtime: `engine.rs` only emits
`onPartialText` when the loaded model reports `supports_streaming`, and
the streaming pump is skipped otherwise — so a Parakeet session can never
produce a partial for the UI to show. No JNI was added to ask the engine:
Java must not second-guess it with a filename heuristic, which would be
wrong for user-imported GGUFs.

## 2. What the photos show

- `_7` — recording pill: `[X] · live waveform · [✓]` (purple confirm),
  floating over the app drawer with the keyboard up. Cancel left, confirm
  right, both 48 dp.
- `_8` — processing pill: `[X] · faded waveform · spinner` where the
  confirm was, while the dictated text ("Monnonguito Ramírez Pérez") is
  already in the field above. The pill never collapses or goes quiet while
  the result is in flight.
- `_1` — home "Start dictating!": the bubble is the product, the card is
  the transcript. (Home itself belongs to `feat/wispr-home`.)

Aura already had `_7` from 1.0.8 (capsule actions) and the spinner from
1.0.7 (BUSY glyph). What was missing: the faded waveform next to the
spinner (`_8`), and a streaming view that can stay on the pill.

## 3. The two modes

`OverlayBubbleMode` is the pure-logic policy (parse / serialize / toggle /
`opensCardAtSessionStart` / `opensCardOnProcessing`), persisted as the
`floating_bubble_mode` marker in `filesDir()` (`expanded` | `compact`,
absent/blank/unknown → `expanded`), read and written through
`MarkerFileHelper` off the main thread, like the bubble position.

| | Expanded card (default) | Compact pill |
|---|---|---|
| Session start from the resting pill | Card opens, recording starts | Stays on the pill, recording starts |
| While streaming (Nemotron) | Live partials grow 1→6 lines in the card body, bottom-pinned (1.0.5 §6) | No text on screen — only the live waveform in the capsule |
| While recording (Parakeet) | Card open on the record row, or closed | Pill only; the waveform is the only live feedback |
| Expand mid-session | — | Tap on the pill body opens the card on the partials received so far (`mLastPartial` is retained while the card is closed, never synthesised) |
| Stop / ✓ / auto-stop / 5-min cap | Card already open on the spinner + Cancel | **Card opens** on the spinner + Cancel (`opensCardOnProcessing`, both modes) |
| Ready — inserted | `✓ Inserted` 700 ms, fade, collapse | Same (card was opened on stop) |
| Ready — clipboard | Final text + Insert, long-press copies | Same; if the card was closed, the paste glyph owns the pill and a tap retries, then opens the card (1.0.7) |

Quick switch, no settings screen: the card's action strip (chevron)
gains a `floating_mode_button` whose label names the mode it switches
to ("Compact bubble" / "Expanded card", 8 locales). It persists the
choice and applies it immediately to a running session — to compact it
collapses the card back to the pill without stopping, to expanded it
opens the card. A tap on the pill body is the temporary expand: it shows
the card without changing the persisted mode.

## 4. Honesty rules (non-streaming)

1. Live text renders only from real `onPartialText` callbacks.
   `onPartialText` stores the partial in `mLastPartial` and renders it
   only when the card is visible; with the card closed it retains it.
2. With Parakeet there is no partial, no "transcribing…" transcript, no
   animated invented words. States are: waveform while recording, dimmed
   waveform + spinner while processing, final text in the card.
3. Processing is always visible: the pill shows `[X] · faded wave ·
   spinner` (`BUBBLE_WAVEFORM_PROCESSING_ALPHA = 0.35f`, the wave keeps
   its width so the pill does not narrow mid-session), and the card opens
   on the spinner with Cancel.
4. The result is never lost in compact mode: delivery reuses the 1.0.7
   paths (`deliverFinalText` → card confirmation / pill confirmation /
   paste glyph + `retryPillPaste`), and the 5-minute cap submits through
   `stopRecordingSession` in both modes.
5. A tap on the transcript text never stops the session (1.0.7): the
   header stop button is the single stop surface while the card is open,
   and `[✓]` / `[X]` are the stop/cancel surfaces on the pill.

## 5. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayBubbleMode.java` | **New.** Mode policy + marker contract. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayBubbleModeTest.java` | **New.** Pure JUnit: parse defaults, round-trip, toggle, both `opens…` rules. |
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | Mode load/save (executor), mode button + `toggleBubbleMode` / `updateModeButton`, compact session start, `mLastPartial` retain + restore on `expandPanel`, card opens on `stopRecordingSession`, dimmed waveform while BUSY, partial-state reset in `resetTranscriptionState` / `startRecordingSession`, `floating_mode_button` in `CHROME_VIEW_IDS`. |
| `app/src/main/res/layout/overlay_floating_dictation.xml` | `floating_mode_button` (borderless, 48 dp) in the action strip. |
| `app/src/main/res/values*/strings.xml` (8 locales) | `floating_bubble_mode_compact`, `floating_bubble_mode_expanded`. |
| `docs/ui/wispr-bubble.md` | This doc. |

Deliberately untouched: `OverlayPillPolicy.java` (glyph precedence
unchanged), `OverlayTheming.java`, `OverlaySnoozeController.java`,
`WaveformView.java` / `WaveformEnvelope.java` (dimming is a plain
`View.setAlpha`, no view change), `bg_floating_card.xml`,
`bg_dictation_card.xml` (shared with the IME — never edited),
`progress.md`, `AGENTS.md`, `CHANGELOG.md`, `RELEASE_NOTES.md`,
`MainActivity.java`. No history hook exists in `deliverFinalText` on this
branch (the parallel Home branch owns it if it adds one); none was added
here.

## 6. Verification

Local (this host has no Java/Rust toolchain, so `cargo fmt` and the
JUnit run go through CI):

- `python3 scripts/check_translations.py` — 2 new keys × 8 locales.
- `python3 scripts/check_*.py` + `python3 scripts/test_*.py` — full set.
- `OverlayBubbleModeTest` — new pure tests (run in CI; `javac` is not
  available on this host).

Pending (not done here): CI green on the branch, device smoke on `A059`
(compact session end-to-end with Nemotron and with Parakeet, stop →
card on spinner → final text, mid-session expand/collapse, mode toggle
from the strip, TalkBack pass on the new button, dark/light).
