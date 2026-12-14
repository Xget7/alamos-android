# AlamosAgent SELinux domain

AlamosAgent runs in its own SELinux domain, `alamos_agent`, and not in the shared domain `priv_app`.
The domain has the base rules of an app, network access, and the handles of the system services that the agent calls.
On `userdebug` and `eng` builds the domain is permissive: the kernel logs each denial of the agent and blocks nothing.
[ADR 0010](adr/0010-alamosagent-runs-in-its-own-selinux-domain.md) records the decision.
The policy reads the upstream policy of LineageOS 24.0, which is the same as AOSP `android17-release` in every rule that this document names.

## Files

| File | Contents |
| --- | --- |
| `os/vendor/alamos/sepolicy/private/alamos_agent.te` | The domain and its rules. |
| `os/vendor/alamos/sepolicy/private/seapp_contexts` | The line that gives the agent process the domain. |
| `os/vendor/alamos/products/alamos.mk` | `SYSTEM_EXT_PRIVATE_SEPOLICY_DIRS += vendor/alamos/sepolicy/private` |

The build puts the policy in the `system_ext` partition, next to the agent APK in `/system_ext/priv-app/AlamosAgent`.
LineageOS adds its own app domains, such as `mediashell_app`, in the same way.
The policy has no public part.
A type in public policy is part of the interface between the platform and the vendor policy, and it needs compatibility mapping files.
No vendor rule names the agent, so a private type is sufficient.

The policy has no `file_contexts`.
The APK is a system file, and the app data keeps the type `privapp_data_file`.

## How the agent process gets the domain

The zygote starts each app process.
It reads `seapp_contexts` and chooses the line whose selectors match the process, then sets the domain of the process and the label of its data folder.

`user=_app seinfo=default isPrivApp=true name=app.alamos.agent domain=alamos_agent type=privapp_data_file levelFrom=user`

| Selector or output | Meaning |
| --- | --- |
| `user=_app` | An app UID, not a system UID. |
| `seinfo=default` | The signing certificate is not one that `mac_permissions.xml` names. The build signs AlamosAgent with the test key, and only the platform, media, network stack, Bluetooth, NFC, SDK sandbox and LineageOS media shell certificates have their own seinfo. |
| `isPrivApp=true` | The APK is in a `priv-app` folder of the image, or is an update of such an app with the same certificate. |
| `name=app.alamos.agent` | The package name. The agent has one process; the WebView renderer is an isolated process with its own domain. |
| `domain=alamos_agent` | The domain of the process. |
| `type=privapp_data_file` | The type of `/data/user/0/app.alamos.agent`, the same type as before. |
| `levelFrom=user` | The MLS categories of the user, the same level as `priv_app` gives. The files of the agent keep their label. |

A line with `seinfo` and `name` takes precedence over the upstream lines `minTargetSdkVersion=37 isPrivApp=true domain=priv_app` and `isPrivApp=true domain=priv_app_36`.
Before this policy, the agent ran in `priv_app` when its target SDK was 37 or higher, and in `priv_app_36` when it was lower.
When the agent is signed with another certificate, `seinfo` does not match, and the agent runs in `priv_app` as before.

## Rules

Each heading names the agent feature that needs the rule.

### Process identity

`type alamos_agent, domain, coredomain;`

- `domain` makes it a process domain.
- `coredomain` marks it as a platform domain, so the Treble rules for platform processes apply.
  Without it, the find rules for `system_api_service` and `radio_service` break the Treble neverallow for vendor apps.

### Base app rules: every feature

`app_domain(alamos_agent)`

The macro adds the domain to the attribute `appdomain`.
The upstream policy gives `appdomain` the rules that each app needs:

- The zygote starts the process and sets its domain.
- Binder calls to `system_server`, to the service processes and to other apps.
- Read and write of `privapp_data_file`: the journal, the task ledger, the agent sessions and the service config file in `noBackupFilesDir`.
- GPU, graphics buffers and SurfaceFlinger: the Alamos screen, the system bar views and the frames of the hidden screens.
- Shared memory with other apps: the level cells of the system bar link, the cursors of the contacts and calendar providers, the screenshots of the voice interaction session.
- WebView: the shared RELRO file and the isolated renderer process of the hidden browser.
- The macro also adds neverallows: no other domain reads the files of the agent process or traces it, and the agent reads no files of other processes.

### Network: Alamos service link and hidden browser

`net_domain(alamos_agent)`

The macro adds the domain to the attribute `netdomain`: TCP and UDP sockets, DNS through `netd`, and connect to any port.

- The link to the Alamos service: loopback HTTP to `127.0.0.1:8787` and paired HTTPS.
- The hidden browser: `HiddenBrowser` loads web pages in a WebView for web reads of the agent.

