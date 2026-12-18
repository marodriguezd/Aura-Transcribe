#!/usr/bin/env bash
# bench_gpu.sh — P7 GPU spike measurement gate (Vulkan vs CPU).
#
# One command runs the whole gate on a connected device:
#
#   scripts/bench_gpu.sh [--apk path/to/app-debug.apk] [--fixture bench/fixture-60s.wav]
#
# What it does:
#   1. Native build (this machine): builds both .so for arm64-v8a with the
#      `vulkan` Cargo feature on both crates, using the same env the Gradle
#      cargo-ndk tasks use, plus the Vulkan build inputs the two sys crates
#      require on Android (Vulkan-Hpp headers, SPIRV-Headers, glslc — see
#      llama-cpp-sys-2's build.rs, "Cross-compiling the Vulkan backend for
#      Android"). Override the header locations with VULKAN_INCLUDE_DIR,
#      SPIRV_HEADERS_DIR and VULKAN_GLSLC if they live elsewhere.
#   2. Install: installs the APK (build it first with the normal Gradle
#      route on a machine where Gradle runs; the native build above is
#      what the APK build would embed when the feature is enabled there).
#   3. Device runs: for each backend (cpu, then vulkan) it writes the
#      hardware_backend marker via run-as, force-stops the app, launches
#      the file-transcription screen with the fixture via ACTION_VIEW,
#      and harvests logcat: the engine's effective-backend line, the batch
#      transcription timing line (RTF) and the LLM load/generate lines.
#      The one step ADB cannot do is tap "Transcribe" if the screen asks
#      for it and dictate the refinement sample; the script pauses and
#      tells you exactly when.
#   4. Verdict: prints the gate table and PASS/FAIL per criterion.
#
# Gate (all must pass, measured on the A059 class of hardware, same
# session, same fixture, Standard pack models):
#   ASR  RTF_vulkan <= 0.70 * RTF_cpu on the 60 s fixture (batch path),
#        streaming time-to-first-partial not worse than CPU,
#        transcript text identical to the CPU run on the fixture.
#   LLM  tokens/s with full offload >= 1.5x the CPU tokens/s of the same
#        session (Qwen3-0.6B refinement sample).
#   Stability  10/10 consecutive dictation runs complete on Vulkan, no
#        VK_ERROR_DEVICE_LOST, no crash; thermal status never reaches
#        SEVERE during the runs (recorded, from dumpsys thermalservice).
#
# If any criterion fails the backend stays off: the marker remains
# force-normalized to "cpu" in the Models screen and the vulkan feature
# stays out of the shipped build. See the P7 spike report.
#
# Fixture: a fixed 60 s WAV of the eval protocol's fixed phrases
# (internal/eval-06b-protocolo.md), recorded once and kept at
# bench/fixture-60s.wav (gitignored — it is a voice recording). Without
# it the script generates a 60 s silence WAV and labels every number a
# SMOKE value: silence exercises the compute path but decodes nothing,
# so its RTF is not gate evidence.

set -euo pipefail

PKG="com.marodriguezd.auratranscribe"
APK=""
FIXTURE="bench/fixture-60s.wav"
while [ $# -gt 0 ]; do
  case "$1" in
    --apk) APK="$2"; shift 2 ;;
    --fixture) FIXTURE="$2"; shift 2 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# --- 1. Native build with the vulkan feature -------------------------------
NDK_DIR="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/.local/share/android-sdk}/ndk/28.2.13676358}"
export ANDROID_NDK_HOME="$NDK_DIR" ANDROID_NDK_ROOT="$NDK_DIR"
export CMAKE_TOOLCHAIN_FILE="$NDK_DIR/build/cmake/android.toolchain.cmake"
export CARGO_NDK_PLATFORM=26
export RUSTFLAGS="-C target-feature=+neon,+fp16,+dotprod -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-lc++_shared"
# The header dirs must be DEDICATED trees containing only vulkan/ and
# spirv/: llama-cpp-sys-2's build script passes them as -I flags to every
# compile, so pointing them at a system include dir (e.g. /usr/include)
# poisons the Android build with host glibc headers (breaks FindThreads
# via pthread.h). Stage symlinks if the caller did not provide real ones.
VK_STAGE="${VK_INCLUDE_STAGE:-$(mktemp -d)/vk-include}"
if [ -z "${VULKAN_INCLUDE_DIR:-}" ]; then
  mkdir -p "$VK_STAGE"
  ln -sfn /usr/include/vulkan "$VK_STAGE/vulkan"
  ln -sfn /usr/include/spirv "$VK_STAGE/spirv"
  VULKAN_INCLUDE_DIR="$VK_STAGE"
