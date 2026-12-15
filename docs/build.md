# Build AlamOS

AlamOS builds on the Ubuntu builder, and the Mac starts each build.
This document gives the sources, the build commands and the checks.
[Install AlamOS](install.md) gives the full paths for a new contributor: the Mi 9 and a build from source.
[Build and emulator infrastructure](environment/build-infrastructure.md) holds the builder, its disks and the Mac emulator.
[Mi 9 phone](environment/mi9-phone.md) holds the phone build and the update tool.

## How a build works

```mermaid
flowchart LR
    Mac["Mac: tools/alamos script"] -->|rsync: builder scripts and os/vendor/alamos| Builder["Ubuntu builder"]
    Builder --> Patches["apply-patches.sh: patch series on the source tree"]
    Patches --> Flags["check-flags.sh: compare the flag states"]
    Flags --> Make["m in a memory-bounded systemd unit"]
    Make --> Out["Modules or images in the out folder"]
    Out -->|adb push or fastboot| Phone["Mi 9"]
```

1. A script in `tools/alamos/` copies `tools/alamos/builder/` and `os/vendor/alamos` to the builder.
2. `apply-patches.sh` applies each patch series to its project in the source tree.
   It stops when a project has a change that is not from the series.
3. `check-flags.sh` compares the build flags with `expected-flags.txt`.
4. `run-bounded.sh` starts `m` in one systemd unit with a memory limit and a disk reserve.
   Only one build unit can run at a time.
5. The Mi 9 gets the changed files by adb or fastboot.

## Sources

AlamOS has one source tree on the builder: LineageOS 24.0, branch `lineage-24.0`, Android 17.
`tools/alamos/builder/mi9/sync-source.sh` syncs it.
The tree has a local manifest, `os/manifests/lineage/local_manifest.xml`, which is an input of the sync, and a pinned manifest, `os/manifests/lineage/pinned.xml`, which is the output of `repo manifest -r` after the sync.
The pinned manifest records the commit of each project.

- The local manifest adds the device, kernel, hardware and vendor projects of `cepheus`, and the Google apps source `vendor/gapps`.
- The sync script reads the local manifest from `/data/blue-build/lineage/cepheus.xml` on the builder.
  The file in `os/manifests/lineage/` is the copy of record; after a change, copy it to the builder and to `.repo/local_manifests/` of the tree.
- After each sync, copy the new pinned manifest into `os/manifests/lineage/` in its own commit.

## Products

`vendor/alamos/products/alamos.mk` is the one file that names the packages, the overlay and the version of AlamOS.
The patch `alamos-product.patch` makes `lineage_cepheus.mk` include it.
The lunch target is `lineage_cepheus-cp2a-userdebug`, and the out folder is `out/target/product/cepheus`.
`tools/alamos/builder/jobs.txt` holds the build job `mi9`.

`os/vendor/alamos/AndroidProducts.mk` also lists the products `alamos_sdk_phone64_arm64`, `alamos_sdk_phone64_x86_64` and `alamos_gsi_arm64`.
No build job builds them.

## Build commands

Run each command on the Mac, from the root of the repository.

| Command | Result |
| --- | --- |
| `tools/alamos/build.sh <module>...` | Builds modules in the Mi 9 tree and waits. |
| `tools/alamos/mi9.sh push [<module>...]` | Builds modules for the Mi 9 and pushes the changed files. |
| `tools/alamos/mi9.sh images` | Builds all Mi 9 images and flashes the changed partitions. |
| `tools/alamos/mi9.sh ota` | Builds the full OTA zip for a clean install. |
| `tools/alamos/mi9.sh status` | Shows the last Mi 9 build unit and the flash record. |

Before a build that depends on a flag, do the four steps of "Before any AOSP build" in [build-infrastructure.md](environment/build-infrastructure.md).
A flag value file is not evidence of the state of a flag.

## Platform patches

