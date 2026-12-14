"""Run on fresh ARM64 userdebug emulator data. Supply the exported build fingerprint."""
import argparse
import json
import os
import shlex
import subprocess
import tempfile
import time
from pathlib import Path

SOURCE = Path(__file__).resolve().parent
PACKAGE = "app.alamos.agent"
FIXTURE = "app.alamos.scrollfixture"


def output(*args, cwd=None):
    return subprocess.check_output(args, cwd=cwd, text=True).strip()


def build_fixture(work):
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    tools = sdk / "build-tools/37.0.0"
    api = sdk / "platforms/android-37.0/android.jar"
    (work / "classes").mkdir()
    output("javac", "--release", "17", "-classpath", api, "-d", work / "classes", SOURCE / "Rows.java")
    output("jar", "cf", work / "classes.jar", "-C", work / "classes", ".")
    output(tools / "d8", "--min-api", "31", "--lib", api, "--output", work, work / "classes.jar")
    output(tools / "aapt2", "link", "--manifest", SOURCE / "AndroidManifest.xml", "-I", api,
           "--min-sdk-version", "31", "--target-sdk-version", "37", "-o", work / "raw.apk")
    output("zip", "-q", "raw.apk", "classes.dex", cwd=work)
    apk = work / "fixture.apk"
    output(tools / "zipalign", "4", work / "raw.apk", apk)
    output(tools / "apksigner", "sign", "--ks", Path.home() / ".android/debug.keystore",
           "--ks-pass", "pass:android", apk)
    return apk


def check(ok, message):
    if not ok:
        raise RuntimeError(message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("fingerprint")
    args = parser.parse_args()
    adb = ["adb", "-s", args.serial]

    def shell(*parts):
        return output(*adb, "shell", shlex.join(parts))

    check(shell("getprop", "ro.kernel.qemu") == "1" and shell("getprop", "ro.debuggable") == "1",
          "Select a userdebug emulator.")
    fingerprint = shell("getprop", "ro.build.fingerprint")
    check(fingerprint == args.fingerprint and shell("getprop", "ro.product.cpu.abi") == "arm64-v8a",
          "The running image differs from the expected ARM64 build.")
    paths = {pkg: shell("pm", "path", pkg) for pkg in [PACKAGE, "app.alamos.ocr"]}
    check(all(path.startswith("package:/system_ext/") for path in paths.values()), str(paths))
    role = shell("cmd", "role", "get-role-holders", "android.app.role.ASSISTANT")
    check(PACKAGE in role.splitlines(), "Alamos must hold the factory assistant role.")
    op = shell("cmd", "appops", "get", PACKAGE, "COMPUTER_CONTROL")
    check(op in ("No operations.", "No operations.\nDefault mode: default"), "Use fresh emulator data. Initial AppOp: " + op)
    check(not shell("pm", "list", "packages", FIXTURE), "The fixture already exists.")
    output(*adb, "root")
    output(*adb, "wait-for-device")
    check(shell("id", "-u") == "0", "Reading the private journal requires userdebug root.")
    with tempfile.TemporaryDirectory() as tmp:
        output(*adb, "install", "--no-incremental", build_fixture(Path(tmp)))
    scroll = {"do": "scroll", "direction": "forward", "goal": {"shown": "Receipt 2"}}
    plan = {"v": 2, "steps": [{"do": "open", "app": FIXTURE}, scroll, scroll]}
    db = "/data/user/0/app.alamos.agent/no_backup/journal.db"
    exists = shell("sh", "-c", 'if test -f "$1"; then echo yes; fi', "sh", db)
    offset = int(shell("sqlite3", db, "select coalesce(max(id),0) from steps")) if exists else 0
    shell("am", "start", "-n", PACKAGE + "/.probe.LaneProbe", "--es", "title", "Factory scroll",
          "--es", "plan", json.dumps(plan))
    deadline = time.monotonic() + 25
    rows = []
    while time.monotonic() < deadline:
        if shell("sh", "-c", 'if test -f "$1"; then echo yes; fi', "sh", db):
            rows = json.loads(shell("sqlite3", "-json", db,
                f"select run,step,kind,detail,timing from steps where id>{offset} order by id") or "[]")
            if any(r["step"] == 3 and r["kind"] == "no_action" for r in rows):
                break
        time.sleep(.2)
    actual = [(r["step"], r["kind"], r["detail"]) for r in rows if r["kind"] != "before"]
    check(len({r["run"] for r in rows}) == 1 and
          actual == [(1, "after", "DONE"), (2, "after", "DONE"), (3, "no_action", "SKIPPED")] and
          [r["step"] for r in rows if r["kind"] == "before"] == [1, 2], str(rows))
    print(json.dumps(dict(fingerprint=fingerprint, paths=paths, role=role, initialAppOp=op, rows=rows), indent=2))


if __name__ == "__main__":
    main()
