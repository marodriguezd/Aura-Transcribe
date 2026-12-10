# Floating overlay redesign — 1.0.5 brief

> Status: **Phases A–D are implemented, with the device smoke test still pending**
> on `feat/flow-ui-v1.0.5`, which is versioned as `1.0.5` (`versionCode 56`) and
> branched from the released v1.0.4 line (`feat/local-llm-v1.0.4-draft` at
> `a39ac01`). **No 1.0.5 tag or release exists.**

## 1. Goal

Make the floating dictation overlay feel like a purpose-built dictation surface
instead of the voice keyboard rendered into a `SYSTEM_ALERT_WINDOW`. The reference
experience (Wispr Flow on Android) is one compact floating surface where the
transcript is the UI: text streams in while speaking, the chrome is barely there,
and the result lands in the focused field without a button press.

Hard requirement: stay inside the existing architecture. Same
`FloatingOverlayService` (`TYPE_APPLICATION_OVERLAY`, **no** `android:process`),
same Rust JNI callbacks, same `FloatingDictationAccessibilityService.pasteText`
fallback path, same `MarkerFileHelper`-style position persistence.

## 2. Current surface (as-is)

`app/src/main/res/layout/overlay_floating_dictation.xml` (204 lines):

- **Collapsed:** fixed 64 dp bubble — `floating_bubble_root` with
  `MicLevelView` glow (`floating_bubble_mic_level`), a 52 dp circle
  (`floating_bubble_circle`) and a 26 dp mic/headset icon
  (`floating_bubble_icon`).
- **Expanded:** `floating_panel_root`, a `match_parent` card
  (`bg_voice_panel`, elevation level 4, 12 dp padding) with:
  - a header row carrying `floating_status_text`, the `floating_progress`
    spinner, the `floating_pp_toggle` AI Fix switch, `floating_cancel_button`
    and `floating_close_button`;
  - `floating_partial_scroll`, a **fixed 56 dp** two-line partial window with
    `floating_partial_text`;
  - `floating_record_container`, a **132 dp** area with an 84 dp circle and a
    44 dp mic icon;
  - `floating_insert_button`, a full-width action shown when accessibility
    auto-paste is unavailable.

`FloatingOverlayService.java` (1890 lines) drives it:

| Concern | Where |
|---|---|
| Collapse/expand | `togglePanel()` (~704), `expandPanel()` (~712), `collapsePanel()` (~725) |
| Window geometry | `resizeWindow(boolean)` (~731): near-full-screen width, 16 dp margins, centers on the bubble, clamps to `mLastImeHeight` |
| Height measurement | `measurePanelHeight(int panelWidth)` (~807) |
| IME tracking | `mLastImeHeight` (147), `handleImeVisibility(int)` (~1469) |
| Live partials | `onPartialText(String, int)` (~1797): 56 dp box, `fullScroll(FOCUS_DOWN)` |
| Result | `deliverFinalText(String)` (~1048): auto-paste, else Insert; `collapsePanel()` |
| Theme | `reapplyTheme()` (~1160) via `ThemePrefs.wrapForNight` |

So the expanded state is the IME panel: five permanent header controls, a
separate two-line transcript box, and a 132 dp record target. It reads as a
miniature app window, not a dictation bar.

## 3. Target experience

One surface, two shapes, four states.

| State | Surface | Content |
|---|---|---|
| **Idle** | Pill, 48 dp tall, wrap width | waveform bars + mic/headset glyph (the status word stays in the card header) |
| **Listening** | Grows to the text | live partial transcript, waveform animated by mic level |
| **Processing** | Same card | transcript frozen, thin indeterminate line under it |
| **Ready** | Same card | final text; auto-paste → `✓ Inserted`, otherwise Insert action |

States map to existing callbacks (`onStatusUpdate`, `onPartialText`,
`onTextTranscribed`, `onAutoStop`) — no new JNI surface, so
`scripts/check_jni_parity.py` stays at its current count.

### References to the current surface

Keep: the bubble drag + edge snap, the dismiss target (`showDismissTarget`,
`hideDismissTarget`), the long-press-to-stop affordance, `MicLevelView`'s
level-driven glow, and the inactivity timers.

