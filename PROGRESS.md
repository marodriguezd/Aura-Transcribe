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
