#!/usr/bin/env python3
"""
从 Maven/JitPack 下载 VLC 和 sherpa-onnx 的 AAR，
提取各 ABI 的 .so，按 ABI 打包为 tar.bz2，计算 SHA256。

用法:
  python extract_native_libs.py [--vlc VERSION] [--sherpa VERSION] [--output DIR]

输出:
  output/
    vlc-libs-<version>-arm64-v8a.tar.bz2
    vlc-libs-<version>-armeabi-v7a.tar.bz2
    ...
    sherpa-onnx-runtime-<version>-arm64-v8a.tar.bz2
    ...
    sha256.json
"""

import argparse
import hashlib
import json
import os
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile
from pathlib import Path

ABIS = ["arm64-v8a", "armeabi-v7a", "x86", "x86_64"]

VLC_MAVEN_URL = (
    "https://repo1.maven.org/maven2/org/videolan/android/libvlc-all/{version}/libvlc-all-{version}.aar"
)
SHERPA_JITPACK_URL = (
    "https://jitpack.io/com/github/k2-fsa/sherpa-onnx/{version}/sherpa-onnx-{version}.aar"
)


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


def extract_vlc(aar_path: Path, output_dir: Path, version: str) -> dict[str, str]:
    """从 VLC AAR 提取 .so，按 ABI 打包 tar.bz2，返回 {abi: sha256}"""
    print(f"\n=== 提取 VLC {version} ===")
    sha256_map = {}

    with tempfile.TemporaryDirectory() as tmpdir:
        tmpdir = Path(tmpdir)
        print("  解压 AAR ...")
        with zipfile.ZipFile(aar_path) as zf:
            zf.extractall(tmpdir)

        # AAR 中 .so 在 jni/<abi>/ 下
        jni_dir = tmpdir / "jni"
        if not jni_dir.exists():
            # 有些 AAR 可能直接在根目录
            print("  未找到 jni/ 目录，尝试根目录 ...")
            jni_dir = tmpdir

        for abi in ABIS:
            abi_src = jni_dir / abi
            if not abi_src.exists():
                print(f"  跳过 {abi}（AAR 中不存在）")
                continue

            so_files = list(abi_src.glob("*.so"))
            if not so_files:
                print(f"  跳过 {abi}（无 .so 文件）")
                continue

            print(f"  打包 {abi}: {[f.name for f in so_files]}")

            archive_name = f"vlc-libs-{version}-{abi}.tar.bz2"
            archive_path = output_dir / archive_name

            with tarfile.open(archive_path, "w:bz2") as tf:
                for so_file in sorted(so_files):
                    # tar 内路径: <abi>/libxxx.so，与 SherpaNativeLoader 解压逻辑一致
                    add_file_to_tar(tf, so_file, f"{abi}/{so_file.name}")

            sha = sha256_file(archive_path)
            sha256_map[abi] = sha
            size_mb = archive_path.stat().st_size / (1024 * 1024)
            print(f"  -> {archive_name} ({size_mb:.1f} MB) SHA256: {sha}")

    return sha256_map


def extract_sherpa(aar_path: Path, output_dir: Path, version: str) -> dict[str, str]:
    """从 sherpa-onnx AAR 提取 .so，按 ABI 打包 tar.bz2，返回 {abi: sha256}"""
    print(f"\n=== 提取 sherpa-onnx {version} ===")
    sha256_map = {}

    with tempfile.TemporaryDirectory() as tmpdir:
        tmpdir = Path(tmpdir)
        print("  解压 AAR ...")
        with zipfile.ZipFile(aar_path) as zf:
            zf.extractall(tmpdir)

        jni_dir = tmpdir / "jni"
        if not jni_dir.exists():
            print("  未找到 jni/ 目录，尝试根目录 ...")
            jni_dir = tmpdir

        for abi in ABIS:
            abi_src = jni_dir / abi
            if not abi_src.exists():
                print(f"  跳过 {abi}（AAR 中不存在）")
                continue

            so_files = list(abi_src.glob("*.so"))
            if not so_files:
                print(f"  跳过 {abi}（无 .so 文件）")
                continue

            print(f"  打包 {abi}: {[f.name for f in so_files]}")

            # 文件名与 SherpaNativeLoader.urlFor 一致
            archive_name = f"sherpa-onnx-runtime-{version}-{abi}.tar.bz2"
            archive_path = output_dir / archive_name

            with tarfile.open(archive_path, "w:bz2") as tf:
                for so_file in sorted(so_files):
                    add_file_to_tar(tf, so_file, f"{abi}/{so_file.name}")

            sha = sha256_file(archive_path)
            sha256_map[abi] = sha
            size_mb = archive_path.stat().st_size / (1024 * 1024)
            print(f"  -> {archive_name} ({size_mb:.1f} MB) SHA256: {sha}")

    return sha256_map


