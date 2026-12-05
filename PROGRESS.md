# Progress — floating overlay parity with Wispr Flow (1.0.7)

> Plan: `PLAN.md`. Branch `feat/v1.0.7`. No release, no PR until the overlay is
> smoke-tested on an arm64 device.

Legend: `[ ]` pending · `[x]` done · `[-]` decided against (reason in plan)

## Items

| # | Change | State |
|---|--------|-------|
| 1 | Pill shows the in-flight result (busy spinner) and a tap never drops it | [x] |
| 2 | Warning glyph when Accessibility access is off | [x] |
| 3 | Digital fields (numeric/phone/date) refused | [x] |
| 4 | Snooze is ten minutes, then the pill returns by itself | [x] |
| 5 | One-tap Paste on the pill after a clipboard fallback | [x] |
| 6 | Tapping the card body no longer stops a session | [x] |
| 7 | The pill comes out with the keyboard | [x] |
| 8 | 5-minute cap + warning, keyboard follow, Cancel, Insert fallback | [x] already in 1.0.7 |
| 9 | Shake-to-return after snooze | [-] battery cost, the notification covers it |

## Steps

- [x] Audit recorded and scoped to the floating overlay
- [x] `PLAN.md` written
- [x] `OverlayPillPolicy` (glyph + snooze clock) with unit tests
- [x] `InputFieldHeuristic` refuses digital fields, with unit tests
- [x] Layout: `floating_bubble_progress`, `ic_content_paste`
- [x] 4 new strings in the 8 locales
- [x] Service: busy/paste/warning glyph, tap guard, body taps removed
- [x] Service: snooze deadline in the `floating_snoozed` marker
- [x] Service: the keyboard opening re-probes the field and shows the pill
- [x] Accessibility service: availability listener
- [x] `AGENTS.md`, `CHANGELOG.md`, `docs/ui/overlay-1.0.7.md`
- [x] `javac` off-device check for the changed Java files
- [x] Python gates (translations, JNI parity, hygiene, release notes, licenses,
      release workflow) all pass
- [x] CI green on `feat/v1.0.7` (run `47456070557`: both jobs success)
- [ ] Device smoke test (busy glyph, warning glyph, one-tap Paste, snooze return)

## Verification log

- `javac` (API 37 SDK + AARs) on `FloatingOverlayService`,
  `FloatingDictationAccessibilityService`, `InputFieldHeuristic` and
  `OverlayPillPolicy`: exit 0, only the pre-existing deprecation notes.
- `OverlayPillPolicyTest` + `InputFieldHeuristicTest` run off-device against a
  minimal JUnit shim: **19 passed, 0 failed**.
- `scripts/check_translations.py`: PASS, all 7 locales complete.
- `scripts/check_jni_parity.py`: OK, 37 declarations verified.
- `scripts/check_repo_hygiene.py`: OK.
- `scripts/check_release_notes.py`: PASS, 250 words, 1 version header.
- `scripts/check_license_docs.py`: consistent.
- `scripts/check_release_workflow.py`: publishing guards intact.
- CI run `47453375351` on `d70ad2a`: **success** — "🛡️ Verification & Gauntlet
  Tests" (including `./gradlew testDebugUnitTest`, so the new
  `OverlayPillPolicyTest` and the extended `InputFieldHeuristicTest` ran) and
  "🚀 Build & Deploy APK".
- `javac` re-run after the keyboard trigger: exit 0.
- CI run `47456070557` on `2553511`: **success** — "🛡️ Verification &
  Gauntlet Tests" and "🚀 Build & Deploy APK".

## Not verified here

- The real Gradle `lintDebug`, `testDebugUnitTest` and the release build run in
  GitHub Actions (this host is an arm64 Termux with no KVM).
- Nothing visual was inspected: the busy spinner, the warning glyph and the
  paste glyph still need a physical arm64 device.

# Progress — post-processing prompt presets (1.0.7)

> Same branch `feat/v1.0.7`. No release, no PR until the user tests the APKs.

## Items

| # | Change | State |
|---|--------|-------|
| 1 | Formal preset: shipped default + full capitalization and punctuation | [x] |
| 2 | Casual preset: capitalization, lighter punctuation, no final period in a short message | [x] |
| 3 | Very casual preset: no capitalization, minimal punctuation | [x] |
| 4 | Preset ids reserved (`formal`, `casual`, `very casual`) | [x] |
| 5 | Editing a preset saves an override; Restore drops it | [x] |
| 6 | Per-app rules can target a preset | [x] |

