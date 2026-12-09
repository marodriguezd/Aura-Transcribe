# Floating overlay — Wispr Flow parity (1.0.7 brief)

> Status: **implemented, device smoke test pending** on `feat/v1.0.7`
> (`versionCode 58`). **No 1.0.7 tag or release exists**, and no PR is opened
> until the overlay has been tested on an arm64 device.

## 1. Goal

Keep the redesigned floating overlay (1.0.5) and close the behavioural gaps
against Wispr Flow on Android: the state the bubble shows, what a tap on it does,
when it steps aside, how long "not now" lasts and what happens when the
transcript cannot be typed into the field. Scope is the floating overlay only;
the voice keyboard and the other surfaces are out of scope.

Hard requirement: stay inside the existing architecture. Same
`FloatingOverlayService` (`TYPE_APPLICATION_OVERLAY`, **no**
`android:process`), same Rust JNI callbacks, same
`FloatingDictationAccessibilityService` insertion, same `MarkerFileHelper`
persistence.

## 2. What the audit found

| # | Flow on Android | Aura Transcribe before |
|---|---|---|
| 1 | Spinner in the bubble while the transcript is processed | Spinner only in the card header; the pill went idle, and a tap on the resting pill started a session that dropped the result in flight |
| 2 | Warning on the bubble when it cannot insert | Nothing on screen said why the text was copied instead of inserted |
| 3 | Bubble steps aside in numeric, phone and banking fields | Only password boxes and 1×1 input-method stubs were refused |
| 4 | "Not now" lasts 10 minutes, then the bubble returns | Snooze lasted until a field took focus, a switch flip or the notification |
| 5 | Paste is one tap away when the text lands on the clipboard | The card had to open and offer Insert |
| 6 | Tapping the bubble body never stops | The card body and the transcript stopped the session on tap |
| 7 | The bubble comes out with the keyboard | The pill waited for the field's own focus event |
| 8 | 5-minute cap, keyboard follow, Cancel, Insert fallback | Already implemented in 1.0.6/1.0.7 |
| 9 | Shake to return after a snooze | Not implemented on purpose (see §4) |

## 3. Implementation

### 3.1 One pill glyph, derived from the state

`OverlayPillPolicy.glyph(recording, resultPending, transcriptWaiting,
accessibilityMissing)` returns `BUSY`, `MIC`, `PASTE` or `WARNING` in that order
of precedence. `FloatingOverlayService.updatePillGlyph` renders it: the 18 dp
`floating_bubble_progress` spinner (`?attr/colorOnPrimary`) replaces the icon and
the waveform while busy, `ic_content_paste` and `ic_error` replace the mic in the
other two states, and `updatePillDescription` keeps the content description in
step (`floating_bubble_processing`, `floating_bubble_paste`,
`floating_bubble_no_accessibility`). The delivery check still owns the glyph for
`PILL_CONFIRM_HOLD_MS` through `mPillConfirmShowing`, and the reset after it
re-derives from the state.

The tap is answered from the same state (`onRestingPillTap`, `onPillTap`):

- `mResultPending` → the card opens on the spinner and Cancel; it never starts a
  session (`startRecordingSession` refuses that state too, for the record row).
- `mTranscribedResult != null` (card closed) → `retryPillPaste` runs one
  `ACTION_PASTE` retry, confirms with the check glyph on success, and opens the
  card with the transcript and Insert when the field refuses again.
- otherwise → the previous behaviour (expand and record from the resting pill,
  expand/collapse from the full one).

### 3.2 Warning and honest hint without Accessibility

`FloatingDictationAccessibilityService` now publishes `setAvailabilityListener`
on connect, unbind and destroy. `onAccessibilityAvailabilityChanged` re-derives
the glyph, the scope and the card's idle hint (`idleHintRes` →
`floating_hint_no_accessibility`), which is what the user sees instead of a
promise to type into the field.

### 3.3 Digital fields

`InputFieldHeuristic.isUsableTextField` takes `getInputType()` and refuses
`TYPE_MASK_CLASS` of `NUMBER`, `PHONE` and `DATETIME`. Both focus paths pass it
(`findUsableInputField` and the `TYPE_VIEW_FOCUSED` fast path), every
`TYPE_CLASS_TEXT` variation and `TYPE_NULL` stay accepted, and the table is
covered by `InputFieldHeuristicTest`.

### 3.4 A snooze that ends on its own

`OverlayPillPolicy.SNOOZE_MS` (10 minutes) is the fixed window.
`hideForNow` writes `OverlayPillPolicy.snoozeMarker(now)` to the
`floating_snoozed` marker and schedules `mSnoozeReturnRunnable`; `onCreate`
restores only what is left through `restoreSnooze` (an expired marker is cleared,
a legacy `1` keeps one full window); `leaveSnooze` clears the marker, re-applies
the text-field scope (the returning window has no focus event) and refreshes the
notification. `OverlayPillPolicyTest` covers the clock.

### 3.5 The pill comes out with the keyboard

`handleImeVisibility` spots the keyboard opening (`mLastImeHeight` 0 → height)
and calls `confirmFieldFocusOnKeyboardOpen`: it re-reads the input focus with
`probeInputFieldFocused` (the same start-up probe, so the whole field heuristic
applies: password, numeric/phone/date and 1×1 stubs are still refused), ends a
snooze because a field really holds focus, shows the pill through the scope and
places it next to the caret. A keyboard coming up is the clearest "I want to
write here" signal, and it covers the fields that report their focus only after
the keyboard or never at all. Hiding stays on focus loss with its 400 ms grace:
the field usually keeps focus when the keyboard closes, so a keyboard-driven
hide would remove a control the user is still typing into.

### 3.6 The body never stops

The click listeners on `mPanelRoot` and `mPartialScroll` are gone: the header's
48 dp `floating_stop_button` is the single stop surface while the transcript
streams, and the transcript can be read and selected without ending the session.

## 4. Deliberately not adopted

- **Shake to return from a snooze.** An always-on accelerometer listener in a
  foreground service costs battery for a gesture the notification's Show action
  already covers, and the snooze now ends by itself.
- **Cancel only after a delay.** Cancel is on screen from the first second of a
  session; hiding it early would leave the user with no way out of a microphone
  that opened by accident.

## 5. Verification

- `javac` off-device for `FloatingOverlayService`,
  `FloatingDictationAccessibilityService`, `InputFieldHeuristic` and
  `OverlayPillPolicy` against the API 37 SDK plus the AARs.
- JVM unit tests in GitHub Actions (`OverlayPillPolicyTest`,
  `InputFieldHeuristicTest`, `OverlayScopePolicyTest`).
- Python gates: `check_translations.py` (4 new strings × 8 locales),
  `check_jni_parity.py`, `check_repo_hygiene.py`, `check_release_notes.py`,
  `check_license_docs.py`.
- Device smoke test still pending: busy glyph after a tap-stop, warning glyph
  with Accessibility revoked, one-tap Paste with a refused insertion, and the
  ten-minute snooze return.
