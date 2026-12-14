#!/usr/bin/env python3
"""Verify a profile's matched image set and launch its isolated Mac AVD.

Each profile has its own read-only image set, AVD, userdata, ports and logs.
Only one emulator runs at a time; a launch is refused while either profile is up.

  demo      blue_graphene_api37, 4 cores, 4 GiB, serial emulator-5560 (the default), on the
            stock GrapheneOS image set
  flagship  blue_graphene_flagship, 8 cores, 6 GiB, serial emulator-5570, created on first
            launch from tools/graphene/avd/blue_graphene_flagship.ini under its own AVD home,
            on the agent image set (ComputerControl on, AlamosAgent in the image), in a
            blue Pixel 8 frame whose 1080x2400 display matches the AVD (--no-frame for none)
"""
import argparse
import configparser
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time


def profiles(root, runtime):
    flagship = runtime / 'flagship'
    inventories = root / 'tools/graphene/inventories'
    return {
        'demo': {
            'avd': 'blue_graphene_api37', 'port': '5560', 'grpc': '8556',
            'avd_home': None, 'template': None, 'gpu': None, 'skin': None,
            'images': runtime / 'images/2026110700/arm64-v8a',
            'inventory': inventories / '2026110700.sha256',
            'identity': 'GrapheneOS 2026110700 sdk_phone64_arm64-cur-userdebug',
            'logcat': runtime / 'guest-logcat.txt', 'log': runtime / 'emulator-boot.log',
            'pid': runtime / 'emulator.pid',
            'records': root / '.scratch/alamos/artifacts/m1-mac-boot',
        },
        'flagship': {
            'avd': 'blue_graphene_flagship', 'port': '5570', 'grpc': '8566',
            'avd_home': runtime / 'avd-flagship',
            'template': root / 'tools/graphene/avd/blue_graphene_flagship.ini',
            # The emulator's auto mode renders API 37 on the CPU; host uses the Mac's GPU
            # (851% to 108% host CPU on the same scroll workload).
            'gpu': 'host',
            # tools/graphene/look/make_frame.py tints the SDK's Pixel 8 skin into this one.
            'skin': 'blue_pixel_8',
            'images': runtime / 'images/neutral-studio-icons/arm64-v8a',
            'inventory': inventories / 'neutral-studio-icons.sha256',
            'identity': 'GrapheneOS neutral-studio-icons build 2612022014',
            'logcat': flagship / 'guest-logcat.txt', 'log': flagship / 'emulator-boot.log',
            'pid': flagship / 'emulator.pid', 'records': flagship,
        },
    }


def running_profile(table):
    """Name and PID of a profile whose recorded emulator process is still alive, if any."""
    for name, profile in table.items():
        try:
            pid = int(profile['pid'].read_text())
        except (OSError, ValueError):
            continue
        command = subprocess.run(['ps', '-o', 'command=', '-p', str(pid)],
                                 capture_output=True, text=True).stdout
        if f"-avd {profile['avd']} " in command:
            return name, pid
    return None


def ini_values(text):
    values = {}
    for line in text.splitlines():
        if line.strip() and not line.lstrip().startswith('#') and '=' in line:
            key, value = line.split('=', 1)
            values[key.strip()] = value.strip()
    return values


SYSDIR_KEY = 'image.sysdir.1'


def prepare_avd(profile, images):
    """Create the profile's AVD from its template, or refuse one whose hardware config drifted.

    The image set is the profile's choice, not hardware: an existing AVD that names another
    set is pointed at this one and keeps its userdata.
    """
    home, name = profile['avd_home'], profile['avd']
    directory = avd_dir(profile)
    wanted = profile['template'].read_text().replace('@SYSDIR@', str(images))
    config = directory / 'config.ini'
    if config.exists():
        actual = ini_values(config.read_text())
        drift = {key: (value, actual.get(key)) for key, value in ini_values(wanted).items()
                 if actual.get(key) != value and key != SYSDIR_KEY}
        if drift:
            raise SystemExit(f'Refusing launch: {config} differs from its template: {drift}')
        if actual.get(SYSDIR_KEY) != ini_values(wanted)[SYSDIR_KEY]:
            config.write_text(wanted)
            print(f'Pointed {name} at {images}', flush=True)
        return False
    directory.mkdir(parents=True)
    config.write_text(wanted)
    (home / f'{name}.ini').write_text(
        f'avd.ini.encoding=UTF-8\npath={directory}\ntarget=android-37.0\n')
    return True


