"""StarReader paired releases. Input JSON comes from a private pipe, never argv."""
from __future__ import annotations

import base64
import contextlib
from datetime import datetime, timezone
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
from urllib.parse import quote, urlencode, urljoin, urlsplit
from urllib.request import getproxies, proxy_bypass
from zipfile import ZipFile, BadZipFile

sys.path.insert(0, str(Path(__file__).resolve().parent))
from phone_gallery import SCREENS, gallery
from check import ROOT, versions, check_ipa, check_project, require

VERSION_FILE = "mobile-version.xcconfig"
MIB = 1024 * 1024
SHA = re.compile("[0-9a-f]{40}")
CLEAN_PATHS = ("app", "shared", "iosApp", ".github", "tools/mobile", "gradle",
               "gradlew", "gradlew.bat", "gradle.properties", "build.gradle.kts", "settings.gradle.kts")
JOB_NAMES = {"android": "Android / shared", "ios": "iOS / simulator + device", "paired": "Paired mobile build"}

IOS_PARTS = {"simulator": "iOS / simulator", "device": "iOS / arm64 device"}
IOS_STEPS = {
    "Verify the Gradle distribution on macOS": "准备构建环境",
    "Restore Kotlin Native compiler and dependency caches": "恢复编译缓存",
    "Build the Kotlin simulator test binary": "编译测试程序",
    "Compile Kotlin simulator test sources": "编译测试代码",
    "Boot the iPhone simulator": "启动 iPhone 模拟器",
    "Run Kotlin tests on the iPhone simulator": "链接并运行测试",
    "Link the simulator framework": "链接模拟器框架",
    "Cache native compiler for subsequent builds": "保存编译缓存",
    "Fetch offline preview library from this run": "加载示例书库",
    "Test the iPhone interface and capture screenshots": "界面测试与截图",
    "iPhone simulator screenshots": "上传模拟器截图",
    "Compile and verify the iPhone arm64 package": "编译并校验真机包",
    "Simulator build, unsigned device IPA and version metadata": "上传 iOS 附件",
    "Upload simulator app and version metadata": "上传模拟器附件",
    "Upload unsigned device IPA and version metadata": "上传 IPA",
}


def sha256(path):
    with open(path, "rb") as stream:
        return stream_hash(stream)


def stream_hash(stream):
    digest = hashlib.sha256()
    for chunk in iter(lambda: stream.read(MIB), b""):
        digest.update(chunk)
    return digest.hexdigest()


def atomic_json(path, obj):
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
    os.replace(f.name, path)


class ApiError(Exception):
    def __init__(self, status, action):
        note = {401: "登录授权无效，请更新 GitHub 令牌", 403: "请核对权限或 GitHub 频率限制",
                404: "请检查仓库、构建及令牌权限", 410: "附件已过期，请重新运行构建",
                422: "名称或版本冲突，请检查 Release 草稿"}.get(status, "请检查网络并重试")
        self.status = status
        super().__init__(f"{action}失败 (HTTP {status})，{note}。")


def secure_connection(host, timeout):
    # Respect the machine's HTTPS tunnel. TLS still terminates at GitHub.
    proxy = getproxies().get("https")
    if proxy and not proxy_bypass(host):
        parsed = urlsplit(proxy if "://" in proxy else "http://" + proxy)
        require(parsed.scheme == "http" and parsed.hostname and not parsed.username,
                "请使用支持 HTTPS 隧道的本机 HTTP 代理，或在系统中设置直连。")
        connection = http.client.HTTPSConnection(parsed.hostname, parsed.port or 80, timeout=timeout)
        connection.set_tunnel(host, 443)
        return connection
    return http.client.HTTPSConnection(host, timeout=timeout)


