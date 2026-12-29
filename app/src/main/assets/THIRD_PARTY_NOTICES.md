# Third-Party Notices and License Scope

This file states which parts of Aura Transcribe are covered by which terms. The
repository-root `LICENSE` applies the **GPL-3.0** to the application source code
as a combined work, except where a component below is explicitly identified as
third-party material under separate terms — the upstream-derived code among it,
which remains under its original MIT terms. **This file does not relicense
third-party content.**

## 1. Application code (GPL-3.0) and upstream code (MIT)

Aura Transcribe is an independent fork of [Offline Voice Input](https://github.com/notune/android_transcribe_app), based on upstream release [v0.1.18 / commit d95e3a7e5555fa7309975751dc790e2c96387a28](https://github.com/notune/android_transcribe_app/commit/d95e3a7e5555fa7309975751dc790e2c96387a28), originally created by Noah Mühl.

- The upstream MIT license and its original copyright notice
  (`Copyright (c) 2025 Noah Mühl`) are preserved unchanged in
  [`licenses/UPSTREAM-MIT.txt`](licenses/UPSTREAM-MIT.txt), and they continue
  to cover the upstream-derived parts of the codebase (§5 inventories the
  files that remain byte-identical to upstream). No upstream notice was
  removed, renamed or reattributed.
- Fork-authored code, and the combined work as a whole, are distributed
  under the **GNU General Public License v3.0 only (GPL-3.0-only)**: the
  root [`LICENSE`](LICENSE) carries the GPL-3.0 text and ships inside every
  APK/AAB at `assets/LICENSE`, alongside this file.
- The MIT condition — retain the copyright notice and permission notice in
  copies or substantial portions — is satisfied by shipping
  `licenses/UPSTREAM-MIT.txt` inside every APK/AAB at
  `assets/licenses/UPSTREAM-MIT.txt`, alongside this file.
- Two stages of the dictation pipeline are ports of [Handy](https://github.com/cjpais/Handy)
  (Handy Computer, MIT License): the deterministic custom-word
  proximity correction (`crates/aura-core/src/proximity.rs`, ported
  from Handy's `apply_custom_words`, including its Soundex weighting)
  and the deterministic filler/stutter cleanup
  (`crates/aura-core/src/cleanup.rs`, ported from Handy's
  `audio_toolkit/text.rs`). Handy's MIT license text ships in
  [`licenses/handy-MIT.txt`](licenses/handy-MIT.txt) and inside every
  APK/AAB at `assets/licenses/handy-MIT.txt`.

## 2. Speech-recognition models (not MIT)

- **Base model:** [NVIDIA Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b).
- **Quantized asset:** [handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf), revision `53ce288f69326b415aeef030cfcb02a08a8096dd`.
- **Terms:** OpenMDW License Agreement 1.1 (OpenMDW-1.1)
  (<https://openmdw.ai/license/1-1/>). The agreement is reproduced in
  [`MODEL_LICENSE.md`](MODEL_LICENSE.md) and preserved **byte-for-byte** from the
  upstream repository as [`licenses/OpenMDW-1.1.txt`](licenses/OpenMDW-1.1.txt)
  (2,619 bytes, SHA-256 `2ab44b68…6a74df`); the model's notice of origin is
  reproduced in [`MODEL_NOTICE.md`](MODEL_NOTICE.md).
- **Artifact:** `nemotron-3.5-asr-streaming-0.6b-Q8_0.gguf`,
  SHA-256 `b94545b313b3223fda7b2857a52681da813935c2127643d1e9ff0c23d988089c`.

The model weights are a **separately licensed data asset**. They are not MIT
and are not relicensed by this repository; conversely, MIT is not asserted over
the GGUF. OpenMDW-1.1 requires a distributor to retain (1) a copy of the
agreement and (2) the notices of origin supplied with the model materials; both
ship in the APK (`assets/`) and in the AAB's base module (`base/assets/`), and
`scripts/verify_artifact_notices.py` rejects an artifact without them.

OpenMDW-1.1 is identified by NVIDIA's own model-card metadata as
`license_name: openmdw-1.1` under `license: other`. It is **not** claimed here to
be an SPDX-listed or OSI-approved license, and it is not represented by an SPDX
identifier. The tag `LicenseRef-OpenMDW-1.1` appears only where tooling requires
a short identifier.

### Parakeet TDT 0.6B v3 (CC-BY-4.0)

- **Base model:** [NVIDIA Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3).
- **Quantized asset:** [handy-computer/parakeet-tdt-0.6b-v3-gguf](https://huggingface.co/handy-computer/parakeet-tdt-0.6b-v3-gguf), revision `d8d8c32cb2017c57e5307767343e97870f8a7f53`.
- **Terms:** Creative Commons Attribution 4.0 International (CC-BY-4.0)
  (<https://creativecommons.org/licenses/by/4.0/>). The verbatim text ships as
  [`licenses/CC-BY-4.0.txt`](licenses/CC-BY-4.0.txt) (18,657 bytes, SHA-256
  `9ba9550a…29411`); attribution and the indicated changes are in
  [`MODEL_NOTICE.md`](MODEL_NOTICE.md) and [`MODEL_LICENSE.md`](MODEL_LICENSE.md).
- **Artifact:** `parakeet-tdt-0.6b-v3-Q4_K_M.gguf`,
  SHA-256 `b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181`.

### Other models linked from the model list

The model list also offers seven further GGUF conversions, which the app
downloads in-app from the pinned revision and verifies against the recorded
SHA-256 before installing (a browser download followed by a manual import
remains possible). Each link is pinned to a Hugging Face revision (see
`ModelsActivity.java`) and the full record —
revision, artifact SHA-256 and terms — is in
[`MODEL_LICENSE.md`](MODEL_LICENSE.md) ("Other models linked from the model
list"), verified against the Hugging Face API on 2026-12-09. Summary:

- **Parakeet TDT CTC 110M** ([nvidia/parakeet-tdt_ctc-110m](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m), via [handy-computer/parakeet-tdt_ctc-110m-gguf](https://huggingface.co/handy-computer/parakeet-tdt_ctc-110m-gguf)) — CC-BY-4.0.
- **Canary 180M Flash** ([nvidia/canary-180m-flash](https://huggingface.co/nvidia/canary-180m-flash), via [epapanita/canary-180m-flash-gguf](https://huggingface.co/epapanita/canary-180m-flash-gguf)) — CC-BY-4.0 (license rests on the model card's metadata; the conversion repository carries no `LICENSE` file).
- **SenseVoice Small** ([FunAudioLLM/SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall), via [handy-computer/SenseVoiceSmall-gguf](https://huggingface.co/handy-computer/SenseVoiceSmall-gguf)) — FunASR model license (non-standard; review before relying on it for distribution).
- **Whisper Small** ([openai/whisper-small](https://huggingface.co/openai/whisper-small), via [handy-computer/whisper-small-gguf](https://huggingface.co/handy-computer/whisper-small-gguf)) — Apache-2.0.
- **Qwen3-ASR 0.6B** ([Qwen/Qwen3-ASR-0.6B](https://huggingface.co/Qwen/Qwen3-ASR-0.6B), via [handy-computer/Qwen3-ASR-0.6B-gguf](https://huggingface.co/handy-computer/Qwen3-ASR-0.6B-gguf)) — Apache-2.0.
- **Cohere Transcribe 2 Nano** ([CohereLabs/cohere-transcribe-2.0-nano](https://huggingface.co/CohereLabs/cohere-transcribe-2.0-nano), via [cstr/cohere-transcribe-2.0-nano-GGUF](https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF)) — Apache-2.0 (as declared on the conversion repository's model card).

Like Nemotron and Parakeet, these weights are separately licensed data assets:
not MIT, and not relicensed by this repository.

### Downloadable companion LLMs (local post-processing)

Local post-processing can run on four small language models — the
first a LiteRT-LM (`.litertlm`) artifact, the other three GGUF files —
which the app downloads in-app from the pinned revision and verifies
against the recorded SHA-256 before installing into
`filesDir()/llm_models/` (a manual import remains possible). The full
record — revision, artifact SHA-256 and terms — is in
[`MODEL_LICENSE.md`](MODEL_LICENSE.md) ("Downloadable companion LLMs for
local post-processing"), verified against the Hugging Face API on
2026-12-10 (the Qwen3.5 0.8B pin on 2026-12-25). Summary:

- **Qwen3.5 0.8B** (via [litert-community/Qwen3.5-0.8B](https://huggingface.co/litert-community/Qwen3.5-0.8B); mixed48-Hadamard — mixed int4/int8, fp32 activations) — Apache-2.0.
- **Qwen3 1.7B** ([Qwen/Qwen3-1.7B](https://huggingface.co/Qwen/Qwen3-1.7B), via [unsloth/Qwen3-1.7B-GGUF](https://huggingface.co/unsloth/Qwen3-1.7B-GGUF)) — Apache-2.0.
- **Qwen3 4B** ([Qwen/Qwen3-4B](https://huggingface.co/Qwen/Qwen3-4B), via [Qwen/Qwen3-4B-GGUF](https://huggingface.co/Qwen/Qwen3-4B-GGUF)) — Apache-2.0.
- **SmolLM3 3B** ([HuggingFaceTB/SmolLM3-3B](https://huggingface.co/HuggingFaceTB/SmolLM3-3B), via [ggml-org/SmolLM3-3B-GGUF](https://huggingface.co/ggml-org/SmolLM3-3B-GGUF)) — Apache-2.0. Its card lists EN, FR, ES, IT, PT, ZH, AR and RU — no German.

Like the speech models, these weights are separately licensed data assets:
not MIT, and not relicensed by this repository.

## 3. Native runtime dependencies

- `transcribe-cpp` 0.6.0 — MIT; see [`licenses/transcribe-cpp-MIT.txt`](licenses/transcribe-cpp-MIT.txt).
- `CrispASR` 0.8.61 — MIT (Copyright (c) 2023-2026 The ggml authors, and
  Copyright (c) 2020-present Silero Team for the Silero timestamp
  post-processing its licence file names); see
  [`licenses/crispasr-MIT.txt`](licenses/crispasr-MIT.txt). CrispASR is the
  second ASR runtime (migration piece M1, 2026-12-20): the Cohere
  Transcribe v2 models run on it behind the engine's per-model dispatch,
  because on `transcribe-cpp` the Nano loops hallucinated text over pure
  silence while on CrispASR it emits nothing (measured on desktop and on
  device in the model spike). It is compiled from the pinned source (tag
  `v0.8.61`, commit `1c8cfaab997d4bec962faa0079798219f3af62b8`) by
  `scripts/build_crispasr.sh` — the official prebuilt Android libraries
  are 4 KB-aligned and fail this project's 16 KB alignment gate. It
  brings its own `ggml` fork (MIT; see
  [`licenses/ggml-MIT.txt`](licenses/ggml-MIT.txt)) as `libggml.so`,
  `libggml-base.so` and `libggml-cpu.so`, and links the LLVM OpenMP
  runtime `libomp.so` copied from Android NDK 28.2.13676358 (Apache-2.0
  with LLVM exceptions; see [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)
  and [`licenses/LLVM-exception.txt`](licenses/LLVM-exception.txt)). The
  maintainer approved the adoption on 2026-12-20 under the house library
  policy; the adoption check of the same day queried the OSV database
  for the pinned commit: **no known vulnerabilities were returned**.
- `ggml`, supplied by `transcribe-cpp` — MIT; see [`licenses/ggml-MIT.txt`](licenses/ggml-MIT.txt). Individual ggml sources also carry their merged
  contributors' copyright notices (including Intel Corporation, Arm Limited,
  the Mozilla Foundation, and the YaRN authors Jeffrey Quesnelle and Bowen
  Peng); they are covered by the same ggml MIT grant whose text ships as
  `licenses/ggml-MIT.txt`.
- `miniz` 3.1.1 — MIT (Copyright 2013-2014 RAD Game Tools and Valve Software;
  Copyright 2010-2014 Rich Geldreich and Tenacious Software LLC). Vendored as
  an unmodified release snapshot inside `transcribe-cpp-sys`
  (`src/third_party/miniz`) and compiled into the native engine library that
  ships in the APK/AAB; its license text is preserved as
  [`licenses/miniz-MIT.txt`](licenses/miniz-MIT.txt), byte-identical to the
  license traveling with the vendored snapshot.
- `cpal` — Apache-2.0; see [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt).
- `libc++_shared.so` — the C++ runtime copied from Android NDK 28.2.13676358
  (LLVM libc++), dual-licensed under the University of Illinois/NCSA license and
  Apache-2.0 with LLVM exceptions. See
  [`licenses/libc++-NOTICE.txt`](licenses/libc++-NOTICE.txt) and
  [`licenses/LLVM-exception.txt`](licenses/LLVM-exception.txt). It is shipped
  dynamically because `transcribe-cpp` links against it.
- Other direct crates declared in the workspace (`Cargo.toml` and
  `crates/aura-core/Cargo.toml`: `anyhow`,
  `log`, `android_logger`, `jni`, `libc`, `once_cell`, `crossbeam-channel`,
  `strsim`) use permissive upstream options, commonly MIT and/or Apache-2.0.
- Every Rust-built binary additionally carries the Rust standard library's own
  vendored dependencies (`miniz_oxide`, `addr2line`, `gimli`, `hashbrown`,
  `rustc-demangle`, `object`, `libc`, `memchr`; MIT and/or Apache-2.0). These
  are toolchain components: they are invisible to `cargo metadata`, so they do
  not appear in the generated inventories, and their license texts travel with
  the Rust toolchain. The `miniz_oxide` Rust crate is unrelated to the C
  `miniz` snapshot above.

**Resolved Rust inventory, regenerated 2026-10-19:** 122 resolved package
entries, 0 missing both `license` and `license-file` metadata, 3 with composite
expressions outside the reviewed allowlist. The workspace crates report `GPL-3.0-only`.
The three flagged entries are target-specific and are **not** Android build
inputs: `r-efi` (`MIT OR Apache-2.0 OR LGPL-2.1-or-later`) and `wasip2` /
`wit-bindgen` (`Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT`). They
remain a review item before the inventory can become a hard
`--fail-on-unknown` gate; Cargo's graph includes build-time and non-Android
targets, so the inventory is metadata, not proof of what ships in the APK.

## 4. Android runtime dependencies

The resolved `:app:releaseRuntimeClasspath` inventory contains **94 modules**,
regenerated 2026-12-14 with the ML Kit restoration:

| Declared license | Modules |
|---|---|
| Apache-2.0 (in its several textual spellings) | 88 |
| Android Software Development Kit License | 3 |
| ML Kit Terms of Service | 2 |
| Blank manifest field (reconciled below) | 1 |

AndroidX, Material Components, OkHttp, Kotlin standard-library artifacts and
Google Play Services are Apache-2.0. Three Google Play Services modules declare
the [Android SDK terms](https://developer.android.com/studio/terms.html); the two
ML Kit modules declare the [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms),
and Google ML Kit has separate [usage and attribution guidelines](https://developers.google.com/ml-kit/language/translation/translation-terms).
Those provider terms are **not** replaced by the application's GPL-3.0 license
and must be evaluated by whoever redistributes the app.

The ML Kit modules, and the Play Services modules declaring the Android SDK
terms, enter the graph solely as ML Kit Translate's transitives (no other
`com.google.android.gms` dependency is declared). ML Kit Translate was removed
for the 2026-12 GPL-3.0 relicense and deliberately reintroduced by the
maintainer's decision of 2026-12-13, which restored live-subtitle translation
and dropped F-Droid as a distribution channel; the application's own code
remains GPL-3.0-only (§1), and ML Kit is the one sanctioned proprietary
exception.

One metadata inconsistency was reconciled manually: `org.jspecify:jspecify:1.0.0`
has a blank license-name field in its manifest while its POM declares
Apache-2.0. The report records the blank field rather than silently filling it.

`dev.chrisbanes.haze:haze` and `dev.chrisbanes.haze:haze-blur` **2.2.0**
([Haze](https://github.com/chrisbanes/haze), Copyright Christopher Banes and
the Haze project contributors) are **Apache-2.0**; the Apache-2.0 text ships
as [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt). Haze is the backdrop
capture and blur engine of the glass kit's backdrop mode — the in-window
frosted glass of the visual-phase polish pass. The maintainer approved the
adoption on 2026-12-19 under the house library policy: a library that
contributes, eases and accelerates the work is used, on the single condition
that it carries no known vulnerabilities, checked at adoption and recorded.
The adoption check of 2026-12-19 queried the OSV database (which aggregates
the GitHub Advisory Database and the Maven-ecosystem advisories) for
`dev.chrisbanes.haze:haze`, `:haze-blur`, `:haze-android`,
`:haze-blur-android` and `:haze-utils` at 2.2.0, for `haze` and `haze-blur`
at any version, and for the new transitives the adoption resolves
(`androidx.collection:collection` 1.7.0 and
`org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose` 2.11.0):
**no known vulnerabilities were returned for any of them**. Its remaining
transitives are the Compose and Kotlin artifacts the build already pins (the
JetBrains Compose multiplatform wrappers resolve onto the BOM's AndroidX
artifacts). The resolved inventory above was regenerated before this
adoption; its counts are refreshed at the next `:app:generateLicenseReport`
regeneration (§8).

`com.google.ai.edge.litertlm:litertlm-android` **0.21.0**
([LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), Copyright The
LiteRT-LM Authors) is **Apache-2.0**; the Apache-2.0 text ships as
[`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt). LiteRT-LM is the
Kotlin runtime of the local LLM (pieces M2–M4 of the
LiteRT-LM migration): it serves `.litertlm` models behind the
`LocalLlmRunner` seam, and it is the stage's only engine since M4
retired the llama.cpp stack. The maintainer adopted it on 2026-12-25,
replacing llama.cpp as the house LLM runtime, under the
house library policy: a library that contributes, eases and accelerates
the work is used, on the single condition that it carries no known
vulnerabilities, checked at adoption and recorded. The adoption check of
2026-12-25 queried the OSV database (which aggregates the GitHub
Advisory Database and the Maven-ecosystem advisories) for
`com.google.ai.edge.litertlm:litertlm-android` at 0.20.1 and for the new
transitives the adoption resolves (`com.google.ai.edge.litert:litert`
and `:litert-gpu` 2.4.1, `com.google.code.gson:gson` 2.14.0,
`org.jetbrains.kotlin:kotlin-reflect` 2.4.0 and
`org.jetbrains.kotlinx:kotlinx-coroutines-android` 1.11.0): **no known
vulnerabilities were returned for any of them**. The pin moved to
0.21.0 on 2026-12-27, on the maintainer's order after his A059 bench
measured it against 0.20.1 with the same house model (CPU prefill ×2,
CPU time-to-first-token −49 %, decode +6–11 % on both backends, no
GPU regression, +0.9 s CPU engine init). The upgrade check of
2026-12-27 re-queried the OSV database for
`com.google.ai.edge.litertlm:litertlm-android` at 0.21.0 and for the
transitives the upgrade resolves (`com.google.ai.edge.litert:litert-gpu`
and `:litert-api` at 2.5.0 and the new `:litert-ynnpack` 2.5.0 — the
plain `:litert` artifact the 0.20.1 adoption resolved at 2.4.1 is
excluded by the 0.21.0 POM and no longer resolves — plus
`com.google.code.gson:gson` 2.14.0,
`org.jetbrains.kotlin:kotlin-reflect` 2.4.0 and
`org.jetbrains.kotlinx:kotlinx-coroutines-android` 1.11.0, unchanged):
**no known vulnerabilities were returned for any of them**. The
consumer-reported manifest-merge error on 0.21.0 (escoba M1 fixing
file) did not reproduce in the bench vehicle (AGP 9.4.1); the final
confirmation in this app's own build is the adoption change's CI run.
Its AAR declares
minSdk 24 (the app floor is 26) and ships arm64-v8a and x86_64 native
libraries (the app ships arm64-v8a). The resolved inventory above
still reflects the 0.20.1 resolution; its counts are refreshed at the
next `:app:generateLicenseReport` regeneration (§8).

`com.android.compose.screenshot:screenshot-test-gradle-plugin` and
`com.android.tools.screenshot:screenshot-validation-api` **0.0.1-alpha16**
([Compose Preview Screenshot Testing](https://developer.android.com/studio/preview/compose-screenshot-testing),
Copyright The Android Open Source Project) are **Apache-2.0**; the
Apache-2.0 text ships as
[`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt). The tool is the
render harness of piece R1, route A: it renders the Compose screens to
reference PNGs on the host from `@PreviewTest` previews in the
`screenshotTest` source set (layoutlib), so a visual change is reviewed
in render and golden drift fails `validateDebugScreenshotTest` like any
other guardrail. It is **test-only** — a `screenshotTestImplementation`
dependency and a build plugin; it never enters the release runtime
classpath, is not packaged into the APK/AAB, and so does not appear in
the resolved inventory above. Route A is the fallback the maintainer
pre-registered for R1, adopted after Paparazzi 1.3.5 proved
incompatible with the repo's AGP 9.4.1 (its plugin drags AGP 8.4.2
onto the build classpath; PR #234 holds the evidence): this plugin's
POM depends only on kotlin-stdlib, so it drags no AGP version. The
adoption check of 2026-12-20 queried the OSV database (which aggregates
the GitHub Advisory Database and the Maven-ecosystem advisories) for
`com.android.compose.screenshot:screenshot-test-gradle-plugin`,
`com.android.compose.screenshot:com.android.compose.screenshot.gradle.plugin`
and `com.android.tools.screenshot:screenshot-validation-api` at
0.0.1-alpha16: **no known vulnerabilities were returned for any of
them**. The tool is published only on its experimental 0.0.1-alpha
line; 0.0.1-alpha16 is the latest published and the version the
official documentation pairs with AGP >= 8.5 — the pin is deliberate
and moves only with the AGP line it serves.

`okhttp` 5.5.1 also packages the Public Suffix List data (in the Android
artifact, the asset `assets/PublicSuffixDatabase.list`), compiled from
**The Public Suffix List**, which is distributed under the
**Mozilla Public License 2.0** (MPL-2.0). The `NOTICE` OkHttp published for
it in the 4.12.0 jar (`okhttp3/internal/publicsuffix/NOTICE`; the 5.x
artifacts no longer carry that file) is reproduced verbatim as
[`licenses/okhttp-NOTICE.txt`](licenses/okhttp-NOTICE.txt). The
MPL-2.0 source form remains available at
<https://publicsuffix.org/list/public_suffix_list.dat> and the license text at
<https://mozilla.org/MPL/2.0/>. MPL-2.0's conditions attach to the PSL data
file itself and do not relicense the application or OkHttp (Apache-2.0).

`org.json:json`, JUnit and MockWebServer are **test-only**
(`testImplementation`); `org.json` is not packaged into the app. The app uses the
platform's `org.json` API at runtime. Build tools and test frameworks are not
bundled in the release APK/AAB.

The **Syne** typeface (Copyright 2019 The Syne Project Authors,
<https://gitlab.com/bonjour-monde/fonderie/syne-typeface>) is bundled as the
font resources `app/src/main/res/font/syne_bold.ttf` (Bold, weight 700) and
`app/src/main/res/font/syne_extrabold.ttf` (ExtraBold, weight 800), version
2.200 as served by Google Fonts
(`https://fonts.googleapis.com/css2?family=Syne:wght@700;800`, files under
`fonts.gstatic.com/s/syne/v24/`) on 2026-12-19. Syne is distributed under the
**SIL Open Font License, Version 1.1**, whose text — with the family's
copyright notice — ships as
[`licenses/OFL-1.1.txt`](licenses/OFL-1.1.txt). Syne carries the headline
registers of the Compose type scale (display, headline, title-large and the
T3 registers) and the Home stats numeral, adopted on 2026-12-19 in the
Mountain-similarity pass: Project Mountain's headlines are set in Syne and
Mountain's rendered line is the house visual standard. The Regular weight is
not bundled — no Aura register consumes it, as body text keeps the platform
family.

The **Inter** typeface (Copyright 2016 The Inter Project Authors,
<https://github.com/rsms/inter>) is bundled as the font resources
`app/src/main/res/font/inter_regular.ttf` (Regular, weight 400),
`app/src/main/res/font/inter_medium.ttf` (Medium, weight 500),
`app/src/main/res/font/inter_semibold.ttf` (SemiBold, weight 600) and
`app/src/main/res/font/inter_bold.ttf` (Bold, weight 700) — the static
TrueType files of the official Inter release **4.1**
(`https://github.com/rsms/inter/releases/tag/v4.1`, asset
`Inter-4.1.zip`, path `extras/ttf/` inside it), fetched on 2026-12-30.
Inter is distributed under the **SIL Open Font License, Version 1.1**,
whose text — with the family's copyright notice, the release's own
`LICENSE.txt` — ships as
[`licenses/Inter-OFL-1.1.txt`](licenses/Inter-OFL-1.1.txt). Inter carries
every non-headline register of the Compose type scale and, through
`app/src/main/res/font/inter.xml`, the classic view world: it is the text
face of the Verdigrís Acústico language (LENGUAJE.md §2.4), adopted by
the maintainer's wave order of 2026-12-30 to retire the platform family's
per-device drift. No other weights are bundled — no Aura register
consumes them.

## 5. Inherited visual assets

A Git blob comparison against `notune/android_transcribe_app` identifies the
following files as byte-for-byte identical to upstream files, so they carry
upstream authorship and the upstream MIT grant rather than being presented as
newly created Aura assets:

- Screenshots: `.screenshots/screenshot_home.png`, `.screenshots/screenshot_recording.png`, `.screenshots/screenshot_subtitles.png`.
- Drawable icons: `app/src/main/res/drawable/ic_backspace.xml`, `ic_check_circle.xml`, `ic_close.xml`, `ic_delete.xml`, `ic_error.xml`, `ic_mic.xml`, `ic_model.xml`, `ic_palette.xml`, `ic_settings.xml`, `ic_subtitles.xml`.

The same comparison also identifies inherited non-image files, including
`src/models.rs`, `app/src/main/res/layout/item_model_link.xml`, and
`app/src/main/res/xml/recognition_service.xml`. These remain upstream-derived
even where adjacent files were modified by the fork.

## 6. Audio fixtures and benchmark material

No audio fixtures or external benchmark corpora are distributed with the
repository or with the application.

## 7. License texts included with the application

The application assets carry copies of the MIT license, the upstream MIT
license, the `transcribe-cpp`, `ggml` and `miniz` MIT texts, the Apache-2.0
text, the LLVM exception text, the libc++ notice, the OkHttp public-suffix
`NOTICE`, the verbatim OpenMDW-1.1 agreement, the SIL Open Font License 1.1
text, this notice file, and the model's
`MODEL_LICENSE.md` and `MODEL_NOTICE.md`.
Sources live under `licenses/` and the
repository root; `scripts/check_license_docs.py` fails if any asset copy drifts
from its source, `scripts/verify_artifact_notices.py` requires this complete set
inside the built APK/AAB byte-identical to the repository sources, and the
release gates additionally verify the model documents in the artifact.

## 8. Re-audit rule

Whenever a model, crate, Gradle dependency, fixture or bundled resource changes,
update this notice and review the exact license and provenance of the version
actually distributed. A source-level metadata match is not a complete license
clearance. `:app:generateLicenseReport` and
`scripts/report_cargo_licenses.py` produce the inventories retained as the
`aura-transcribe-dependency-license-inventories` CI artifact; review them before
each release and verify any unknown or non-standard license statement manually.
