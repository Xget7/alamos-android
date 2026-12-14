#!/usr/bin/env python3
"""Build the wallpaper-setting APK with the installed SDK, bundling the framework wallpaper.

  python3 tools/graphene/look/setter/build.py   ->  .build/graphene-mac/look/alamos-look.apk
"""
from pathlib import Path
import subprocess
import zipfile

source = Path(__file__).resolve().parent
root = source.parents[3]
sdk = Path.home() / 'Library/Android/sdk'
tools = sdk / 'build-tools/37.0.0'
android = sdk / 'platforms/android-37.0/android.jar'
work = root / '.build/graphene-mac/look'
for directory in ('classes', 'dex'):
    (work / directory).mkdir(parents=True, exist_ok=True)


def run(*args):
    subprocess.run([str(arg) for arg in args], check=True)


run(tools / 'aapt2', 'link', '-I', android, '--manifest', source / 'AndroidManifest.xml',
    '-o', work / 'resources.apk')
run('javac', '-source', '17', '-target', '17', '-classpath', android,
    '-d', work / 'classes', source / 'SetWallpaper.java')
run(tools / 'd8', '--lib', android, '--min-api', '34', '--output', work / 'dex',
    *sorted((work / 'classes').rglob('*.class')))
unsigned = work / 'unsigned.apk'
with zipfile.ZipFile(work / 'resources.apk') as resources, \
        zipfile.ZipFile(unsigned, 'w', zipfile.ZIP_DEFLATED) as apk:
    for name in resources.namelist():
        apk.writestr(resources.getinfo(name), resources.read(name))
    apk.write(work / 'dex/classes.dex', 'classes.dex')
    # Stored, not deflated: the PNG is already compressed and AssetManager reads it directly.
    apk.write(root / 'os/vendor/alamos/overlay/frameworks/base/core/res/res/drawable-nodpi/default_wallpaper.png', 'assets/wallpaper.png', zipfile.ZIP_STORED)
run(tools / 'zipalign', '-f', '4', unsigned, work / 'aligned.apk')
key = work / 'look.keystore'
if not key.exists():
    # Disposable local debug identity for this emulator helper; never a production key.
    run('keytool', '-genkeypair', '-keystore', key, '-storepass', 'android',
        '-keypass', 'android', '-alias', 'look', '-keyalg', 'RSA',
        '-validity', '3650', '-dname', 'CN=Alamos Emulator Look')
run(tools / 'apksigner', 'sign', '--ks', key, '--ks-pass', 'pass:android',
    '--out', work / 'alamos-look.apk', work / 'aligned.apk')
run(tools / 'apksigner', 'verify', work / 'alamos-look.apk')
print(work / 'alamos-look.apk')
