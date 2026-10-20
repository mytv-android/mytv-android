#!/usr/bin/env bash
# 构建 AirPlay 原生接收核心 libcastairplay.so（UxPlay libplay 移植，阶段 A：vendor + arm64 打通）。
#
# 在本机 MSYS2（C:\msys64）或 Linux 下运行；MSYS2 用法示例：
#   MSYSTEM=MSYS /c/msys64/usr/bin/bash -lc \
#     'cd /c/PythonProject/mytv-android && bash cast-native/build.sh --abi arm64-v8a'
# 产物: cast-native/dist/<abi>/libcastairplay.so
#
# 依赖：
#   - libcrypto: 复用 php_wrapper 构建缓存的静态 OpenSSL（cache/<abi>/prefix/lib/libcrypto.a，
#     android-arm64 no-shared，__ANDROID_API__=24）。若缺失，先跑
#     `bash php_wrapper/build.sh --abi arm64-v8a`（会完整构建 php，较久）或手工单步构建 openssl。
#   - libplist: 已 vendor 在 cast-native/third_party/libplist（master 快照，自带 libcnary）。
#   - cmake/ninja: Android SDK cmake（本机 3.22.1，自带 ninja）。

set -euo pipefail

# ---------- 参数 ----------
ABI="arm64-v8a"
JOBS="$(nproc 2>/dev/null || echo 4)"
OUT_DIR="dist"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --abi) ABI="$2"; shift 2 ;;
        --jobs) JOBS="$2"; shift 2 ;;
        --out) OUT_DIR="$2"; shift 2 ;;
        *) echo "unknown arg: $1" >&2; exit 2 ;;
    esac
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(dirname "$SCRIPT_DIR")"

case "$ABI" in
    arm64-v8a)   TRIPLE="aarch64-linux-android" ;;
    *) echo "阶段 A 只支持 arm64-v8a，当前: $ABI" >&2; exit 2 ;;
esac

# 与 php_wrapper 相同的 API 档位（其 libcrypto 即按 24 构建；原生运行时组件同样按 24 下发）
ANDROID_API=24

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
NM="$TOOLCHAIN/bin/llvm-nm"

# ---------- cmake（优先 Android SDK 自带，MSYS2 未装 cmake） ----------
CMAKE_BIN=""
for base in "$HOME/AppData/Local/Android/Sdk/cmake" "/c/Users/$(id -un)/AppData/Local/Android/Sdk/cmake"; do
    if [[ -d "$base" ]]; then
        CMAKE_BIN="$(ls -d "$base"/*/bin/cmake* 2>/dev/null | sort -V | tail -1)"
        [[ -f "$CMAKE_BIN" ]] && break
        CMAKE_BIN=""
    fi
done
if [[ -z "$CMAKE_BIN" ]]; then
    CMAKE_BIN="$(command -v cmake || true)"
fi
[[ -n "$CMAKE_BIN" && -x "$CMAKE_BIN" ]] || { echo "cmake not found (SDK cmake 或 MSYS2 cmake)" >&2; exit 1; }
# SDK cmake 同目录自带 ninja
CMAKE_BIN_DIR="$(dirname "$CMAKE_BIN")"
export PATH="$CMAKE_BIN_DIR:$PATH"

# Windows 原生 cmake.exe 需要 Windows 形式路径
if [[ "$(uname -s)" == MSYS* || "$(uname -s)" == MINGW* ]]; then
    winpath() { cygpath -m "$1"; }
else
    winpath() { echo "$1"; }
fi

# ---------- libcrypto（php_wrapper 缓存） ----------
LIBCRYPTO_PREFIX="$ROOT_DIR/cache/$ABI/prefix"
if [[ ! -f "$LIBCRYPTO_PREFIX/lib/libcrypto.a" || ! -d "$LIBCRYPTO_PREFIX/include/openssl" ]]; then
    echo "缺 php_wrapper 的 Android OpenSSL 产物: $LIBCRYPTO_PREFIX" >&2
    echo "先运行: MSYSTEM=MSYS /c/msys64/usr/bin/bash -lc 'cd $ROOT_DIR && bash php_wrapper/build.sh --abi $ABI'" >&2
    exit 1
fi

BUILD_DIR="$SCRIPT_DIR/build/$ABI"

echo "== cast-airplay native build =="
echo "abi=$ABI triple=$TRIPLE api=$ANDROID_API"
echo "ndk=$NDK_ROOT"
echo "cmake=$CMAKE_BIN"
echo "libcrypto prefix=$LIBCRYPTO_PREFIX"
echo "build dir=$BUILD_DIR"

# ---------- configure ----------
echo
echo "### cmake configure"
"$CMAKE_BIN" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$(winpath "$NDK_ROOT/build/cmake/android.toolchain.cmake")" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM="android-$ANDROID_API" \
    -DANDROID_STL=c++_static \
    -DLIBCRYPTO_PREFIX="$(winpath "$LIBCRYPTO_PREFIX")" \
    -B "$(winpath "$BUILD_DIR")" \
    -S "$(winpath "$SCRIPT_DIR")"

# ---------- build ----------
echo
echo "### cmake build"
"$CMAKE_BIN" --build "$(winpath "$BUILD_DIR")" -- -j"$JOBS"

# ---------- 输出 ----------
SO="$BUILD_DIR/libcastairplay.so"
[[ -f "$SO" ]] || { echo "build 产物缺失: $SO" >&2; exit 1; }
mkdir -p "$SCRIPT_DIR/$OUT_DIR/$ABI"
cp "$SO" "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so"
# dist 版本 strip（保留 .dynsym，JNI/dnssd 导出符号不受影响；未 strip 版本留在 build/ 供阶段 B 调试）
"$TOOLCHAIN/bin/llvm-strip" "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so"
size_kb=$(( $(stat -c%s "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so") / 1024 ))

echo
echo "== done: $SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so (${size_kb} KB) =="

# ---------- 符号验证 ----------
echo
echo "### nm 符号验证（libplay 入口 + JNI 桥 + dnssd stub）"
"$NM" -D --defined-only "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" \
    | grep -E "raop_init$|raop_init2|raop_start_httpd|raop_destroy|dnssd_init|dnssd_register_raop|dnssd_get_raop_txt|Java_com_github_mytv_android_cast_AirPlayNative_" \
    || { echo "符号验证失败" >&2; exit 1; }

echo
echo "needed libs:"
"$TOOLCHAIN/bin/llvm-readelf" -d "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" | grep NEEDED || true
