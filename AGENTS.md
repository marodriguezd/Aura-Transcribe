# AGENTS.md — Implementation Contract for AI Assistants

> Repository: `Aura-Transcribe` (fork of `notune/android_transcribe_app`)
> Runtime package: `com.auratranscribe.app` (internal Java/JNI namespace: `dev.notune.transcribe`)
> Version in `app/build.gradle.kts`: `1.0.7` (`versionCode 58`). Check tags/releases before assuming a version is published.
> Language: `AGENTS.md` is written in **English**. Multilingual product support (ES+EN phonetic encoder with seseo/yeísmo and `ñ`→`ny`, diacritics folding, 8 UI locales, 40 ASR locales) is an intentional core feature — never strip non-English phonetic rules or locale fixtures.

---

## 1. Architecture Overview (SINGLE-PROCESS INVARIANT)

Aura Transcribe performs **100% offline on-device speech recognition** in Rust (`cdylib`) over `transcribe-cpp` (ggml) and `cpal`, exposed to Android Java UI/services through JNI:

| Surface | Integration Mechanism | Key Files |
|---|---|---|
| **Voice popup** | `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` | `RecognizeActivity.java` + `src/recognize.rs` |
| **Recognition service** | Android `SpeechRecognizer` service | `VoiceRecognitionService.java` + `src/recog_service.rs` |
| **Voice keyboard (IME)** | `BIND_INPUT_METHOD` | `RustInputMethodService.java` + `src/ime.rs` |
| **Floating overlay** | `SYSTEM_ALERT_WINDOW` + optional Accessibility paste | `FloatingOverlayService.java`, `FloatingDictationAccessibilityService.java` + `src/floating.rs` |
| **Live subtitles** | `MediaProjection` system audio capture + ML Kit translate | `LiveSubtitleService.java`, `OnDeviceSubtitleTranslator.java` + `src/subtitle.rs` |
| **File transcription** | `ACTION_SEND` / `ACTION_VIEW` (`audio/*`) | `TranscribeFileActivity.java`, `FileAudioChunks.java` + `src/transcribe_file.rs` |
| **Models & setup** | GGUF import/download & language configuration | `ModelsActivity.java`, `MainActivity.java` + `src/models.rs`, `src/main_activity.rs` |

- **CRITICAL — Single-process architecture:** `AndroidManifest.xml` declares NO `android:process`. **NEVER add `android:process=":ime"` or split services into separate processes.** `voice_session.rs` deliberately shares one `cpal::Stream` between IME and popup, and all surfaces share one global `Arc<Mutex<Engine>>`.
- **Settings persistence:** Marker files under `getFilesDir()` (atomic via `MarkerFileHelper`), **not** `SharedPreferences`, because Rust reads settings directly from the filesystem regardless of which Android component initializes first. The sole exception is the encrypted post-processing API key (`pp_api_key_enc`).

---

## 2. Technology Stack & Pinned Versions

| Layer | Technology | Pinned Version / Contract |
|---|---|---|
| Native language | **Rust** (edition `2021`, `crate-type = ["cdylib"]`) | Workspace root + `crates/aura-core` + `crates/aura-llm` (separate `libaura_llm.so`) |
| ASR backend | `transcribe-cpp` (ggml + whisper/nemotron fork) | `0.1.3` |
| Local LLM backend | `llama-cpp-2` / `llama-cpp-sys-2` (own library, lazily loaded) | Pinned `=0.1.146`; GGUF imported into `filesDir()/llm_models/`, never bundled |
| Audio capture | `cpal` (native) + `AudioRecordBridge` (`VOICE_COMMUNICATION`) | `0.15` |
| JNI / Concurrency | `jni` `0.21`, `crossbeam-channel`, `once_cell`, `anyhow`, `log` + `android_logger` (`Info`) | No `.unwrap()`/`.expect()` across JNI |
| Android UI / HTTP | **Java 17** (no Kotlin), Material Components `1.14.0`, OkHttp `4.12.0` | Non-transitive R classes (`androidx.appcompat.R.attr.*` vs `com.google.android.material.R.attr.*`) |
| Live-subtitle translation | ML Kit Translate (`com.google.mlkit:translate`) | `17.0.3` — **do not downgrade** (`17.0.2` has 4 KB-aligned `libtranslate_jni.so`) |
| Build toolchain | AGP `9.4.1`, Gradle `9.8.0`, Android NDK `28.2.13676358`, `cargo-ndk` | Supported hosts: `linux-x86_64`, `darwin-x86_64`, `darwin-arm64`, `windows` |
| Android SDK / ABI | `compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`, ABI `arm64-v8a` only | **Android 17 = API 37** (API 35 = Android 15); 16 KB ELF alignment enforced |
| Release shrinker | R8 full mode (`isMinifyEnabled = true`, `isShrinkResources = true`) | Keep rules in `app/proguard-rules.pro` |
| Credential storage | AES-256-GCM (`v1:` in `pp_api_key_enc`) + AndroidKeyStore | `SecureCredentialStore` (`androidx.security.crypto` `1.1.0-alpha06` legacy migration read only) |
| Kotlin stdlib alignment | Pinned to `1.8.22` via `constraints` in `app/build.gradle.kts` | Prevents transitive duplicate classes |
| Locales | 8 complete `values*` locales: EN (base), ES, DE, FR, IT, PT, RU, ZH (`values-zh-rCN`) | Plus `values-night/`, `values-w600dp/`, `values-w840dp/` |

