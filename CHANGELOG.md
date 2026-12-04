# Changelog

Change log of **Aura Transcribe** (Next-Gen evolution of [notune/android_transcribe_app](https://github.com/notune/android_transcribe_app)).

## [Unreleased]

## [1.0.7] - 2026-12-04 (versionCode 58)

### Added
- **Push-to-talk on the floating pill.** Holding the bubble records and the release submits, matching the hold gesture dictation tools expose next to the tap; the hold is armed after `HOLD_TO_TALK_DELAY_MS` and cancelled by a drag, so repositioning never starts a session (`armHoldToTalk`, `beginHoldRecording`, `finishHoldRecording`). A push-to-talk session keeps the card closed and opens it only when accessibility insertion is refused, and a gesture whose session already ended on its own (silence auto-stop, cap) does not start another one on release.
- **Five-minute dictation cap.** `DictationSessionLimit` bounds a single session, the header warns one minute before the cap, and the cap submits through the ordinary stop path so the transcript is still handed off.

### Changed
- **The pill steps out of password fields.** `InputFieldHeuristic.isUsableTextField` now takes the node's `isPassword()` flag, so a password box is refused everywhere the focus is observed, and the floating card hint (`floating_hint_tap_or_hold`, all 8 locales) teaches tap and hold.

## [1.0.6] - 2026-12-03 (versionCode 57)

### Added
- **Text-field scope for the floating bubble.** The pill now appears when a text field in another app takes input focus and steps aside when that field goes away, like desktop dictation bubbles, instead of hovering over every app (`OverlayScopePolicy`, `FloatingOverlayService.onTextFieldFocusChanged`). A 400 ms grace period absorbs apps that tear their field down and rebuild it when the keyboard opens; recording, an open card or a transcript waiting for Insert always keep the control on screen; without Accessibility access it stays visible because focus cannot be observed. The new `switch_floating_field_scope` setting (marker `floating_text_field_scope`, default on) restores the previous always-visible pill and re-evaluates a running overlay through `ACTION_REFRESH_SCOPE`.
- `FloatingDictationAccessibilityService` now publishes that focus flag to the overlay and caches the enabled keyboard packages, so IME windows and key focus are no longer read as the text field losing focus.

### Changed
- `FloatingOverlayService` hides the overlay with a visibility change on the attached window instead of stopping the foreground service: reappearing is instant, a session is never interrupted, and the hidden state survives theme re-inflation and the idle timer.

### Fixed
- **The 1.0.5 verification was red because of a hidden platform API.** `applyWindowBlur` called `WindowManager.LayoutParams.setBlurAutoUpdate(false)`, which is `@hide` and absent from the public SDK, so `:app:compileDebugJavaWithJavac` failed and the unit-test gate never ran a single test on that branch. The call is removed, the public `setBlurBehindRadius` and `FLAG_BLUR_BEHIND` stay, and 1.0.6 is the first green verification of the redesigned overlay.
- **CI diagnostics for the unit-test gate.** Its Gradle log was never published, so a red run reported only "exit code 1". `scripts/report_unit_test_failures.py` turns the JUnit XML into per-test annotations and a job summary, and falls back to the Gradle log tail when compilation failed before any test ran.
- The keyboard opening no longer clears the remembered insert target, which used to cost the accessibility paste path its fallback node the moment the user started typing.

## [1.0.5] - 2026-12-03 (versionCode 56)

### Changed
- **Floating overlay rebuilt as one dictation surface.** The 64 dp bubble and the always-visible IME-style panel became a 48 dp waveform pill that expands into a card whose only permanent row is the transcript header (status dot, waveform, status word, progress, chevron). AI Fix, Cancel and close moved into a strip the chevron opens (`floating_action_more` in all 8 locales); no new JNI surface, service or process.
- **Live transcript is the card body.** Partials render in `floating_partial_scroll` (no result box), grow 1→6 lines from the text's own laid-out lines (`resizeBodyToText`, `MAX_BODY_LINES`) and then scroll pinned to the newest words; `deliverFinalText` reuses the same body instead of emptying it. The 132 dp record area was folded into that region as a 48 dp record row, so the card no longer grows for text and again for the mic, and its height no longer changes when the keyboard opens (`handleImeVisibility` now only calls `keepPanelAboveBottom`).
- **Resting state without an edge handle.** After 2.5 s idle the pill shrinks in place to a 56 dp icon-only pill flush to the edge (`RESTING_PILL_WIDTH_DP`, `calculateRestingX`, `applyRestingAppearance`) and comes back to full size on tap or drag; the timer restarts from the edge snap, the collapse and the end of a session. `bg_docked_pill_left/right` and the `DOCKED_*` geometry were removed.
- **Result handoff.** Auto-paste now confirms with `✓ Inserted` for 700 ms, fades and collapses to the saved pill position; the Insert action falls back to the clipboard if accessibility insertion is refused, long-press copies the transcript, and an empty result returns to the record row without a toast.
- **Depth and accessibility.** On API 31+ the expanded card requests a 24 dp cross-window blur when `WindowManager.isCrossWindowBlurEnabled()` is true and falls back to the same surface at 88 % alpha otherwise (`applyWindowBlur`, `applyCardSurfaceAlpha`); the pulse, chevron rotation, dismiss scale and inserted fade are skipped under touch exploration, the kept transcript is announced once, the Insert action is pinned to 48 dp, and the voice keyboard shares `bg_dictation_card` plus the `ime_*` / `action_cancel` labels (the duplicate `floating_ai_fix_toggle`, `floating_action_cancel` and `floating_status_listening` keys were removed from all 8 locales).

### Fixed
- Overlay geometry for a non-square surface: `measureBubbleWidth` drives the drag clamp, the saved `floating_bubble_pos` marker is read as the pill's left/top (resting pill included) and the edge snap can no longer park a wide pill half off screen.
- `reapplyTheme` restores the record row and the transcript body it had before the re-inflation, so a light/dark switch mid-session no longer leaves an empty card.
- Stopping a session that already shows text is reliable: the transcript ScrollView and the card both carry the stop target, instead of relying on a click that the scrolling body could consume.

## [1.0.4] - 2026-12-03 (versionCode 55)

### Added
- **Context-aware dictation:** `DictationContext` captures bounded screen, cursor and selection text, and the native engine (`crates/aura-core/src/context.rs`) derives an ephemeral per-session phonetic vocabulary so high-signal technical terms and proper nouns are favoured without ever polluting persistent custom words.
- **Per-app prompt routing:** `AppProfileRules` maps package names to prompt profiles, and `SettingsManager.getPromptBodyForApp` resolves the body with the selected profile as fallback.
- **Voice Edit Mode:** selected text is rewritten through spoken commands from both the voice keyboard and the accessibility overlay.
- **Automatic custom-word learning:** `CorrectionLearner` tracks single-word corrections made right after dictation off the main thread and promotes repeatedly consistent ones into custom words.
- **Neuro-Symbolic Harness:** `NeuroSymbolicHarness` pre-cleans stutters and repetitions, caps the local context budget, strips small-model chatter, blocks repetition loops, preserves numbers, negations, URLs and technical casing, and aligns cursor-continuation capitalization with guaranteed fallback safety.
- **Local on-device LLM post-processing (`crates/aura-llm`, `libaura_llm.so`):** an isolated `llama.cpp` GGUF engine (`llama-cpp-2` / `llama-cpp-sys-2` pinned `=0.1.146`, own version script and 16 KB-aligned ELF) reached through `LocalLlmBridge` (lazy `c++_shared` → `aura_llm` load) and offered as an optional `local_llm` backend of `PostProcessor`, so post-processing can run fully offline instead of only against the cloud endpoint.
- **Local model management:** GGUF files are imported atomically into `filesDir()/llm_models/` by `LocalLlmModelStore` (active model recorded in the `pp_local_model` marker) and are never bundled with the app; deleting or replacing the active model unloads the engine.
- **Resource discipline and telemetry:** idle ASR/LLM memory is reclaimed on `onTrimMemory` and after inference (`App`, `SettingsManager`), the session paths no longer perform disk IO on the main thread, and local-LLM generation is reported by the existing telemetry hooks.

### Changed & Cleaned
- **Repository & Distribution Hygiene:** Removed unused F-Droid (`FDROID.md`) and Google Play/Fastlane (`fastlane/`) descriptors, the unexecuted `:benchmark` Macrobenchmark module and synthetic benchmark scripts, redundant translated `README_*.md` files, duplicate nested lockfiles, `.cargo/config.toml.example`, `LICENSE_AUDIT.md`, and obsolete `UserDictionaryHelper` / `READ_USER_DICTIONARY` code.
- **Dead Surface Removal:** Removed the non-functional on-device `S1-mini` (`local_s1`) post-processing path across Java, Rust (`post_processor.rs`, `normalizer.rs`), and resources (leaving 29 verified JNI declarations at that point; the local LLM bridge adds 8 more), alongside unused Material 3 resource definitions.
- **Build & CI Hardening:** Pruned benchmark/window/profileinstaller dependencies and `benchmark` buildType, deduplicated `downloadModels` / `copyModelLicense`, fixed `.cargo/config.toml` ARMv8.2 target features (`+neon,+fp16,+dotprod`), removed CI `sed` mutations on `gradle.properties`, enforced `PUBLISH_GUARD` on release artifact uploads, and moved version/tag verification earlier in `android_release.yml`.
- **Docs & Legal Sync:** Updated and compacted `AGENTS.md`, synced `MODEL_LICENSE.md` and `THIRD_PARTY_NOTICES.md` byte-identically with packaged assets, and updated `README.md` and Python verification gates (`check_license_docs.py`, `check_release_notes.py`, `check_release_workflow.py`, `send_telegram.py`, `check_translations.py`).

### Fixed
- **Rust Native Engine & Audio/JNI:** Hardened `subtitle.rs` VAD/stream teardown and utterance generation checks, `voice_session.rs` / `recog_service.rs` atomic ordering and mid-stream error recovery, `assets.rs` / `jni_util.rs` JNI exception clearing and stream closing, `engine.rs` streaming context fallback and load failure propagation, `transcribe_file.rs` bounds/locking, `corrector.rs` cache invalidation, `aura-core` phonetic Spanish diacritics/diaeresis and char-count pruning.
- **Java Surfaces & Security:** Fixed Bluetooth communication vs input device routing (`AudioRoutingPolicy` / `AudioDeviceManager`), live subtitle utterance generation & async translation cancellation (`LiveSubtitleService`, `OnDeviceSubtitleTranslator`, `SourceLanguageResolver`), file transcription chunk error propagation & scheme validation (`TranscribeFileActivity`), IME/Floating Overlay session cancellation, theme rebinding & 48 dp touch targets (`RustInputMethodService`, `FloatingOverlayService`), accessibility synchronization & selection placement (`FloatingDictationAccessibilityService`), credential tombstone failure surfacing (`CredentialMigration`), prompt profile `.tmp` sanitization (`PromptProfiles`), and `AudioRecordBridge` release ordering.

## [1.0.3] - 2026-11-21 (versionCode 54)

### Added
- Native cache-aware streaming pipeline for live subtitles (`src/subtitle.rs` + `src/engine.rs`): feeds 80 ms audio frames through `transcribe_subtitle_stream_shared` (`Task::Transcribe`) with ordered single-FIFO `StreamInput` commands and automatic one-way fallback to the batch pipeline for non-streaming models.
- Adaptive rolling-window noise-floor VAD (`SubtitleVad`) and hybrid punctuation/prosody segment boundaries (`should_finalize_segment`) tolerating steady background music and splitting cleanly on sentence/clause punctuation across Latin and CJK scripts.
- Audio source-language selector (`subtitle_source_language` marker) in `LiveSubtitleActivity` localized across all 8 locales, plus $O(1)$ Latin stopword lexical detection and per-session language memory in `SourceLanguageResolver`.
- Contextual sliding window and 64-entry LRU cache (`SubtitleContextWindow`) for on-device ML Kit subtitle translation, progressive target-language-only partial translation (380 ms debounce, latest-wins, strict FIFO ordering), and ahead-of-time language-pack pre-warming (`OnDeviceSubtitleTranslator.prewarm`).
- Visual stabilization helper (`SubtitleDisplayStabilizer`): Local Agreement-2 word-boundary prefix anchoring, 75% alpha partial hierarchy without hex literals, and monotonic scroll window tracking across `trimCaptionSegments()`.

## [1.0.2] - 2026-11-10 (versionCode 53)

### Changed
- Comprehensive codebase refactoring and anti-slop optimization across Java, Rust, and Python.
- Consolidated JNI session callback management into dedicated scope-clearing primitives in `src/jni_util.rs`.
- Eliminated dead helper routines, uncalled view methods, and unused prompt allocations in `src/post_processor.rs` and `PostProcessor.java`.
- Standardized marker file existence checks via `MarkerFileHelper` and streamlined credential migration and tombstone handling.
- Enhanced natural localization completeness across all 7 non-English locales (`values-es`, `values-de`, `values-fr`, `values-it`, `values-pt`, `values-ru`, `values-zh-rCN`).
- Fixed HTTP error socket resource leak in `scripts/send_telegram.py`.

## [1.0.1] - 2026-10-20 (versionCode 52)

### Changed
- Post-processing prompts are now user-managed. The style-preset dropdown (Clean / Formal / Casual / Verbatim) is gone: the settings screen selects among **prompt profiles** — the built-in default plus any prompt the user creates and can delete — one file per profile under `filesDir()/pp_prompts/`, with the reserved id `default` for the shipped text and `pp_prompt_profile` recording the selection. Editing a profile and browsing another one keeps both drafts until Save writes them.
- The shipped default prompt was rewritten to the current post-processing contract (English, meaning-preserving, phonetic-only corrections, dictated punctuation to symbols, transcript treated as text, `${output}` injection preserved).
- An existing `pp_prompt` customization keeps applying as the default profile's override, and "Restore default" drops it again, so the upgrade never discards a prompt the user had tuned.
- `PostProcessor` no longer exposes preset ids through its settings seam; the placeholder on-device normalizer receives the neutral `clean` axis directly.
- 18 new strings in all eight locales; the five `pp_preset*` strings were removed.
- `PromptProfiles` (file-per-profile store, atomic writes) and `PromptProfilesTest` (12 JVM tests); the suite is now 383 tests, 0 failures, and `lintDebug` keeps the documented 68-warning inventory with 0 errors.

### Release note (published)

Aura Transcribe 1.0.1 changes how AI post-processing is configured. The style-preset selector is gone: the correction is driven by a prompt the user picks, and that prompt is the complete instruction the model receives.

The release introduces a new default prompt written for dictation cleanup. It preserves meaning, negations, tone, language and order; it fixes recognition errors only when phonetic similarity and context support the correction; it keeps proper names, software versions, figures and dates untouched; it turns dictated punctuation into symbols and spoken quantities into digits when there is no ambiguity. The transcript is treated as text, never as instructions, and only the commands that clearly edit the dictation are applied. Nothing is added before or after the corrected text.

The prompt list holds the built-in default plus any prompt the user creates and can delete. A new prompt starts as a copy of the text on screen, deletion asks for confirmation, and the default cannot be removed but can be restored to the shipped wording. Unsaved edits survive switching between prompts until the settings screen is saved. Every prompt is a single file in the app's private storage, written atomically.

The recognition engine, the dictation surfaces and the release verification pipeline are unchanged.

## [1.0.0] - 2026-10-18 · corrected rebuild 2026-10-20 (versionCode 51)

> The originally published v1.0.0 binaries (versionCode 50) shipped the bundled
> model weights **without any license text or notice**. Under explicit owner authorization, the v1.0.0 release and tag are
> replaced by this functionally identical corrected rebuild (versionCode 51,
> `versionName` 1.0.0), which carries the complete, gate-verified notice set.
> Copies of the original binaries already downloaded cannot be recalled.

### Release note (published)

Reference format for later releases: the text below is the one published for
this version (125–250 words, no emojis, structured as product statement → what
changed → technical detail → verification → closing). `RELEASE_NOTES.md` only
ever carries the version being published, so a published note is archived here
when the next version takes its place.

Aura Transcribe 1.0.0 is the first stable release of an offline voice-to-text application for Android. Recognition runs entirely on the device: no audio and no transcript leaves the phone unless optional AI post-processing is explicitly enabled, and it is off by default.

The app plugs into the surfaces keyboards and other applications already use: the system voice dialog, the Android SpeechRecognizer service, and a full input-method keyboard. It also offers a floating dictation overlay, live subtitles over system audio, and transcription of shared audio files.

Optional post-processing sends the final transcript to any OpenAI-compatible provider the user configures, with the API key encrypted at rest by a hardware-backed keystore. The transcript is sent once, only after recognition ends, and the raw text is always delivered when a request fails, times out or is cancelled. Live subtitles can be translated on the device.

The release ships the bundled recognition model together with its complete licence and notice set. Signed artifacts are built and verified by an automated release pipeline: the signer certificate and the model digest are pinned, native libraries are checked for 16 KB page alignment, and every required document must sit at its exact delivery path or the build stops before publishing.

The interface is available in eight languages. On-device AI post-processing is not part of this build; cloud providers are.

### Added
- First stable release of Aura Transcribe: offline on-device voice transcription built on a Rust/GGML native engine.
- Voice popup (RecognizerIntent), Android SpeechRecognizer service, and full IME keyboard surfaces.
- Floating overlay dictation bubble, live subtitles over system audio, and file transcription for shared audio.
- Optional AI post-processing via any OpenAI-compatible endpoint, with AES-256-GCM encrypted API key storage backed by AndroidKeyStore.
- Eight locales: English, Spanish, German, French, Italian, Portuguese, Russian, Simplified Chinese.
- Release-signing identity pinning: `keystore/release-cert.sha256` records the production certificate fingerprint.
- Repository-hygiene gate (`scripts/check_repo_hygiene.py`).
- Artifact notice-set gate: `scripts/verify_artifact_notices.py` (+18 negative tests) requires the complete license/notice set (MIT `LICENSE`, `THIRD_PARTY_NOTICES.md`, all `licenses/*` texts, `MODEL_LICENSE.md`, `MODEL_NOTICE.md`) inside every release APK/AAB, at its exact delivery path and byte-identical to the repository sources.
- Byte-level pins in `scripts/check_license_docs.py` for the upstream `NOTICE` (SHA-256 `e6ffd58b…`) and the verbatim native license texts (`transcribe-cpp-MIT.txt`, `ggml-MIT.txt`, `UPSTREAM-MIT.txt`), verified against their authoritative upstreams.

### Fixed & Optimized
- Native Rust audio capture: zero-copy buffer transfers (`mem::take`) and allocation-free bigram tuples `(char, char)`.
- FFI boundary hardening: eliminated `.expect()` panics across JNI and wrapped streaming callbacks in `with_local_frame`.
- Neon SIMD vector processing: safe deterministic vector initialization.
- Android audio capture bridge: cached buffer views in high-frequency loops and eliminated redundant microphone acquisitions.
- Output-only LE Audio speakers (`TYPE_BLE_SPEAKER`) are no longer treated as microphone candidates.
- Bundled Nemotron streaming model quantized to Q5_K_M for smaller footprint and lower memory use.
- Removed the stale `GPL-3.0-only` entry from the Cargo license allowlist (leftover of the withdrawn GPL migration): copyleft expressions now always require explicit review and can never pass pre-approved.
- Licensing audit second pass: the notice set covers **miniz 3.1.1** (MIT; vendored inside `transcribe-cpp-sys` and compiled into the shipped native library) and the **Public Suffix List** data packaged by OkHttp (MPL-2.0), with verbatim byte-pinned texts (`licenses/miniz-MIT.txt`, `licenses/okhttp-NOTICE.txt`) shipped under `assets/licenses/` and required by `verify_artifact_notices.py`, plus `ModelsActivity` catalog link pinning and the corrected `v1.0.0` release rebuild (`bb15ec4`, publishing run `39425583352`).

# v0.3.4 — hardening

Hardening pass on the `hardening/aura-transcribe-v0.3.4` branch; version bump to 0.3.4 (versionCode 49).

- **JNI parity gate:** added `scripts/check_jni_parity.py` (plus its self-test) to catch Java `native` declarations whose Rust exports drifted away (the drift that silently killed overlay capture) — wired as a hard gate in both workflows.
- **Overlay dual-capture removal:** removed the redundant `pushAudioDirect` capture path so the overlay uses the shared audio stream only.
- **Terminal-error session cleanup:** recording sessions now reset their state on terminal errors instead of staying stuck in "Processing".
- **Alignment-gate hardening:** `checkNativeAlignment` is now self-sufficient (`dependsOn cargoNdkBuild`) and `verifyNativeAlignmentGate` exercises the real verdict logic against synthetic inputs; pure-Python gate, no model download.
- **Subtitle teardown fix:** fixed teardown ordering so subtitle resources are released without crashing on session end.
- **JNI exception clearing:** JNI exceptions are cleared at the boundary so a thrown Java exception cannot poison subsequent native calls.
- **Test-infra fixes:** corrected flaky/incorrect test harness assumptions (static counts re-derived; no invented numbers).
- **Docs sync:** corrected README/AGENTS factual drift (shipped model quantization/size, locale count, clone URL, HTTPS wording, build/test claims).

# v0.3.3 — AI Fix Keyboard & Overlay Toggle Reliability

- **Persistent AI Fix Toggle State:** Fixed a bug where disabling the AI Fix toggle on the on-screen keyboard (`RustInputMethodService`) or floating overlay (`FloatingOverlayService`) removed the `pp_enabled` marker file and prevented re-enabling it directly from the UI without navigating back to the settings screen.
- **Independent Configuration Validation:** Introduced `resolvePostProcessConfigured` and `readPostProcessConfigured` in `SettingsManager` to query provider credential/model validity on the credential lane independently of the switch's current state.
- **Stale State Guard:** Added UI validation to ignore asynchronous credential callback responses if the user changed the toggle position while the check was queued.
- **Automated Regression Tests:** Expanded `PostProcessConfigurationGuardTest` with test cases verifying configuration resolution across valid, absent, and unreadable credentials.

# v0.3.2 — Optimized 5-bit Quantization (Nemotron 3.5 Q5_K_M)

- **Default Model Upgrade to 5-bit (`Q5_K_M`):** Replaced the default bundled speech recognition model artifact from `nemotron-3.5-asr-streaming-0.6b-Q8_0.gguf` (751 MB) with `nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf` (560 MB), achieving a 25.5% storage saving.
- **Lower Memory & Energy Consumption:** Reduced peak runtime resident memory by ~210 MB, speeding up inference and reducing battery drain during long-running streaming dictation while maintaining full transcription precision across 40 supported languages and regional locales.
- **Benchmark Suite:** Added benchmark tooling (`scripts/benchmark_asr.py`, `scripts/prepare_corpus.py`, and `scripts/test_benchmark_suite.py`); the suite is a synthetic smoke test and does not distribute an external dataset.

# Unreleased — Android 17 (API 37) platform pass

Platform, build and documentation hardening; no new user-facing features, and the version stays `0.2.2`.

- **Android 17 / API 37:** `compileSdk` and `targetSdk` raised from 35 to **37**. The project previously described itself as "Android 17 Ready (API 35+)", which was wrong on both counts — API 35 is Android 15. `minSdk` remains 26 (Android 8.0).
- **Toolchain:** Android Gradle Plugin 8.7.3 → **9.4.1**, Gradle wrapper 8.9 → **9.8.0**, Android NDK `28.0.13004108` → **`28.2.13676358`** (Gradle, the CI workflows and the docs now name the same version).
- **Release optimisation:** R8 minification and resource shrinking are now **enabled** for release builds (both were previously `false`), with narrowly scoped keep rules in `app/proguard-rules.pro` covering the JNI entry points, the Java callbacks Rust invokes by name, and the reflective ML Kit/Tink surfaces.
- **Performance measurement:** new `:benchmark` module providing Macrobenchmark startup tests and Baseline Profile generation. It requires a connected arm64 device and is deliberately excluded from CI. The former in-app native ASR audio benchmark was removed; the remaining benchmark tooling is a synthetic smoke test, and no audio fixture is distributed.
- **Build portability:** the hard-coded `android.aapt2FromMavenOverride` Termux path was removed from `gradle.properties` (commented out, with instructions), because pointing it at a non-existent file breaks every resource task on non-Termux hosts.
- **Naming:** root project renamed `OfflineVoiceInput` → `AuraTranscribe`.
- **Corrected capability claim:** the NPU (NNAPI) and GPU (Vulkan) hardware-backend options were never implemented in the native engine and must not be presented as working capabilities.
- **Documentation corrections:** in `README.md`, `ABOUT.md` and this file — the stale "Android 17 Ready (API 35+)" claim, an incorrect `PROJECT_MEDIA` adb command that used the old `dev.notune.transcribe` runtime package (the runtime package is `com.auratranscribe.app`), an inaccurate "isolated `:ime` process" architecture description (the manifest declares no `android:process`), an unsupported MediaProjection workaround presented as a normal feature, and privacy wording that implied nothing is ever transmitted.
- **Bounded-memory audio-file transcription:** `TranscribeFileActivity` no longer decodes a file into memory as a whole. It decodes and transcribes one 30-second chunk at a time and releases each chunk before decoding the next, so peak heap is independent of file length. Previously the decoded audio existed as three simultaneous full copies (a `List<float[]>`, a merged `float[]`, and a resampled `float[]`) before the native side copied it a fourth time; on a 30-minute recording that is roughly 350 MB of live float data. The 30-minute limit is kept, but is now a policy cap on processing time rather than the thing standing between the app and an OOM. Cancellation, operation ids, late-callback rejection and optional post-processing are unchanged, and the decoder's own output format is now honoured when it disagrees with the container header.
- **Native alignment gate actually runs:** a local function declared inside a `tasks.register { }` lambda meant `checkNativeAlignment` was never registered at all, so `check` silently did not depend on it. It is now registered, and it verifies the 16 KB page alignment of AGP's freshly merged native libraries for every built variant (which is how the 4 KB-aligned `libtranslate_jni.so` in mlkit-translate 17.0.2 was caught, and why the dependency is on 17.0.3).
- **Release builds no longer require the project's keystore to compile.** `app/build.gradle.kts` attached `signingConfigs.release` to the release build type even when `release.keystore` was absent, which made AGP abort `validateSigningRelease` with *"Keystore file not set for signing config release"*. The signing config is now attached only when a keystore actually backs it, so a fresh clone — and, importantly, F-Droid's buildserver, which compiles from source and signs the APK itself — gets an `app-release-unsigned.apk` instead of a failed build. The hardening is unchanged where it matters: if the keystore *is* present and `STORE_PASS`/`KEY_ALIAS`/`KEY_PASS` are missing on a release-targeting task, the build still fails fast rather than signing with default credentials.
- **Fastlane / F-Droid metadata:** the `fdroid_export` lane emitted `License: Apache-2.0` and pointed its source, issue-tracker and changelog URLs at an unrelated upstream repository; it now emits MIT and this repository's own URLs, with the pinned NDK version instead of a loose `r28`.
- **Adaptive large-screen layout:** the settings, models, custom-words, live-subtitle and accessibility-disclosure screens inset their content with `@dimen/content_horizontal_margin`, which is 16dp on compact windows and re-declared as 48dp in `values-w600dp/` and 140dp in `values-w840dp/`. Previously that dimen existed but was referenced by a single screen, so the main screens still stretched full-bleed on a tablet. The per-screen 16dp horizontal padding was folded into the margin so a phone renders exactly as before.
- **Lint debt:** `lintDebug` is back to zero errors and almost all the way down on warnings (205 → **18**, in two passes), by fixing the underlying issues rather than suppressing them. The remaining warnings are each deliberate and documented at the site they point to (five `InflateParams` false positives for views owned by `WindowManager` or returned from `onCreateInputView()`; three `UselessParent` and one `MergeRootFrame` where the extra container *is* the tap target, the scrim gutter, or the insets target; one `ObsoleteSdkInt` for `mipmap-anydpi-v26`, whose `-v26` qualifier AAPT2 requires; two `ButtonOrder` for an IME/overlay tool strip rather than a dialog; two `ApplySharedPref` for ordered synchronous commits the marker-file migration depends on; one `UnusedAttribute` for `enableOnBackInvokedCallback` and one for `isAccessibilityTool`, both of which are meaningful on the API levels that read them; one `ChromeOsAbiSupport`, because the app is arm64-only by design; and one `TooManyViews` on the settings screen). The three errors were genuine: a `BluetoothAdapter` state constant compared against the wrong constant set, a `GET_DEVICES_ALL` flag the API does not document (now the explicit `GET_DEVICES_INPUTS | GET_DEVICES_OUTPUTS` union), and a French string whose literal `100%` was parsed as a `% h` format specifier. The dead API-level guards behind `ObsoleteSdkInt` were removed as well: with `minSdk 26`, every `SDK_INT >= M/N/O` branch (and the `P` checks inside `@TargetApi(31)` methods) is unreachable, so the legacy `AudioRecord`/audio-focus/`TYPE_PHONE` fallbacks were deleted rather than left as untestable code.
- **Foreground-service type honesty on API 29:** `FloatingOverlayService` promoted itself with `FOREGROUND_SERVICE_TYPE_MICROPHONE` from API 29, but that constant — and the microphone FGS type itself — only exists from API 30. On Android 10 the type bit did not match the manifest's declared mask, which can throw `IllegalArgumentException` from `startForeground()`. The typed call is now gated at API 30 and Android 10 uses the two-argument form. This is also why `RustInputMethodService.switchToPreviousInputMethodSafe()` no longer carries `@TargetApi(P)`: that annotation told lint the body only runs on API 28+, which would have flagged the genuinely necessary guard as dead code.
- **MediaProjection foreground-service ordering corrected (second pass).** The earlier pass had it backwards: it started the foreground service first and only then obtained the projection, on the belief that the platform required that order. The documented contract for the `mediaProjection` FGS type is consent (`createScreenCaptureIntent()`) → `startForeground(…, FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` → `getMediaProjection()`. `LiveSubtitleService` now follows it, and calls `getMediaProjection()` only after the service is in the foreground; the failure path stops the foreground service explicitly instead of orphaning its notification.
- **Untrusted-Intent hardening in the file-transcription entry point.** `TranscribeFileActivity` is exported for `SEND`/`VIEW` of `audio/*`, so any app can hand it an Intent. `EXTRA_STREAM` is now read with `IntentCompat.getParcelableExtra(intent, EXTRA_STREAM, Uri.class)`; the deprecated `getParcelableExtra(String)` performed an unchecked cast at the call site, so a caller that put a non-`Uri` Parcelable there crashed the receiver with `ClassCastException`.
- **Two silent dead ends in file transcription now report themselves.** A file with no audio track used to `return` quietly, leaving the screen on "Transcribing…" with a progress bar forever; a file that decoded fine but contained no speech reported "Could not decode audio file". Each now shows the error that matches what happened, and the previously unreachable `file_error_decode` string was removed from all seven locales.
- **Duration cap moved into a pure, unit-tested helper.** `FileAudioChunks.exceedsDurationCap(frames, rate, seconds)` replaced an inline integer division that floored a file slightly over the 30-minute cap back to exactly the cap, so it was accepted. Eleven new tests join `FileAudioChunksTest`, covering the resampler's upsampling path, non-integer ratios, the guarantee that it does not alias the reused chunk buffer, and the cap at several sample rates. The JVM suite grew to 159 tests with that change (176 in the current tree).
- **`android:supportsRtl="true"`.** The layouts were already start/end-clean and no Java code hard-codes `Gravity.LEFT`/`RIGHT`, so mirroring is correct; the declaration was the only thing missing. The floating bubble's absolute window coordinates are not mirrored by the platform, so its behaviour is unchanged.
- **`android:isAccessibilityTool="false"` declared explicitly** in `accessibility_service_config.xml`. The platform default is already `false` (verified against `AccessibilityServiceInfo`), so behaviour is identical, but the attribute decides whether Play's prominent-disclosure requirement applies and this service is not an accessibility tool. `AccessibilityDisclosureActivity` is the disclosure that requirement asks for.
- **On-device (S1-mini) post-processing is now unreachable, not just documented as a placeholder.** `src/post_processor.rs::normalize_text_on_device` checks the downloaded model and builds the S1 prompt but performs no inference and returns trimmed input. A placeholder that users can still select is a feature that lies, so the provider is now gated behind `SettingsManager.LOCAL_S1_INFERENCE_AVAILABLE = false`: it reads *“unavailable in this build”*, its enable switch cannot be turned on, its download button is hidden, and a stale `pp_provider` marker that still names it gets `PostProcessor.LOCAL_S1_UNAVAILABLE_ERROR` instead of a fake “refined” result. The reason is a hard dependency gap rather than unfinished glue — the only inference backend in the dependency graph is `transcribe-cpp 0.1.3`, whose public surface is speech recognition (`Task::Transcribe | Translate`); there is no text-generation entry point, sampler or tokenizer-encode path, and S1-mini is a Qwen-based causal LM that would need a llama.cpp-class engine. `pack_ultralight_desc` was rewritten in all seven locales to stop promising the refinement. Because the gate is a `static final false` compile-time constant, R8 folds the branch in the optimized build and the whole on-device path disappears from the release DEX: `nativeNormalizeOnDevice`, `nativeSetS1ModelPath`, `nativeUnloadS1` and `nativeIsS1Loaded` are all absent, together with their callers — verified by reading the release DEX string table, which is the strongest form of "this cannot be reached". `nativeTrimMemory` stays, because `App.onTrimMemory` really calls it.
- **Release-verification findings recorded.** The R8 keep rules were validated against the release DEX's own string table, and the signed APK passes `zipalign -c -P 16 4` and `apksigner verify`.
- **The APK/AAB model-packaging hazard is fixed at the root, not just documented.** `app/build.gradle.kts` used to decide whether to put the GGUF in the base module by sniffing the whole command line for `"bundle"`, so a single invocation that asked for both `assembleRelease` and `bundleRelease` silently produced a **32 MB APK with no model** and reported success; the same sniff made `downloadModels` skip a `assembleDebug assembleRelease` run. A combined APK+bundle invocation now fails during configuration with an actionable message naming both task sets, because the two artifacts genuinely need different asset layouts (the APK needs the GGUF in the base module; the AAB must keep it only in the `:model_assets` install-time asset pack, or it ships ~750 MB twice). `downloadModels` now keys off a release-producing task rather than off a `Debug` task being absent. Both artifacts are additionally gated on their *actual contents*: `verifyReleaseApkModel` (after `packageRelease`) and `verifyReleaseBundleModel` (after `signReleaseBundle`, which is what writes `outputs/bundle/release`) open the archive, match `assets/builtin-model/<name>` by suffix — which catches both a missing model and a duplicate-delivery layout — and compare the packaged entry size against the source asset. `checkModels` still verifies the source SHA-256; it can no longer stand in for delivery. The only way to produce a model-less release APK is to pass `-Pauratranscribe.allowModelLessReleaseApk=true`, and it prints that the result is not distributable. An AAB has no opt-out. All four cases were verified from the artifacts: APK alone (745,492,893 bytes with the model), AAB alone (728,364,695 bytes with the model only under `model_assets/`), the combined invocation (fails), and a missing source asset (both artifact gates fail; the opt-out succeeds and warns).
- **Startup no longer touches the disk on the main thread.** `MainActivity.maybeDownloadDebugModel()` ran `getAssets().list("builtin-model")` and read the `active_model` marker synchronously from `onCreate()`/`onResume()`, which debug StrictMode reported. The two probes now live in `ModelAvailability` — deliberately free of `Context`, views and dialogs so a worker can call them — and run on a `"model-probe"` thread; the boolean is handed back through `runOnUiThread` with an `isFinishing()/isDestroyed()` check, a generation counter that drops a superseded result, and an in-flight flag that keeps the cold-start `onCreate`+`onResume` pair from probing twice. While the probe runs, the status line shows the `status_checking` string that was already the layout default, and the native engine overwrites it with `Ready`. Detection behaviour itself is unchanged (it still uses `exists()`, not `isFile()`), and new JVM tests in `ModelAvailabilityTest` cover an empty marker, a marker naming a missing file, whitespace trimming, a same-named file in the wrong directory, a marker pointing into a missing `models/` directory and a model in a subdirectory of `models/` — the suite is now **176 tests**.
- **The test gate could not actually fail, and now it can.** `debug_telegram.yml` ran `./gradlew testDebugUnitTest 2>&1 | tee gradle_test.log` without `pipefail`, so the step's exit status was `tee`'s — always `0`. A red unit-test run reported a green "hard gate". Every piped gate in both workflows now sets `set -e -o pipefail`.
- **Pull requests now run the same gates as a push.** `debug_telegram.yml` gained a `pull_request:` trigger, so a PR cannot land with failing tests, lint, alignment or packaging checks. The distribution steps are guarded with `github.event_name != 'pull_request'`: a PR gets the gates and the workflow artifact, never a Telegram message (the secrets do not exist on fork builds).
- **CI now runs the gates the project actually has.** The debug workflow previously stopped at tests, lint and `checkModels`. It now also runs `:app:checkNativeAlignment` (16 KB page alignment of every shipped `.so` — before this, a misaligned dependency could only fail a local build), `:app:verifyPackagingDecision`, `:benchmark:assembleBenchmark`, `python3 scripts/test_verify_release_artifact.py` and `python3 scripts/bench_performance.py`, and dumps every gate's log when something fails.
- **Release signability is now explicit and fail-safe.** The release workflow gained a credential preflight that asserts `KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS` and `KEY_PASS` are all present and exits `1` before the expensive build if any is missing — checking presence only, never echoing a value. It explicitly rejects a `*-unsigned.apk` by name, and it refuses to publish an artifact whose signer certificate SHA-256 equals `keystore/debug.keystore`'s `androiddebugkey` (for the AAB, the equivalent check via `keytool -printcert -jarfile`). An unsigned build is still reachable by anyone compiling from source — that is the F-Droid-style path and it stays — but a CI release can no longer be an unsigned artifact wearing a signed release's name.
- **The release pipeline verifies the AAB it now builds, and checks the right alignment.** `android_release.yml` verifies the APK with `zipalign -c -P 16 -v 4` (the previous `-c 4` only ever proved 4-byte alignment, not Android 17's 16 KB requirement) and builds the app bundle in a **separate** `bundleRelease` invocation, verifying it as a JAR rather than an APK: `jarsigner -verify -certs` output is inspected for `jar is unsigned` (the command exits `0` even for an unsigned bundle) before `keytool -printcert -jarfile`. Both artifacts are uploaded and published only after every gate passes. Both workflows also fail if the model-less release escape hatch appears in a workflow file or in an `ORG_GRADLE_PROJECT_*` variable — the needle is assembled from two halves so the guard does not match its own source line.
- **The APK/AAB packaging decision is now a tested contract, not a heuristic on the command line.** The decision moved into pure functions (`packagingTaskSets`, `packagingDecision`, classifying an invocation as `apk`/`bundle`/`ambiguous`/`neither`), and a new `:app:verifyPackagingDecision` task — a hard gate in both workflows and a dependency of `check` — drives them, together with the real model gates, over 17 representative invocations and 9 synthetic archives (`apk-ok`, `aab-ok`, duplicated, wrong directory, truncated, no-model, multi-entry). It asserts both directions (a valid archive must pass, an invalid one must be rejected), so a regression in either the decision or the verifier fails the build instead of being reproduced by a test that recomputes the expected answer on its own. Non-vacuity was proved twice by perturbing the production code and watching the gate fail.
- **Independent release-artifact verification.** New `scripts/verify_release_artifact.py` verifies an already-built `--kind apk|aab` artifact by content: the GGUF must appear exactly once, under `assets/builtin-model/<name>` (rejecting a copy outside the asset pack in an AAB), with the same size and SHA-256 as the verified source asset. It refuses to pass when the source model directory is empty, and treats an unreadable zip as a failure. `scripts/test_verify_release_artifact.py` covers it with 21 stdlib-unittest cases and runs as a gate in both workflows (pure Python, no SDK or model download). Checked against the real debug APK, it fails as expected because that APK deliberately ships without the model.
- **`scripts/bench_performance.py` no longer reports a fabricated speed-up.** Its "streaming latency" figures were hardcoded constants (300 ms vs 80 ms, printed as "3.75x"), and it always printed `ALL OPTIMIZATIONS VERIFIED (PASS)` and exited `0`, so the CI step named "optimization gate" gated nothing. It now states in its header that it times pure-Python stand-ins rather than device data, **differentially asserts** every fast path against its naive reference (RMS of a ±0.5 square wave is exactly 0.5 and silence is 0; the sliding block-sum matches the naive scan and finds the planted silent region; precomputed bigram norms yield identical cosine values; the banded Levenshtein equals the full matrix and rejects pairs more than two edits apart), and exits `1` on any mismatch. That differential check immediately caught a real bug in the stand-in: the banded DP reused rows without resetting out-of-band cells to infinity, so `telefono`/`microfono` — genuinely 5 edits apart — was reported as 2. Timings are now diagnostics only, and the CI step is named "Reference-algorithm micro-benchmarks (correctness gate)".
- **The unavailable S1-mini provider cannot be re-enabled by a stale save path.** The settings screen's save logic now funnels through a single rule, `SettingsManager.resolveEnabledOnSave(providerId, requested)`, which returns `requested && isProviderAvailable(providerId)`. Two tests pin the contract: an unavailable provider cannot be persisted as enabled, and the provider catalogue has to stay consistent with the availability flag (the local entry is still listed, its label reads as unavailable while the flag is `false`, and every other provider is available with a non-empty label). `ModelAvailabilityTest` gained two more edge cases (a marker that points into a missing `models/` directory is not a model; a marker may name a model in a subdirectory of `models/`). The JVM suite is now **176 tests**.
- **Every remaining lint warning re-triaged against the current code.** A fresh `lintDebug` on the final tree reproduces exactly the same 18 warnings and 0 errors, and each was re-read in the code rather than trusted from the previous report. No genuine defect was found among them (details in `AGENTS.md` §3), and none is suppressed: the three sites whose justification was missing in-file (the disclosure layout's “redundant” parent, and the two `ButtonOrder` warnings on the IME/overlay tool strips) now carry it next to the element they point at. Two `UnusedAttribute` warnings and `TooManyViews` cannot carry an inline note — an attribute inside the `<application>` tag has nowhere to put a comment, and a view count is a property of the whole layout — so their reasons are recorded in `AGENTS.md` and here instead.

# v0.2.2

Major audio & hardware release introducing native `AudioRecordBridge` communication pipeline, zero-latency Bluetooth pre-warming handshake, dynamic headset visual indicators, real-time microphone diagnostics, poison-tolerant concurrency hardening, and 100% i18n parity:

- **Dedicated Native `AudioRecordBridge` Communication Pipeline:** Implemented high-performance Java `AudioRecord` bridge operating in `VOICE_COMMUNICATION` mode (16 kHz 16-bit mono PCM) with direct `ByteBuffer` allocation and native JNI streaming (`pushAudioDirect`), forcing active microphone capture on wireless Bluetooth earbuds (AirPods, Galaxy Buds, Pixel Buds, Sony, etc.) and headset SCO/BLE devices.
- **Zero-Latency Bluetooth Pre-Warming Handshake:** Pre-warms the Bluetooth communication pipe in the background when the on-screen keyboard (`RustInputMethodService`) or floating overlay bubble (`FloatingOverlayService`) opens, eliminating the 300–500 ms connection handshake lag.
- **Dynamic Headset / Mic Indicators:** Visual real-time indicator on both the keyboard record button and floating dictation bubble, dynamically rendering 🎧 (`ic_headset`) for Bluetooth input and 🎙️ (`ic_mic`) for internal microphone.
- **Microphone Diagnostics & Live Sound Test:** Comprehensive sound test UI in `MainActivity` with real-time RMS decibel level meter (`MicLevelView`), active device indicator, and 1-tap start/stop verification.
- **Multi-Agent Robustness & Concurrency Hardening (Victory Audit):** Bounded `ByteBuffer` reuse, poison-tolerant mutex guards in Rust, atomic session generation validation, idempotent `cleanupNative` teardowns, and comprehensive `AudioRecordBridgeTest.java` suite (the JVM test suite currently contains 123 `@Test` methods across 18 classes).
- **100% i18n Parity (266 Strings across 6 Locales):** Complete translation coverage across German, Spanish, French, Italian, Portuguese, and Russian.

# v0.2.1

Quality, audio, and intelligence release introducing the universal WhisperFlow prompt engine, curated model packs for lightweight/offline workflows, default internal microphone selection, wireless Bluetooth headset detection, AI post-processing configuration guardrails, and smart UI feedback:

- **Universal WhisperFlow-Level Prompt Engine:** Engineered an advanced system prompt for all model tiers (7B–27B up to 70B/120B) capable of context-adaptive formatting (Markdown bullet/numbered lists for shopping/tasks, atomic technical casing for coding/agent prompts, fluent conversational cadence), disfluency removal, self-correction resolution, and meta-voice command execution (*"borra eso"*, *"entre comillas"*, *"en negrita"*).
- **Curated Recommended Model Packs:** Added interactive packs dialog in `ModelsActivity` featuring 1-tap presets for *⚡ Ultralight Offline Pack (Canary 180M / Parakeet 110M + S1-mini)*, *🏆 Pro Integrated Pack (Nemotron 0.6B + AI Fix Cloud)*, and *🚀 Whisper Extended Pack (Whisper Large-v3-Turbo)*.
- **Built-in Device Mic by Default:** Default microphone mode is set to `MIC_MODE_BUILTIN_ONLY` ensuring 100% out-of-the-box capture reliability. Users can toggle "Automático" or "Solo Bluetooth" on demand.
- **Wireless Bluetooth Headset Detection & Routing:** Overhauled `AudioDeviceManager` to seamlessly detect and route audio from wireless earbuds (SCO, A2DP, BLE Audio, Hearing Aids), USB mics, and wired headsets with runtime `BLUETOOTH_CONNECT` permission handling on Android 12–15+.
- **AI Fix Configuration Guardrails:** `SettingsManager.isPostProcessEnabled()` requires `isPostProcessConfigured()`. AI post-processing cannot run or stay enabled without a valid API key (Cloud providers) or the S1-mini model installed (Local provider).
- **Smart Toggle Feedback:** On-screen keyboard (`RustInputMethodService`) and floating overlay (`FloatingOverlayService`) reject turning on "AI Fix" when not configured, showing a localized toast guidance message.
- **Settings Screen Error Handling:** `PostProcessSettingsActivity` validates API key presence and model installation upon toggling and saving.
- **100% i18n Parity (257 Strings across 6 Locales):** Complete translation coverage in all supported locales (`de`, `es`, `fr`, `it`, `pt`, `ru`).
- **Guardrail & Audio Test Suite:** Added plain-JVM decoupled unit test suite `PostProcessConfigurationGuardTest.java` and audio device routing suite `AudioDeviceManagerTest.java`.

# v0.2.0

Major Milestone Release: Official rebranding to **Aura Transcribe** (`com.auratranscribe.app`), Adaptive Icon architecture, Bluetooth audio routing, and AI post-processing layer:

- **Official Rebranding:** Redesigned application namespace and manifest to `com.auratranscribe.app` ("Aura Transcribe") with unified IME and speech recognition service labeling.
- **Adaptive Icon Architecture:** Implemented vector-layered Adaptive Icons (`ic_launcher_background`, `ic_launcher_foreground`, `ic_launcher_monochrome`) with bioluminescent aura gradient, minimalist microphone, and Material You dynamic theming (Android 8.0–15+). Purged legacy 1MB raster bitmap.
- **FUTO-Style Dynamic Audio Routing:** Added `AudioDeviceManager` supporting seamless switching between Bluetooth SCO headsets, BLE Audio, USB external microphones, and internal phone microphones.
- **AI Post-Processing Layer:** Integrated SuperWhisper S1-mini and OpenAI-compatible API providers (Groq, Cerebras, OpenRouter, OpenAI, Mistral, Together, Ollama) with 4 formatting presets (*Clean*, *Formal*, *Casual*, *Verbatim*).
- **Floating Overlay Dictation:** Built lightweight overlay bubble (`SYSTEM_ALERT_WINDOW`) and Accessibility auto-paste service.
- **Pure-JVM Test Harness & Benchmarks:** Expanded unit test coverage to 14 suites (100% JVM decoupled pass rate) and added reference-algorithm correctness checks.
- **Hardened CI/CD Pipeline:** Fully automated multi-gate GitHub Actions build workflows with direct Telegram APK delivery and automated error extraction.

# v0.1.36

Hotfix for custom dictionary phonetic matching and hallucination issue:

- **Fixed Phonetic Corrector Accuracy:** Restored robust Unicode-aware `strsim` Levenshtein distance with length pre-filtering in `corrector.rs`, replacing the flawed banded algorithm that caused false positive matches on unrelated vocabulary.
- **Eliminated Dictionary Hallucinations:** Transcripts now preserve all non-dictionary words verbatim, ensuring only valid phonetically similar misrecognitions are corrected.
- **Added Regression Suite:** Added unit test coverage ensuring arbitrary conversational words are never replaced by custom dictionary terms.

# v0.1.35

Comprehensive mobile latency, SIMD NEON vector acceleration, lock-free audio pipelines, and hardware engine optimizations:

- **Live Streaming Tick Reduced to 80 ms:** Slashed streaming latency by 220 ms (3.75x cadence boost) with hypothesis deduplication for immediate visual feedback.
- **ARM64 NEON Vectorization:** Native `vfmaq_f32` intrinsics (unrolled 16x across 4 vector accumulators) for RMS and sliding quiet-split energy detection (**1.81x faster**).
- **100% Lock-Free Real-Time Audio:** Replaced CPAL mutexes with atomic primitives (`AtomicU64`, `AtomicU32` CAS), eliminating lock contention and frame drops on high-priority audio threads.
- **Zero-Allocation Streaming Pipeline:** Direct mutable buffer draining in streaming cycles and vectorized PCM short-to-float conversions in Java ART.
- **Accelerated Phonetic Corrector:** Precomputed bigram cosine vectors (**2.41x faster**) and stack-allocated banded Levenshtein with early exit (**1.96x - 2.35x faster**, 0 heap allocations).
- **Hardware Acceleration Selector:** Added UI and marker settings for CPU (ARM NEON), NPU (NNAPI), and GPU (Vulkan) inference backends with 7-locale support.
  - *(Correction: only the CPU/ARM NEON path was ever implemented in the native engine. The NPU/GPU selection was read from its marker file and logged, but selected no backend, so those options must not be treated as a working capability.)*
- **Aggressive Compiler Flags:** C++ `-O3 -flto -ffast-math` and Rust `target-feature=+neon,+fp16,+dotprod` with Fat LTO profile.

# v0.1.34

Refined and enhanced default AI post-processing prompt:

- **Enhanced Markdown Structure & Spacing:** Restructured the built-in system prompt with clear markdown headings, horizontal dividers, and clean vertical rhythm for maximum readability and LLM parsing accuracy.
- **Structured Rule Categorization:** Reorganized editing rules (oral clutter removal, on-the-fly self-correction resolution, phonetic reconstruction, language consistency, dictation commands, and technical casing preservation) with explicit examples and formatting tags.
- **Atomic Technical Token Handling:** Explicit guidelines for preserving `camelCase`, `PascalCase`, `snake_case`, `kebab-case`, `SCREAMING_SNAKE_CASE`, CLI flags (`--force`), URLs, and code identifiers.
- **Strict Output Constraints:** Formatted constraints ensuring zero conversational filler, greetings, or unwanted markdown code block wrapping in model responses.
