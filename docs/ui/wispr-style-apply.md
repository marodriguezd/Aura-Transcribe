# Style apply — Wispr Flow parity (branch doc)

> **Moved:** the style UI described here (context tabs, Style card,
> preset cards) lived in `PostProcessSettingsActivity` until
> `feat/bottom-nav` moved it to the **Style destination of
> `MainActivity`** (`activity_main.xml`, `scroll_style`), so Style owns
> it. The wiring below (`StyleContexts`, `resolvePromptId`, marker
> files) is unchanged; only the host screen moved, and tapping a preset
> card now applies that profile at once as the global active profile
> (MainActivity has no Save button). The post-processing screen keeps
> provider, API key, prompt editor and local LLM only.
>
> Status: **implemented in `feat/wispr-style-apply`** (stacked on
> `feat/wispr-dictionary-style`, tip `d236c67`). **Not pushed, no PR, no
> tag.** This branch stacks on PR #33, which is red in CI and unmerged at
> the time of writing; how to upload it is for Miguel to decide once #33
> lands. CI and the `A059` device smoke test are pending.
>
> Reference: the Wispr Flow "Personal Style" photo Miguel sent on
> 2026-12-09 (`~/workspace/user/files/1000007012_9_54p5.png`): three radio
> cards — Formal ("Caps + Punctuation"), Casual ("Caps + Less
> punctuation"), very casual ("No caps + No punctuation") — all showing
> the same example sentence formatted in that style. This branch adapts
> that screen; it does not copy Wispr.

## 1. Scope

Only the style wiring and the preset cards. Out of scope and untouched:
`MainActivity.java`, `FloatingOverlayService.java`, `OverlayPillPolicy.java`,
the IME (`RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`,
`bg_ime_record.xml`, `bg_dictation_card.xml`), the ASR engine and JNI
(nothing in `src/` or `crates/`), the provider / API-key / local-LLM
machinery, `progress.md`, `AGENTS.md`, `CHANGELOG.md`, `RELEASE_NOTES.md`.

| File | Change |
|---|---|
| `StyleContexts.java` | Active-context persistence (`pp_active_style_context`) + `pruneMissingProfiles` |
| `SettingsManager.java` | `resolvePromptId` now chains per-app rule → active context → global profile; `deletePromptProfile` also prunes style-context rules |
| `PostProcessSettingsActivity.java` | "Use this style" toggle for the selected context; preset radio cards |
| `activity_post_process_settings.xml` | Active-status line + use button in the Style card; preset-cards section |
| `item_preset_card.xml` | **New.** One radio card: name + description + example |
| `StyleContextsTest.java` | 4 new tests (active context, garbage on disk, prune) |
| `PromptResolutionTest.java` | **New.** 5 pure tests for the resolution chain |
| `values*/strings.xml` (8 locales) | 7 new keys each; the 4 `pp_style_example_*` sentences now use the Wispr photo sentence |
| `PromptProfiles.java`, `PromptTemplate.java`, `PostProcessor.java` | Reviewed, **no change needed** (see §4) |

## 2. The wiring (the #33 follow-up, now done)

`SettingsManager.resolvePromptId` used to pick the global profile or a
per-app rule. It now resolves, most specific first:

1. **Per-app rule** (`pp_app_profiles`) — unchanged, still wins.
2. **Active dictation context** (`pp_style_contexts` + the active context
   in `pp_active_style_context`) — new.
3. **Global profile** (`pp_prompt_profile`) — unchanged fallback.

With no app package and no active context the result is exactly the
global profile, so existing behaviour is unchanged until the user turns
a context on. A context rule pointing at a deleted custom prompt falls
back instead of breaking, and deleting a custom prompt now prunes the
style-context rules that pointed at it (as it already did for app rules).

The active context is an explicit user choice, not a side effect of
browsing: the Style tabs only pick which context you are looking at. A
new "Use this style" button under the Style card turns the selected
tab's context on; tapping it again ("Stop using this style") turns it
off and the global style applies again. A status line under the card
always says which context is active for dictation, or that none is
("No context active — using your global style"). The screen opens on
the active context's tab when one is set.

`PostProcessor` needed no change: it already asks
`SettingsManager.getPromptBodyForApp(appPackage)` for the cloud path and
the local-LLM path, so both backends now get the resolved prompt.

## 3. Preset cards (Wispr photo `_9`)

Below the prompt-profile row, the global presets are now radio cards
instead of a dropdown-only choice — the same visual pattern as the
Style card from #33 (title, short description, example on a
`colorSurfaceContainerHighest` bubble, 48 dp targets, `?attr/color*`
only). Every card shows the same example sentence, formatted in that
style:

