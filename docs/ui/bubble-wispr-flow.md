# The Wispr Flow scope: the bubble only lives over a text field (branch doc)

> Branch: `feat/bubble-wispr-flow` (from `main` `f8d768f`). No push, no
> PR, no tag. This doc supersedes one point of
> `docs/ui/bubble-capsule-first.md` §2 (a copied final text no longer
> opens the review card) and the resting-glyph exception of its §3 (a
> transcript waiting on the clipboard no longer replaces the Aura mark).
> Everything else in the bubble docs — mechanics, honesty rules,
> invariants — stands.

## 1. What Miguel asked

Dictated on 2026-12-10 00:58, imitating Wispr Flow: the bubble should
only come out when a text box you can write in is selected, wearing its
standby shape (the square with the mark); you tap it and the X, the bar
graph that moves with the sound and the check come out (already shipped
in PR #45); when you tap the check, the text pastes itself if it can;
and if it copies itself instead, the standby icon comes back with a
copy icon next to it.

Two parts of that were not true yet:

1. **The bubble was on screen everywhere.** On Miguel's phone the
   standby square sat over the Home screen, the launcher, any app —
   field or no field.
2. **A copied text opened the review card** (PR #43), and while the
   text waited, the paste glyph **replaced** the Aura mark at rest
   (PR #43's documented exception). Wispr has no card there: standby
   icon plus a copy affordance.

## 2. Visibility: how it was decided, and what changed

### Before

`OverlayScopePolicy.shouldShow` already implemented a text-field scope
(the `floating_text_field_scope` setting, absent = on), driven by the
accessibility service's focus events through
`OverlayScopeController`:

| Case | Before |
|---|---|
| Scope setting off | Always show |
| **Accessibility not enabled** | **Always show** |
| Session active | Always show |
| Otherwise | Show only with a focused field known |

The second row is Miguel's case: his accessibility service is off (his
resting bubble wears the error badge), so no focus events exist, the
scope declared itself blind and showed the bubble everywhere. The scope
also already counted a visible keyboard as a field signal — but only
inside the accessibility branch it never reached on his phone.

### Now

The rule is one pure function with every signal explicit —
`OverlayScopePolicy.shouldShow(scopeEnabled, accessibilityReady,
keyboardSignalAvailable, stateKnown, sessionActive, transcriptWaiting,
textFieldFocused, keyboardVisible)`:

- **Scope off → always show.** The setting keeps its semantics and its
  default (on). Nothing about the switch changed; what changed is what
  the scope does when it cannot see focus through accessibility.
- **Session active → always show.** Unchanged, and load-bearing: a
  session in course is never hidden or interrupted by a focus change.
  If you are dictating, the capsule stays until you stop or cancel.
- **Transcript waiting → always show.** A copied transcript keeps the
  bubble reachable: focus the field it belongs in and the pill is there
  with its paste badge; a tap pastes it (`retryPillPaste`, unchanged).
- **Accessibility on → `stateKnown && (textFieldFocused ||
  keyboardVisible)`.** The focus events are the truth — the heuristic
  already refuses password, digital and 1×1 stub fields, so a "field"
  here is always a writable one — and the keyboard still counts, for
  fields that report focus late or never.
- **Accessibility off, keyboard signal available (API 30+) → show
  exactly while the keyboard is visible.** The overlay observes the IME
  insets on its own window (the same signal that already drove IME
  avoidance and the old `fieldFocused || imeHeight > 0` shortcut), so
  no accessibility is needed: tap into a field, the keyboard rises, the
  bubble appears; close the keyboard or leave the field, it steps
  aside. `FloatingOverlayService.handleImeVisibility` now re-derives
  the scope on keyboard open/close **only in this branch** (apply on
  open, the usual `HIDE_DELAY_MS` schedule on close, so a keyboard that
  comes straight back never flickers the pill). With accessibility
  enabled the block stays out of the way and focus events drive the
  scope exactly as before — including the rule that the keyboard
  closing does *not* hide the pill while its field keeps focus.
- **Accessibility off, no keyboard signal (API 26–29) → always show.**
  On those APIs the overlay window gets no IME insets and there are no
  focus events, so the scope genuinely cannot know. Showing the bubble
  is the honest fallback (the pre-change behaviour): the alternative
  would make dictation unreachable on exactly the devices that cannot
  report a field. Documented limit, not an oversight.

### The edges, decided

- **Snooze.** Unchanged mechanics, one honest consequence:
  `shouldHideForSnooze` still wins over the scope (a snoozed pill stays
  hidden even over a field, a session still breaks the snooze), and
  `leaveSnooze` re-applies the scope — so "bringing the bubble back"
  from the notification now materialises it only if the scope rule
  allows it (a field focused, the keyboard up, a session, a waiting
  transcript). Before, a no-accessibility return always landed on
  screen; now it lands when there is somewhere to dictate into.
- **"Show the bubble" (Home) and manual starts.** `ACTION_START` (the
  Home card's button, the settings switch) starts the service and ends
  any snooze, then the scope rule decides from the first frame: pressed
  on the Home screen — no writable field, no keyboard — the service
  runs (its notification is up) but the bubble does not materialise
  until a field or the keyboard appears. The button is "turn the bubble
  on", not a permanent scope override. `ACTION_SHOW` (the
  notification's Show action) still forces the pill visible at once —
  it is the snooze's way back — and the next focus/keyboard event
  re-applies the rule, so a forced show away from any field is
  momentary, not a new always-on mode.
- **Password / digital fields.** Still refused, untouched: with
  accessibility they never count as fields (heuristic), and delivery
  still refuses them; without accessibility the keyboard proxy cannot
  tell a password field from a text field — but neither could the
  always-show fallback it replaces, and `deliverText` still refuses to
  insert into one, so nothing is ever dictated into a password.
- **Caret anchor.** Unchanged: anchoring only happens with a focused
  field reported by accessibility, and the anchor never decided
  visibility — the scope does.

## 3. After the check: copied text returns to standby, no card

### Before

`OverlayBubbleMode.opensCardOnFinalText` opened the card for every
final text that did not land in the field: `COPIED` (clipboard, the
no-accessibility case) and `FAILED` alike. And at rest, a waiting
transcript swapped the Aura mark for the paste glyph.

### Now

- **`opensCardOnFinalText` opens the card only for `FAILED`.** A text
  that landed nowhere is an error: it keeps the card, its explanation
  and its Insert action.
- **`COPIED` takes the pill path that already existed**
  (`OverlayDelivery.Action.PILL_PASTE`): no card, the inactivity timer
  and scope re-apply, TalkBack announces the waiting paste, and
  `mTranscribedResult` stays held — so the scope keeps the bubble
  reachable (§2) and a tap on it retries the paste into the focused
  field, exactly as the paste glyph's tap did. If the card is already
  open when the text is copied (expanded mid-session), the card path is
  unchanged: the text and its Insert stay in the card.
- **The indicator: mark + copy badge.** `OverlayPillPolicy.restingGlyph`
  is now unconditionally the mark. A waiting transcript shows as a new
  badge, `floating_paste_badge`: an 18 dp primary disc
  (`bg_resting_paste_badge`, the bubble's own action colour, inverse
  ring like the error badge) carrying `ic_content_paste` in
  `colorOnPrimary`, in the **top-start corner** of the resting square —
  Miguel's "a la izquierda un icono de copiar" — while the error dot
  keeps the top-end corner. New pure rules:
  `showsRestingPasteBadge(transcriptWaiting)` and the simplified
  `showsRestingBadge(accessibilityMissing)`. The two badges coexist,
  and in Miguel's exact flow they do: no accessibility is *why* the
  text was copied, so his square carries mark + paste badge + error dot
  until he pastes.
- **Inserted text is unchanged**: it confirms on the pill (✓ on the
  square) and the bubble returns to plain standby — no badge, nothing
  waiting.
- **TalkBack.** The badge is decorative (`importantForAccessibility=
  "no"`, like the error dot); the announcement carries it instead, via
  the new pure rule `OverlayPillPolicy.restingAnnouncement`: a waiting
  transcript announces `floating_bubble_paste` ("Paste the transcript
  from the clipboard") first — it is what a tap acts on — then the
  missing-accessibility announcement while only the error badge is up,
  then the plain bubble description. The delivery itself already
  announced the paste on the `PILL_PASTE` path. **No new strings**:
  every announcement reuses an existing one, in all 8 locales.

## 4. What did not change

- Mechanics and invariants: capsule-first sessions and tap-to-dictate
  (PRs #43/#45), processing on the capsule, one resting appearance
  (PR #44), push-to-talk, 5-minute cap with 1-minute warning, 10-minute
  snooze, caret anchor, header stop as the card's single stop surface,
  tap on the transcript never stops the session, honest Parakeet
  states, active-state glyph precedence (`BUSY > MIC > PASTE >
  WARNING` — paste still owns the pill in active states; only rest
  changed).
- The scope setting (`switch_floating_field_scope`), its marker and
  its default; the accessibility focus path byte-for-byte in behaviour.
- IME frozen and untouched; `bg_dictation_card.xml` never edited; the
  floating card keeps `bg_floating_card.xml`. No JNI, no engine, no
  global theme changes. Java 17, no Kotlin, no Compose, 48 dp targets
  (the badges are indicators on the 56 dp piece, not touch targets).

## 5. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayScopePolicy.java` | `shouldShow` takes every signal explicitly: session and waiting-transcript wins, the accessibility branch, the keyboard-as-field branch without accessibility (API 30+ signal), and the no-signal fallback; class javadoc records the rule. |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayScopeController.java` | `apply()` passes the separated signals (keyboard signal = API 30+, transcript waiting via the service). |
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | New `isTranscriptWaiting()`; `handleImeVisibility` re-derives the scope on keyboard open/close only when accessibility is off; `deliverFinalText` comment for the new copied flow (the `PILL_PASTE` branch already existed); paste badge wiring in `bindOverlayViews` / `updatePillGlyph`; `updatePillDescription` now takes the resting announcement. |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayPillPolicy.java` | `restingGlyph()` is always the mark; new `showsRestingPasteBadge`; `showsRestingBadge` simplified to the accessibility flag alone; new `RestingAnnouncement` + `restingAnnouncement` for TalkBack. |
| `app/src/main/java/com/marodriguezd/auratranscribe/OverlayBubbleMode.java` | `opensCardOnFinalText` opens the card only for `FAILED`; javadoc records the Wispr copied flow. |
| `app/src/main/res/layout/overlay_floating_dictation.xml` | New `floating_paste_badge` view in the centre piece (top-start corner). |
| `app/src/main/res/drawable/bg_resting_paste_badge.xml` | **New.** Primary disc with inverse ring for the paste badge. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayScopePolicyTest.java` | Rewritten for the explicit-signal rule: keyboard-as-field with and without accessibility, no-signal fallback, session and waiting-transcript wins, scope off. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayPillPolicyTest.java` | Resting glyph is always the mark; paste badge rule; badges coexist; resting announcement priority. |
| `app/src/test/java/com/marodriguezd/auratranscribe/OverlayBubbleModeTest.java` | Only `FAILED` opens the card on the final text now. |
| `docs/ui/bubble-wispr-flow.md` | This doc. |
| `progress.md` | §1 / §2.M / §6. |

Deliberately untouched: `FloatingDictationAccessibilityService.java`
(the focus heuristic and delivery refusals are the scope's input, not
its policy), `OverlayDelivery.java` (its `afterAttempt` already routed
a copied text with a closed card to the pill), `OverlayGestures`,
`OverlaySnoozeController`, `MainActivity.java` (the scope switch and
the Home button keep their wiring), `RustInputMethodService.java`,
`ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml`,
`bg_dictation_card.xml`. No new strings, so no locale changes.

## 6. Verification

Local (this host has no Java/Rust toolchain, so the JUnit run goes
through CI):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- `OverlayScopePolicyTest` / `OverlayPillPolicyTest` /
  `OverlayBubbleModeTest` — new and updated cases (run in CI; `javac`
  is not available on this host).

Pending (not done here): CI green on the branch, device smoke on `A059`:

1. Miguel's phone as-is (accessibility OFF, scope on): on the Home
   screen and the launcher there is **no bubble**. Tap into any app's
   text field: the keyboard rises and the standby square appears.
   Close the keyboard / leave the field: the bubble steps aside.
2. Same phone: tap the bubble, dictate, tap [✓] — the text is copied,
   **no card opens**, and the square is back wearing the mark, the
   paste badge at its top-left and the error dot at its top-right.
3. With the copied text waiting, tap into a field (keyboard up): the
   bubble is there with its paste badge; tap it — the paste retry runs
   (without accessibility it cannot insert, so the card opens with the
   text and Insert, as before; with accessibility on, the text lands in
   the field and the pill confirms).
4. Accessibility ON: focus a field — bubble at the caret; leave the
   field — bubble steps aside after the hide delay; close the keyboard
   while the field keeps focus — the bubble stays, as before.
5. Mid-session focus change: dictate, tap another app/field while
   recording — the capsule never hides and the session is untouched;
   stop — delivery proceeds normally.
6. Force a failed delivery (no field, clipboard unavailable is hard to
   force; at minimum confirm the code path on the card): the card still
   opens on the final text with Insert.
7. "Show the bubble" on Home: the service starts (notification up) but
   no bubble over Home; the notification's Show action brings the pill
   up, and it steps aside again at the next keyboard/focus change.
   Snooze by drag: the pill stays hidden over a field; leave the snooze
   from the notification away from any field — it does not reappear
   until a field or the keyboard shows up.
8. Scope setting OFF: the bubble is always on screen, exactly as
   before this change. Back ON: the Wispr rule returns.
9. Rotation and theme toggle at rest with a copied text waiting: mark,
   paste badge and error dot all survive on the square; TalkBack
   announces "Paste the transcript from the clipboard" for the resting
   bubble while the text waits, and the no-accessibility announcement
   when only the error badge is up.
