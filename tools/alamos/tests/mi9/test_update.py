import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest

path = Path(__file__).resolve().parents[2] / "builder" / "mi9" / "update.py"
spec = importlib.util.spec_from_file_location("mi9_update", path)
update = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = update
spec.loader.exec_module(update)

P = "out/target/product/cepheus/"


def module(installed=None, required=None, where="vendor/alamos/apps/X"):
    paths = None if installed is None else [f if f.startswith("out/") else P + f for f in installed]
    return {"installed": paths,
            "required": required, "path": [where]}


INFO = {
    "AlamosAgent": module(["system_ext/priv-app/AlamosAgent/AlamosAgent.apk",
                           "system_ext/priv-app/AlamosAgent/oat/arm64/AlamosAgent.odex"],
                          ["privapp-permissions-app.alamos.agent.xml"]),
    "privapp-permissions-app.alamos.agent.xml": module(
        ["system_ext/etc/permissions/privapp-permissions-app.alamos.agent.xml"], ["nested.xml"]),
    "nested.xml": module(["system_ext/etc/nested.xml"]),
    "framework": module(None, None, "frameworks/base"),
    "framework-minus-apex": module(["system/framework/framework.jar"], ["framework-res"], "frameworks/base"),
    "framework-res": module(["system/framework/framework-res.apk"], None, "frameworks/base"),
    "api-stubs-docs": module(["out/host/linux-x86/framework/api.jar"], None, "frameworks/base"),
    "services": module(["system/framework/services.jar", "system/framework/oat/arm64/services.odex"],
                       None, "frameworks/base/services"),
    "dex_bootjars": module(["system/framework/boot-framework.vdex", "system/framework/arm64/boot-framework.oat",
                            "system/framework/boot.vdex", "system/framework/boot-ims-common.vdex"],
                           None, "build/soong"),
    "init_second_stage": module(["system/bin/init"], ["init.rc"], "system/core/init"),
    "init.rc": module(["system/etc/init/hw/init.rc"], None, "system/core/rootdir"),
    "adbd_root_props": module(["ramdisk/system/etc/ramdisk/build.prop"], None, "build"),
    "host_tool": module([], None, "tools/x"),
    "symbols_only": module(["symbols/system/lib64/libx.so", "obj/X/x.o"], None, "x"),
}


class DevicesTest(unittest.TestCase):
    TEXT = ("List of devices attached\n"
            "adb-ec77bb25-bBBs5j._adb-tls-connect._tcp device product:lineage_cepheus model:MI_9 "
            "device:cepheus transport_id:71\n"
            "ec77bb25               device usb:1-4 product:lineage_cepheus model:MI_9 device:cepheus "
            "transport_id:72\n"
            "emulator-5554          device product:sdk model:sdk device:emu64a transport_id:1\n"
            "1234abcd               unauthorized usb:1-3 transport_id:9\n")

    def test_parses_state_transport_and_device(self):
        devices = update.parse_adb_devices(self.TEXT)
        self.assertEqual(len(devices), 4)
        self.assertEqual(devices[1], update.Device("ec77bb25", "device", True, "cepheus"))
        self.assertFalse(devices[0].usb)
        self.assertEqual(devices[3].state, "unauthorized")

    def test_prefers_usb_for_the_same_phone(self):
        phone = update.choose_phone(update.parse_adb_devices(self.TEXT))
        self.assertEqual(phone.serial, "ec77bb25")

    def test_uses_wireless_when_no_usb(self):
        lines = self.TEXT.splitlines()
        phone = update.choose_phone(update.parse_adb_devices("\n".join([lines[0], lines[1]])))
        self.assertFalse(phone.usb)

    def test_honors_wanted_serial(self):
        wanted = "adb-ec77bb25-bBBs5j._adb-tls-connect._tcp"
        phone = update.choose_phone(update.parse_adb_devices(self.TEXT), wanted)
        self.assertEqual(phone.serial, wanted)

    def test_refuses_missing_and_ambiguous(self):
        with self.assertRaisesRegex(update.UpdateError, "No Mi 9"):
            update.choose_phone(update.parse_adb_devices("List of devices attached\n"))
        two = self.TEXT + "ffff0000 device usb:1-5 product:lineage_cepheus device:cepheus transport_id:80\n"
        with self.assertRaisesRegex(update.UpdateError, "ANDROID_SERIAL"):
            update.choose_phone(update.parse_adb_devices(two))
        with self.assertRaisesRegex(update.UpdateError, "not attached"):
            update.choose_phone(update.parse_adb_devices(self.TEXT), "nothere")

    def test_parses_fastboot_devices(self):
        self.assertEqual(update.parse_fastboot_devices("ec77bb25\tfastboot\nabc\t fastbootd\n\n"),
                         ["ec77bb25", "abc"])


