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

import boot_simulator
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

    def test_queue_is_not_counted_as_apple_build_time(self):
        job = dict(status="queued", created_at="2026-05-01T10:00:00Z", started_at="2026-05-01T10:00:00Z",
                   steps=[], completed_at=None)
        self.assertNotIn("macRun", mobile.apple_times(job))
        job.update(status="completed", completed_at="2026-05-01T10:35:21Z",
                   steps=[dict(started_at="2026-05-01T10:08:21Z")])
        self.assertEqual(mobile.apple_times(job), {"macWait": 501, "macRun": 1620})
        self.assertEqual(mobile.apple_times({"status": "skipped", "steps": None}), {})
        job.update(steps=None, runner_id=0, conclusion="cancelled")
        self.assertEqual(mobile.apple_times(job), {"macUnassigned": True, "macWait": 2121})

    def test_split_mac_jobs_do_not_unlock_download_until_both_pass(self):
        jobs = [dict(name=mobile.JOB_NAMES[key], status="completed", conclusion="success")
                for key in ("android", "paired")]
        sim = dict(name=mobile.IOS_PARTS["simulator"], status="completed", conclusion="success",
                   steps=[{"name": "iPhone simulator screenshots", "conclusion": "success"}])
        device = dict(name=mobile.IOS_PARTS["device"], status="in_progress", conclusion=None,
                      steps=[{"name": "Compile and verify the iPhone arm64 package", "status": "in_progress"}])
        self.gh.artifacts.append(dict(name="iphone-screens-" + REV, expired=False))
        original = self.gh.get

        def get(path, **query):
            return {"jobs": jobs} if path.endswith("/jobs") else original(path, **query)

        with patch.object(self.gh, "get", get):
            jobs.append(sim)
            partial = mobile.snapshot(self.gh)
            self.assertTrue(partial["hasScreens"])
            self.assertFalse(partial["ready"])
            self.assertEqual(partial["ios"], "waiting")
            jobs.append(device)
            running = mobile.snapshot(self.gh)
            self.assertTrue(running["hasScreens"])
            self.assertFalse(running["ready"])
            self.assertEqual(running["iosFocus"], "device")
            self.assertEqual(running["iosStep"], "编译并校验真机包")
            self.assertEqual(running["iosParts"]["simulator"]["ios"], "success")
            device.update(status="completed", conclusion="success", steps=[])
            self.assertTrue(mobile.snapshot(self.gh)["ready"])
            jobs.remove(sim)
            self.assertFalse(mobile.snapshot(self.gh)["ready"])

    def test_device_failure_is_visible_during_simulator_test(self):
        sim = dict(status="in_progress", conclusion=None, steps=[])
        device = dict(status="completed", conclusion="failure",
                      steps=[{"name": "Compile and verify the iPhone arm64 package", "conclusion": "failure"}])
        state = mobile.apple_summary({mobile.IOS_PARTS["simulator"]: sim, mobile.IOS_PARTS["device"]: device})
        self.assertEqual(state["iosFocus"], "device")
        self.assertEqual(state["ios"], "failure")
        self.assertIn("真机包", state["iosFailure"])

    def test_apple_job_phase_is_reported(self):
        job = dict(name=mobile.JOB_NAMES["ios"], status="in_progress", conclusion=None,
                   steps=[{"name": "Compile and verify the iPhone arm64 package", "status": "in_progress"}])
        original = self.gh.get

        def get(path, **query):
            if path.endswith("/jobs"):
                return {"jobs": [job]}
            return original(path, **query)

        with patch.object(self.gh, "get", get):
            result = mobile.snapshot(self.gh)
        self.assertEqual(result["iosStep"], "编译并校验真机包")
        self.assertFalse(result["ready"])

    def test_boot_timeout_explains_failure_with_elapsed_time(self):
        self.gh.run.update(conclusion="failure")
        job = dict(name=mobile.JOB_NAMES["ios"], status="completed", conclusion="failure",
                   created_at="2026-05-01T13:00:00Z", completed_at="2026-05-01T13:26:00Z",
                   steps=[dict(name="Set up job", started_at="2026-05-01T13:00:05Z", conclusion="success"),
                          dict(name="Boot the iPhone simulator", started_at="2026-05-01T13:13:45Z",
                               completed_at="2026-05-01T13:25:45Z", conclusion="failure")])
        original = self.gh.get

        def get(path, **query):
            if path.endswith("/jobs"):
                return {"jobs": [job]}
            return original(path, **query)

        with patch.object(self.gh, "get", get):
            result = mobile.snapshot(self.gh)
            self.assertEqual((result["macWait"], result["macRun"], result["iosStepSeconds"]), (5, 1555, 720))
            self.assertIn("启动失败", result["iosFailure"])
            self.assertFalse(result["ready"])
            with self.assertRaisesRegex(ValueError, "模拟器启动失败"):
                mobile.wait_for_ci(self.gh, REV, timeout=2)
            self.assertFalse(self.gh.records)

    def test_simulator_reports_migration_failure_despite_success_exit(self):
        boot_simulator.check_result(0, ["Status=4294967295, isTerminal=YES, Elapsed=01:40.", "Finished"])
        boot_simulator.check_result(0, ["Device already booted, nothing to do."])
        with self.assertRaisesRegex(boot_simulator.BootFailure, "Data Migration Failed"):
            boot_simulator.check_result(0, ["Status=3, isTerminal=YES, Elapsed=03:40.", "Data Migration Failed"])
        with self.assertRaises(boot_simulator.BootFailure):
            boot_simulator.check_result(1, ["Finished"])

    def test_hung_boot_process_is_terminated(self):
        with patch.object(boot_simulator.subprocess, "Popen") as start:
            proc = start.return_value.__enter__.return_value
            proc.poll.return_value = None
            with self.assertRaises(boot_simulator.subprocess.TimeoutExpired):
                boot_simulator.wait_until_ready("the-phone", 0)
            proc.kill.assert_called_once_with()

    @patch("builtins.print")
    def test_hosted_boot_retries_only_the_selected_device(self, _log):
        timeout = boot_simulator.subprocess.TimeoutExpired("simctl", 420)
        with patch.object(boot_simulator, "wait_until_ready", side_effect=[timeout, None]) as wait, \
                patch.object(boot_simulator.subprocess, "run") as stop:
            boot_simulator.boot("the-phone", hosted=True)
            self.assertEqual([args.args for args in wait.call_args_list], [("the-phone", 420), ("the-phone", 300)])
            stop.assert_called_once_with(["xcrun", "simctl", "shutdown", "the-phone"], timeout=30, check=False)

    @patch("builtins.print")
    def test_boot_fails_closed_without_restarting_a_developer_device(self, _log):
        for hosted in (True, False):
            error = boot_simulator.BootFailure("simctl exited 1")
            with patch.object(boot_simulator, "wait_until_ready", side_effect=error) as wait, \
                    patch.object(boot_simulator.subprocess, "run") as stop, self.assertRaises(SystemExit):
                boot_simulator.boot("the-phone", hosted=hosted)
            self.assertEqual(wait.call_count, 2 if hosted else 1)
            self.assertEqual(stop.call_count, 1 if hosted else 0)

    def test_gallery_only_uses_six_validated_pngs_and_local_html(self):
        sample = (Path(__file__).resolve().parents[2] / "docs/screens/shelf.png").read_bytes()
        self.gh.artifacts.append(dict(name="iphone-screens-" + REV, expired=False))
        status = mobile.snapshot(self.gh)
        self.assertTrue(status["hasScreens"])
        pictures = {key + ".png": sample for key in mobile.SCREENS}

        def write_images(row, path, limit):
            with ZipFile(path, "w") as archive:
                for name, data in pictures.items():
                    archive.writestr(name, data)
                archive.writestr("../rogue.html", "unsafe")
                archive.writestr("index.html", "<script>unsafe</script>")

        self.gh.artifact = write_images
        page = mobile.preview(self.gh, status, self.directory)
        text = page.read_text(encoding="utf-8")
        self.assertEqual(6, text.count("<img "))
        self.assertIn(REV[:8], text)
        self.assertNotIn("unsafe</script>", text)
        self.assertNotIn(self.gh.token, text)
        self.assertEqual(set(pictures) | {"index.html"}, {p.name for p in page.parent.iterdir()})
        self.assertFalse((self.directory / "rogue.html").exists())
        for failure in [sample[:-20], b"not a png", None]:
            if failure is None:
                del pictures["shelf.png"]
            else:
                pictures["shelf.png"] = failure
            with self.assertRaises(ValueError):
                mobile.preview(self.gh, status, self.directory)
            self.assertEqual((page.parent / "shelf.png").read_bytes(), sample)
        self.gh.artifacts[-1]["expired"] = True
        self.assertFalse(mobile.snapshot(self.gh)["hasScreens"])

    def test_preview_ready_before_device_build(self):
        self.gh.artifacts.append(dict(name="iphone-screens-" + REV, expired=False))
        self.gh.run.update(status="in_progress", conclusion=None)
        origin = self.gh.get

        def with_screens(path, **query):
            if path.endswith("/jobs"):
                return dict(jobs=[dict(name=mobile.JOB_NAMES["ios"], status="in_progress", conclusion=None,
                                        steps=[dict(name="iPhone simulator screenshots", conclusion="success")])])
            return origin(path, **query)

        self.gh.get = with_screens
        result = mobile.snapshot(self.gh)
        self.assertTrue(result["hasScreens"])
        self.assertFalse(result["ready"])

    def test_headers_are_removed_for_redirects(self):
        history = []

        class FakeConnection:
            def __init__(self, host, timeout):
                self.host = host
                self.status = 200 if history else 302
                self.stream = io.BytesIO(b"ok")

            def request(self, method, path, body, headers):
                history.append((self.host, dict(headers)))

            def getresponse(self):
                return self

            def __enter__(self):
                return self

            def __exit__(self, *args):
                self.close()

            def getheader(self, name, default):
                return {"Content-Length": "2", "Location": "https://store.invalid/signed-url"}.get(name, default)

            def read(self, length):
                return self.stream.read(length)

            def close(self):
                pass

        gh = mobile.Github(REPO, "example-only")
        with patch.object(mobile, "secure_connection", FakeConnection):
            gh.artifact(dict(id=1, expired=False, size_in_bytes=2, digest="sha256:" + hashlib.sha256(b"ok").hexdigest()),
                        self.directory / "response", 3)
        self.assertEqual(history[0][0], "api.github.com")
        self.assertIn("Authorization", history[0][1])
        self.assertEqual(history[1][0], "store.invalid")
        self.assertNotIn("Authorization", history[1][1])
        with self.assertRaises(ValueError):
            gh.transfer("https://example.invalid/repo", "GET", None, None, 3, None)
        with self.assertRaisesRegex(ValueError, "令牌格式"):
            mobile.Github(REPO, "bad-token\ninvalid")

    def test_unexpected_attachments_and_different_release_body_stop_retry(self):
        self.gh.fail_once = True
        with self.assertRaises(mobile.ApiError):
            self.publish()
        before = len(self.gh.records)
        self.gh.row["assets"].append(dict(name="other.zip"))
        with self.assertRaisesRegex(ValueError, "其他附件"):
            self.publish()
        self.gh.row["assets"].pop()
        self.gh.row["body"] = "Edited release"
        with self.assertRaisesRegex(ValueError, "发布说明"):
            self.publish()
        self.assertEqual(before, len(self.gh.records))
        self.assertTrue(self.gh.row["draft"])

    def test_mismatched_update_manifest(self):
        original = json.loads(self.meta.read_bytes())
        for key, value in (("versionCode", 99), ("versionName", "99.0"), ("sha256", "f"*64),
                           ("apkSizeBytes", 0), ("apkUrl", "https://other.invalid/test.apk")):
            mobile.atomic_json(self.meta, {**original, key: value})
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.publish()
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
