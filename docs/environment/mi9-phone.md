# Mi 9 phone

The Xiaomi Mi 9 (codename `cepheus`) runs LineageOS 24.0 `userdebug` with the AlamOS product, for epic PHONE.
The Ubuntu builder makes its images; [build-infrastructure.md](build-infrastructure.md) describes the builder.
`tools/alamos/mi9.sh` updates the phone by the fastest path that is correct.
A full OTA is necessary only for a clean install.

## Phone partitions

- The phone is A-only and has retrofit dynamic partitions.
  It has no partition with the name `super`.
  The super block devices are `system`, `vendor` and `cust`, and `system` holds the super metadata.
- Logical partitions: `system`, `system_ext`, `product`, `vendor`, `odm`.
  Physical partitions: `boot`, `dtbo`, `vbmeta`, `recovery`.
- The recovery contains fastbootd, the fastboot server in user space.
  Only fastbootd can flash a logical partition.
- The fastbootd of this recovery knows `boot` and the logical partitions.
  It does not know `dtbo` and `vbmeta`.
  The update tool writes these two from Android, as root, to `/dev/block/by-name/`.
  The SELinux policy of fastbootd lets it write the block devices with the labels of `boot`, `system`, `userdata`, `metadata`, `misc`, `cache` and the super devices.
  The device policy labels `dtbo_a`, `dtbo_b`, `vbmeta_a` and `vbmeta_b`, but this phone has no slots and its partitions have the names `dtbo` and `vbmeta`.
- **Never flash a logical partition from the bootloader fastboot.**
  In the bootloader, `system` is the raw block device that holds the super metadata.
- The bootloader fastboot does not work from the builder.
  The bootloader answered one query and then no other command, also not `reboot` (2026-12-07).
  Hold the power button of the phone until it restarts.
- The build signs `vbmeta.img` with flags 3 (hashtree off, verification off); see `avb_vbmeta_args` in `misc_info.txt`.
  Thus the bootloader checks no partition digest, a flash of one partition boots, and `adb remount` can put an overlay on a partition.
- `zz-debuggable-userdebug.patch` keeps `ro.debuggable=1` on `userdebug`, so `adb root` and `adb remount` work.

## Update modes

Run `tools/alamos/mi9.sh <mode>` on the Mac.
The script copies `tools/alamos/builder/` to `/data/blue-build/blue/`, copies `os/vendor/alamos` by content to `/data/blue-build/mi9-preview/vendor-blue/`, and runs `python3 /data/blue-build/blue/mi9/update.py <mode>` on the builder.
`status` and `--plan` do not copy `os/vendor/alamos`.

| Mode | Build targets | Phone step |
| --- | --- | --- |
| `push [<module>...]` | the modules; also `dex_bootjars` when a module installs a boot jar | push the changed files over adb, then restart the framework or reboot |
| `kernel` | `bootimage dtboimage vendorimage` | write the changed image of `dtbo` from Android, and flash the changed images of `boot` and `vendor` in fastbootd |
| `kernel --test` | `bootimage` | boot `boot.img` one time with `fastboot boot`; flash nothing |
| `images [--all]` | `droid` | write the changed images of `dtbo` and `vbmeta` from Android, and flash the other changed partitions in fastbootd |
| `ota` | `bacon`, in the background | none |
| `status` | none | none; show the last unit, its progress and the flash record |

- `push --build-only` builds the modules and shows the plan.
  It does not read the phone and does not change it.
- `images --build-only` builds the images and shows the flash set.
  It does not read the phone and does not change it.
- `push`, `kernel` and `images` accept `--plan`.
  The tool then shows what it builds, pushes or flashes, from the out folder as it is now.
  It does not build and does not read the phone.
- Without modules, `push` updates the AlamOS apps: `AlamosAgent`, `AlamosReceiptOcr`, `AlamosCalendar`, `AlamosDevice`, `AlamosKeyboard`, `AlamosMail`, `AlamosNotes` and `com.android.extensions.computercontrol`.
- Set `ANDROID_SERIAL` when more than one Mi 9 is attached to the builder.
- Each step prints the seconds since the start of the run.

### push

1. The tool reads `module-info.json`.
   It collects the files that each module and its direct `required` modules install on the phone partitions.
   A module that installs no file on the phone stops the run.
   The message names the modules from the same source path that install files, for example `framework-minus-apex` for `framework`.