Remove from the default view: the always-visible header row with status text,
spinner, AI Fix switch, Cancel and close.

## 4. Visual spec (target)

| Token | Value |
|---|---|
| Collapsed height | 48 dp (touch target is the whole pill, so ≥ 48 dp holds) |
| Collapsed width | wrap, ~120–168 dp |
| Resting width | 56 dp (icon only, 48 dp tall, flush to the edge) |
| Expanded width | `min(screenWidth − 32 dp, 420 dp)` |
| Corner radius | 24 dp collapsed, 28 dp expanded |
| Card padding | 12 dp |
| Transcript type | `?attr/textAppearanceBodyLarge`, ~17 sp, 24 sp line height |
| Transcript lines | 1 → 6, then internal scroll; bottom-pinned |
| Waveform | 5 bars, each 10 % of the view's width, up to 92 % of its height, equal gaps |
| Status dot | 8 dp, adjacent to the waveform |
| Elevation | flat while collapsed, M3 level 4 while expanded |
| Surface | `?attr/colorSurfaceContainerHigh` + `?attr/colorOutlineVariant` hairline; opaque in Phase A, translucent over cross-window blur in Phase D (drawable alpha 184 vs 224 for the scrim fallback) |

Colors are theme attributes only (`?attr/colorPrimary` listening,
`?attr/colorOnSurfaceVariant` idle/processing, `?attr/colorError` error). No hex
literals outside the documented scrim fallback. Status is never color-only: a
status dot plus a word always accompanies it.

**Shared with the keyboard (Phase D):** the voice keyboard's transcript window
uses the same `bg_dictation_card` drawable, and both dictation surfaces read the
same string keys (`ime_ai_fix_toggle`, `action_cancel`, `ime_listening`,
`ime_tap_to_record`, `ime_tap_to_stop`). The keyboard keeps its structure and its
fixed 56 dp window — only the floating card grows line by line.

## 5. Motion

- Expand: 220 ms, M3 *emphasized-decelerate*, scale 0.92 → 1 with alpha.
- Collapse (to bubble): 160 ms, *emphasized-accelerate*.
- New transcript line: alpha 0 → 1 plus 4 dp translate, 140 ms.
- Inserted confirmation: hold 700 ms, fade out 180 ms, then collapse.
- Waveform: unchanged — `MicLevelView` already reuses one `ValueAnimator` at
  60 ms. **Do not** create one animator per update; partials arrive at ~20 Hz.

All animation must coalesce: one frame per UI batch, never one animator per
`onPartialText` callback. Skip transforms entirely when
`AccessibilityManager.isTouchExplorationEnabled()` is true.
**Landed:** the listening pulse, the chevron rotation, the dismiss-target scale
and the inserted-confirmation fade are each replaced by their resting state under
touch exploration; the window itself still moves (edge snap, IME avoidance),
because that is navigation rather than decoration.

## 6. Text behavior

- Partial text renders in the **card body**, not in a separate 56 dp box; the
  existing `floating_partial_scroll` is retired or repurposed.
  **Landed:** it is now the body (wrap content, no `bg_result` box, no 8 dp
  padding); `resizeBodyToText()` caps it at six laid-out lines and
  `keepPanelAboveBottom()` only nudges the window when the growth would run
  past the IME or the navigation bar.
- The card grows line by line as words arrive; past 6 lines the content scrolls
  internally and stays pinned to the newest text.
- Partial → final swap must not jump the layout: reserve the same height when the
  final length is close, reflow once otherwise.
- Long-press on the body copies the finished transcript, as a fallback when
  neither accessibility nor the Insert button can deliver it. Text selection
  handles are not an option here: the overlay window is `FLAG_NOT_FOCUSABLE`, so
  it never takes input focus and the handles could not be dragged.
- The body region holds one of two contents, never both: the transcript once
  words arrive, the compact record row before that. The 132 dp record block is
  gone, so the card no longer grows once for text and again for the mic, and its
  height no longer changes when the keyboard appears.

## 7. Result handoff

