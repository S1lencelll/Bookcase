"""Smoke-test the installed StarReader build on an unlocked Android device. Usage: python tools/test_discover_tabs.py [adb-path]"""
import re
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET

PACKAGE = "com.starreader.app"
TABS = ("小说", "漫画", "动漫")
NAV = ("书架","发现","书圈","阅历","我的")
TEMP = "/data/local/tmp/starreader-" + uuid.uuid4().hex + ".xml"


def shell(*args):
    adb = sys.argv[1] if len(sys.argv) > 1 else "adb"
    return subprocess.check_output([adb, "shell", *args], timeout=20).decode("utf8").strip()


def controls(pid):
    shell("uiautomator", "dump", TEMP)
    root = ET.fromstring(shell("cat", TEMP))
    if shell("pidof", PACKAGE) != pid:
        raise RuntimeError("StarReader restarted during navigation")
    result = {}
    for element in root.iter("node"):
        if element.get("package") != PACKAGE:
            continue
        name = element.get("text") or element.get("content-desc")
        if name.startswith("OPDS"): name="OPDS"
        if name not in (*TABS, *NAV, "OPDS", "轻小说文库 · 简体中文","简体","原文","追番","外观主题"):
            continue
        x, y, right, bottom = map(int, re.findall(r"\d+", element.get("bounds")))
        point = ((x + right) // 2, (y + bottom) // 2)
        if name not in result or (point[1] > result[name][1]) == (name in NAV):
            result[name] = point
    return result


def run():
    shell("am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
    time.sleep(1)
    pid = shell("pidof", PACKAGE)
    buttons = controls(pid)
    for name in ("发现", "漫画", "动漫", "小说", "OPDS", "书圈", "阅历", "我的", "书架"):
        if name not in buttons:
            raise RuntimeError(f"Missing {name}, check device lock or a blocking dialog")
        shell("input", "tap", *map(str, buttons[name]))
        time.sleep(1)
        buttons = controls(pid)
        if name in ("发现",*TABS) and not set(TABS).issubset(buttons):
            raise RuntimeError(f"Missing discovery tabs after {name}")
        if name=="OPDS" and "轻小说文库 · 简体中文" not in buttons:
            raise RuntimeError("Missing simplified Chinese catalog")
        if name == "书架" and "OPDS" in buttons:
            raise RuntimeError("Still on discovery page")
        print("PASS", name, pid, flush=True)


if __name__ == "__main__":
    try:
        run()
    finally:
        shell("rm", "-f", TEMP)