## Steps

- [x] `PromptProfiles`: preset ids, `isBuiltInId`, `customIds`/`uniqueId` guards
- [x] `SettingsManager`: preset ids in the list, `builtInPromptBody`,
      `getPromptProfileLabel`, reset in `savePromptBody`, refusal in
      `deletePromptProfile`
- [x] `PostProcessSettingsActivity`: localized labels, Restore for any shipped
      prompt, draft baseline unchanged
- [x] Strings: 3 preset names in the 8 locales, `pp_style_*` clauses
      (non-translatable), the restore dialog now names the prompt
- [x] `PromptProfilesTest` (3 new cases) and `AuraTranscribeBrandingTest`
- [x] `AGENTS.md`, `CHANGELOG.md`, layout comment
- [x] `javac` off-device check for the changed Java files
- [x] Python gates (translations, JNI parity, hygiene, release notes,
      licenses, release workflow)
- [ ] Device smoke test (pick a preset, edit it, Restore)

## Verification log

- `javac` (API 37 SDK + AARs) on `PromptProfiles`, `SettingsManager` and
  `PostProcessSettingsActivity`: exit 0.
- `PromptProfilesTest` run off-device against a minimal JUnit shim honouring
  `@Before`/`@After`: **15 passed, 0 failed**.
- `scripts/check_translations.py`: PASS, all 7 locales complete.
- `scripts/check_jni_parity.py`: OK, 37 declarations verified.
- `scripts/check_repo_hygiene.py`: OK.
- `scripts/check_release_notes.py`: PASS.
- `scripts/check_license_docs.py`: consistent.
- `scripts/check_release_workflow.py`: publishing guards intact.

## Not verified here

- The real Gradle `lintDebug` / `testDebugUnitTest` run in GitHub Actions.
- No preset was tried against a real LLM: the shipped text is a prompt, and its
  style only shows when a provider actually generates the transcript.

---

# Progress — the speech model is delivered as a package, not bundled (unreleased)

Legend: `[ ]` pending · `[x]` done

## Items

| # | Change | State |
|---|--------|-------|
| 1 | The APK and the AAB stop packaging the GGUF (`:model_assets` pack removed) | [x] |
| 2 | `downloadModels` / `checkModels` / `copyModelLicense` / `verifyRelease*Model` removed | [x] |
| 3 | APK-vs-AAB packaging decision and the model-less escape hatch removed | [x] |
| 4 | `verifyNativeBuildDecision` keeps the native task-selection table | [x] |
| 5 | `MODEL_LICENSE.md` / `MODEL_NOTICE.md` move to `app/src/main/assets/` | [x] |
| 6 | Notice gate requires the model documents in both artifacts | [x] |
| 7 | First-run download and the model catalog stay as the delivery path | [x] |

## Steps

- [x] `app/build.gradle.kts`: 2092 → 1041 lines, no model scaffolding left
- [x] `settings.gradle.kts`, `model_assets/`, `scripts/verify_release_artifact.py`
- [x] Both workflows: model steps, escape-hatch grep and `checkModels` removed
- [x] `check_license_docs.py` fails if `model_assets`/`builtin-model` reappears
- [x] `AGENTS.md`, `README.md`, `MODEL_LICENSE.md`, `MODEL_NOTICE.md`,
      `THIRD_PARTY_NOTICES.md`, `CHANGELOG.md`
- [x] Python gates and their self-tests pass
- [x] CI green on `feat/v1.0.7`: debug run `47512074793` (both jobs) and
      release validation run `47510454863` (both jobs) succeeded;
      `assembleRelease` produced a 35 MB APK and `bundleRelease` a 16 MB
      AAB, both accepted by `verify_artifact_notices.py` (was ~560 MB each)
- [ ] Device smoke test: release install → first-run download → transcription

## Not verified here

- No Gradle and no SDK on this host: `app/build.gradle.kts` is only validated by
  the workflows, never locally.
- No release artifact was inspected: `verify_artifact_notices.py` needs a built
  APK or AAB to open.
- `src/assets.rs` still contains the bundled-asset extraction path. It is inert
  now (no asset is ever packaged) and was left untouched because changing it
  needs a native rebuild.
