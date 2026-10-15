#!/usr/bin/env bash
# 手动把 PHP 构建目录里的全部 .lo 对象归档为 libphp.a。
# 用途：MSYS2 下 libtool 对超大静态归档的 piecewise 链接会失败
# （x86_64 实测必现：piecewise 步骤对 "Zend/" 做 ln/cp 报错，ltNN- 分片缺失），
# 此脚本用 llvm-ar 分批归档得到等价产物。
#
# 注意（踩过的坑）：ar 只保留对象文件的 basename，同名对象会互相覆盖——
# PHP 里 ext/curl/interface.o 与 ext/dom/lexbor/lexbor/*/interface.o、
# ext/dom/lexbor/lexbor/dom/interfaces/document.o 等 8 组同名，
# 直接 ar r 会把 curl 的 interface/multi/share.o 等整丢了（x86_64 运行环境
# 因此 dlopen 失败：cannot locate symbol "curl_share_ce"）。
# 故先把对象按路径展平复制到暂存目录（唯一成员名）再归档，并校验成员数。
#
# 用法: archive_php.sh <php-build-dir> <output-libphp.a> <ar> <work-dir>
set -euo pipefail

BUILD="$1"
OUT="$2"
AR="${3:-llvm-ar}"
WORK="${4:-$(dirname "$OUT")}"

mkdir -p "$(dirname "$OUT")"
OUT="$(cd "$(dirname "$OUT")" && pwd)/$(basename "$OUT")"
WORK="$(cd "$WORK" && pwd)"

cd "$BUILD"

OBJLIST="$WORK/php-objlist-$$.txt"
LOS="$WORK/php-lolist-$$.txt"
: > "$OBJLIST"
: > "$LOS"
while IFS= read -r lo; do
    echo "$lo" >> "$LOS"
    d="$(dirname "$lo")"
    p="$(sed -n "s/^pic_object='\([^']*\)'/\1/p" "$lo" | head -1)"
    if [[ -z "$p" || "$p" == "none" ]]; then
        p="$(sed -n "s/^non_pic_object='\([^']*\)'/\1/p" "$lo" | head -1)"
    fi
    if [[ -z "$p" || "$p" == "none" ]]; then
        # 中断过的 make 会留下只写了一半的 .lo（无 non_pic_object 行），
        # 此时按约定回退到同名 .o，避免整个对象被静默丢掉
        p="$(basename "${lo%.lo}").o"
        [[ -f "$d/$p" ]] || { echo "archive_php: $lo 未记录对象且 $d/$p 不存在" >&2; rm -f "$OBJLIST" "$LOS"; exit 1; }
    fi
    echo "$d/$p" >> "$OBJLIST"
done < <(find . -name '*.lo' | sort)

count="$(wc -l < "$OBJLIST")"
los="$(wc -l < "$LOS")"
echo "archive_php: objects=$count"
if [[ "$count" -ne "$los" ]]; then
    echo "archive_php: 对象数（$count）与 .lo 数（$los）不一致，中止" >&2
    rm -f "$OBJLIST" "$LOS"
    exit 1
fi

STAGE="$WORK/php-ar-stage-$$"
rm -rf "$STAGE"
mkdir -p "$STAGE"
while IFS= read -r obj; do
    # 展平路径为唯一成员名：./ext/curl/interface.o -> ext_curl_interface.o
    name="$(printf '%s' "$obj" | sed 's|^\./||; s|[^A-Za-z0-9._-]|_|g')"
    cp "$obj" "$STAGE/$name"
done < "$OBJLIST"

staged="$(ls -1 "$STAGE" | wc -l)"
if [[ "$staged" -ne "$count" ]]; then
    echo "archive_php: 展平后成员名冲突（$staged/$count），中止" >&2
    rm -rf "$STAGE" "$OBJLIST" "$LOS"
    exit 1
fi

# 分批归档：600 个对象的完整命令行超过 Windows 的 32K 上限
rm -f "$OUT"
ls -1 "$STAGE"/*.o | split -l 80 - "$WORK/php-objchunk-$$-"
for c in "$WORK"/php-objchunk-$$-*; do
    # shellcheck disable=SC2046
    "$AR" rcs "$OUT" $(cat "$c")
done
"$AR" s "$OUT"
rm -f "$WORK"/php-objchunk-$$-*

members="$("$AR" t "$OUT" | wc -l)"
if [[ "$members" -ne "$staged" ]]; then
    echo "archive_php: 归档成员数 ${members} != 对象数 ${staged}，中止" >&2
    rm -rf "$STAGE" "$OBJLIST" "$LOS"
    exit 1
fi

rm -rf "$STAGE" "$OBJLIST" "$LOS"
echo "archive_php: done -> $OUT (members=$members)"
