"""Select a usable, available iPhone, not a hardcoded UDID or iPad-only runtime."""
import json
import re
import sys


def select(payload):
    choices = []
    for platform, devices in payload["devices"].items():
        match = re.search(r"\.iOS-(\d+)-(\d+)(?:-(\d+))?$", platform)
        if not match or int(match[1]) < 16:
            continue
        version = tuple(int(v or 0) for v in match.groups())
        for device in devices:
            if device.get("isAvailable") and device["name"].startswith("iPhone"):
                choices.append((version, device["state"] == "Booted", device["name"], device["udid"]))
    if not choices:
        raise SystemExit("No iPhone simulator with iOS 16+ is installed for this Xcode")
    return max(choices)[-1]


if __name__ == "__main__":
    print(select(json.load(sys.stdin)))
