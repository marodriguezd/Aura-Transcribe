# Aura Transcribe

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-blue.svg)](https://developer.android.com)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-orange.svg)](#系统要求与兼容性)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

本应用的源代码仅以 GNU 通用公共许可证 v3.0（GPL-3.0-only）发布。Aura 是一个 MIT 许可证上游项目的分支：源自上游的部分仍适用 MIT 许可证，其文本与版权声明保存在 [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt) 中。第三方组件保留各自的条款，本应用下载的语音模型**并非** GPL：Nemotron 依据 OpenMDW 许可证协议 1.1（OpenMDW-1.1）分发，Parakeet 依据其自身的 Creative Commons 条款分发。详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与 [MODEL_LICENSE.md](MODEL_LICENSE.md)。

Aura Transcribe 是一款在设备本地运行的 Android 语音转文字应用与语音输入服务。借助 Rust、ARM NEON SIMD 优化与 GGML 推理内核，它在设备 CPU 上本地完成语音识别，无需活动的网络连接。

本应用覆盖 Android 的多个集成点：标准键盘的语音输入、独立的输入法编辑器（IME）、悬浮听写气泡、系统音频的实时字幕，以及离线音频文件转录。

[English](README.md) · [Español](README_ES.md) · [Deutsch](README_DE.md) · [Français](README_FR.md) · [Italiano](README_IT.md) · **中文**

## 下载

从[发布页面](https://github.com/marodriguezd/Aura-Transcribe/releases)获取 APK，并安装到 arm64 Android 设备上（Android 8.0 或更高；见[系统要求与兼容性](#系统要求与兼容性)）。应用不捆绑任何语音模型：首次运行时，应用会提供适合你手机的推荐模型包，从其固定目录下载，并在安装前校验其 SHA-256。之后即可通过语音键盘、悬浮气泡或弹出面板进行听写，一切都在设备上运行。每个版本的变更记录见 [CHANGELOG.md](CHANGELOG.md)。

## 截图

| 主页 | 录音 | 实时字幕 |
| --- | --- | --- |
| ![主页界面](.screenshots/screenshot_home.png) | ![录音界面](.screenshots/screenshot_recording.png) | ![实时字幕](.screenshots/screenshot_subtitles.png) |
| 语音模型 | | |
| ![语音模型界面](.screenshots/screenshot_models.png) | | |

**目录**

- [主要功能](#主要功能)
- [隐私与处理行为](#隐私与处理行为)
- [系统要求与兼容性](#系统要求与兼容性)
- [基本用法](#基本用法)
- [键盘互操作性](#键盘互操作性)
- [从源码构建](#从源码构建)
- [持续集成与版本发布](#持续集成与版本发布)
- [模型交付说明](#模型交付说明)
- [已知限制](#已知限制)
- [来源说明](#来源说明)

---

## 主要功能

- **设备端语音识别：**转录完全在本地使用量化的 GGUF 模型运行，100% 本地。应用不捆绑任何模型：它会从一个固定的九款模型目录中下载你选择的那一款——用于实时流式听写的 [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b)、Parakeet V3、Whisper、Qwen3-ASR、Cohere 等——并在安装前校验每个文件的 SHA-256。录音永远不会离开你的设备；唯一需要你主动开启的例外是音频文件的云端转录（见*隐私与处理行为*）。
- **系统级语音输入：**响应 Android 的 `RecognizerIntent.ACTION_RECOGNIZE_SPEECH`，在兼容键盘（如 Microsoft SwiftKey）和浏览器语音字段中提供底部弹出式听写面板。
- **专用输入法编辑器（IME）：**内置独立的语音键盘，可通过标准的输入法切换在任何应用中一键听写。
- **语音识别服务：**实现系统 `SpeechRecognizer` 服务 API，供第三方键盘与应用集成。
- **悬浮听写气泡：**提供可拖动的麦克风悬浮窗（`SYSTEM_ALERT_WINDOW`），可在任何界面听写。启用后，可选的无障碍服务（`FloatingDictationAccessibilityService`）会将转录文本直接插入当前应用的聚焦字段。若未授予无障碍权限，文本将复制到剪贴板。
- **实时字幕：**通过系统 MediaProjection API 在本地为设备内部音频流（播客、媒体播放、视频通话）生成字幕，并可选择翻译已定稿的字幕。翻译在设备上通过 Google ML Kit 完成（Google 的专有 SDK；见 THIRD_PARTY_NOTICES.md）：所选语言对的语言包在首次需要时经 Google Play 服务下载，之后可离线使用；没有它时，字幕保持原文语言。
- **音频文件转录：**直接在设备上转录预先录制的音频文件，并可选配自带密钥的云端引擎（OpenAI、Groq、Gemini 或自定义的 OpenAI 兼容端点），任何失败都会回退到设备端转录。
- **多设备音频路由：**动态检测并路由来自内置麦克风、USB 音频接口和蓝牙耳机（SCO 与 BLE Audio）的音频，支持自动切换与手动覆盖。
- **语言覆盖：**
  - **用户界面：**提供 6 种语言（以英语为基础，另有西班牙语、德语、法语、意大利语和简体中文）。
  - **语音识别：**Nemotron 流式模型原生支持 40 个语言区域设置并具备流式自动检测；33 个区域变体可在语言选择器中直接选择。用户另行导入的 GGUF 模型（如 Whisper）最多可支持 99 种语言。
- **可选的文本后处理：**可配置的格式整理与清理，使用下载到设备本地运行的语言模型，或外部 OpenAI 兼容 API 提供商（OpenAI、Groq、Gemini、Anthropic、DeepSeek、Cerebras、OpenRouter、Mistral、Together、Ollama 或自定义端点），由内置提示词和你自己命名的提示词驱动，提示词可创建和删除。

---

## 隐私与处理行为

- **语音识别 100% 本地：**所有声学模型推理、音频处理与转录默认完全在你的设备上执行。麦克风输入永远不会上传到远程服务器；音频文件仅在你明确启用下述可选云端转录引擎时才会上传。
- **可选的远程文本后处理：**AI 后处理**默认关闭**。若你选择启用外部 API 提供商（如 Groq 或 OpenAI），只有识别出的**文本**（绝不包含音频）会传输到你配置的端点（远程提供商使用 HTTPS；明文 HTTP 仅允许指向本地回环 localhost/127.0.0.1 的 Ollama 服务器）。API 密钥保存在应用的私有存储中。
- **可选的音频文件云端转录：**文件转录界面可选择使用你自己的 API 密钥连接云端语音提供商（OpenAI、Groq、Gemini 或自定义的 OpenAI 兼容端点）。该功能**默认关闭**——设备端模型是默认引擎——启用后，你转录文件的音频会发送给你配置的提供商。任何失败都会回退到设备端转录，结果界面会明确说明。实时听写界面从不使用云端引擎。
- **离线模式：**关闭后处理后，不会有任何文本通过网络发送。
- **发布版遥测与日志：**在发布版构建中，原始转录文本和敏感错误细节的日志记录会被剥离。

---

## 系统要求与兼容性

### 支持的 Android 设备
- **操作系统：**Android 8.0（API 26）至 Android 17（API 37）。
- **目标 ABI：**仅 `arm64-v8a`，按 16 KB 内存页对齐。
- **处理器要求：**带 `dotprod` 与 `fp16` 向量扩展的 ARMv8.2-A CPU。不支持 32 位 ARM 处理器或 x86/x86_64 架构的设备。

### 构建工具链
- **JDK：**17（LTS）
- **Android SDK：**平台 `android-37`（Android 17）
- **Android NDK：**`28.2.13676358`
- **Rust 工具链：**Rust stable（2021 版）及目标 `aarch64-linux-android`
- **cargo-ndk：**`4.1.2`（CI 固定的版本；`cargo install cargo-ndk --version 4.1.2`）
- **CMake 与 Ninja：**原生构建依赖所需

支持在 `linux-x86_64`、`linux-aarch64`、`darwin-x86_64`、`darwin-arm64`（Apple Silicon）和 Windows 主机上交叉编译。

---

## 基本用法

### 1. 语音输入弹出面板
1. 打开 Aura Transcribe 并授予麦克风权限。
2. 在任何应用中，点按兼容键盘上的麦克风键或语音搜索输入框。
3. 底部弹出对话框会实时转录语音，并在结束时插入最终文本。

### 2. 专用语音键盘（IME）
1. 在 **Android 设置 → 系统 → 语言和输入法 → 屏幕键盘** 中启用 Aura Transcribe。
2. 用当前键盘的地球键/切换键切换到 Aura Transcribe。
3. 点按录音区域开始说话；转录文本会直接提交到当前文本字段。

### 3. 悬浮听写气泡
1. 从主页启动悬浮窗，并授予系统悬浮窗权限（`SYSTEM_ALERT_WINDOW`）。
2. 点按悬浮的麦克风气泡开始和停止听写。
3. 要在其他应用的活动输入框中直接插入文本，请在 **Android 设置 → 无障碍** 中开启可选的无障碍服务。应用会在跳转到系统设置前显示一份说明。若未启用，转录文本将改为复制到剪贴板。

### 4. 实时字幕
1. 在主页点按**开始实时字幕**。
2. 批准 Android 标准的 MediaProjection 提示（*“开始录制或投放？”*），即可开始为设备内部音频生成字幕。

---

## 键盘互操作性

| 键盘应用 | 兼容模式 | 说明 |
| :--- | :--- | :--- |
| **Microsoft SwiftKey** | 语音 Intent 弹出面板 | 直接打开底部面板。*（在 SwiftKey 的高级输入设置中关闭“多模态语音输入”）* |
| **AnySoftKeyboard** | 语音 Intent 弹出面板 | 麦克风键打开底部面板。 |
| **HeliBoard / FlorisBoard** | IME 切换 | 麦克风键直接切换到 Aura Transcribe 语音键盘。 |
| **FUTO Keyboard** | IME 切换 | 通过地球键/输入切换键切换到 Aura Transcribe。 |
| **Fossify / OpenBoard** | IME 切换 | 切换到 Aura Transcribe 语音键盘。 |
| **Gboard** | 系统 IME 切换 | Gboard 的麦克风按钮被锁定到 Google 语音服务；请用系统键盘切换器切换到 Aura Transcribe。 |

---

## 从源码构建

### 1. 克隆仓库
```bash
git clone https://github.com/marodriguezd/Aura-Transcribe.git
cd Aura-Transcribe
```

### 2. 无需下载模型
APK 和 AAB 都不包含语音模型，因此构建无需下载模型，两个产物都保持小巧。应用会在首次运行时从其模型列表导入一个 `.gguf`（或下载一个）；见[模型交付说明](#模型交付说明)。

### 3. 构建原生 Rust 库
为 `arm64-v8a` 编译原生 `cdylib` 与 JNI 绑定：
```bash
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release
```
*（注：如果 `.so` 库缺失，`./gradlew assembleDebug` 会自动调用此步骤。）*

### 4. 组装 Debug APK
```bash
./gradlew assembleDebug
```
生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

### 5. 运行验证门禁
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

`verifyNativeBuildDecision` 与 `verifyNativeAlignmentGate` 使用合成输入演练原生任务选择与对齐规则，因此不需要原生构建，也不需要 Android SDK。

### 6. 构建发布产物
```bash
# Signed release APK
./gradlew assembleRelease

# Signed release App Bundle
./gradlew bundleRelease
```

> [!WARNING]
> 没有授权的 `release.keystore`（以及 `STORE_PASS`、`KEY_ALIAS`、`KEY_PASS`）时，`assembleRelease` 会成功但产出一个**未签名**的 `app-release-unsigned.apk`，这不是可分发的发布版。若 keystore 存在但三项凭据中缺少任何一项，构建会立即失败，而不是回退到调试密钥或默认密钥。

---

## 持续集成与版本发布

| 工作流 | 触发方式 | 产物 | 发布内容 |
|---|---|---|---|
| [`debug_telegram.yml`](.github/workflows/debug_telegram.yml) | 推送到 `main`/`feat/**`、任何拉取请求、手动 | 用仓库调试密钥签名的 Debug APK | 每次运行都产生一个工作流产物；APK 仅在推送和手动运行时发送到 Telegram 机器人——拉取请求只得到门禁与产物，从不发送通知 |
| [`android_release.yml`](.github/workflows/android_release.yml) | `v*` 标签、手动派发（默认 `validation_only: true`） | 签名的发布版 **APK 与 AAB** | 在 `v*` 标签上生成包含两个文件的 GitHub Release（除非 `validation_only` 为 true），且仅在所有门禁通过之后 |

### 模型交付

两个产物都不包含语音模型：应用从其固定的九款模型目录在应用内下载模型，模型列表也支持导入用户带来的任何其他 `.gguf`。完整的理由以及随两个产物一同提供的条款见[模型交付说明](#模型交付说明)。

### CI 自动强制的检查

每次推送到 `main`/`feat/**` 以及每个拉取请求，调试工作流都会运行 `cargo fmt --all -- --check`、`cargo test --workspace`、纯 Python 门禁与自检（`check_license_docs.py`、`check_release_workflow.py`、`report_cargo_licenses.py`、`check_translations.py`、`send_telegram.py`、`verify_artifact_notices.py`、`check_jni_parity.py`、`check_release_notes.py`、`verify_signing_identity.py`、`check_repo_hygiene.py`）、`:app:testDebugUnitTest`、`:app:verifyNativeAlignmentGate`、`:app:verifyNativeBuildDecision`、`:app:assembleDebug`、`:app:assembleDebugAndroidTest`、`:app:lintDebug` 与 `:app:checkNativeAlignment`。每个经过 `tee` 的步骤都设置了 `set -e -o pipefail`，因此过滤器无法把红色门禁变成绿色。

发布工作流先运行相同的验证门禁，然后在 `build-release` 中：

- 从 `app/build.gradle.kts` 提取 `versionName`，并在安装重型工具链之前，将任何 `v*` 标签引用与 `v${VERSION_NAME}` 核对；
- 若四个签名机密（`KEYSTORE_BASE64`、`STORE_PASS`、`KEY_ALIAS`、`KEY_PASS`）中任何一个缺失则拒绝运行，并在构建前用固定的证书指纹（`keystore/release-cert.sha256`）校验解码后的 keystore；
- 运行 `:app:lintDebug`，在独立的调用中构建 `assembleRelease` 与 `bundleRelease`，并运行 `:app:checkNativeAlignment`；
- 用 `zipalign -c -P 16 -v 4`（Android 17 的 16 KB 要求）、`apksigner verify --print-certs`、调试密钥拒绝、`verify_signing_identity.py` 与 `verify_artifact_notices.py --kind apk` 校验打包后的 APK；
- 用 `jarsigner -verify -certs`（通过检查标准输出，因为 `jarsigner -verify` 对未签名包也返回 `0`）、`keytool -printcert -jarfile`、调试密钥拒绝、`verify_signing_identity.py` 与 `verify_artifact_notices.py --kind aab` 校验打包后的 AAB。

只有当 `startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)` 成立且上述所有门禁都通过时，才会上传产物并执行 `Create Release`。

### 在设备上运行（而非 CI 中）的检查

插桩测试（`:app:assembleDebugAndroidTest`）以及在真实手机、平板、折叠屏或蓝牙耳机上的运行时验证都需要真实的 arm64 设备。GitHub Actions 运行器上没有 arm64 设备或模拟器，因此插桩测试在 CI 中只编译而不执行，并且每个版本在脱离预发布状态前都会先在一部实体手机上实测。

发布工作流的签名路径在每个 `v*` 标签上都会被实际走通：已发布的产物在 CI 中用项目持久化的 keystore 构建并签名，并按固定证书指纹校验。本地构建无法访问这些凭据，因此本地验证的是失败行为：没有凭据时产物未签名且不可发布，用仓库调试密钥签名的产物会被拒绝。

---

## 模型交付说明

语音模型是单独许可的数据资产，因此从不打包：

- **发布版 APK** 和 **发布版 AAB** 都不包含 GGUF，也没有 Play Asset Delivery 资源包；
- 首次运行时，应用会提供为该设备推荐的已校验下载（Nemotron 3.5 或 Parakeet V3），模型界面可在应用内下载目录中的九款模型中的任何一款——每款都按修订版本固定并通过 SHA-256 校验——因此更换精度/体积的取舍无需重新构建应用；
- 模型列表也支持导入用户带来的任何其他 `.gguf`。

`MODEL_LICENSE.md`、`MODEL_NOTICE.md` 与 `licenses/OpenMDW-1.1.txt` 仍随两个产物一同提供（在 APK 中位于 `assets/…`，在 AAB 中位于 `base/assets/…`），并且如果重新引入捆绑模型，`scripts/check_license_docs.py` 会失败。

---

## 已知限制

- **硬件架构限制：**本应用仅在带 ARMv8.2 dotprod/fp16 支持的 64 位 ARM 硬件（`arm64-v8a`）上运行。它无法在 x86 或 x86_64 模拟器或设备上运行。
- **无障碍插入支持：**通过悬浮气泡直接插入文本依赖 Android 的无障碍框架。不暴露可编辑无障碍节点的非标准或基于 Web 的文本字段可能需要从剪贴板手动粘贴。

---

## 来源说明

### 上游项目

本仓库是 [Offline Voice Input](https://github.com/notune/android_transcribe_app)（`notune/android_transcribe_app`）的一个独立分支，最初由 Noah Mühl 创建，基于上游发布版 [v0.1.18](https://github.com/notune/android_transcribe_app/commit/d95e3a7e5555fa7309975751dc790e2c96387a28)。

本分支后续的增补与架构变更——包括多设备音频路由、悬浮听写气泡、可选的远程文本后处理以及多界面集成——均为独立开发，与原上游作者无关。

本分支自身的代码——以及组合后的整体作品——仅以 GNU 通用公共许可证 v3.0（GPL-3.0-only）分发。源自上游的部分仍适用 MIT 许可证，原文保存在 [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt) 中。

### 源自 Handy 的移植

听写流程中有两个阶段移植自 [Handy](https://github.com/cjpais/Handy)（Handy Computer，MIT 许可证）：确定性的自定义词近似校正（`crates/aura-core/src/proximity.rs`，移植自 Handy 的 `apply_custom_words`，包括其 Soundex 权重），以及确定性的填充词/口吃清理（`crates/aura-core/src/cleanup.rs`，移植自 Handy 的 `audio_toolkit/text.rs`）。Handy 的 MIT 许可证文本随附于 [licenses/handy-MIT.txt](licenses/handy-MIT.txt)，并包含在每个 APK/AAB 的 `assets/licenses/handy-MIT.txt` 中。详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 第 1 节。

### 第三方鸣谢

- **语音模型架构：**NVIDIA 的 [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b)，由 [handy-computer](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf) 量化为 GGUF（Q4_K_M）（模型条款：OpenMDW-1.1；见 [MODEL_LICENSE.md](MODEL_LICENSE.md)）。目录还提供 [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) 及另外七款可下载模型，每款都有各自的条款（见 [MODEL_LICENSE.md](MODEL_LICENSE.md)）。
- **推理内核：**CJ Pais 与 Georgi Gerganov 的 [transcribe.cpp](https://github.com/handy-computer/transcribe.cpp) 与 [ggml](https://github.com/ggerganov/ggml)。
- **音频采集：**[cpal](https://github.com/RustAudio/cpal)（Cross-Platform Audio Library）。
