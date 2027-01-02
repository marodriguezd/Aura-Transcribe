# AGENTS.md — Aura Transcribe implementation contract

> Repository: `marodriguezd/Aura-Transcribe` — independent fork of
> `notune/android_transcribe_app` (Offline Voice Input by Noah Mühl, upstream
> v0.1.18 / commit `d95e3a7e5555fa7309975751dc790e2c96387a28`).
> Identity: `applicationId` and Java/JNI namespace are both
> `com.marodriguezd.auratranscribe`.
> Version on `main`: **1.5.0 / versionCode 80** (`app/build.gradle.kts`).
> Last published release: **1.4.0** (Latest, published 2027-01-02, tag `v1.4.0`)
> after the maintainer's device verification and final sign-off — publishing is
> the maintainer's decision, never an agent's.
> When this file and the code disagree, the code wins and this file is the bug.

## 0. How to read this manual

Every rule names its enforcement in an **Enforced by** note, or is marked
**Discipline only**. Do not invent enforcement that is not listed. The one
verification command is the gauntlet:

```
scripts/gauntlet.sh        # GRADLE_CMD=<gradle route> to override ./gradlew
```

It runs, in order: `cargo fmt --check` → `cargo clippy -D warnings` →
`cargo test --workspace` → every Python gate in `scripts/` (each with its
own tests) → the Gradle license report, JVM tests and native gates. Both
CI workflows' validate jobs run exactly this script; a run is green only
when **both** jobs (validate, then build) finish `success` on the exact
head being judged. The script also writes `gauntlet.log` (gitignored):
one timestamped line at the start and end of every phase plus a closing
exit line — the run's proof of life — and both workflows upload it as an
artifact on every validate run, pass or fail (fleet logging rule,
2026-12-24). The logging changes no check, order or verdict.

## 1. Product facts (verified against the code)

- On-device speech-to-text for Android. ASR runs 100% on-device in a Rust
  engine (GGML kernels); audio never leaves the device by default. There are
  no accounts and no telemetry/analytics SDK anywhere in the build.
  **Enforced by:** dependency set in `app/build.gradle.kts` +
  `gradle/libs.versions.toml` (reviewed in CI builds); the no-account /
  no-telemetry posture itself is **discipline only**.
- Surfaces (10 activities in `app/src/main/AndroidManifest.xml`): voice
  keyboard (IME, `RustInputMethodService`), system recognition service
  (`VoiceRecognitionService`), dictation popup (`RecognizeActivity`),
  floating dictation bubble (`FloatingOverlayService` + optional
  `FloatingDictationAccessibilityService`), live subtitles
  (`LiveSubtitleService`, MediaProjection), audio-file transcription
  (`TranscribeFileActivity`), plus Models, Insights, Notes, Snippets,
  Dictionary, Style and Settings screens under `MainActivity`'s bottom
  navigation (HOME / DICTIONARY / STYLE / SETTINGS).
- Opt-in network exceptions, all OFF by default and all BYOK: (1) in-app
  model downloads from the pinned catalogue (§9); (2) cloud post-processing
  of transcribed **text** via an OpenAI-compatible endpoint (§8); (3) cloud
  ASR for **file transcription only** (§11.4). Live dictation has no cloud
  path: the live audio is owned by the Rust session and no PCM route to Java
  exists.
- UI locales: 6 — EN base + ES, DE, FR, IT, ZH (`res/values-zh-rCN`); the
  set is closed (the maintainer's cross-project standard). ASR coverage is
  per model (§9).

## 2. The single-process invariant

The app is **one process**. `AndroidManifest.xml` declares **no**
`android:process` on any component, and none may ever be added: every
surface shares one microphone stream (`voice_session.rs`) and one global
engine instance, and settings are files (§10) precisely so that whichever
component starts first sees the same state.

**Enforced by:** `scripts/check_repo_hygiene.py` (check 5), with its own
tests in `scripts/test_check_repo_hygiene.py`.

## 3. Stack and pinned versions

| Layer | Pinned value | Where |
|---|---|---|
| Android Gradle Plugin | 9.4.1 | `gradle/libs.versions.toml` |
| Gradle | 9.8.0 (wrapper, SHA-256 pinned) | `gradle/wrapper/gradle-wrapper.properties` |
| compileSdk / targetSdk / minSdk | 37.2 / 37 / 26 | `app/build.gradle.kts` |
| ABI | `arm64-v8a` only; 16 KB page alignment | `app/build.gradle.kts` (`abiFilters`) |
| CPU floor | ARMv8.2-A + dotprod + fp16 (`GGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16`) | `app/build.gradle.kts`, `.cargo/config.toml` |
| Java / Kotlin | Java 17 (legacy sources) + Kotlin 2.5.0 (all new code) | `app/build.gradle.kts`, `gradle/libs.versions.toml` |
| Jetpack Compose | BOM 2026.12.00 (UI 1.13.1, Material3 1.5.0); compiler plugin at the Kotlin version; MainActivity's shell (Scaffold + bottom bar) and all four destinations (Home, Dictionary, Style, Settings) are Compose, and so are the Notes screen (`NotesActivity` + `NotesScreen`) and the Models screen (`ModelsActivity` + `ModelsScreen`) | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| Material Components | 1.14.0 | `gradle/libs.versions.toml` |
| LiteRT-LM | 0.21.0 — the local LLM's only engine runtime (Apache-2.0; adopted 2026-12-25 under the maintainer's library policy, vulnerability check recorded in THIRD_PARTY_NOTICES.md §4 and re-run for 0.21.0 on 2026-12-27), serving `.litertlm` models behind the `LocalLlmRunner` seam (`LiteRtLlmBridge`/`LocalLlmRouter`, pieces M2/M4); pinned deliberately — the maintainer's A059 bench of 2026-12-27 measured 0.21.0 over the previous pin 0.20.1 (CPU prefill ×2, CPU time-to-first-token −49 %, decode +6–11 % on both backends, no GPU regression, +0.9 s CPU engine init for the new ynnpack backend) and he ordered the upgrade; the consumer-reported manifest-merge error on 0.21.0 (escoba M1 file) did not reproduce in the bench vehicle (AGP 9.4.1), the final confirmation in this app's own build being the adoption change's CI run | `gradle/libs.versions.toml` |
| OkHttp | 5.5.1 | `gradle/libs.versions.toml` |
| ML Kit Translate | 17.0.3 — **do not downgrade**: 17.0.2 ships a 4 KB-aligned `libtranslate_jni.so` | `gradle/libs.versions.toml` (comment) |
| security-crypto | 1.1.0-alpha06 (legacy key migration reads only) | `gradle/libs.versions.toml` |
| kotlin-stdlib constraint | 2.5.0 (aligns transitive stubs; the build fails on duplicate classes without it) | `app/build.gradle.kts` `constraints` |
| Rust | edition 2024, `rust-version` 1.100.1, `cdylib` workspace: root crate + `crates/aura-core` | `Cargo.toml`, `crates/*/Cargo.toml` |
| transcribe-cpp | 0.6.0 | `Cargo.toml` |
| CrispASR | 0.8.61 (tag `v0.8.61`, commit `1c8cfaab…`) — the second ASR runtime, serving the Cohere Transcribe v2 models behind the engine's per-model dispatch (M1); compiled from the pinned source by `scripts/build_crispasr.sh` (the official prebuilt libraries are 4 KB-aligned and fail §4's gate), session C ABI bound by hand in `src/crispasr.rs` | `app/build.gradle.kts` (`buildCrispASR`), `third_party/crispasr/` |
| cpal / jni | 0.15 / 0.21 | `Cargo.toml` |
| Android NDK | 28.2.13676358 | `app/build.gradle.kts` (`ndkVersion`) |
| cargo-ndk | 4.1.2 | CI workflows only |

Version bumps are deliberate, maintainer-approved changes; the standing
rule is the latest **fully stable** version, never a preview.
**Enforced by:** the CI builds for everything the compiler, linker or
Gradle resolves; the NDK version's three copies (`ndkVersion` + both
workflows' `sdkmanager` installs) by `scripts/check_repo_hygiene.py`
(check 7). **Discipline only:** the cargo-ndk pin lives only in the
workflows.

## 4. Native build wiring and packaging gates

- `cargoNdkBuild` builds `libandroid_transcribe_app.so`. It resolves
  the NDK from `android.ndkVersion` and passes
  `-Wl,-z,max-page-size=16384`, `-lc++_shared` and
  `+neon,+fp16,+dotprod` (also in `.cargo/config.toml`).
- `preBuild` depends on `cargoNdkBuild` only when
  `needsNativeBuild(requestedTaskNames)` is true: pure
  `lint*`/`test*`/`check*`/`verify*` invocations skip the native build.
