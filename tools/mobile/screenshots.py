"""Collect only explicitly named UI-test screenshots from Xcode's xcresult export."""
from pathlib import Path
import json
import shutil
import struct
import subprocess
import sys

SCREENS = ("shelf", "discover", "circle", "stats", "profile", "workshop")


def attachments(node):
    if isinstance(node, dict):
        if "exportedFileName" in node:
            yield node
        else:
            for child in node.values():
                yield from attachments(child)
    if isinstance(node, list):
        for child in node:
            yield from attachments(child)


def collect(folder, output):
    raw = (folder / "attachments").resolve(strict=True)
    index = json.loads((raw / "manifest.json").read_text("utf-8"))
    found = set()
    for row in attachments(index):
        name = row.get("suggestedHumanReadableName") or row.get("name") or ""
        key = next((tag for tag in SCREENS if f"screen-{tag}" in name.lower()), None)
        if key is None:
            continue
        path = (raw / row["exportedFileName"]).resolve(strict=True)
        if path.parent != raw or not path.is_file():
            raise ValueError("Unexpected attachment path")
        dest = output / f"{key}.png"
        with path.open("rb") as f:
            png = f.read(8) == b"\x89PNG\r\n\x1a\n"
        if png:
            shutil.copyfile(path, dest)
        else:
            subprocess.run(["sips", "-s", "format", "png", str(path), "--out", str(dest)], check=True)
        with dest.open("rb") as f:
            header = f.read(24)
        width, height = struct.unpack(">II", header[16:24])
        if width < 640 or height < width or dest.stat().st_size < 10000:
            raise ValueError(f"Invalid simulator screenshot {key} ({width}x{height})")
        print(f"iPhone {key}: {width}x{height}")
        found.add(key)
    if set(SCREENS) != found:
        raise SystemExit("Missing iPhone screenshots: " + ", ".join(sorted(set(SCREENS) - found)))


if __name__ == "__main__":
    collect(Path(sys.argv[1]), Path(sys.argv[2]))
