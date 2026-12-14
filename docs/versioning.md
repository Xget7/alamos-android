# Versioning and releases

AlamOS has one version for all devices.
`os/vendor/alamos/config/version.mk` is the one source of the version, and `products/alamos.mk` includes it for each product.

## Version string

```text
<major>.<minor>-DEV-<device>                      development build
<major>.<minor>-<YYYYMMDD>-RELEASE-<device>       release build
```

| Part | Source |
| --- | --- |
| `<major>.<minor>` | `ALAMOS_VERSION_MAJOR` and `ALAMOS_VERSION_MINOR` in `version.mk` |
| `<YYYYMMDD>` | the environment variable `ALAMOS_RELEASE_DATE` of the build command |
| `<device>` | the product name without the prefix `alamos_` or `lineage_`, such as `cepheus` or `sdk_phone64_arm64` |

- A build is a release build only when `ALAMOS_RELEASE_DATE` has a value.
  `run-bounded.sh` refuses a value that is not eight digits.
- A development build has no date, so its version does not change from day to day.
- Increase the major number for a change of the Android base version or for a change that needs a clean install.
  Increase the minor number for each other release.

## Properties

The version is in the `build.prop` of the `product` partition.

| Property | Example | Contents |
| --- | --- | --- |
| `ro.alamos.version` | `0.1-20261207-RELEASE-cepheus` | The full version string |
| `ro.alamos.build.version` | `0.1` | Major and minor number |
| `ro.alamos.releasetype` | `RELEASE` or `DEV` | The type of the build |

Read the version of a device with `adb shell getprop ro.alamos.version`.

The Android properties of the base do not change.
The OTA zip of the Mi 9 keeps the LineageOS file name.

## Release procedure

1. Change the major or minor number in `version.mk` and the examples in `tools/alamos/tests/version/test_version.py`, in one pull request.
2. After the merge, put the tag `v<major>.<minor>` on that commit of `main` and push the tag.
3. Build the Mi 9 from the tag, with the UTC date of the release:

   ```sh
   ALAMOS_RELEASE_DATE=<YYYYMMDD> tools/alamos/mi9.sh ota
   ```

4. Install the build and compare `ro.alamos.version` with the tag and the date.
5. Record the hash of the OTA zip with the release.

## Not established

- A release build: each build until now is a development build.
- Release keys: each build is signed with the test keys.
- A place to publish the images and an update server.
- The version on a screen of the Settings app.
