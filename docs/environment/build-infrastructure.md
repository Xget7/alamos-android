# Build and emulator infrastructure

The Linux builder builds the LineageOS images of the Mi 9; the Mac runs the arm64 emulator.
The flag states in "Before any AOSP build" were verified between 2026-11-20 and 2026-11-28.

## Builder requirements

The builder is one x86_64 Linux host with systemd user units.
The confirmed builder runs Ubuntu 26.04.1.
The owner keeps its identity, disks and boot chain in a local file, outside git.

- RAM: about 30 GiB or more, and swap.
  Each build unit has `MemoryHigh=24G` and `MemoryMax=28G`, so a host with less RAM cannot run the build.
- Disks: two ext4 file systems, `/data` and `/build`.
  The confirmed builder has about 240 GB on `/build`; a smaller `/build` is not tested.
  The size that `/data` needs is not measured.

## Builder layout

| Path | Holds |
| --- | --- |
| `/data/blue-build` | The build scripts, the local manifests, the logs and the unit records |
| `/data/blue-build/mi9-preview/vendor-blue` | The copy of `os/vendor/alamos` that the Mi 9 build reads |
| `~/.local/share/alamo-mi9-build` | The Mi 9 source archive `source.sqfs` and its source view |
| `~/.local/opt/blue-build` | Extra user tools |
| `/build/tmp` | `TMPDIR` of the build |
| `/build/alamo-mi9-out`, `/build/alamo-mi9-source` | The Mi 9 output and the writable layer of its source view |

- `/data` is on an SSD, and `/build` is on an NVMe drive, because image packaging is disk bound.
- Mount `/build` by UUID with `nofail`.
- The `fstab` of the confirmed builder binds the empty folder `/build/grapheneos-out` at `/data/grapheneos/out`.
  No build uses it; keep both folders, because the `fstab` does not change.
- The build scripts check their mounts before they write.
  `run-bounded.sh` stops when the mount source of `/data` is not `/dev/sda2`.
  The Mi 9 scripts stop when the mount source of `/build` is not `/dev/nvme0n1p1`.
  These are the device names of the confirmed builder; on another builder, change the checks to its device names.
- Change no partition, partition table, boot entry or boot file on the builder.
  Only the `/build` file system can change.

## Builder access

- Connect with `ssh -F .build/graphene-linux/ssh_config blue-builder`; the address lives only in that ignored config.
  The scripts in `tools/alamos/` get the path of this file in the main checkout from `tools/alamos/ssh-config.sh`, so they also work from a worktree.
- The link between the Mac and the builder can be slow.
- Never ask for passwords or tokens in chat; use the secure secret tool and pass sudo passwords on stdin.

## Building

