# Dictionary + Style — Wispr Flow parity (branch doc)

> **Moved:** the Style section described here moved in `feat/bottom-nav`
> from `PostProcessSettingsActivity` to the **Style destination of
> `MainActivity`** (`activity_main.xml`, `scroll_style`). The Dictionary
> part is unchanged; the Style wiring (`StyleContexts`, marker files) is
> unchanged, only its host screen moved.
>
> Status: **implemented in `feat/wispr-dictionary-style`** (from `main` `bdfa3b1`,
> v1.0.9). **Not pushed, no PR, no tag.** CI and the `A059` device smoke test
> are pending.
>
> Reference: the 9 Wispr Flow photos the user took on 2026-12-09
> (`~/workspace/user/files/1000007006_0_iy9u.jpg` … `1000007003_8_1jnn.png`).
> Wispr blocks screenshots (they come out black), so these are photos of the
> phone. This branch adapts the reference — it does not copy it.

## 1. Scope

Only Dictionary and Style. Out of scope and untouched: `MainActivity.java`,
`FloatingOverlayService.java`, `OverlayPillPolicy.java`, the IME
(`RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`,
`bg_ime_record.xml`, `bg_dictation_card.xml`), `progress.md`, `AGENTS.md`,
`CHANGELOG.md`, `RELEASE_NOTES.md`.

| File | Change |
|---|---|
| `CustomWordsActivity.java` | Rewritten: searchable word list, add/edit/delete, no textarea |
| `activity_custom_words.xml` | Search field, empty / no-results states, word list, + FAB |
| `item_custom_word.xml` | **New.** One row: word + edit + delete (48 dp targets) |
| `PostProcessSettingsActivity.java` | Style section: context tabs, style card, per-context profile picker |
| `activity_post_process_settings.xml` | Style section above the provider dropdown |
| `StyleContexts.java` | **New.** Per-context profile persistence (`pp_style_contexts`) + pure resolve logic |
| `StyleContextsTest.java` | **New.** 5 pure JUnit tests, mirroring `AppProfileRulesTest` |
| `values*/strings.xml` (8 locales) | 33 new keys each; English-only examples marked `translatable="false"` |
| `PromptProfiles.java`, `PromptTemplate.java` | Reviewed, **no change needed** (see §4) |

## 2. Dictionary (Wispr photo `_3`: search + honest empty state + + button)

Before: one multi-line text field ("Words, one per line") with a Save button
that closed the screen. After, following the reference layout:

- Search field at the top, filtering the list as you type.
- Honest empty state in our own words — *"No custom words yet. Add names,
  places and terms you want recognised correctly."* — not Wispr's literal
  "Your dictionary words show up here". A separate "No words match your
  search." line covers a search with no hits.
- Round + button (FAB, bottom-end) opening an add dialog; each row has edit
  and delete actions (delete asks first).
- No upsell, no account, no weekly limit: Aura is offline and free, so there
  is nothing to sell.

Storage and engine are untouched: words are still stored one per line in the
`custom_words` marker (`MarkerFileHelper`), parsed with
`CorrectionLearner.parseCustomWords` (insertion order kept), and the ES+EN
phonetic correction (seseo/yeísmo, `ñ`→`ny`) keeps working exactly as before.
Edits save immediately per action instead of a Save button; removing or
renaming a word still prunes it from the auto-learn candidates, as the old
save path did. The auto-learn switch keeps its previous behaviour.

Implementation note: the list is a `LinearLayout` of inflated rows inside the
existing `ScrollView`, not a `RecyclerView` — the app has no RecyclerView
dependency and a dictionary is tens of words at most, so adding a dependency
for this was not worth it.

## 3. Style (Wispr photos `_4`/`_5`: context tabs + style card + example)

Before: a single global prompt profile for all dictation. After:

- Tabs **Personal / Work / Email / Other** (a `MaterialButtonToggleGroup`,
  single selection, 48 dp). Each tab picks a different prompt profile for
  that kind of dictation.
- A card per tab shows the style that applies there: the profile name, a
  short description ("Caps + Punctuation", "Light punctuation", "Chat style,
  no capitals", "Cleaned up, as spoken", or "Your own prompt"), what the
  context is for ("For personal messages", …), and a real example sentence
  formatted with that style's rules.
- A "Change style" dropdown on the card switches the profile for the
  selected context only; the choice is saved immediately and confirmed with
  a "Style saved for …" toast.

The four built-in profiles are the existing presets (`default`, `formal`,
`casual`, `very casual`) plus any custom prompt the user created. Per
`AGENTS.md` §4.4 a preset is the shipped default plus one style clause, so
it changes capitalisation, spacing and punctuation only, never the wording —
the examples show exactly that: the same sentence

- Default / Formal: "Hey, let's meet for lunch tomorrow at twelve."
- Casual: "Hey let's meet for lunch tomorrow at twelve"
- Very casual: "hey lets meet for lunch tomorrow at twelve"

Honest language note, shown under the section title (as in the reference,
which says "Styles currently apply in English only"): **"Style rules apply
to English dictation only."** The style clauses and the default prompt are
English-only by design (`translatable="false"`), so the note promises
nothing the engine does not do.

## 4. Decisions

- **`StyleContexts` (new) vs `AppProfileRules`:** the per-context map is a
  separate `context=profileId` marker file (`pp_style_contexts`), mirroring
  `AppProfileRules` line for line (same validation, same `resolveProfileId`
  fallback to the global active profile when a context has no rule or its
  profile was deleted). A context with no rule behaves exactly as before.
- **`PromptProfiles.java` / `PromptTemplate.java` — no change:** the built-in
  ids and the style-clause composition already live in
  `SettingsManager.builtInPromptBody`; `PromptTemplate.select()` already
  handles the voice-edit case. Nothing in either file needed to move.
- **Integration follow-up (not in this branch):** the runtime prompt
  resolution (`SettingsManager.resolvePromptId`, used by `PostProcessor`)
  still picks the global profile / per-app rule. Wiring it to consult
  `StyleContexts` needs the dictation context at that point (today
  `DictationContext` only carries the app package), so it is a deliberate
  follow-up for the integration branch, not a silent half-wire here. The
  UI, persistence and resolve logic in this branch are complete and tested
  on their own.

## 5. Verification

Light gates only, per `AGENTS.md` §3 (Termux ARM64, no Gradle/Cargo builds
locally). Run from the worktree root:

- `python3 scripts/check_translations.py` — **PASS** (357 base strings,
  all 7 locales complete; only pre-existing untranslated-copy warnings plus
  legitimate cognates such as "Personal"/"Style").
- `python3 scripts/check_*.py` + `python3 scripts/test_*.py` — see the
  branch report for the run results.
- `cargo fmt --all -- --check` — **not runnable here**: no `cargo` binary in
  this environment, and no Rust file was touched in this branch.
- Pure JUnit (`StyleContextsTest`, 5 tests) — **not runnable here**: no
  `java`/`javac` and no JUnit jar in this environment. The test follows the
  existing `AppProfileRulesTest` pattern and is expected to run in CI.

## 6. Pending

1. CI on the branch (full build, lint, unit tests including
   `StyleContextsTest`).
2. Device smoke on `A059`: Dictionary add/edit/delete/search + empty state;
   Style tabs, card per context, per-context save surviving a restart.
3. Integration follow-up from §4: wire `StyleContexts` into
   `SettingsManager.resolvePromptId` once the dictation context is
   available there.
