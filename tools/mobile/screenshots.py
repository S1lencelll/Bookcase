"""Collect only explicitly named UI-test screenshots from Xcode's xcresult export."""
from pathlib import Path
import json
import os
import shutil
import subprocess
import sys

from check import versions
from phone_gallery import SCREENS, gallery, validate_image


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
    diagnostics = 0
    for row in attachments(index):
        name = row.get("suggestedHumanReadableName") or row.get("name") or ""
        key = next((tag for tag in SCREENS if f"screen-{tag}" in name.lower()), None)
        if "diagnostic-current" in name.lower() and diagnostics < 2:
            diagnostics += 1
            key = f"diagnostic-{diagnostics}"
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
        width, height = validate_image(dest)
        print(f"iPhone {key}: {width}x{height}")
        if key in SCREENS:
            found.add(key)
    if set(SCREENS) != found:
        raise SystemExit("Missing iPhone screenshots: " + ", ".join(sorted(set(SCREENS) - found)))


if __name__ == "__main__":
    target = Path(sys.argv[2])
    collect(Path(sys.argv[1]), target)
    gallery(target, *versions(), os.environ.get("GITHUB_SHA", "本地构建"))
