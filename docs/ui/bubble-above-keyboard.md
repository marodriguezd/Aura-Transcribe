# Above the keyboard: the bubble is never placed under it (branch doc)

> Branch: `feat/bubble-above-keyboard` (from `main` `e591be3`). No push,
> no PR, no tag. This doc extends the IME avoidance the overlay already
> had: the lift on keyboard open stays exactly as it was; what changes
> is that the keyboard is now also a **placement rule**, not only an
> event reaction. The scope (`docs/ui/bubble-wispr-flow.md`) is
> untouched — this is positioning, not visibility.

## 1. What Miguel reported

On `A059`, 2026-12-10, dictating over chat apps with the keyboard
open: "muchas veces la burbuja se oculta debajo del teclado y debería
estar siempre por arriba" — often the bubble ends up hidden under the
keyboard and it should always stay above it. And the part he likes:
when the keyboard is hidden, the bubble stays open where it is, ready
to write into. So: with the keyboard visible, the resting bubble and
the recording capsule must sit above the keyboard's top edge,
reachable; when it closes, the bubble returns to its normal position
without weird jumps and without losing the user's saved spot.

## 2. Before: a lift on events, placements that never asked

The overlay already avoided the keyboard — reactively.
`handleImeVisibility` runs when the IME height **changes** (the
overlay window's own insets, API 30+): on open/grow it slides the pill
up (`OverlayWindowGeometry.calculateImeAvoidanceY`, 16 dp margin) and
remembers the pre-keyboard Y in `mPreImeY`; on close it restores it.
The expanded card has its own rule (`keepPanelAboveBottom`).

But every other path that *places* the bubble ignored the keyboard,
so any of them running while the keyboard was already up could park
the bubble in the keyboard's zone — and nothing re-checked it until
the next height change, which might never come:

| Path | Where | Why it could bury the bubble |
|---|---|---|
| Service start | `applySavedBubblePosition` | The persisted spot is painted verbatim (`OverlayBubblePosition.parse` clamps only to the physical screen). Users park the bubble low; with the keyboard already open — or when the insets callback lands *before* the async position read, spending the one event that would have lifted it — the bubble starts under the keyboard. The race is why it happened "muchas veces", not always. |
| Return to saved spot | `returnToSavedSpot` | Focus loss and the `ACTION_START` / `ACTION_SHOW` / `ACTION_REFRESH_SCOPE` intents animate to the saved spot with no keyboard clamp. |
| Drag | `PillTouchListener.updateDrag` | Wrote raw `initialY + dy` — **no clamp at all**, not even the screen's. |
| Drag release / rotation | `snapToNearestEdge` | Clamped Y with `OverlayWindowGeometry.clampY`, which knows the status bar and the screen bottom but not the keyboard — and then *saved* the buried position. |
| Caret anchor | `anchorToCaret` → `OverlayAnchorPolicy.offsets` | The anchor's floor was the navigation-bar inset only. Exact anchors over a field the app resized are fine (the caret sits above the keyboard), but the inexact fallback (field bounds, for WebView/Compose fields or apps that do not resize) can point inside the keyboard's zone. |
| Session start | `clampPillToScreen` | Clamped X only. A pill sitting low when dictation started kept the capsule under the keyboard for the whole session. |

Two smaller defects in the same area:

- **A stale restore could survive a cycle.** If the keyboard closed
  while the card was open, `handleImeVisibility` returned through the
  panel branch before the restore, leaving `mPreImeY` set; the next
  open/close cycle could then "restore" a spot from a previous
  keyboard session — a weird jump.
- **Focus loss can lie about the keyboard.** `onTextFieldFocusChanged`
  reports `handleImeVisibility(0)` on focus loss even when the
  keyboard is still up; the real insets may never re-fire afterwards,
  leaving `mLastImeHeight` desynced at 0.

## 3. The rule: the keyboard is a placement constraint

New pure geometry in `OverlayWindowGeometry`, fixed by JUnit tests:

- **`clampYAboveKeyboard(y, bubbleHeight, screenHeight,
  statusBarHeight, imeHeight, margin)`** — `clampY` plus a ceiling:
  the bubble's bottom edge stays at least `margin` (the usual 16 dp)
  above the keyboard's top edge. With no keyboard it is exactly
  `clampY`. A keyboard so tall that even the status-bar floor would
  overlap it leaves the bubble at the floor: reachable beats the
  margin.
- **`effectiveBottomInset(navBarInset, imeHeight, imeMargin)`** —
  the taller of the navigation inset and the keyboard-plus-margin,
  for the anchor policy, whose clamp then keeps the pill out of the
  keyboard's zone on its own.

In the service, two small helpers carry the rule:

- **`knownImeHeight()`** — the best height known *now*: the last
  listener report or the live WindowManager metrics (API 30+),
  whichever is taller. Querying the metrics on discrete placements
  heals the focus-loss desync above.
- **`displacedYForKeyboard(targetY, bubbleHeight)`** — the transient
  model the avoidance already used, extended to placements: paint the
  target clamped above the keyboard, remember the undisplaced target
  in `mPreImeY`, and let the ordinary close restore slide the bubble
  back. A keyboard displacement never rewrites the saved marker.

Applied at every placement:

| Path | Now |
|---|---|
| Drag (`updateDrag`) | Y is clamped live with `clampYForKeyboard` against the last reported IME height (no WindowManager query per move event): during a drag with the keyboard up, its top edge minus the margin is the floor. The dismiss target reads the **raw finger position**, so snooze-by-drag keeps working exactly as before. (Side effect: the status bar is now also a live ceiling during the drag, which the release snap already enforced.) |
| Snap (`snapToNearestEdge`) | The finalised Y goes through the same clamp with `knownImeHeight()` — a release, and the rotation settle that shares this path, never park the bubble behind the keyboard. |
| Saved spot (`applySavedBubblePosition`) | Painted through `displacedYForKeyboard`: above the keyboard if it is up, back at the spot when it closes. The marker is never written by this path, so the user's spot survives verbatim. |
| Return to saved spot (`returnToSavedSpot`) | The trip home targets the spot's keyboard-displaced twin; the close restore finishes the trip (the shared 200 ms animator retargets, no jump cut). |
| Caret anchor (`anchorToCaret`) | `OverlayAnchorPolicy.offsets` now receives `effectiveBottomInset(...)` as its bottom inset. The anchor stays an explicit placement (it still clears `mPreImeY`): its target now respects the keyboard by construction. |
| Session start (`clampPillToScreen`) | Also clamps Y, as a displacement: a session never starts with the capsule under the keyboard, at rest or mid-flow. |

And the stale-restore hardening: when the keyboard closes behind the
open card, the panel branch of `handleImeVisibility` now drops
`mPreImeY` — a pre-keyboard spot is only meaningful while that
keyboard is up, and the pill's spot on collapse already comes from
`mBubbleX`/`mBubbleY`.

### The drag, decided

The task's rule — during a manual drag with the keyboard open, the
lower limit is the keyboard's edge — is the live clamp above. It does
not fight the user: the bubble follows the finger everywhere the
finger can usefully take it, and the release snap finalises a legal
position. A position the user finalises *while the keyboard is up*
(a drag release, a snap) is saved as-is, clamped: that is where they
left it, and they can drag it lower once the keyboard is gone.
Automatic displacements (saved spot, return home, session start) are
the transient kind instead: painted clamped, restored on close,
marker untouched.

## 4. Honest limits

- **API 26–29, no accessibility → no signal, no change.** The overlay
  window receives no IME insets there (`attachWindowInsetsListener`
  and `currentImeHeight()` are API 30+), so `knownImeHeight()` is 0
  and every placement behaves exactly as before this branch. The
  alternative — guessing a keyboard height — could bury the bubble
  under a phantom keyboard or shove it up for no reason; the honest
  fallback is the status quo, same as the scope's (PR #46).
- **API 26–29 with accessibility** keeps the signal it already had:
  the focus path feeds `handleImeVisibility` an estimated height
  (35 % of the screen) on focus gain, which lands in `mLastImeHeight`
  and therefore in the drag/snap clamps. It is an estimate, as before.
- **Floating / split / handwriting keyboards** report their real
  insets on API 30+; the rule follows the reported height, whatever
  shape the keyboard takes. A keyboard that reports no height (some
  floating keyboards report 0) is indistinguishable from no keyboard.
- The expanded **card** is unchanged: it already had
  `keepPanelAboveBottom`. This branch is about the pill and the
  capsule.

## 5. What did not change

- The avoidance lift itself: trigger, margin, `mPreImeY` restore, the
  shared 200 ms animator. Keyboard close still returns the bubble to
  where it was — Miguel's "sigue abierta, que eso está bien".
- The scope (PR #46): visibility rules, signals and defaults are
  byte-for-byte the same. This is positioning only.
- Overlay invariants: state-derived glyph, push-to-talk, 5-minute
  session cap, 10-minute snooze, caret anchoring (plus its new
  floor), refusal of password/digital fields, header stop, tap on the
  transcript never stops the session.
- IME frozen and untouched; `bg_dictation_card.xml` never edited. No
  JNI, no engine, no theme changes. Java 17, no Kotlin, no Compose,
  48 dp targets. No new strings, so no locale changes.

## 6. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayWindowGeometry.java` | New pure rules `clampYAboveKeyboard` and `effectiveBottomInset`. |
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | Helpers `imeMarginPx` / `knownImeHeight` / `clampYForKeyboard` / `displacedYForKeyboard`; live drag clamp; keyboard-aware snap; saved-spot and return-home displacements; anchor effective bottom inset; session-start Y clamp in `clampPillToScreen`; stale `mPreImeY` dropped when the keyboard closes behind the open card. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayWindowGeometryTest.java` | 7 new cases: no-keyboard equivalence, exact margin lift, uncovered bubble untouched, status-bar floor under a giant keyboard, short-screen floor, effective inset with/without keyboard. |
| `docs/ui/bubble-above-keyboard.md` | This doc. |
| `progress.md` | §1 / §2.P / §6. |

Deliberately untouched: `OverlayAnchorPolicy.java` (its contract —
"bottom inset of the unusable zone" — already said the right thing;
the service now passes it the true inset), `OverlayScopePolicy` /
`OverlayScopeController` (visibility, not positioning),
`OverlayBubblePosition` (the marker keeps the user's spot verbatim;
the clamp lives at paint time), `RustInputMethodService.java`,
`ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml`,
`bg_dictation_card.xml`.

## 7. Verification

Local (this host has no Java/Rust toolchain, so the JUnit run goes
through CI):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- `OverlayWindowGeometryTest` — 7 new cases (run in CI; `javac` is
  not available on this host).

Pending (not done here): CI green on the branch, device smoke on
`A059`:

1. Miguel's flow, accessibility OFF: park the bubble low (keyboard
   closed), open a chat app, tap the field — the keyboard rises and
   the standby square sits **above** it, never behind it. Close the
   keyboard: the bubble slides back to its low spot on its own.
2. Same, but start the bubble service while the keyboard is already
   open (chat app in front, keyboard up, toggle the bubble on): the
   square appears above the keyboard from the first frame, at the
   saved spot's height displaced — and returns to the spot when the
   keyboard closes.
3. Dictate with the keyboard up (tap the square, or push-to-talk):
   the three-piece capsule stays above the keyboard for the whole
   session; stop with [✓]; delivery proceeds as before.
4. Drag with the keyboard up: the bubble follows the finger but stops
   at the keyboard's top edge (16 dp above it); release — it snaps to
   the edge still above the keyboard. Drag it onto the bottom hide
   target with the finger: the snooze still triggers (the target
   reads the finger, not the bubble).
5. Accessibility ON, chat field at the bottom: the bubble anchors at
   the caret above the keyboard; type (caret moves) — it follows
   without dipping behind the keyboard.
6. Rotate with the keyboard up: after the settle, the bubble is above
   the keyboard in the new orientation.
7. Keyboard open → expand the card → close the keyboard → collapse
   the card: the pill returns to its spot with no delayed second jump
   afterwards (the stale-restore hardening).
8. API 26–29 (if a device is at hand): no keyboard signal without
   accessibility — behaviour unchanged from before this branch, as
   documented in §4.