AVD_SETTINGS_FILE = 'AVD.conf'
AVD_SETTINGS_SECTION = 'perAvd'
HOST_MICROPHONE_KEY = 'mic\\allow_real_audio'
AVD_HOME_VARIABLE = 'ANDROID_AVD_HOME'
DEFAULT_AVD_HOME = '.android/avd'
AVD_POINTER_PATH_KEY = 'path'


def avd_dir(profile):
    if profile['avd_home']:
        return profile['avd_home'] / f"{profile['avd']}.avd"
    home = Path(os.environ.get(AVD_HOME_VARIABLE) or Path.home() / DEFAULT_AVD_HOME)
    pointer = home / f"{profile['avd']}.ini"
    try:
        return Path(ini_values(pointer.read_text())[AVD_POINTER_PATH_KEY])
    except (OSError, KeyError):
        raise SystemExit(f"Refusing launch: {pointer} does not name the {profile['avd']} AVD.")


def set_host_microphone(directory, enabled):
    settings = configparser.ConfigParser(delimiters=('=',), interpolation=None)
    settings.optionxform = str
    path = directory / AVD_SETTINGS_FILE
    settings.read(path)
    if not settings.has_section(AVD_SETTINGS_SECTION):
        settings.add_section(AVD_SETTINGS_SECTION)
    settings[AVD_SETTINGS_SECTION][HOST_MICROPHONE_KEY] = 'true' if enabled else 'false'
    staged = path.with_name(path.name + '.new')
    with staged.open('w') as stream:
        settings.write(stream, space_around_delimiters=False)
    os.replace(staged, path)


