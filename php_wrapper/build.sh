#!/usr/bin/env bash
# 交叉编译 mytv 的 PHP 运行环境（单文件 libmytv_php.so），供「服务」功能在线下发。
#
# 在本机 MSYS2（C:\msys64，安装 make pkgconf diffutils patch）或 Linux 下运行；
# MSYS2 用法示例：
#   MSYSTEM=MSYS /c/msys64/usr/bin/bash -lc \
#     'cd /c/PythonProject/mytv-android && bash php_wrapper/build.sh --abi arm64-v8a'
# 产物: <out>/<abi>/libmytv_php.so（仅依赖系统库），由 pack_php_runtime.py 打包。
#
# 依赖构建参照 phpToro/runtimes（android-arm64 配方）与 NativePHP/mobile-air 的
# 链接方式（libphp.a --whole-archive、16KB page、iconv 符号对齐），并补充 curl/zlib。
#
# 用法: build.sh --abi arm64-v8a [--php 8.4.26] [--jobs 4] [--out dist]

set -euo pipefail

# ---------- 版本（升级时同步修改） ----------
PHP_VERSION="8.4.26"
ICONV_VERSION="1.18"
LIBXML2_VERSION="2.13.6"
SQLITE_YEAR="2025"
SQLITE_VERSION="3490000"
OPENSSL_VERSION="3.5.5"
CURL_VERSION="8.16.0"
ZLIB_VERSION="1.3.1"
ONIGURUMA_VERSION="6.9.10"

ANDROID_API=24

# ---------- 参数 ----------
ABI=""
JOBS="$(nproc 2>/dev/null || echo 4)"
OUT_DIR="dist"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --abi) ABI="$2"; shift 2 ;;
        --php) PHP_VERSION="$2"; shift 2 ;;
        --jobs) JOBS="$2"; shift 2 ;;
        --out) OUT_DIR="$2"; shift 2 ;;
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

# ---------- NDK 工具链 ----------
NDK_ROOT="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}}"
if [[ -z "$NDK_ROOT" || ! -d "$NDK_ROOT" ]]; then
    # 本机（MSYS2）默认路径：Windows SDK 下的最新 NDK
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
export PATH="$TOOLCHAIN/bin:$PATH"

CC="$TOOLCHAIN/bin/${TRIPLE}${ANDROID_API}-clang"
AR="$TOOLCHAIN/bin/llvm-ar"
RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
STRIP="$TOOLCHAIN/bin/llvm-strip"
for t in "$CC" "$AR" "$RANLIB" "$STRIP"; do
    [[ -x "$t" ]] || { echo "missing tool: $t" >&2; exit 1; }
done

USER_CFLAGS="-O2 -fPIC"

# ---------- 目录（cache/ 供 CI actions/cache 复用） ----------
WORK="$ROOT_DIR/cache/$ABI"
PREFIX="$WORK/prefix"
DL="$ROOT_DIR/cache/downloads"
mkdir -p "$WORK" "$PREFIX" "$DL"

CPPFLAGS="-I$PREFIX/include"
LDFLAGS="-L$PREFIX/lib"

echo "== mytv php runtime build =="
echo "abi=$ABI triple=$TRIPLE php=$PHP_VERSION ndk=$NDK_ROOT jobs=$JOBS"
echo "prefix=$PREFIX"

# ---------- 工具 ----------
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

step() { echo; echo "### $*"; }

# ---------- 依赖 ----------
step "libiconv $ICONV_VERSION"
if [[ ! -f "$PREFIX/lib/libiconv.a" ]]; then
    download "https://mirrors.kernel.org/gnu/libiconv/libiconv-$ICONV_VERSION.tar.gz" "$DL/libiconv-$ICONV_VERSION.tar.gz"
    rm -rf "$WORK/libiconv-$ICONV_VERSION"
    tar xzf "$DL/libiconv-$ICONV_VERSION.tar.gz" -C "$WORK"
    ( cd "$WORK/libiconv-$ICONV_VERSION"
      ./configure --host="$TRIPLE" --prefix="$PREFIX" \
          --enable-static --disable-shared \
          CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="$USER_CFLAGS" > "$WORK/iconv.log" 2>&1
      make -j"$JOBS" >> "$WORK/iconv.log" 2>&1
      make install >> "$WORK/iconv.log" 2>&1 )
    echo "  ok"
fi

