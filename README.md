# Aura Transcribe

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-blue.svg)](https://developer.android.com)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-orange.svg)](#requirements--compatibility)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

The application source code is licensed under the GNU General Public License v3.0 only (GPL-3.0-only). Aura is a fork of an MIT-licensed upstream: the upstream-derived parts remain under the MIT License, whose text and copyright are preserved in [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt). Third-party components keep their own terms, and the speech models the app downloads are **not** GPL: Nemotron is distributed under the OpenMDW License Agreement 1.1 (OpenMDW-1.1) and Parakeet under its own Creative Commons terms. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [MODEL_LICENSE.md](MODEL_LICENSE.md).

Aura Transcribe is an on-device speech-to-text application and voice input service for Android. Powered by Rust, ARM NEON SIMD optimizations, and GGML inference kernels, it performs speech recognition locally on the device CPU without requiring an active network connection.

The application functions across multiple Android integration points, providing standard keyboard voice typing, a standalone input method editor (IME), a floating dictation overlay, live captions for system audio, and offline audio file transcription.

**English** · [Español](README_ES.md) · [Deutsch](README_DE.md) · [Français](README_FR.md) · [Italiano](README_IT.md) · [中文](README_ZH.md)

## Download

Get the APK from the [releases page](https://github.com/marodriguezd/Aura-Transcribe/releases) and install it on an arm64 Android device (Android 8.0 or newer; see [Requirements & Compatibility](#requirements--compatibility)). No speech model is bundled: on first run the app offers the model pack recommended for your phone, downloads it from its pinned catalogue and verifies its SHA-256 before installing it. From there you can dictate from the voice keyboard, the floating bubble or the popup, and everything runs on the device. What changed in each version is in [CHANGELOG.md](CHANGELOG.md).

## Screenshots

| Home | Recording | Live subtitles |
| --- | --- | --- |
| ![Home screen](.screenshots/screenshot_home.png) | ![Recording screen](.screenshots/screenshot_recording.png) | ![Live subtitles](.screenshots/screenshot_subtitles.png) |
| Voice models | | |
| ![Voice models screen](.screenshots/screenshot_models.png) | | |

**Contents**

- [Key Features](#key-features)
- [Privacy and Processing Behavior](#privacy-and-processing-behavior)
- [Requirements & Compatibility](#requirements--compatibility)
- [Basic Usage](#basic-usage)
- [Keyboard Interoperability](#keyboard-interoperability)
- [Building from Source](#building-from-source)
- [Continuous Integration and Release Publication](#continuous-integration-and-release-publication)
- [Model Delivery Notes](#model-delivery-notes)
- [Known Limitations](#known-limitations)
- [Attribution](#attribution)

---

## Key Features

- **On-Device Speech Recognition:** Transcription runs 100% locally on quantized GGUF models. No model is bundled: the app downloads the one you pick from a pinned catalogue of nine — [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) for live streaming dictation, Parakeet V3, Whisper, Qwen3-ASR, Cohere and others — verifying each file's SHA-256 before installing it. Audio recordings never leave your device; the single opt-in exception is cloud transcription of audio files (see *Privacy and Processing Behavior*).
- **System-Wide Voice Typing:** Responds to Android's `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` to supply a bottom-sheet dictation panel in compatible keyboards (such as Microsoft SwiftKey) and browser voice fields.
- **Dedicated Input Method Editor (IME):** Includes a standalone voice keyboard for one-tap dictation across apps using standard input method switching.
- **Voice Recognition Service:** Implements the system `SpeechRecognizer` service API for third-party keyboard and app integrations.
- **Floating Dictation Overlay:** Provides a draggable microphone overlay (`SYSTEM_ALERT_WINDOW`) for dictation from any screen. When enabled, an optional Accessibility Service (`FloatingDictationAccessibilityService`) inserts transcribed text directly into the focused field of the active application. If accessibility access is not granted, text is copied to the clipboard.
- **Real-Time Live Subtitles:** Captions internal device audio streams (podcasts, media playback, video calls) locally via the system MediaProjection API, with optional translation of finalized captions. Translation runs on-device with Google ML Kit (a proprietary Google SDK; see THIRD_PARTY_NOTICES.md): the language pack for the chosen pair downloads through Google Play Services the first time it is needed and works offline afterwards, and without it captions simply stay in the original language.
- **Audio File Transcription:** Transcribes pre-recorded audio files directly on-device, with an optional bring-your-own-key cloud engine (OpenAI, Groq, Gemini, or a custom OpenAI-compatible endpoint) that falls back to on-device transcription on any failure.
- **Multi-Device Audio Routing:** Dynamically detects and routes audio from internal microphones, USB audio interfaces, and Bluetooth headsets (SCO and BLE Audio) with automatic switching and manual overrides.
- **Language Coverage:**
  - **User Interface:** Available in 6 languages (English base, Spanish, German, French, Italian, and Simplified Chinese).
  - **Speech Recognition:** The Nemotron streaming model supports 40 language-locales natively with streaming auto-detection; 33 regional locales are directly selectable from the language picker. Additional user-imported GGUF models (e.g., Whisper) can support up to 99 languages.
- **Optional Text Post-Processing:** Configurable formatting and cleanup using a downloaded on-device language model or external OpenAI-compatible API providers (OpenAI, Groq, Gemini, Anthropic, DeepSeek, Cerebras, OpenRouter, Mistral, Together, Ollama, or a custom endpoint), driven by a built-in prompt plus your own named prompts, which you can create and delete.

---

## Privacy and Processing Behavior

- **Speech Recognition is 100% Local:** All acoustic model inference, audio processing, and transcription are executed entirely on your device by default. Microphone input is never uploaded to remote servers; audio files are uploaded only if you explicitly enable the optional cloud transcription engine described below.
- **Optional Remote Text Post-Processing:** AI post-processing is **disabled by default**. If you choose to enable an external API provider (such as Groq or OpenAI), only the recognized **text** (never audio) is transmitted to your configured endpoint (HTTPS for remote providers; cleartext HTTP is permitted only to loopback localhost/127.0.0.1 for a local Ollama server). API keys are stored locally in the application's private storage.
- **Optional Cloud Transcription of Audio Files:** The file-transcription surface can optionally use a cloud speech provider with your own API key (OpenAI, Groq, Gemini, or a custom OpenAI-compatible endpoint). It is **off by default** — the on-device model is the default engine — and when enabled, the audio of the files you transcribe is sent to the provider you configured. Any failure falls back to on-device transcription, and the result screen says so. Live dictation surfaces never use the cloud engine.
- **Offline Mode:** When post-processing is turned off, no text is sent over the network.
- **Release Telemetry and Logging:** In release builds, logging of raw transcription text and sensitive error details is stripped.

---

## Requirements & Compatibility

### Supported Android Devices
- **Operating System:** Android 8.0 (API 26) through Android 17 (API 37).
- **Target ABI:** `arm64-v8a` **only**, aligned for 16 KB memory pages.
- **Processor Requirements:** ARMv8.2-A CPU with `dotprod` and `fp16` vector extensions. Devices with 32-bit ARM processors or x86/x86_64 architectures are unsupported.

### Build Toolchain
- **JDK:** 17 (LTS)
- **Android SDK:** Platform `android-37` (Android 17)
- **Android NDK:** `28.2.13676358`
- **Rust Toolchain:** Rust stable (2021 edition) with target `aarch64-linux-android`
- **cargo-ndk:** `4.1.2` (the version CI pins; `cargo install cargo-ndk --version 4.1.2`)
- **CMake & Ninja:** Required for native build dependencies

Cross-compilation is supported on `linux-x86_64`, `linux-aarch64`, `darwin-x86_64`, `darwin-arm64` (Apple Silicon), and Windows hosts.

---

## Basic Usage

### 1. Voice Typing Popup
1. Open Aura Transcribe and grant the Microphone permission.
2. In any application, tap the microphone key on a compatible keyboard or inside a voice search input.
3. The bottom-sheet dialog will transcribe speech in real time and insert the final text upon completion.

### 2. Dedicated Voice Keyboard (IME)
1. Enable Aura Transcribe in **Android Settings → System → Languages & Input → On-Screen Keyboards**.
2. Switch to Aura Transcribe using your active keyboard's globe/switcher key.
3. Tap the recording surface to speak; transcribed text is committed directly to the active text field.

### 3. Floating Dictation Overlay
1. Start the overlay from the home screen and grant the system overlay permission (`SYSTEM_ALERT_WINDOW`).
2. Tap the floating microphone bubble to start and stop dictation.
3. To enable direct text insertion into active inputs across other apps, turn on the optional Accessibility Service under **Android Settings → Accessibility**. The application displays an explanatory disclosure before navigating to system settings. If disabled, transcribed text is copied to the clipboard instead.

### 4. Live Subtitles
1. Tap **Start Live Subtitles** on the home screen.
2. Approve the standard Android system MediaProjection prompt (*"Start recording or casting?"*) to begin captioning internal device audio.

---

## Keyboard Interoperability

| Keyboard Application | Compatibility Mode | Notes |
| :--- | :--- | :--- |
| **Microsoft SwiftKey** | Speech Intent Popup | Opens the bottom-sheet panel directly. *(Disable "Multi-modal voice typing" in SwiftKey Rich Input settings)* |
| **AnySoftKeyboard** | Speech Intent Popup | Microphone key launches the bottom-sheet panel. |
| **HeliBoard / FlorisBoard** | IME Switcher | Microphone key switches directly to the Aura Transcribe voice keyboard. |
| **FUTO Keyboard** | IME Switcher | Switch to Aura Transcribe via the globe/input switcher key. |
| **Fossify / OpenBoard** | IME Switcher | Switches to the Aura Transcribe voice keyboard. |
| **Gboard** | System IME Switcher | Gboard's microphone button is locked to Google Speech Services; switch to Aura Transcribe using the system keyboard switcher. |

---

## Building from Source

### 1. Clone the Repository
```bash
git clone https://github.com/marodriguezd/Aura-Transcribe.git
cd Aura-Transcribe
```

### 2. No Model to Download
Neither the APK nor the AAB carries the speech model, so a build needs no model
download and both artifacts stay small. The app imports a `.gguf` from its model
list (or downloads one) on first run; see [Model Delivery Notes](#model-delivery-notes).

### 3. Build Native Rust Libraries
Compile the native `cdylib` and JNI bindings for `arm64-v8a`:
```bash
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release
```
*(Note: `./gradlew assembleDebug` will invoke this automatically if the `.so` library is missing.)*

### 4. Assemble Debug APK
```bash
./gradlew assembleDebug
```
The output APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

### 5. Run Verification Gates
```bash
./gradlew :app:testDebugUnitTest           # JVM unit tests (does not build the native library)
./gradlew :app:lintDebug                   # Android Lint checks
./gradlew :app:checkNativeAlignment        # 16 KB page alignment of every shipped .so
./gradlew :app:verifyNativeAlignmentGate   # Native-alignment gate on synthetic inputs
./gradlew :app:verifyNativeBuildDecision   # Native task selection on synthetic task lists

python3 scripts/check_license_docs.py          # License metadata and packaged notice parity
python3 scripts/check_release_workflow.py      # Release workflow publishing guards
python3 scripts/check_release_notes.py         # Release notes word count and version check
python3 scripts/check_jni_parity.py            # Java native declarations <-> Rust JNI exports
python3 scripts/check_repo_hygiene.py          # Repository hygiene and secret scan
python3 scripts/check_translations.py          # Translation parity across the 6 locales
cargo fmt --all -- --check                     # Rust formatting
```

`verifyNativeBuildDecision` and `verifyNativeAlignmentGate` exercise the native
task-selection and alignment rules against synthetic inputs, so they need no
native build and no Android SDK.

### 6. Build Release Artifacts
```bash
# Signed release APK
./gradlew assembleRelease

# Signed release App Bundle
./gradlew bundleRelease
```

> [!WARNING]
> Without an authorized `release.keystore` (plus `STORE_PASS`, `KEY_ALIAS`,
> `KEY_PASS`) `assembleRelease` succeeds but produces an **unsigned**
> `app-release-unsigned.apk`, which is not a distributable release. If a
> keystore is present but any of the three credentials is missing, the build fails
> immediately rather than falling back to a debug or default key.

---

## Continuous Integration and Release Publication

| Workflow | Trigger | Produces | Publishes |
|---|---|---|---|
| [`debug_telegram.yml`](.github/workflows/debug_telegram.yml) | Push to `main`/`feat/**`, any pull request, manual | Debug APK signed with the repository's debug key | A workflow artifact on every run; the APK is sent to the Telegram bot on pushes and manual runs only — pull requests get the gates and the artifact, never a notification |
| [`android_release.yml`](.github/workflows/android_release.yml) | Tag `v*`, manual dispatch (`validation_only: true` default) | Signed release **APK and AAB** | A GitHub Release with both files on `v*` tags (unless `validation_only` is true), and only after every gate passes |

### Model delivery

Neither artifact carries the speech model: the app downloads models in-app from
its pinned catalogue of nine, and the model list also imports any other `.gguf`
the user brings. The full rationale and the terms that ship inside both artifacts
are in [Model Delivery Notes](#model-delivery-notes).

### Checks CI enforces automatically

On every push to `main`/`feat/**` and on every pull request the debug workflow
runs `cargo fmt --all -- --check`, `cargo test --workspace`, the pure-Python
gates and self-tests (`check_license_docs.py`, `check_release_workflow.py`,
`report_cargo_licenses.py`, `check_translations.py`, `send_telegram.py`,
`verify_artifact_notices.py`, `check_jni_parity.py`,
`check_release_notes.py`, `verify_signing_identity.py`, `check_repo_hygiene.py`),
`:app:testDebugUnitTest`, `:app:verifyNativeAlignmentGate`,
`:app:verifyNativeBuildDecision`,
`:app:assembleDebug`, `:app:assembleDebugAndroidTest`, `:app:lintDebug`, and
`:app:checkNativeAlignment`. Every step that pipes through `tee` sets
`set -e -o pipefail`, so a filter cannot turn a red gate green.

The release workflow runs the same validation gates first, then in `build-release`:

- extracts `versionName` from `app/build.gradle.kts` and checks any `v*` tag ref against `v${VERSION_NAME}` before installing heavy toolchains;
- refuses to run when any of the four signing secrets (`KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS`, `KEY_PASS`) is absent, and verifies the decoded keystore against the pinned certificate fingerprint (`keystore/release-cert.sha256`) before the build;
- runs `:app:lintDebug`, builds `assembleRelease` and `bundleRelease` in separate invocations, and runs `:app:checkNativeAlignment`;
- verifies the packaged APK with `zipalign -c -P 16 -v 4` (the 16 KB requirement of Android 17), `apksigner verify --print-certs`, debug-key rejection, `verify_signing_identity.py`, and `verify_artifact_notices.py --kind apk`;
- verifies the packaged AAB with `jarsigner -verify -certs` (inspecting stdout because `jarsigner -verify` exits `0` on unsigned bundles), `keytool -printcert -jarfile`, debug-key rejection, `verify_signing_identity.py`, and `verify_artifact_notices.py --kind aab`.

Artifact upload and `Create Release` run only when `startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)` holds and every gate above has passed.

### Checks that run on a device, not in CI

Instrumentation tests (`:app:assembleDebugAndroidTest`) and runtime validation on
physical phones, tablets, foldables, or Bluetooth headsets require a real arm64
device. No arm64 device or emulator is available in GitHub Actions runners, so
instrumentation tests are compiled in CI rather than executed there, and each
release is exercised on a physical phone before it leaves pre-release status.

The release workflow's signing path is exercised on every `v*` tag: the published
artifacts are built and signed in CI with the project's persistent keystore and
verified against the pinned certificate fingerprint. A local build has no access
to those credentials, so what is verified locally is the failure behavior:
without credentials the output is unsigned and unpublishable, and an artifact
signed with the repository debug key is rejected.

---

## Model Delivery Notes

The speech model is a separately licensed data asset, so it is never packaged:

- neither the **Release APK** nor the **Release AAB** carries a GGUF, and there is
  no Play Asset Delivery asset pack either;
- on first run the app offers the verified downloads recommended for the device
  (Nemotron 3.5 or Parakeet V3), and the Models screen downloads any of the nine
  catalogue models in-app — each pinned by revision and verified by SHA-256 —
  so a different accuracy/size trade-off needs no new build of the app;
- the model list also imports any other `.gguf` the user brings.

`MODEL_LICENSE.md`, `MODEL_NOTICE.md` and `licenses/OpenMDW-1.1.txt` still ship
in both artifacts (`assets/…` in the APK, `base/assets/…` in the AAB), and
`scripts/check_license_docs.py` fails if a bundled model is reintroduced.

---

## Known Limitations

- **Hardware Architecture Restriction:** The application only runs on 64-bit ARM hardware (`arm64-v8a`) with ARMv8.2 dotprod/fp16 support. It does not run on x86 or x86_64 emulators or devices.
- **Accessibility Insertion Support:** Direct text insertion via the floating overlay relies on Android's Accessibility framework. Non-standard or web-based text fields that do not expose editable accessibility nodes may require manually pasting from the clipboard.

---

## Attribution

### Upstream Project

This repository is an independent fork of [Offline Voice Input](https://github.com/notune/android_transcribe_app) (`notune/android_transcribe_app`), originally created by Noah Mühl and based on upstream release [v0.1.18](https://github.com/notune/android_transcribe_app/commit/d95e3a7e5555fa7309975751dc790e2c96387a28).

Subsequent additions and architectural changes in this fork—including multi-device audio routing, floating dictation overlays, optional remote text post-processing, and multi-surface integrations—were developed independently and are not associated with the original upstream author.

This fork's own code — and the combined work — is distributed under the GNU General Public License v3.0 only (GPL-3.0-only). The upstream-derived parts remain under the MIT License, preserved verbatim in [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt).

### Ports from Handy

Two stages of the dictation pipeline are ports of [Handy](https://github.com/cjpais/Handy) (Handy Computer, MIT License): the deterministic custom-word proximity correction (`crates/aura-core/src/proximity.rs`, ported from Handy's `apply_custom_words`, including its Soundex weighting) and the deterministic filler/stutter cleanup (`crates/aura-core/src/cleanup.rs`, ported from Handy's `audio_toolkit/text.rs`). Handy's MIT license text ships in [licenses/handy-MIT.txt](licenses/handy-MIT.txt) and inside every APK/AAB at `assets/licenses/handy-MIT.txt`. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) §1.

### Third-Party Credits

- **Speech Model Architecture:** [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) by NVIDIA, quantized to GGUF (Q4_K_M) by [handy-computer](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf) (model terms: OpenMDW-1.1; see [MODEL_LICENSE.md](MODEL_LICENSE.md)). The catalogue also offers [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) and seven further downloadable models, each under its own terms (see [MODEL_LICENSE.md](MODEL_LICENSE.md)).
- **Inference Kernels:** [transcribe.cpp](https://github.com/handy-computer/transcribe.cpp) and [ggml](https://github.com/ggerganov/ggml) by CJ Pais and Georgi Gerganov.
- **Audio Capture:** [cpal](https://github.com/RustAudio/cpal) (Cross-Platform Audio Library).
