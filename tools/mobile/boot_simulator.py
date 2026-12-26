"""Wait for iOS startup without using the whole job timeout on one migration."""
import os
import subprocess
import sys
import tempfile
import time


class BootFailure(Exception):
    pass


def check_result(code, last):
    # Xcode 26.2 can exit 0 even for a terminal "Data Migration Failed".
    # "Device already booted" also exits 0 and has no terminal progress line.
    if code:
        raise BootFailure(f"simctl exited {code}")
    for index, line in enumerate(last):
        if "isTerminal=YES" in line and "Finished" not in last[index + 1:]:
            raise BootFailure("simctl did not finish startup: " + " ".join(last[index:index + 2]))
    if last and last[-1].lower().endswith("failed"):
        raise BootFailure(last[-1])


def wait_until_ready(device, seconds):
    # simctl prints a block every second during data migration. Only repeat
    # the latest status periodically, including on timeout, to keep CI logs useful.
    with tempfile.TemporaryFile() as output:
        with subprocess.Popen(["xcrun", "simctl", "bootstatus", device, "-b"],
                              stdout=output, stderr=subprocess.STDOUT) as proc:
            start = time.monotonic()
            try:
                while True:
                    remaining = start + seconds - time.monotonic()
                    if remaining <= 0:
                        raise subprocess.TimeoutExpired(proc.args, seconds)
                    try:
                        code = proc.wait(timeout=min(30, remaining))
                    except subprocess.TimeoutExpired:
                        code = None
                    size = os.fstat(output.fileno()).st_size
                    # pread leaves the writer's current offset untouched.
                    tail = os.pread(output.fileno(), min(1600, size), max(0, size - 1600))
                    last = [row.strip() for row in tail.decode("utf-8", "replace").splitlines() if row.strip()]
                    print(f"iPhone boot {int(time.monotonic() - start)}s: {' '.join(last[-3:])}", flush=True)
                    if code is not None:
                        check_result(code, last)
                        return
            finally:
                if proc.poll() is None:
                    proc.kill()


def boot(device, *, hosted):
    # Only a disposable hosted runner may restart the selected simulator.
    # On a developer's Mac, never shut down, reset or erase any device.
    attempts = (420, 300) if hosted else (720,)
    for attempt, timeout in enumerate(attempts, 1):
        print(f"Starting the iPhone simulator (attempt {attempt}/{len(attempts)}, limit {timeout}s)", flush=True)
        try:
            wait_until_ready(device, timeout)
            return
        except (subprocess.TimeoutExpired, BootFailure) as ex:
            if attempt == len(attempts):
                raise SystemExit(f"iPhone simulator failed to boot before UI tests: {ex}") from ex
            print(f"::warning::Simulator startup failed ({ex}). Retrying once without erasing data.", flush=True)
            try:
                subprocess.run(["xcrun", "simctl", "shutdown", device], timeout=30, check=False)
            except subprocess.TimeoutExpired:
                print("simctl shutdown took more than 30 seconds", flush=True)


if __name__ == "__main__":
    boot(sys.argv[1], hosted=os.getenv("GITHUB_ACTIONS") == "true"
         and os.getenv("RUNNER_ENVIRONMENT") == "github-hosted")