Android still checks the `INTERNET` permission through the `inet` group of the UID.

### Framework services: screen, apps, voice and device state

`allow alamos_agent app_api_service:service_manager find;`

A find rule gives a process the handle of a system service.
The service in `system_server` still checks the Android permission of each call.
These services of the agent are all in `app_api_service`:

| Feature | Services |
| --- | --- |
| Screen tasks on hidden screens (ComputerControl) | `virtualdevice`, `accessibility`, `input_method` |
| App function calls and the function list | `app_function`, `app_search`, `launcherapps`, `package` |
| Voice interaction, assist data and the recognition service | `voiceinteraction`, `audio` |
| Notifications and the notification listener | `notification`, `statusbar` |
| Device reads: Wi-Fi names, location, accounts, default dialer, Bluetooth and battery state | `wifi`, `location`, `account`, `telecom`, `bluetooth_manager`, `batteryproperties`, `connectivity` |
| App and task state, roles, usage, keyguard and power | `activity`, `appops`, `role`, `usagestats`, `trust`, `power` |
| Allow All and the service origin in global settings | `settings`, `content` |

The rule uses the attribute and not one rule for each service.
The services that a framework API calls change between Android releases, and each missing handle is a broken feature.

### System API services: windows of the agent

`allow alamos_agent system_api_service:service_manager find;`

`window_service` is in `system_api_service`.
The agent needs the window manager for the Alamos screen and the windows of the voice interaction session.
The other services of the attribute check privileged permissions that the agent does not hold.

### Microphone and wake phrase

`allow alamos_agent audioserver_service:service_manager find;`

`WakeListener` records with `AudioRecord` from the `HOTWORD` source, and from `VOICE_RECOGNITION` when `HOTWORD` is not available.
`AudioRecord` gets `media.audio_flinger` and `media.audio_policy` from `audioserver`.
These services are not in `app_api_service`.
`audioserver` checks `RECORD_AUDIO` and `CAPTURE_AUDIO_HOTWORD`.

### Audio metrics

`allow alamos_agent mediametrics_service:service_manager find;`

The audio client library in the agent process sends recording metrics to `media.metrics`.
Untrusted apps have the same rule.

### Mobile data state

`allow alamos_agent radio_service:service_manager find;`

`NetworkStateReader` reads `TelephonyManager.isDataEnabled` for the device state.
The phone process registers `phone`, `isub` and `iphonesubinfo` with the type `radio_service`.

### First runs: permissive on debug builds

```
userdebug_or_eng(`
  permissive alamos_agent;
