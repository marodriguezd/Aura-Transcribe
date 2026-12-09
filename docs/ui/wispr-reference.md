# Wispr Flow visual reference — UI/UX specification for Aura Transcribe

> Status: **reference / specification only — no code in this branch.**
> Branch: `feat/wispr-reference`, from `main` `bdfa3b1` (v1.0.9, `versionCode 60`).
> Audience: the three implementation branches that work from this document —
> `feat/wispr-home` (Home: statistics + Today history),
> `feat/wispr-bubble` (floating bubble: honest non-streaming + streaming card/pill),
> `feat/wispr-dictionary-style` (Dictionary + Style).
> This file is the **single shared reference**. If a branch disagrees with it,
> the branch updates this file first (in its own commit) and says why — no
> silent drift.

## 0. What this document is — and is not

- **It is** a written record of what Wispr Flow looks like in the nine
  reference photos supplied by the user, plus which patterns Aura adopts,
  which it deliberately does not copy, and the acceptance bar for each branch.
- **It is not** a pixel-by-pixel copy, a design asset, or a licence to reuse
  Wispr Flow's artwork, copy, branding, colours or screenshots. Aura keeps its
  own name, its own Material 3 DayNight theme, its own strings (8 locales),
  and its own architecture (`AGENTS.md` §1–§7). Adapt the *patterns*; do not
  clone the *surface*.
- **Provenance note — read first.** Wispr Flow blocks screenshots
  (`FLAG_SECURE`-style behaviour: a system capture comes out black), so the
  user photographed the phone screen with another device. The nine files in
  `~/workspace/user/files/` (`1000007006_0_iy9u.jpg` … `1000007003_8_1jnn.png`,
  suffixes `_0`–`_8`) are therefore **photos of a phone, taken by the user, as
  a legitimate visual reference** — not screenshots, not material extracted
  from the app, and not to be reproduced, redistributed or traced pixel by
  pixel. Where a photo is unreadable (blacked-out areas, glare, blur) this
  document says so instead of guessing. Do not "fill in" unreadable regions
  from memory or from the web.

## 1. Photo inventory

| # | File | Subject (as labelled by the user) |
|---|---|---|
| 0 | `1000007006_0_iy9u.jpg` | Account / side-menu drawer |
| 1 | `1000007009_1_cigj.jpg` | Home — "Start dictating!" onboarding card |
| 2 | `1000007007_2_eiem.jpg` | Home — statistics card + "Today" history |
| 3 | `1000007008_3_2isq.jpg` | Dictionary — empty state |
| 4 | `1000007005_4_aymv.jpg` | Style — Personal / Work / Email / Other, "Formal." example |
| 5 | `1000007010_5_4pgo.jpg` | Style — duplicate of #4, no new information |
| 6 | `1000007001_6_ocqj.png` | App drawer + on-screen keyboard, resting bubble at the right edge |
| 7 | `1000007002_7_sxj3.png` | Bubble recording: `[X] · waveform · [✓]` capsule |
| 8 | `1000007003_8_1jnn.png` | Bubble processing: text already in the field, `[X] · waveform · spinner` |

Photos #0–#5 are photos of the phone (15:27–15:28, light theme). Photos #6–#8
are direct captures of the overlay over the app drawer / keyboard (dark theme);
the floating bubble itself is capturable even though the Wispr Flow app screens
are not — that is why the bubble states are the sharpest part of the reference.

Common chrome across #0–#5 (light theme): a pale lavender-grey background,
rounded white cards, a centred "Wispr Flow" wordmark with a small waveform
glyph, a hamburger menu top-left, and a bottom navigation bar with four tabs —
**Home, Dictionary, Style, Snippets** — the active tab filled/highlighted.
The wordmark, the exact lavender tint, the serif display type and the four-tab
bar are Wispr Flow's own identity: **do not reproduce them**. What Aura takes
from the chrome is the *structure* (one home, one dictionary, one style
surface, one bottom bar), not the look.

## 2. Photo by photo — what is actually visible

### 2.1 Photo #0 — account / side-menu drawer

