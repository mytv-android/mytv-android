#!/usr/bin/env python3
"""
从 Maven Central 下载 Chaquopy 预编译的 Android 版 CPython（MIT 许可）与其标准库，
重组为按 ABI 打包的 Python 运行时 tar.bz2，供应用运行时按需下载（见 PythonRuntimeManager）。

用法:
  python pack_python_runtime.py [--chaquopy 3.11.14-0] [--python 3.11.14] [--output DIR] [--skip-download]

输出:
  output/
    python-runtime-3.11.14-arm64-v8a.tar.bz2
    python-runtime-3.11.14-armeabi-v7a.tar.bz2
    python-runtime-3.11.14-x86.tar.bz2
    python-runtime-3.11.14-x86_64.tar.bz2
    sha256.json

归档内布局（解压到 filesDir/python_runtime/ 后，PYTHONHOME=filesDir/python_runtime/<abi>）:
  <abi>/lib/libpython3.11.so            CPython 解释器
  <abi>/lib/libssl_python.so            OpenSSL（_ssl 依赖，需先于 libpython 加载）
  <abi>/lib/libcrypto_python.so
  <abi>/lib/libsqlite3_python.so
  <abi>/lib/python3.11/*.py             标准库（解压为真实目录，可缓存 .pyc，与上游 Chaquopy 解包方式一致）
  <abi>/lib/python3.11/lib-dynload/*.so C 扩展模块（DT_NEEDED 已改写，见 rewrite_needed）
  <abi>/cacert.pem                      Mozilla CA 根证书（certifi，MPL-2.0）
  <abi>/NOTICE.txt                      许可说明
"""

import argparse
import hashlib
import io
import json
import re
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile
from pathlib import Path

ABIS = ["arm64-v8a", "armeabi-v7a", "x86", "x86_64"]

# jniLibs 里只需这 4 个库；*_chaquopy.so 是 Chaquopy Java 桥的占位库，本应用不使用。
# 依赖关系（由 ELF DT_NEEDED 实测）：_ssl -> libssl_python -> libcrypto_python，_sqlite3 -> libsqlite3_python，
# 扩展模块均依赖 libpython3.11，因此运行时加载顺序必须为 crypto -> ssl -> sqlite3 -> python。
RUNTIME_SO_PATTERN = re.compile(
    r"^lib(python3\.\d+\.so|ssl_python\.so|crypto_python\.so|sqlite3_python\.so)$"
)

# lib-dynload 扩展模块的 DT_NEEDED 里都是 "libpython3.11.so"，但 Chaquopy 的 libpython
# 没有 DT_SONAME，也不在 APK 的 lib 目录里（是运行时下载到应用私有目录的），所以 bionic
# 既无法按 soname 匹配已加载的库，也无法在默认搜索路径里找到它 —— 扩展模块会直接
# dlopen 失败（"library libpython3.11.so not found"，已在 Android 12 模拟器上复现）。
# 处理方式：把 NEEDED 名字等长改写为 "libc.so"（系统库，必有 SONAME 且已加载），
# Python 符号则由应用侧以 RTLD_GLOBAL 加载 libpython 后从全局作用域解析
# （见 PythonServiceManager 的注释）。等长改写不改变任何 ELF 布局，可安全就地替换。
NEEDED_FROM = b"libpython3.11.so"
NEEDED_TO = b"libc.so"


def rewrite_needed(data: bytes) -> bytes:
    """把扩展模块 DT_NEEDED 中的 libpython3.11.so 等长改写为 libc.so。"""
    count = data.count(NEEDED_FROM)
    if count != 1:
        raise RuntimeError(f"扩展模块中 libpython3.11.so 出现 {count} 次，预期 1 次")
    return data.replace(NEEDED_FROM, NEEDED_TO.ljust(len(NEEDED_FROM), b"\x00"))

CHAQUOPY_MAVEN_URL = (
    "https://repo1.maven.org/maven2/com/chaquo/python/target/"
    "{ver}/target-{ver}-{name}.zip"
)