- The packaged native set is exactly `REQUIRED_PROJECT_NATIVE_LIBS` =
  `libandroid_transcribe_app.so`, `libc++_shared.so`,
  plus the CrispASR chain `libcrispasr.so`, `libggml.so`,
  `libggml-base.so`, `libggml-cpu.so`, `libomp.so` (M1; compiled by the
  `buildCrispASR` Gradle task, which `cargoNdkBuild` depends on, and
  16 KB-verified by the build script itself before the gate below).
  `packaging.jniLibs.useLegacyPackaging = false`.
- Release builds enable R8: `isMinifyEnabled = true`,
  `isShrinkResources = true`, `android.enableR8.fullMode=true`; keep rules
  live in `app/proguard-rules.pro` and cover the JNI entry points and the
  callbacks Rust invokes by name (§6).
- Lint is a hard gate: `lint { abortOnError = true }`, with exactly five
  disabled checks (`GradleDependency`, `AndroidGradlePluginVersion`,
  `VectorPath`, `AppLinkUrlError`, `Overdraw`). Any new suppression needs an
  in-place justification. `:app:lintDebug` runs in both workflows' build
  jobs.
- Backup is off: `android:allowBackup="false"`, and
  `res/xml/data_extraction_rules.xml` + `res/xml/backup_rules.xml` exclude
  everything.

**Enforced by:** Gradle tasks `checkNativeAlignment`,
`verifyNativeAlignmentGate` and `verifyNativeBuildDecision`, wired into
`check` and run as explicit CI steps in both workflows; the lint gate
above; `scripts/check_repo_hygiene.py` (check 8) for `allowBackup` and
the extraction rules.

## 5. Model delivery: nothing is bundled

Neither the APK nor the AAB carries any speech or language model — no
`.gguf`, no `model_assets` asset pack, no `assets/builtin-model/` layout
may be (re)introduced. Models are downloaded in-app from the pinned
catalogue (§9), hash-verified, and stored under `filesDir()/models/` (ASR)
and `filesDir()/llm_models/` (LLM). The assets folder contains exactly the
licence/notice documents of §13.

**Enforced by:** `scripts/check_repo_hygiene.py` (forbidden suffix `.gguf`
and prefix `app/src/main/assets/builtin-model/`, 2 MiB cap on any tracked
file, secret-pattern scan, keystore policy: only `keystore/debug.keystore`
may be tracked) and `scripts/check_license_docs.py` (fails if
`model_assets`/`builtin-model` reappear in `app/build.gradle.kts`).

## 6. JNI boundary

- **Parity is 35/35 and is a test, not a hope.** Every Java `native`
  declaration has exactly one matching Rust export
  `Java_com_marodriguezd_auratranscribe_<Class>_<method>` and vice versa
  (all 35 in `src/*.rs`; the local LLM has no JNI side since M4 — it
  runs on the LiteRT-LM Kotlin runtime). Never add, rename
  or remove one side without the other; overloaded natives require the
  long-form export.
  **Enforced by:** `scripts/check_jni_parity.py` + `scripts/test_check_jni_parity.py`.
- **Load order.** ASR surfaces load through
  `NativeLibraries.ensureAsrLoaded(tag, warn)`: `c++_shared` first, then
  `android_transcribe_app`, inside `try/catch (Throwable)`.
  **Discipline only** (the pattern is uniform in code; no test pins it).
- **Callbacks Rust invokes by name — names and signatures are pinned:**
  `onStatusUpdate(String)` / `(String, int)`, `onTextTranscribed(String, int)`,
  `onPartialText(String, int)`, `onAudioLevel(float, int)`,
  `onRmsChanged(float, int)`, `onSubtitleText(String, boolean)`,
  `onAutoStop(int)`, and the recognition-service family
  `onResults(String, int)`, `onError(int, int)`, `onReadyForSpeech(int)`,
  `onBeginningOfSpeech(int)`, `onEndOfSpeech(int)` — 13 pairs, all funnelled
  through `jni_util::call_and_clear`. (Single-arg `onAudioLevel(float)` and
  `onError(String)` declarations exist in Java but are internal listeners,
  never invoked from Rust.) Stale callbacks are dropped by generation guards:
  integer `sessionId` in `RecognizeActivity`, `RustInputMethodService` and
  `FloatingOverlayService`; a monotonic `opId` (`AtomicInteger`) plus
  `isFinishing()/isDestroyed()` checks in `TranscribeFileActivity`.
  **Enforced by:** `scripts/check_jni_callbacks.py` (extracts the
  name+signature literals from the Rust tree and asserts the matching Java
  declarations), with its own tests.
- **Safety.** `src/jni_util.rs` clears pending JNI exceptions;
  `engine::transcribe_shared` wraps execution in `panic::catch_unwind`
  with poisoned-`Mutex` recovery. Never drop those layers, never panic
  inside `cpal` callbacks, and no `.unwrap()`/`.expect()` across the JNI
  boundary. **Enforced by:** Rust unit tests (`cargo test --workspace` in
  the gauntlet) for the covered paths; the blanket rule is
  **discipline only**.

## 7. Rust ↔ Java module map (documentation only — nothing pins this table)

| Rust | Java counterpart | Contract |
|---|---|---|
| `engine.rs` | global `Engine` singleton | `Condvar`-coordinated load, `LoadState::Failed(String)`; **re-reads `model_language` on every `run()` — never cache it**; retries `att_context_right` with `None` on `InvalidArgument`; dispatches each model to its runtime by the GGUF's announced backend (`crispasr::route_for_model`): the Cohere Transcribe v2 family runs on CrispASR, everything else on transcribe-cpp; a latched CrispASR degradation falls back to the installed Parakeet GGUF at load |
| `crispasr.rs` | — | hand-written FFI over the CrispASR session C ABI (vendored header in `third_party/crispasr/`); failure policy: a failed run destroys and recreates the session and retries once, a second consecutive failure latches the process degradation the engine's load path consults |
| `audio.rs` | — | `SendStream` (cpal-backed) type, `find_quietest_split`, signal helpers |
| `voice_session.rs` | `RecognizeActivity`, `RustInputMethodService` | shared mic stream, generation-checked `VoiceSessionState` with `Drop` cleanup |
| `ime.rs` / `recognize.rs` / `floating.rs` | IME / popup / overlay services | thin JNI bridges (6/6/5 exports); session teardown lives in the Java services |
| `recog_service.rs` | `VoiceRecognitionService` | mic stream built and stored **before** the `onReadyForSpeech` callback; `stream_lock` restore on mid-stream error |
| `subtitle.rs` | `LiveSubtitleService` | `StreamInput` FIFO vs batch fallback, `SubtitleVad` rolling noise floor, `SubtitlePipelineState` one-way degradation |
| `models.rs` | `ModelsActivity` | exactly one export (`reloadModelNative` → `engine::reset()`); listing/importing GGUF files is **Java-side** |
| `transcribe_file.rs` | `TranscribeFileActivity` | chunked decode with `opId`; previous state's cancel flag set on re-init/cleanup |
| `assets.rs`, `jni_util.rs`, `main_activity.rs` | internal / `MainActivity` | JNI string reads (`jni_get_string`) and `files_dir()` with deterministic exception clearing; no asset extraction of any kind remains |
| `crates/aura-core` (`proximity.rs`, `corrector.rs`, `cleanup.rs`, `phonetic.rs`) | the Dictionary destination (`MainActivity` + `DictionaryScreen`), engine | the proximity dictionary stage (§8.3): Handy's literal matcher — normalized keys, n-grams of up to 3 words, normalized Levenshtein with a Soundex × 0.3 discount, threshold 0.18; the ES+EN phonetic key + bigram scan survives only inside the ephemeral context aid (§8.5); deterministic dictation cleanup (§8.2) |

Rust code (`src/`, `crates/`) is out of scope for changes unless the
maintainer expressly asks. `cargo fmt --all -- --check` and
`cargo clippy -- -D warnings` run in the gauntlet.

## 8. The dictation pipeline (one fixed shape)

**voice → ASR → deterministic cleanup → proximity correction →
optional refinement → delivery.** Every surface walks the same shape; stages are
interchangeable local/API behind a common contract, and a pack, an ASR
model or an LLM model is a *configuration* of these stages, never a
different pipeline.

1. **ASR (Rust).** The active model transcribes; Nemotron streams partials,
   Parakeet and the batch models emit finals only. Batch pieces are
   independent cold runs, so `lang_guard` checks each finished piece's
   dominant script against the expected language (pinned model language,
   else subtitle source, else the device-language prior, else the family
   established by the first confident piece) and re-runs a confidently
   mismatched piece exactly once with that language forced. Streaming
   dictation gets the same guard at session final: the session audio is
   retained (dictation sessions are capped at 60–300 s, so the copy is
   bounded) and a confidently mismatched final is re-run once, forced,
   through the same piece-splitting batch path, before cleanup — live
   partials are not revisited. Translate runs and subtitle streaming
   are exempt (translate output is by design another language; subtitle
   sessions are unbounded and their finals are emitted progressively).
