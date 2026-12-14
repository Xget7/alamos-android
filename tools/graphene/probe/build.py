#!/usr/bin/env python3
"""Build the diagnostic APK with the installed SDK, without Gradle downloads."""
from pathlib import Path
import subprocess
import zipfile

source = Path(__file__).resolve().parent
root = source.parents[2]
sdk = Path.home() / 'Library/Android/sdk'
tools = sdk / 'build-tools/37.0.0'
android = sdk / 'platforms/android-37.0/android.jar'
work = root / '.build/graphene-mac/probe'
work.mkdir(parents=True, exist_ok=True)
(work / 'classes').mkdir(exist_ok=True)
(work / 'dex').mkdir(exist_ok=True)


def run(*args):
    subprocess.run([str(arg) for arg in args], check=True)


run(tools / 'aapt2', 'link', '-I', android, '--manifest', source / 'AndroidManifest.xml',
    '-o', work / 'resources.apk')
run('javac', '-source', '11', '-target', '11', '-classpath', android,
    '-d', work / 'classes', source / 'MainActivity.java')
run(tools / 'd8', '--lib', android, '--min-api', '26', '--output', work / 'dex',
    *sorted((work / 'classes').rglob('*.class')))
with zipfile.ZipFile(work / 'resources.apk') as resources, zipfile.ZipFile(work / 'unsigned.apk', 'w') as apk:
    for name in resources.namelist():
        apk.writestr(name, resources.read(name))
    apk.write(work / 'dex/classes.dex', 'classes.dex')
run(tools / 'zipalign', '-f', '4', work / 'unsigned.apk', work / 'aligned.apk')
key = work / 'diagnostic.keystore'
if not key.exists():
    # Disposable local debug identity. This is never a production signing key.
    run('keytool', '-genkeypair', '-keystore', key, '-storepass', 'android',
        '-keypass', 'android', '-alias', 'diagnostic', '-keyalg', 'RSA',
        '-validity', '365', '-dname', 'CN=Alamos Emulator Diagnostic')
run(tools / 'apksigner', 'sign', '--ks', key, '--ks-pass', 'pass:android',
    '--out', work / 'probe.apk', work / 'aligned.apk')
run(tools / 'apksigner', 'verify', work / 'probe.apk')
print(work / 'probe.apk')
