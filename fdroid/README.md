# Aura Transcribe — F-Droid viability audit and submission draft

Prepared 2026-12-12 against `main` at 1.1.0 (versionCode 62). This
folder is preparation only: the draft recipe
(`com.marodriguezd.auratranscribe.yml`) and the fastlane metadata under
`fastlane/metadata/android/` (six locales). **Submitting to fdroiddata
is a separate step and is not part of this preparation.**

## Verdict

**Viable with changes — and the changes are recipe-level, not
app-level.** No code change is required for inclusion. The licence
front is fully resolved (GPL-3.0 relicense, PR #95), the runtime model
downloads follow an established, accepted pattern in the main repo, and
the build, while heavy, fits the documented buildserver model. The
realistic costs are (1) a probable `NonFreeNet` Anti-Feature label,
(2) F-Droid's own signing key (no cross-updates with the GitHub APK),
and (3) two unknowns that only a recipe test build at submission time
can settle (SDK platform 37 availability and buildserver memory).

## 1. Licences and dependencies — CLEAN

- App source is GPL-3.0-only; upstream-derived parts remain MIT
  (preserved in `licenses/UPSTREAM-MIT.txt`). Full audit in PR #95:
  all 136 Rust crates and every Android dependency are free and
  GPL-compatible; the one proprietary blocker (ML Kit Translate and its
  Play Services modules) was removed for the relicense.
- Downloaded models keep their own free licences (OpenMDW-1.1,
  CC-BY-4.0, Apache-2.0, MIT, FunASR) and are recorded per model in
  `MODEL_LICENSE.md`. The Inclusion Policy's Free Software Requirement
  asks for valid licences on assets; all catalogue licences qualify.
- No trackers, no analytics, no ads SDKs, no Firebase/Play Services in
  the dependency graph (verified in `app/build.gradle.kts` and
  `gradle/libs.versions.toml` after the ML Kit removal).

## 2. Runtime model downloads — ALLOWED, heavily precedented

- The Inclusion Policy regulates only the download of *additional
  executable binary files* (Security & Legal Compliance, point 5).
  GGUF model weights are data for an engine already in the APK; the
  clause does not address data downloads, and the policy sets no size
  limit. Downloads are strictly user-initiated (nothing downloads until
  the user picks a model), pinned to exact revisions and SHA-256
  verified before install.
- Precedents in the main repo, including near-identical apps:
  **Whisper** (`org.woheller69.whisper`) and **Whisper+** download
  Whisper models from Hugging Face at first start, unflagged;
  **Scrib** (`org.scrib.transcriber`) downloads ggml speech models the
  same way; **Sherpr** (`org.sherpr.app`) describes Aura's exact
  pattern in its listing ("downloaded on first use from a pinned URL
  with SHA-256 verification, never bundled"); **Anti-Vocale** ships
  downloadable Parakeet/Whisper/Nemotron/Qwen3-ASR models of
  640–862 MB each; OsmAnd~ and Kiwix download far larger data packs.
- Honest uncertainty: the policy never *explicitly* blesses data
  downloads — the allowance is by omission plus precedent — and no
  precedent app shows the clause's "bypassing F-Droid's checks"
  consent wording being demanded for model downloads.

## 3. Optional cloud features — expect a `NonFreeNet` label, not a rejection

- The cloud paths (BYOK post-processing of transcribed text; BYOK cloud
  ASR for file transcription only) are off by default, need the user's
  own API key, and include self-hostable endpoints (Ollama, custom).
  F-Droid's docs exempt off-by-default features only from `Tracking`
  (which therefore should not apply — no identifiers are sent
  anywhere), and exempt configurable self-hostable services from
  `TetheredNet`. There is **no documented off-by-default exemption for
  `NonFreeNet`**, whose definition covers apps that "promote or depend
  entirely on a proprietary network service".
- Precedent cuts both ways: **Voice Keyboard**
  (`com.tyraen.voicekeyboard`), a purely cloud BYOK keyboard, was
  included *with* `NonFreeNet`; **WhisperType Keyboard** was flagged
  `NonFreeNet` for its Hugging Face model downloads alone, while
  Whisper/Whisper+ were not. Reviewer discretion decides.
- Anti-Features are labels, "without necessarily disqualifying
  applications from inclusion" (Inclusion Policy, point 4); apps are
  rejected for *undisclosed* anti-features. The draft recipe therefore
  **volunteers `NonFreeNet`** with the reasoning recorded in its
  comment. Whether Aura's on-device-first design earns a pass is not
  settled by the docs — the flag is the expected worst case, and it is
  acceptable.

## 4. Permissions — no documented restriction

The manifest declares 12 permissions, all functional: RECORD_AUDIO,
MODIFY_AUDIO_SETTINGS, BLUETOOTH + BLUETOOTH_CONNECT (headset
routing), INTERNET (opt-in downloads/BYOK only), ACCESS_LOCAL_NETWORK
(loopback Ollama), FOREGROUND_SERVICE + the microphone / media-projection
/ data-sync foreground-service types, SYSTEM_ALERT_WINDOW (the
dictation bubble), POST_NOTIFICATIONS. The Inclusion Policy contains
no permission list or permission-based flag; the fastlane descriptions
state what the sensitive ones are for, which is the documented
mitigation (rejections are about undisclosed issues).

## 5. The build — plausible, with recipe-level work and two unknowns

What the official docs and production build logs establish:

- **Timeout** is a per-recipe field (`timeout:`, default 7200 s);
  the draft sets 10800 s. Calibration: Delta Chat (heavy Rust core, one
  ABI) built in ~28.5 min of wall clock on the production buildserver
  in Nov 2025. Aura compiles two native libraries (transcribe.cpp/GGML
  and llama.cpp) for arm64-v8a only — heavier, but the same order.
- **Rust** is a trodden path: recipes use the shared **rustup srclib**
  and the app's pinned toolchain; crates.io is reachable during builds
  (production logs show the index and crates being fetched), so
  Cargo.lock-pinned dependencies need no vendoring.
- **cargo-ndk is off the trodden path**: no recipe evidence of
  `cargo install cargo-ndk` was found; existing recipes drive cargo
  from their own scripts. Aura's Gradle tasks invoke `cargo ndk`, so
  the draft recipe installs it from crates.io at the exact CI pin
  (4.1.2, `--locked`) in `prebuild`. That costs a from-source compile
  inside the build and is the recipe's most likely iteration point.
- **NDK**: pin the full version string (`ndk: 28.2.13676358`); a bare
  `r28` would let fdroidserver choose the point release. Missing NDKs
  are downloaded on demand with checksum verification (proven in
  production logs).
- **cmake/ninja/libclang** come from the recipe's `sudo:` apt step
  (Debian base image), the same mechanism Delta Chat uses for cmake.
  llama.cpp's bindgen may additionally need `LIBCLANG_PATH` — a
  standard recipe iteration, flagged here in advance.
- **Signing**: without a keystore in the tree, Aura's release build is
  unsigned — exactly what F-Droid expects; F-Droid signs with its own
  key. Consequence (expected and permanent, absent reproducible
  builds): the F-Droid APK and the GitHub APK cannot update each
  other; switching channels means reinstalling.
- Without the maintainer's keystore the build also skips the release
  workflow's signing-identity machinery entirely (that lives in CI,
  not in the Gradle build), so nothing in the recipe fights it.

**Not settled by any documentation — test-build questions:**

1. **SDK platform 37.** No published buildserver inventory and no
   production log evidences `platforms;android-37`. Missing components
   are fetched on demand in the proven cases (NDK, Gradle), and a
   recipe `sudo:` sdkmanager install is a plausible fallback, but
   platform 37 (with its new `android-37.0` naming) is the audit's
   single most uncertain item.
2. **Buildserver memory.** RAM/CPU of the production VM are not
   published anywhere in the docs. Two GGML-class C++ builds plus Rust
   are RAM-hungry; if a test build OOMs, the lever is
   `CARGO_BUILD_JOBS` restraint in the recipe.

## 6. Open items before submission (not blockers for this preparation)

- **Store icon**: done 2026-12-12 — `fastlane/metadata/android/en-US/
  images/icon.png` is a 512×512 PNG rendered from the adaptive icon's
  vector sources (background radial gradient + foreground ring, pulse
  arcs and microphone), stroke-only paths rendered without fill, per
  the design. If the on-device launcher icon ever shows a solid black
  disc inside the ring instead, the vector's default fill is the cause
  and both the vector and this export should be revisited together.
- **Recipe iterations** to expect at submission: the rustup srclib pin
  (drafted at the version evidenced in a Nov 2025 production log),
  `LIBCLANG_PATH` for bindgen, possible `CARGO_BUILD_JOBS` tuning, and
  the platform-37 question above.
- Screenshots: the three existing captures are wired into the en-US
  fastlane metadata; other locales fall back to them.

## 7. What this preparation changed in the repo

- `fastlane/metadata/android/` — title, short and full descriptions
  and the 1.1.0 changelog for the six UI locales (en-US source;
  es-ES, de-DE, fr-FR, it-IT, zh-CN translations), en-US phone
  screenshots from the existing `.screenshots/` set, and the 512×512
  store icon rendered from the launcher vector (added 2026-12-12).
- `fdroid/` — this audit and the draft recipe.
- `README.md` — one stale line corrected (the UI language list still
  named the two locales removed by the closed-set standard, PR #96).