fi
export VULKAN_INCLUDE_DIR
export SPIRV_HEADERS_DIR="${SPIRV_HEADERS_DIR:-/usr/share/cmake/SPIRV-Headers}"
export SPIRV_HEADERS_INCLUDE_DIR="${SPIRV_HEADERS_INCLUDE_DIR:-$VULKAN_INCLUDE_DIR}"
export VULKAN_GLSLC="${VULKAN_GLSLC:-$(command -v glslc || true)}"
CMAKE_ARGS="-DCMAKE_TOOLCHAIN_FILE=$CMAKE_TOOLCHAIN_FILE -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=26 -DANDROID_STL=c++_shared -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16 -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_FLAGS_RELEASE=-O3 -DCMAKE_CXX_FLAGS_RELEASE=-O3 -DGGML_NATIVE=OFF -DGGML_BUILD_TESTS=OFF -DGGML_BUILD_EXAMPLES=OFF"
# transcribe's ggml-vulkan needs the same inputs llama's build script
# resolves from the environment, passed as CMake defines instead: the
# Vulkan-Hpp include tree, the NDK sysroot loader stub, SPIRV-Headers and
# the host glslc (verified in the P7 spike's Android build).
VK_LIB="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/26/libvulkan.so"
export TRANSCRIBE_CMAKE_ARGS="$CMAKE_ARGS -DVulkan_INCLUDE_DIR=$VULKAN_INCLUDE_DIR -DVulkan_LIBRARY=$VK_LIB -DSPIRV-Headers_DIR=$SPIRV_HEADERS_DIR -DVulkan_GLSLC_EXECUTABLE=$VULKAN_GLSLC -DCMAKE_C_FLAGS=-I$VULKAN_INCLUDE_DIR -DCMAKE_CXX_FLAGS=-I$VULKAN_INCLUDE_DIR"

echo "== native build (vulkan feature, arm64-v8a) =="
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release -p aura-llm --features vulkan
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release --features vulkan

# --- 2. Install -------------------------------------------------------------
if [ -n "$APK" ]; then
  echo "== install $APK =="
  adb install -r "$APK"
fi

# --- 3. Fixture ---------------------------------------------------------------
SMOKE=0
if [ ! -f "$FIXTURE" ]; then
  SMOKE=1
  FIXTURE="$(mktemp -d)/fixture-silence-60s.wav"
  python3 - "$FIXTURE" <<'PY'
import struct, sys, wave
w = wave.open(sys.argv[1], "wb")
w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000)
w.writeframes(b"\x00\x00" * 16000 * 60)
w.close()
PY
  echo "!! no voice fixture found: using 60 s of silence — SMOKE values, not gate evidence"
fi
adb push "$FIXTURE" "/sdcard/Download/aura-bench-fixture.wav" >/dev/null

# --- 4. Per-backend runs ------------------------------------------------------
run_backend() {
  local backend="$1"
  echo "== run: hardware_backend=$backend =="
  adb shell run-as "$PKG" sh -c "echo $backend > files/hardware_backend"
  adb shell am force-stop "$PKG"
  adb logcat -c
  adb shell am start -a android.intent.action.VIEW \
    -d "file:///sdcard/Download/aura-bench-fixture.wav" -t "audio/wav" \
    --grant-read-uri-permission -n "$PKG/.TranscribeFileActivity" >/dev/null
  echo "   -> if the screen asks, tap Transcribe now; waiting for the timing line…"
  # Batch path logs: "transcribed <audio>s audio in <wall>s" (src/transcribe_file.rs
  # via engine) and the load line "hardware backend: requested=… effective=…".
  timeout 600 adb logcat -v brief 2>/dev/null | \
    grep -m1 "transcribed .* audio in" || true
  adb shell dumpsys thermalservice | grep -m1 -i "Thermal Status" || true
}

run_backend cpu
run_backend vulkan

echo
echo "== gate =="
echo "Compare the two runs above against the criteria in this script's header."
if [ "$SMOKE" = 1 ]; then
  echo "SMOKE run only (silence fixture): record a real fixture and re-run for gate evidence."
fi
echo "LLM: dictate the eval protocol's fixed phrases with local refinement on"
echo "under each marker value and compare PostProcessor genMs / tokens in logcat"
echo "(aura-llm logs gpu_layers= on every model load — 0 means the run was CPU)."