- A left drawer slides over Home. Top: a large rounded card holding a purple
  circle avatar with the initials "MÁ", the account holder's full name and
  email address underneath. (The name and email are the user's own account
  details; they are **not** reproduced in this document and must never be
  committed to the repo.)
- Below it, a usage line: "You're approaching your weekly free limit", with a
  thin progress bar, mostly purple-filled.
- A large empty middle area, then at the bottom: "Report an issue",
  "Share feedback", a divider, "Settings", "Account", and a full-width purple
  button "Get unlimited words".
- Behind the drawer, Home is dimmed; the "Snippets" tab and part of a card
  ("…speak") are just visible.

**For Aura:** the drawer *pattern* (account header + feedback/settings entries)
is the only thing of interest, and even that is **not** adopted as drawn —
see §3.2. Aura has no account, no cloud sync and no feedback channel to a
vendor; a settings entry point already exists in `MainActivity`.

### 2.2 Photo #1 — Home, "Start dictating!"

- Header: hamburger + "Wispr Flow" wordmark.
- Top card (dismissible, "X" top-right): "You're approaching your weekly free
  limit" (bold, centred), a purple progress bar, "Flow will slow down once
  you reach your limit.", and a full-width purple button "Get unlimited
  words". This is the upsell card — **not adopted** (§3.2).
- Second card (dismissible, "X" top-right): a large serif headline
  **"Start dictating!"**, the instruction
  **"Open any app → any text box → tap Flow Bubble → speak"**, and an
  illustration of a chat ("Mom") with a magnified bubble reading
  "Mom, I'm literally just talking to my phone and it's turning my voice
  into text. This actually works! I can't believe how easy this is."
  overlaid with "Your text!". Parts of the illustration render black in the
  photo (screenshot blocking inside the artwork); the headline, the
  instruction line and the magnified bubble text above are legible.
- Below the card, a three-dot page indicator (carousel). Bottom bar:
  Home / Dictionary / Style / Snippets.

