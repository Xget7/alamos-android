import argparse
from contextlib import contextmanager
from dataclasses import dataclass
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time

BUILDER = Path(__file__).resolve().parent.parent
STATE = Path("/data/blue-build/mi9-preview")
LOCK = STATE / ".push.lock"
RECORD = STATE / "flashed.json"
HASHES = STATE / "image-hashes.json"
UNIT_RECORD = STATE / "build.unit"
LOGS = Path("/data/blue-build/logs")
PRODUCT = Path("/build/alamo-mi9-out/target/product/cepheus")
PREFIX = "out/target/product/cepheus/"
DEVICE = "cepheus"
JOB = "mi9"
BUILD_JOBS = "12"

DEFAULT_MODULES = ["AlamosAgent", "AlamosReceiptOcr", "AlamosCalendar", "AlamosDevice", "AlamosKeyboard", "AlamosMail",
                   "AlamosNotes", "com.android.extensions.computercontrol"]
BOOT_IMAGE_MODULE = "dex_bootjars"
MODULE_INFO_TARGET = "module-info"
BOOT_JAR = re.compile(r"system/framework/boot-(.+)\.vdex")
FRAMEWORK_JAR = re.compile(r"system/framework/([^/]+)\.jar")

PUSH_ROOTS = {"system", "system_ext", "product", "vendor", "odm"}
BOOT_ROOTS = {"root", "ramdisk", "vendor_ramdisk"}
RESTART_ROOTS = {"system", "system_ext", "product"}
RESTART_DIRS = {"app", "priv-app", "framework", "overlay", "fonts"}
RESTART_ETC = {"permissions", "sysconfig", "default-permissions", "preferred-apps"}
PROTOLOG = ".protolog.pb"
MOUNT_POINTS = {"/": "system", "/system": "system", "/system_ext": "system_ext", "/product": "product",
                "/vendor": "vendor", "/odm": "odm"}

PHYSICAL = ["boot", "dtbo", "vbmeta"]
LOGICAL = ["system", "system_ext", "product", "vendor", "odm"]
FLASH_ORDER = PHYSICAL + LOGICAL
ANDROID_WRITTEN = ["dtbo", "vbmeta"]
BLOCK_DEVICES = "/dev/block/by-name"
PHONE_SCRATCH = "/data/local/tmp"
WRITE_BLOCK_BYTES = 1048576
KERNEL_IMAGES = ["boot", "dtbo", "vendor"]
KERNEL_TARGETS = ["bootimage", "dtboimage", "vendorimage"]
KERNEL_TEST_TARGETS = ["bootimage"]
IMAGE_TARGETS = ["droid"]
OTA_TARGETS = ["bacon"]
VBMETA_MAGIC = b"AVB0"
VBMETA_FLAGS_OFFSET = 120
VBMETA_FLAGS_OFF = 3

BOOT_EVENT = "boot_progress_enable_screen"
BOOT_DEADLINE = 600
FASTBOOT_DEADLINE = 180
COMMAND_DEADLINE = 120
WRITE_DEADLINE = 300
PROGRESS = re.compile(r"^\[\s*\d+% \d+/\d+")

USB_NEEDED = ("Fastboot needs the phone on a USB cable at the builder. "
              "Wireless debugging cannot reach fastboot.")
TLS_MARK = "._adb-tls-connect."
TLS_HINT = "The phone uses wireless debugging. If it does not connect again, turn on wireless debugging on the phone."
ROOT_OFF = "disabled by system setting"
ROOT_HINT = ("adb root is off on the phone. Turn on Settings > System > Developer options > "
             "Rooted debugging, then run the update again.")
NOT_WRITTEN = ("{partition} on the phone does not hold the image after the write. Do not restart the phone. "
               "Run the update again.")
STALE_ODEX = ("The boot image changed. The odex files of other apps now run from vdex "
              "until the next images update.")


class UpdateError(Exception):
    pass