class InstalledFilesTest(unittest.TestCase):
    def test_follows_direct_required_only(self):
        files = update.installed_files(INFO, ["AlamosAgent"])
        self.assertEqual(files, ["system_ext/etc/permissions/privapp-permissions-app.alamos.agent.xml",
                                 "system_ext/priv-app/AlamosAgent/AlamosAgent.apk",
                                 "system_ext/priv-app/AlamosAgent/oat/arm64/AlamosAgent.odex"])

    def test_unknown_module(self):
        with self.assertRaisesRegex(update.UpdateError, "Unknown modules: Nope"):
            update.installed_files(INFO, ["AlamosAgent", "Nope"])

    def test_module_without_phone_files_names_installing_neighbours(self):
        with self.assertRaises(update.UpdateError) as caught:
            update.installed_files(INFO, ["framework"])
        message = str(caught.exception)
        self.assertIn("framework installs no files on the phone", message)
        self.assertIn("framework-minus-apex", message)
        self.assertIn("framework-res", message)
        self.assertNotIn("api-stubs-docs", message)

    def test_boot_image_follows_boot_jars(self):
        self.assertEqual(update.with_boot_image(INFO, ["framework-minus-apex"]),
                         ["framework-minus-apex", "dex_bootjars"])
        self.assertEqual(update.with_boot_image(INFO, ["services"]), ["services"])
        self.assertEqual(update.with_boot_image(INFO, ["framework-minus-apex", "dex_bootjars"]),
                         ["framework-minus-apex", "dex_bootjars"])
        self.assertEqual(update.with_boot_image(INFO, ["Nope"]), ["Nope"])


class ClassifyTest(unittest.TestCase):
    def test_roots(self):
        self.assertEqual(update.classify("system_ext/priv-app/A/A.apk"), "push")
        self.assertEqual(update.classify("vendor/lib64/libx.so"), "push")
        self.assertEqual(update.classify("odm/etc/x"), "push")
        self.assertEqual(update.classify("ramdisk/system/etc/ramdisk/build.prop"), "boot")
        self.assertEqual(update.classify("root/init.rc"), "boot")
        self.assertEqual(update.classify("symbols/system/lib64/libx.so"), "ignore")
        self.assertEqual(update.classify("obj/X/x.o"), "ignore")
        self.assertEqual(update.classify("recovery/root/init.rc"), "ignore")

    def test_plan_groups_files_and_picks_the_path(self):
        plan = update.plan_push(INFO, ["AlamosAgent", "symbols_only"])
        self.assertEqual(plan.path, "push")
        self.assertEqual(len(plan.push), 3)
        self.assertEqual(plan.ignored, ["obj/X/x.o", "symbols/system/lib64/libx.so"])
        self.assertFalse(plan.reboot)
        boot = update.plan_push(INFO, ["AlamosAgent", "adbd_root_props"])
        self.assertEqual(boot.path, "images")
        self.assertEqual(boot.boot, ["ramdisk/system/etc/ramdisk/build.prop"])

    def test_plan_refuses_a_module_with_only_ignored_files(self):
        with self.assertRaisesRegex(update.UpdateError, "nothing to push"):
            update.plan_push(INFO, ["symbols_only"])