- **Removed / forbidden permissions:** ❌ **Never reintroduce `READ_USER_DICTIONARY`** (not in public Android SDK; always throws `SecurityException` on `ContentProvider`). Backup is disabled (`allowBackup="false"`, `dataExtractionRules.xml` and `fullBackupContent.xml` exclude everything with `path="."`).

---

## 3. Build Wiring, Packaging Gates & CI/CD

### Native Build Wiring & Model Delivery (`app/build.gradle.kts`, `.cargo/config.toml`)
- `cargoNdkBuild` attaches to `preBuild` only when `needsNativeBuild(requestedTaskNames)` returns `true` (pure `test*`/`lint*`/`check*`/`verify*` skip it). Delete `app/src/main/jniLibs/arm64-v8a/libandroid_transcribe_app.so` to force a native rebuild.
- The isolated LLM library is a second, independent build: `cargoNdkBuildLlm` produces `libaura_llm.so` (own version script, same 16 KB page-size / `+neon,+fp16,+dotprod` flags), `cargoNdkBuild` depends on it, and `REQUIRED_PROJECT_NATIVE_LIBS` is `libandroid_transcribe_app.so`, `libaura_llm.so`, `libc++_shared.so` — `checkNativeAlignment` and the release verification of the built artifacts demand all three. Delete `app/src/main/jniLibs/arm64-v8a/libaura_llm.so` to force an LLM rebuild.
- `GGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16` is pinned in `cargoNdkBuild`, and `.cargo/config.toml` passes `-C link-arg=-Wl,-z,max-page-size=16384`, `-C link-arg=-lc++_shared`, and `-C target-feature=+neon,+fp16,+dotprod`. **Never lower these**: quantized inference drops ≥4× slower or `check_cpu_features` rejects incompatible CPUs cleanly at load time. `libc++_shared.so` is copied from NDK `28.2.13676358` into `app/src/main/jniLibs/arm64-v8a/`.
- **Model delivery — nothing packaged:** neither the APK nor the AAB carries a GGUF, and there is no `:model_assets` asset pack (v1.0.6 and earlier shipped it in the APK base module and in an install-time pack). The GGUF is a separately licensed data asset: `ModelsActivity` links the alternative ASR models (Qwen3-ASR 0.6B, Cohere Transcribe) to their Hugging Face repositories and imports any `.gguf` the user brings, and `MainActivity` offers the verified Nemotron 3.5 download on first run (SHA-256 in `DEBUG_MODEL_SHA256`, pinned revision). `MODEL_LICENSE.md`, `MODEL_NOTICE.md` and `licenses/OpenMDW-1.1.txt` ship in the base module (`assets/…`) so the terms of the model the user picks travel with the app.
- **Never reintroduce a bundled model:** no `downloadModels`, `checkModels`, `copyModelLicense`, `verifyRelease*Model`, `allowModelLessReleaseApk`, asset pack or `assets/builtin-model/` layout. `scripts/check_license_docs.py` fails if `model_assets`/`builtin-model` reappears in `app/build.gradle.kts`, and `scripts/check_repo_hygiene.py` rejects a tracked `.gguf` or `app/src/main/assets/builtin-model/`.
- **Artifact & logic gates:** `verifyNativeAlignmentGate`, `checkNativeAlignment`, `verifyNativeBuildDecision` (which invocations compile Rust), plus independent `scripts/verify_artifact_notices.py`.

### Distribution Channels, CI & Signing Rules (SET-IN-STONE)
- **Active channels ONLY:**
  1. `.github/workflows/debug_telegram.yml` — runs validation + debug build on `main`/`feat/**`/PR/`workflow_dispatch`, delivers debug APK via Telegram bot (never on PRs).
  2. `.github/workflows/android_release.yml` — builds and verifies signed Release **APK and AAB** via `vX.Y.Z` tags or manual `workflow_dispatch`.
- **Mandatory release guards (enforced by `scripts/check_release_workflow.py`):**
  - `workflow_dispatch` requires `validation_only` boolean defaulting to `true`.
  - Both `Upload APK Artifact`, `Upload AAB Artifact`, and the single `Create Release` step (`softprops/action-gh-release`) must carry `if: startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)` (`PUBLISH_GUARD`).
  - `Extract Version Name` + `Verify tag matches Gradle version` run early in `build-release` before toolchains/signing/packaging.
  - All 4 signing secrets (`KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS`, `KEY_PASS`) are checked for presence before building; decoded keystore + final APK/AAB certificates are verified by `scripts/verify_signing_identity.py` against `keystore/release-cert.sha256`.
  - Debug-key rejection (`keystore/debug.keystore`), `zipalign -c -P 16 -v 4`, `apksigner verify --print-certs`, and `jarsigner -verify -certs` (output inspected for `jar is unsigned`) + `keytool -printcert -jarfile` run before upload/publish.
  - Local clean clones without `release.keystore` build an unsigned APK (`hasReleaseKeystore == false`); if `release.keystore` exists without all 3 env vars on a release-artifact task, Gradle fails closed.
