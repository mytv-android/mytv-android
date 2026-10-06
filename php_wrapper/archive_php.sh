#!/usr/bin/env bash
# 手动把 PHP 构建目录里的全部 .lo 对象归档为 libphp.a。
# 用途：MSYS2 下 libtool 对超大静态归档的 piecewise 链接会失败
# （x86_64 实测必现：piecewise 步骤对 "Zend/" 做 ln/cp 报错，ltNN- 分片缺失），
# 此脚本用 llvm-ar 分批归档得到等价产物。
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
: > "$OBJLIST"
while IFS= read -r lo; do
    d="$(dirname "$lo")"
    p="$(sed -n "s/^pic_object='\([^']*\)'/\1/p" "$lo" | head -1)"
    if [[ -z "$p" || "$p" == "none" ]]; then
        p="$(sed -n "s/^non_pic_object='\([^']*\)'/\1/p" "$lo" | head -1)"
    fi
    if [[ -n "$p" && "$p" != "none" ]]; then
        echo "$d/$p" >> "$OBJLIST"
    fi
done < <(find . -name '*.lo' | sort)

count="$(wc -l < "$OBJLIST")"
echo "archive_php: objects=$count"
if [[ "$count" -lt 400 ]]; then
    echo "archive_php: 对象数量异常（$count），中止" >&2
    rm -f "$OBJLIST"
    exit 1
fi

rm -f "$OUT"
"$AR" rcs "$OUT" "$(head -1 "$OBJLIST")"
tail -n +2 "$OBJLIST" | split -l 80 - "$WORK/php-objchunk-$$-"
for c in "$WORK"/php-objchunk-$$-*; do
    # shellcheck disable=SC2046
    "$AR" r "$OUT" $(cat "$c")
done
"$AR" s "$OUT"
rm -f "$OBJLIST" "$WORK"/php-objchunk-$$-*
echo "archive_php: done -> $OUT"
