"""Measure ComputerControl capture callbacks on a userdebug emulator. Do not save pixel data."""
import argparse
from collections import Counter
import json
import math
import os
from pathlib import Path
import re
import shlex
import subprocess
import tempfile
import uuid
import zipfile

HERE = Path(__file__).resolve().parent
STUBS = HERE.parents[1] / "mac/system-stubs/com/android/extensions/computercontrol"
PACKAGE = "app.alamos.capturebench"
TARGET = "app.alamos.agent"


def output(*args, timeout=180):
    return subprocess.check_output(args, text=True, timeout=timeout).strip()


def build(work, keys, lanes):
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    tools = sdk / "build-tools/37.0.0"
    api = sdk / "platforms/android-37.0/android.jar"
    stubs = work / "stubs"
    classes = work / "classes"
    stubs.mkdir()
    classes.mkdir()
    output("javac", "--release", "17", "-cp", api, "-d", stubs, *STUBS.glob("*.java"))
    output("javac", "--release", "17", "-cp", os.pathsep.join(map(str, [api, stubs])), "-d", classes,
           HERE / "FrameProbe.java", HERE / "FrameFixture.java", HERE / "FrameMarker.java", HERE / "LaneCheck.java")
    probe = work / "probe.jar"
    output("jar", "cf", probe, "-C", classes, ".")
    output(tools / "d8", "--min-api", "37", "--lib", api, "--classpath", stubs, "--output", work, probe)
    apks = []
    for i in range(lanes):
        pkg = PACKAGE if i == 0 else PACKAGE + ".second"
        instrumentation = f'<instrumentation android:name="{PACKAGE}.FrameProbe" android:targetPackage="{TARGET}"/>' if i == 0 else ""
        manifest = work / "AndroidManifest.xml"
        manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}">
          <application android:label="Alamos frame benchmark" android:allowBackup="false">
            <uses-library android:name="com.android.extensions.computercontrol" android:required="true"/>
            <activity android:name="{PACKAGE}.FrameFixture" android:exported="true">
              <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
            </activity>
          </application>{instrumentation}</manifest>''')
        raw = work / f"unaligned-{i}.apk"
        apk = work / f"{pkg}.apk"
        output(tools / "aapt2", "link", "--manifest", manifest, "-I", api, "--min-sdk-version", "37",
               "--target-sdk-version", "37", "-o", raw)
        with zipfile.ZipFile(raw, "a") as archive:
            archive.write(work / "classes.dex", "classes.dex")
        output(tools / "zipalign", "-f", "4", raw, apk)
        output(tools / "apksigner", "sign", "--key", keys / "testkey.pk8", "--cert", keys / "testkey.x509.pem", apk)
        apks.append((pkg, apk))
    return apks


def latency(samples):
    values = sorted((s["callback_ns"] - s["start_ns"]) / 1e6 for s in samples)
    def percentile(p):
        return round(values[math.ceil(p * len(values)) - 1], 3) if values else None
    return {"count": len(values), "p50_ms": percentile(.50), "p95_ms": percentile(.95)}


def fresh(sample):
    return sample["code"] == -1 and sample.get("frame") == "fresh"


def displays(samples):
    lanes = {}
    for s in samples:
        if fresh(s):
            lanes.setdefault(s["lane"], set()).add(s["display"])
    return {lane: sorted(ids) for lane, ids in sorted(lanes.items())}


def separate_displays(samples, lanes):
    seen = displays(samples)
    ids = [found[0] for found in seen.values() if len(found) == 1]
    return len(seen) == lanes and len(ids) == lanes and len(set(ids)) == lanes


def summarize(samples):
    warm = [s for s in samples if s["index"] > 0]
    checks = [(s["checked_ns"] - s["callback_ns"]) / 1e3 for s in samples if s["code"] == -1]
    return {"requests": len(samples), "success": sum(fresh(s) for s in samples),
            "delivered": sum(s["code"] == -1 for s in samples),
            "frame_checks": dict(Counter(s["frame"] for s in samples if s["code"] == -1)),
            "displays": displays(samples),
            "max_check_us": round(max(checks), 1) if checks else None,
            "error_codes": dict(Counter(s["code"] for s in samples if s["code"] != -1)),
            "first_request": [{"lane": s["lane"], "code": s["code"],
                               "latency_ms": round((s["callback_ns"] - s["start_ns"]) / 1e6, 3)}
                              for s in samples if s["index"] == 0],
            "warm_success": latency([s for s in warm if fresh(s)]),
            "warm_all": latency(warm),
            "elapsed_ms": round((max(s["completed_ns"] for s in samples) - min(s["start_ns"] for s in samples)) / 1e6, 3)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial")
    parser.add_argument("--keys", required=True, type=Path, help="AOSP test keys for the installed emulator assistant")
    parser.add_argument("--lanes", type=int, choices=(1, 2), default=1)
    parser.add_argument("--frames", type=int, default=50, help="requests per lane, including the first request")
    parser.add_argument("--build-only", type=Path, help="build both test artifacts in an empty directory")
    parser.add_argument("--expect", choices=("measure", "busy", "pass"), default="measure")
    args = parser.parse_args()
    if not 2 <= args.frames <= 200:
        parser.error("--frames must be 2 through 200")
    if args.build_only:
        args.build_only.mkdir(exist_ok=True, parents=True)
        build(args.build_only.resolve(), args.keys, args.lanes)
        return
    if not args.serial:
        parser.error("--serial is required")
    adb = ["adb", "-s", args.serial]

    def shell(*cmd):
        return output(*adb, "shell", shlex.join(cmd))

    if shell("getprop", "ro.kernel.qemu") != "1" or shell("getprop", "ro.debuggable") != "1":
        raise SystemExit("Select a userdebug emulator.")
    if TARGET not in shell("cmd", "role", "get-role-holders", "android.app.role.ASSISTANT").splitlines():
        raise SystemExit("Alamos must hold the assistant role.")
    fingerprint = shell("getprop", "ro.build.fingerprint")
    run = uuid.uuid4().hex
    installed = []
    try:
        with tempfile.TemporaryDirectory() as temp:
            for pkg, apk in build(Path(temp), args.keys, args.lanes):
                if shell("pm", "list", "packages", pkg).splitlines().count("package:" + pkg):
                    raise SystemExit("Benchmark package already present: " + pkg)
                output(*adb, "install", "--no-incremental", apk)
                installed.append(pkg)
        response = shell("am", "instrument", "-w", "-r", "-e", "lanes", str(args.lanes), "-e", "frames",
                         str(args.frames), "-e", "run", run, PACKAGE + "/.FrameProbe")
        match = re.search(r"^INSTRUMENTATION_RESULT: samples=(\[.*\])$", response, re.M)
        if not match or "INSTRUMENTATION_CODE: -1" not in response:
            raise RuntimeError("Probe failed: " + response[-1600:])
        samples = json.loads(match[1])
        expected = {(i, j) for i in range(args.lanes) for j in range(args.frames)}
        if {(s["lane"], s["index"]) for s in samples} != expected or len(samples) != len(expected):
            raise RuntimeError("Probe returned incomplete frame timings")
        logs = shell("logcat", "-d", "-v", "brief", "AlamosFrameBench:I", "ComputerControlSession:W", "*:S")
        begin = "begin " + run
        end = "end " + run
        if begin not in logs or end not in logs:
            raise RuntimeError("Missing benchmark markers in logcat")
        window = logs.split(begin, 1)[1].split(end, 1)[0]
        busy = window.count("Cannot request screenshot: Window draw is already in progress")
        summary = summarize(samples)
        print(json.dumps({"fingerprint": fingerprint, "run": run, "lanes": args.lanes, "frames_per_lane": args.frames,
                          "framework_draw_busy": busy, "summary": summary, "samples": samples}, indent=2))
        if args.expect == "busy" and not (busy and summary["success"] < len(samples)):
            raise SystemExit("Draw-busy failure was not observed.")
        if args.expect == "pass" and (busy or summary["success"] != len(samples)
                                      or not separate_displays(samples, args.lanes)):
            raise SystemExit("A frame failed, was stale or came from another screen, or the framework reported a busy draw.")
    finally:
        for pkg in reversed(installed):
            output(*adb, "uninstall", pkg)


if __name__ == "__main__":
    main()
