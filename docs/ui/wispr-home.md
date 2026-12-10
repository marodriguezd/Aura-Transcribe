# Wispr-style home — `feat/wispr-home`

> Branch: `feat/wispr-home`, from `main` `bdfa3b1` (worktree
> `~/workspace/Aura-wispr-home`). Local only: nothing pushed, no PR, no tag.
> Reference: the 9 Wispr Flow photos (`~/workspace/user/files/1000007006_0`
> … `1000007003_8`) — **adapted, not copied**. Wispr Flow blocks screenshots
> (they come out black), so the photos are shots of the phone itself.

## 1. What the reference shows (and what was taken from it)

- **Home:** a stats card ("1.784 words spoken so far"), a "Start
  dictating!" card ("Open any app → any text box → tap Flow Bubble →
  speak"), and a "Today" list of dictated texts with their time.
- **Account drawer / weekly limit / upsell** ("You're approaching your
  weekly free limit", "Get unlimited words", account with email): **not
  copied**. Aura is 100% offline and free — there is no account, no limit
  and no upsell to show.
- **Bottom tabs** (Home / Dictionary / Style / Snippets) and the Style
  screen (Personal / Work / Email / Other) belong to the
  `feat/wispr-dictionary-style` branch, not this one.
- **Floating bubble** (resting pill, `[X] · waveform · [✓]` while
  recording, `[X] · waveform · spinner` while transcribing) belongs to the
  `feat/wispr-bubble` branch, not this one.

## 2. What this branch does

The home was a settings screen: voice, floating bubble, subtitles,
models, post-processing, custom words, audio input, appearance, IME and
settings, one card after another. It is now reorganised, without losing
any existing action:

1. **Stats card** (top): total words dictated, computed from the real
   history (`DictationHistory.totalWords`), locale-grouped
   (`NumberFormat.getIntegerInstance()` — "1.784" in ES, "1,784" in EN),
   plus a detail line "%1$d dictations · %2$d today". A fresh install
   honestly shows 0 words and 0 dictations; nothing is invented.
2. **"Start dictating!" card**: title + the four steps in Aura wording
   ("Open any app → tap a text field → tap the bubble → speak") +
   a "Show the bubble" button. The button only flips the existing
   floating-bubble switch (`switch_floating_mode.setChecked(true)`), so
   the overlay / mic permission flow runs exactly as before.
3. **"Today" card**: the dictations of the current local day, newest
   first, each with its text (max 3 lines, ellipsised) and its time
   (`DateFormat.getTimeFormat`). Tap a row to copy its text to the
   clipboard (reuses `a11y_copied_to_clipboard`). Empty state is honest:
   "Nothing dictated yet. Tap the bubble and speak — your words will
   show up here." A "Clear history" text button deletes the history file.
4. **Everything else unchanged below**: voice, floating bubble,
   subtitles, models, post-processing, custom words, audio input,
   appearance, IME and settings keep their cards, ids and behaviour in
   the same order.

## 3. History store — `DictationHistory.java` (new)

- One marker-style file, `filesDir()/dictation_history`, written
  atomically through `MarkerFileHelper` (unique temp + fsync + atomic
  rename), like every other plain marker. No SharedPreferences, no new
  database, no new permissions.
- Format: one line per entry, newest first,
  `<epochMillis>\t<base64(UTF-8 text)>`. Base64 keeps tabs/newlines inside
  a dictation from breaking the line format; malformed lines are skipped
  on load instead of failing the whole history.
- Caps: 50 entries, 2000 characters per text. The file stays small enough
  to rewrite whole on every dictation.
- Recording runs on a short-lived `dictation-history` thread, so the
  overlay callback stays O(1) and no disk I/O happens on the UI thread.
  Loading in `MainActivity` runs on a `dictation-history-load` thread and
  renders on the UI thread (StrictMode, `AGENTS.md` §7).
- **Single hook** in `FloatingOverlayService.deliverFinalText`, first
  statement: `DictationHistory.record(getApplicationContext(), text);`
  (plus a 3-line comment). Nothing else in that file changed.
- Known gap: only the floating overlay feeds the history. The IME voice
  keyboard, the voice popup (`RecognizeActivity`) and file transcription
  do not record yet — their final texts go through other paths and wiring
  them is a follow-up, not part of this branch.
- Privacy note: the history is the app's own dictation result stored
  locally on the device, never transmitted. The accessibility disclosure
  ("does not collect or store whatever is in the field") still holds: the
  accessibility service itself stores nothing; the recorded text is the
  transcript the overlay already produced.

## 4. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/DictationHistory.java` | **New.** Store + pure logic (`load`, `record`, `countWords`, `totalWords`, `today`). |
| `app/src/main/java/com/marodriguezd/auratranscribe/MainActivity.java` | `bindHomeHistory` / `refreshHistory` / `renderHistory` / `copyDictation` / `clearHistory`; called from `onCreate` and `onResume`. No existing method changed behaviour. |
| `app/src/main/res/layout/activity_main.xml` | Three new cards inserted after `welcome_subtitle`; all existing cards untouched below. |
| `app/src/main/res/layout/item_dictation.xml` | **New.** One Today row (text + time, 48 dp min height, tap to copy). |
| `app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java` | One hook line in `deliverFinalText` (+ comment). |
| `app/src/main/res/values*/strings.xml` (8 locales) | 9 new keys (`home_stats_words`, `home_stats_spoken_so_far`, `home_stats_detail`, `home_start_title`, `home_start_steps`, `home_start_button`, `home_today_title`, `home_history_empty`, `home_history_clear`). |
| `docs/ui/wispr-home.md` | This document. |

Not touched, as instructed: `progress.md`, `AGENTS.md`, `CHANGELOG.md`,
`RELEASE_NOTES.md`, any IME file, any other branch's files.

## 5. Conventions respected

Java 17, no Kotlin/Compose; XML + Material 3 DayNight; colours only
`?attr/color*` (no hex literals); 48 dp minimum touch targets
(`min_touch_target` on the clear button, 48 dp rows); 8 locales with
`check_translations.py` green; single process (no `android:process`);
no JNI changes; IME frozen.

## 6. Verification (local, light gates only)

- `python3 scripts/check_translations.py` — **PASS** (all 7 locales
  complete; the warnings listed are pre-existing untranslated copies of
  English for `debug_model_http_error` / `models_backend_cpu` /
  `pp_prompt_formal_name`, not from this branch).
- `python3 scripts/check_*.py` — **6/6 PASS** (`check_jni_parity` 37/37,
  `check_license_docs`, `check_release_notes` 186 words,
  `check_release_workflow`, `check_repo_hygiene`, `check_translations`).
- `python3 scripts/test_*.py` — **10/10 files OK** (23 + 29 + 8 + 18 +
  20 + 15 + 7 + 17 unit tests plus the telegram/signing suites).
- XML well-formedness (`xml.etree`) for both layouts and all 8
  `strings.xml` — **OK**; Java brace/paren balance for the three touched
  `.java` files — **OK**.
- History line-format design check (Python port of the
  epoch + tab + Base64 format): round-trip with embedded newline/tab,
  malformed-line skipping, word counting — **OK**.
- **Not run locally:** `cargo fmt --check` (no `cargo` in this
  environment; no Rust file changed, so nothing to format), `./gradlew`,
  `cargo build/check/test`, `cargo ndk` — all forbidden on this host
  (`AGENTS.md` §3). Real compilation, unit tests and lint go through CI
  once the branch is pushed.
- **No pure JUnit test added for `DictationHistory` in this branch:**
  no `javac`/`java` exists in this environment, so a test could not be
  run locally to prove it green. Adding `DictationHistoryTest.java`
  (round-trip, cap at 50, malformed lines, `today`/`totalWords`) is the
  first follow-up before or right after pushing; CI runs the JVM tests.

## 7. Device smoke checklist (A059, `adb -s 127.0.0.1:5555`)

Pending — needs the CI debug APK installed on the device:

- [ ] Fresh install: home shows 0 words, 0 dictations, and the honest
      empty state under Today (no invented figures).
- [ ] "Show the bubble" with overlay permission off → permission flow;
      with it on → the bubble appears (same as flipping the switch).
- [ ] Dictate via the bubble in any app → back in Aura home, the stats
      count grows by the dictated words and the text appears under Today
      with the right time.
- [ ] Tap a Today row → text on the clipboard, snackbar "Copied to
      clipboard".
- [ ] "Clear history" → stats back to 0, empty state returns.
- [ ] Kill and reopen the app → history and stats survive (file in
      `filesDir()`).
- [ ] Rotate / dark theme / ES locale: stats group as "1.784", cards keep
      their layout, no clipped text.
- [ ] TalkBack: stats, steps, Today rows and Clear are announced; no
      motion-only information.

## 8. Pending (not done in this branch)

- CI build + JVM unit tests once pushed (see §6).
- `DictationHistoryTest.java` (see §6).
- Device smoke on A059 (§7).
- Feed the history from the IME, the voice popup and file transcription.
- Merge-time bookkeeping (`progress.md`, `CHANGELOG.md`,
  `RELEASE_NOTES.md`, version bump) happens at merge, not here.