1. Auto-paste via `FloatingDictationAccessibilityService.pasteText` succeeds →
   show `✓ Inserted` for 700 ms, fade, collapse to the bubble's saved position.
2. Paste unavailable or fails → keep the transcript visible with
   `floating_action_insert`; long-press copies.
3. Empty transcript → return to Idle without a modal or a toast.
4. Post-processing path (`PostProcessor` with `local_llm` or cloud) keeps the
   current ordering: `Processing…` state, raw-text fallback on error/cancel, never
   a dead end.

**Landed (Phase C):** `floating_status_inserted` (`✓ Inserted`, all 8 locales) is
shown for `INSERT_CONFIRM_HOLD_MS` (700 ms) with the body emptied to the header,
then the card fades over `INSERT_CONFIRM_FADE_MS` (180 ms) and collapses to the
saved pill position. A new session or an expand during that window cancels the
collapse. The Insert action reuses the same confirmation; if insertion is refused
it writes the transcript to the clipboard first, and only if that also fails does
it keep the Insert action on screen. Long-press on the body copies (reusing
`a11y_copied_to_clipboard`), and an empty result falls back to the record row.

Because the record row shares the body slot, the Ready card's actions are Insert,
long-press copy and the chevron strip (Cancel/close): a new session starts from
the pill once the card is closed. That is deliberate — the alternative was
showing the record row *and* the transcript at once, which is the double growth
this phase removed.

## 8. Accessibility

- `floating_status_text` is the polite live region, so each state change
  (Listening, Transcribing, Ready) is announced once, and so is the
  `✓ Inserted` confirmation. The body text is deliberately **not** a live region:
  partials arrive ~20×/s and a polite region would announce every one.
  **Landed:** when a result is kept on screen for Insert, `deliverFinalText()`
  announces the transcript once with `announceForAccessibility`, so a screen
  reader hears the text and not only "Ready".
- Every interactive target ≥ 48 dp × 48 dp, including the chevron/close affordance.
  **Landed:** the record row is a 48 dp line and the Insert button carries
  `android:minHeight="48dp"` (the M3 button is 40 dp by spec).
- Status changes carry text or content descriptions, never color alone.
- Motion is skipped under touch exploration; no information is carried only by an
  animation.
- New strings land in all 8 `values*/strings.xml` locales (base + ES, DE, FR, IT,
  PT, RU, ZH); `scripts/check_translations.py` must stay green.

## 9. Constraints and invariants

- Single process: no `android:process`, no second overlay window, no new service.
- `ThemePrefs.wrapForNight` + `DynamicColors.wrapContextIfAvailable` before any
  inflated overlay view; `reapplyTheme()` keeps saving/restoring state.
- No new permissions and no new dependencies; background blur only via
  `WindowManager.LayoutParams.setBlurBehindRadius` guarded by
  `isCrossWindowBlurEnabled()` (API 31+), with the scrim fallback.
- Position persistence stays out of `SharedPreferences` (marker file, as today).
- Overlay callbacks stay O(1) and non-blocking; no credential or disk I/O on the
  UI thread.
- `R8` full mode: keep `FloatingOverlayService` and any new view class reachable
  (manifest declaration or existing keep rules).

## 10. Phases and file map

- **Phase A — surface.** New `res/drawable/bg_dictation_pill.xml`,
  `bg_dictation_card.xml`, `bg_status_dot.xml` and `ic_chevron_down.xml`, new
  `WaveformView`, reworked `overlay_floating_dictation.xml` with the collapsed
  waveform pill (§12.1) and the action chevron (§12.3), and geometry in
  `FloatingOverlayService` (`expandPanel`, `collapsePanel`, `resizeWindow`,
  `measurePanelHeight`, `measureBubbleWidth`, `loadBubblePosition`,
  `applyDockedAppearance`, `applyUndockedAppearance`, `applyOverlayIconTints`,
  `reapplyTheme`). The partial box and the 132 dp record area deliberately stay
  for Phase B, so Phase A changes the surface and not the text flow.
  **Landed:** pill, card surface, chevron strip, capped width and pill-aware
  position/drag bounds; the card stays opaque until Phase D.
