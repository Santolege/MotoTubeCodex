"""Package the Gradle APK without modifying the published downloads."""
import os
import subprocess
import sys
import hashlib
import json
import re
import shutil
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
variant = sys.argv[1] if len(sys.argv) > 1 else 'debug'
if variant not in ('debug', 'release'):
    raise ValueError(variant)
debug = root / 'app/build/outputs/apk' / variant
meta = json.loads((debug / 'output-metadata.json').read_text(encoding='utf8'))
element, = meta['elements']
name = 'MotoTubeCodex-' + element['versionName']
out = root / ('build/release' if variant == 'release' else 'build/dist')
out.mkdir(parents=True, exist_ok=True)
apk = out / (name + '.apk')
built = debug / element['outputFile']
if variant == 'release':
    tools = Path(os.environ['ANDROID_HOME']) / 'build-tools/35.0.0'
    info = subprocess.check_output([tools / 'aapt.exe', 'dump', 'badging', built])
    expected = f"package: name='com.santolege.mototubecodex' versionCode='{element['versionCode']}' versionName='{element['versionName']}'"
    if not info.startswith(expected.encode()) or b'application-debuggable' in info:
        raise ValueError("Unexpected application ID, version or debug flag")
    with zipfile.ZipFile(built) as binary:
        for abi in ('armeabi-v7a', 'arm64-v8a'):
            if binary.read(f'lib/{abi}/libmoto.so') != (root / f'app/src/main/jniLibs/{abi}/libmoto.so').read_bytes():
                raise ValueError('Unexpected JNI binary for ' + abi)
    print('Verified release identity, debug flag and both packaged ARM libraries')
shutil.copyfile(built, apk)
cmd = out / 'Install-MotoTubeCodex.cmd'
template = (root / 'downloads' / cmd.name).read_bytes()
installer, count = re.subn(rb'MotoTubeCodex-[\d.]+\.apk', apk.name.encode(), template)
if count != 1:
    raise ValueError('Unexpected installer template')
cmd.write_bytes(installer)
checksum = out / 'SHA256SUMS.txt'
checksum.write_text(hashlib.sha256(apk.read_bytes()).hexdigest() + '  ' + apk.name + '\n')
usb = out / (name + '-USB.zip')
source = out / (name + '-source.zip')
with zipfile.ZipFile(usb, 'w', zipfile.ZIP_DEFLATED) as z:
    for path in (apk, cmd, checksum):
        z.write(path, path.name)
with zipfile.ZipFile(source, 'w', zipfile.ZIP_DEFLATED) as z:
    for item in ('app/src', 'app/build.gradle.kts', 'app/proguard-rules.pro', 'assets',
                 'checks', '.gitignore', 'build.gradle.kts', 'core.rs', 'gradle.properties',
                 'LICENSE', 'RELEASE-1.6.8.md', 'native.ps1', 'README.md', 'settings.gradle.kts', 'tests.py',
                 'build.ps1', 'tools/package.py', 'downloads/Install-MotoTubeCodex.cmd'):
        path = root / item
        for p in sorted(path.rglob('*')) if path.is_dir() else [path]:
            if not p.is_dir():
                z.write(p, 'MotoTubeCodex/' + p.relative_to(root).as_posix())
for path in (apk, usb, source):
    with zipfile.ZipFile(path) as z:
        if z.testzip():
            raise ValueError(path)
with zipfile.ZipFile(usb) as z:
    for path in (apk, cmd, checksum):
        if z.read(path.name) != path.read_bytes():
            raise ValueError(path)
with zipfile.ZipFile(source) as z:
    for entry in z.namelist():
        if entry.endswith(('.jks', '.keystore', '.apk', '.dll', 'local.properties')):
            raise ValueError(entry)
        if z.read(entry) != (root / entry.split('/', 1)[1]).read_bytes():
            raise ValueError(entry)
    print(len(z.namelist()), 'source files verified')
(out / 'SHA256-ALL.txt').write_text(''.join(
    hashlib.sha256(path.read_bytes()).hexdigest() + '  ' + path.name + '\n'
    for path in (apk, usb, source)), encoding='ascii')
print(out)
