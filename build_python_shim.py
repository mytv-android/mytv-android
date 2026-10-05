#!/usr/bin/env python3
"""
生成 Python 运行时所需的 SONAME 垫片（shim），写入 tv/src/main/assets/python/。

背景：Chaquopy 预编译的 libpython3.11.so 没有 DT_SONAME，且它位于运行时下载目录
（不是 APK 的 lib 目录），bionic 因此无法把 lib-dynload 扩展模块的
DT_NEEDED("libpython3.11.so") 解析到它——扩展模块 dlopen 失败
（Android 12 实测：library "libpython3.11.so" not found）。

垫片是一个真实链接器产出的极小 .so（无代码），带 SONAME=libpython3.11.so 和一条
指向真正 libpython 的 DT_NEEDED。应用在初始化前把 NEEDED 中的占位路径改写为运行时
真实路径并 System.load 它：扩展模块按 SONAME 命中垫片，Python C API 符号沿
"垫片 → libpython" 的依赖闭包解析（已在 Android 12 x86 模拟器实测全部扩展可加载）。

用法:
  python build_python_shim.py [--ndk DIR] [--output DIR]

需要 NDK（默认从 ANDROID_HOME/ANDROID_SDK_ROOT 或 Windows 默认路径下找最新版本）。
重跑本脚本仅在需要更换占位符长度或目标 API 时才有必要；产物已提交到 assets。
"""

import argparse
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

# 占位路径：应用会在运行时按标记整串替换为 <abiDir>/lib/libpython3.11.so
PLACEHOLDER_MARKER = "MYTV_PY_SHIM/"
PLACEHOLDER_PAD = 180
PLACEHOLDER_TAIL = "/libpython3.11.so"
PLACEHOLDER_PATH = PLACEHOLDER_MARKER + "X" * PLACEHOLDER_PAD + PLACEHOLDER_TAIL

ABI_TARGETS = {
    "armeabi-v7a": "armv7a-linux-androideabi",
    "arm64-v8a": "aarch64-linux-android",
    "x86": "i686-linux-android",
    "x86_64": "x86_64-linux-android",
}
MIN_API = "24"  # Python 服务要求 Android 7.0+

DEFAULT_NDK_DIRS = [
    os.path.expanduser("~/AppData/Local/Android/Sdk/ndk"),
    os.path.expanduser("~/Library/Android/sdk/ndk"),
    os.path.expanduser("~/Android/Sdk/ndk"),
]


def find_ndk(explicit: str | None) -> Path:
    if explicit:
        return Path(explicit)
    for env in ("ANDROID_NDK_HOME",):
        if os.environ.get(env):
            return Path(os.environ[env])
    for sdk_env in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(sdk_env):
            root = Path(os.environ[sdk_env]) / "ndk"
            if root.is_dir():
                versions = sorted(root.iterdir(), key=lambda p: p.name)
                if versions:
                    return versions[-1]
            return Path(os.environ[sdk_env])  # NDK 目录本身
    for base in DEFAULT_NDK_DIRS:
        root = Path(base)
        if root.is_dir():
            versions = sorted(root.iterdir(), key=lambda p: p.name)
            if versions:
                return versions[-1]
    raise SystemExit("未找到 NDK：请设置 ANDROID_NDK_HOME 或用 --ndk 指定")


def toolchain_bin(ndk: Path) -> Path:
    host = "windows-x86_64" if os.name == "nt" else (
        "darwin-x86_64" if sys.platform == "darwin" else "linux-x86_64"
    )
    bin_dir = ndk / "toolchains" / "llvm" / "prebuilt" / host / "bin"
    if not bin_dir.is_dir():
        raise SystemExit(f"NDK 工具链不存在: {bin_dir}")
    return bin_dir


def build_one(clang: Path, abi: str, target: str, work: Path) -> bytes:
    src = work / f"empty-{abi}.c"
    src.write_text("int mytv_python_shim_placeholder;\n", encoding="utf-8")

    # 1) 无 SONAME 的占位库，放在占位路径上（链接器会把传入的路径原样记入 NEEDED）
    placeholder_dir = work / PLACEHOLDER_MARKER.strip("/") / ("X" * PLACEHOLDER_PAD)
    placeholder_dir.mkdir(parents=True, exist_ok=True)
    placeholder_so = placeholder_dir / "libpython3.11.so"
    placeholder_rel = f"{PLACEHOLDER_MARKER}{'X' * PLACEHOLDER_PAD}{PLACEHOLDER_TAIL}"

    # 2) 垫片本体：SONAME 与占位 NEEDED
    shim = work / f"shim-{abi}.so"
    common = ["-fPIC", "-shared", "-nostdlib"]
    subprocess.run(
        [str(clang), f"--target={target}{MIN_API}", *common, "-o", str(placeholder_so), str(src)],
        check=True, cwd=work,
    )
    subprocess.run(
        [
            str(clang), f"--target={target}{MIN_API}", *common,
            f"-Wl,-soname,libpython3.11.so", "-o", str(shim), str(src), placeholder_rel,
        ],
        check=True, cwd=work,
    )
    data = shim.read_bytes()
    if PLACEHOLDER_MARKER.encode() not in data:
        raise SystemExit(f"{abi}: 垫片中未找到占位标记，链接器可能改写了路径")
    return data


def main():
    parser = argparse.ArgumentParser(description="生成 Python 运行时 SONAME 垫片")
    parser.add_argument("--ndk", default=None, help="NDK 目录（默认自动探测）")
    parser.add_argument(
        "--output",
        default=str(Path(__file__).resolve().parent / "tv" / "src" / "main" / "assets" / "python"),
        help="输出目录（默认 tv/src/main/assets/python）",
    )
    args = parser.parse_args()

    ndk = find_ndk(args.ndk)
    clang = toolchain_bin(ndk) / ("clang.exe" if os.name == "nt" else "clang")
    print(f"NDK: {ndk}")

    out_dir = Path(args.output).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        for abi, target in ABI_TARGETS.items():
            data = build_one(clang, abi, target, work)
            target_file = out_dir / f"shim-{abi}.so"
            target_file.write_bytes(data)
            print(f"  {target_file.name}: {len(data)} bytes")

    print(f"垫片占位长度: {len(PLACEHOLDER_PATH)}（应用运行时替换为真实路径）")


if __name__ == "__main__":
    main()