2. **Deterministic cleanup (Rust, `aura-core::cleanup`).** Applied in
   `engine.rs` (`correct_or_raw`) to the raw ASR final, before any
   refinement, for dictation only. Gated by the `dictation_cleanup`
   marker: absent/empty = **ON**, `0`/`false` = off. Its transforms are
   filler/repetition removal, spacing and capitalization, the spoken
   punctuation/break commands and scratch-that, and number-word→digit
   conversion of unambiguous ES/EN cardinal compositions (two words or
   more; lone number words and guarded literal uses stay words). The
   filler lists are Handy's two tiers, ported literally (MIT; piece M9
   of the Nano migration): a universal tier applied always, and a
   per-language gated tier applied only with language evidence — the
   engine's effective language (pinned model language, else the
   device-language fallback); without evidence the gated tier fails
   closed. Aura's one extension is an `es` gated entry (`eh`, a pure
   interjection in Spanish) where Handy ships no profile. A run of
   three or more identical words collapses to one (Handy's stutter
   rule; two repetitions are respected), and a text with no
   alphanumeric character at all is discarded as silence. A custom
   filler list, if one is ever supplied, replaces both tiers
   (`clean_dictation_with`); no surface supplies one today.
   Scratch-that inside one text only ever drops that text's last
   sentence; a dictation that is the command alone is a separate shape
   the cleanup leaves literal and `cleanup::is_scratch_command` reports
   (over `AsrEngineBridge.nativeIsScratchCommand`), so the bubble —
   before any refinement, and only while this stage is enabled — can
   take back its own previous delivery through the accessibility
   service that inserted it. The other surfaces do not act on the
   signal: the popup and the recognition service hand their results to
   a caller and own no field, and the IME (§11.5) does not act on it
   either.
3. **Proximity dictionary correction (Rust, `aura-core::proximity`).**
   Handy's `apply_custom_words`, ported literally (MIT, Copyright
   (c) 2025 CJ Pais; piece M6 of the Nano migration): the dictionary
   stage runs here — inside the engine, in `correct_or_raw`,
   immediately after the cleanup (§8.2) and before the text leaves
   for any refinement — and nowhere else. Match keys are the entry
   text with non-alphanumerics stripped, lowercased; at each word
   position the matcher tries n-grams of 3, 2 and 1 words (never
   crossing a punctuation boundary: a non-final word carrying suffix
   punctuation ends the span), prunes candidates whose length
   differs from a key by more than max(25 % of the longer length,
   2), scores normalized Levenshtein (distance / max length),
   discounts the score × 0.3 when both sides are all-ASCII-alphabetic
   and their Soundex codes agree (the `natural` crate's Soundex,
   ported function for function), and accepts the best score under
   the fixed threshold **0.18** — a calibrated constant, not a user
   setting. Replacements take the list's spelling with the matched
   span's case pattern (`preserve_case_pattern`, driven by the
   span's first word) and keep the span's outer punctuation. The
   stage is fed by the two sources the engine merges
   (`corrector::load_dict`): replacement pairs from `custom_words`
   (key = wrong side, replacement = right side) and terms from
   `dictionary_terms` (key = replacement = the term); where both
   could claim a span, the pair group is evaluated first and wins
   equal scores — pairs stay sovereign. Keys containing non-ASCII
   letters (ñ, accented vowels) never enter the fuzzy matcher: an
   entry like «Málaga» is inert as a key source, though an ASCII
   wrong side can still deliver its accented right side
   («malaga => Málaga»). The stage is fail-open end to end:
   `correct_or_raw` runs inside `catch_unwind` and any failure
   delivers the uncorrected text — no polishing stage may eat a
   dictation. Handy's anti-echo guard (`echoes_vocabulary`: ≥ 3
   vocabulary terms, in list order, covering ≥ 75 % of the text's
   words) is ported as a defensive test only; it is not wired into
   any production path.
4. **Refinement (Java, optional).** `PostProcessor` resolves exactly one
   stage through the single resolver `RefinementStages.resolve(providerId)`
   and delegates: `local_llm` → `LocalLlmRefinementStage`; any id in
   `SettingsManager.PROVIDERS` (groq, openai, gemini, anthropic, deepseek,
   cerebras, openrouter, mistral, together, ollama, custom) →
   `CloudRefinementStage`; anything else, including removed legacy ids →
   `NoRefinementStage` (the pipeline is simply cut at this stage).
   Refinement is final-only (never on partials), runs off the main thread,
   is cancellable per owner via `CallRegistry`, and **every failure,
   cancel or timeout delivers the raw transcript** — with the diagnostic
   kept in the log, not in the user's text.
   - The prompt the model receives is always the selected one: the shipped
     default, a built-in preset (`default`, `formal`, `casual`,
     `very casual`, `excited` — a preset is the default plus one style clause, so it
     changes capitalisation, spacing and punctuation only, never wording),
     or a user profile in `filesDir()/pp_prompts/`. Built-in ids are
     reserved (`PromptProfiles.isBuiltInId`): a file under a built-in id is
     that prompt's saved override, never a user profile. `${output}`
     injects the transcript exactly once.
   - Style context: per-context styles (Personal / Work / Email / Other)
     and per-app rules (`pp_app_profiles`); the automatic context is
     classified from the target app's category (`AppCategoryClassifier`).
   - The local stage refuses models `DeviceMemoryPolicy` rates too large
     for the device tier (§9) and auto-unloads when idle
     (`IdleUnloadCoordinator`). The compact local prompt must keep the
     number-words→digits rule and protect only numbers already written as
     digits — the full prompt and the compact prompt state the same rules.
   - **On-device generation never enables reasoning** (the maintainer's
     budget rule: a phone's memory and compute are not spent on thinking
     passes for cleanup tasks). Every system prompt assembled for the
     local engine carries the `/no_think` directive — appended in
     `NeuroSymbolicHarness.buildLocalPrompt`, the only local prompt
     assembly point, for whichever model is loaded, never keyed to a
     model family — and the think-block stripping
     (Java `ReasoningOutput`) remains only
     as a safety net for models that leak the tags anyway.
   - Cloud calls drop the `Authorization` header on cross-host redirects;
     raw transcript text is logged only in `BuildConfig.DEBUG` builds.
   - **Localised prompts on the local stage.** When the resolved prompt
     is an unmodified built-in, the local stage prompts in the dictation
     language instead of English: the default profile uses the
     localised compact prompt and each preset a localised full body
     (one base plus one style clause per language) from
     `LocalizedRefinementPrompts`, every variant carrying worked
     examples in its own language for the six shipped languages.
     Selection is by dictation language — the pinned model language,
     else the device-language prior, mirroring the engine's language
     guard (§8.1) — never by UI locale; an unknown language keeps the
     shipped English prompt, and a user-edited or custom prompt is
     never swapped. No localised prompt may be longer than the English
     text it replaces (the local context budget is §8.4's context-fit
     arithmetic); the cloud stage always uses the resolved body as
     before. The local stage's context window is fixed at 4,096
     tokens (the maintainer's decision of 2026-12-28, on the F2-P4
     device table: window size changed neither generation speed nor
     quality on the A059, and a fixed window removes the engine
     reload a growing fit used to pay mid-process). The
     `pp_local_ctx` marker stays in the registry but is no longer
     read as a setting. **Enforced by:** `LocalizedRefinementPromptsTest`
     (selection, language × profile coverage, placeholder and length
     budget against `strings.xml`).
5. **Dictionary data and the learner (the stage itself is §8.3).**
   Until piece M6 the stage ran last — a Java `FinalDictionaryStage`
   at each surface's delivery funnel, over `nativeCorrectText` — so
   the user's corrections were sovereign over the final text. M6
   moved it to Handy's position (§8.3: pre-refinement, inside the
   engine) and removed the Java stage and its JNI seam entirely;
   what protects a correction from the refinement now is the
   refinement's own contract that it cleans and formats but never
   substitutes words — a lexical substitution by the model counts as
   a refinement failure, and every refinement failure delivers the
   (already corrected) deterministic text. The learner contract is
   unchanged: CorrectionLearner builds its pairs from edits to the
   *delivered* text and writes them into `custom_words`; they join
   the merged sources and apply at §8.3 from the next dictation on.
   The two sources are the pairs in `custom_words` and the hand-kept
   terms list in `dictionary_terms` — correct spellings with no
   wrong side (names, brands, jargon), so the first mishearing of a
   known term is caught before any pair exists for it. Plain lines
   that used to live among the pairs move to the terms list on the
   Dictionary screen's first load
   (`DictionaryTerms.migratePlainTerms`); the terms are edited by
   hand in the screen's terms section. The stage is a no-op when the
   dictionary is empty (its only gate, as before). The
   non-dictation pipelines (live subtitles, file transcription)
   never had a Java funnel: the engine applies the same §8.3 stage
   inside them, where it remains their last text transform.
   Ephemeral context terms, an ASR-time disambiguation aid, are not
   part of the stage: it applies the persistent dictionary only, and
   the ephemeral aid keeps its own ES+EN phonetic scan inside
   `corrector::correct_with_ephemeral_terms`, whose ephemeral
   application the current production wiring never reaches (every
   live caller resolves to the persistent-only path).