@dataclass(frozen=True)
class Device:
    serial: str
    state: str
    usb: bool
    device: str


@dataclass
class Plan:
    names: list
    push: list
    boot: list
    ignored: list

    @property
    def path(self):
        return "images" if self.boot else "push"

    @property
    def reboot(self):
        return needs_reboot(self.push)


def parse_adb_devices(text):
    devices = []
    for line in text.splitlines():
        fields = line.split()
        if len(fields) < 2 or line.startswith(("List of devices", "*")):
            continue
        attributes = dict(field.split(":", 1) for field in fields[2:] if ":" in field)
        devices.append(Device(fields[0], fields[1], "usb" in attributes, attributes.get("device", "")))
    return devices


def parse_fastboot_devices(text):
    return [line.split()[0] for line in text.splitlines() if line.strip()]


def choose_phone(devices, wanted=None):
    if wanted:
        match = [device for device in devices if device.serial == wanted]
        if not match:
            raise UpdateError(f"Phone {wanted} is not attached to adb on the builder.")
        if match[0].state != "device":
            raise UpdateError(f"Phone {wanted} is in state {match[0].state}, not device.")
        return match[0]
    phones = [device for device in devices if device.device == DEVICE and device.state == "device"]
    if not phones:
        raise UpdateError("No Mi 9 is attached to adb on the builder. Connect it by USB or wireless debugging.")
    usb = [phone for phone in phones if phone.usb]
    if len(usb) == 1:
        return usb[0]
    if len(phones) > 1:
        names = ", ".join(phone.serial for phone in phones)
        raise UpdateError(f"More than one Mi 9 is attached. Set ANDROID_SERIAL to one of: {names}.")
    return phones[0]


def phone_files(entry):
    return [path[len(PREFIX):] for path in entry.get("installed") or [] if path.startswith(PREFIX)]


def no_files_message(info, name):
    where = info[name].get("path") or []
    neighbours = sorted(other for other, entry in info.items()
                        if other != name and (entry.get("path") or []) == where and phone_files(entry))
    shown = ([other for other in neighbours if other.startswith(name)] or neighbours)[:10]
    message = f"{name} installs no files on the phone."
    if shown:
        message += f" Modules from {' '.join(where)} that install files: {', '.join(shown)}."
    return message


def installed_files(info, names):
    missing = [name for name in names if name not in info]
    if missing:
        raise UpdateError("Unknown modules: " + " ".join(missing))
    for name in names:
        if not phone_files(info[name]):
            raise UpdateError(no_files_message(info, name))
    files = set()
    for name in names:
        files.update(phone_files(info[name]))
        for required in info[name].get("required") or []:
            if required in info:
                files.update(phone_files(info[required]))
    return sorted(files)


def with_boot_image(info, names):
    if BOOT_IMAGE_MODULE in names or BOOT_IMAGE_MODULE not in info:
        return list(names)
    boot_jars = {match[1] for path in phone_files(info[BOOT_IMAGE_MODULE]) if (match := BOOT_JAR.fullmatch(path))}
    jars = {match[1] for name in names if name in info
            for path in phone_files(info[name]) if (match := FRAMEWORK_JAR.fullmatch(path))}
    return list(names) + [BOOT_IMAGE_MODULE] if jars & boot_jars else list(names)


def known_modules(info, names):
    return [name for name in names if name in info]


def build_targets(info, names):
    return list(names) if len(known_modules(info, names)) == len(names) else list(names) + [MODULE_INFO_TARGET]


def classify(path):
    root = path.split("/", 1)[0]
    if root in PUSH_ROOTS:
        return "push"
    if root in BOOT_ROOTS:
        return "boot"
    return "ignore"


def plan_push(info, names):
    groups = {"push": [], "boot": [], "ignore": []}
    for path in installed_files(info, names):
        groups[classify(path)].append(path)
    if not groups["push"] and not groups["boot"]:
        raise UpdateError(f"{' '.join(names)}: nothing to push. All installed files are outside the phone partitions.")
    return Plan(list(names), groups["push"], groups["boot"], groups["ignore"])