2. When a module installs `system/framework/<name>.jar` and the boot image contains `boot-<name>`, the tool adds `dex_bootjars`.
   Without a new boot image, ART rejects the old one and starts without a boot image.
3. The tool continues with the `images` mode when a file is in a boot image (`root`, `ramdisk`) or when `ro.debuggable` is not 1.
4. The tool builds the modules, then runs `adb root` and `adb remount`.
   When `module-info.json` does not list a module yet, the tool also builds the target `module-info`, so the push plan has the files of the new module.
   LineageOS allows `adb root` only when Settings > System > Developer options > Rooted debugging is on.
   After a flash that formats data, turn it on once; the tool stops with this instruction when it is off.
   On the first remount, adb can ask for a reboot to enable overlayfs.
   The tool then reboots and remounts again.
5. The tool compares the SHA-256 of each file with the file on the phone and pushes only the changed files.
6. When all changed files are apps, framework files, overlays, fonts, permission files or protolog files on `system`, `system_ext` or `product`, the tool restarts the Android framework with `stop` and `start`.
   All other files need a reboot: native libraries, binaries, init and VINTF files, APEX files, and all files on `vendor` and `odm`.
7. A new boot image makes the odex files of other apps stale.
   These apps run from vdex until the next `images` update.

### kernel and images

1. The phone must be on a USB cable at the builder.
   Wireless debugging cannot reach fastboot.
2. The tool builds, then stops when `vbmeta.img` does not have flags 3.
3. The tool finds the flash set.
   It contains each partition whose image SHA-256 differs from the flash record, and each partition with an overlay.
   The overlays come from `/proc/mounts` on the phone and from the flash record.
   Without a record, for another phone, or with `--all`, the flash set contains all partitions of the mode.
4. When the set contains `dtbo` or `vbmeta`, the tool writes them from Android.
   It runs `adb root`, pushes the image to `/data/local/tmp/`, and copies it with `dd` to `/dev/block/by-name/<partition>`.
   Then it reads the partition again and compares the SHA-256 with the image.
   When they differ, the tool stops and tells you not to restart the phone.
5. The tool reboots the phone to fastbootd and checks `is-userspace`, `product` and `is-logical:<partition>`.
   Then it flashes the partitions of the set that fastbootd knows, in this order: `boot`, `system`, `system_ext`, `product`, `vendor`, `odm`.
   When fastbootd flashes a partition, it also removes the overlay of that partition.
6. The tool reboots the phone to Android.
   When the phone was in fastboot at the start, the tool does step 4 now and reboots again.

- User data stays.
- The tool never flashes `recovery` and never runs `update-super`.
  When the new images do not fit in the free space of the super partitions, use the `ota` mode.
- The `images` mode flashes `vbmeta` when it changed, so the phone has the same vbmeta as after an OTA install of that build.
  The `kernel` mode does not build `vbmeta.img`, because `vbmetaimage` builds all images.
  With flags 3 the bootloader does not use the digests in vbmeta, so the old vbmeta also boots a new boot image.
- `kernel --test` reboots to the bootloader and boots `boot.img` one time.
  It is the only mode that uses the bootloader fastboot.
  The next reboot starts the flashed boot image again.
  Kernel modules in `/vendor/lib/modules` come from the flashed vendor image, so use `kernel` without `--test` when module code changed.

### ota

- The tool starts `bacon` as a detached unit, then deletes the flash record.
- Install `lineage-24.0-<date>-UNOFFICIAL-cepheus.zip` from the Lineage recovery (Apply update, ADB).
- Because the record is gone, the next `kernel` or `images` update flashes all its partitions one time.

### Waits

The tool waits for events, not for a time.

- Home screen: the first `boot_progress_enable_screen` event in the event log (`logcat -b events -m 1`).
  After a framework restart, `logcat -T` reads from one second after the phone time before `stop`, so an older event does not count.
- Reboot: `adb wait-for-disconnect`, then `adb wait-for-device`.
- Fastboot: `fastboot -s <serial>` waits until the phone is in fastboot.

Deadlines only stop a failed wait: 600 s for the home screen, 180 s for fastboot, and 120 s for one adb command.
With wireless debugging, the phone can lose the connection after a restart or a reboot; then turn on wireless debugging on the phone again.

