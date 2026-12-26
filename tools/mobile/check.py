"""Cross-platform release checks. Only standard library, never reads signing files."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import plistlib
import re
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
IDENTIFIER = "com.starreader.app"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def versions(path=ROOT / "mobile-version.xcconfig"):
    values = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        key, sep, value = line.partition("=")
        key, value = key.strip(), value.strip()
        require(sep and key not in values, "Duplicate or malformed mobile build setting")
        values[key] = value
    require(values.keys() == {"MARKETING_VERSION", "CURRENT_PROJECT_VERSION"}, "Unexpected version keys")
    name = values["MARKETING_VERSION"]
    code = values["CURRENT_PROJECT_VERSION"]
    require(re.fullmatch(r"[0-9]+\.[0-9]+(?:\.[0-9]+)?", name), "Invalid mobile version")
    require(re.fullmatch(r"[1-9][0-9]*", code) and int(code) <= 2100000000, "Invalid build number")
    return name, int(code)


def check_project():
    gradle = (ROOT / "app/build.gradle.kts").read_text("utf-8")
    project = (ROOT / "iosApp/StarReader.xcodeproj/project.pbxproj").read_text("utf-8")
    ios = ROOT / "iosApp/StarReader"
    for key in ("mobile-version.xcconfig", "MARKETING_VERSION", "CURRENT_PROJECT_VERSION", "shared/src/commonMain/kotlin"):
        require(key in gradle, f"Android does not consume {key}")
    require("mobile-version.xcconfig" in project and project.count("baseConfigurationReference = ") >= 2,
            "Xcode configurations must use the shared version")
    require("embedAndSignAppleFrameworkForXcode" in project, "Missing Kotlin framework build phase")
    require(not re.search(r"(MARKETING_VERSION|CURRENT_PROJECT_VERSION)\s*=", project),
            "Do not override a shared version in Xcode")
    for file in list(ios.glob("*.swift")) + [ROOT / "iosApp/StarReaderUITests.swift"]:
        require(file.is_file() and f"Build {file.name}" in project, f"Missing Xcode source {file.name}")
    scheme = ET.parse(ROOT / "iosApp/StarReader.xcodeproj/xcshareddata/xcschemes/StarReader.xcscheme")
    for target in scheme.iter("BuildableReference"):
        require(target.attrib["BlueprintIdentifier"] in project, "Invalid scheme target")
    info = plistlib.loads((ios / "Info.plist").read_bytes())
    require(info["CFBundleVersion"] == "$(CURRENT_PROJECT_VERSION)" and
            info["CFBundleShortVersionString"] == "$(MARKETING_VERSION)", "iOS does not consume shared version")
    require(not info.get("NSAppTransportSecurity", {}).get("NSAllowsArbitraryLoads"), "Unsafe global HTTP override")
    plistlib.loads((ios / "PrivacyInfo.xcprivacy").read_bytes())
    # Asset names have to be identical because the native adapter resolves by stem.
    originals = {p.stem for p in (ROOT / "app/src/main/res/raw").glob("*.ogg")}
    apple = {p.stem for p in (ios / "Ambience").glob("*.m4a") if p.stat().st_size}
    require(originals and originals == apple, "Cross-platform soundtrack inventory differs")
    for key in ("starlight_home", "starlight_dragon", "starlight_model", "loft_furniture"):
        require((ROOT / "app/src/main/res/drawable-nodpi" / (key + ".png")).is_file() and key + ".png" in project,
                f"Missing shared artwork {key}")
    for script in ["ReleaseTool.ps1", "release.ps1"]:
        require("mobile-version.xcconfig" in (ROOT / "tools" / script).read_text("utf-8-sig"),
                f"{script} still uses the old version source")


def check_android(folder, name, code):
    metadata = json.loads((folder / "output-metadata.json").read_text("utf-8"))
    require(metadata["applicationId"] == IDENTIFIER, "Wrong Android application")
    require(len(metadata["elements"]) == 1, "Expected a single Android artifact")
    row = metadata["elements"][0]
    require((row["versionName"], row["versionCode"]) == (name, code), "Android version mismatch")
    apk = folder / row["outputFile"]
    require(apk.resolve().parent == folder.resolve() and apk.suffix == ".apk", "Invalid APK path")
    with ZipFile(apk) as bundle:
        require({"classes.dex", "AndroidManifest.xml"} <= set(bundle.namelist()), "Bad APK")
    return hashlib.sha256(apk.read_bytes()).hexdigest()


def check_ios(info, name, code, platform=None):
    require(info.get("CFBundleIdentifier") == IDENTIFIER, "Wrong iOS identifier")
    require((info.get("CFBundleShortVersionString"), info.get("CFBundleVersion")) ==
            (name, str(code)), "iOS version mismatch")
    if platform:
        require(info.get("DTPlatformName") == platform, f"Expected {platform}")
    require(info.get("CFBundleExecutable") == "StarReader", "Missing iOS executable name")


def check_ipa(ipa, name, code):
    with ZipFile(ipa) as bundle:
        root = "Payload/StarReader.app/"
        require(root + "StarReader" in bundle.namelist(), "Missing iOS executable")
        check_ios(plistlib.loads(bundle.read(root + "Info.plist")), name, code, "iphoneos")
        require(bundle.getinfo(root + "StarReader").external_attr >> 16 & 0o111,
                "IPA executable lost its executable permission")
        require(not any(p.endswith((".mobileprovision", ".p12", ".p8", ".jks", ".key", ".local.properties")) or
                        not p.startswith("Payload/") or ".." in p.split("/") for p in bundle.namelist()),
                "Unexpected private or out-of-package file in unsigned IPA")
        require(bundle.testzip() is None, "Damaged IPA")
    return hashlib.sha256(ipa.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--android", type=Path)
    parser.add_argument("--ios", action="append", default=[], type=Path)
    parser.add_argument("--ipa", type=Path)
    parser.add_argument("--receipt", type=Path)
    parser.add_argument("--name", action="store_true")
    args = parser.parse_args()
    name, code = versions()
    if args.name:
        print(name)
        return
    check_project()
    receipt = dict(versionName=name, versionCode=code, revision=os.environ.get("GITHUB_SHA", "local"))
    if args.android:
        receipt["androidDebugSHA256"] = check_android(args.android, name, code)
    platforms = []
    for file in args.ios:
        info = plistlib.loads(file.read_bytes())
        platform = "iphoneos" if file.name == "DeviceInfo.plist" else "iphonesimulator"
        check_ios(info, name, code, platform)
        platforms.append(platform)
    if args.ipa:
        receipt["unsignedIpaSHA256"] = check_ipa(args.ipa, name, code)
    if args.receipt:
        require(args.android and args.ipa and set(platforms) == {"iphonesimulator", "iphoneos"},
                "A paired receipt needs the Android, simulator and iPhone builds")
        args.receipt.write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(f"StarReader v{name} ({code}) checks passed")


if __name__ == "__main__":
    main()
