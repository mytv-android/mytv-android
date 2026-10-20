#!/usr/bin/env bash
# 为 cast-native 补编某个 ABI 的静态 OpenSSL（libcrypto/libssl）到 cache/<abi>/prefix。
# Configure 参数与 php_wrapper/build.sh 的 OpenSSL 步骤逐字一致
# （3.5.5，no-shared no-tests no-ui-console no-async no-engine no-dso，__ANDROID_API__=24，
#   install_sw 到 php_wrapper 同一 prefix 布局），php_wrapper 后续构建可直接复用。
# 用法: bash cast-native/build-openssl.sh --abi armeabi-v7a [--jobs 8]

set -euo pipefail

OPENSSL_VERSION="3.5.5"
ANDROID_API=24

ABI=""
JOBS="$(nproc 2>/dev/null || echo 4)"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --abi) ABI="$2"; shift 2 ;;
        --jobs) JOBS="$2"; shift 2 ;;
        *) echo "unknown arg: $1" >&2; exit 2 ;;
    esac
done
[[ -n "$ABI" ]] || { echo "--abi is required" >&2; exit 2; }

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(dirname "$SCRIPT_DIR")"

case "$ABI" in
    arm64-v8a)   TRIPLE="aarch64-linux-android"; SSL_TARGET="android-arm64" ;;
    armeabi-v7a) TRIPLE="armv7a-linux-androideabi"; SSL_TARGET="android-arm" ;;
    x86)         TRIPLE="i686-linux-android"; SSL_TARGET="android-x86" ;;
    x86_64)      TRIPLE="x86_64-linux-android"; SSL_TARGET="android-x86_64" ;;
    *) echo "unsupported abi: $ABI" >&2; exit 2 ;;
esac

# ---------- NDK 工具链（发现逻辑与 php_wrapper/build.sh 一致） ----------
NDK_ROOT="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}}"
if [[ -z "$NDK_ROOT" || ! -d "$NDK_ROOT" ]]; then
    for base in "$HOME/AppData/Local/Android/Sdk/ndk" "/c/Users/$(id -un)/AppData/Local/Android/Sdk/ndk"; do
        if [[ -d "$base" ]]; then
            NDK_ROOT="$(ls -d "$base"/*/ 2>/dev/null | sort -V | tail -1)"
            NDK_ROOT="${NDK_ROOT%/}"
            [[ -d "$NDK_ROOT" ]] && break
        fi
    done
fi
[[ -n "$NDK_ROOT" && -d "$NDK_ROOT" ]] || { echo "NDK not found (ANDROID_NDK_ROOT/HOME/LATEST_HOME)" >&2; exit 1; }

case "$(uname -s)" in
    Linux*)  HOST_TAG="linux-x86_64" ;;
    Darwin*) HOST_TAG="darwin-x86_64" ;;
    MSYS*|MINGW*|CYGWIN*) HOST_TAG="windows-x86_64" ;;
    *) echo "unsupported host: $(uname -s)" >&2; exit 1 ;;
esac

TOOLCHAIN="$NDK_ROOT/toolchains/llvm/prebuilt/$HOST_TAG"
[[ -d "$TOOLCHAIN" ]] || { echo "toolchain missing: $TOOLCHAIN" >&2; exit 1; }

WORK="$ROOT_DIR/cache/$ABI"
PREFIX="$WORK/prefix"
DL="$ROOT_DIR/cache/downloads"
mkdir -p "$WORK" "$PREFIX" "$DL"

if [[ -f "$PREFIX/lib/libcrypto.a" ]]; then
    echo "cache 已有 libcrypto.a（$ABI），无需补编: $PREFIX/lib/libcrypto.a"
    exit 0
fi

download() { # url dest
    local url="$1" dest="$2"
    if [[ -f "$dest" ]]; then
        echo "  cached: $(basename "$dest")"
        return 0
    fi
    echo "  download: $url"
    if curl -fSL --retry 3 --connect-timeout 20 --max-time 600 -o "$dest.tmp.$$" "$url"; then
        mv "$dest.tmp.$$" "$dest"
    else
        rm -f "$dest.tmp.$$"
        return 1
    fi
}

echo "== cast-native openssl build =="
echo "abi=$ABI triple=$TRIPLE target=$SSL_TARGET version=$OPENSSL_VERSION api=$ANDROID_API"
echo "prefix=$PREFIX"

START_TS=$(date +%s)
download "https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VERSION/openssl-$OPENSSL_VERSION.tar.gz" \
    "$DL/openssl-$OPENSSL_VERSION.tar.gz"
rm -rf "$WORK/openssl-$OPENSSL_VERSION"
tar xzf "$DL/openssl-$OPENSSL_VERSION.tar.gz" -C "$WORK"
( cd "$WORK/openssl-$OPENSSL_VERSION"
  ANDROID_NDK_ROOT="$NDK_ROOT" PATH="$TOOLCHAIN/bin:$PATH" \
      ./Configure "$SSL_TARGET" --prefix="$PREFIX" \
      no-shared no-tests no-ui-console no-async no-engine no-dso \
      -D__ANDROID_API__=$ANDROID_API > "$WORK/openssl.log" 2>&1
  make -j"$JOBS" >> "$WORK/openssl.log" 2>&1
  make install_sw >> "$WORK/openssl.log" 2>&1 )
[[ -f "$PREFIX/lib/libcrypto.a" ]] || { echo "install 后仍缺 libcrypto.a" >&2; exit 1; }
echo "ok: $PREFIX/lib/libcrypto.a（耗时 $(( $(date +%s) - START_TS ))s）"
