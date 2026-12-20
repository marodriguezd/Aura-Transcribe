#!/usr/bin/env bash
# Build the CrispASR runtime libraries for Android (migration piece M1).
#
# CrispASR (CrispStrobe/CrispASR, MIT) is the second ASR runtime: it
# serves the Cohere Transcribe v2 models behind the engine's dispatch.
# The official prebuilt Android libraries cannot be used — every LOAD
# segment in them is 4 KB-aligned, and this project gates on 16 KB
# alignment (AGENTS.md §4) for targetSdk 37 / Android 17 — so the
# libraries are compiled here from the pinned source, with the same
# link flags and CPU floor as the project's own native code.
#
# Usage: build_crispasr.sh <ndk-dir> <work-dir> <out-dir> <ndk-prebuilt>
#   <ndk-dir>      the pinned NDK (28.2.13676358)
#   <work-dir>     scratch dir for the clone + CMake build (build/)
#   <out-dir>      app/src/main/jniLibs/arm64-v8a
#   <ndk-prebuilt> host toolchain dir name (linux-x86_64, darwin-arm64…)
#
# Invoked by the Gradle `buildCrispASR` task, which `cargoNdkBuild`
# depends on: the Rust crate links -lcrispasr from <out-dir>.
set -euo pipefail

CRISPASR_VERSION="0.8.61"
CRISPASR_TAG="v0.8.61"
CRISPASR_COMMIT="1c8cfaab997d4bec962faa0079798219f3af62b8"
CRISPASR_REPO="https://github.com/CrispStrobe/CrispASR.git"

NDK_DIR="$1"
WORK_DIR="$2"
OUT_DIR="$3"
PREBUILT="$4"

SRC_DIR="$WORK_DIR/src"
BUILD_DIR="$WORK_DIR/build"
LLVM="$NDK_DIR/toolchains/llvm/prebuilt/$PREBUILT/bin"

mkdir -p "$WORK_DIR" "$OUT_DIR"

# --- Source: pinned tag + commit, submodules included (ggml is a fork
# submodule; c2pa-audio is the second one). A pre-existing clone is
# reused only if it sits at the pinned commit.
if [ ! -d "$SRC_DIR/.git" ]; then
    rm -rf "$SRC_DIR"
    git clone --depth 1 --branch "$CRISPASR_TAG" --recurse-submodules \
        --shallow-submodules "$CRISPASR_REPO" "$SRC_DIR"
fi
HEAD_NOW="$(git -C "$SRC_DIR" rev-parse HEAD)"
if [ "$HEAD_NOW" != "$CRISPASR_COMMIT" ]; then
    echo "build_crispasr: source is at $HEAD_NOW, expected $CRISPASR_COMMIT (tag $CRISPASR_TAG)" >&2
    exit 1
fi

# --- Build: shared libraries only, no CLI/tests/examples/server, CPU
# backend only (the build's default set), the project's CPU floor and
# 16 KB page alignment, static libc++ (the official package links no
# libc++_shared either — readelf-verified in the M1 investigation).
cmake -S "$SRC_DIR" -B "$BUILD_DIR" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK_DIR/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-26 \
    -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release \
    -DBUILD_SHARED_LIBS=ON \
    -DCRISPASR_BUILD_TESTS=OFF \
    -DCRISPASR_BUILD_EXAMPLES=OFF \
    -DCRISPASR_BUILD_SERVER=OFF \
    -DCRISPASR_CURL=OFF \
    -DCRISPASR_SDL2=OFF \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
    -DCMAKE_C_FLAGS="-march=armv8.2-a+dotprod+fp16" \
    -DCMAKE_CXX_FLAGS="-march=armv8.2-a+dotprod+fp16"
cmake --build "$BUILD_DIR" --target crispasr-lib -j"$(nproc)"

# --- Collect + strip + verify. The packaged set is exactly the four
# libraries the session ABI needs plus libomp (the LLVM OpenMP runtime
# libcrispasr and the ggml libraries depend on; it ships with the NDK's
# clang, not with Android).
collect() {
    local name="$1" found
    found="$(find "$BUILD_DIR" -name "$name" -type f | head -n 1)"
    if [ -z "$found" ]; then
        echo "build_crispasr: $name not produced by the build" >&2
        exit 1
    fi
    "$LLVM/llvm-strip" --strip-unneeded -o "$OUT_DIR/$name" "$found"
}
collect libcrispasr.so
collect libggml.so
collect libggml-base.so
collect libggml-cpu.so

LIBOMP="$(find "$NDK_DIR/toolchains/llvm/prebuilt/$PREBUILT/lib/clang" \
    -path "*lib/linux/aarch64/libomp.so" | head -n 1)"
if [ -z "$LIBOMP" ]; then
    echo "build_crispasr: libomp.so not found in the NDK clang runtime" >&2
    exit 1
fi
"$LLVM/llvm-strip" --strip-unneeded -o "$OUT_DIR/libomp.so" "$LIBOMP"

# The gate this build exists to satisfy, checked at the source: every
# LOAD segment of every shipped library must be 16 KB-aligned.
for so in libcrispasr.so libggml.so libggml-base.so libggml-cpu.so libomp.so; do
    MIN_ALIGN=""
    while read -r align_hex; do
        align_dec="$(printf '%d' "$align_hex")"
        if [ -z "$MIN_ALIGN" ] || [ "$align_dec" -lt "$MIN_ALIGN" ]; then
            MIN_ALIGN="$align_dec"
        fi
    done < <("$LLVM/llvm-readelf" -lW "$OUT_DIR/$so" | awk '$1 == "LOAD" { print $NF }')
    if [ -z "$MIN_ALIGN" ] || [ "$MIN_ALIGN" -lt 16384 ]; then
        echo "build_crispasr: $so has a LOAD alignment of ${MIN_ALIGN:-none} bytes (< 16384)" >&2
        exit 1
    fi
    echo "build_crispasr: $so OK (LOAD alignment ${MIN_ALIGN}B)"
done

echo "build_crispasr: CrispASR $CRISPASR_VERSION ($CRISPASR_COMMIT) libraries in $OUT_DIR"