- **`RELEASE_NOTES.md` rule:** Contains **only the version being published**, strictly **125–250 words**, concise technical impact; full history belongs solely in `CHANGELOG.md`. Enforced by `scripts/check_release_notes.py`.
- **`set -e -o pipefail`:** Mandatory on every CI shell step using `| tee`.
- **Environment-based validation rule:**
  - **Mobile / embedded ARM64 host (e.g. Termux without KVM): NEVER run `./gradlew`, `cargo build`, `cargo check`, `cargo ndk`, or `cargo test` locally** (can lock up the host). Run lightweight gates locally (`cargo fmt --all -- --check`, `python3 scripts/check_*.py`, `python3 scripts/test_*.py`, `cmp`, `git`), commit/push to `feat/**` or `main`, and verify full compilation/tests/lint/alignment in GitHub Actions via `gh run list` / `gh run view`.
  - **Desktop / laptop with SDK/NDK/Rust:** Run local Gradle/Cargo checks directly before pushing.

---

## 4. Code Conventions & Critical Subsystem Contracts

### 4.1 JNI Boundary (`Java_dev_notune_transcribe_<Class>_<method>`)
- **Strict parity:** Every Java `native` declaration and Rust `#[no_mangle] pub unsafe extern "system" fn` export (**37 declarations/exports**, including the 8 `LocalLlmBridge` ones in `crates/aura-llm`) is checked by `scripts/check_jni_parity.py`. Never rename/add/remove one side without the other. Keep JNI symbols covered in `app/proguard-rules.pro`.
- **Load order:** Every surface holding `native` methods runs `System.loadLibrary("c++_shared")` (inside `try/catch (UnsatisfiedLinkError)`) followed by its own engine: `System.loadLibrary("android_transcribe_app")` for the ASR surfaces, `System.loadLibrary("aura_llm")` for `LocalLlmBridge` (`ensureLoaded()`, so the LLM library stays unloaded until local post-processing is actually used).
- **Callbacks:** Keep exact method names/signatures on Java targets: `onStatusUpdate(String)` / `(String, int)`, `onTextTranscribed(String)` / `(String, int)`, `onAudioLevel(float)` / `(float, int)`, `onRmsChanged(float)`, `onSubtitleText(String, boolean)`, `onPartialText(String)` / `(String, int)`, `onAutoStop()` / `(int)`.
  - `RecognizeActivity`, `RustInputMethodService`, and `FloatingOverlayService` use integer `sessionId` generation guards to drop stale callbacks.
  - `TranscribeFileActivity` uses a per-decode monotonic `opId` (`AtomicInteger`) and `isFinishing()/isDestroyed()` checks.
- **Safety:** `src/jni_util.rs` clears pending JNI exceptions (`env.exception_check()`/`exception_clear()`); `assets.rs` clears JNI exceptions and closes Java `InputStream`s deterministically. `engine::transcribe_shared` wraps execution in `panic::catch_unwind` and poisoned-`Mutex` recovery (`unwrap_or_else(|p| p.into_inner())`). Never drop those layers or panic inside `cpal` callbacks (audio callback mutex writes must stay O(1)).

### 4.2 Rust ↔ Java Module Mapping

| Rust module (`src/*.rs`) | Java component | Notes |
|---|---|---|
| `lib.rs` | — | Root crate exports (`pub mod ...`) |
| `engine.rs` | Global `Engine` singleton | `Condvar` coordinated load; `LoadState::Failed(msg)`; **re-reads `model_language` on EVERY `run()` (NEVER cache)**; retries `att_context_right` with `None` on `InvalidArgument` |
| `audio.rs` | — | `find_quietest_split`, signal helpers |
| `voice_session.rs` | `RecognizeActivity`, `RustInputMethodService` | Shared `cpal::Stream`, `VoiceSessionState` `Drop` cleanup, generation-checked session state |
| `ime.rs` / `recognize.rs` / `floating.rs` | `RustInputMethodService` / `RecognizeActivity` / `FloatingOverlayService` | Thin JNI bridges + session teardown (`switchKeyboardButton` / `onWindowShown` / `onDestroy` release mic) |
| `recog_service.rs` | `VoiceRecognitionService` | Opens mic & calls `s.play()` BEFORE `onReadyForSpeech`; Release/Acquire atomics; restores audio slice under `stream_lock` on mid-stream error |
| `subtitle.rs` | `LiveSubtitleService` | Dual-pipeline (`StreamInput` FIFO vs batch fallback), `SubtitleVad` rolling noise floor, `SubtitlePipelineState` generation & one-way degradation |
| `models.rs` | `ModelsActivity` | Imports/lists GGUF models in `filesDir()/models/`, triggers `engine::reset()` |
| `transcribe_file.rs` | `TranscribeFileActivity` | Chunked decoding with `opId`, lock-free PCM copy, previous cancel flag cancelled on re-init/cleanup |
| `crates/aura-llm/src/{engine,sanitize}.rs` | `LocalLlmBridge`, `LocalLlmModelStore` (`PostProcessSettingsActivity`, `PostProcessor` `local_llm` backend) | Optional and lazily loaded; `nativeCancel`/`nativeUnload` are no-ops when the library is not loaded; models live in `filesDir()/llm_models/` |
| `corrector.rs` (+ `crates/aura-core`) | (`CustomWordsActivity`) | ES+EN phonetic key (`seseo`/`yeísmo`, `ñ`→`ny`, accented vowels folded, `gü`→`gw`) + char-count Levenshtein ≤ 2 + bigram tiebreak; invalidates cache if `metadata`/`modified()` fails |
| `assets.rs`, `jni_util.rs`, `main_activity.rs` | `MainActivity`, internal | Bundled GGUF extraction check (closes stream on all error paths), JNI callback helpers |

