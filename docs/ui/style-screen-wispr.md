# Style screen — one choice surface per context (branch doc)

> Status: **implemented in `feat/style-screen-wispr`** (from `main`
> `7e6ddc1`, v1.0.10). **Not pushed, no PR, no tag.** CI and the `A059`
> device smoke test are pending.
>
> Why: on 2026-12-10 Miguel reviewed the app on his `A059` and said the
> part shown at the start of his screen recording — the Style
> destination — was also improvable ("esta parte es mejorable") and
> should be more like Wispr Flow. This branch adapts the reference
> (`docs/ui/wispr-reference.md` §2.5, photo `1000007012_9_54p5.png`); it
> does not copy it.

## 1. Scope

Only the Style destination of `MainActivity`. Out of scope and
untouched: the Settings destination and the model screens, the
post-processing screen (`PostProcessSettingsActivity` keeps provider,
API key, prompt editor and local LLM — and with this branch it is also
again the only place where the global profile is picked), the IME
(`RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`,
`bg_ime_record.xml`, `bg_dictation_card.xml`), JNI and the ASR engine.

| File | Change |
|---|---|
| `MainActivity.java` | Dropdown removed; context card slimmed to a header; style cards now belong to the viewed context and write its rule on tap |
| `activity_main.xml` | `card_style` keeps only applies line + active line + Use button; `layout_style_profile` / `dropdown_style_profile`, `txt_style_title`, `txt_style_desc`, `txt_style_example` gone |
| `item_preset_card.xml` | The discreet `RadioButton` is replaced by a primary check (`ic_check_circle`, tinted in code) |
| `values*/strings.xml` (8 locales) | `pp_style_change` removed (it was only the dropdown's hint); no new strings |

## 2. Before — two mechanisms for the same choice

The Style destination had **two** overlapping ways to pick a style,
plus a card that repeated the answer:

1. **The context card** (`card_style`) showed the resolved profile's
   name, description and example, and carried a **"Change style"
   dropdown** (`dropdown_style_profile`). Picking there wrote the
   *viewed context's rule* (`StyleContexts.putRule`) immediately, with
   a "Style saved for …" toast.
2. **The preset cards** below listed the same profiles again (name,
   description, same example, a small radio) — but tapping one set the
   **global** active profile at once (`setActivePromptProfileId`,
   PR #41: `MainActivity` has no Save button), which is a different
   scope from the dropdown's, and the radio marked the *global*
   profile, not the viewed context's resolved one.

So the same four styles appeared twice, did two subtly different
things, and the selection mark on the cards did not even describe the
context on screen. The contracts underneath were sound (and are kept,
§4); the surface was what drifted from the Wispr reference, where a
context has one style card list and the choice is evident.

## 3. After — one surface, per context

Top to bottom, the Style destination is now:

1. Section title + the honest "Style rules apply to English dictation
   only" note (unchanged).
2. The context toggle (Personal / Work / Email / Other, unchanged).
   Browsing still only changes what you are looking at.
3. **A slim context card**: what this context is for
   (`pp_style_applies_*`), which context is active for dictation (or
   that none is), and the **"Use this style" / "Stop using this
   style"** button. Nothing else — no repeated profile name,
   description or example, and no second control for the same choice.
4. **The style cards** — the single choice surface. One card per
   profile (built-ins first, then the user's own prompts, as before),
   each with its name, its short description and the same example
   sentence rewritten in that tone. The card for the profile the
   *viewed context* resolves to — its own rule, else the global
   profile, via the unchanged pure `StyleContexts.resolveProfileId` —
   is marked evidently: **2 dp primary stroke + a primary check** in
   the title row (the old discreet radio is gone; unselected cards
   keep the 1 dp `colorOutlineVariant` stroke).
5. Tapping a card **writes the viewed context's rule at once** — the
   exact direct write (same `runStyleIo` + `putRule`, same toasts:
   "Style saved for …" / save-failed) the dropdown performed. Tapping
   the card the context already points to does nothing; tapping the
   card a context only reaches through the global fallback pins that
   style to the context as its own rule.

Custom prompts stay first-class: they appear in the same list with
their "Your own prompt" description and the default example, and are
picked the same way, as before.

## 4. Contracts kept — and the one deliberate scope change

Kept, byte for byte in behaviour:

- **Dictation resolution (PR #36)**: `SettingsManager.resolvePromptId`
  still chains per-app rule → active context → global profile; the
  markers (`pp_style_contexts`, `pp_active_style_context`,
  `pp_prompt_profile`, `pp_prompts/`) and their semantics are
  untouched, and `StyleContexts` itself is not modified.
- **"Use this style"** still activates/deactivates the viewed context
  explicitly; browsing contexts never activates one.
- **Immediacy (PR #41)**: there is still no Save button on this
  screen; a tap applies at once and the UI re-derives from the stored
  state.
- Style data still loads off the main thread (`style-io`) and reloads
  on `onResume`, so a custom prompt created or deleted in the
  post-processing screen shows up in the cards.

Deliberate change, recorded here rather than silently: **a card tap
no longer sets the global profile.** Under the old layout that was
the preset cards' job, but it is exactly the duplication Miguel
flagged — one list cannot both be "the style for this context" and
"the style for everything". The cards are now the per-context choice
(the Wispr shape), and the global profile returns to being what the
resolution chain always treated it as: the fallback for contexts
without a rule. It remains fully pickable in the post-processing
screen's prompt editor, where selecting or saving a profile sets it
active (`PostProcessSettingsActivity`), so no capability is lost —
it just lives in one place again.

The dropdown is removed outright rather than reduced: everything it
did (list every profile, write the viewed context's rule, confirm
with the same toast) is what the cards now do, so keeping it in any
form would keep the duplication. Its only string, `pp_style_change`,
is removed from all 8 locales.

## 5. Verification

Light gates only, per `AGENTS.md` §3 (no Gradle/Cargo builds locally).
Run from the worktree root:

- `python3 scripts/check_*.py` — 6/6 (see the branch report).
- `python3 scripts/test_*.py` — 10/10 (see the branch report).
- Pure JUnit — **not runnable here** (no `java`/`javac` in this
  environment); they run in CI. No test changes were needed: the
  selection shown on the cards is derived by
  `StyleContexts.resolveProfileId`, already covered by
  `StyleContextsTest`, and the resolution chain by
  `PromptResolutionTest`; neither function changed.

## 6. Pending

1. CI on the branch (full build, lint, unit tests).
2. Device smoke on `A059`:
   - Style destination: context toggle on top, slim context card
     (applies line, active line, Use button), then the style cards —
     no dropdown anywhere.
   - The resolved card per context carries the primary stroke + check;
     switching contexts moves the mark to that context's style.
   - Tap a different card: toast "Style saved for …", the mark moves,
     and the choice survives leaving and re-entering the destination
     and an app restart.
   - A context with no rule shows the global profile's card marked;
     tapping it pins it as that context's own rule.
   - "Use this style" activates the viewed context, "Stop using this
     style" deactivates it; dictation in an app applies the active
     context's style; a per-app rule still wins over the context.
   - A custom prompt created in Post-processing appears as a card and
     can be picked for a context; the global profile can still be
     changed from the post-processing prompt editor.
   - Light and dark theme, large font: the check and the example
     bubble stay legible, no clipped labels.
