#!/usr/bin/env bash
# 构建 AirPlay 原生接收核心 libcastairplay.so（UxPlay libplay 移植，阶段 C：4 ABI 泛化）。
#
# 在本机 MSYS2（C:\msys64）或 Linux 下运行；MSYS2 用法示例：
#   MSYSTEM=MSYS /c/msys64/usr/bin/bash -lc \
#     'cd /c/PythonProject/mytv-android && bash cast-native/build.sh'
# 可用 --abi 指定单个 ABI 或逗号分隔列表（默认 all = armeabi-v7a arm64-v8a x86 x86_64）。
# 产物: cast-native/dist/<abi>/libcastairplay.so（strip 后），结尾打印大小/SHA256 汇总。
#
# 依赖：
#   - libcrypto: 复用 php_wrapper 构建缓存的静态 OpenSSL（cache/<abi>/prefix/lib/libcrypto.a，
#     android-{arm,arm64,x86,x86_64} no-shared，__ANDROID_API__=24）。若缺失，自动调用
#     cast-native/build-openssl.sh 按 php_wrapper 相同的 Configure 参数补编。
#   - libplist: 已 vendor 在 cast-native/third_party/libplist（master 快照，自带 libcnary）。
#   - cmake/ninja: Android SDK cmake（本机 3.22.1，自带 ninja）。

set -euo pipefail

# ---------- 参数 ----------
ALL_ABIS=(armeabi-v7a arm64-v8a x86 x86_64)
ABI_SPEC="all"
JOBS="$(nproc 2>/dev/null || echo 4)"
OUT_DIR="dist"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --abi) ABI_SPEC="$2"; shift 2 ;;
        --jobs) JOBS="$2"; shift 2 ;;
        --out) OUT_DIR="$2"; shift 2 ;;
        *) echo "unknown arg: $1" >&2; exit 2 ;;
    esac
done

if [[ "$ABI_SPEC" == "all" ]]; then
    ABIS=("${ALL_ABIS[@]}")
else
    IFS=',' read -r -a ABIS <<< "$ABI_SPEC"
fi

triple_of() {
    case "$1" in
        armeabi-v7a) echo "armv7a-linux-androideabi" ;;
        arm64-v8a)   echo "aarch64-linux-android" ;;
        x86)         echo "i686-linux-android" ;;
        x86_64)      echo "x86_64-linux-android" ;;
        *) echo "unsupported abi: $1" >&2; return 2 ;;
    esac
}

for a in "${ABIS[@]}"; do
    triple_of "$a" > /dev/null || exit 2
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(dirname "$SCRIPT_DIR")"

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

echo "== cast-airplay native build =="
echo "abis=${ABIS[*]} api=$ANDROID_API"
echo "ndk=$NDK_ROOT"
echo "cmake=$CMAKE_BIN"

# libcrypto 静态链入后不产生动态依赖：libcastairplay.so 的 NEEDED 只允许系统库。
ALLOWED_NEEDED="libc.so|libm.so|libdl.so|liblog.so"

RESULTS=()

build_one() {
    local T0; T0=$(date +%s)
    local ABI="$1"
    local TRIPLE; TRIPLE="$(triple_of "$ABI")"

    # ---------- libcrypto（php_wrapper 缓存；缺失自动补编） ----------
    local LIBCRYPTO_PREFIX="$ROOT_DIR/cache/$ABI/prefix"
    if [[ ! -f "$LIBCRYPTO_PREFIX/lib/libcrypto.a" || ! -d "$LIBCRYPTO_PREFIX/include/openssl" ]]; then
        echo
        echo "### libcrypto 缺失（$ABI），调用 build-openssl.sh 补编（参数同 php_wrapper）"
        bash "$SCRIPT_DIR/build-openssl.sh" --abi "$ABI" --jobs "$JOBS"
    fi

    local BUILD_DIR="$SCRIPT_DIR/build/$ABI"

    echo
    echo "### build $ABI (triple=$TRIPLE) libcrypto=$LIBCRYPTO_PREFIX"

    # ---------- configure ----------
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
    "$CMAKE_BIN" --build "$(winpath "$BUILD_DIR")" -- -j"$JOBS"

    # ---------- 输出 ----------
    local SO="$BUILD_DIR/libcastairplay.so"
    [[ -f "$SO" ]] || { echo "build 产物缺失: $SO" >&2; exit 1; }
    mkdir -p "$SCRIPT_DIR/$OUT_DIR/$ABI"
    cp "$SO" "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so"
    # dist 版本 strip（保留 .dynsym，JNI/dnssd 导出符号不受影响；未 strip 版本留在 build/ 供调试）
    "$TOOLCHAIN/bin/llvm-strip" "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so"
    local SIZE_BYTES SHA256
    SIZE_BYTES="$(stat -c%s "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so")"
    SHA256="$(sha256sum "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" | awk '{print $1}')"

    # gitee 发布资产名（上传时无需改名）：libcastairplay-<abi>.so
    cp "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay-$ABI.so"

    # ---------- 符号验证（libplay 入口 + JNI 桥 + dnssd stub） ----------
    "$NM" -D --defined-only "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" \
        | grep -E "raop_init$|raop_init2|raop_start_httpd|raop_destroy|dnssd_init|dnssd_register_raop|dnssd_get_raop_txt|Java_com_github_mytv_android_cast_AirPlayNative_" \
        > /dev/null || { echo "[$ABI] 符号验证失败" >&2; exit 1; }
    local JNI_COUNT
    JNI_COUNT="$("$NM" -D --defined-only "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" \
        | grep -c "Java_com_github_mytv_android_cast_AirPlayNative_")"

    # ---------- NEEDED 白名单（只允许系统库） ----------
    local BAD_NEEDED
    BAD_NEEDED="$("$TOOLCHAIN/bin/llvm-readelf" -d "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" \
        | sed -n 's/.*Shared library: \[\(.*\)\]/\1/p' | grep -vE "^($ALLOWED_NEEDED)$" || true)"
    if [[ -n "$BAD_NEEDED" ]]; then
        echo "[$ABI] 存在非系统库 NEEDED: $BAD_NEEDED" >&2
        exit 1
    fi

    echo "[$ABI] ok: $(( SIZE_BYTES / 1024 )) KB, JNI 符号 $JNI_COUNT 个, sha256=$SHA256 (耗时 $(( $(date +%s) - T0 ))s)"
    RESULTS+=("$ABI|$SIZE_BYTES|$SHA256")
}

for ABI in "${ABIS[@]}"; do
    build_one "$ABI"
done

# ---------- 汇总（gitee 资产 libcastairplay-<abi>.so 对应 dist/<abi>/libcastairplay.so） ----------
echo
echo "== done：${#RESULTS[@]} 个 ABI =="
printf '%-12s %12s  %s\n' "ABI" "SIZE" "SHA256"
for r in "${RESULTS[@]}"; do
    IFS='|' read -r a s h <<< "$r"
    printf '%-12s %10d B  %s\n' "$a" "$s" "$h"
done
echo
echo "needed libs（以最后构建的 $ABI 为例）："
"$TOOLCHAIN/bin/llvm-readelf" -d "$SCRIPT_DIR/$OUT_DIR/$ABI/libcastairplay.so" | grep NEEDED || true