step "zlib $ZLIB_VERSION"
if [[ ! -f "$PREFIX/lib/libz.a" ]]; then
    download "https://zlib.net/fossils/zlib-$ZLIB_VERSION.tar.gz" "$DL/zlib-$ZLIB_VERSION.tar.gz"
    rm -rf "$WORK/zlib-$ZLIB_VERSION"
    tar xzf "$DL/zlib-$ZLIB_VERSION.tar.gz" -C "$WORK"
    ( cd "$WORK/zlib-$ZLIB_VERSION"
      CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="$USER_CFLAGS" \
          ./configure --static --prefix="$PREFIX" > "$WORK/zlib.log" 2>&1
      make -j"$JOBS" >> "$WORK/zlib.log" 2>&1
      make install >> "$WORK/zlib.log" 2>&1 )
    echo "  ok"
fi

step "libxml2 $LIBXML2_VERSION"
if [[ ! -f "$PREFIX/lib/libxml2.a" ]]; then
    download "https://download.gnome.org/sources/libxml2/${LIBXML2_VERSION%.*}/libxml2-$LIBXML2_VERSION.tar.xz" "$DL/libxml2-$LIBXML2_VERSION.tar.xz"
    rm -rf "$WORK/libxml2-$LIBXML2_VERSION"
    tar xf "$DL/libxml2-$LIBXML2_VERSION.tar.xz" -C "$WORK"
    ( cd "$WORK/libxml2-$LIBXML2_VERSION"
      ./configure --host="$TRIPLE" --prefix="$PREFIX" \
          --enable-static --disable-shared \
          --without-python --without-lzma --without-zlib --without-http --without-ftp \
          --with-iconv="$PREFIX" \
          CC="$CC" AR="$AR" RANLIB="$RANLIB" \
          CFLAGS="$USER_CFLAGS -I$PREFIX/include" \
          CPPFLAGS="$CPPFLAGS" LDFLAGS="$LDFLAGS" > "$WORK/xml2.log" 2>&1
      make -j"$JOBS" >> "$WORK/xml2.log" 2>&1
      make install >> "$WORK/xml2.log" 2>&1 )
    echo "  ok"
fi

step "SQLite $SQLITE_VERSION"
if [[ ! -f "$PREFIX/lib/libsqlite3.a" ]]; then
    download "https://www.sqlite.org/$SQLITE_YEAR/sqlite-autoconf-$SQLITE_VERSION.tar.gz" "$DL/sqlite-autoconf-$SQLITE_VERSION.tar.gz"
    rm -rf "$WORK/sqlite-autoconf-$SQLITE_VERSION"
    tar xzf "$DL/sqlite-autoconf-$SQLITE_VERSION.tar.gz" -C "$WORK"
    ( cd "$WORK/sqlite-autoconf-$SQLITE_VERSION"
      ./configure --host="$TRIPLE" --prefix="$PREFIX" \
          --enable-static --disable-shared --disable-readline \
          CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="$USER_CFLAGS -DSQLITE_THREADSAFE=0" \
          > "$WORK/sqlite.log" 2>&1
      make -j"$JOBS" >> "$WORK/sqlite.log" 2>&1
      make install >> "$WORK/sqlite.log" 2>&1 )
    echo "  ok"
fi

step "OpenSSL $OPENSSL_VERSION"
if [[ ! -f "$PREFIX/lib/libssl.a" ]]; then
    download "https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VERSION/openssl-$OPENSSL_VERSION.tar.gz" "$DL/openssl-$OPENSSL_VERSION.tar.gz"
    rm -rf "$WORK/openssl-$OPENSSL_VERSION"
    tar xzf "$DL/openssl-$OPENSSL_VERSION.tar.gz" -C "$WORK"
    ( cd "$WORK/openssl-$OPENSSL_VERSION"
      ANDROID_NDK_ROOT="$NDK_ROOT" PATH="$TOOLCHAIN/bin:$PATH" \
          ./Configure "$SSL_TARGET" --prefix="$PREFIX" \
          no-shared no-tests no-ui-console no-async no-engine no-dso \
          -D__ANDROID_API__=$ANDROID_API > "$WORK/openssl.log" 2>&1
      make -j"$JOBS" >> "$WORK/openssl.log" 2>&1
      make install_sw >> "$WORK/openssl.log" 2>&1 )
    echo "  ok"
fi

