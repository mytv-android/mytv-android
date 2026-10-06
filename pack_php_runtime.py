#!/usr/bin/env python3
"""
把 CI（build-php-runtime.yml）交叉编译出的 libmytv_php.so 打包为应用的 PHP 运行环境
在线下发包，供「服务」功能的 PHP 脚本使用（见 PhpRuntimeManager）。

用法:
  # 1) 下载 CI 产物（每 ABI 一个 artifact）
  gh run download <run-id> --repo mytv-android/mytv-Internal -D output/php-dist
  #    下载结果形如 output/php-dist/php-wrapper-<abi>/libmytv_php.so，整理为：
  #    output/php-dist/<abi>/libmytv_php.so（本脚本兼容两种布局，自动识别）
  # 2) 打包
  python pack_php_runtime.py --input output/php-dist [--php 8.4.26] [--output output]

输出:
  output/
    php-runtime-8.4.26-<abi>.tar.bz2
    sha256.json（含各 ABI 包与上游 .so 的校验值）

归档内布局（解压到 filesDir/php_runtime/ 后，PHPRC=filesDir/php_runtime/<abi>）:
  <abi>/lib/libmytv_php.so   PHP 8.4（embed SAPI，NTS）+ 依赖整体静态链接的单文件
  <abi>/cacert.pem           Mozilla CA 根证书（certifi，MPL-2.0）
  <abi>/NOTICE.txt           许可说明
  （php.ini 与 mytv_runner.php 由应用在设备上生成/释放，不入包）
"""

import argparse
import hashlib
import json
import tarfile
from pathlib import Path

ABIS = ["arm64-v8a", "armeabi-v7a", "x86", "x86_64"]

# 与 pack_python_runtime.py 保持同一固定 tag，保证可复现
CACERT_URL = (
    "https://raw.githubusercontent.com/certifi/python-certifi/"
    "2026.07.22/certifi/cacert.pem"
)

NOTICE = """\
本目录中的 PHP 运行环境由以下开源组件构成，经 Android NDK 交叉编译并重新打包分发：

- PHP {php_version}                        PHP License 3.01   https://www.php.net/
- OpenSSL                                Apache License 2.0 https://www.openssl.org/
- curl                                   curl License       https://curl.se/
- libxml2                                MIT License        https://gitlab.gnome.org/GNOME/libxml2
- libiconv                               LGPL-2.1-or-later  https://www.gnu.org/software/libiconv/
- SQLite                                 Public Domain      https://www.sqlite.org/
- zlib                                   zlib License       https://zlib.net/
- oniguruma                              BSD-2-Clause       https://github.com/kkos/oniguruma
- Mozilla CA 根证书（cacert.pem）          MPL 2.0            https://certifi.io/

libphp.a 与上述依赖库已整体静态链接为单文件 libmytv_php.so（仅依赖 Android 系统库），
以嵌入模式（embed SAPI）在 mytv 应用进程内运行用户 PHP 脚本。
"""


def download(url: str, dest: Path, desc: str = ""):
    if dest.exists():
        print(f"  已存在: {dest.name}")
        return
    print(f"  下载 {desc or dest.name} ...")
    import urllib.request

    tmp = dest.with_suffix(dest.suffix + ".tmp")
    try:
        urllib.request.urlretrieve(url, tmp)
        tmp.rename(dest)
    except Exception as e:
        tmp.unlink(missing_ok=True)
        raise RuntimeError(f"下载失败 {url}: {e}")


def add_file_to_tar(tf: tarfile.TarFile, file_path: Path, arcname: str) -> None:
    """以稳定元数据写入 tar，避免同一输入重复打包得到不同 SHA256"""
    info = tf.gettarinfo(str(file_path), arcname=arcname)
    info.uid = 0
    info.gid = 0
    info.uname = ""
    info.gname = ""
    info.mtime = 0
    info.mode = 0o644
    with open(file_path, "rb") as f:
        tf.addfile(info, f)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def find_so(input_dir: Path, abi: str) -> Path | None:
    """兼容 <input>/<abi>/libmytv_php.so 与 <input>/php-wrapper-<abi>/libmytv_php.so"""
    for candidate in (
        input_dir / abi / "libmytv_php.so",
        input_dir / f"php-wrapper-{abi}" / "libmytv_php.so",
    ):
        if candidate.exists():
            return candidate
    return None


def main():
    parser = argparse.ArgumentParser(description="打包 PHP 运行环境（CI 产物 -> 在线下发 tar.bz2）")
    parser.add_argument("--input", required=True, help="CI 产物目录（含每 ABI 的 libmytv_php.so）")
    parser.add_argument("--php", default="8.4.26", help="PHP 版本号（默认 8.4.26）")
    parser.add_argument("--output", default="output", help="输出目录（默认 output）")
    args = parser.parse_args()

    input_dir = Path(args.input).resolve()
    output_dir = Path(args.output).resolve()
    output_dir.mkdir(parents=True, exist_ok=True)

    if not input_dir.is_dir():
        raise SystemExit(f"输入目录不存在: {input_dir}")

    cacert = output_dir / "cacert.pem"
    download(CACERT_URL, cacert, "certifi cacert.pem")

    sha256_map = {}
    upstream = {}
    missing = []

    for abi in ABIS:
        so = find_so(input_dir, abi)
        if so is None:
            missing.append(abi)
            print(f"  跳过 {abi}（缺少 libmytv_php.so）")
            continue

        archive_name = f"php-runtime-{args.php}-{abi}.tar.bz2"
        archive_path = output_dir / archive_name

        notice_file = output_dir / "NOTICE.txt"
        notice_file.write_text(NOTICE.format(php_version=args.php), encoding="utf-8")

        with tarfile.open(archive_path, "w:bz2") as tf:
            add_file_to_tar(tf, so, f"{abi}/lib/libmytv_php.so")
            add_file_to_tar(tf, cacert, f"{abi}/cacert.pem")
            add_file_to_tar(tf, notice_file, f"{abi}/NOTICE.txt")
        notice_file.unlink()

        sha = sha256_file(archive_path)
        size_mb = archive_path.stat().st_size / (1024 * 1024)
        upstream[abi] = sha256_file(so)
        sha256_map[abi] = sha
        print(f"  -> {archive_name} ({size_mb:.1f} MB) SHA256: {sha}")

    if missing:
        print(f"\n警告: 缺少 ABI: {', '.join(missing)}")

    sha_file = output_dir / "php-sha256.json"
    with open(sha_file, "w", encoding="utf-8") as f:
        json.dump(
            {
                f"php-runtime-{args.php}": sha256_map,
                "upstream": upstream,
            },
            f,
            indent=2,
            ensure_ascii=False,
        )
    print(f"\nSHA256 已写入: {sha_file}")
    print(f"cacert 校验值（供复现/追溯）: {sha256_file(cacert)}")

    print("\n=== SHA256 汇总（复制到 Kotlin 代码中）===")
    for abi, sha in sha256_map.items():
        print(f'  "{abi}" to "{sha}",')


if __name__ == "__main__":
    main()