**For Aura:** the *onboarding card pattern* is adopted — one dismissible card
that teaches the gesture in a single sentence ("open any app → any text box →
tap the bubble → speak", in Aura's own words and locales) and then gets out of
the way. The upsell card above it is not.

### 2.3 Photo #2 — Home, statistics card + "Today"

- Header: hamburger + "Wispr Flow" wordmark.
- Directly under the header a black rounded rectangle with a thin white
  pill outline: **unreadable in the photo** — consistent with the
  screenshot-blocking noted in §0. Do not infer its content; the carousel
  dots below it (three dots) show it is one page of a horizontal carousel.
- Statistics card (white, rounded): a large green serif figure
  **"1.784 words"**, then **"spoken so far"** (bold) and
  **"You've written 17 elevator pitchs!"** — "pitchs" is Wispr Flow's own
  typo, quoted verbatim here; Aura must not copy the typo. Four dots below
  the card (carousel position).
- Section header **"Today"**, then history cards, one per dictation, each with
  the full transcribed text, a timestamp and a "⋮" overflow menu:
  - 3:03 p. m. — "Acaba, no sé. Ha petado algo. Empezó como a utilizar,
    vale. Se ha bugueado y eso que te he mandado era un prompt, no un
    shell, perdona."
  - 2:58 p. m. — "De hecho, ¡qué cojones! Si ya está todo, mergeémoslo
    todo en `main` y eliminamos las ramas adyacentes, que únicamente esté
    `main` al día. Porque lo que hacemos es: apartamos a una rama para ir
    probando que todo funciona y, aunque sea sobre el papel, luego vamos a
    `main`. Porque, como de momento la única release que hay es la 1.0.4,
    nos da un poquito igual experimental porque esto es algo nuestro."
  - A third card starts below ("Bueno no, nada. Según tú me has dicho, se
    está…") and is cut off by the bottom bar.
- Bottom bar: Home (active) / Dictionary / Style / Snippets.

**For Aura:** this is the core of `feat/wispr-home` — one statistics card
(words spoken, plus a human second line) above a "Today" list of full
dictation texts with time and overflow menu. Note the two facts that matter
for implementation: the history shows the *transcribed text itself*, not a
title; and the entries are the user's own dictations, stored on the device.
Aura has **no dictation-history store today** (only `CaptionSegmentBuffer`
for live subtitles) — the Home branch owns that decision (§6).

### 2.4 Photo #3 — Dictionary, empty state

- Header: hamburger + "Wispr Flow" wordmark.
- A search field, rounded, with a magnifier icon and placeholder "Search".
- The rest of the screen is empty except for centred grey text:
  **"Your dictionary words show up here."**
- A dark circular "+" floating action button sits bottom-right, above the
  bottom bar. Bottom bar: Dictionary (active) / Style / Snippets (Home is
  off-screen left, covered by the photographer's thumb).

**For Aura:** the pattern is search-first + honest empty state + "+" to add.
Aura's equivalent is `CustomWordsActivity` (phonetic correction dictionary,
`corrector.rs`: ES+EN seseo/yeísmo, `ñ`→`ny`, diacritics folding). The branch
must keep that engine and its behaviour; only the *surface* follows this
reference: search field on top, empty-state sentence in the middle, "+" to
add a word. Do not invent a cloud dictionary or a "sync" affordance.

### 2.5 Photos #4 and #5 — Style

- A segmented control with four contexts: **Personal / Work / Email / Other**
  (Personal selected, grey-filled). Under it a row of four messenger icons
  (Messages, Messenger, WhatsApp, Telegram) and the line
  **"This style applies in consumer messengers"**.
- One style card: title **"Formal."**, subtitle **"Caps + Punctuation"**, a
  ">" chevron on the right, and inside it a preview bubble (purple "J"
  avatar): **"Hey, are you free for lunch tomorrow? Let's do 12 if that
  works for you."**
- Footer, small centred text: **"Styles currently apply in English only"**.
- Bottom bar: Style (active). Photo #5 is the same screen reframed
  (slightly blurrier, same texts); it adds nothing and is recorded here only
  so no branch treats it as a second screen.

**For Aura:** the pattern is *style per context, with a live example*.
Aura's equivalent is the post-processing prompt profiles
(`PromptProfiles`, `PostProcessor`: built-in `formal`, `casual`,
`very casual` presets + user prompts in `filesDir()/pp_prompts/`). The branch
maps Wispr's four contexts onto Aura's own contexts and presets — it does not
import Wispr's context names or its "Formal." copy blindly — and every style
card shows a real before/after-style example, as here. The footer is a
warning Aura must do *better* than: see §3.2 (no silent English-only).

### 2.6 Photo #6 — resting bubble over the app drawer

- App drawer ("Buscar aplicaciones" search; "Muse — Instalado recientemente",
  "Vinted — Instalado recientemente") over an astronaut wallpaper, with a
  dark on-screen keyboard open at the bottom.
- At the right edge, mid-screen, the **resting bubble**: a small light-grey
  rounded square showing only dark vertical waveform bars. No mic icon, no
  text, no label. It sits flush to the edge, clearly a collapsed pill, not a
  button.

**For Aura:** this is the state Aura already reached in 1.0.9/1.0.10
(progress.md §2.E: resting pill shows only the animated wave, no mic icon;
`WaveformEnvelope.idleTarget`, ~20 fps breathing). The reference confirms the
target: the resting pill is a *waveform*, not a mic. The keyboard below is
the device keyboard in the photo, not part of the reference.

### 2.7 Photo #7 — bubble recording: `[X] · waveform · [✓]`

- Same drawer/keyboard scene. Top-right corner: a green pill with a mic icon
  (the system's / app's live-recording indicator — not part of the bubble).
- Mid-screen right, the **recording capsule**, three elements in a row:
  a light-grey circle with a dark **X**, a central lavender pill with dark
  animated **waveform bars**, and a purple circle with a white **✓**.
  The capsule floats over the wallpaper; the keyboard stays usable below it.

**For Aura:** this is the capsule Aura already builds in 1.0.8/1.0.9
(`OverlayPillPolicy.showsCancel` / `showsConfirm`: `[X]` left, waveform
centre, `[✓]` right, 48 dp borderless actions, `clampPillToScreen()`).
The reference confirms the target geometry and the meaning of each end:
**X = cancel/discard the session, ✓ = stop and submit**. The green
mic pill at the top is *not* part of the capsule and is not adopted.

### 2.8 Photo #8 — bubble processing: text in the field, `[X] · waveform · spinner`

- Same scene. The drawer search field now contains the transcribed text
  **"Monnonguito Ramírez Pérez |"** (cursor at the end) — the dictation has
  already landed in the field.
- The capsule is still on screen, but its right element is now a **spinner**
  (circular loading indicator in a light-grey circle) instead of the ✓:
  `[X]` · faint waveform · spinner. The waveform is dimmed/idle while the
  spinner turns.

**For Aura:** this is the honest *processing* state, and it is the single
most important frame for `feat/wispr-bubble`: the text can already be visible
in the target field while the capsule still shows "working". Aura's
1.0.7 `OverlayPillPolicy.glyph` already derives exactly this — spinner while
`mResultPending` — and the branch must keep it: **never show a ✓ while the
result is still in flight, and never show fake partial text while a
non-streaming model is still processing** (§4).

## 3. What Aura adopts — and what it does not copy

### 3.1 ADOPTED (patterns, in Aura's own implementation)

| # | Pattern (from the photos) | Aura home |
|---|---|---|
| A1 | Statistics card: one big figure + one human second line (§2.3) | Home branch. Figure = words dictated; second line derived from the same local history (e.g. sessions today). No invented milestones. |
| A2 | "Start dictating!" onboarding card: one sentence teaching the gesture (§2.2) | Home branch. Dismissible, shown until dismissed, Aura wording, all 8 locales. |
| A3 | "Today" history: full transcribed text + time + overflow menu (§2.3) | Home branch. Local-only store, deletable entries (§6). |
| A4 | Dictionary: search on top, honest empty state, "+" to add (§2.4) | Dictionary+Style branch, over `CustomWordsActivity` / `corrector.rs`. |
| A5 | Style per context with a live example sentence (§2.5) | Dictionary+Style branch, over `PromptProfiles` / `PostProcessor` presets. Contexts are Aura's own; the example is real. |
| A6 | Resting pill = waveform only, no mic icon (§2.6) | Already in 1.0.9/1.0.10; bubble branch keeps it. |
| A7 | Recording capsule `[X] · waveform · [✓]` (§2.7) | Already in 1.0.8/1.0.9; bubble branch keeps it. |
| A8 | Processing = spinner in the capsule's right slot (§2.8) | Already in 1.0.7 (`OverlayPillPolicy.glyph` → `BUSY`); bubble branch keeps it and extends the matrix (§4). |
| A9 | Bottom navigation Home / Dictionary / Style (+ Snippets as a later decision, §6) | Home branch owns the bar; Snippets is **not** built in this wave unless the branch justifies it in this file first. |
| A10 | Transcript is the UI: text readable and selectable, body never stops a session (§2.7–2.8; overlay-1.0.7 §3.6) | Bubble branch keeps: header stop button is the single stop surface; no tap-to-stop on the body. |

### 3.2 NOT COPIED (hard exclusions — a branch that adds any of these fails review)

| # | Wispr Flow element | Why Aura does not copy it |
|---|---|---|
| N1 | Weekly free limit, "You're approaching your weekly free limit", progress bar, "Flow will slow down once you reach your limit." | Aura is **100% offline and free**: there is no account, no quota, no server to slow anything down. No limit UI, no limit strings, no limit counters. |
| N2 | "Get unlimited words" button / upsell card (photos #0, #1) | No purchase, no subscription, no paywall in any form. |
| N3 | Account menu: avatar + name + email, "Account", "Report an issue", "Share feedback" (photo #0) | Aura has no account and no vendor feedback channel. Settings stay in `MainActivity`; do not add an account screen. |
| N4 | "Styles currently apply in English only" as a small footer | Aura ships 8 UI locales and ES+EN phonetic correction as a core feature. If a style genuinely only works in one language, that must be a **visible, explicit** notice at the point of use (not a footnote) — and the branch must say so here first. Silent English-only is a regression. |
| N5 | Anything that implies a cloud: sync, backup, account, remote processing | Aura's ASR is on-device (`transcribe-cpp`, GGUF in `filesDir()/models/`); post-processing is off by default and its cloud path is the user's own key. No new network feature, no analytics, no telemetry. |
| N6 | Wispr Flow branding, wordmark, lavender/purple palette, serif display type, "elevator pitch" gamification ("You've written 17 elevator pitchs!") | Aura keeps M3 DayNight + `DynamicColors` and its own copy. Statistics copy is Aura's own, in all 8 locales, without copied typos. |
| N7 | Screenshot-blocking as a feature | Aura does not add `FLAG_SECURE` to hide its UI. The blocking is only noted here as the *provenance* of the photos (§0). |

## 4. Bubble state matrix (normative for `feat/wispr-bubble`)

Aura has two model families with genuinely different capabilities, and the
bubble must never pretend otherwise. The first-run chooser (1.0.10,
`dialog_model_choice.xml`) already explains them: **Nemotron 3.5 Q4_K_M**
streams live, **Parakeet V3 Q4_K_M** does not. The matrix below is the rule
the bubble branch implements; it extends `OverlayPillPolicy` and the 1.0.5 /
1.0.7 specs (`docs/ui/overlay-1.0.5.md`, `docs/ui/overlay-1.0.7.md`), which
stay authoritative for the mechanics (glyph derivation, tap dispatch,
snooze, caret anchor, 5-minute cap, header stop button).

### 4.1 Non-streaming model (e.g. Parakeet V3) — honest states only

| State | Pill / capsule | Card | Text shown |
|---|---|---|---|
| Resting | Waveform only (§2.6) | Closed | — |
| Recording | `[X] · waveform (live mic level) · [✓]` (§2.7) | Closed, or open on the record row | No transcript text. **No fake partials**: do not animate invented words, do not show a "transcribing…" transcript. The waveform is the only live feedback. |
| Processing (after ✓ / stop / auto-stop / 5-min cap) | `[X] · waveform (dimmed) · spinner` (§2.8) | Open on spinner + Cancel | No transcript text yet. The result is in flight; a tap on the pill opens the card on the spinner, never starts a new session (`startRecordingSession` refuses over `mResultPending`, 1.0.7). |
| Ready — inserted | Check glyph on the pill for `PILL_CONFIRM_HOLD_MS` (§4.4 of AGENTS.md), then resting pill | `✓ Inserted` (`floating_status_inserted`, all 8 locales) for 700 ms, fade 180 ms, collapse to saved position | Final text, then gone with the card. |
| Ready — clipboard (no Accessibility insert) | Paste glyph (`ic_content_paste`) while the transcript waits | Final text + Insert action; long-press copies | Final text only. Card says `floating_status_copied` only when the text really went to the clipboard (§4.4 of AGENTS.md: honest delivery). |
| Error / empty | Error glyph (`ic_error`) / return to record row | Error or empty state, no modal, no toast for empty | No invented text. |

### 4.2 Streaming model (e.g. Nemotron 3.5) — two user-chosen views

The user chooses the view; the choice is a setting (marker file, as
`AGENTS.md` §4.3 — not `SharedPreferences`), with a sensible default, and it
can be changed mid-session from the card. Both views show **real** partials
from `onPartialText` — never synthesised text.

| View | While streaming | Capsule / pill | Card |
|---|---|---|---|
| **Expanded card (default)** | Live partial text grows 1→6 lines in the card body, bottom-pinned, then internal scroll (overlay-1.0.5 §6) | Capsule is the card's header row: `[X]` / stop in the header (`updateStopButtonVisibility`, 1.0.7) | The transcript *is* the UI. Header stop button is the single stop surface; the body never stops on tap. |
| **Compact pill** | No text on screen while speaking — only the live waveform in the capsule | `[X] · waveform (live mic level) · [✓]`, exactly as §2.7 | Closed while recording; opens on stop/✓ to the processing spinner, then to the final text (§4.1 Ready rows). |

Switching rule: choosing "compact pill" never discards a transcript; choosing
"expanded card" mid-session shows the partials received so far. The 5-minute
cap (`DictationSessionLimit`) submits through `stopRecordingSession` in both
views, so text is never dropped.

### 4.3 States both models share (already implemented — do not regress)

- **Busy glyph precedence** (`OverlayPillPolicy.glyph`): `BUSY` > `MIC` >
  `PASTE` > `WARNING`; delivery confirmation owns the glyph for
  `PILL_CONFIRM_HOLD_MS`.
- **Warning glyph** (`ic_error`) when
  `FloatingDictationAccessibilityService` is not enabled, with the honest idle
  hint (`floating_hint_no_accessibility`).
- **Snooze**: 10 minutes (`OverlayPillPolicy.SNOOZE_MS`), returns by itself;
  never `stopSelf` to hide.
- **Caret anchor, scope, digital/password refusal, push-to-talk, session
  haptics** (`tickBubble` once per session end): unchanged from 1.0.7.
- **IME exclusion** (`AGENTS.md` §7): `RustInputMethodService.java`,
  `ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml` and the shared
  `bg_dictation_card.xml` are untouched. Floating-card refinements use a
  dedicated `@drawable/bg_floating_card.xml`.

## 5. Visual tokens (within Aura's stack — normative)

Aura's stack is Java 17 + XML layouts + Material Components 3 DayNight +
`DynamicColors` (`AGENTS.md` §7). The tokens below are the *translation* of
the reference into that stack; a branch that needs a token not listed here
adds it to this section first.

| Token | Rule |
|---|---|
| Theme | M3 DayNight + `DynamicColors`; wrap overlay contexts with `ThemePrefs.wrapForNight` + `DynamicColors.wrapContextIfAvailable` before inflating. |
| Colour | `?attr/color*` only (`colorSurfaceInverse` / `colorOnSurfaceInverse` for the collapsed pill, `colorPrimary` listening, `colorOnSurfaceVariant` idle/processing, `colorError` error). **No hex literals** except the documented overlay scrims / semantic status already in the codebase (overlay-1.0.5 §4: card drawable alpha 184 with blur, 224 scrim fallback, 255 pill; blur `setBlurBehindRadius(24 dp)` + `FLAG_BLUR_BEHIND`, API 31+ guarded). |
| Type | `?attr/textAppearance*` only. Transcript: `?attr/textAppearanceBodyLarge`, ~17 sp / 24 sp line height, 1→6 lines then internal scroll, bottom-pinned. Statistics figure: display style, not a copied serif — Aura's own type scale. |
| Touch targets | Minimum **48 dp × 48 dp**, never `android:minWidth/Height="0dp"`. Capsule actions (`[X]`, `[✓]`) are 48 dp borderless; header stop is 48 dp inside the spinner's header slot so the header never changes width. |
| Geometry | Collapsed pill 48 dp tall, wrap width (~120–168 dp); resting pill 56 dp wide, icon/waveform only, flush to the edge; expanded card `min(screenWidth − 32 dp, 420 dp)`, corner radius 24 dp collapsed / 28 dp expanded, card padding 12 dp (overlay-1.0.5 §4). `clampPillToScreen()` keeps the widened capsule inside the viewport. |
| Motion | Expand 220 ms M3 emphasized-decelerate, collapse 160 ms emphasized-accelerate, new line alpha + 4 dp translate 140 ms, inserted-confirmation hold 700 ms + fade 180 ms. One frame per UI batch; skip transforms under touch exploration (`AccessibilityManager.isTouchExplorationEnabled()`). Waveform: one `ValueAnimator`, ~20 fps idle breathing (`WaveformEnvelope.idleTarget`) — no animator per `onPartialText`. |
| Elevation | Flat while collapsed, M3 level 4 while expanded. |
| Status | Never colour-only: status dot (8 dp) + word, or glyph + content description (`floating_bubble_processing` / `_paste` / `_no_accessibility`, all 8 locales). |
| Strings | Every new string in all 8 `values*/strings.xml` locales (EN base, ES, DE, FR, IT, PT, RU, ZH); `scripts/check_translations.py` must stay green. Post-processing prompt strings stay single-XML-line with `\n` escapes (`pp_default_prompt`, `pp_style_*`). |
| Accessibility | Live region announces state changes and the final transcript once; the body is **not** a live region (partials ~20 Hz). TalkBack pass on device; no information carried only by animation. |

## 6. Open decisions (for the implementing branches to close in this file)

1. **History store (Home).** Aura has no dictation-history store. The Home
   branch decides the local store (file-based, on-device, no cloud), its
   retention (per-day grouping, "Today" + older days), and deletion (per-entry
   overflow menu + clear-all). It must not reuse `SharedPreferences` for
   settings and must not store audio. Record the decision here before
   implementing it.
2. **Statistics definition (Home).** "Words spoken" must be defined exactly
   (counted from stored dictation texts? sessions? all time vs. today?) and
   the second line must be derived from the same data — no invented
   milestones, no "elevator pitch" gamification.
3. **Snippets tab (Home).** Wispr Flow has a fourth tab, Snippets. It is
   **out of scope** for this wave; if a branch wants it, it justifies it here
   first (Aura's nearest equivalent would be saved prompt profiles /
   snippets, not a copy of Wispr's tab).
4. **Streaming view preference (Bubble).** Default = expanded card (§4.2);
   the setting's marker name and its default live in the bubble branch's
   commit, and this file records them.
5. **Style contexts (Dictionary+Style).** Map Wispr's Personal / Work /
   Email / Other onto Aura's contexts and `PromptProfiles` presets
   (`formal` / `casual` / `very casual` + user prompts). If a context has no
   Aura equivalent, the branch says so here instead of inventing one.

## 7. Acceptance checklists

### 7.0 Common to all three branches

- [ ] Only files in the branch's own scope; no changes to the IME files, to
  `bg_dictation_card.xml`, to JNI/Rust (`src/`, `crates/`), or to another
  branch's surface.
- [ ] Conventional imperative English commit message, no trailing period.
- [ ] `cargo fmt --all -- --check` + all `scripts/check_*.py` green
  (`check_translations.py`, `check_license_docs.py`,
  `check_release_workflow.py`, `check_repo_hygiene.py`,
  `check_jni_parity.py`, `check_release_notes.py`) + all
  `scripts/test_*.py` green — run locally on the Termux ARM64 host.
- [ ] **Never** `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` or
  `cargo test` on the Termux ARM64 host (`AGENTS.md` §3). Full builds, unit
  tests and lint run in GitHub Actions; a run is green only when both
  `🛡️ Verification & Gauntlet Tests` and `🚀 Build & Deploy APK` finish
  `"success"`.
- [ ] `lintDebug` clean (`abortOnError = true`); any new suppression justified
  in place. No new `@Ignore`d tests; no weakened tests.
- [ ] New strings in all 8 locales; `multi_stmt == 0`; no un-desugared
  JDK 11+ APIs (`List.of()`/`Set.of()`); `minSdk = 26`.
- [ ] No hex literals outside documented scrims/semantic tokens; no
  `android:process`; no new permissions or dependencies; no bundled model;
  no secrets or large binaries (`check_repo_hygiene.py`).
- [ ] Device smoke on **A059** (`adb -s 127.0.0.1:5555`): verify the APK
  SHA-256 against the CI artifact first; never change device audio volumes;
  never bypass permissions/`appops`; clean up temporary overlays/markers
  afterwards.
- [ ] This file updated in the same commit if the branch changed any decision
  in §3–§6.

### 7.1 `feat/wispr-home` — Home: statistics + Today

- [ ] Statistics card (§2.3, A1): big figure + human second line, both from
  the same local data; definition recorded in §6. No limit/upsell UI
  anywhere (N1, N2).
- [ ] "Today" list (§2.3, A3): full transcribed text + time + "⋮" menu per
  entry; entries deletable; empty state is an honest sentence, not a dead
  end; no account header (N3).
- [ ] Onboarding card (§2.2, A2): one dismissible card teaching the gesture
  in Aura's words; dismissed state persists (marker file); never reappears
  after dismissal.
- [ ] Bottom bar Home / Dictionary / Style present and navigating; Snippets
  only if §6.3 was closed first.
- [ ] Dark/light (DayNight) + TalkBack pass on A059; 48 dp targets; strings
  in 8 locales.
- [ ] Smoke on A059: dictate a real session, confirm the words count and the
  Today entry appear, delete one entry, rotate / relaunch and confirm the
  history persists.

### 7.2 `feat/wispr-bubble` — floating bubble

- [ ] Non-streaming matrix (§4.1) verified state by state on A059:
  recording shows waveform only (no fake partials); after stop the capsule
  shows the spinner (§2.8), never a ✓; the pill tap during processing opens
  the card on the spinner and never starts a new session.
- [ ] Streaming matrix (§4.2) verified in **both** views on A059: expanded
  card grows 1→6 lines, bottom-pinned, then scrolls; compact pill shows
  waveform only while recording and opens to spinner → final text on stop.
  The view preference persists and is changeable mid-session without losing
  text.
- [ ] Ready paths: auto-paste → `✓ Inserted` 700 ms + fade 180 ms +
  collapse; clipboard path → Insert action + paste glyph + honest
  `floating_status_copied`; empty result returns to the record row without a
  modal/toast; 5-minute cap submits without dropping text.
- [ ] No regressions to 1.0.7: glyph precedence, warning glyph + honest hint,
  snooze 10 min self-return, caret anchor, scope, digital/password refusal,
  push-to-talk, `tickBubble` once per session end, header stop as the single
  stop surface, body never stops on tap.
- [ ] Pure-logic tests for any new policy (cf. `OverlayPillPolicyTest`,
  `WaveformEnvelopeTest`); JUnit green in CI.
- [ ] Smoke on A059 with a real non-streaming model and a real streaming
  model (Parakeet V3 non-streaming vs Nemotron 3.5 streaming): both capsules, both Ready paths, with
  Accessibility on and off.

### 7.3 `feat/wispr-dictionary-style` — Dictionary + Style

- [ ] Dictionary (§2.4, A4): search field on top filters the user's words;
  empty state reads as an honest sentence; "+" adds a word; the phonetic
  engine (`corrector.rs`: seseo/yeísmo, `ñ`→`ny`, diacritics) is unchanged
  in behaviour — surface only.
- [ ] Style (§2.5, A5): contexts mapped per §6.5, each style card shows its
  name, what it changes ("Caps + Punctuation" style of subtitle) and a real
  example sentence; selecting a style changes the post-processing prompt
  actually used (`PromptProfiles` / `PostProcessor`).
- [ ] No silent English-only: if any style is language-limited, the limit is
  stated at the point of use in all 8 locales (N4); otherwise the footer
  from photo #4/#5 is simply absent.
- [ ] No account, quota, upsell or cloud affordance anywhere on either
  screen (N1, N2, N3, N5).
- [ ] Smoke on A059: add a dictionary word, dictate it, confirm the
  correction applies; switch style, dictate, confirm the formatting changes;
  check both screens in ES and EN locales.

## 8. Sources

- Reference photos: `~/workspace/user/files/1000007006_0_iy9u.jpg` (#0)
  through `1000007003_8_1jnn.png` (#8) — photos of the user's phone, see §0.
- Prior Aura overlay specs this document builds on (do not contradict them):
  `docs/ui/overlay-1.0.5.md` (redesign: pill, card, live text, handoff),
  `docs/ui/overlay-1.0.7.md` (Wispr Flow parity: pill glyph, warning, digital
  fields, 10-minute snooze, keyboard follow, body never stops).
- Repo contract: `AGENTS.md` (§1 single-process, §3 Termux/CI rules, §4
  UI/JNI contracts, §7 v1.0.10 programme + IME exclusion). Tracker:
  `progress.md` §2.E (resting waveform) and §2.F (first-run model chooser:
  Nemotron 3.5 streaming vs Parakeet V3 non-streaming).
- Baseline: `main` `bdfa3b1`, v1.0.9 (`versionCode 60`).