- **Phase B — live text.** Body-rendered partials (`onPartialText`,
  `clearPartialText`), content-driven height, bottom pinning, partial → final
  swap (`deliverFinalText`).
  **Landed:** `showBodyText()` / `resizeBodyToText()` cap the body at
  `MAX_BODY_LINES` from the text's own laid-out lines (a `ScrollView` ignores
  `android:maxHeight`), the newest words stay pinned with
  `fullScroll(FOCUS_DOWN)`, `deliverFinalText()` renders the final text in the
  same body instead of emptying it, and the body is cleared on collapse and at
  the start of a session.
- **Phase C — handoff.** `✓ Inserted` state, Insert/copy fallbacks, error and
  empty states, inactivity timers preserved, and the 132 dp record area folded
  into the card body (it is the body region until the first word arrives).
- **Phase D — parity and polish.** Cross-window blur behind the scrim gate
  (§12.2), shared drawables/strings with `ime_layout.xml` (no IME rewrite),
  dark/night, TalkBack pass, device smoke test.
  **Landed:** `applyWindowBlur()` sets `setBlurBehindRadius(24 dp)` +
  `FLAG_BLUR_BEHIND` with `setBlurAutoUpdate(false)` only while the card is
  expanded and `isCrossWindowBlurEnabled()` is true, and `applyCardSurfaceAlpha()`
  drives the card drawable's alpha (184 with blur, 224 for the ~88 % scrim, 255
  for the pill). TalkBack: motion skipped under touch exploration, the final
  transcript announced once, 48 dp Insert target. Shared tokens: `ime_layout.xml`
  takes `bg_dictation_card` for its transcript window, and the duplicate
  `floating_ai_fix_toggle`, `floating_action_cancel` and
  `floating_status_listening` keys were removed in favour of `ime_ai_fix_toggle`,
  `action_cancel` and `ime_listening` (the overlay now says exactly what the
  keyboard says in every locale). **Remaining:** the dark/night visual check and
  the device smoke test.

**Landed with Phase B:** the resting state is the compact pill (§12.5), not the
14 dp edge handle. `INACTIVITY_REST_DELAY_MS` (2.5 s) now shrinks the pill in
place at the nearest edge (`RESTING_PILL_WIDTH_DP` = 56, icon only, full alpha)
and the timer is restarted from every idle path — the end of the edge snap, a
collapse and the end of a session — so the pill settles on its own instead of
only while dragging. The width change is a single relayout: animating the window
width would mean a `WindowManager` relayout per frame.

Still open for a device pass: the resting pill's hit area against gesture
navigation (it sits in the same edge strip the old handle did) and whether 2.5 s
is the right delay before the shrink.

Version bookkeeping landed: `app/build.gradle.kts` → `versionCode 56`,
`versionName = "1.0.5"`; `CHANGELOG.md` `## [1.0.5]` section; `AGENTS.md` version
line; `RELEASE_NOTES.md` rewritten for v1.0.5 under its 125–250 word rule.
Nothing is tagged or published — `android_release.yml` still only publishes from
a `vX.Y.Z` tag, and its manual dispatch defaults to `validation_only: true`.

## 11. Verification

This host is aarch64 Termux, so no Gradle or Cargo locally (`AGENTS.md` §3).
The loop is:

1. Lightweight gates: `scripts/check_translations.py`,
   `scripts/check_license_docs.py`, `scripts/check_release_workflow.py`,
   `scripts/check_repo_hygiene.py`, `scripts/check_jni_parity.py`.
2. Push to `feat/**`; `.github/workflows/debug_telegram.yml` runs the gates and
   `assembleDebug`, then delivers the debug APK to Telegram. Debug builds ship
   **without** the GGUF, so local LLM post-processing needs a manually imported
   model in `filesDir()/llm_models/`.