def restarts_framework(path):
    parts = path.split("/")
    if parts[0] not in RESTART_ROOTS or len(parts) < 3:
        return False
    if parts[1] in RESTART_DIRS:
        return True
    if parts[1] != "etc":
        return False
    if len(parts) == 3:
        return parts[2].endswith(PROTOLOG)
    return parts[2] in RESTART_ETC


def needs_reboot(paths):
    return not all(restarts_framework(path) for path in paths)


def is_boot_image_file(path):
    return path.startswith("system/framework/") and os.path.basename(path).startswith("boot")


def overlay_partitions(mounts):
    found = set()
    for line in mounts.splitlines():
        fields = line.split()
        if len(fields) >= 3 and fields[2] == "overlay" and fields[1] in MOUNT_POINTS:
            found.add(MOUNT_POINTS[fields[1]])
    return found


def flash_set(images, record, overlays, serial, flash_all=False):
    fresh = flash_all or record is None or record.get("serial") != serial
    known = {} if fresh else record.get("images", {})
    wanted = set(overlays) | set(() if record is None else record.get("overlays", []))
    return [partition for partition in FLASH_ORDER if partition in images
            and (fresh or known.get(partition) != images[partition] or partition in wanted)]


def flash_phases(targets):
    return ([partition for partition in targets if partition not in ANDROID_WRITTEN],
            [partition for partition in targets if partition in ANDROID_WRITTEN])


def first_field(text):
    fields = text.split()
    return fields[0] if fields else None


def load_json(path):
    try:
        return json.loads(path.read_text())
    except FileNotFoundError:
        return None


def write_json(path, data):
    scratch = path.with_name(path.name + ".tmp")
    scratch.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n")
    os.replace(scratch, path)


class Record:
    def __init__(self, store, serial):
        self.store = store
        data = load_json(store)
        if not data or data.get("serial") != serial:
            data = {"serial": serial, "images": {}, "overlays": []}
        self.data = data

    def mark_overlay(self, partitions):
        self.data["overlays"] = sorted(set(self.data["overlays"]) | set(partitions))
        write_json(self.store, self.data)

    def begin(self, partition):
        self.data["images"].pop(partition, None)
        write_json(self.store, self.data)

    def done(self, partition, digest):
        self.data["images"][partition] = digest
        self.data["overlays"] = [other for other in self.data["overlays"] if other != partition]
        write_json(self.store, self.data)


def vbmeta_flags(header):
    if header[:len(VBMETA_MAGIC)] != VBMETA_MAGIC:
        raise UpdateError("vbmeta.img has no AVB0 header.")
    return int.from_bytes(header[VBMETA_FLAGS_OFFSET:VBMETA_FLAGS_OFFSET + 4], "big")


def parse_getvar(text, name):
    match = re.search(rf"^{re.escape(name)}: (.*)$", text, re.MULTILINE)
    return match[1].strip() if match else None


def parse_root(text):
    return "off" if ROOT_OFF in text.lower() else "on"


def parse_remount(text):
    lowered = text.lower()
    if "reboot" in lowered:
        return "reboot"
    if "remount succeeded" in lowered:
        return "done"
    return "failed"


def parse_hashes(text):
    hashes = {}
    for line in text.splitlines():
        fields = line.strip().split(None, 1)
        if len(fields) == 2 and fields[1].startswith("/"):
            hashes[fields[1][1:]] = fields[0]
    return hashes


def progress_line(text):
    for line in reversed(text.splitlines()):
        if PROGRESS.match(line):
            return line.rstrip()
    return None