def extract_ijk(version: str, output_dir: Path) -> dict[str, str]:
    """从本地 ijkplayer-java/jniLibs/ 提取 .so，按 ABI 打包 tar.bz2，返回 {abi: sha256}"""
    script_dir = Path(__file__).resolve().parent
    ijk_jni_dir = script_dir / "ijkplayer-java" / "jniLibs"
    if not ijk_jni_dir.exists():
        print(f"\n=== 跳过 IJK（未找到 {ijk_jni_dir}）===")
        return {}

    print(f"\n=== 提取 IJK {version} ===")
    sha256_map = {}

    for abi in ABIS:
        abi_src = ijk_jni_dir / abi
        if not abi_src.exists():
            print(f"  跳过 {abi}（目录不存在）")
            continue

        so_files = list(abi_src.glob("*.so"))
        if not so_files:
            print(f"  跳过 {abi}（无 .so 文件）")
            continue

        print(f"  打包 {abi}: {[f.name for f in so_files]}")

        archive_name = f"ijk-libs-{version}-{abi}.tar.bz2"
        archive_path = output_dir / archive_name

        with tarfile.open(archive_path, "w:bz2") as tf:
            for so_file in sorted(so_files):
                add_file_to_tar(tf, so_file, f"{abi}/{so_file.name}")

        sha = sha256_file(archive_path)
        sha256_map[abi] = sha
        size_mb = archive_path.stat().st_size / (1024 * 1024)
        print(f"  -> {archive_name} ({size_mb:.1f} MB) SHA256: {sha}")

    return sha256_map


def main():
    parser = argparse.ArgumentParser(description="提取 VLC / sherpa-onnx 原生库并打包")
    parser.add_argument("--vlc", default="3.7.4", help="VLC 版本 (默认 3.7.4)")
    parser.add_argument("--sherpa", default="v1.13.3",
                        help="sherpa-onnx 版本 (默认 v1.13.3)")
    parser.add_argument("--output", default="output", help="输出目录 (默认 output)")
    parser.add_argument("--skip-download", action="store_true", help="跳过下载，使用已有的 AAR")
    parser.add_argument("--ijk", default="0.8.8", help="IJK 版本 (默认 0.8.8)")
    args = parser.parse_args()

    output_dir = Path(args.output).resolve()
    output_dir.mkdir(parents=True, exist_ok=True)

    all_sha256 = {}

    # --- VLC ---
    vlc_aar = output_dir / f"libvlc-all-{args.vlc}.aar"
    if not args.skip_download:
        download(VLC_MAVEN_URL.format(version=args.vlc), vlc_aar, f"VLC {args.vlc}")

    if vlc_aar.exists():
        vlc_sha = extract_vlc(vlc_aar, output_dir, args.vlc)
        all_sha256[f"vlc-libs-{args.vlc}"] = vlc_sha
    else:
        print(f"VLC AAR 不存在: {vlc_aar}")

    # --- sherpa-onnx ---
    sherpa_aar = output_dir / f"sherpa-onnx-{args.sherpa}.aar"
    if not args.skip_download:
        download(SHERPA_JITPACK_URL.format(version=args.sherpa), sherpa_aar, f"sherpa-onnx {args.sherpa}")

    if sherpa_aar.exists():
        # SherpaNativeLoader.VERSION 不带 v，但下载文件名使用 v 前缀
        sherpa_ver = args.sherpa.lstrip("vV")
        sherpa_archive_ver = f"v{sherpa_ver}"
        sherpa_sha = extract_sherpa(sherpa_aar, output_dir, sherpa_archive_ver)
        all_sha256[f"sherpa-onnx-runtime-{sherpa_archive_ver}"] = sherpa_sha
    else:
        print(f"sherpa-onnx AAR 不存在: {sherpa_aar}")

    # --- IJK ---
    ijk_sha = extract_ijk(args.ijk, output_dir)
    if ijk_sha:
        all_sha256[f"ijk-libs-{args.ijk}"] = ijk_sha

    # --- 写 SHA256 JSON ---
    sha_file = output_dir / "sha256.json"
    with open(sha_file, "w", encoding="utf-8") as f:
        json.dump(all_sha256, f, indent=2, ensure_ascii=False)
    print(f"\nSHA256 已写入: {sha_file}")

    # --- 汇总 ---
    print("\n=== 输出文件 ===")
    for p in sorted(output_dir.iterdir()):
        if p.is_file() and p.suffix in (".bz2", ".json"):
            size_mb = p.stat().st_size / (1024 * 1024)
            print(f"  {p.name} ({size_mb:.1f} MB)")

    print("\n=== SHA256 汇总（复制到 Kotlin 代码中）===")
    for lib_name, abi_map in all_sha256.items():
        print(f'  // {lib_name}')
        for abi, sha in abi_map.items():
            print(f'  "{abi}" to "{sha}",')


if __name__ == "__main__":
    main()