step "curl $CURL_VERSION"
if [[ ! -f "$PREFIX/lib/libcurl.a" ]]; then
    download "https://github.com/curl/curl/releases/download/curl-${CURL_VERSION//./_}/curl-$CURL_VERSION.tar.gz" "$DL/curl-$CURL_VERSION.tar.gz"
    rm -rf "$WORK/curl-$CURL_VERSION"
    tar xzf "$DL/curl-$CURL_VERSION.tar.gz" -C "$WORK"
    ( cd "$WORK/curl-$CURL_VERSION"
      ./configure --host="$TRIPLE" --prefix="$PREFIX" \
          --enable-static --disable-shared \
          --with-openssl="$PREFIX" --with-zlib="$PREFIX" \
          --disable-ldap --disable-ldaps --disable-rtsp --disable-dict --disable-telnet \
          --disable-tftp --disable-pop3 --disable-imap --disable-smtp --disable-gopher \
          --disable-mqtt --disable-manual --without-libpsl --without-brotli --without-zstd \
          --without-nghttp2 --without-ngtcp2 --without-nghttp3 --without-libidn2 \
          --without-ca-bundle --without-ca-path \
          CC="$CC" AR="$AR" RANLIB="$RANLIB" \
          CFLAGS="$USER_CFLAGS" CPPFLAGS="$CPPFLAGS" LDFLAGS="$LDFLAGS" \
          > "$WORK/curl.log" 2>&1
      make -j"$JOBS" >> "$WORK/curl.log" 2>&1
      make install >> "$WORK/curl.log" 2>&1 )
    echo "  ok"
fi

step "oniguruma $ONIGURUMA_VERSION"
if [[ ! -f "$PREFIX/lib/libonig.a" ]]; then
    download "https://github.com/kkos/oniguruma/releases/download/v$ONIGURUMA_VERSION/onig-$ONIGURUMA_VERSION.tar.gz" "$DL/onig-$ONIGURUMA_VERSION.tar.gz"
    rm -rf "$WORK/onig-$ONIGURUMA_VERSION"
    tar xzf "$DL/onig-$ONIGURUMA_VERSION.tar.gz" -C "$WORK"
    ( cd "$WORK/onig-$ONIGURUMA_VERSION"
      ./configure --host="$TRIPLE" --prefix="$PREFIX" \
          --enable-static --disable-shared \
          CC="$CC" AR="$AR" RANLIB="$RANLIB" \
          CFLAGS="$USER_CFLAGS" CPPFLAGS="$CPPFLAGS" LDFLAGS="$LDFLAGS" > "$WORK/onig.log" 2>&1
      make -j"$JOBS" >> "$WORK/onig.log" 2>&1
      make install >> "$WORK/onig.log" 2>&1 )
    echo "  ok"
fi