The source is LineageOS 24.0 for the Xiaomi Mi 9 (`cepheus`); [Build AlamOS](../build.md#sources) gives the sync.
The `mi9` job builds `lineage_cepheus-cp2a-userdebug` in `/build/alamo-mi9-out`.

- `tools/alamos/build.sh <modules>`: sync, mount the Mi 9 source view, build modules, wait.
- The Mi 9 phone build, its patch series and the update tool `tools/alamos/mi9.sh` are in [mi9-phone.md](mi9-phone.md).
- `tools/alamos/host-test.sh alamos_wake_tests`: build and run the `alamos_wake` host tests with Soong in the Mi 9 tree.
  `tools/alamos/host-test-mac.sh` runs them on the Mac with CMake.
  Both get the ONNX Runtime host library from `tools/alamos/prepare-host-runtime.py`, because the verifier tests load it by name.
  Soong compiles the tests with `-Werror`; the Mac build treats gtest as a system header and hides some of those warnings, so a change to the tests is done only when the Soong run passes.

Build constraints the scripts enforce:

- `OUT_DIR=out` relative to the source view, a link to `/build/alamo-mi9-out`, because Siso resolves its config path from the execution root; an absolute path fails.
- `GOMEMLIMIT=18GiB` for the Soong process.
- systemd user service with `MemoryHigh=24G`, `MemoryMax=28G`, `MemorySwapMax=40G`, `OOMPolicy=stop`, `CPUWeight=10000`. Without limits, R8 Java steps exhaust RAM and swap and the global OOM killer stops the build.
- `ALAMOS_BUILD_JOBS` defaults to 8.
  Plan about 30 minutes for a build on a warm output tree after a `frameworks/base` change, and about 10 minutes for a build of AlamosAgent only.
  The output is on the NVMe because image packaging is disk bound.
  Use 6 if Java steps swap heavily, 10 to 12 if memory has headroom.
- 4 GiB free-space reserve on the output file system, `/build`.
- One build at a time.
  Every build is a user unit whose name starts with `blue-`; `tools/alamos/builder/jobs.txt` names each build job with its script, unit record, watched file system, reserve in GiB, `OUT_DIR`, out target and lunch target, and `tools/alamos/builder/job.sh` reads it for every script.
  `run-bounded.sh` refuses to start while any `blue-*` unit is active, and it holds `/data/blue-build/build.lock` from that check until its unit has started, so two launchers cannot pass the check together.
  `tools/alamos/sync-to-builder.sh` also refuses to change the source tree while a `blue-*` unit is active.
- `tools/alamos/sync-to-builder.sh` copies `os/vendor/alamos` by content and does not keep the file times of the Mac.
  A changed file gets the time of the sync, so ninja builds it again.
  `mi9/build.sh` then copies it into the source view by content.
  With the Mac times, a file from an older checkout can be older than the output of the last build, and ninja keeps that stale output.
- `tools/alamos/builder/guarded_run.py` runs the build in its own process group and stops it when the free space of the watched file system drops below the reserve.
  The guard writes `logs/<unit>.log.status.json` with the start and finish times, the exit code, and the memory and swap peaks of the unit (`memory_peak_bytes`, `swap_peak_bytes`, from the cgroup).
  `run-bounded.sh` reads this record after the unit ends.
  A build ended well only when the record has the state `finished` and the exit code 0.
  A unit that stops before the build ends gives an error, so no tool continues with old output files.

Builder memory: zram `/dev/zram0` 15.1 GiB zstd (priority 100), `/swap.img` 32 GiB (priority 10), `vm.swappiness=180`, `vm.page-cluster=0`, `vm.watermark_boost_factor=0`, `vm.watermark_scale_factor=125` in `/etc/sysctl.d/99-zram.conf`, systemd-oomd user limit 80%.

Another agent can change the scripts in `/data/blue-build` on the builder.
Read `/data/blue-build/CAMBIOS-UBUNTU-*.md` and port its script changes into `tools/alamos/builder/` before syncing; `tools/alamos/sync-to-builder.sh` excludes its `*.orig-*` backups.

## Before any AOSP build

No AOSP build starts until every flag the change depends on is verified against grounded sources.
A flag value file in the tree is not evidence, because a stale cache can still hold another state.

For each flag a change sets or relies on, record all four before building:

1. Declaration: the `flag { ... }` block in its `.aconfig` file, with package, namespace and bug.
2. Check sites: every place the code reads it, found with `grep` for the generated accessor (for example `computerControlAccess()`) and for `android:featureFlag` in manifests, so the side effects of the new state are known.
3. Selection: after product configuration, `ReleaseAconfigValueSets` in `out/soong/soong.<product>.variables` names the value set that carries the value.
4. Effective state: `out/host/linux-x86/bin/aconfig dump-cache --cache <module>/aconfig-cache.pb --format '{fully_qualified_name} {state} {permission}'` on a cache that the current build brought up to date.

Steps 3 and 4 are mechanical.
`tools/alamos/builder/expected-flags.txt` lists the flag states the build depends on.
`tools/alamos/builder/check-flags.sh` builds only those caches and compares them; `mi9/build.sh` runs it after `lunch` and before any target, so a build through `tools/alamos/build.sh` or `tools/alamos/mi9.sh` stops on a mismatch.
Add a line to `expected-flags.txt` in the same change that adds a flag value.
A build flag of the release config (`RELEASE_*`) has no aconfig cache: declare its value in `os/vendor/alamos/release/flag_values/cp2a/` and add a `release <flag> <value>` line, which the script compares with the value that product configuration reports.
After the image boots, confirm the same state on the guest with `aflags list`, as root.

Verified for `android.companion.virtualdevice.flags.computer_control_access`, product `alamos_sdk_phone64_arm64`, release `cur`:

- Declared in `frameworks/base/core/java/android/companion/virtual/flags/flags.aconfig`, namespace `virtual_devices`, bug 410570802, "Enable VDM access for computer control".
- Read in `VirtualDeviceManager` (availability), `VirtualDeviceManagerService.requestComputerControlSession` (throws when off), five window manager classes (`AppCompatDisplayCompatPolicy`, `ActivityStartInterceptor`, `TrustedPresentationListenerController`, `ActivityTaskSupervisor`, `ActivityClientController`), `NotificationManagerService`, three Settings special-access screens, and as the `featureFlag` of the `ACCESS_COMPUTER_CONTROL` permission in the framework and Shell manifests.
- `ReleaseAconfigValueSets` ends with `aconfig_value_set-vendor_alamos_release-cp2a`.
- The rebuilt cache reads `computer_control_access ENABLED READ_ONLY`.
- Left at their upstream `cp2a` state: `computer_control_per_app_consent` DISABLED (consent stays per agent), `computer_control_support_v5` DISABLED (the version constant stays 4), `computer_control_cross_device` DISABLED, `computer_control_managed_profiles` and `computer_control_role_assistant_requirement` ENABLED.
- On a booted guest, `aflags list` reports `computer_control_access` enabled, read-only.

Verified for `android.companion.virtualdevice.flags.computer_control_per_app_consent`, left at its upstream `cp2a` state:

- Declared in `frameworks/base/core/java/android/companion/virtual/flags/flags.aconfig`, namespace `virtual_devices`, bug 483624078, "Change consent flow for computer control to a per app model".
- Read in `ComputerControlSessionProcessor.processNewSessionRequest`: when the flag is on and the AppOp is allowed, it adds each target app without consent to the consent request; when the AppOp is not allowed, it adds every target app. Also read in `ComputerControlAllowlistController`, which keeps the per-agent app list, the package-removal receiver and the background sync only when the flag is on; in `VirtualDeviceManagerService`, whose consent-manager methods take an old path when the flag is off; and in `RequestComputerControlAccessActivity`.
- The value set `aconfig_value_set-platform_build_release-cp2a` sets it DISABLED READ_ONLY, and no later set changes it. No AlamOS value set changes it.
- The cache reads `computer_control_per_app_consent DISABLED READ_ONLY`.
- The default screen automation grant for the built-in assistant depends on this state. With the flag on, the first session still asks for consent for each target app after the AppOp becomes allowed.

Verified for the build flag `RELEASE_PACKAGE_COMPUTER_CONTROL`, release `cur`:

- Declared in `build/release/flag_declarations/RELEASE_PACKAGE_COMPUTER_CONTROL.textproto`; the tree sets it only for `trunk_staging`.
- Read in `build/make/target/product/media_system.mk` and `build/make/target/product/generic/Android.bp`; both only add the `VirtualDeviceManager` app, which holds the ComputerControl consent screen.
- Set to true for `cp2a` in `os/vendor/alamos/release/flag_values/cp2a/`.
- Product configuration reports `true`, and the booted guest has `com.android.virtualdevicemanager` in `/system/app`.

Verified for `com.android.server.accessibility.track_proxyed_clients_in_a11y_user_state`, left at its upstream state:

- Declared in `frameworks/base/services/accessibility/accessibility.aconfig`, namespace `accessibility`, bug 475227571.
- Read in `AccessibilityManagerService.addClient`, two sites: with the flag on, a client served by a proxy is also kept in the client lists that `ProxyManager` walks to move a running app to a hidden screen and back.
- No AlamOS value set changes it; the cache of `com_android_server_accessibility_flags` reads `ENABLED READ_ONLY`.
- On a booted guest, `aflags list` reports it enabled, read-only.

Other inputs of the same change, verified from the analysis output and a built file:

- Soong's `ProductResourceOverlays` is `vendor/alamos/overlay`, and the install rules contain `product/overlay/framework-res__alamos_sdk_phone64_arm64__auto_generated_rro_product.apk`.
- The install rules contain `system_ext/framework/com.android.extensions.computercontrol.jar`, `system_ext/etc/permissions/computercontrol.extension.xml` and `system_ext/priv-app/AlamosAgent/AlamosAgent.apk`.
- `DefaultAppCertificate` is empty, so Soong signs with `build/make/target/product/security/testkey`; `apksigner verify --print-certs` on the built `AlamosAgent.apk` prints SHA-256 `a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc`, the digest the overlay names in upper case.

`check-flags.sh` passes against that cache and fails when the expectation is changed.

Verified for the taskbar flags that the AlamOS system bar depends on, product `alamos_sdk_phone64_arm64`, release `cur`:

- Declared in `frameworks/base/libs/WindowManager/Shell/aconfig/multitasking.aconfig`, package `com.android.wm.shell`, namespace `multitasking`: `enable_taskbar_on_phones` (bug 348007377), `enable_tiny_taskbar` (bug 341784466), `enable_bubble_bar_on_phones` (bug 394869612).
- `enable_taskbar_on_phones` is read in `NavigationBarControllerImpl.supportsTaskbar` of SystemUI: with the flag on, a phone gets the Launcher3 taskbar window in the place of the navigation bar, and the AlamOS bar lives in that window.
- `enable_tiny_taskbar` and `enable_bubble_bar_on_phones` are read in `DeviceProperties` of Launcher3: either one on makes the taskbar present on a phone, which ends phone mode and so removes the AlamOS bar. `enable_tiny_taskbar` is also read in `DisplayPolicy` and `TaskbarActivityContext.isTinyTaskbar`; `enable_bubble_bar_on_phones` in `BubbleController`, `BubblePositioner` and `TaskbarActivityContext.isBubbleBarOnPhone`.
- The value set `platform_build_release-bp1a` sets `enable_taskbar_on_phones` ENABLED READ_ONLY, and no later set in `ReleaseAconfigValueSets` changes it. No set changes the other two.
- `check-flags.sh` brings the cache of `com_android_wm_shell_flags` up to date and compares the three states.

## Mac runtime

- Emulator 37.2.13 (build 16740729), verified from Google's SDK index, installed separately at `.build/graphene-mac/emulator-37.2.13/emulator/emulator`. The SDK's emulator 36.2.12 and the user's AVD `linters_api36` are left untouched.
- AVDs: `blue_graphene_api37` for the `demo` profile and `blue_graphene_flagship` for the `flagship` profile.
  Each AVD points at the image set of its profile under `.build/graphene-mac/images/<set>/arm64-v8a/`.
- Launch with `python3 tools/graphene/launch-mac.py`.
  It verifies every image hash, starts token-authenticated localhost gRPC for Argent and refuses a second emulator.
  `--wipe-data` resets only this AVD.
- `--host-microphone` adds `-allow-host-audio` and sets `mic\allow_real_audio=true` in the `AVD.conf` of the AVD.
  Without the option, the launcher sets that value to `false`, and the guest gets no host audio.
  Emulator 37.2.13 reads the saved value at boot: with `false`, `-allow-host-audio` still gives no host audio, so the launcher sets both.
- The image sets come from earlier GrapheneOS builds; no tool in this repository builds a new image set.
- `demo` is the stock GrapheneOS image; `flagship` is the AlamOS image with ComputerControl on and AlamosAgent in the image.
  Both are `userdebug` with test keys, not a production security configuration.
- Profiles: `demo` uses image set `2026110700` (4 cores, 4 GiB, serial `emulator-5560`), `flagship` uses `neutral-studio-icons` (8 cores, 6 GiB, serial `emulator-5570`, host GPU).
  `launch-mac.py` names the set and its inventory in `tools/graphene/inventories/` for each profile.
  A profile whose set is not in place is refused.
- Check whether an emulator is already running before launching.
- Emulator 37.2.13 can crash in `audio_forwarder_enable` when the gRPC `injectAudio` call starts.
  Use `--host-microphone` and a spoken or played phrase for wake tests; treat an injected replay as unreliable.
  After a crash, dismiss the crash dialog before the next launch, and check that a sideloaded APK is still installed.
  Use `tools/alamos/install-verified-apk.sh SERIAL APK` for a signed system app update. Keep the matching `.idsig` file beside the APK. The helper stages both files in one PackageInstaller session. GrapheneOS enables fs-verity on the APK and verifies its v4 signature. At boot, PackageManager discards a system app update that lacks fs-verity and loads the version in the image.