def parse_args(argv):
    parser = argparse.ArgumentParser(prog="mi9", description="Update the Mi 9 by the fastest path that is correct.")
    modes = parser.add_subparsers(dest="mode", required=True)
    push = modes.add_parser("push", help="build modules, then push only their changed files")
    push.add_argument("--plan", action="store_true", help="show the plan only: no build and no phone")
    push.add_argument("--build-only", action="store_true", help="build the modules and show the plan: no phone")
    push.add_argument("modules", nargs="*", help="build modules (default: the AlamOS apps)")
    kernel = modes.add_parser("kernel", help="build boot, dtbo and vendor, then flash the changed images")
    kernel.add_argument("--test", action="store_true", help="boot the new boot image one time and flash nothing")
    kernel.add_argument("--plan", action="store_true", help="show the plan only: no build and no phone")
    images = modes.add_parser("images", help="build all images, then flash the changed partitions in fastbootd")
    images.add_argument("--all", action="store_true", help="flash all partitions")
    images.add_argument("--plan", action="store_true", help="show the plan only: no build and no phone")
    images.add_argument("--build-only", action="store_true", help="build the images and show the plan: no phone")
    modes.add_parser("ota", help="start the full OTA build in the background")
    modes.add_parser("status", help="show the build unit, the build progress and the flash record")
    return parser.parse_args(argv)


class Clock:
    def __init__(self):
        self.start = time.monotonic()

    def phase(self, text):
        print(f"[{time.monotonic() - self.start:5.0f}s] {text}", flush=True)


def call(command, timeout=None, input=None, check=True, capture=True):
    stdin = {"input": input} if input is not None else {"stdin": subprocess.DEVNULL}
    try:
        result = subprocess.run(command, text=True, timeout=timeout, capture_output=capture, **stdin)
    except subprocess.TimeoutExpired:
        raise UpdateError(f"No result after {timeout} s: {shlex.join(command)}") from None
    if check and result.returncode != 0:
        detail = ((result.stderr or "") + (result.stdout or "")).strip() if capture else ""
        raise UpdateError(f"Command failed with status {result.returncode}: {shlex.join(command)}"
                          + (f"\n{detail}" if detail else ""))
    return result


class Adb:
    def __init__(self, serial):
        self.serial = serial

    def run(self, *args, timeout=COMMAND_DEADLINE, input=None, check=True):
        return call(["adb", "-s", self.serial, *args], timeout=timeout, input=input, check=check)

    def shell(self, script, timeout=COMMAND_DEADLINE, input=None, check=True):
        return self.run("shell", script, timeout=timeout, input=input, check=check).stdout

    def prop(self, name):
        return self.shell(f"getprop {name}").strip()


class Fastboot:
    def __init__(self, serial):
        self.serial = serial

    def run(self, *args, timeout=None, check=True, capture=True):
        return call(["fastboot", "-s", self.serial, *args], timeout=timeout, check=check, capture=capture)

    def getvar(self, name):
        result = self.run("getvar", name, timeout=FASTBOOT_DEADLINE, check=False)
        return parse_getvar(result.stderr + result.stdout, name)


@dataclass
class Phone:
    adb: Adb | None
    serial: str
    usb: bool


@contextmanager
def held_lock():
    STATE.mkdir(parents=True, exist_ok=True)
    with open(LOCK, "w") as handle:
        try:
            fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise UpdateError("Another phone update holds the push lock.") from None
        yield


def refuse_running_build():
    for name in ("soong_ui", "ninja"):
        if subprocess.run(["pgrep", "-x", name], stdout=subprocess.DEVNULL).returncode == 0:
            raise UpdateError(f"A build is running ({name}). Wait until it stops.")