')
```

The block exists only until the denials of the first phone runs are rules; [Make the domain enforcing](#make-the-domain-enforcing) removes it.
A `user` build has no permissive domain, because the build refuses one, so a `user` build enforces the domain from the start.

## Difference from priv_app

The domain is not a member of `priv_app_all`.

The rules of `priv_app_all` that the agent does not get:

- Write of `/cache` and the recovery cache.
- Read of shell data, perfetto traces, window manager traces, staged APKs, APEX staging data and preloaded files.
- Execute from its own data folder, and execute of native programs through the system linker.
- Handles of the camera, DRM, NFC, OEM lock, persistent data block, recovery, stats, incident, network watchlist and music recognition services.
- Binder calls to `statsd` and `incidentd`, and file descriptors from `vold` and `perfetto`.
- Read of `sysfs_zram`, `rootfs`, `/proc/vmstat`, APEX block devices and vendor APEX files.
- The virtualization service and RenderScript.

The rules that the agent gets because `appdomain` excludes only named domains, and `priv_app` is one of them:

- Read of `/proc/net` (`proc_net_type`), with an `auditallow` on `userdebug`.
- `bind`, `nlmsg_readpriv` and `nlmsg_getneigh` on its own netlink route socket.
- `ashmem` ioctls on memfd files and open of `/dev/ashmem`.

`priv_app` with target SDK 37 does not get these rules.
SELinux has no rule that removes a permission, so the domain keeps them.
The `auditallow` writes `avc: granted` lines; they are not denials.

Rules that other policy gives to `priv_app` and that do not apply to the agent:

- The Qualcomm vendor policy makes `priv_app` a client of the vendor perf HAL and the QSPM HAL.
- `gmscore_app` can read and write the TCP sockets of `priv_app_all`.

Platform policy cannot name a vendor type.
If the agent needs a vendor HAL, the rule must be in vendor policy, and `alamos_agent` must move to the public policy of `system_ext`.

## Neverallow review

The build checks each neverallow of the platform, `system_ext` and vendor policy against the combined policy.
`checkseapp` checks the neverallows of `seapp_contexts`.

| Rule or line | Neverallow that can apply | Result |
| --- | --- | --- |
| `seapp_contexts` line | `neverallow user=_app isPrivApp=false name=.* seinfo=default` | No match: the line has `isPrivApp=true`. |
| `seapp_contexts` line | The lines that keep `system_server`, `shell`, `isolated_app`, `shared_relro` and `sdk_sandbox` to their own UIDs | No match: the line names none of these domains or users. |
| `system_api_service`, `radio_service` find | `full_treble_only` in `domain.te`: `{ appdomain -coredomain }` finds only `app_api_service` and a short list | No match, because the domain is `coredomain`. Without `coredomain` the build fails here. |
| `app_domain` | The macro neverallows on file access across domains, `ptrace`, `io_uring` and `anon_inode` types | No match: the policy adds no file, process or anon inode rule. |
| `audioserver_service`, `mediametrics_service` find | No neverallow limits these finds for a core app domain | No match. |
| `permissive alamos_agent` | The build refuses a permissive domain on a `user` build | No match on `userdebug`; `userdebug_or_eng` removes the line on `user`. |
| All rules | `app_neverallows.te` applies to `untrusted_app_all` and `isolated_app_all` | Not applicable: the domain is in neither attribute. |
| All rules | `priv_app_all` neverallows | Not applicable: the domain is not in `priv_app_all`. |

## Build checks

Do these on the builder, after the change is synced and before any flash.

1. After `lunch`, `get_build_var SYSTEM_EXT_PRIVATE_SEPOLICY_DIRS` names `vendor/alamos/sepolicy/private`.
   LineageOS sets this variable from product and board makefiles with `+=`; this check proves that the product makefile reaches the policy build.
2. `tools/alamos/build.sh selinux_policy` passes.
   This target compiles the policy and runs the neverallow checks, `checkseapp` and the Treble policy tests.
3. `out/target/product/cepheus/system_ext/etc/selinux/system_ext_seapp_contexts` holds the `alamos_agent` line.
4. `out/target/product/cepheus/system_ext/etc/selinux/system_ext_sepolicy.cil` holds `(type alamos_agent)` and `(typepermissive alamos_agent)`.

## First phone run

### Boot risk

The owner is with the phone for each run until the domain is enforcing.

- A policy that does not compile stops the build on the builder, not the phone.
- A broken `seapp_contexts` file stops the zygote from starting apps, and the phone does not finish boot.
  `checkseapp` rejects a broken file at build time.
- When init cannot load the policy, it stops and restarts the phone to the bootloader.
  The bootloader fastboot does not work from the builder; hold the power button until the phone restarts.
- The permissive domain blocks nothing that the agent does.
  Rules of other domains still apply when they act on the agent, such as a binder call from `system_server` or a read of `/proc/<pid>` of the agent; these rules are enforced.
- AlamosAgent is not a persistent app, so a fault in the agent does not stop the boot.

### Before the flash

1. On the phone, record the domain of the agent before the change:
   `adb -s <serial> shell ps -AZ | grep app.alamos.agent` shows `u:r:priv_app:s0:c512,c768` or `u:r:priv_app_36:s0:c512,c768`.
2. On the builder, copy the images of the build that is on the phone to a folder on `/build`, for example `/build/alamo-mi9-rollback/`:
   `boot.img`, `system.img`, `system_ext.img`, `product.img`, `vendor.img`, `odm.img`, `dtbo.img` and `vbmeta.img` from `/build/alamo-mi9-out/target/product/cepheus/`.
   The next build writes over them.
3. Do the [build checks](#build-checks).

### Flash and check the domain

1. Run `tools/alamos/mi9.sh images --build-only` and read the flash set.
2. Run `tools/alamos/mi9.sh images`.
   The update keeps user data.
3. After the home screen shows, open the Alamos screen once, so that the agent process starts.
4. `adb -s <serial> shell ps -AZ | grep app.alamos.agent` shows `u:r:alamos_agent:s0:c512,c768`.
5. `adb -s <serial> shell getenforce` shows `Enforcing`.
   Only the agent domain is permissive.
6. `adb -s <serial> shell ls -Zd /data/user/0/app.alamos.agent` shows `u:object_r:privapp_data_file:s0:c512,c768`.

### Collect the denials

The kernel logs a permissive denial one time for each access of each kind in one boot.
Thus do all turns in one boot, and save the log after each turn.
A denial line ends with `permissive=1` when the agent made the access, and `permissive=0` when another domain made an access to the agent and was blocked.

1. Run `adb -s <serial> root`.
2. Save the denials of the boot:
   `adb -s <serial> logcat -b all -d | grep -E 'avc: +denied' | grep alamos_agent > boot.txt`
   and `adb -s <serial> shell dmesg | grep alamos_agent > boot-kernel.txt`.
3. Clear the log with `adb -s <serial> logcat -b all -c` before each turn, and save it after the turn in the same way.
4. Chat turn: open the Alamos screen, type a question with no device action, such as "What is the capital of Peru?", and wait for the answer.
   Save the log as `chat.txt`.
5. Voice turn: the owner says "Hey Alamos" and a short command with a device read, such as "what is my battery level", and the phone shows the answer.
   Do not play a recording through the speakers.
   Save the log as `voice.txt`.
6. Screen task: give a task that runs on a hidden screen and changes nothing, such as "open the clock app and read my alarms", and wait until the task ends.
   Save the log as `screen.txt`.
7. Cover the other features in the same boot, each with its own log:
   an app function call ("set a timer for one minute"), a web read ("search the web for the weather in Lima"), a Wi-Fi read ("which Wi-Fi networks are saved"), a contacts read, and one notification that arrives while the agent runs.
8. Reboot, and repeat steps 2 to 6 one time, to find denials that happen only in a cold start.

### Turn the denials into rules

1. Join the files and keep one line for each kind of access:
   `cat *.txt | grep -oE 'avc: +denied +\{[^}]*\}.*scontext=[^ ]+ tcontext=[^ ]+ tclass=[^ ]+' | sed -E 's/.*\{ *([^}]*) *\}.*scontext=([^ ]+) tcontext=([^ ]+) tclass=([^ ]+)/\2 \3 \4 \1/' | sort -u`
2. For each line with `scontext=u:r:alamos_agent`:
   - Find the feature that made the access, from the turn and the time of the line.
   - When a feature needs it, write the rule in `alamos_agent.te`, with a macro when one exists (`get_prop`, `binder_call`, `r_dir_file`, `unix_socket_connect`), and add a heading for it in this document that names the feature.
   - When no feature needs it, such as a framework probe of `/proc` or `sysfs`, write a `dontaudit` rule, also with a heading.
   - When the target type is a vendor type, stop: platform policy cannot name it; see [Difference from priv_app](#difference-from-priv_app).
3. For each line with `tcontext=u:r:alamos_agent` and `permissive=0`, another domain was blocked.
   The rule belongs to that domain and needs its own decision; a rule for a vendor domain needs vendor policy.
4. Run `tools/alamos/build.sh selinux_policy` again for the neverallow checks.
5. Flash with `tools/alamos/mi9.sh images`, reboot, and do the turns again.
   Repeat until a full set of turns logs no new denial.

### Make the domain enforcing

1. Remove the `userdebug_or_eng` block with `permissive alamos_agent;` from `alamos_agent.te`.
2. Remove the permissive section from this document and the permissive sentence from `SECURITY.md`.
3. Do the build checks; `system_ext_sepolicy.cil` then has no `typepermissive alamos_agent`.
4. Flash with `tools/alamos/mi9.sh images`, with the owner present.
5. Do all turns of [Collect the denials](#collect-the-denials) again.
   No line has `scontext=u:r:alamos_agent`, and each feature works.

## Roll back

- When the phone boots and a feature fails, revert the change, build and flash with `tools/alamos/mi9.sh images`.
- When the phone does not finish boot, put the images of the previous build back:
  1. Hold Volume Up and Power to start the LineageOS recovery, and choose Advanced, then Enter fastboot.
     This is fastbootd.
     Never flash a logical partition from the bootloader fastboot.
  2. On the builder, flash the copies from `/build/alamo-mi9-rollback/`:
     `fastboot -s <serial> flash system_ext system_ext.img`, then the same for `vendor`, `odm`, `system`, `product` and `boot`.
  3. Run `fastboot -s <serial> reboot`.
  4. After the boot, write `dtbo.img` and `vbmeta.img` from Android when they differ, as [mi9-phone.md](environment/mi9-phone.md) describes.
  5. Delete `/data/blue-build/mi9-preview/flashed.json`, because it names the images of the failed build.
     The next `images` update then flashes all its partitions.
- When system_ext changes and vendor does not, init compiles the policy at boot, because the hash of the precompiled policy on `vendor` does not match.
  This adds some seconds to the boot and is not a fault.

## Not established

- No build has compiled this policy.
- The agent has not run in this domain on the phone.
- It is not measured whether the agent targets SDK 37 and thus runs in `priv_app` or `priv_app_36` before the change.
- It is not known which denials the first runs log.
- The Mi 9 vendor policy comes from the LineageOS `lineage-24.0-legacy-um` branch of `device/qcom/sepolicy_vndr`; it is not checked on the builder that this branch is the one in the tree.
