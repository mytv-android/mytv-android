"""Extract a local MyTV standby logo pack from an APK. No network access."""
import argparse
from pathlib import Path
import tempfile
from zipfile import ZipFile


def export(apk: Path, destination: Path) -> int:
    if destination.exists():
        raise FileExistsError(f"{destination} already exists")
    destination.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(apk) as archive, tempfile.TemporaryDirectory(dir=destination.parent) as tmp:
        def read(name: str, limit: int) -> bytes:
            member = archive.getinfo("assets/standbylogos/" + name)
            if member.file_size > limit:
                raise ValueError("Oversized logo pack entry")
            return archive.read(member)

        index = read("index.txt", 256 * 1024)
        lines = index.decode("utf-8").splitlines()
        if not 1 <= len(lines) <= 512:
            raise ValueError("Unexpected logo count")
        pack = Path(tmp) / "standbylogos"
        pack.mkdir()
        for line in lines:
            number, url = line.split("\t", 1)
            if not url or not number.isascii() or not number.isdecimal() or int(number) > 65535:
                raise ValueError("Invalid logo entry")
            name = f"{int(number)}.png"
            data = read(name, 4 * 1024 * 1024)
            if not data.startswith(b"\x89PNG\r\n\x1a\n"):
                raise ValueError("Expected PNG")
            with (pack / name).open("xb") as image:
                image.write(data)
        (pack / "index.txt").write_bytes(index)
        pack.rename(destination)
        return len(lines)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    target = Path(__file__).resolve().parents[1] / "tv/src/main/assets/standbylogos"
    print(f"Imported {export(parser.parse_args().apk, target)} local logos")