### 4.3 Settings Markers & Encrypted Credentials
- Plain markers in `filesDir()` (write via `MarkerFileHelper` unique temp + `fsync` + atomic rename): `auto_record`, `select_transcription`, `pause_audio`, `stop_on_hide`, `auto_stop`, `model_language`, `model_translate`, `active_model`, `model_threads`, `stream_context_right` (`13`/`6`/`1`/`0`), `hardware_backend` (`cpu` only — no NNAPI/Vulkan backend exists), `custom_words`, `pp_prompt_profile`, `pp_prompts/<id>` (via `PromptProfiles`, strips `.tmp`), `subtitle_translation_target`, `subtitle_source_language`, `floating_text_field_scope` (`1`/`0`, absent = on — the overlay reads it on focus changes only), `floating_bubble_pos` (`x,y`), `floating_snoozed` (`1` while the pill is snoozed, absent otherwise).
- **Active local model (`pp_local_model`):** owned by `LocalLlmModelStore`, which records the selected GGUF filename inside `filesDir()/llm_models/` with its own unique-temp + `fsync` + `ATOMIC_MOVE` write (not `MarkerFileHelper`). Deleting or replacing the active model unloads the engine first (`LocalLlmBridge.unloadIfLoaded()`), and the marker is cleared whenever the file disappears.
- **Encrypted API key (`pp_api_key_enc`):** AES-256-GCM + AndroidKeyStore (`SecureCredentialStore`). Legacy migration (`CredentialMigration`) uses verify-before-delete. All reads & writes run asynchronously on `CredentialOperations` (`credential-ops` thread) via `SettingsManager.readApiKey`/`setApiKey`/`readPostProcessEnabled` — **never read credentials synchronously on the main thread**. Deleting sets the `deleted` tombstone before removal and `store()`/`migrate()` enforce it strictly (never falling back to plaintext or legacy copies; **Rust never sees the API key**).

### 4.4 Post-Processing, Subtitles, Audio Routing & UI Contracts
- **Post-Processing (`PostProcessor.java`):** Optional cloud OpenAI-compatible HTTP or the optional local GGUF backend (`local_llm`, isolated `libaura_llm.so`), OFF by default. The local path refuses models `DeviceMemoryPolicy` rates `TOO_LARGE` for the device RAM tier, cancels on its request timeout, auto-unloads when idle (`IdleUnloadCoordinator`), runs generation off the main thread (`dispatchToUi` for results), and every failure/cancel delivers the raw transcript with a diagnostic error code. `pp_default_prompt` MUST stay a single XML line with `\n` escapes (AAPT2 collapses literal newlines) — so must `pp_style_formal`, `pp_style_casual` and `pp_style_very_casual`. The model always receives the **selected prompt**: the shipped default, one of the three built-in presets (`formal`, `casual`, `very casual`), or a prompt the user created in `filesDir()/pp_prompts/`. A preset is the shipped default plus one style clause, so it changes capitalization, spacing and punctuation only and never the wording, and `SettingsManager.builtInPromptBody` composes it from the string resources (never from the stored default). Built-in ids are reserved (`PromptProfiles.isBuiltInId`): a file written under one is that prompt's saved override, never a user profile, so `customIds` skips them, `uniqueId` never hands one out, `deletePromptProfile` refuses them (the UI offers Restore instead) and `savePromptBody` drops an override that matches the shipped text so app updates keep applying. `${output}` injects once (`injected` guard avoids duplicate transcript). Final-only (never post-process `onPartialText`), per-owner cancellation via `CallRegistry` (`cancelAllFor(owner)`), mandatory raw-text fallback on error/cancel/timeout, `Authorization` header dropped on cross-host HTTP redirects, raw transcript logs gated behind `BuildConfig.DEBUG`.
- **Live Subtitles (`LiveSubtitleService`, `OnDeviceSubtitleTranslator`, `SourceLanguageResolver`, `SubtitleDisplayStabilizer`):**
  - Pipeline chosen once per session (native 80 ms streaming vs batch fallback; one-way permanent degradation on stream failure).
  - Do not raise `MAX_FINAL_LAG_SAMPLES = 8 s`, `MAX_PARTIAL_LAG_SAMPLES = 3 s`, or `MAX_PARTIAL_COST_SECS = 2.0` without device testing.
  - **Mandatory `mediaProjection` FGS order (Android 14+):** `createScreenCaptureIntent()` consent → `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` → `MediaProjectionManager.getMediaProjection()`. Stop service on capture setup failure.
  - Translation uses `subtitle_translation_target` (never `model_translate`), serial FIFO queue + LRU cache, `mUtteranceGeneration` + `OnDeviceSubtitleTranslator.generation` cancellation counters (never caches raw contextual payload on error), `SourceLanguageResolver` lowercases with `Locale.ROOT`, `WindowManager` updates guarded against detached views.
- **Audio Input Routing (`AudioRoutingPolicy`, `AudioDeviceManager`, `AudioRecordBridge`):**
  - Only capture-capable (`isSource()`) devices; `TYPE_BLE_SPEAKER` is excluded everywhere.
  - Separate API 31+ communication-device selection (`selectCommunicationCandidate` / `hasBluetoothCommunicationDevice`) from `AudioRecord.setPreferredDevice` input selection (`GET_DEVICES_INPUTS`).
  - `acquireMicrophone` returns `false` only when Bluetooth-only fails platform confirmation (leaving clean state and surfacing `mic_bluetooth_unavailable`); restores prior `AudioManager` mode on `releaseMicrophone`.
  - No blanket `catch (Throwable)` in routing paths. `AudioRecordBridge` holds `volatile AudioRecord`, releases uninitialized records cleanly, and gates `release()` in `stop()` on `!captureThread.isAlive()`.