class RestartTest(unittest.TestCase):
    def test_app_framework_and_permission_files_restart_the_framework(self):
        self.assertFalse(update.needs_reboot([
            "system_ext/priv-app/A/A.apk", "system/framework/framework.jar",
            "system/framework/arm64/boot-framework.oat", "product/overlay/X.apk",
            "system_ext/etc/permissions/a.xml", "system_ext/etc/default-permissions/a.xml",
            "system_ext/etc/wmshell.protolog.pb", "system/app/B/B.apk"]))

    def test_native_init_vendor_and_apex_files_reboot(self):
        for path in ["system/bin/surfaceflinger", "system/lib64/libion.so", "system/etc/init/x.rc",
                     "vendor/lib/modules/x.ko", "odm/etc/x.xml", "system/apex/com.android.art.apex",
                     "system/etc/selinux/plat_sepolicy.cil", "system/etc/vintf/manifest.xml",
                     "system_ext/etc/nested.xml"]:
            self.assertTrue(update.needs_reboot(["system/app/A/A.apk", path]), path)


class OverlayTest(unittest.TestCase):
    def test_overlay_mounts_map_to_partitions(self):
        mounts = ("/dev/block/dm-0 / erofs ro 0 0\n"
                  "overlay / overlay ro,lowerdir=/,upperdir=/mnt/scratch/overlay/system/upper 0 0\n"
                  "overlay /system_ext overlay ro,lowerdir=/system_ext 0 0\n"
                  "overlay /vendor overlay ro 0 0\n"
                  "overlay /apex/x overlay ro 0 0\n"
                  "tmpfs /dev tmpfs rw 0 0\n")
        self.assertEqual(update.overlay_partitions(mounts), {"system", "system_ext", "vendor"})


class FlashSetTest(unittest.TestCase):
    IMAGES = {"boot": "b1", "dtbo": "d1", "vbmeta": "v1", "system": "s1", "system_ext": "e1",
              "product": "p1", "vendor": "n1", "odm": "o1"}

    def record(self, **changes):
        record = {"serial": "ec77bb25", "images": dict(self.IMAGES), "overlays": []}
        record.update(changes)
        return record

    def test_without_record_everything_in_order(self):
        self.assertEqual(update.flash_set(self.IMAGES, None, set(), "ec77bb25"), update.FLASH_ORDER)

    def test_matching_record_flashes_nothing(self):
        self.assertEqual(update.flash_set(self.IMAGES, self.record(), set(), "ec77bb25"), [])

    def test_changed_images_and_overlays(self):
        images = dict(self.IMAGES, system="s2", vbmeta="v2")
        record = self.record(overlays=["product"])
        self.assertEqual(update.flash_set(images, record, {"system_ext"}, "ec77bb25"),
                         ["vbmeta", "system", "system_ext", "product"])

    def test_other_phone_or_all_flashes_everything(self):
        self.assertEqual(update.flash_set(self.IMAGES, self.record(), set(), "other"), update.FLASH_ORDER)
        self.assertEqual(update.flash_set(self.IMAGES, self.record(), set(), "ec77bb25", flash_all=True),
                         update.FLASH_ORDER)

    def test_only_candidate_images_count(self):
        images = {"boot": "b2", "dtbo": "d1", "vendor": "n1"}
        record = self.record(overlays=["system", "vendor"])
        self.assertEqual(update.flash_set(images, record, set(), "ec77bb25"), ["boot", "vendor"])

    def test_fastbootd_gets_boot_and_the_logical_partitions_and_android_gets_the_rest(self):
        self.assertEqual(update.flash_phases(update.FLASH_ORDER),
                         (["boot", "system", "system_ext", "product", "vendor", "odm"], ["dtbo", "vbmeta"]))
        self.assertEqual(update.flash_phases(["boot", "vendor"]), (["boot", "vendor"], []))
        self.assertEqual(update.flash_phases(["vbmeta"]), ([], ["vbmeta"]))

    def test_no_logical_partition_is_written_from_android(self):
        self.assertEqual(set(update.ANDROID_WRITTEN) & set(update.LOGICAL), set())
        self.assertEqual(update.flash_phases(update.LOGICAL)[1], [])

    def test_reads_the_digest_of_a_partition(self):
        self.assertEqual(update.first_field("ac93b2d2  -\n"), "ac93b2d2")
        self.assertIsNone(update.first_field("\n"))

    def test_record_forgets_a_partition_before_its_flash(self):
        with tempfile.TemporaryDirectory() as scratch:
            store = Path(scratch) / "flashed.json"
            record = update.Record(store, "ec77bb25")
            record.mark_overlay(["system"])
            record.begin("system")
            self.assertNotIn("system", json.loads(store.read_text())["images"])
            record.done("system", "s9")
            saved = json.loads(store.read_text())
            self.assertEqual(saved, {"serial": "ec77bb25", "images": {"system": "s9"}, "overlays": []})
            self.assertEqual(update.Record(store, "other").data["images"], {})