- Default / Formal: "Hey, are you free for lunch tomorrow? Let's do 12
  if that works for you."
- Casual: "Hey are you free for lunch tomorrow? Let's do 12 if that
  works for you"
- very casual: "hey are you free for lunch tomorrow? let's do 12 if
  that works for you"

The sentence is the one from the Wispr photo: unlike the old example it
exercises a comma, a question mark and the final period, so the three
styles actually look different. The four `pp_style_example_*` strings
(`translatable="false"`, English-only by design) were updated to it, so
the Style card and the preset cards share one sentence. Custom prompts
get their own card too ("Your own prompt", default example). Tapping a
card selects that profile exactly like the dropdown; the prompt body
editor, New/Delete/Restore and the Save button keep working as before.

## 4. Decisions

- **Active context vs. inferring it from the app:** the dictation
  context at runtime only carries the app package, and guessing
  "this is a work app" from it would be wrong as often as right. An
  explicit, visible, one-tap choice is honest and matches how Wispr
  asks the user to pick a style.
- **Precedence (app > context > global):** a per-app rule is the most
  specific thing the user ever set, so it keeps winning. The chain is
  a pure static method (`SettingsManager.resolvePromptId`, package
  visible for tests) so the precedence is covered by unit tests.
- **No new marker in `MarkerStore.ALL`:** that list is a frozen
  contract asserted by `MarkerStoreTest`. The new marker lives in
  `StyleContexts` next to `pp_style_contexts`, the same way.
- **BYOK verified intact, untouched:** the "Custom" provider still
  takes the user's own URL + API key (encrypted, `pp_api_key_enc`,
  read async, never on the UI thread; `PostProcessor` calls
  `getEffectiveApiUrl()` + `readApiKey()`), the local LLM provider
  still uses the on-device GGUF, and the ASR stays 100% local — no
  Rust, JNI or provider code was touched in this branch.

## 5. Verification

Light gates only, per `AGENTS.md` §3 (Termux ARM64, no Gradle/Cargo builds
locally). Run from the worktree root:

- `python3 scripts/check_*.py` + `python3 scripts/test_*.py` — see the
  branch report for the run results.
- `python3 scripts/check_translations.py` — 7 new keys in all 8 locales;
  the updated example strings are `translatable="false"`.
- `cargo fmt --all -- --check` — **not runnable here**: no `cargo` binary
  in this environment, and no Rust file was touched in this branch.
- Pure JUnit (`StyleContextsTest` +4, `PromptResolutionTest` 5 new) —
  **not runnable here**: no `java`/`javac` and no JUnit jar in this
  environment. Both follow the existing `AppProfileRulesTest` /
  `StyleContextsTest` patterns and are expected to run in CI.

## 6. Pending

1. PR #33 (Dictionary + Style) must land first; this branch stacks on
   it. Then decide with Miguel how to upload this one.
2. CI on the branch (full build, lint, unit tests including
   `StyleContextsTest` and `PromptResolutionTest`).
3. Device smoke on `A059`: turn a context on, dictate in an app and
   confirm the context's style is the one applied; turn it off and
   confirm the global style returns; per-app rule still beats the
   active context; preset cards select + Save round-trips; BYOK custom
   provider still connects with the user's own key.