### Guards

- One update at a time: the tool holds `/data/blue-build/mi9-preview/.push.lock` for the full run.
- The tool does not start while `soong_ui` or `ninja` runs.
- `run-bounded.sh` refuses to start while a `blue-*` unit is active, and holds `/data/blue-build/build.lock`.
- `mi9/build.sh` runs `check-flags.sh` after `lunch` and before the targets.

### State files

All state files are in `/data/blue-build/mi9-preview/`.

- `build.unit`: the name of the last unit.
- `flashed.json`: the flash record.
  It holds the phone `ro.serialno`, the SHA-256 of each image that the tool flashed, and the partitions with an overlay from a push.
  The tool removes a partition from the record before it flashes the partition and adds it after the flash, so the next run flashes an interrupted partition again.
- `image-hashes.json`: the SHA-256 of each image, keyed by path, modification time and size.
- `vendor-blue/`: the copy of `os/vendor/alamos` that the build uses.

## Build job

- The source is a squashfs archive, `~/.local/share/alamo-mi9-build/source.sqfs`, read through `squashfuse_ll`.
  A fuse-overlayfs view at `~/.local/share/alamo-mi9-build/view` writes its changes to `/build/alamo-mi9-source/upper`.
- `mi9/mount-source.sh` mounts the archive and the view.
  `mi9/unmount-source.sh` unmounts them and refuses while a build runs.
  A FUSE mount must start outside the systemd unit of the build, so `update.py` mounts before it starts the unit, and `mi9/build.sh` only checks the mount.
- The output is `/build/alamo-mi9-out`; the view links `out` to it.
  The lunch target is `lineage_cepheus-cp2a-userdebug`.
- `tools/alamos/builder/jobs.txt` has the job `mi9`: script `mi9/build.sh`, unit record `mi9-preview/build.unit`, a 4 GiB reserve on `/build`, and the memory limits of the other jobs.
  `update.py` sets `ALAMOS_BUILD_JOBS=12` when the environment does not set it.
- `mi9/build.sh` does these steps in the view:
  1. It copies `/data/blue-build/mi9-preview/vendor-blue/` to `vendor/alamos` by content and deletes files that are not in the copy.
  2. It applies the series in `mi9/patches/` with `apply-patches.sh`.
  3. `mi9/lineage-vendor.sh` regenerates `vendor/xiaomi/sm8150-common` with the device tree's `extract-files.py`, from the blobs of TheMuppets commit `e982703eb8217900edaf327d49fa22ab4ee8d180` (`lineage-24.0`).
     It writes the stamp `.blue-extract` with a hash of the inputs and of the result, and extracts again only when one of them differs.
     Never edit the generated vendor files by hand.
  4. For all targets except `bacon`, it sets `BUILD_DATETIME` to `ro.build.date.utc` of the current `system/build.prop`.
     Without this, each build writes a new date into the `build.prop` files, all images change, and each `images` update flashes all partitions.
  5. It runs `lunch`, checks that the product is `cepheus`, runs `check-flags.sh`, then runs `m` with the targets.
     `lunch` writes the files in `out/soong/release-config/` again on each run.
     When the content of a file does not change, `build.sh` puts back its old modification time.
     Without this, Kati regenerates the build files on the next `m`, and each `push` takes about 3 minutes more.
- `ro.lineage.version` in `product/etc/build.prop` contains the build day, from `$(shell date)` in `vendor/lineage/config/version.mk`.
  Thus the first `droid` build of a day changes `product.img`.

## Patch series

`mi9/patches/` has one folder for each project of the tree, such as `packages__apps__Launcher3` for `packages/apps/Launcher3`.
`apply-patches.sh` applies the patches of a project in the order of their file names.
A patch can thus change lines that an earlier patch of the same project changed; the `zz-` prefix puts a patch last.
Keep each patch byte for byte as the builder tree has it: `apply-patches.sh` finds the applied part of a series by a reverse apply, and a changed patch stops the build.