6. **Delivery (Java).** Per surface (§11): accessibility insert, clipboard
   fallback, or the surface's own field. Snippets expand on the
   finished text, after refinement (bubble surface). Every delivered final is recorded in the on-device
   history (500 entries, `DictationHistory`) by the overlay, popup,
   recognition service and file surfaces — **not** by the IME (§11.5).
   A finished live-subtitle session is likewise recorded at its close
   by the subtitle service, as one entry whose complete form lives in
   its sidecar (§11.2).
   Each entry also stores the raw transcript the surface received from
   the engine — before refinement and snippet expansion (the engine's
   cleanup and proximity correction, §8.2–§8.3, have already run on
   it) — whenever it differs from the delivered text, and the
   Home history list can expand an entry to compare the two (what the
   ASR heard vs what the pipeline delivered). For live dictation that
   raw side is the engine's callback text, i.e. after the in-engine
   deterministic cleanup (§8.2) when it is enabled and after the
   proximity correction (§8.3). For file transcription it is the joined
   per-chunk transcript, the same text the .srt cues render from.
   Since the M7 pieces an entry additionally stores the pre-correction
   original — the ASR output before §8.2 and §8.3 ran — pulled from
   the engine on the delivery callback (`AsrEngineBridge.lastOriginal`)
   whenever the correction changed anything, and the proximity
   substitutions that dictation claimed (`lastSubstitutions`, the
   stage's own record in `aura-core`), so the history's original view
   can show what was actually heard, underline what the dictionary
   stage replaced, and offer the fix at the dictionary from there.
   A transcription that fails is recorded too, as an entry with no
   text and the `failed` state tag — the only blank text the history
   format admits. Clipboard-landed dictations are also recorded into
   Notes so they survive the next clipboard overwrite.

**Enforced by:** JVM tests `RefinementStagesTest`, `PostProcessorTest`,
`PostProcessConfigurationGuardTest`, `NeuroSymbolicHarnessTest` (incl. the
compact-prompt digit rule), `PromptProfilesTest`, `PromptResolutionTest`,
`PromptTemplateTest`, `SnippetExpanderTest`, `CorrectionLearnerTest`,
`DictionaryTermsTest`, `AsrEngineBridgeTest`,
`DictationHistoryTest`; Rust tests in `crates/aura-core` for the
corrector/cleanup stages (incl. the proximity-stage phrase-pair
battery and the ported Handy cases in `proximity.rs`). The fixed shape itself is the contract this
section states; routing all surfaces through it is **discipline only**
where a surface has no test (the file surface's engine choice is §11.4).

## 9. Models, downloads and packs

- **ASR catalogue** (`ModelDownloadCatalog`, 8 models): Parakeet TDT CTC
  110M, Canary 180M Flash, SenseVoice Small, Whisper Small, Nemotron 3.5
  ASR Streaming 0.6B, Parakeet TDT 0.6B v3,
  Qwen3-ASR 0.6B, Cohere Transcribe. **LLM catalogue**
  (`LlmDownloadCatalog`, 1 model): Qwen3.5 0.8B (the LiteRT-LM
  migration's house companion: a `.litertlm` artifact, mixed48-Hadamard
  — mixed int4/int8, fp32 activations; never call it pure int4).
  Every entry pins
  its Hugging Face revision, SHA-256 and exact byte size;
  `resolve/main` URLs are forbidden.
  Per-language grades (A–F) live in `ModelLanguageGrades`; Nemotron covers
  40 language-locales with streaming auto-detection.
- **Downloads** (`ModelDownloadService`): one job at a time (a pack is a
  queue of at most three: ASR, the dual pack's second ASR, then LLM). Bytes land in `<file>.part`, the
  pinned SHA-256 is verified before install, and a pre-existing file is
  accepted only through `VerifiedInstalls`. **There is no resume**: an
  interrupted download restarts from zero. A `.part` file left behind by
  a process that died mid-download is swept when the next queue starts
  (`OrphanPartSweep`, temp names of the queue's own jobs excluded).
  Progress and cancel surface in
  the notification and the Models screen.
- **Activation.** A single-model download activates only through
  `startDownloadAndActivate` (writes `active_model`) and does **not**
  enable post-processing. Pack activation (`activatePack`) writes
  `active_model`, sets the companion via `LocalLlmModelStore`, selects the
  `local_llm` provider **and enables post-processing** — a pack is a
  complete pipeline configuration (§8), so installing one must leave the
  whole pipeline working with no further settings.
- **Device tiers** (`DeviceMemoryPolicy.classifyTier`): BASELINE (low-RAM
  flag, unknown, or ≤ 4 GiB + 512 MiB), MID (≤ 6 GiB + 512 MiB), HIGH
  (above). The tier drives the first-run model recommendation (which also
  weighs performance cores) and which local LLMs are allowed.
- **Packs** (`ModelPacks`): the table Miguel closed on 2026-12-25,
  narrowing the 2026-12-24 table to two packs — one speech model
  per pack, the Qwen3.5-0.8B companion or none. Lite = Canary 180M
  Flash solo (Q4_K_M, ≈139 MB, BASELINE; its card states the Canary
  covers no Italian or Chinese), Estándar (the recommended pack) =
  Cohere Nano (q8_0) + Qwen3.5 0.8B (.litertlm, ≈990 MB, MID; tight
  on BASELINE). The Nemotron is **not a pack**: it is the streaming
  surface's engine (IME and live subtitles), offered in Settings /
  the subtitling area — greyed with the «hace falta un modelo para
  esto» notice while missing, downloadable there — and never in
  the first-run window, whose three options are Lite = Canary,
  Estándar = Cohere and the recommended pack; the same
  recommendation is reappliable from Settings as the «recomendado»
  preset (`ModelsActivity.EXTRA_APPLY_RECOMMENDED_PACK`). The M10
  rungs Básico (Nano solo) and Máximo (Whisper Large v3 Turbo +
  Qwen3-0.6B) are gone, and the Turbo left the downloadable
  catalogue with its pack (the ≤0.8–0.9B catalogue filter excludes
  it; its `ModelLanguageGrades` key stays for hand-imported files
  and the language grades). A speech-only pack is complete with
  its speech model alone (its companion state is INSTALLED by
  vacuity) and is only "active" with no local companion selected.
  No pack id is persisted: the active pack is derived from the
  installed file names, so a configuration that was a folded pack
  reads as a manual assembly and its models stay installed as
  loose models. The dual-ASR machinery (`extraAsrKey`,
  `resolveVariant`) remains but no pack uses it.
  `recommendedPackForTier`: BASELINE → Lite (the Estándar pair is
  a tight fit there), MID → Estándar, HIGH → Estándar.
  Piece state is judged by exact catalogue size: INSTALLED /
  PRESENT_UNVERIFIED / MISSING.
- **Status line.** `ModelsActivity` never prints the raw engine status:
  `ModelStatusText.classify` maps it to READY / LOADING / PROBLEM and the
  screen shows one localised line; the raw string goes to `Log.w` only.

**Enforced by:** JVM tests `ModelDownloadCatalogTest`,
`LlmDownloadCatalogTest`, `ModelPacksTest`, `OrphanPartSweepTest`,
`DeviceMemoryPolicyTest`,
`ModelRecommendationTest`, `ModelSurfaceRecommendationTest`,
`ModelLanguageGradesTest`, `ModelStatusTextTest`, `LocalLlmModelStoreTest`,
`FileSha256Test`; the catalogue pins are cross-checked against the legal
documents by `scripts/check_license_docs.py` (§13). **Discipline only:**
the download/activation flow inside the service (no Robolectric/Mockito
exists in this project) — device verification covers it.

## 10. Settings markers and credentials

- Settings are **marker files** in `filesDir()` — not `SharedPreferences` —
  because Rust reads some of them directly from the filesystem. Writes go
  through `MarkerFileHelper` (unique temp file + `fsync` + atomic rename;
  an empty value deletes the file). The registry is `MarkerStore`: **57
  names**, and the exact ordered list is a frozen contract — never rename,
  reformat or drop a name; register new names in `MarkerStore` (and its
  test) in the same change.
  **Enforced by:** `MarkerStoreTest` (`testMarkerNamesAreTheFrozenContract`)
  and `MarkerFileHelperTest`, run in the gauntlet.
- Markers Rust reads directly: `model_language`, `device_language`,
  `model_translate`, `active_model`, `model_threads`,
  `stream_context_right`, `hardware_backend`, `subtitle_source_language`
  (engine) and `dictation_cleanup`, `custom_words` (corrector). All other
  markers are Java-consumed; in particular `auto_stop` reaches Rust only as
  a boolean argument, never as a file.
- Per-profile prompts are **not** markers: they are files under
  `filesDir()/pp_prompts/<id>` managed by `PromptProfiles`. The active
  local LLM is recorded by `LocalLlmModelStore` inside
  `filesDir()/llm_models/` with its own atomic write; deleting or
  replacing the active model unloads the engine first, and the record is
  cleared whenever the file disappears.
- **Credentials.** API keys are AES-256-GCM + AndroidKeyStore
  (`SecureCredentialStore`), in `pp_api_key_enc` (post-processing) and a
  separate `cloud_asr_api_key_enc` file (cloud ASR, no migration).
  Migration from legacy storage is verify-before-delete
  (`CredentialMigration`); deletion writes the `deleted` tombstone into the
  `pp_api_key_migrated` sentinel and a tombstoned key is never re-imported.
  All credential reads/writes run on the `credential-ops` thread via
  `CredentialOperations` — **never synchronously on the main thread** — and
  **Rust never sees an API key**.
  **Enforced by:** JVM tests `SecureCredentialStoreTest`,
  `CredentialMigrationTest`, `CredentialOperationsTest`,
  `CredentialReadTest`, `CredentialRedactionTest`,
  `StartupMigrationOrderingTest`. "Rust never sees the key" is
  **discipline only** (it holds because no credential filename exists in
  the Rust tree).

## 11. Surface contracts

### 11.1 Floating bubble and card

- **The bubble renders no transcript text.** The collapsed pill shows the
  Aura mark at rest and the live waveform while a session is active; the
  card shows status, waveform and actions only. `onPartialText` records
  the partial as session data (delivery/history fallback) and paints
  nothing — only streaming models ever produce partials.
- **Pill glyph is state-derived, never toggled per path**
  (`OverlayPillPolicy`): active pill precedence is BUSY (result pending)
  → MIC (recording) → PASTE (transcript waiting) → WARNING (accessibility
  missing) → MIC, with 48 dp cancel/confirm capsule actions derived by
  `showsCancel`/`showsConfirm`. The resting pill's glyph is **always the
  Aura mark**; a waiting transcript and missing accessibility are corner
  badges (`floating_paste_badge`, `floating_resting_badge`), which can
  coexist.
- **Header stop:** `updateStopButtonVisibility()` is one rule — the card's
  stop button is visible exactly while `mSession.isRecording()`.
- **Visibility scope** (`OverlayScopePolicy.shouldShow`): an active
  session or a waiting transcript always wins; with accessibility, the
  pill follows text-field focus; without accessibility, the signal is the
  visible keyboard. The primary sensor is the `WindowManager` metrics
  reading (`currentImeHeight()`, API 30+), sampled by a 400 ms poll
  (`IME_POLL_INTERVAL_MS`) for as long as the overlay lives and fed
  through `handleImeVisibility`; the height counts only while the IME
  inset is visible. The overlay window's own insets listener is merely a
  fast path where the platform dispatches IME insets to it at all —
  device-verified silent on the Nothing Phone 3a (the window's fit types
  exclude the IME), which is why the poll exists. A listener-reported
  close is still corroborated against the metrics before it is believed
  (`keyboardVisible(insetsHeight, metricsHeight)`; a metrics reading
  that still shows the keyboard vetoes the close). On API 26–29 there is
  no metrics signal and the pill stays. A window-state change from a
  transient system window (SystemUI / the framework — above all the
  clipboard overlay the system raises over our own `ACTION_PASTE`) is
  not a focus loss: the accessibility service keeps its tracked field
  and re-verifies it once the window settles, and every successful own
  paste schedules the same re-verification (`WindowStateFocusPolicy`);
  a window-state change from any other package still clears the field
  at once, so a field the user truly leaves still hides the pill.
  Hiding is `View.GONE` on the attached window after
  `HIDE_DELAY_MS = 400` — never `stopSelf`; the foreground service keeps
  running so reappearing is instant. On the focus-loss path the trip
  back to the saved spot is sequenced with that hide
  (`OverlayScopePolicy.homecoming`): the pending hide is held until the
  pill lands and re-armed there, and a hide that landed first leaves
  the window placed home invisibly — the pill is never hidden
  mid-trip at a stale spot.
- **Push-to-talk and caps:** holding the pill records after
  `HOLD_TO_TALK_DELAY_MS = 200` and releasing submits; a drag cancels the
  hold. `DictationSessionLimit` caps one session at 5 minutes with a
  warning 1 minute before, and the cap submits through the normal stop
  path so text is never dropped.
- **Screen held only while a session works:** the overlay view's
  `keepScreenOn` follows the session machine
  (`OverlaySessionController.isActive()` — recording or a result in
  flight), re-derived at the two funnels every session transition
  passes (`updatePillGlyph()`, before its confirm-hold early return,
  and `resetTranscriptionState()`). It is never derived from the
  scope predicate `isSessionActive()`, which also counts a waiting
  transcript and the open panel — states with no time bound, where
  holding would be the permanent wakelock the maintainer excluded.
  No wakelock and no `WAKE_LOCK` permission: the flag is the
  window's own attribute and the system releases it when the window
  is hidden or dies, so a process death mid-processing leaves
  nothing held. With the keyboard hidden mid-processing the flag is
  inert (no visible surface); the work still delivers or parks.
  **Discipline only** (service layer; device-verified).
- **Snooze:** dragging the pill onto the 72 dp dismiss target snoozes it
  for exactly `SNOOZE_MS` = 10 minutes; the `floating_snoozed` marker
  holds the epoch-millisecond deadline, a restore keeps only the time
  left, and an expired or legacy marker never extends the pause.
- **Field refusal** (`InputFieldHeuristic.isUsableTextField`): no
  dictation into password fields, digital fields (`TYPE_CLASS_NUMBER` /
  `PHONE` / `DATETIME`), disabled or non-editable nodes, the app's own
  package, or fields under 8 px; every `TYPE_CLASS_TEXT` variation and
  `TYPE_NULL` stay accepted.
- **Delivery is honest** (`OverlayDelivery`): the result is INSERTED,
  COPIED or FAILED, and the UI says which — the pill shows its confirm
  check for `PILL_CONFIRM_HOLD_MS = 1100` only when the text really
  landed; otherwise the final text waits behind the card's Insert action.
- **Copy safety net (M8 — Wispr Flow's gesture, Handy's function):**
  after a delivery completes (INSERTED or COPIED, never FAILED — a
  failed text was never delivered and waits behind Insert), the resting
  pill carries a copy action circle to the LEFT of the square for
  `PILL_COPY_HOLD_MS = 5000`. It copies the final delivered text (the
  post-processed one when there was one — Handy's
  `last_transcript_text`) on an explicit tap only: never an automatic
  delivery route, and independent of the waiting-result paste paths.
  The glyph is policy-derived like every pill state
  (`OverlayPillPolicy.copyAction`: HIDDEN / OFFER / COPIED — the copied
  state wears the check in the primary colour for the rest of the
  window), and the square itself (mark, badges) is untouched. The copy
  keeps clipboard custody: it saves the previous clip when the platform
  lets it read one and restores it when the window ends, only while the
  clipboard still holds exactly the copied text (a newer user copy
  wins); a prior clip that could not be read (Android 10+ background
  reads) is never cleared blind — the copied text then stays, like the
  clipboard fallback's own copies. A new session or a new delivery
  closes the window early, settling custody the same way.
  **Enforced by:** `OverlayPillPolicyTest` for the derivation; the
  service timing and the clipboard custody are **discipline only**
  (device-verified), like the rest of the service layer.
- **The bubble stays where the user puts it** (maintainer's spec,
  2026-12-14, replacing caret anchoring): the pill never follows the
  caret. While a writable field is focused it rests at the user's saved
  spot (`floating_bubble_pos`) and stays there — while the user types
  by hand, during a dictation and after a paste, which returns it to
  standby at that same spot. The only moves are the user's own drag
  (which updates the saved spot), the trip home on focus loss, and the
  keyboard displacement: if the on-screen keyboard would cover the
  saved spot, the pill shifts above the keyboard
  (`OverlayWindowGeometry.clampYAboveKeyboard` /
  `calculateImeAvoidanceY`, remembered in `mPreImeY`) and returns to
  the saved spot when the keyboard closes; a displacement is never
  persisted as the resting position (`OverlayBubblePosition.restingY`).
  Caret anchoring (the pill chasing the caret via the accessibility
  character-location extra) was removed with this spec: it moved the
  bubble while the user typed by hand, and the paste's own selection
  event teleported it to the caret — in chat-style fields the screen's
  bottom edge — which read as the bubble vanishing after a paste.
- **Restricted settings:** on sideloaded installs (API 33+, non-store
  installer) Android blocks the overlay/accessibility toggles until the
  user allows restricted settings in App info. No API can skip that
  screen; `RestrictedSettingsGuide` explains it and deep-links to App
  info before the bubble, subtitle and accessibility flows continue.

**Enforced by:** JVM tests `OverlayScopePolicyTest`, `OverlayPillPolicyTest`,
`OverlaySnoozeControllerTest`, `OverlayDismissTargetTest`,
`OverlayWindowGeometryTest`, `OverlayBubblePositionTest`,
`OverlayDeliveryTest`, `InputFieldHeuristicTest`,
`DictationSessionLimitTest`, `FloatingOverlayTest`,
`WindowStateFocusPolicyTest`.
On-device behaviour (One UI inset quirks, real focus events) remains
device-verified — **discipline only** at that layer.

### 11.2 Live subtitles

- The pipeline is chosen **once per session** in Rust
  (`SubtitlePipelineState`): streaming FIFO (`StreamInput`) when the model
  supports it, batch fallback otherwise; a stream failure degrades one-way
  and permanently for that session. Lag budgets in `src/subtitle.rs`:
  `MAX_FINAL_LAG_SAMPLES` = 8 s, `MAX_PARTIAL_LAG_SAMPLES` = 3 s,
  `MAX_PARTIAL_COST_SECS` = 2.0 — do not raise them without device testing.
- **MediaProjection order (Android 14+) is mandatory:** consent intent →
  `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` →
  `getMediaProjection()`. Any setup failure stops the service.
- **The start flow is model-gated** (`SubtitleModelGate`, Pieza 5):
  before the consent, the start screen evaluates the installed
  models and the `active_model` marker, and any state but
  Nemotron-installed-and-active is explained and resolved inside
  the flow — download the Nemotron, activate it (offered with its
  consequence declared: it becomes the dictation model too), or
  continue in batch on the active model with that regime declared
  before starting. Presence is judged by exact catalog size, the
  packs' rule (§9). Nothing starts in silence on a missing or
  inactive streaming model.
- Translation is optional and on-device (ML Kit): it reads the
  `subtitle_translation_target` marker (never `model_translate`) and runs
  through the `SubtitleTranslator` interface with a serial FIFO queue and
  an LRU cache. Closed sentences enter the same presentation hold as the
  untranslated regime (`SubtitleHoldPolicy`) as not-ready cues and publish only when their translation
  lands — the original text is **never** shown in place of a
  translation, not even when the engine reports unavailability: past
  the delay plus its grace the cue stays held until the translation
  arrives, and only a declared engine failure (or a job that cannot
  enter the full queue) retires the cue unpublished, its original text
  kept in the session cue log only. The engine is `OnDeviceSubtitleTranslator`
  (ML Kit behind the `MlKitTranslationBackend` seam): language packs
  download per pair on first use through Play Services and translation
  then runs offline; the subtitle screen pre-warms the selected pair
  and surfaces the pack states (downloading / ready / failed). The
  engine was removed in the GPL-3.0 relicense and deliberately restored
  by the maintainer's decision of 2026-12-13 (§13); the planned free
  replacement (Bergamot) is superseded. A pair the engine declares
  unservable is bridged through English (`SubtitlePivotPolicy`,
  Pieza 6a): source → English → target as two legs of the same
  request inside the serial queue, declared on the strip's status
  line ("via English", once per session); a pair involving English
  never pivots, and a declared failure of either bridge leg retires
  the cue like any declared failure. Grill T5's "floja" is read as
  "the pair the engine cannot serve" — ML Kit exposes no per-pair
  quality signal, so unavailability/failure is the only trigger.
  Targets offered: the shipped UI locales plus Chinese
  (Simplified, `zh-CN` — the label says Simplified, whatever the
  platform locale data calls plain "zh"), Japanese and Korean.
- Downloaded translation packs are manageable on the subtitle
  start screen (Pieza 6b; grill T4): the screen lists the language
  packs ML Kit holds on the device and deletes them one by one,
  behind a confirmation, through `RemoteModelManager` behind the
  `SubtitlePackStore` seam — `SubtitlePackPolicy` decides what is
  listed (only languages the subtitle engine can serve) and when
  a deletion may run (never while a session is active: the
  surface declares the block, and model files are never pulled
  from under the session's own translator instance). ML Kit
  stores one model per language, so the management unit is the
  language pack: deleting a language removes it for every pair
  that uses it, and it downloads again on the next first use
  through the translator's existing path. Both API classes ship
  in the already-pinned artifacts (`TranslateRemoteModel` in
  translate 17.0.3, `RemoteModelManager` in its transitive
  mlkit-common 18.11.0), so the surface needs no new dependency.
- The session's cues are kept in a bounded log (`SubtitleCueLog`,
  `MAX_CUES = 500`) and persisted at session end by
  `SubtitleSessionStore`: the sidecar
  `filesDir()/subtitle_sessions/<epochMillis>.json` holds the
  complete, authorized session (full text + cues), and one
  `DictationHistory` entry with surface `subtitles` is its face in
  the history list — the entry's stored text caps like any other
  entry's, its expansion reads the sidecar's full text, and the
  entry exports the session's .srt from the sidecar. Orphaned
  sidecars (their entry deleted or evicted) are swept when the
  history loads; an entry whose sidecar is missing behaves as a
  plain dictation, with no export action.
  `filesDir()/last_subtitle_session.srt` remains as a cache of the
  most recent session, which the activity offers to save/share.

**Enforced by:** JVM tests `SubtitleCueLogTest`,
`SubtitleTranslationQueueTest`, `SubtitleTranslationPipelineTest`,
`OnDeviceSubtitleTranslatorTest`, `SubtitlePivotPolicyTest`,
`SubtitleHoldPolicyTest`,
`SubtitleHoldTranslationTest`, `SubtitleSessionSourcePolicyTest`,
`SubtitleModelGateTest`, `SubtitlePackPolicyTest`,
`SubtitleSessionStoreTest`,
`SubtitleAudioLoopTest`, `SubtitlePrefsTest`. The Rust pipeline/lag
constants are **discipline only**.

### 11.3 Audio routing

- `AudioRoutingPolicy` is pure logic: Bluetooth first, then wired/USB,
  each gated by its allowed flag; only capture-capable (`isSource()`)
  devices are input candidates, and `TYPE_BLE_SPEAKER` can never match.
  API 31+ communication-device selection is a separate path from
  `AudioRecord.setPreferredDevice` input selection.
- `AudioDeviceManager.acquireMicrophone`/`releaseMicrophone` are
  synchronised; release restores the prior `AudioManager` mode. A
  Bluetooth-only failure leaves clean state and surfaces
  `mic_bluetooth_unavailable`. No blanket `catch (Throwable)` in routing
  paths.
- `AudioRecordBridge` holds a `volatile AudioRecord` and `stop()` releases
  it only once the capture thread is dead.

**Enforced by:** JVM tests `AudioRoutingPolicyTest`,
`AudioDeviceManagerTest`, `AudioRecordBridgeTest`. Real Bluetooth routing
on hardware is device-verified only.

### 11.4 File transcription and cloud ASR

- On-device by default: chunks planned per `CHUNK_SECONDS = 30` of new
  material over the continuous 16 kHz stream, each cut fitted to the
  quietest point of the last 5 s before the mark when that point is
  trustworthy against the chunk's own noise floor (otherwise the exact
  mark), and each chunk transcribed from 2 s before the previous cut so
  consecutive transcripts overlap and splice (F2-P5); files up to 30
  minutes, per-chunk wait of 10 minutes, a monotonic `opId` guarding
  callbacks, fallback URI schemes restricted to `content` /
  `android.resource`.
- **Cloud ASR is BYOK and belongs to this surface only** (engine choice
  lives on the Models screen; state in the `cloud_asr_*` markers):
  providers `openai` and `groq` (OpenAI-compatible
  `/audio/transcriptions`, ≤ 25 MB per request), `gemini`
  (`generateContent` inline audio, ≤ 14 MB) and custom endpoints, fed
  through the same planned chunk pipeline (the overlap adds ~64 KB per
  request).
- **Fallback is total and visible:** any cloud failure — or cloud
  selected but incompletely configured — transcribes the **whole file**
  on-device and the result screen says so (`file_cloud_fallback`).
- SRT export renders one cue per chunk from the chunk's kept transcript
  span — the raw per-chunk transcript with its overlapped, duplicated
  head spliced out (`FileAudioChunks.spliceOverlap`, transcript assembly
  in the same category as `joinTranscripts`, not post-processing) —
  spanning the kept slice from the previous cut to its own;
  post-processing never rewrites the timed version.

**Enforced by:** JVM tests `CloudAsrClientTest`, `CloudAsrProvidersTest`,
`CloudAsrRequestsTest`, `FileAudioChunksTest`,
`FileAudioChunksSilenceSpliceTest`. The activity flow itself is
**discipline only** (device-verified).

### 11.5 IME — Compose, unfrozen by the maintainer's express order

The IME was frozen until 2026-12-17, when the maintainer expressly
unfroze it for the 1.3.0 migration (decision D1, corrected the same
day: the IME goes to Compose too — total purity, no exceptions). The
five pinned files are gone or converted: `RustInputMethodService` is
Kotlin now, its input view is Jetpack Compose (`ui/ime/`:
`ImeComposeHost` carries the hand-driven lifecycle recipe of the
bubble host, §11.1; `ImeKeyboard` paints the status row, the
dictation card, the record surface and the key row), and
`ime_layout.xml` with its drawables (`bg_ime_key`, `bg_ime_record`,
`bg_dictation_card`) is deleted. The SHA-256 pins in
`scripts/check_repo_hygiene.py` were retired in the same change,
entry by entry, as each file was touched — the sanctioned way to
lift the freeze. The exceptions granted while the freeze stood
remain the record: the mechanical package rename (PR #84), snippet
expansion in the IME (PR #109), the localised IME status (PR #115)
and the final dictionary stage wiring in `commitFinalText`.

What holds the IME's behaviour now:

- The service's native declarations and the callbacks Rust invokes
  by name keep their exact names and signatures (§6) — the class is
  still `.RustInputMethodService`, so the JNI exports do not move.
- `commitFinalText` remains the single delivery funnel: snippet
  expansion (its cache refreshed off the main thread) → trailing
  space unless replacing a selection → `commitTranscribedText`,
  with the edit-observation window opened on what was actually
  inserted. The text it receives has already been corrected inside
  the engine (§8.3). The IME does not record into
  `DictationHistory`.
- Keys fire on DOWN; backspace and space repeat after 400 ms and
  then every 50 ms. Enter performs the declared editor action
  (GO/SEARCH/SEND/NEXT without `IME_FLAG_NO_ENTER_ACTION`) or sends
  a raw ENTER. The post-processing toggle keeps its asynchronous
  usable-check; switching it off mid-refinement cancels the
  refinement and re-delivers the raw transcript.
- The input view's `keepScreenOn` follows the work state, not the
  recording state alone: `ImeComposeHost.pushState` applies
  `ImeUiState.statePanelVisible` (recording or a result pending),
  so the screen cannot sleep during the final transcription and
  refinement stretch either, and is released at rest. No wakelock:
  the flag is the window's own attribute and dies with it.
  **Enforced by:** `ImeWorkStateTest` for the predicate; the host
  application itself is device-verified, like the rest of the input
  view's behaviour below.
- Partials paint in the dictation card (unlike the bubble, §11.1);
  the status line is always localised — the raw engine status goes
  to the log only (PR #115).
- The register selector (the maintainer's proposal of 2026-12-19,
  built 2026-12-20): four house chips — Formal, Casual, Very
  casual, Excited — centred in the panel under the status row, writing the
  active prompt profile through `setActivePromptProfileId`, the
  Style screen's own write. The selected chip follows
  `StyleChips`' preselection rule (the implicit default base reads
  as Casual; a custom profile selects no chip). A register only
  shapes the refinement, so the row renders dimmed and takes no
  taps while the AI Fix switch is off or unsynced
  (`ImeRegisterSelector`).

**Enforced by:** `scripts/check_jni_callbacks.py` and
`scripts/check_jni_parity.py` for the boundary (§6); JVM tests
`NativeSessionPolicyTest`, `SnippetExpanderTest`,
`DictationContextTest` and
`CorrectionLearnerTest` for the funnel's stages. No JVM test drives
the service itself (no Robolectric/Mockito in this project), so the
input view's behaviour — window height, insets per OEM, TalkBack,
first-frame cost — is device-verified under the three-phase
protocol.

### 11.6 Home and navigation

`MainActivity` hosts four bottom-navigation destinations
(`MainDestinations`, default HOME): HOME (Wispr-style cards: stats entry to
Insights, start dictating, today's history), DICTIONARY (dictionary
editor, snippets alongside), STYLE (style contexts and preset prompt
cards), SETTINGS (everything else, grouped Appearance / Voice / Subtitles
/ AI / General). The manifest declares exactly the 10 activities of §1.
**Enforced by:** `MainDestinationsTest`; the inventory itself is
**discipline only**.

## 12. UI and internationalisation

- Java 17 + Android XML layouts; Material 3 DayNight + `DynamicColors`.
  Style with `?attr/color*` / `?attr/textAppearance*` / `@dimen/*`; no
  arbitrary hex literals outside documented overlay scrims and semantic
  status tokens. **Non-transitive R classes:** theme attributes resolve
  via `androidx.appcompat.R.attr.*`, not
  `com.google.android.material.R.attr.*`. Services that render UI wrap
  their context (`ThemePrefs.wrapForNight` +
  `DynamicColors.wrapContextIfAvailable`).
- Minimum touch target **48 dp × 48 dp** everywhere (never
  `android:minWidth/Height="0dp"`), and respect `TouchExploration`.
- **Every new or changed UI string lands in all 6 locales in the same
  change.** FR/IT apostrophes are escaped (`\'`) — an unescaped one fails
  aapt in CI; a literal `%` in a string needs `formatted="false"`. The
  shipped prompt strings (`pp_default_prompt`, `pp_style_formal`,
  `pp_style_casual`, `pp_style_very_casual`, `pp_style_excited`) must stay single XML lines
  with `\n` escapes: AAPT2 collapses literal newlines.
- No un-desugared JDK 11+ APIs (`List.of()`/`Set.of()` and friends) in
  Java app code. No **new** Java sources under `app/src/`: new code is
  Kotlin (the 1.3.0 migration); the Java files tracked when Kotlin
  entered the build are the frozen baseline.

**Enforced by:** `scripts/check_translations.py` — every locale must have
exactly the base's translatable string names (missing or extra names
fail), no blank values, and identical format-placeholder sets; the
no-new-Java rule by `scripts/check_repo_hygiene.py` (check 9). aapt runs
inside the CI builds, and `:app:lintDebug` is a hard gate (§4).
**Discipline only:** the 48 dp rule, the hex rule, the R-class rule and
the desugaring rule (lint catches individual cases, no gate asserts the
rules themselves).

## 13. Legal and packaging verification

- App source is **GPL-3.0-only** (root `LICENSE` carries the GPL-3.0
  text; `license = "GPL-3.0-only"` in both `Cargo.toml` files). The
  upstream-derived parts remain **MIT**: Copyright (c) 2025 Noah Mühl,
  preserved verbatim in `licenses/UPSTREAM-MIT.txt` (the notices' §5
  inventories the byte-identical files). One proprietary dependency is
  sanctioned: **ML Kit Translate**, removed in the relicense and
  deliberately reintroduced by the maintainer's decision of
  2026-12-13 (F-Droid distribution was dropped, and with it the
  constraint that had driven the removal). It stays a proprietary
  Google SDK under its own terms — inventoried in
  `THIRD_PARTY_NOTICES.md` §4 — and the exception covers ML Kit only:
  no other proprietary dependency may be (re)introduced without the
  maintainer's express decision. **The models are not GPL and are never
  relicensed:** Nemotron is OpenMDW-1.1; Parakeet
  TDT 0.6B v3, Parakeet TDT CTC 110M and Canary 180M are CC-BY-4.0;
  SenseVoice uses the FunASR model licence; Whisper Small, Qwen3-ASR and
  Cohere are Apache-2.0; the companion LLM is Apache-2.0. The per-model record is
  `MODEL_LICENSE.md`; never describe a model with another model's licence.
- The legal texts are pinned: the OpenMDW and CC-BY licence texts and the
  upstream NOTICE block inside `MODEL_NOTICE.md` are SHA-256-pinned, and
  both pinned downloads (Nemotron revision `53ce288f…`, Parakeet revision
  `d8d8c32c…`, with their GGUF SHA-256s) must appear verbatim in
  `ModelDownloadCatalog.java`, `MODEL_LICENSE.md` and `MODEL_NOTICE.md`.
- `LICENSE`, `THIRD_PARTY_NOTICES.md`, `MODEL_LICENSE.md`,
  `MODEL_NOTICE.md` and all eleven `licenses/*.txt` must stay byte-identical
  to their packaged copies under `app/src/main/assets/`, and the built
  APK/AAB must contain them at their exact delivery paths, byte-identical
  to the repo sources. Never distribute audio fixtures.
- `ABOUT.md` must contain "GPL-3.0" and must not contain the
  forbidden-claims strings the gate carries (among them any CC-BY-4.0
  naming) — per-model licence detail belongs in `MODEL_LICENSE.md`, not
  in the About text.

**Enforced by:** `scripts/check_license_docs.py` (+ its own tests) in the
gauntlet, and `scripts/verify_artifact_notices.py` on the built artifacts
("Verify debug APK notices" / "Verify release APK/AAB").

## 14. CI and release pipeline

- **`debug_telegram.yml`** ("Debug APK → Telegram"): runs on push to
  `main`/`feat/**`, on pull requests and on `workflow_dispatch`. Its
  validate job runs the gauntlet (§0); the build job then runs
  `assembleDebug`, compiles the instrumented tests
  (`:app:assembleDebugAndroidTest`, hard gate), `lintDebug`,
  `checkNativeAlignment` and the artifact-notice verification. The debug
  APK is sent to the maintainer's Telegram on every non-PR run; on PRs
  both Telegram steps are skipped.
- **`android_release.yml`**: runs on `v*` tag pushes and on
  `workflow_dispatch`, whose `validation_only` input is boolean and
  defaults to `true`. Its validate job also runs the gauntlet.
  Publishing is guarded by one literal condition —
  `startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)`
  — on exactly the Create Release, Upload APK and Upload AAB steps; the
  tag must equal `v<versionName>` from Gradle. Signing identity is
  verified against the committed trust anchor
  `keystore/release-cert.sha256` (keystore, APK and AAB) by
  `scripts/verify_signing_identity.py`; the four signing secrets are
  checked for presence before building, and local clones without the
  keystore build unsigned while a keystore without its env vars fails
  closed. Every CI shell step that pipes through `tee` runs under
  `set -e -o pipefail`.
- **`RELEASE_NOTES.md`** contains only the version being published,
  strictly **125–250 words**; full history lives in `CHANGELOG.md` alone.
- **Release policy (maintainer's standing rule):** every release is a
  **pre-release** until the maintainer has tested it thoroughly on a real
  device; nothing becomes Latest without that test and his explicit
  go-ahead. The workflow creates the release as a **draft** pre-release;
  publishing the draft is the maintainer's manual step.

**Enforced by:** `scripts/check_release_workflow.py` (asserts the
workflow's guard structure, the single Create Release step, the
`validation_only` default, and forbids `gh release`/`git tag`/`git push`
commands elsewhere in the file) and `scripts/check_release_notes.py`
(word range; every version token in the file must be the version being
published — a missing CHANGELOG entry only warns), both with their own
tests and both run in the gauntlet. The pre-release policy is
**discipline only** — it is the maintainer's call at publish time.

## 15. Working rules for agents in this repository

- **Verification is the gauntlet (§0)** — one command, identical locally
  and in CI. In this workspace the Gradle phase goes through the
  maintainer's local route: `GRADLE_CMD=~/workspace/gradle-ns.sh
  scripts/gauntlet.sh`. Real compilation, lint, JVM/Rust tests and
  signing verification happen in GitHub Actions; the Python gates and
  `cargo fmt --check` also run locally.
- **Branch flow:** every task lands on its own
  `feat/*`/`fix/*`/`refactor/*`/`chore/*`/`docs/*` branch with its own
  pull request. Pushing the branch and opening the PR needs no separate
  approval; **merging and deleting the branch are the maintainer's call
  each time**, even with green CI.
- **Commits:** conventional, imperative, English, no trailing period
  (`feat:`, `fix:`, `chore:`, `ci:`, `docs:`, `refactor:`, `build:`).
- **Internal working documents are local only.** The work tracker
  (`progress.md`), `PROGRESS.md`, `plan.md` and `docs/test-contract.md`
  live in the gitignored `internal/` folder of the working clone, never
  in this repository. When `internal/progress.md` exists, read its §1 and
  its closing section (the tracker's §8, next exact action) before making
  changes, and update it in the same working session as any code or
  layout change.
- **Frozen surfaces:** Rust (§7) is out of scope unless the maintainer
  expressly asks. The IME was frozen until the maintainer expressly
  unfroze it for the Compose migration (2026-12-17); it is ordinary
  code now, with §11.5 as its contract. Never weaken or `@Ignore` an
  existing test to make a change pass.

**Enforced by:** `scripts/check_repo_hygiene.py` keeps the internal
documents and other local-only paths out of git (§5). The rest of this
section is **discipline only** — it is the working agreement, and CI
cannot hold it for you.

## 16. Discipline-only inventory

Honest list of load-bearing rules that still rest on discipline alone.
Everything mechanizable that used to sit here — JNI callback
names/signatures (§6), the NDK version sync (§3) and the
`allowBackup`/extraction-rules posture (§4) — gained its gate with
the gauntlet; what remains has no known cheap machine check:

1. **JNI load order (§6)** — the pattern is uniform in code; no test
   pins it.
2. **Pipeline routing (§8)** — the fixed shape is enforced where a
   surface has tests; surfaces without tests hold it by discipline.
3. **Download/activation flow internals (§9)** — no Robolectric/Mockito
   exists in this project; device verification covers it.
4. **Device-verified behaviour (§11)** — One UI inset quirks, real focus
   events, Bluetooth routing on hardware, the file-transcription
   activity flow.
5. **Subtitle lag constants (§11.2)** — changing them safely needs
   device testing, not a gate.
6. **"Rust never sees an API key" (§10)** — holds because no credential
   filename exists in the Rust tree.
7. **No-account / no-telemetry posture (§1)** and the **pre-release
   policy (§14)** — product commitments, held by the maintainer.
8. **The cargo-ndk pin (§3)** — lives only in the workflows.

## 17. Project skill set

The set under `skills/` is part of this project, not an external
extra (provenance and pins: `skills/PROVENANCE.md`). Apply it as
standing practice, continuously:

- Kotlin and Compose work: `kotlin-api-design`,
  `kotlin-concurrency-and-flow`, `kotlin-control-flow`,
  `compose-state-and-effects`, `compose-component-design`,
  `compose-animations`, `compose-performance`,
  `compose-ui-testing-patterns`.
- Material 3 Expressive UI: `m3-expressive-compose`, checked
  against material3 1.5.0 — this project's pin.
- UI/UX design review and redesign: `ui-ux-pro-max` (design
  intelligence: UX guidelines, hierarchy, stack guidance for
  Jetpack Compose). Its generic palettes and styles yield to the
  house material — Verdigrís, M3 Expressive, Frosted Glass —
  wherever they diverge; the skill judges structure and
  attention, the house owns the look.
- LiteRT-LM work (the LLM stage): `litert-lm`, Google's official
  skill for the runtime — Engine/Conversation lifecycle, .litertlm
  models, backends and the manifest entries.
- Rust work (the ASR glue and aura-core): `rust-skills`, the
  rule set for the project's pinned toolchain (Rust 1.100,
  2024 edition) — idioms, error handling, ownership, perf.
- Architecture and SOLID review: `clean-code-principles` —
  the design-principles check for refactors and new structure.
- Dead-code sweeps: `sweep-code` — reachability-proven removal,
  never deletion by guess.
- Every change: `simplify-changes`, the playbook of the house rule
  — fewest lines, no unnecessary comments, no slop.

A full-project review with this set is a standing stage of the
process: run it over the combined result of a pass; findings become
new pieces with their own branch and PR, never hot patches.

## 18. Progressive extraction of the overlay service (S1)

Decision of the maintainer, 2026-12-20 (tanda C, S1):
`FloatingOverlayService` — the repository's largest class, where
session state, UI, persistence and native coordination meet —
shrinks monotonically, by touch, never by a dedicated partition
front:

- Every piece that touches one of the service's responsibilities
  extracts that responsibility, with its tests, in the same PR.
- No new responsibility enters the service: anything new is born
  outside it, as its own component, from its first line.
- What a piece does not touch stays as it is; extraction follows
  the work, not a plan of its own.

The first extraction under this norm is the microphone-routing
zone (M8): its ownership and reference-counting policy is born as
a pure, JVM-tested arbiter the Android-facing manager delegates
to. The class is expected to be smaller after every piece that
touches it than before; a change that grows it needs its reason
stated in the PR.

## 19. Persistence honesty (S3)

Decision of the maintainer, 2026-12-20 (tanda C, S3): a write's
result is never silently discarded at the persistence layer's
boundary. Concretely, for every store, marker helper and import
path in the app:

- The function returns the write's outcome to a caller who can
  surface it, **or** verifies by re-reading (the pattern
  `SecureCredentialStore.store` already used), **or** retries once
  and logs a named error.
- An in-memory cache or report may only affirm a state a
  confirmed write (or a re-read) established: caches follow
  confirmed writes, never precede them, and a failed write
  invalidates the cache it would have fed.
- An asynchronous completion distinguishes success from failure
  in what it hands its caller.
- A delete of security material (a legacy plaintext key) is
  verified absent before any migration declares itself done.
- A function that returns a collection as "the stored state"
  returns what the disk holds: on a failed write it re-reads
  rather than returning the un-persisted in-memory list.

**Enforced by:** discipline plus the per-store JVM tests; the
pattern piece that established this section (tanda C, S3)
brought `SettingsManager`'s caches, `BackupArchive.apply`,
`SecureCredentialStore`'s legacy migration, `VerifiedInstalls`,
`CorrectionLearner`, `DictationHistory`, `NotesStore`,
`MarkerIo` and `LocalLlmModelStore` under it.