# certifi 的 Mozilla CA 根证书，按 tag 固定保证可复现
CACERT_URL = (
    "https://raw.githubusercontent.com/certifi/python-certifi/"
    "2026.07.22/certifi/cacert.pem"
)

NOTICE = """\
本目录中的 Python 运行时由以下开源组件构成，经重新打包分发：

- CPython {python_version}            PSF License       https://www.python.org/
- Chaquopy 预编译 Android 运行时      MIT License       https://chaquo.com/chaquopy/
- OpenSSL（libssl_python/libcrypto_python） Apache License 2.0  https://www.openssl.org/
- SQLite（libsqlite3_python）         Public Domain     https://www.sqlite.org/
- Mozilla CA 根证书（cacert.pem）      MPL 2.0           https://certifi.io/
"""


def download(url: str, dest: Path, desc: str = ""):
    """下载文件，显示进度"""
    if dest.exists():
        print(f"  已存在: {dest.name}")
        return
    print(f"  下载 {desc or dest.name} ...")
    tmp = dest.with_suffix(".tmp")
    try:
        urllib.request.urlretrieve(url, tmp)
        tmp.rename(dest)
        size_mb = dest.stat().st_size / (1024 * 1024)
        print(f"  完成 ({size_mb:.1f} MB)")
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


def extract_abi_zip(zip_path: Path, abi: str, tmpdir: Path) -> tuple[Path, Path]:
    """解压 target-<ver>-<abi>.zip，返回 (jniLibs 目录, lib-dynload 目录)"""
    with zipfile.ZipFile(zip_path) as zf:
        zf.extractall(tmpdir)
    jni_dir = tmpdir / "jniLibs" / abi
    dynload_dir = tmpdir / "lib-dynload" / abi
    if not jni_dir.exists():
        raise RuntimeError(f"target zip 中缺少 jniLibs/{abi}: {zip_path}")
    if not dynload_dir.exists():
        raise RuntimeError(f"target zip 中缺少 lib-dynload/{abi}: {zip_path}")
    return jni_dir, dynload_dir


def pack_abi(
    abi: str,
    jni_dir: Path,
    dynload_dir: Path,
    stdlib_zip: Path,
    cacert: Path,
    output_dir: Path,
    python_version: str,
) -> str:
    """把单个 ABI 的运行时打包为 tar.bz2，返回 SHA256"""
    archive_name = f"python-runtime-{python_version}-{abi}.tar.bz2"
    archive_path = output_dir / archive_name

    with tarfile.open(archive_path, "w:bz2") as tf:
        lib_files = [
            f for f in sorted(jni_dir.glob("*.so")) if RUNTIME_SO_PATTERN.match(f.name)
        ]
        if len(lib_files) != 4:
            raise RuntimeError(
                f"jniLibs 中运行时库数量异常({len(lib_files)}): {[f.name for f in lib_files]}"
            )
        for so_file in lib_files:
            add_file_to_tar(tf, so_file, f"{abi}/lib/{so_file.name}")
        for so_file in sorted(dynload_dir.glob("*.so")):
            data = rewrite_needed(so_file.read_bytes())
            info = tarfile.TarInfo(f"{abi}/lib/python3.11/lib-dynload/{so_file.name}")
            info.size = len(data)
            info.mode = 0o755
            info.mtime = 0
            info.uid = info.gid = 0
            info.uname = info.gname = ""
            tf.addfile(info, io.BytesIO(data))
        with zipfile.ZipFile(stdlib_zip) as zf:
            for info in sorted(zf.infolist(), key=lambda i: i.filename):
                if info.is_dir():
                    continue
                data = zf.read(info.filename)
                arcname = f"{abi}/lib/python3.11/{info.filename}"
                tar_info = tarfile.TarInfo(arcname)
                tar_info.size = len(data)
                tar_info.mode = 0o644
                tar_info.mtime = 0
                tar_info.uid = tar_info.gid = 0
                tar_info.uname = tar_info.gname = ""
                tf.addfile(tar_info, io.BytesIO(data))
        add_file_to_tar(tf, cacert, f"{abi}/cacert.pem")

        notice_file = output_dir / "NOTICE.txt"
        notice_file.write_text(
            NOTICE.format(python_version=python_version), encoding="utf-8"
        )
        add_file_to_tar(tf, notice_file, f"{abi}/NOTICE.txt")
        notice_file.unlink()

    sha = sha256_file(archive_path)
    size_mb = archive_path.stat().st_size / (1024 * 1024)
    print(f"  -> {archive_name} ({size_mb:.1f} MB) SHA256: {sha}")
    return sha