def find_phone(need_usb):
    wanted = os.environ.get("ANDROID_SERIAL") or None
    devices = parse_adb_devices(call(["adb", "devices", "-l"]).stdout)
    in_adb = any(device.device == DEVICE and device.state == "device" for device in devices)
    if need_usb and not in_adb and not wanted:
        serials = parse_fastboot_devices(call(["fastboot", "devices"]).stdout)
        if len(serials) == 1:
            return Phone(None, serials[0], True)
        if len(serials) > 1:
            raise UpdateError("More than one phone is in fastboot mode. Keep only the Mi 9 connected.")
    device = choose_phone(devices, wanted)
    if need_usb and not device.usb:
        raise UpdateError(USB_NEEDED)
    adb = Adb(device.serial)
    return Phone(adb, adb.prop("ro.serialno"), device.usb)


def load_module_info():
    path = PRODUCT / "module-info.json"
    if not path.exists():
        raise UpdateError(f"{path} does not exist. Run the ota mode one time.")
    return json.loads(path.read_text())


def file_digest(path):
    with open(path, "rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def image_digests(partitions, remember=True):
    cache = load_json(HASHES) or {}
    digests = {}
    for partition in partitions:
        image = PRODUCT / f"{partition}.img"
        if not image.exists():
            raise UpdateError(f"{image} does not exist.")
        stat = image.stat()
        entry = cache.get(str(image))
        if entry and entry[0] == stat.st_mtime_ns and entry[1] == stat.st_size:
            digests[partition] = entry[2]
        else:
            digests[partition] = file_digest(image)
            cache[str(image)] = [stat.st_mtime_ns, stat.st_size, digests[partition]]
    if remember:
        write_json(HASHES, cache)
    return digests


def check_vbmeta():
    image = PRODUCT / "vbmeta.img"
    if not image.exists():
        raise UpdateError(f"{image} does not exist. Run the images or ota mode one time.")
    with open(image, "rb") as handle:
        flags = vbmeta_flags(handle.read(VBMETA_FLAGS_OFFSET + 4))
    if flags != VBMETA_FLAGS_OFF:
        raise UpdateError(f"vbmeta.img has flags {flags}. A flash of single partitions needs flags 3 "
                          "(hashtree and verification off). Use the ota mode.")
    return flags


def build(clock, targets, detach=False):
    clock.phase("Mount the source view")
    call(["bash", str(BUILDER / "mi9" / "mount-source.sh")], capture=False)
    clock.phase("Build " + " ".join(targets))
    env = dict(os.environ, ALAMOS_JOB=JOB, ALAMOS_BUILD_JOBS=os.environ.get("ALAMOS_BUILD_JOBS", BUILD_JOBS))
    if detach:
        env["ALAMOS_DETACH"] = "1"
    result = subprocess.run(["bash", str(BUILDER / "run-bounded.sh"), *targets], env=env, stdin=subprocess.DEVNULL)
    if result.returncode != 0:
        raise UpdateError("The build failed. Read the log that is named above.")


def wait_boot(clock, adb, since=None):
    clock.phase("Wait for the home screen")
    start = f"-T '{since}' " if since else ""
    try:
        adb.run("wait-for-device", "shell", f"logcat -b events {start}-m 1 {BOOT_EVENT}:I '*:S'",
                timeout=BOOT_DEADLINE)
    except UpdateError as error:
        if TLS_MARK in adb.serial:
            raise UpdateError(f"{error}\n{TLS_HINT}") from None
        raise
    clock.phase("Home screen is on")


def reboot(clock, adb):
    clock.phase("Reboot the phone")
    adb.run("reboot")
    adb.run("wait-for-disconnect")
    wait_boot(clock, adb)


def restart_framework(clock, adb):
    since = adb.shell("echo $(( $(date +%s) + 1 )).000").strip()
    clock.phase("Restart the Android framework")
    adb.shell("stop; start")
    wait_boot(clock, adb, since)


def become_root(adb):
    result = adb.run("root", check=False)
    if parse_root(result.stdout + result.stderr) == "off":
        raise UpdateError(ROOT_HINT)
    adb.run("wait-for-device")


def remount(clock, adb):
    clock.phase("Remount the partitions")
    become_root(adb)
    result = adb.run("remount", check=False)
    outcome = parse_remount(result.stdout + result.stderr)
    if outcome == "reboot":
        reboot(clock, adb)
        become_root(adb)
        result = adb.run("remount", check=False)
        outcome = parse_remount(result.stdout + result.stderr)
    if outcome != "done":
        raise UpdateError("adb remount failed:\n" + (result.stdout + result.stderr).strip())


def push(clock, phone, plan):
    adb = phone.adb
    missing = [path for path in plan.push if not (PRODUCT / path).exists()]
    if missing:
        raise UpdateError("The build did not make these files: " + " ".join(missing))
    remount(clock, adb)
    clock.phase(f"Compare {len(plan.push)} files")
    listing = "".join(f"/{path}\n" for path in plan.push)
    remote = parse_hashes(adb.shell("xargs sha256sum 2>/dev/null", input=listing, check=False))
    changed = [path for path in plan.push if remote.get(path) != file_digest(PRODUCT / path)]
    if not changed:
        clock.phase("The phone already has these files")
        return
    Record(RECORD, phone.serial).mark_overlay(sorted({path.split("/", 1)[0] for path in changed}))
    folders = sorted({os.path.dirname(path) for path in changed})
    adb.shell("xargs mkdir -p", input="".join(f"/{folder}\n" for folder in folders))
    clock.phase(f"Push {len(changed)} files")
    for path in changed:
        adb.run("push", str(PRODUCT / path), f"/{path}", timeout=None)
        print(f"  /{path}", flush=True)
    if any(is_boot_image_file(path) for path in changed):
        print(STALE_ODEX, flush=True)
    if needs_reboot(changed):
        reboot(clock, adb)
    else:
        restart_framework(clock, adb)


def enter_fastboot(clock, phone, userspace):
    fastboot = Fastboot(phone.serial)
    if phone.adb:
        clock.phase("Reboot to fastbootd" if userspace else "Reboot to the bootloader")
        phone.adb.run("reboot", "fastboot" if userspace else "bootloader")
    in_userspace = fastboot.getvar("is-userspace") == "yes"
    if in_userspace != userspace:
        clock.phase("Reboot to fastbootd" if userspace else "Reboot to the bootloader")
        fastboot.run("reboot", "fastboot" if userspace else "bootloader", timeout=FASTBOOT_DEADLINE)
        if (fastboot.getvar("is-userspace") == "yes") != userspace:
            raise UpdateError("The phone did not start fastbootd." if userspace
                              else "The phone did not start the bootloader.")
    product = fastboot.getvar("product")
    if product != DEVICE:
        raise UpdateError(f"The phone in fastboot reports product {product}, not {DEVICE}.")
    return fastboot


def write_from_android(clock, adb, partitions, images, record):
    clock.phase("Write " + " ".join(partitions) + " from Android")
    become_root(adb)
    for partition in partitions:
        image = PRODUCT / f"{partition}.img"
        size = image.stat().st_size
        device = f"{BLOCK_DEVICES}/{partition}"
        room = int(adb.shell(f"blockdev --getsize64 {device}").strip())
        if size > room:
            raise UpdateError(f"{image.name} has {size} bytes. {partition} on the phone has {room} bytes.")
        scratch = f"{PHONE_SCRATCH}/alamos-{partition}.img"
        adb.run("push", str(image), scratch, timeout=WRITE_DEADLINE)
        record.begin(partition)
        adb.shell(f"dd if={scratch} of={device} bs={WRITE_BLOCK_BYTES} conv=fsync && blockdev --flushbufs {device}",
                  timeout=WRITE_DEADLINE)
        written = first_field(adb.shell(f"head -c {size} {device} | sha256sum", timeout=WRITE_DEADLINE))
        adb.shell(f"rm {scratch}")
        if written != images[partition]:
            raise UpdateError(NOT_WRITTEN.format(partition=partition))
        record.done(partition, images[partition])


def flash(clock, phone, candidates, flash_all):
    check_vbmeta()
    images = image_digests(candidates)
    overlays = overlay_partitions(phone.adb.shell("cat /proc/mounts")) if phone.adb else set()
    if not phone.adb:
        print("The phone is in fastboot. The overlay list comes from the flash record only.", flush=True)
    targets = flash_set(images, load_json(RECORD), overlays, phone.serial, flash_all)
    if not targets:
        clock.phase("The phone already has these images")
        return
    in_fastbootd, in_android = flash_phases(targets)
    record = Record(RECORD, phone.serial)
    restart = False
    if in_android and phone.adb:
        write_from_android(clock, phone.adb, in_android, images, record)
        in_android, restart = [], True
    if in_fastbootd:
        clock.phase("Flash " + " ".join(in_fastbootd) + " in fastbootd")
        fastboot = enter_fastboot(clock, phone, userspace=True)
        for partition in in_fastbootd:
            expected = "yes" if partition in LOGICAL else "no"
            actual = fastboot.getvar(f"is-logical:{partition}")
            if actual != expected:
                raise UpdateError(f"fastbootd reports is-logical:{partition} as {actual}, not {expected}. "
                                  "The flash stopped before this partition.")
            record.begin(partition)
            fastboot.run("flash", partition, str(PRODUCT / f"{partition}.img"), capture=False)
            record.done(partition, images[partition])
        clock.phase("Reboot to Android")
        fastboot.run("reboot", timeout=FASTBOOT_DEADLINE)
        wait_boot(clock, Adb(phone.serial))
        restart = False
    if in_android:
        write_from_android(clock, Adb(phone.serial), in_android, images, record)
        restart = True
    if restart:
        reboot(clock, Adb(phone.serial))


def escalation(plan, phone):
    if plan.boot:
        return f"{plan.boot[0]} is part of a boot image."
    if phone.adb.prop("ro.debuggable") != "1":
        return "ro.debuggable is not 1, so adb cannot remount the partitions."
    return None


def update_by_images(clock, phone, reason):
    clock.phase(reason + " The update continues with the images mode.")
    if not phone.usb:
        raise UpdateError(USB_NEEDED)
    build(clock, IMAGE_TARGETS)
    flash(clock, phone, FLASH_ORDER, False)


def print_plan(plan):
    print("Modules: " + " ".join(plan.names))
    if plan.boot:
        print("Path: images, because these files are part of a boot image:")
        for path in plan.boot:
            print(f"  /{path}")
        return
    print("Path: push, then " + ("reboot" if plan.reboot else "restart the Android framework"))
    print(f"Files to compare with the phone: {len(plan.push)}")
    for path in plan.push:
        print(f"  /{path}")
    if plan.ignored:
        print(f"Files that are not on a phone partition and are not pushed: {len(plan.ignored)}")


def print_image_plan(candidates, flash_all):
    record = load_json(RECORD)
    serial = record.get("serial") if record else None
    try:
        print(f"vbmeta.img flags: {check_vbmeta()}")
    except UpdateError as error:
        print(error)
    targets = flash_set(image_digests(candidates, remember=False), record, set(), serial, flash_all)
    print(f"Flash record: phone {serial}" if record else "Flash record: none, so all images are flashed")
    print("Flash set from the images in the out folder now: " + (" ".join(targets) or "nothing"))
    print("Plan mode does not read the phone. Overlays that the record does not list are not shown.")


def push_mode(clock, args):
    modules = args.modules or DEFAULT_MODULES
    if args.plan:
        info = load_module_info()
        print_plan(plan_push(info, with_boot_image(info, modules)))
        return
    if args.build_only:
        with held_lock():
            refuse_running_build()
            info = load_module_info()
            names = with_boot_image(info, modules)
            build(clock, build_targets(info, names))
            print_plan(plan_push(load_module_info(), names))
        clock.phase("Done")
        return
    with held_lock():
        refuse_running_build()
        phone = find_phone(need_usb=False)
        info = load_module_info()
        names = with_boot_image(info, modules)
        reason = escalation(plan_push(info, known_modules(info, names)), phone)
        if reason:
            update_by_images(clock, phone, reason)
            return
        build(clock, build_targets(info, names))
        plan = plan_push(load_module_info(), names)
        if plan.boot:
            update_by_images(clock, phone, escalation(plan, phone))
            return
        push(clock, phone, plan)
    clock.phase("Done")


def kernel_mode(clock, args):
    if args.plan:
        if args.test:
            print("Build boot.img, then boot it one time with fastboot boot. Nothing is flashed.")
        else:
            print_image_plan(KERNEL_IMAGES, False)
        return
    with held_lock():
        refuse_running_build()
        phone = find_phone(need_usb=True)
        if not args.test:
            build(clock, KERNEL_TARGETS)
            flash(clock, phone, KERNEL_IMAGES, False)
            clock.phase("Done")
            return
        build(clock, KERNEL_TEST_TARGETS)
        fastboot = enter_fastboot(clock, phone, userspace=False)
        clock.phase("Boot the new boot image one time")
        fastboot.run("boot", str(PRODUCT / "boot.img"), capture=False)
        adb = Adb(phone.serial)
        wait_boot(clock, adb)
        clock.phase("Kernel: " + adb.shell("uname -r").strip())
        print("The next reboot starts the flashed boot image again. "
              "Kernel modules in /vendor come from the flashed vendor image.")


def images_mode(clock, args):
    if args.plan:
        print_image_plan(FLASH_ORDER, args.all)
        return
    with held_lock():
        refuse_running_build()
        if args.build_only:
            build(clock, IMAGE_TARGETS)
            print_image_plan(FLASH_ORDER, args.all)
            return
        phone = find_phone(need_usb=True)
        build(clock, IMAGE_TARGETS)
        flash(clock, phone, FLASH_ORDER, args.all)
    clock.phase("Done")


def ota_mode(clock, args):
    with held_lock():
        refuse_running_build()
        build(clock, OTA_TARGETS, detach=True)
        RECORD.unlink(missing_ok=True)
    print(f"When the build stops, install the zip in {PRODUCT} from the Lineage recovery (Apply update, ADB). "
          "The flash record is gone, so the next images or kernel update flashes all its partitions.")


def status_mode(clock, args):
    active = call(["systemctl", "--user", "list-units", "--plain", "--no-legend", "--state=active",
                   "blue-mi9-*"], check=False).stdout.split()
    print("Active Mi 9 units: " + (" ".join(name for name in active if name.startswith("blue-mi9")) or "none"))
    if UNIT_RECORD.exists():
        unit = UNIT_RECORD.read_text().strip()
        state = call(["systemctl", "--user", "show", unit, "-p", "ActiveState", "-p", "Result", "--value"],
                     check=False).stdout.split()
        log = LOGS / (unit.removesuffix(".service") + ".log")
        print(f"Last build: {unit} {' '.join(state)}")
        print(f"Log: {log}")
        if log.exists():
            with open(log, "rb") as handle:
                handle.seek(max(0, log.stat().st_size - 65536))
                print("Progress: " + (progress_line(handle.read().decode(errors="replace")) or "none"))
    record = load_json(RECORD)
    if record:
        print(f"Flash record: phone {record['serial']}, images {' '.join(sorted(record['images'])) or 'none'}, "
              f"overlays {' '.join(record['overlays']) or 'none'}")
    else:
        print("Flash record: none")


MODES = {"push": push_mode, "kernel": kernel_mode, "images": images_mode, "ota": ota_mode, "status": status_mode}


def main(argv=None):
    args = parse_args(argv)
    try:
        MODES[args.mode](Clock(), args)
    except UpdateError as error:
        print(f"mi9: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