class ParseTest(unittest.TestCase):
    def test_vbmeta_flags(self):
        header = b"AVB0" + bytes(116) + (3).to_bytes(4, "big") + bytes(8)
        self.assertEqual(update.vbmeta_flags(header), 3)
        with self.assertRaisesRegex(update.UpdateError, "vbmeta"):
            update.vbmeta_flags(b"NOPE" + bytes(124))

    def test_getvar(self):
        text = "is-userspace: yes\nFinished. Total time: 0.001s\n"
        self.assertEqual(update.parse_getvar(text, "is-userspace"), "yes")
        self.assertEqual(update.parse_getvar("is-logical:system: no\n", "is-logical:system"), "no")
        self.assertIsNone(update.parse_getvar("FAILED (remote: 'unknown variable')\n", "is-userspace"))

    def test_remount(self):
        self.assertEqual(update.parse_remount("Using overlayfs for /system\nRemount succeeded\n"), "done")
        self.assertEqual(update.parse_remount("Overlayfs enabled.\nNow reboot your device for settings to "
                                              "take effect\nRemount succeeded\n"), "reboot")
        self.assertEqual(update.parse_remount("remount failed\n"), "failed")

    def test_root(self):
        self.assertEqual(update.parse_root("ADB Root access is disabled by system setting - enable in "
                                           "Settings -> System -> Developer options\n"), "off")
        self.assertEqual(update.parse_root("restarting adbd as root\n"), "on")
        self.assertEqual(update.parse_root("adbd is already running as root\n"), "on")

    def test_remote_hashes(self):
        text = "aa  /system/a\r\nbb  /system_ext/b c\n\n"
        self.assertEqual(update.parse_hashes(text), {"system/a": "aa", "system_ext/b c": "bb"})

    def test_progress_line(self):
        log = "x\n[ 10% 1/10] a\n[ 99% 9/10 1s remaining] b\nbuild completed successfully\n"
        self.assertEqual(update.progress_line(log), "[ 99% 9/10 1s remaining] b")
        self.assertIsNone(update.progress_line("nothing"))

    def test_mode_parsing(self):
        args = update.parse_args(["push", "--plan", "A", "B"])
        self.assertEqual((args.mode, args.plan, args.modules), ("push", True, ["A", "B"]))
        args = update.parse_args(["push", "--build-only", "A"])
        self.assertEqual((args.mode, args.plan, args.build_only, args.modules), ("push", False, True, ["A"]))
        self.assertEqual(update.parse_args(["push"]).modules, [])
        self.assertTrue(update.parse_args(["kernel", "--test"]).test)
        self.assertTrue(update.parse_args(["images", "--all"]).all)
        self.assertTrue(update.parse_args(["images", "--build-only"]).build_only)
        self.assertEqual(update.parse_args(["ota"]).mode, "ota")


class NewModuleTest(unittest.TestCase):
    INFO = {"AlamosAgent": {}, "DeskClock": {}}

    def test_known_modules_build_alone(self):
        self.assertEqual(update.build_targets(self.INFO, ["AlamosAgent", "DeskClock"]), ["AlamosAgent", "DeskClock"])

    def test_a_new_module_builds_with_the_module_index(self):
        self.assertEqual(update.build_targets(self.INFO, ["AlamosAgent", "AlamosDevice"]),
                         ["AlamosAgent", "AlamosDevice", update.MODULE_INFO_TARGET])

    def test_the_plan_before_the_build_has_only_known_modules(self):
        self.assertEqual(update.known_modules(self.INFO, ["AlamosDevice", "DeskClock"]), ["DeskClock"])


if __name__ == "__main__":
    unittest.main()