- **UI, File Decode & Accessibility:**
  - M3 DayNight + `DynamicColors`; style everything with `?attr/color*` (no hex literals except documented overlay scrims / semantic status). Wrap `RustInputMethodService` & `FloatingOverlayService` context explicitly with `ThemePrefs.wrapForNight` + `DynamicColors.wrapContextIfAvailable`.
  - Minimum **48 dp × 48 dp** touch targets (never `android:minWidth/Height="0dp"`). Preserve `resultPending` as the single source of truth for showing `ime_cancel` after stop.
  - `MainActivity` probes models off the main thread (`ModelAvailability` on `"model-probe"` with generation guard). `TranscribeFileActivity` decodes bounded 30s chunks with `opId`, restricts fallback URI scheme to `content`/`android.resource`, and stops waiting cleanly on decode `"Error"`. `FloatingDictationAccessibilityService` synchronizes `mLastFocusedNode`, ignores own-package events, and sets cursor selection via `ACTION_SET_SELECTION`.
  - **Push-to-talk & session cap (1.0.7):** holding the pill records and the release submits (`mHoldRecording`, `HOLD_TO_TALK_DELAY_MS`); the hold is cancelled by a drag, skipped under touch exploration, and a gesture whose session already ended (silence auto-stop, five-minute cap) must not start another one on release. `DictationSessionLimit` caps one session at 5 min with a 1-minute warning, and the cap submits through `stopRecordingSession` so the text is never dropped. `InputFieldHeuristic.isUsableTextField` also refuses `isPassword()` nodes: never offer dictation into a password field, and refuses digital fields too (`isDigitalField`: `TYPE_CLASS_NUMBER`, `TYPE_CLASS_PHONE`, `TYPE_CLASS_DATETIME`), because an amount, a phone number or a date is not a dictated sentence; every `TYPE_CLASS_TEXT` variation (email, URL, search, multiline) and `TYPE_NULL` stay accepted.
  - **Card-closed delivery confirmation (1.0.7):** a transcript that lands while the card is closed (push-to-talk, or a card closed mid-session) confirms on the pill itself — `showPillDeliveryConfirmation` swaps `mBubbleIcon` to `ic_check_circle` for `PILL_CONFIRM_HOLD_MS`, ticks a confirm haptic, announces `floating_status_inserted`, and restores the glyph through `applyOverlayIconTints` under a generation guard, because the card's header confirmation cannot run on a hidden panel. `expandPanel` also opens on `floating_status_ready` when no session is active, so the card never shows the bubble's idle placeholder or a stale "Inserted" line. Keep both: they are the only feedback of that path.
  - **Header stop while the transcript streams (1.0.7):** the card's record row and the live transcript share one body slot, so the first partial hides the row and with it the only visible stop. `updateStopButtonVisibility` is the single rule: the header's `floating_stop_button` (`ic_stop`, `action_stop`, error-tinted, 48 dp inside the spinner's header slot so the header never changes width between listening and refining) is visible exactly while `mIsRecording` and the body shows the transcript, and the record row is the stop before that. `showBodyText`, `clearPartialText`, `hideBodyContent` and `stopRecordingSession` re-derive it, `reapplyTheme` re-finds the new view and re-derives it rather than restoring a stale visibility, and a tap on it stops through the ordinary `stopRecordingSession` path. The card body must NOT stop on tap (`mPanelRoot` / `mPartialScroll` carry no click listener): like Wispr Flow's bubble, the transcript stays readable and selectable, and the header control is the single stop surface.
  - **Pill state glyph (1.0.7):** `OverlayPillPolicy.glyph` is the one rule for what the collapsed pill draws: a spinner while `mResultPending` with the card closed, the mic/headset while recording, `ic_content_paste` while a finished transcript waits on the clipboard in a closed card, `ic_error` when `FloatingDictationAccessibilityService.isEnabled()` is false, and the mic otherwise. `updatePillGlyph` re-derives it from the state (never toggles it per path) with a matching content description (`floating_bubble_processing` / `_paste` / `_no_accessibility`, all 8 locales), and `mPillConfirmShowing` lets the delivery check own the glyph for `PILL_CONFIRM_HOLD_MS` and restores it afterwards. A tap is answered from the state (`onRestingPillTap` / `onPillTap`): a result in flight opens the card with its spinner and Cancel, a transcript on the clipboard is pasted by `retryPillPaste` (one `ACTION_PASTE` retry, then the open card and its Insert action), and `startRecordingSession` refuses to start over `mResultPending`, so no path can drop the result in flight. `FloatingDictationAccessibilityService.setAvailabilityListener` re-derives the glyph, the card's `idleHintRes()` hint and the text-field scope when access is granted or revoked — never only on the next focus event.
  - **Session haptics (1.0.7):** `tickBubble` is the one `KEYBOARD_TAP` both ends of a session use, so opening and closing the microphone feel the same under the finger (pill tap, record row, push-to-talk, silence auto-stop, five-minute cap). The start tick runs inside `startRecordingSession` *after* `AudioDeviceManager.acquireMicrophone` succeeds, so a routing failure (`mic_bluetooth_unavailable`, `leaveRestingState`) never buzzes for a session that did not start, and `beginHoldRecording` no longer ticks on its own or a hold would tick twice.
  - **Snooze & honest delivery (1.0.7):** dragging the pill onto the hide target means "not now": `hideForNow` sets `mSnoozed` and hides the attached window while the foreground service keeps running — never `stopSelf`, which is only the notification's Stop action. `OverlayScopePolicy.shouldHideForSnooze` keeps a snooze over the scope but never over an active session, and `leaveSnooze` ends it from a focused text field, the field-scope switch (`ACTION_REFRESH_SCOPE`) or the notification (`ACTION_SHOW`, also the content intent); `buildNotification` / `refreshNotification` must keep saying the pill is hidden and offering the way back. The snooze is a fixed window of `OverlayPillPolicy.SNOOZE_MS` (10 minutes): the `floating_snoozed` marker holds the epoch-millisecond deadline (`OverlayPillPolicy.snoozeMarker`), `hideForNow` schedules the return (`mSnoozeReturnRunnable`), `restoreSnooze` in `onCreate` keeps only the time that is left of it (an expired or legacy marker never extends the pause), and `leaveSnooze` (which also re-applies the scope, since the window that returns by itself has no focus event) ends it. An explicit start (`ACTION_START` from the Settings switch) and `onDestroy` end it too, so the toggle never comes on with the pill still hidden.
  - **Caret anchor (1.0.7):** `anchorToCaret` hangs the pill next to the focused field's caret through `OverlayAnchorPolicy.offsets` — above the caret's line, under it when the field sits at the top, always clamped inside the status/navigation bars. The anchor does not depend on the field scope (that switch only decides *whether* the pill is on screen): with the scope off the pill follows the caret too, `returnToSavedSpot` slides it back to the user's own spot once no field is focused, and an anchored caret spot is never persisted, so `floating_bubble_pos` keeps a real placement (`saveBubblePosition` is skipped while anchored). The caret rectangle comes from `AccessibilityNodeInfo.refreshWithExtraData(EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, …)` (API 26, TextView-based fields only); WebView and Compose fields return the field's own bounds as the honest fallback (`CaretAnchor.exact` false) instead of a guessed column. Only a position crosses the JNI-free bridge, never any text. A caret that moves inside the field while the user types is followed too: `FloatingDictationAccessibilityService.handleSelectionChangedEvent` reports `TYPE_VIEW_TEXT_SELECTION_CHANGED` through `CaretMoveListener.onCaretMoved` only when the event's package and window match the remembered field (a background editor must never drag the pill), never reads the selection indices, and the overlay coalesces a burst of keystrokes with `CARET_ANCHOR_DELAY_MS` (120 ms) before re-anchoring. The motion is a single 200 ms `mMoveAnimator` (`ANCHOR_MOVE_MS`) sliding both axes, shared with the IME avoidance so a keyboard opening mid-anchor retargets the same slide instead of cancelling it halfway. The open card and the resting pill keep their own placement — but closing the card (`collapsePanel`) hands the pill back to the caret: `anchorToCaret()` returns whether it anchored, the edge snap stays the fallback with no focused field (or a snoozed/hidden pill, which is not moved under its fade), and the anchored case restarts the idle timer. A drag still wins until the next focus change, and the compact pill rests in place (`mIsRestingInPlace`) so it never docks away from the field it serves. `FloatingDictationAccessibilityService.deliverText` returns `OverlayDelivery.Kind.INSERTED`, `COPIED` or `FAILED`: the card shows `floating_status_inserted` only when the text really landed in the field and `floating_status_copied` when it went to the clipboard, because a background toast is reduced to a bare app icon on Android 12+.
  - **Text-field scope (1.0.6):** `OverlayScopePolicy.shouldShow` decides whether the pill is on screen. Hiding is `View.GONE` on the attached overlay window — never `stopSelf` — so the foreground service keeps running and reappearing is instant; `isSessionActive` (recording, result pending, transcript awaiting Insert, open card) always wins over the scope, and `mScopeStateKnown` keeps the bubble visible until the first focus event. `FloatingDictationAccessibilityService` reports focus loss from non-editable nodes and treats enabled keyboard packages as non-app windows: never let an IME window hide the bubble or clear `mLastFocusedNode`. A keyboard **opening** is the opposite signal (`handleImeVisibility` 0 → height): `confirmFieldFocusOnKeyboardOpen` re-reads the focus with the start-up probe (so password, digital and 1×1 stubs are still refused), ends a snooze, shows the pill and anchors it to the caret, which covers fields that report their focus only after the keyboard or never. Hiding stays on focus loss (with `HIDE_DELAY_MS`): the field usually keeps focus when the keyboard closes, so the keyboard must not hide the pill.

---

## 5. Legal & Packaging Verification Rules

- **Dual licensing:** App source is **MIT** (`LICENSE`, `UPSTREAM-MIT.txt`, `Cargo.toml`, `crates/aura-core/Cargo.toml`, `crates/aura-llm/Cargo.toml`, `README.md`, `ABOUT.md`). The Nemotron GGUF the app downloads (`nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf`) is **OpenMDW-1.1** (`MODEL_LICENSE.md`, `MODEL_NOTICE.md`, `licenses/OpenMDW-1.1.txt`) — **never describe the model as MIT or CC-BY-4.0**, and **never distribute audio fixtures**.
- **Pinned download integrity:** Keep Hugging Face commit `53ce288f69326b415aeef030cfcb02a08a8096dd` and SHA-256 `86429e8c4f7fdcf9b3312269ad1ca6669478ba7805331c4aea7a2e33e9910d65` synchronized across `app/build.gradle.kts`, `MainActivity.java`, `MODEL_LICENSE.md`, and `MODEL_NOTICE.md`.
- **Immutable/synced notices:** Never rewrite the legal text of `LICENSE`, `MODEL_NOTICE.md` or `licenses/*`: the OpenMDW agreement and the fenced upstream `NOTICE` are pinned by SHA-256 in `scripts/check_license_docs.py`. Keep `THIRD_PARTY_NOTICES.md`, `MODEL_LICENSE.md` and `MODEL_NOTICE.md` byte-identical to their packaged copies in `app/src/main/assets/`. Enforced by `scripts/check_license_docs.py` and `scripts/verify_artifact_notices.py`.

---

## 6. Guardrails, Known Limits & Commit Format

- **DO NOT:** change JNI callback signatures without updating all surfaces; cache `model_language` in `Engine`; drop `catch_unwind`/poison recovery in `transcribe_shared`; add x86/armeabi-v7a ABIs without CPU feature gating; store credentials in plaintext or read them on the UI thread; use literal newlines in `pp_default_prompt`; bundle the speech model into the APK/AAB again; commit secrets or large binaries (`scripts/check_repo_hygiene.py`).
- **DO:** keep `kotlin-stdlib` `1.8.22` constraint; add UI strings to all 8 `values*/strings.xml` locales (verified by `scripts/check_translations.py`); write markers via `MarkerFileHelper`; keep `lintDebug` clean (`abortOnError = true`, justify any new suppressions in place).
- **Adding a new JNI surface:** `static` load order (`c++_shared` → `android_transcribe_app`), Java `native` methods + matching `Java_dev_notune_transcribe_<Class>_<method>` exports in `src/<mod>.rs` (`lib.rs` `pub mod`), register in `AndroidManifest.xml` (no `android:process`), update `app/proguard-rules.pro` if invoked reflectively/by name, keep `scripts/check_jni_parity.py` green.
- **Known limits:** No arm64 device/emulator exists in GitHub Actions (JVM unit tests run in CI; `:app:assembleDebugAndroidTest` compiles instrumentation tests without executing them on hardware). Hardware Bluetooth routing and foldable/tablet runtime behavior require physical device smoke testing.
- **Commits:** Conventional imperative English without trailing period (`feat:`, `fix:`, `chore:`, `ci:`, `docs:`, `refactor:`, `build:`).

---

## 7. Code-Size Programme 1.0.8 (resume here after any context loss)

An active programme halves the production line count of this repository with
**identical runtime behaviour**, removes redundant comments and closes the code
smells. Its state is **not** in this file: it lives in two working documents.

| Document | What it holds |
|---|---|
| **`plan.md`** | Contract, measured baseline, reduction budget, the 18 catalogued smells/regressions with evidence, phases, per-file API contract, risks, Definition of Done |
| **`progress.md`** | The only tracker: global state, phase checklist, per-file budget (86 baseline rows + §3.2 new files), test-fleet map (47 rows + new tests), decisions, verification log, exact next action |

**Phase order (never reorder):** `0` baseline → `S` stabilization (blocking) → `T` test fleet close-out → `1`
comments/whitelist → `2` real shared helpers → `3` god-methods → `4` Rust → `5`
consolidation + layouts → `6` close-out. The current phase, the per-file line
budget (86 baseline rows + new files) and the test-fleet map (47 rows) are only in `progress.md`.

**Resume protocol (mandatory):**

1. Read `plan.md` §0 (equivalence contract), §2 (budget arithmetic), §6 (phases),
   §12 (test-fleet rules) and §13 (target API contract).
2. Read `progress.md` §1 (global state) and its **last section, "Siguiente
   acción exacta"**, and continue from there. Never restart a phase that is
   already `in progress`; never re-litigate a decision recorded in
   `progress.md` §5.
3. Update `progress.md` in the same commit as the code: global state, the file's
   row (`Actual`/`Estado`), and the verification log.

**Non-negotiable rules of that programme:**

- **The test fleet in the repository IS the final fleet.** `app/src/test` holds
  the tests of the refactored final state (bucket K, green now); `tests/pending`
  holds any pending target seams (bucket T, `TARGET PASS x/y` via
  `tests/pending/run.sh`). Rich inherited pure-JVM suites (e.g.
  `PostProcessorTest`, `Credential*Test`, `SubtitleTranslationPipelineTest`)
  are preserved intact while passing (`progress.md` §5 D46) instead of being
  rewritten at the risk of losing edge cases. Tests are written once (`plan.md`
  §12); the only permitted change to a frozen test is `git mv` when promoting
  it from `tests/pending/` to `app/src/test/`. Never relax an assertion, never
  `@Ignore`, never adapt a test to the code: fix the code. Audit with `--follow`
  to distinguish pure `git mv` (`R100`) from edits (`M`) after initial
  creation/rewrite:
  `for f in $(git ls-files 'app/src/test/**/*.java' 'tests/pending/**/*.java'); do n=$(git log --follow --name-status --format="" 06c9f35..HEAD -- "$f" | grep -cE '^(A|M)' || true); [ "$n" -gt 1 ] && echo "EDITED ${n}x $f"; done`
  — its output must stay empty.
- **Test commands:** bucket K runs with `./gradlew testDebugUnitTest` (CI only on
  this host); bucket T runs with `bash tests/pending/run.sh` and prints
  `TARGET PASS x/y`. Report both numbers in `progress.md` after every cluster.
- **A red target bucket is expected.** `tests/pending/` is a deliberate red-first
  suite and must stay **outside** the Gradle source sets so it cannot break the
  debug/release pipelines. Measure it with `tests/pending/run.sh` (`PASS x/y`).
- **Lines are never faked.** No deleted tests or safety guards without replacement, no weakened assertions, emptied
  method bodies, reflection or metaprogramming to hide lines, no feature
  removal, and **no minification** (never collapse multi-statement blocks, nested `if`/`for`/`try`, or >120-char lines to lower `\n` counts; monitor `code_chars` and `gt120` in `plan.md` §1.3). A "clean floor" must never be declared solely from scanning for identical 4–6 line literal blocks; real structural refactoring (shared Rust capture/VAD/streaming plumbing, removing single-caller `Host`-interface boilerplate, multi-Activity UI/spinner/dialog helpers, FQN cleanup, S8/S11, and non-whitelist XML comments) must be executed first, while verifying net reductions in both `total` and `code_chars`. A file that truly reaches its clean real floor after structural work is documented in `progress.md` and
  the deficit is redistributed.
- **CI-first & honest net accounting.** Never pile commits on top of red GitHub Actions. Verify CI with `gh run list --branch refactor/1.0.8-slim` and `gh run view <id> --json conclusion,jobs` — or, if `gh` is not authenticated in the active harness/subshell, query the public GitHub REST API (`https://api.github.com/repos/marodriguezd/Aura-Transcribe/actions/runs?branch=refactor/1.0.8-slim&per_page=10` and `.../actions/runs/<id>/jobs`): a run is ONLY green when **both** `🛡️ Verification & Gauntlet Tests` and `🚀 Build & Deploy APK` report `"conclusion": "success"` (`cancelled` is NEVER green). Never push a separate follow-up `docs:` commit while a code CI run is still executing (it cancels the running build via `cancel-in-progress` and wastes GitHub cache egress quota): always update `progress.md` in the **same commit** as the code change, and group one coherent wave per push. The local `javac` harness must compile `app/src/test` as well as `app/src/main`. Every new file created outside the 86-file baseline must be tracked in `progress.md` §3.2 and avoid `Host`-interface boilerplate that bloats net LOC without eliminating real duplication.
- **Keep concurrency visibility and whitelist comments intact.** Every session/recording ID or state flag read across JNI/`cpal`/UI threads (e.g., `OverlaySessionController.sessionId`) MUST remain `volatile` or synchronized, and every `plan.md` §3 whitelist comment (`// SAFETY:` on Rust `unsafe`, in-place `@SuppressWarnings` justifications, FGS/BLE/`Root = null`/`model_language` invariants) MUST be preserved.
- **Verify where the contract says.** This host is Termux arm64: the §3 ban on
  `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` and `cargo test` still
  applies. Local: the six `scripts/check_*.py` and ten `scripts/test_*.py`
  self-tests, `cargo fmt --all -- --check`, off-device `javac`. Everything else
  (lint, JVM tests, native build, packaging, `verify_artifact_notices.py` / `verify_signing_identity.py`) is GitHub Actions only.
- **Keep every invariant of §4 intact**, including the ones that look like
  smells: the `catch (Throwable)` guards around FGS start and window attach, the
  four `expect()` in `build.rs`/tests, the per-`run()` `model_language` re-read,
  the poisoned-mutex recovery, session generation counters, marker file names and
  formats, the single line `pp_default_prompt`, and the 37 JNI declarations.
  Keep all 37 `#[no_mangle] pub unsafe extern "system" fn` Rust signatures explicit
  in source text (never generate them via macros, or `scripts/check_jni_parity.py`
  will fail), and ensure production Java stays compatible with `minSdk = 26`
  (never introduce un-desugared JDK 11+ APIs such as `List.of()`/`Set.of()`, which
  fail `lintDebug`).
- **Physical device smoke protocol (Termux + local ADB):** always pass an explicit device serial (e.g., `adb -s 127.0.0.1:5555` when both `127.0.0.1:5555` and `localhost:5555` appear), compare the installed APK SHA-256 against the latest CI artifact before testing, never change device audio volumes, never bypass Android permissions or `appops` (`PROJECT_MEDIA`, Accessibility, `voice_recognition_service` — trigger genuine system dialogs instead), and clean up temporary test GGUFs/markers/overlays when finished.
- **Branch discipline for post-1.0.8 UX/feature work:** visual or behavioral redesigns (such as the deferred Wispr Flow-style floating dictation widget redesign tracked in `progress.md` §5 `D59`) MUST be implemented on a separate `feat/` branch after `refactor/1.0.8-slim` merges; never mix UX redesigns into the functionally-equivalent refactor branch.
- **Branch and scope:** work on `refactor/1.0.8-slim`; touch only `app/src/main`,
  `src/`, `crates/`, `res/layout` and the test fleet. `scripts/**`,
  `.github/**`, `res/values*/strings.xml`, model packaging and version pins are
  out of scope.
