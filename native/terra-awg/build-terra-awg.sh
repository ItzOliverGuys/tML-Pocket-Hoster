#!/usr/bin/env bash
# Cross-compiles alpha0010/terra-awg (v1.6.1 for Terraria 1.4.4.9/tModLoader and v2.2.0 for 1.4.5)
# with the Android NDK into PIE executables named libterra_awg_161.so and libterra_awg_220.so so
# Android extracts them into applicationInfo.nativeLibraryDir (executable on Android 10+ W^X).
#
# Usage:
#   ANDROID_NDK_HOME=/path/to/ndk native/terra-awg/build-terra-awg.sh <output-abi-dir> <arm64-v8a|armeabi-v7a>
set -euo pipefail

OUT_DIR="${1:?Usage: build-terra-awg.sh <output-abi-dir> <arm64-v8a|armeabi-v7a>}"
TARGET_ABI="${2:-arm64-v8a}"
ANDROID_API=26

case "$TARGET_ABI" in
    arm64-v8a)
        NDK_TARGET="aarch64-linux-android"
        PAGE_FLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
        ;;
    armeabi-v7a)
        NDK_TARGET="armv7a-linux-androideabi"
        PAGE_FLAGS="-Wl,-z,max-page-size=4096 -Wl,-z,common-page-size=4096"
        ;;
    *)
        echo "Unsupported ABI '$TARGET_ABI' (expected arm64-v8a or armeabi-v7a)" >&2
        exit 1
        ;;
esac

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "Set ANDROID_NDK_HOME to an Android NDK (r28+)" >&2; exit 1; }

HOST_TAG="$(uname -s | tr '[:upper:]' '[:lower:]')-$(uname -m)"
TC="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
[ -d "$TC" ] || TC="$(find "$NDK/toolchains/llvm/prebuilt" -maxdepth 1 -mindepth 1 -type d | head -n 1)/bin"
[ -d "$TC" ] || { echo "NDK LLVM toolchain not found under $NDK" >&2; exit 1; }

CC="$TC/${NDK_TARGET}${ANDROID_API}-clang"
CXX="$TC/${NDK_TARGET}${ANDROID_API}-clang++"
STRIP="$TC/llvm-strip"
JOBS="$(nproc 2>/dev/null || echo 4)"

mkdir -p "$OUT_DIR"
WORK_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/terra-awg-ndk-${TARGET_ABI}-XXXXXX")"
trap 'rm -rf "$WORK_ROOT"' EXIT

build_release() {
    local tag="$1"
    local so_name="$2"
    local src_tar="$WORK_ROOT/terra-awg-${tag}.tar.gz"
    local src_dir="$WORK_ROOT/src-${tag}"
    local build_dir="$WORK_ROOT/build-${tag}"

    echo "=== Building terra-awg ${tag} -> ${so_name} (${TARGET_ABI}) ==="
    curl -fsSL -L "https://github.com/alpha0010/terra-awg/archive/refs/tags/${tag}.tar.gz" -o "$src_tar"
    mkdir -p "$src_dir" "$build_dir"
    tar -xzf "$src_tar" -C "$src_dir" --strip-components=1

    (
        cd "$src_dir"
        make -j"$JOBS" \
            CC="$CC" \
            CXX="$CXX" \
            BUILD_DIR="$build_dir" \
            CFLAGS="-O2 -fPIE -DFPNG_NO_SSE=1 -Wall -Wextra" \
            CXXFLAGS="-std=c++20 -O2 -fPIE -DFPNG_NO_SSE=1 -Wall -Wextra" \
            LDFLAGS="-pie -static-libstdc++ ${PAGE_FLAGS}"
    )

    cp "$build_dir/terra-awg" "$OUT_DIR/$so_name"
    "$STRIP" --strip-unneeded "$OUT_DIR/$so_name"
    chmod 0755 "$OUT_DIR/$so_name"
    ls -lh "$OUT_DIR/$so_name"
}

build_release "v1.6.1" "libterra_awg_161.so"
build_release "v2.2.0" "libterra_awg_220.so"