# ---------- PHP（静态 embed） ----------
step "PHP $PHP_VERSION"
PHP_BUILD="$WORK/php-$PHP_VERSION"
if [[ ! -f "$PREFIX/lib/libphp.a" ]]; then
    # php.net 对部分网络 TLS 不稳定，失败时回退到南大镜像（同步 php.net/distributions）
    download "https://www.php.net/distributions/php-$PHP_VERSION.tar.xz" "$DL/php-$PHP_VERSION.tar.xz" \
        || download "https://mirror.nju.edu.cn/php/php-$PHP_VERSION.tar.xz" "$DL/php-$PHP_VERSION.tar.xz"
    rm -rf "$PHP_BUILD"
    tar xf "$DL/php-$PHP_VERSION.tar.xz" -C "$WORK"
    ( cd "$PHP_BUILD"
      ./configure --host="$TRIPLE" --prefix="$PREFIX" \
          --enable-embed=static --with-pic \
          --disable-cli --disable-cgi --disable-phpdbg --disable-phar --without-pear \
          --disable-all --disable-zts --without-pcre-jit \
          --enable-json --enable-filter --enable-ctype --enable-session \
          --enable-bcmath --enable-tokenizer --enable-pdo --enable-spl \
          --enable-mbstring --enable-sockets \
          --enable-dom --enable-simplexml --enable-xml --enable-xmlreader --enable-xmlwriter \
          --with-openssl="$PREFIX" --with-zlib="$PREFIX" --with-libxml="$PREFIX" \
          --with-curl="$PREFIX" --with-sqlite3="$PREFIX" --with-pdo-sqlite="$PREFIX" \
          --with-iconv="$PREFIX" --with-external-onig="$PREFIX" \
          ac_cv_func_posix_spawn_file_actions_addchdir_np=no \
          ac_cv_func_procctl=no \
          ac_cv_header_ucontext_h=no ac_cv_func_makecontext=no \
          ac_cv_func_getpwnam_r=no ac_cv_func_getpwuid_r=no \
          ac_cv_func_dlopen=yes ac_cv_lib_dl_dlopen=no \
          ac_cv_func_getdtablesize=no \
          ac_cv_func_dns_search=no ac_cv_func_res_search=no \
          ac_cv_func_res_nsearch=no ac_cv_func_res_ninit=no ac_cv_func_res_nclose=no \
          ac_cv_func_dn_skipname=no ac_cv_header_dns_h=no ac_cv_header_resolv_h=no \
          CC="$CC" AR="$AR" RANLIB="$RANLIB" STRIP="$STRIP" \
          CFLAGS="$USER_CFLAGS -I$PREFIX/include -I$PREFIX/include/libxml2" \
          CPPFLAGS="$CPPFLAGS -I$PREFIX/include/libxml2" \
          LDFLAGS="$LDFLAGS" \
          PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig" \
          PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig" \
          > "$WORK/php-configure.log" 2>&1

      # Android 缺失 API 的补丁（同 phpToro 配方：resolver/getdtablesize 等）
      sed -i 's/dtablesize = getdtablesize();/dtablesize = (int)sysconf(_SC_OPEN_MAX);/' \
          ext/standard/php_fopen_wrapper.c
      sed -i \
          -e 's/^#define HAVE_DNS_SEARCH 1/\/* #undef HAVE_DNS_SEARCH *\//' \
          -e 's/^#define HAVE_RES_SEARCH 1/\/* #undef HAVE_RES_SEARCH *\//' \
          -e 's/^#define HAVE_FULL_WRITE_BUFFER 1/\/* #undef HAVE_FULL_WRITE_BUFFER *\//' \
          -e 's/^#define HAVE_RES_NSEARCH 1/\/* #undef HAVE_RES_NSEARCH *\//' \
          -e 's/^#define HAVE_RES_NINIT 1/\/* #undef HAVE_RES_NINIT *\//' \
          -e 's/^#define HAVE_RES_NCLOSE 1/\/* #undef HAVE_RES_NCLOSE *\//' \
          -e 's/^#define HAVE_DN_SKIPNAME 1/\/* #undef HAVE_DN_SKIPNAME *\//' \
          -e 's/^#define HAVE_RESOLV_H 1/\/* #undef HAVE_RESOLV_H *\//' \
          -e 's/^#define HAVE_GETDTABLESIZE 1/\/* #undef HAVE_GETDTABLESIZE *\//' \
          main/php_config.h

      # Android funopen 分支的 fpos_t 类型对齐（同 Termux main-streams-cast.c.patch：
      # 32 位 ABI 上 zend_off_t=int 与 fpos_t=long 不同型；64 位二者同为 8 字节无此差异）
      sed -i \
          -e 's|^#  define PHP_FPOS_T off_t$|#  define PHP_FPOS_T off_t\n# elif defined(__ANDROID__)\n#  if defined(__LP64__)\n#   define PHP_FPOS_T int64_t\n#  else\n#   define PHP_FPOS_T __kernel_off_t\n#  endif|' \
          -e 's|stream_cookie_seeker(void \*cookie, zend_off_t position, int whence)|stream_cookie_seeker(void *cookie, PHP_FPOS_T position, int whence)|' \
          main/streams/cast.c
      grep -q "define PHP_FPOS_T __kernel_off_t" main/streams/cast.c \
          || { echo "cast.c 补丁未生效，请检查锚点" >&2; exit 1; }

      # PHP_OS 被写成构建机 uname（MSYS_NT…）；对齐 Linux 语义（FAMILY 已是 Linux）
      sed -i 's|^#define PHP_OS .*|#define PHP_OS "Linux"|' main/php_config.h
      grep -q '#define PHP_OS "Linux"' main/php_config.h \
          || { echo "PHP_OS 补丁未生效" >&2; exit 1; }

      make -j"$JOBS" > "$WORK/php-make.log" 2>&1 || true
      make install-headers >> "$WORK/php-make.log" 2>&1 || true
      if [[ ! -f "$PREFIX/lib/libphp.a" && -f .libs/libphp.a ]]; then
          make install-sapi >> "$WORK/php-make.log" 2>&1 || true
      fi
      if [[ ! -f "$PREFIX/lib/libphp.a" ]]; then
          # libtool 的 piecewise 归档在 MSYS 上可能整体失败（x86_64 实测必现）；
          # 兜底：用 llvm-ar 分批归档全部 .lo 的 PIC 对象，得到等价 libphp.a
          bash "$SCRIPT_DIR/archive_php.sh" "$PHP_BUILD" "$PREFIX/lib/libphp.a" "$AR" "$WORK" \
              >> "$WORK/php-make.log" 2>&1
      fi )
    echo "  ok"
fi

# ---------- 包装层（libmytv_php.so） ----------
step "wrapper libmytv_php.so"
WRAPPER_SRC="$SCRIPT_DIR/mytv_php_wrapper.c"
[[ -f "$WRAPPER_SRC" ]] || { echo "missing $WRAPPER_SRC" >&2; exit 1; }