def main():
    parser = argparse.ArgumentParser(description="打包 Python 运行时（Chaquopy CPython + 标准库）")
    parser.add_argument("--chaquopy", default="3.11.14-0", help="Chaquopy target 版本 (默认 3.11.14-0)")
    parser.add_argument("--python", default="3.11.14", help="Python 版本号 (默认 3.11.14)")
    parser.add_argument("--output", default="output", help="输出目录 (默认 output)")
    parser.add_argument("--skip-download", action="store_true", help="跳过下载，使用已有 zip")
    args = parser.parse_args()

    output_dir = Path(args.output).resolve()
    output_dir.mkdir(parents=True, exist_ok=True)

    stdlib_zip = output_dir / f"target-{args.chaquopy}-stdlib.zip"
    cacert = output_dir / "cacert.pem"
    if not args.skip_download:
        download(
            CHAQUOPY_MAVEN_URL.format(ver=args.chaquopy, name="stdlib"),
            stdlib_zip,
            f"Chaquopy stdlib {args.chaquopy}",
        )
        download(CACERT_URL, cacert, "certifi cacert.pem")

    if not stdlib_zip.exists():
        raise SystemExit(f"标准库 zip 不存在: {stdlib_zip}")
    if not cacert.exists():
        raise SystemExit(f"cacert.pem 不存在: {cacert}")

    sha256_map = {}
    for abi in ABIS:
        print(f"\n=== 打包 {abi} ===")
        abi_zip = output_dir / f"target-{args.chaquopy}-{abi}.zip"
        if not args.skip_download:
            download(
                CHAQUOPY_MAVEN_URL.format(ver=args.chaquopy, name=abi),
                abi_zip,
                f"Chaquopy target {args.chaquopy} {abi}",
            )
        if not abi_zip.exists():
            print(f"  跳过 {abi}（缺少 {abi_zip.name}）")
            continue

        with tempfile.TemporaryDirectory() as tmpdir:
            jni_dir, dynload_dir = extract_abi_zip(abi_zip, abi, Path(tmpdir))
            sha256_map[abi] = pack_abi(
                abi, jni_dir, dynload_dir, stdlib_zip, cacert, output_dir, args.python
            )

    # 记录上游产物校验值，便于复现/追溯（Maven Central 版本不可变）
    upstream = {"stdlib": sha256_file(stdlib_zip), "cacert": sha256_file(cacert)}
    for abi in ABIS:
        abi_zip = output_dir / f"target-{args.chaquopy}-{abi}.zip"
        if abi_zip.exists():
            upstream[abi] = sha256_file(abi_zip)

    sha_file = output_dir / "sha256.json"
    with open(sha_file, "w", encoding="utf-8") as f:
        json.dump(
            {
                f"python-runtime-{args.python}": sha256_map,
                "upstream": upstream,
            },
            f,
            indent=2,
            ensure_ascii=False,
        )
    print(f"\nSHA256 已写入: {sha_file}")

    print("\n=== SHA256 汇总（复制到 Kotlin 代码中）===")
    for abi, sha in sha256_map.items():
        print(f'  "{abi}" to "{sha}",')


if __name__ == "__main__":
    main()
