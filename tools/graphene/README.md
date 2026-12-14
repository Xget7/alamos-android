# Mac emulator tools

Run the GrapheneOS ARM64 emulator image sets of earlier builds on the Mac.
No tool in this repository builds a new image set.
[Mac runtime](../../docs/environment/build-infrastructure.md#mac-runtime) gives the emulator version, the AVDs and the profiles.

- [launch-mac.py](launch-mac.py): verifies every image hash against `inventories/`, creates the packaging symlinks (`system.img`, `vendor.img`, `ramdisk.img`, `build.prop`), checks an 8 GiB host reserve and starts emulator 37.2.13 with token-authenticated gRPC for Argent.
  Profiles `demo` (set `2026110700`) and `flagship` (set `neutral-studio-icons`, hardware profile [avd/blue_graphene_flagship.ini](avd/blue_graphene_flagship.ini)).
  `--wipe-data` resets only that AVD; `--host-microphone` enables real host input.
  Snapshots are never saved or restored; the emulator log is `.build/graphene-mac/emulator-boot.log`.
- Never substitute stock system or vendor partitions in an image set.
- Argent's boot tool cannot select a side-by-side emulator binary or image arguments, so launch through `launch-mac.py` and use Argent for interaction.
- [apply-flagship-look.sh](apply-flagship-look.sh) and [look/](look/): the light Pixel look of AlamOS (wallpaper, theme, frame) for the running flagship guest.
- [probe/](probe/): foreground offline audio probe, built with `python3 tools/graphene/probe/build.py`. Plays a tone, records five seconds of 16 kHz mono PCM16 and replays it. Nonzero levels alone do not prove live host speech or audible output.