3. Device checklist: collapsed position and edge snap, the shrink to the resting
   pill 2.5 s after a drag, a collapse or a finished session (and the full pill
   coming back when it is tapped or dragged), expand/collapse, the record row as
   the body before the first word (and after a cancel or an empty result), live
   partials growing 1→6 lines and then scrolling, the card keeping one height
   with the keyboard open and closed, `✓ Inserted` before the collapse,
   auto-paste into Chrome/WhatsApp/Telegram, Insert and long-press copy when
   accessibility is off, the card over blur with cross-window blur on **and**
   with it turned off (accessibility settings / battery saver) to confirm the
   scrim fallback, dark/light, TalkBack (final transcript announced once, no
   motion while touch exploration is on), Voice Edit mode, long-press stop.
5. Keyboard parity: open the voice keyboard and confirm its transcript window
   reads as the same surface as the floating card (it now shares the 28 dp card
   drawable inside the same fixed 56 dp band), and that AI Fix, Cancel and
   "Listening…" are worded identically on both surfaces in every locale.
4. Frame cost during dictation: `adb shell dumpsys gfxinfo com.marodriguezd.auratranscribe`
   (debug build), plus a visual check that the card growth does not jump the
   window each frame.

## 12. Decisions (locked 2026-12-03)

1. **Collapsed shape: horizontal waveform pill.** The 64 dp circle is the
   chunky element the redesign exists to remove, and a pill reads as a dictation
   bar rather than a floating button. Consequences: new
   `res/drawable/bg_dictation_pill.xml`, a width-aware drag clamp and edge snap
   in `FloatingOverlayService` (the current `mBubbleX` clamp assumes a square
   bubble), `MicLevelView` reused behind the pill at 48 dp height, and the saved
   `floating_bubble_pos` marker re-read as the pill's left/top instead of a
   center. Phase A.
2. **Background: cross-window blur on API 31+, scrim fallback.** The blurred
   card is the visual quality being chased, and it degrades cleanly: guard with
   `WindowManager.isCrossWindowBlurEnabled()`, apply
   `setBlurBehindRadius(24 dp)` + `FLAG_BLUR_BEHIND`, keep
   `setBlurAutoUpdate(false)` at rest, and fall back to the ~88 % scrim when blur
   is unsupported, disabled by the user or unavailable. Deliberately delivered in
   **Phase D**, so Phase A ships the scrim and the surface is validated on device
   before blur is layered on. Landed in Phase D: the blur is only requested while
   the card is expanded, and the fallback is the same drawable at 224/255 alpha.
3. **Hidden chrome: chevron in the top row.** Long-press is already the
   "stop the overlay" affordance on the bubble and has no discoverable affordance
   for TalkBack, so a 48 dp chevron with a content description is the only option
   that stays both clean and reachable. It expands a compact strip holding AI Fix,
   Cancel and the close action, rotating 0° → 180° over 200 ms. Long-press inside
   the card body stays copy-to-clipboard in the Ready state. Phase A.
4. **Record area: folded into the card body, not a block under it.** The 132 dp
   area with the 84 dp circle was a second growth source: the card grew for the
   transcript and again for the mic, and the IME branch hid the block and
   re-anchored the window, so the card changed height with the keyboard too.
   The body is now one region with two contents — transcript or a 48 dp record
   row (mic button + hint) — and only one is visible at a time. The whole row is
   the tap target, the pulse stays on the record circle, and the header waveform
   carries the mic level that the 132 dp `MicLevelView` used to show. Phase C.
5. **Resting state: a compact pill, not an edge handle.** The 14 dp handle left
   a 14 dp-wide target against the bezel, dimmed to 80 % alpha, and the full pill
   never came back on its own; resting as the same pill shrunk (56 dp wide, 48 dp
   tall, icon only, full alpha, flush to the edge) keeps a real target and still
   gets the control out of the way. Consequences: `RESTING_PILL_WIDTH_DP`,
   `calculateRestingX()` and the compact `applyRestingAppearance()`, the
   `bg_docked_pill_left/right` drawables deleted, and the idle timer restarted
   from the edge snap, the collapse and the end of a session. Phase B.

## 13. Out of scope

- Rewriting `ime_layout.xml` / `RustInputMethodService` beyond shared drawables
  and strings.
- Cloud post-processing changes, new models, new permissions, or new dependencies.
- Any change to the JNI surface, the ASR pipeline, or `crates/aura-llm`.
