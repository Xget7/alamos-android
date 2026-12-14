# Install AlamOS

This guide gives two paths: install AlamOS on a Xiaomi Mi 9, and build AlamOS from source.
No prebuilt images are published now, so each path starts from a build on a Linux builder.
[Build AlamOS](build.md) gives the build in more detail, and [Build and emulator infrastructure](environment/build-infrastructure.md) gives the builder requirements.

## Tested targets

| Target | Base | Host |
| --- | --- | --- |
| Xiaomi Mi 9 (`cepheus`) | LineageOS 24.0 | The phone, on a USB cable at the builder |

No tool in this repository builds an Android Emulator image.

## Before you start

1. Clone the repository on the Mac.
2. Write an SSH config with the host `blue-builder` for your builder at `.build/graphene-linux/ssh_config` in the main checkout.
   The scripts in `tools/alamos/` read this file, also from a worktree.
3. Run the host check for your path:

   ```sh
   tools/alamos/setup.sh phone
   tools/alamos/setup.sh source
   tools/alamos/setup.sh tests
   ```

   Without a path, the script checks these three and the `emulator` path of [Mac runtime](environment/build-infrastructure.md#mac-runtime).
   It prints one line for each missing item with its fix, and it ends each path with the next command.
   It installs nothing and does not use sudo.
   The `tests` path also gets the test libraries and the framework header jar for the [Mac tests](build.md#tests-on-the-mac).

Run the commands of this guide from the root of the main checkout, unless a step says otherwise.

## Path 1: Xiaomi Mi 9

### Prerequisites

- A Xiaomi Mi 9 (`cepheus`) with an unlocked bootloader and the Lineage recovery.
  This repository does not give these steps.
- A USB cable from the phone to the builder.
  Wireless debugging cannot reach fastboot.
- A builder that has the LineageOS source of [Path 2](#path-2-build-from-source).
- On the Mac: the SSH config, Python 3, curl, rsync, a JDK 17 or newer, and the Android SDK.
  `mi9.sh` builds the receipt OCR app with Gradle on the Mac before it copies `os/vendor/alamos` to the builder.

### Commands

1. Check the Mac:

   ```sh
   tools/alamos/setup.sh phone
   ```

2. Start the full OTA build:

   ```sh
   tools/alamos/mi9.sh ota
   ```

   The build runs in the background on the builder.
3. Follow the build until it ends:

   ```sh
   tools/alamos/mi9.sh status
   ```

4. Start the phone in the Lineage recovery, select Apply update, then ADB.
   Install `lineage-24.0-<date>-UNOFFICIAL-cepheus.zip` from `/build/alamo-mi9-out/target/product/cepheus` on the builder.
5. After the first start, turn on Settings > System > Developer options > Rooted debugging.
   The update tool needs `adb root`.
6. For later updates, use the fastest mode that is correct:

   ```sh
   tools/alamos/mi9.sh push
   tools/alamos/mi9.sh images
   ```

   [Mi 9 phone](environment/mi9-phone.md) gives each mode.

### Check

- On the machine with the phone cable, the default assistant is AlamosAgent:

  ```sh
  adb -s <serial> shell cmd overlay lookup android android:string/config_defaultAssistant
  ```

  The command prints `app.alamos.agent`.
- The phone check opens the Alamos screen and closes it with a swipe:

  ```sh
  ANDROID_SERIAL=<serial> python3 tools/alamos/tests/mi9/phone_alamos_window.py
  ```

### Common failures

| Message or symptom | Fix |
| --- | --- |
| `adb root is off on the phone` | Turn on Rooted debugging, then run the update again. |
| The bootloader fastboot answers one command and then stops | Hold the power button of the phone until it restarts. Never flash a logical partition from the bootloader fastboot. |
| The phone loses wireless debugging after a restart | Turn on wireless debugging on the phone again, or use the USB cable. |
| The new images do not fit in the super partitions | Use `tools/alamos/mi9.sh ota` and install the zip from the recovery. |
| A module installs no file on the phone | Use the module that the message names, for example `framework-minus-apex` for `framework`. |
| More than one Mi 9 is on the builder | Set `ANDROID_SERIAL`. |

## Path 2: Build from source

### Prerequisites

- A Linux x86_64 builder that meets the [builder requirements](environment/build-infrastructure.md#builder-requirements), with the [builder layout](environment/build-infrastructure.md#builder-layout):
  - `/data` and `/build` mounted.
  - The device names in the mount checks of the build scripts set to the devices of your builder.
  - The Repo launcher at `~/.local/bin/repo`; the sync scripts pin Repo v2.71.
  - git, git-lfs, Python 3 and systemd user units.
- The Mac and the SSH config of [Before you start](#before-you-start).

### Commands

1. Check the builder from the Mac:

   ```sh
   ssh -F "$(tools/alamos/ssh-config.sh)" blue-builder bash -s -- source < tools/alamos/setup.sh
   ```

2. Copy the local manifest and the builder scripts to the builder:

   ```sh
   cfg=$(tools/alamos/ssh-config.sh)
   ssh -F "$cfg" blue-builder mkdir -p /data/blue-build/lineage /build/lineage
   scp -F "$cfg" os/manifests/lineage/local_manifest.xml blue-builder:/data/blue-build/lineage/cepheus.xml
   tools/alamos/sync-to-builder.sh --scripts
   ```

3. Sync the LineageOS source:

   ```sh
   ssh -F "$cfg" blue-builder bash /data/blue-build/blue/mi9/sync-source.sh
   ```

   The sync is done when `/data/blue-build/lineage/source-ready` exists.
4. Build a module:

   ```sh
   tools/alamos/build.sh AlamosAgent
   ```

   The script copies the builder scripts and `os/vendor/alamos` to the builder, mounts the Mi 9 source view, builds the module and waits.
   For the images of the phone, use the modes of `tools/alamos/mi9.sh` in [Path 1](#path-1-xiaomi-mi-9).

### Check

- On the builder, the unit name of the build is in `/data/blue-build/mi9-preview/build.unit`.
- The log is `/data/blue-build/logs/<unit>.log`.
- A build ended well only when `/data/blue-build/logs/<unit>.log.status.json` has the state `finished` and the exit code 0.

### Common failures

| Message or symptom | Fix |
| --- | --- |
| A script stops at its first lines with no message | A mount check failed. Compare `findmnt -n -o SOURCE /data` and `findmnt -n -o SOURCE /build` with the device names in the script. |
| `Build service already active` or `Another build launcher holds /data/blue-build/build.lock` | Wait until the other build ends. Only one build runs at a time. |
| `check-flags.sh` reports a flag mismatch | Do the four steps of "Before any AOSP build" in [build-infrastructure.md](environment/build-infrastructure.md#before-any-aosp-build) for the flag. |
| `apply-patches.sh` stops at a project | A patch file changed. Restore the files that the series changed, then build again. |
| The build stops on the memory limit or swaps heavily | Set `ALAMOS_BUILD_JOBS=6`. |
| The build stops on the free-space reserve | Make space on `/build`; the build keeps 4 GiB free there. |
| The sync fails three times | Run the sync again. |
| A project has a HEAD but no files after an interrupted sync | Remove only abandoned index locks, then run `repo sync --local-only --detach --force-checkout <project>`. |

## Not established

- A sync of a new machine from a pinned manifest.
- A build on a machine that is not the confirmed builder.
- The step that makes the Mi 9 source archive `~/.local/share/alamo-mi9-build/source.sqfs` from the synced LineageOS tree.