class Github:
    """Bound to one repo. We never forward bearer credentials to a redirect."""
    def __init__(self, repo, token):
        require(re.fullmatch(r"[a-zA-Z0-9-]+/[a-zA-Z0-9_.-]+", repo) and repo.split("/")[1] not in (".", ".."),
                "请填写正确的 GitHub 仓库。")
        self.repo = repo
        self.token = token.strip()
        require(self.token.isascii() and all(33 <= ord(c) <= 126 for c in self.token), "GitHub 令牌格式错误。")
        self.web = f"https://github.com/{repo}"
        self.api = f"https://api.github.com/repos/{repo}"
        self.upload = f"https://uploads.github.com/repos/{repo}"

    def request(self, url, method="GET", payload=None, file=None, limit=8 * MIB, out=None):
        for attempt in range(3):
            try:
                return self.transfer(url, method, payload, file, limit, out)
            except (OSError, http.client.HTTPException, ApiError) as ex:
                # Mutations are reconciled against the draft, never blindly replayed.
                if method != "GET" or attempt == 2 or isinstance(ex, ApiError) and ex.status < 500:
                    if isinstance(ex, ApiError):
                        raise
                    raise ValueError("连接 GitHub 中断。请检查网络，已上传的草稿可以续传。") from None
                time.sleep(2 ** attempt)

    def transfer(self, url, method, payload, file, limit, out):
        require(url.startswith((self.api + "/", self.upload + "/")) or url == self.api, "仓库地址不匹配。")
        headers = {"User-Agent": "StarReader-Release-Tool", "Accept": "application/vnd.github+json"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        for hop in range(4):
            parts = urlsplit(url)
            require(parts.scheme == "https" and parts.port in (None, 443) and parts.hostname and not parts.username,
                    "下载地址必须使用 HTTPS。")
            conn = secure_connection(parts.hostname, timeout=180 if file or out else 25)
            try:
                with contextlib.ExitStack() as stack:
                    body = None
                    if file:
                        body = stack.enter_context(file.open("rb"))
                        headers.update({"Content-Length": str(file.stat().st_size), "Content-Type": "application/octet-stream"})
                    elif payload is not None:
                        body = json.dumps(payload, ensure_ascii=False).encode()
                        headers["Content-Type"] = "application/json"
                    conn.request(method, parts.path + ("?" + parts.query if parts.query else ""), body, headers)
                    response = stack.enter_context(conn.getresponse())
                    if response.status in (301, 302, 303, 307, 308) and out and method == "GET":
                        headers.pop("Authorization", None)
                        url = urljoin(url, response.getheader("Location", ""))
                        continue
                    if response.status not in (200, 201, 204):
                        raise ApiError(response.status, "读取 GitHub" if method == "GET" else "写入 GitHub")
                    size = int(response.getheader("Content-Length", "-1"))
                    require(size <= limit, "GitHub 响应过大。")
                    if out:
                        with out.open("wb") as dest:
                            while chunk := response.read(MIB):
                                require(dest.tell() + len(chunk) <= limit, "构建附件超出大小限制。")
                                dest.write(chunk)
                            if size >= 0 and dest.tell() != size:
                                raise http.client.IncompleteRead(b"", size)
                        return
                    data = response.read(limit + 1)
                    require(len(data) <= limit, "GitHub 响应超出预期大小。")
                    return json.loads(data) if data else {}
            finally:
                conn.close()
        raise ValueError("GitHub 附件重定向过多。")

    def get(self, path, **query):
        return self.request(self.api + path + ("?" + urlencode(query) if query else ""))

    def maybe(self, path):
        try:
            return self.get(path)
        except ApiError as exc:
            if exc.status != 404:
                raise

    def main(self):
        ref = self.get("/git/ref/heads/main")["object"]
        require(ref["type"] == "commit" and SHA.fullmatch(ref["sha"]), "主分支无有效提交。")
        return ref["sha"]

    def artifact(self, row, path, limit):
        require(not row["expired"] and 0 < row["size_in_bytes"] <= limit, "构建附件已过期或大小不符。")
        self.request(f"{self.api}/actions/artifacts/{int(row['id'])}/zip", limit=limit, out=path)
        require(path.stat().st_size == row["size_in_bytes"], "构建附件没有下载完整。")
        if row.get("digest"):
            require(row["digest"] == "sha256:" + sha256(path), "GitHub 附件摘要不符。")


def run_for(gh, revision, run_id=None):
    require(SHA.fullmatch(revision), "提交号无效。")
    if run_id:
        runs = [gh.get("/actions/runs/" + str(int(run_id)))]
    else:
        runs = gh.get("/actions/workflows/mobile.yml/runs", branch="main", head_sha=revision, per_page=30)["workflow_runs"]
    for row in runs:
        if (row["head_sha"] == revision and row["head_branch"] == "main"
                and row["event"] in ("push", "workflow_dispatch")
                and (row.get("head_repository") or {}).get("full_name", "").lower() == gh.repo.lower()
                and row["path"] == ".github/workflows/mobile.yml"):
            return row
    require(not run_id, "所选构建不属于这个仓库或提交。请刷新。")


def action_time(raw):
    if not raw:
        return None
    try:
        return datetime.fromisoformat(raw.replace("Z", "+00:00")).astimezone(timezone.utc)
    except (ValueError, TypeError, AttributeError):
        return None


def apple_times(job):
    # The job's started_at can be populated even while GitHub is still assigning a Mac.
    # Count execution only once the first actual step starts.
    created = action_time(job.get("created_at"))
    first = next((d for s in (job.get("steps") or []) if (d := action_time(s.get("started_at")))), None)
    end = action_time(job.get("completed_at")) or datetime.now(timezone.utc)
    times = {}
    if not first and not job.get("runner_id") and job.get("conclusion") == "cancelled":
        times["macUnassigned"] = True
    if created and (first or times.get("macUnassigned") or job["status"] in ("queued", "pending", "waiting")):
        times["macWait"] = max(0, int(((first or end) - created).total_seconds()))
    if first:
        times["macRun"] = max(0, int((end - first).total_seconds()))
    return times


def apple_job(job):
    if not job:
        return {"ios": "waiting"}
    result = dict(ios=job["conclusion"] or job["status"])
    result.update(apple_times(job))
    result["screensDone"] = any(
        s.get("name") == "iPhone simulator screenshots" and s.get("conclusion") == "success"
        for s in (job.get("steps") or [])
    )
    step = next((s for s in (job.get("steps") or []) if s.get("conclusion") in ("failure", "timed_out") or
                 s.get("status") == "in_progress"), None)
    if step and step["name"] in IOS_STEPS:
        result["iosStep"] = IOS_STEPS[step["name"]]
        started = action_time(step.get("started_at"))
        if started:
            end = action_time(step.get("completed_at")) or action_time(job.get("completed_at")) or datetime.now(timezone.utc)
            result["iosStepSeconds"] = max(0, int((end - started).total_seconds()))
        if job["conclusion"] in ("failure", "timed_out"):
            result["iosFailure"] = {
                "Boot the iPhone simulator": "iPhone 模拟器启动失败，尚未进入界面测试。请换一台 Mac 重新构建。",
                "Test the iPhone interface and capture screenshots": "iPhone 界面测试或截图未通过，请查看 Actions 的测试日志与诊断截图。",
                "Compile and verify the iPhone arm64 package": "iPhone 真机包编译或校验失败，请查看 Actions 的设备构建日志。",
            }.get(step["name"], f"iOS 在「{result['iosStep']}」阶段未通过，请查看 Actions 日志。")
    return result


def apple_summary(by_name):
    # Keep existing builds readable. A split build needs both Mac jobs, even
    # when one has not been assigned a runner or is missing from the API.
    if not any(name in by_name for name in IOS_PARTS.values()):
        return apple_job(by_name.get(JOB_NAMES["ios"]))
    parts = {key: apple_job(by_name.get(name)) for key, name in IOS_PARTS.items()}
    priority = ("failure", "timed_out", "cancelled", "skipped", "in_progress", "queued", "pending", "waiting")

    def rank(job):
        state = job["ios"]
        if state == "success":
            return len(priority) + 1
        return priority.index(state) if state in priority else len(priority)

    # The compact card leads with a failure, then a running job, then any
    # pending job. Do not add the durations of two parallel jobs together.
    focus = min(parts, key=lambda key: rank(parts[key]))
    return dict(parts[focus], iosFocus=focus, iosParts=parts,
                screensDone=parts["simulator"].get("screensDone", False))


def snapshot(gh, revision=None, run_id=None):
    revision = revision or gh.main()
    version = gh.get("/contents/" + VERSION_FILE, ref=revision)
    data = base64.b64decode(version["content"]).decode("utf-8-sig")
    info = re.fullmatch(r"\s*MARKETING_VERSION\s*=\s*([0-9]+\.[0-9]+(?:\.[0-9]+)?)\s+"
                        r"CURRENT_PROJECT_VERSION\s*=\s*([1-9][0-9]*)\s*", data)
    require(info, "远端双端版本文件无效。")
    result = dict(revision=revision, repo=gh.repo, versionName=info[1], versionCode=int(info[2]),
                  runId=0, state="missing", ready=False, hasScreens=False, **{key: "waiting" for key in JOB_NAMES})
    run = run_for(gh, revision, run_id)
    if not run:
        return result
    rid = int(run["id"])
    result.update(runId=rid, state=run["conclusion"] or run["status"])
    jobs = gh.get(f"/actions/runs/{rid}/jobs", per_page=100)["jobs"]
    by_name = {job["name"]: job for job in jobs}
    for key in ("android", "paired"):
        job = by_name.get(JOB_NAMES[key])
        if job:
            result[key] = job["conclusion"] or job["status"]
    result.update(apple_summary(by_name))
    screens_done = result.pop("screensDone", False)
    passed = result["state"] == "success" and all(result[key] == "success" for key in JOB_NAMES)
    if passed or screens_done:
        rows = gh.get(f"/actions/runs/{rid}/artifacts", per_page=100)["artifacts"]
        images = [a for a in rows if a["name"] == "iphone-screens-" + revision and not a["expired"]]
        if len(images) == 1:
            result.update(screens=images[0], hasScreens=True)
    if passed:
        for key, prefix in (("receipt", "mobile-receipt-"), ("bundle", "ios-")):
            matches = [a for a in rows if a["name"] == prefix + revision and not a["expired"]]
            if len(matches) != 1:
                result.update(state="expired")
                return result
            result[key] = matches[0]
        result["ready"] = True
    return result


def select_file(zip_file, expected, limit):
    rows = [row for row in zip_file.infolist() if row.filename == expected]
    require(len(rows) == 1 and 0 < rows[0].file_size <= limit, f"构建包内的 {expected} 缺失、重复或过大。")
    return rows[0]


def preview(gh, status, destination):
    require(status["hasScreens"] and status["repo"].lower() == gh.repo.lower() and
            SHA.fullmatch(status["revision"]), "暂时没有这次构建的 iPhone 截图。")
    destination.mkdir(exist_ok=True, parents=True)
    directory = destination / "screens"
    with tempfile.TemporaryDirectory(dir=destination) as tmp:
        base = Path(tmp)
        gh.artifact(status["screens"], base / "screens.zip", 80 * MIB)
        with ZipFile(base / "screens.zip") as archive:
            for key in SCREENS:
                item = select_file(archive, key + ".png", 12 * MIB)
                (base / item.filename).write_bytes(archive.read(item))
        gallery(base, status["versionName"], status["versionCode"], status["revision"])
        directory.mkdir(exist_ok=True)
        for filename in [key + ".png" for key in SCREENS] + ["index.html"]:
            os.replace(base / filename, directory / filename)
    return directory / "index.html"


def download(gh, status, destination, name, code):
    require(status["ready"] and (status["versionName"], status["versionCode"]) == (name, code),
            "双端构建尚未通过，或与当前版本不匹配。")
    require(status["repo"].lower() == gh.repo.lower() and SHA.fullmatch(status["revision"]), "构建来源无效。")
    require(re.fullmatch(r"[0-9]+\.[0-9]+(?:\.[0-9]+)?", name), "版本号格式无效。")
    destination.mkdir(exist_ok=True, parents=True)
    target = destination / f"StarReader-v{name}-unsigned.ipa"
    with tempfile.TemporaryDirectory(dir=destination) as tmp:
        base = Path(tmp)
        gh.artifact(status["receipt"], base / "receipt.zip", MIB)
        with ZipFile(base / "receipt.zip") as archive:
            receipt = json.loads(archive.read(select_file(archive, "mobile-receipt.json", 8192)))
        require((receipt["revision"], receipt["versionName"], receipt["versionCode"]) ==
                (status["revision"], name, code), "构建凭据中的提交、版本或构建号不一致。")
        expected = receipt["unsignedIpaSHA256"]
        require(all(re.fullmatch("[0-9a-f]{64}", v) for v in (expected, receipt["androidDebugSHA256"])),
                "构建凭据缺少有效的双端摘要。")
        if not target.exists() or sha256(target) != expected:
            gh.artifact(status["bundle"], base / "ios.zip", 512 * MIB)
            with ZipFile(base / "ios.zip") as archive:
                entry = select_file(archive, "StarReader-unsigned.ipa", 256 * MIB)
                with archive.open(entry) as src, (base / "app.ipa").open("wb") as dst:
                    shutil.copyfileobj(src, dst)
            require(sha256(base / "app.ipa") == expected, "IPA 校验失败，未替换本地文件。")
            with ZipFile(base / "app.ipa") as ipa:
                require(sum(row.file_size for row in ipa.infolist()) <= 768 * MIB, "IPA 解压大小异常。")
                select_file(ipa, "Payload/StarReader.app/Info.plist", MIB)
                select_file(ipa, "Payload/StarReader.app/StarReader", 512 * MIB)
            require(check_ipa(base / "app.ipa", name, code) == expected, "IPA 检查失败。")
            os.replace(base / "app.ipa", target)
        else:
            require(check_ipa(target, name, code) == expected, "归档 IPA 验证失败。")
        atomic_json(destination / "mobile-receipt.json", receipt)
    return target


def wait_for_ci(gh, revision, timeout=120 * 60):
    until = time.monotonic() + timeout
    prev = None
    while time.monotonic() < until:
        run = run_for(gh, revision)
        state = (run["id"], run["status"], run["conclusion"]) if run else None
        if state != prev:
            print(f"[ACTIONS:{int(run['id'])}] {gh.web}/actions/runs/{int(run['id'])}", flush=True)
            prev = state
        if run and run["status"] == "completed":
            status = snapshot(gh, revision, run["id"])
            if run["conclusion"] != "success":
                reason = "本次未分配到 Mac，请切换 Mac 环境。" if status.get("macUnassigned") else (
                    status.get("iosFailure") or "双端构建未通过，请检查 Actions。")
                raise ValueError(reason + "尚未发布，构建通过后可选择双端重传。")
            return status
        time.sleep(15)
    raise ValueError("等待 Actions 超时。APK 归档仍保留，待构建通过后可选择双端重传。")


def git(*args):
    env = {**os.environ, "GIT_TERMINAL_PROMPT": "0", "GCM_INTERACTIVE": "Never"}
    env.pop("GITHUB_TOKEN", None)
    try:
        p = subprocess.run(["git", "-C", str(ROOT), *args], env=env, stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=100, check=True)
    except (OSError, subprocess.SubprocessError):
        raise ValueError("Git 操作失败。检查本机仓库、提交身份、origin 和推送权限后再试。") from None
    return p.stdout.decode("utf-8", errors="replace").replace("\r\n", "\n").strip()


def verify_tree(gh):
    require(git("branch", "--show-current") == "main", "请在 main 分支发版。")
    for opts in (["--all"], ["--push", "--all"]):
        url = git("remote", "get-url", *opts, "origin").lower().removesuffix(".git")
        require(url in (gh.web.lower(), "git@github.com:" + gh.repo.lower(), "ssh://git@github.com/" + gh.repo.lower()),
                "origin 不是当前 GitHub 仓库，或配置了多个地址。")
    require(not git("status", "--porcelain", "--untracked-files=all", "--", *CLEAN_PATHS),
            "客户端或构建脚本有未提交的变化。请先核对隐私并自行同步源码。")
    require(not git("diff", "--cached", "--name-only"), "暂存区有其他文件，请先处理后再发布。")
    git("ls-files", "--error-unmatch", VERSION_FILE)
    head = git("rev-parse", "HEAD")
    require(SHA.fullmatch(head), "无法识别当前提交。")
    return head


def checkpoint_path(name):
    require(re.fullmatch(r"[0-9]+\.[0-9]+(?:\.[0-9]+)?", name), "无效版本号。")
    return ROOT / "releases" / f".paired-v{name}.json"


def read_state(gh, name):
    path = checkpoint_path(name)
    require(path.is_file(), "未找到对应的双端归档。普通 APK 无法证明与 iOS 同源，请用新版本执行双端打包。")
    state = json.loads(path.read_bytes())
    require(state["repo"] == gh.repo and state["version"] == name and SHA.fullmatch(state["base"]),
            "双端归档与本次发布不匹配。")
    return state


def verify_version_commit(state, head):
    require(git("rev-list", "--parents", "-n", "1", head).split() == [head, state["base"]] and
            git("diff", "--name-only", state["base"], head) == VERSION_FILE and
            not git("status", "--porcelain", "--", VERSION_FILE),
            "提交中混入了其他修改，已停止。请核对版本提交。")
    require(state.get("commit", head) == head, "当前提交已偏离双端归档，请重新编译。")


def check_start(gh, name, resume):
    require(gh.token, "双端模式请在发版设置中填写 GitHub 令牌，需要 Actions 读取与 Contents 读写权限。")
    check_project()
    current, code = versions()
    require(re.fullmatch(r"[0-9]+\.[0-9]+(?:\.[0-9]+)?", name), "版本号格式不正确。")
    head = verify_tree(gh)
    remote = gh.main()
    require(gh.get("/actions/workflows/mobile.yml")["state"] == "active", "请先启用双端构建工作流。")
    if not resume:
        require(tuple(map(int, name.split("."))) + (0,) * (2 - name.count(".")) >
                tuple(map(int, current.split("."))) + (0,) * (2 - current.count(".")), "双端发布需要递增版本号。")
        require(head == remote and not git("status", "--porcelain", "--", VERSION_FILE),
                "本地版本或提交与 GitHub main 不一致，请先同步。工具不会推送未发布源码。")
        require(not checkpoint_path(name).exists(), "已有同版本双端记录，请选择重传或其他版本。")
        require(not gh.maybe("/git/ref/tags/v" + name) and not gh.maybe("/releases/tags/v" + name),
                "该版本在 GitHub 已存在，已停止。")
        return head
    state = read_state(gh, name)
    require((current, code) == (name, state["code"]) and sha256(ROOT / VERSION_FILE) == state["versionHash"],
            "当前工程版本与双端归档不一致。")
    require(sha256(ROOT / "releases" / f"StarReader-v{name}.apk") == state["apk"], "本地 APK 归档已变化。")
    if head != state["base"]:
        verify_version_commit(state, head)
    require(remote in (head, state["base"]), "其他提交已更新 main，无法沿用原归档。")
    return state["base"]


def prepare_revision(gh, name, code, apk, base, resume):
    """Only the canonical version file may be committed by the release tool."""
    path = checkpoint_path(name)
    require(versions() == (name, code), "Android 和工程版本不一致。")
    require(sha256(apk) == json.loads((apk.parent / "version.json").read_bytes())["sha256"].lower(),
            "发布前安装包与更新清单不符。")
    require(SHA.fullmatch(base), "缺少预检提交。")
    head = verify_tree(gh)
    if not resume:
        require(head == base and not path.exists(), "构建过程中项目发生变化。")
        old = git("show", f"{base}:{VERSION_FILE}")
        wanted = re.sub(r"MARKETING_VERSION\s*=\s*[0-9.]+", "MARKETING_VERSION = " + name, old)
        wanted = re.sub(r"CURRENT_PROJECT_VERSION\s*=\s*\d+", f"CURRENT_PROJECT_VERSION = {code}", wanted)
        require(wanted == (ROOT / VERSION_FILE).read_text("utf-8").strip(), "版本文件包含额外改动，未推送。")
        atomic_json(path, dict(repo=gh.repo, version=name, code=code, base=base,
                              versionHash=sha256(ROOT / VERSION_FILE), apk=sha256(apk)))
    state = read_state(gh, name)
    require((state["base"], state["code"], state["apk"], state["versionHash"]) ==
            (base, code, sha256(apk), sha256(ROOT / VERSION_FILE)), "双端归档校验失败。")
    if head == base:
        require(gh.main() == base, "main 已更新，请核对后重新构建。")
        git("-c", "user.name=StarReader Release", "-c", "user.email=starreader-release@users.noreply.github.com",
            "commit", "--only", "-m", f"chore: bump mobile version to {name} ({code})", "--", VERSION_FILE)
        head = verify_tree(gh)
    verify_version_commit(state, head)
    state["commit"] = head
    atomic_json(path, state)
    remote = gh.main()
    if remote != head:
        require(remote == base, "远端分支已经变化，已停止推送。")
        git("push", "--no-follow-tags", "origin", f"{head}:refs/heads/main")
        require(gh.main() == head, "无法确认版本提交已同步，请稍后重传。")
    print("[REVISION:" + head + "] 已锁定双端版本提交。", flush=True)
    return state


def release_matches(row, tag, revision, desc):
    return (row["tag_name"] == tag and row["target_commitish"] == revision and
            (row.get("body") or "").replace("\r\n", "\n") == desc.replace("\r\n", "\n")
            and not row["prerelease"])


def match_asset(remote, digest, size):
    require(remote["state"] == "uploaded" and remote["size"] == size and remote.get("digest") == "sha256:" + digest,
            "GitHub 附件摘要或大小不一致。未覆盖已有附件，请先检查草稿。")


def publish(gh, state, apk, ipa, metadata, expected_ipa):
    """A draft is visible only to maintainers until all three asset digests match."""
    name = state["version"]
    tag, revision = "v" + name, state["commit"]
    statefile = checkpoint_path(name)
    require(gh.main() == revision, "构建期间 main 已更新，已停止发布。")
    require(apk.name == f"StarReader-{tag}.apk" and ipa.name == f"StarReader-{tag}-unsigned.ipa"
            and metadata.name == "version.json", "安装包或更新清单名称不符。")
    expected = {file.name: (file, sha256(file), file.stat().st_size) for file in (apk, ipa, metadata)}
    require(expected[apk.name][1] == state["apk"] and expected[ipa.name][1] == expected_ipa,
            "已校验的本地安装包发生变化。")
    meta = json.loads(metadata.read_bytes())
    url = f"{gh.web}/releases/download/{tag}/"
    require((meta["versionName"], meta["versionCode"], meta["sha256"].lower(), meta["apkSizeBytes"], meta["apkUrl"]) ==
            (name, state["code"], state["apk"], apk.stat().st_size, url + apk.name), "安卓更新清单与本次发布不匹配。")
    desc = meta["releaseNotes"].strip() + "\n\n---\nAndroid 下载 APK。iPhone 下载未签名 IPA，需要自行签名安装与续签。"
    ref = gh.maybe("/git/ref/tags/" + tag)
    require(not ref or ref["object"]["sha"] == revision, "GitHub 同名标签已指向其他提交。")
    if state.get("draft"):
        row = gh.get("/releases/" + str(int(state["draft"])))
    else:
        require(not gh.maybe("/releases/tags/" + tag), "同名 Release 已经发布，未修改任何附件。")
        rows = [r for r in gh.get("/releases", per_page=100) if r["tag_name"] == tag]
        if rows:
            require(len(rows) == 1 and rows[0]["draft"] and state.get("creating") and
                    release_matches(rows[0], tag, revision, desc), "已有同名草稿，请检查后再继续。")
            row = rows[0]
        else:
            state["creating"] = True
            atomic_json(statefile, state)
            row = gh.request(gh.api + "/releases", "POST", dict(tag_name=tag, target_commitish=revision,
                             name=f"星阅 {tag} · Android 与 iOS", body=desc, draft=True, prerelease=False))
            require(row["draft"], "GitHub 未能建立草稿，已停止。")
        state["draft"] = int(row["id"])
        atomic_json(statefile, state)
    endpoint = "/releases/" + str(state["draft"])
    require(release_matches(row, tag, revision, desc), "现有版本或发布说明与草稿不符，未改动草稿。")
    assets = {a["name"]: a for a in row["assets"]}
    require(set(assets) <= set(expected), "草稿中存在其他附件，已停止。")
    for filename, (path, digest, size) in expected.items():
        if filename not in assets:
            require(row["draft"], "已公开版本缺少附件，请手动核对。")
            print("上传草稿附件 " + filename, flush=True)
            item = gh.request(gh.upload + endpoint + "/assets?name=" + quote(filename), "POST", file=path)
        else:
            item = assets[filename]
        match_asset(item, digest, size)

    def confirm(current):
        require(release_matches(current, tag, revision, desc) and
                {a["name"] for a in current["assets"]} == set(expected) and len(current["assets"]) == 3,
                "远端草稿或附件已发生变化，停止自动发布。")
        for asset in current["assets"]:
            match_asset(asset, *expected[asset["name"]][1:])

    row = gh.get(endpoint)
    confirm(row)
    if row["draft"]:
        require(gh.main() == revision, "上传期间远端 main 已改变，未公开草稿。")
        tag_ref = gh.maybe("/git/ref/tags/" + tag)
        require(not tag_ref or tag_ref["object"]["sha"] == revision, "发布标签指向其他提交，未公开草稿。")
        gh.request(gh.api + endpoint, "PATCH", dict(draft=False))
    released = gh.get("/releases/tags/" + tag)
    confirm(released)
    require(not released["draft"] and int(released["id"]) == state["draft"] and
            gh.get("/git/ref/tags/" + tag)["object"]["sha"] == revision, "未能确认公开版本和标签，请检查 GitHub。")
    state["published"] = True
    atomic_json(statefile, state)
    print(f"[APK_URL:{url}{apk.name}]\n[IPA_URL:{url}{ipa.name}]\n[RELEASE_URL:{gh.web}/releases/tag/{tag}]")


def main(action, params):
    gh = Github(params["repo"], params.get("token", ""))
    if action in ("status", "download", "screens"):
        if action == "status":
            status = snapshot(gh)
        else:
            require(gh.token, "请在发版设置中填写可读取 Actions 附件的 GitHub 令牌。")
            status = snapshot(gh, params["revision"], int(params["runId"]))
            where = ROOT / "releases" / "ios" / status["revision"]
            if action == "screens":
                status.update(gallery=str(preview(gh, status, where)))
            else:
                file = download(gh, status, where, status["versionName"], status["versionCode"])
                status.update(file=str(file), sha256=sha256(file))
        for key in ("receipt", "bundle", "screens"):
            status.pop(key, None)
        print(json.dumps(status, ensure_ascii=False))
        return
    name = params["version"]
    resume = params.get("resume", False)
    if action == "check":
        print(check_start(gh, name, resume))
        return
    checkpoint_path(name)
    require(action == "release" and gh.token, "未指定有效的发布操作或缺少 GitHub 授权。")
    directory = ROOT / "releases"
    apk = directory / f"StarReader-v{name}.apk"
    meta = directory / "version.json"
    require(sha256(apk) == params["sha256"].lower(), "发布前 APK 校验失败。")
    state = prepare_revision(gh, name, int(params["code"]), apk, params["base"], resume)
    print("[STAGE:4] 等待 GitHub Actions 完成 Android、iOS 与双端校验…", flush=True)
    status = wait_for_ci(gh, state["commit"])
    where = directory / "ios" / state["commit"]
    print("正在下载 iPhone 真机包，核对应用标识、版本号与 SHA-256…", flush=True)
    ipa = download(gh, status, where, name, state["code"])
    digest = json.loads((where / "mobile-receipt.json").read_bytes())["unsignedIpaSHA256"]
    print("[STAGE:4] 已验证 IPA，正在核对 GitHub 草稿附件…", flush=True)
    publish(gh, state, apk, ipa, meta, digest)


if __name__ == "__main__":
    try:
        main(sys.argv[1], json.loads(sys.stdin.buffer.read().decode("utf-8-sig")))
    except (ValueError, ApiError) as ex:
        print("双端任务未完成 · " + str(ex), flush=True)
        sys.exit(1)
    except (BadZipFile, KeyError, OSError, TypeError, AttributeError, RuntimeError, IndexError, EOFError):
        print("双端任务未完成 · 文件、构建归档或 GitHub 响应异常，请检查版本和网络。", flush=True)
        sys.exit(1)
