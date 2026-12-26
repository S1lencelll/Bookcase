"""Offline paired-release fixtures. Every mutation uses a fake server or a temporary local git repo."""
import base64
import hashlib
import io
import json
import plistlib
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile, ZipInfo

import release_mobile as mobile


REPO = "example/reader"
REV = "b" * 40
VERSION = "2.6.1"
CODE = 78
VERSION_TEXT = f"MARKETING_VERSION = {VERSION}\nCURRENT_PROJECT_VERSION = {CODE}\n"


def sample_ipa(platform="iphoneos", version=VERSION):
    output = io.BytesIO()
    with ZipFile(output, "w") as ipa:
        exe = ZipInfo("Payload/StarReader.app/StarReader")
        exe.external_attr = 0o100755 << 16
        ipa.writestr(exe, b"fixture")
        ipa.writestr("Payload/StarReader.app/Info.plist", plistlib.dumps(dict(
            CFBundleIdentifier="com.starreader.app", CFBundleVersion=str(CODE),
            CFBundleShortVersionString=version, DTPlatformName=platform,
            CFBundleExecutable="StarReader"), fmt=plistlib.FMT_BINARY))
    return output.getvalue()


class MockGitHub(mobile.Github):
    def __init__(self):
        super().__init__(REPO, "test-token")
        self.head = REV
        self.tag = None
        self.row = None
        self.records = []
        self.ipa = sample_ipa()
        self.receipt = dict(versionName=VERSION, versionCode=CODE, revision=REV,
                            unsignedIpaSHA256=hashlib.sha256(self.ipa).hexdigest(), androidDebugSHA256="9"*64)
        self.run = dict(head_sha=REV, head_branch="main", event="push", head_repository=dict(full_name=REPO),
                        path=".github/workflows/mobile.yml", id=7, status="completed", conclusion="success")
        self.artifacts = [dict(name="mobile-receipt-" + REV, expired=False), dict(name="ios-" + REV, expired=False)]
        self.fail_once = False

    def main(self):
        return self.head

    def get(self, path, **query):
        if path == "/contents/mobile-version.xcconfig":
            return dict(content=base64.b64encode(VERSION_TEXT.encode()).decode())
        if path == "/actions/workflows/mobile.yml":
            return {"state": "active"}
        if path == "/actions/workflows/mobile.yml/runs":
            return dict(workflow_runs=[self.run])
        if path == "/actions/runs/7":
            return self.run
        if path == "/actions/runs/7/jobs":
            return dict(jobs=[dict(name=v, status="completed", conclusion="success") for v in mobile.JOB_NAMES.values()])
        if path == "/actions/runs/7/artifacts":
            return dict(artifacts=self.artifacts)
        if path == "/releases":
            return [self.row] if self.row else []
        if path.startswith("/git/ref/tags/") and self.tag:
            return dict(object=dict(sha=self.tag))
        if path == "/releases/1" or path.startswith("/releases/tags/") and self.row and not self.row["draft"]:
            return self.row
        raise mobile.ApiError(404, "mock")

    def request(self, url, method="GET", payload=None, file=None, **kwargs):
        self.records.append((method, file.name if file else "release"))
        if method == "POST" and url == self.api + "/releases":
            assert payload["draft"] and not self.row
            self.row = dict(payload, id=1, assets=[])
            return self.row
        if method == "POST" and url.startswith(self.upload + "/releases/1/assets?name="):
            assert self.row["draft"]
            if self.fail_once and len(self.row["assets"]) == 1:
                self.fail_once = False
                raise mobile.ApiError(500, "mock")
            asset = dict(name=file.name, state="uploaded", size=file.stat().st_size,
                         digest="sha256:" + mobile.sha256(file))
            self.row["assets"].append(asset)
            return asset
        if method == "PATCH" and url == self.api + "/releases/1":
            assert payload == {"draft": False} and len(self.row["assets"]) == 3
            self.row.update(payload)
            self.tag = self.row["target_commitish"]
            return self.row
        raise AssertionError("unexpected request")

    def artifact(self, row, path, limit):
        with ZipFile(path, "w") as artifact:
            if row["name"].startswith("mobile-receipt-"):
                artifact.writestr("mobile-receipt.json", json.dumps(self.receipt))
            else:
                artifact.writestr("../unrelated.txt", b"ignored")
                artifact.writestr("StarReader-unsigned.ipa", self.ipa)


class PairTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.directory = self.root / "releases"
        self.directory.mkdir()
        self.gh = MockGitHub()
        fake = patch.object(mobile, "ROOT", self.root)
        fake.start()
        self.addCleanup(fake.stop)
        self.apk = self.directory / f"StarReader-v{VERSION}.apk"
        self.apk.write_bytes(b"fixture")
        self.meta = self.directory / "version.json"
        self.state = dict(commit=REV, code=CODE, version=VERSION, repo=REPO, base="a"*40, apk=mobile.sha256(self.apk))
        mobile.atomic_json(self.meta, dict(versionName=VERSION, versionCode=CODE, sha256=self.state["apk"],
                           apkSizeBytes=self.apk.stat().st_size, releaseNotes="测试\n说明",
                           apkUrl=f"{self.gh.web}/releases/download/v{VERSION}/{self.apk.name}"))

    def download(self):
        return mobile.download(self.gh, mobile.snapshot(self.gh), self.directory, VERSION, CODE)

    def publish(self):
        mobile.publish(self.gh, self.state, self.apk, self.download(), self.meta, self.gh.receipt["unsignedIpaSHA256"])

    def test_happy_path_and_idempotent_retry(self):
        self.publish()
        self.assertTrue(self.state["published"])
        self.assertEqual(self.gh.tag, REV)
        self.assertFalse((self.directory / "unrelated.txt").exists())
        self.assertEqual(self.gh.records[-1][0], "PATCH")
        self.publish()
        self.assertEqual(len(self.gh.records), 5)

    def test_partial_upload_never_goes_public_until_retry(self):
        self.gh.fail_once = True
        with self.assertRaises(mobile.ApiError):
            self.publish()
        self.assertTrue(self.gh.row["draft"])
        self.assertIsNone(self.gh.tag)
        self.state = mobile.read_state(self.gh, VERSION)
        self.publish()
        self.assertEqual(self.gh.records.count(("POST", self.apk.name)), 1)
        self.assertFalse(self.gh.row["draft"])

    def test_remote_digest_mismatch_does_not_overwrite(self):
        self.gh.fail_once = True
        with self.assertRaises(mobile.ApiError):
            self.publish()
        self.gh.row["assets"][0]["digest"] = "sha256:" + "0"*64
        with self.assertRaises(ValueError):
            self.publish()
        self.assertTrue(self.gh.row["draft"])
        self.assertEqual(len(self.gh.records), 3)

    def test_bad_tag_and_head(self):
        self.gh.tag = "c"*40
        with self.assertRaises(ValueError):
            self.publish()
        self.gh.tag = None
        self.gh.head = "d"*40
        with self.assertRaises(ValueError):
            mobile.publish(self.gh, self.state, self.apk, self.apk, self.meta, "0"*64)
        self.assertFalse(self.gh.records)

    def test_damaged_receipts_and_stale_builds(self):
        original = self.gh.receipt.copy()
        for key, value in (("versionName", "2.5.0"), ("versionCode", CODE-1), ("revision", "f"*40),
                           ("unsignedIpaSHA256", "a"*64), ("androidDebugSHA256", "")):
            with self.subTest(field=key), self.assertRaises(ValueError):
                self.gh.receipt = {**original, key: value}
                self.publish()
        self.assertFalse(self.gh.records)

    def test_expired_failed_or_untrusted(self):
        self.gh.artifacts[0]["expired"] = True
        self.assertFalse(mobile.snapshot(self.gh)["ready"])
        self.gh.artifacts[0]["expired"] = False
        self.gh.run["conclusion"] = "failure"
        with self.assertRaises(ValueError):
            mobile.wait_for_ci(self.gh, REV, timeout=2)
        self.gh.run["conclusion"] = "success"
        self.gh.run["event"] = "pull_request"
        self.assertFalse(mobile.snapshot(self.gh)["ready"])
        with self.assertRaises(ValueError):
            mobile.snapshot(self.gh, REV, 7)

    def test_rejects_simulator_and_wrong_binary_version(self):
        existing = self.download()
        previous = mobile.sha256(existing)
        for ipa in (sample_ipa("iphonesimulator"), sample_ipa(version="1.0.0")):
            self.gh.ipa = ipa
            self.gh.receipt["unsignedIpaSHA256"] = hashlib.sha256(ipa).hexdigest()
            with self.assertRaises(ValueError):
                self.publish()
            self.assertEqual(mobile.sha256(existing), previous)
        self.assertFalse(self.gh.records)

    def test_local_repo_only_commits_version_and_retries_push(self):
        (self.root / "app").mkdir()
        version_file = self.root / mobile.VERSION_FILE
        version_file.write_text("MARKETING_VERSION = 2.6.0\nCURRENT_PROJECT_VERSION = 77\n", "utf-8")
        (self.root / "private.txt").write_text("untracked", "utf-8")
        git = mobile.git
        git("init", "-b", "main")
        git("config", "core.autocrlf", "false")
        git("remote", "add", "origin", self.gh.web + ".git")
        git("add", "--", mobile.VERSION_FILE)
        git("-c", "user.email=fixture@example.invalid", "-c", "user.name=fixture", "commit", "-m", "base")
        base = git("rev-parse", "HEAD")
        self.gh.head = base
        with patch.object(mobile, "check_project"), patch.object(mobile, "versions", lambda: ("2.6.0", 77)):
            self.assertEqual(mobile.check_start(self.gh, VERSION, False), base)
            with self.assertRaises(ValueError):
                mobile.check_start(self.gh, "2.6.0", False)
            with self.assertRaises(ValueError):
                mobile.check_start(self.gh, VERSION, True)
            (self.root / "app" / "dirty").write_text("pending")
            with self.assertRaises(ValueError):
                mobile.check_start(self.gh, VERSION, False)
            (self.root / "app" / "dirty").unlink()
        version_file.write_text(VERSION_TEXT, "utf-8")
        pushes = []

        def isolated_git(*args):
            if args[0] == "push":
                self.assertEqual(args, ("push", "--no-follow-tags", "origin", git("rev-parse", "HEAD") + ":refs/heads/main"))
                pushes.append(args)
                if len(pushes) == 1:
                    raise ValueError("mock interruption")
                self.gh.head = git("rev-parse", "HEAD")
                return ""
            return git(*args)

        with patch.object(mobile, "git", isolated_git), patch.object(mobile, "check_project"), \
                patch.object(mobile, "versions", lambda: (VERSION, CODE)):
            with self.assertRaisesRegex(ValueError, "mock interruption"):
                mobile.prepare_revision(self.gh, VERSION, CODE, self.apk, base, False)
            self.assertEqual(mobile.check_start(self.gh, VERSION, True), base)
            state = mobile.prepare_revision(self.gh, VERSION, CODE, self.apk, base, True)
        self.assertEqual(state["commit"], self.gh.head)
        self.assertEqual(git("ls-files"), mobile.VERSION_FILE)
        self.assertEqual(git("rev-list", "--count", "HEAD"), "2")
        self.assertEqual(len(pushes), 2)


if __name__ == "__main__":
    unittest.main()