| Patch | Change |
| --- | --- |
| `device__xiaomi__cepheus/alamos-product.patch` | `lineage_cepheus.mk` includes `vendor/alamos/products/alamos.mk` |
| `device__xiaomi__cepheus/kernel-cross-target.patch` | the kernel build gets the `aarch64-linux-gnu-` and `arm-linux-gnueabi-` cross prefixes, so Clang selects its ARM target |
| `device__xiaomi__cepheus/kernel-toolchain.patch` | Clang `r547379` and the `ufdt_apply_overlay` test tool for the kernel |
| `device__xiaomi__cepheus/zz-native-navigation.patch` | `persist.sys.alamos.system_bar=false`, so the phone keeps the native gesture bar |
| `device__xiaomi__cepheus/zz-with-google-apps.patch` | `lineage_cepheus.mk` inherits `vendor/gapps/arm64/arm64-vendor.mk`, so the images hold the Google apps |
| `device__xiaomi__sm8150-common/remove-wifi-display.patch` | removes the Wi-Fi Display blobs, their fixups, the Wi-Fi Display HAL from the vendor manifest and the Wi-Fi Display overlay values |
| `device__xiaomi__sm8150-common/zz-no-blur.patch` | `ro.surface_flinger.supports_background_blur=0` |
| `kernel__xiaomi__sm8150/host-openssl-signing-tools.patch` | `sign-file` and `extract-cert` use the host OpenSSL headers and library |
| `packages__apps__Launcher3/launcher-alamo-phone.patch` | the Alamo launcher look for the phone |
| `vendor__gapps/alamos-is-the-assistant.patch` | removes `config_defaultAssistant` from `GmsOverlay`, so the value of the AlamOS overlay stays |
| `vendor__lineage/sanitize-sched-param.patch` | removes `struct sched_param` from the kernel headers copy, because Bionic declares it |
| `vendor__lineage/zz-debuggable-userdebug.patch` | `userdebug` stays debuggable |
| `packages__apps__Launcher3/zz-alamos-bar-switch.patch` | the taskbar shows the AlamOS bar only in gesture navigation, on the primary display, when `persist.sys.alamos.system_bar` is not `false` |
| `packages__apps__Launcher3/zz-swipe-home-closes-system-windows.patch` | the swipe up over the home screen closes the system windows, so it closes the Alamos screen |

The phone has no Wi-Fi Display (screen casting).

## Google apps

- The images hold the Google apps of MindTheGapps.
  The source is the project `vendor/gapps` of the Lineage local manifest, and its makefile `arm64-vendor.mk` names the packages.
  No step installs them by hand, and a flash of `system`, `system_ext` or `product` keeps them.
- `GmsOverlay` is a static overlay on the framework with priority 1337.
  It sets the default packages for Google roles, for example the speech recognizer and the wellbeing app.
- AlamosAgent is the default assistant: `config_defaultAssistant` is `app.alamos.agent`.
  The framework gives the built-in assistant its screen automation access without a consent screen only when this value names the agent.
  Check the value on the phone:

  ```sh
  adb -s <serial> shell cmd overlay lookup android android:string/config_defaultAssistant
  ```

## Phone checks

`tools/alamos/tests/mi9/phone_alamos_window.py` runs on the phone that `ANDROID_SERIAL` names, with `adb` on the path.
It opens the Alamos screen over the home screen and makes sure that a swipe up from the bottom edge closes it.
It starts a silent listening turn and makes sure that the Alamos screen shows the hearing row.

```sh
ANDROID_SERIAL=<serial> python3 tools/alamos/tests/mi9/phone_alamos_window.py
```

AlamosAgent runs in its own SELinux domain.
`adb -s <serial> shell ps -AZ | grep app.alamos.agent` shows `u:r:alamos_agent`.
[agent-selinux-domain.md](../agent-selinux-domain.md) gives the steps to collect its denials and to roll back.

## Not established

- The `images` mode ran on the phone with both steps: the write of `dtbo` and `vbmeta` from Android and the fastbootd flash (2026-12-07).
- The cause of the bootloader fastboot failure at the builder is not known.
  Thus `kernel --test` can stop the bootloader in the same way.
- The `kernel` and `ota` modes have not run on the phone.
- A `droid` build with no source change runs 60 steps, because the kernel build starts again, and makes new images of `system`, `system_ext`, `product`, `vendor`, `odm`, `dtbo` and `vbmeta`.
  Thus each `images` update flashes these partitions.
  The cause is not found.
- Not measured: the time of each mode.