A patch series is a folder of `*.patch` files with the name of its project, where `__` replaces `/`.
`apply-patches.sh` applies the files of a series in the sort order of their names.
The series of the LineageOS tree are in `tools/alamos/builder/mi9/patches/`.

- Change platform code only through a patch file in a series.
- When a patch file changes, `apply-patches.sh` stops at a tree that has the old version.
  Restore the files that the series changed, then build again.
- A new patch goes at the end of its series, unless a later patch depends on it.

## Third-party sources

`tools/alamos/vendor-third-party.sh --replace` makes the third-party sources again from pinned downloads.
It checks the SHA-256 of each download.
It deletes `kissfft`, `flatbuffers`, `tflite-micro` and `onnxruntime` in `os/vendor/alamos/third_party/`, and `os/vendor/alamos/native/alamos_wake/third_party/ha_microwakeword`, then writes them again.
Without `--replace`, the script shows the directories that it deletes and stops.

- The pins are the versions of the microwakeword module of the Home Assistant Android app at commit `a3977600`.
- `kissfft` keeps `kiss_fftr` in `tools/`, because the feature code includes it through that path.
- `flatbuffers` has only its headers, at the version that the model schema asserts.
- `tflite-micro` has the runtime, the kernels, the schema and the feature extraction, but no tests, tools or ports.
  It also has `signal/micro/kernels/rfft.h` and `irfft.h`, because the op resolver header names their declarations; the signal kernels are not built.
- The script applies `ha_microwakeword-alamos.patch` to the engine files.
  After a change to a file in `ha_microwakeword`, make the patch again against the upstream file.
- A run with no change to the pins gives a clean `git status`.

## Tests on the Mac

The Kotlin and Java tests need the Kotlin compiler, the test libraries in `.build/alamos-mac/test-libs` and, for `ui-check-mac.sh`, the framework header jar `.build/alamos-mac/framework/framework.jar`.
`tools/alamos/setup.sh tests` installs Kotlin 2.1.21 in `.build/tools/kotlinc` and checks its SHA-256 sum.
The scripts use `KOTLIN_HOME` when it names a Kotlin compiler.
Otherwise they use `.build/tools/kotlinc`, and then `kotlinc` on the `PATH`.
`tools/alamos/setup.sh tests` gets the test libraries, copies the framework header jar from the main checkout when it has one, and gives the fix for each other missing item.
When an item is missing, each test script stops and names it.

| Command | Test |
| --- | --- |
| `tools/alamos/kotlin-test-mac.sh` | Kotlin tests of AlamosAgent and the layer rule |
| `tools/alamos/functions/test-mac.sh` | The function standard library and its tool |
| `tools/alamos/ui-check-mac.sh` | The design rules on host renders of the views |
| `tools/alamos/host-test-mac.sh` | The native wake library, with CMake |
| `python3 -m unittest discover -s tools/alamos/tests/mi9 -p 'test_*.py'` | The Mi 9 update tool, the patch tool and the build result check |
| `python3 -m unittest discover -s tools/alamos/tests/version` | The version string |
| `python3 -m unittest discover -s tools/tests` | The board tool of the local tracker |

The native wake tests use spoken recordings of the wake phrases.
`tools/alamos/wake-test-audio.sh` makes them with the `say` command of macOS, and `host-test-mac.sh` and `host-test.sh` run it first.
The repository holds the recipe, not the recordings, because the macOS licence does not allow publishing the output of its System Voices.
The script needs the voices Samantha and Karen.

`tools/alamos/host-test.sh alamos_wake_tests` runs the native wake tests with Soong in the Mi 9 tree on the builder.
A change to the native tests is done only when the Soong run passes, because Soong compiles them with `-Werror`.

## Not established

- A sync of a new machine from a pinned manifest.
- A build on a machine that is not the confirmed builder.
- A run of `host-test.sh` in the Mi 9 tree.