PHP_INC="-I$PREFIX/include/php -I$PREFIX/include/php/main -I$PREFIX/include/php/Zend -I$PREFIX/include/php/TSRM -I$PREFIX/include/php/sapi/embed"

DEFINES="-DHAVE_CONFIG_H -D__ANDROID__ -DANDROID -D_GNU_SOURCE -D_LARGEFILE64_SOURCE -D_FILE_OFFSET_BITS=64 -DHAVE_SYS_PARAM_H -D_REENTRANT -DPTHREADS"

"$CC" $USER_CFLAGS -fvisibility=hidden $DEFINES $PHP_INC \
    -c "$WRAPPER_SRC" -o "$WORK/mytv_php_wrapper.o"

STATIC_LIBS=()
for lib in php sqlite3 curl ssl crypto xml2 iconv charset onig z; do
    [[ -f "$PREFIX/lib/lib$lib.a" ]] && STATIC_LIBS+=("$PREFIX/lib/lib$lib.a")
done

"$CC" -shared -fPIC -o "$WORK/libmytv_php.so" "$WORK/mytv_php_wrapper.o" \
    -Wl,--whole-archive "$PREFIX/lib/libphp.a" -Wl,--no-whole-archive \
    -Wl,--start-group "${STATIC_LIBS[@]}" -Wl,--end-group \
    -Wl,--exclude-libs,ALL \
    -Wl,-z,max-page-size=16384 \
    -Wl,-s \
    -Wl,--defsym,iconv_open=libiconv_open \
    -Wl,--defsym,iconv_close=libiconv_close \
    -Wl,--defsym,iconv=libiconv \
    -llog -landroid -ldl -lm

# ---------- 链接校验 ----------
# libmytv_php.so 的未解析符号只能是设备系统库提供的（API 24 桩集 ∪ allowed-undefined.txt 例外）。
# 出现 php_/zend_/curl_/SSL_/lxb_ 之类自带库的符号，就说明 libphp.a 或依赖静态库漏了对象——
# 这种包在设备上是 dlopen 直接失败（cannot locate symbol ...），必须在构建时就拦下。
step "链接校验（未解析符号）"
ALLOWED_FILE="$SCRIPT_DIR/allowed-undefined.txt"
[[ -f "$ALLOWED_FILE" ]] || { echo "missing $ALLOWED_FILE" >&2; exit 1; }
STUB_TRIPLE="$TRIPLE"
if [[ "$ABI" == "armeabi-v7a" ]]; then
    STUB_TRIPLE="arm-linux-androideabi"
fi
CHECK="$WORK/link-check"
mkdir -p "$CHECK"
: > "$CHECK/stubs.txt"
for lib in libc.so libm.so libdl.so liblog.so libandroid.so; do
    "$TOOLCHAIN/bin/llvm-nm" -P --defined-only \
        "$TOOLCHAIN/sysroot/usr/lib/$STUB_TRIPLE/$ANDROID_API/$lib" | awk '{print $1}' >> "$CHECK/stubs.txt"
done
sort -u "$CHECK/stubs.txt" -o "$CHECK/stubs.txt"
"$TOOLCHAIN/bin/llvm-nm" -D --undefined-only "$WORK/libmytv_php.so" \
    | awk '{print $NF}' | sed 's/@.*//' | sort -u > "$CHECK/undef.txt"
grep -v "^#" "$ALLOWED_FILE" | tr -d '\r' | sed '/^[[:space:]]*$/d' | sort -u > "$CHECK/allowed.txt"
bad="$(comm -23 "$CHECK/undef.txt" "$CHECK/stubs.txt" | comm -23 - "$CHECK/allowed.txt")"
if [[ -n "$bad" ]]; then
    echo "  未解析且不在系统库/例外清单中的符号：" >&2
    printf '    %s\n' $bad >&2
    echo "  → 检查 libphp.a 归档完整性与 STATIC_LIBS" >&2
    exit 1
fi
echo "  ok: $(wc -l < "$CHECK/undef.txt") 个未解析符号全部来自系统库"

# ---------- 输出 ----------
mkdir -p "$OUT_DIR/$ABI"
cp "$WORK/libmytv_php.so" "$OUT_DIR/$ABI/libmytv_php.so"
size_kb=$(( $(stat -c%s "$OUT_DIR/$ABI/libmytv_php.so") / 1024 ))
echo
echo "== done: $OUT_DIR/$ABI/libmytv_php.so (${size_kb} KB) =="
echo "needed libs:"
"$TOOLCHAIN/bin/llvm-readelf" -d "$OUT_DIR/$ABI/libmytv_php.so" | grep NEEDED || true