# Owner ruling, 2026-11-20: 12 GiB is the most guest RAM on the 24 GB Mac host.
# A 16 GiB guest left the host about 114 MB unused (emulator result).
MAX_GUEST_RAM_MIB = 12288


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--profile', choices=['demo', 'flagship'], default='demo')
    parser.add_argument('--wipe-data', action='store_true', help="Reset only this profile's AVD")
    parser.add_argument('--host-microphone', action='store_true',
                        help='Allow live host audio input; guest app permission is still required')
    parser.add_argument('--ram-mib', type=int,
                        help="Override the AVD's guest RAM for this launch only (emulator -memory);"
                             f' at most {MAX_GUEST_RAM_MIB}')
    parser.add_argument('--gpu', choices=['auto', 'host', 'lavapipe', 'swangle', 'swiftshader'],
                        help="Override the profile's renderer for this launch only (emulator -gpu)")
    parser.add_argument('--stock-image', action='store_true',
                        help="Run this profile on the stock image set instead of its own")
    parser.add_argument('--feature', help='Emulator -feature list for this launch only')
    parser.add_argument('--no-frame', action='store_true',
                        help="Launch without the profile's device frame")
    args = parser.parse_args()
    if args.ram_mib is not None and not 0 < args.ram_mib <= MAX_GUEST_RAM_MIB:
        parser.error(f'--ram-mib must be between 1 and {MAX_GUEST_RAM_MIB}')
    root = Path(__file__).resolve().parents[2]
    runtime = root / '.build/graphene-mac'
    emulator = runtime / 'emulator-37.2.13/emulator/emulator'
    table = profiles(root, runtime)
    profile = table[args.profile]
    if args.stock_image:
        profile.update({key: table['demo'][key] for key in ('images', 'inventory', 'identity')})
    images, inventory = profile['images'], profile['inventory']
    # Owner ruling, 2026-11-20: one emulator at a time on this Mac.
    running = running_profile(table)
    if running:
        raise SystemExit(f'Refusing launch: the {running[0]} emulator is already running '
                         f'(PID {running[1]}). Stop it first; only one runs at a time.')
    if shutil.disk_usage(root).free < 8 * 1024**3:
        raise SystemExit('Refusing launch: fewer than 8 GiB free on the Mac.')
    if not inventory.exists() or not images.is_dir():
        raise SystemExit(f'Refusing launch: the {args.profile} image set is not exported yet '
                         f'({images}, inventory {inventory}).')
    for line in inventory.read_text().splitlines():
        expected, name = line.split(maxsplit=1)
        path = images / name.strip()
        digest = hashlib.sha256()
        with path.open('rb') as stream:
            for chunk in iter(lambda: stream.read(8 * 1024**2), b''):
                digest.update(chunk)
        if digest.hexdigest() != expected:
            raise SystemExit(f'Image checksum mismatch: {path}')
        print(f'Verified {path.name}', flush=True)
    for name, target in [('system.img', 'system-qemu.img'),
                         ('vendor.img', 'vendor-qemu.img'),
                         ('ramdisk.img', 'ramdisk-qemu.img'),
                         ('build.prop', 'system/build.prop')]:
        path = images / name
        if path.is_symlink() and path.readlink() == Path(target):
            continue
        if path.exists() or path.is_symlink():
            raise SystemExit(f'Refusing to replace {path}')
        path.symlink_to(target)
    created = prepare_avd(profile, images) if profile['template'] else False
    set_host_microphone(avd_dir(profile), args.host_microphone)
    command = [str(emulator), '-avd', profile['avd'],
               '-sysdir', str(images), '-port', profile['port'],
               '-grpc', profile['grpc'], '-grpc-use-token',
               '-no-snapshot-load', '-no-snapshot-save', '-show-kernel', '-verbose',
               '-logcat-output', str(profile['logcat'])]
    if args.wipe_data:
        command.append('-wipe-data')
    if args.host_microphone:
        command.append('-allow-host-audio')
    if args.ram_mib:
        command += ['-memory', str(args.ram_mib)]
    gpu = args.gpu or profile['gpu']
    if gpu:
        command += ['-gpu', gpu]
    if args.feature:
        command += ['-feature', args.feature]
    if profile['skin'] and not args.no_frame:
        skins = runtime / 'look/skins'
        if not (skins / profile['skin'] / 'layout').exists():
            subprocess.run([sys.executable, str(root / 'tools/graphene/look/make_frame.py')],
                           check=True)
        command += ['-skindir', str(skins), '-skin', profile['skin']]
    env = os.environ.copy()
    env['ANDROID_SDK_ROOT'] = str(Path.home() / 'Library/Android/sdk')
    if profile['avd_home']:
        env['ANDROID_AVD_HOME'] = str(profile['avd_home'])
    profile['records'].mkdir(parents=True, exist_ok=True)
    with profile['log'].open('ab') as log:
        process = subprocess.Popen(command, stdin=subprocess.DEVNULL, stdout=log,
                                   stderr=subprocess.STDOUT, env=env,
                                   cwd=root, start_new_session=True)
    record = {'started': time.time(), 'pid': process.pid, 'command': command,
              'verified_inventory': str(inventory), 'wiped_data': args.wipe_data,
              'image_identity': profile['identity']}
    if profile['avd_home']:
        record.update(profile=args.profile, avd_home=str(profile['avd_home']), avd_created=created)
    records = profile['records']
    (records / 'launch.json').write_text(json.dumps(record, indent=2) + '\n')
    (records / f'launch-{process.pid}.json').write_text(json.dumps(record, indent=2) + '\n')
    profile['pid'].write_text(str(process.pid) + '\n')
    print(f'Launched {args.profile} emulator PID {process.pid} on emulator-{profile["port"]}; '
          f'log: {profile["log"]}')


if __name__ == '__main__':
    main()
