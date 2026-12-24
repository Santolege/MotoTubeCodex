"""Package the Gradle debug APK without modifying the published downloads."""
import hashlib
import json
import re
import shutil
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
debug = root / 'app/build/outputs/apk/debug'
meta = json.loads((debug / 'output-metadata.json').read_text(encoding='utf8'))
element, = meta['elements']
name = 'MotoTubeCodex-' + element['versionName']
out = root / 'build/dist'
out.mkdir(parents=True, exist_ok=True)
apk = out / (name + '.apk')
shutil.copyfile(debug / element['outputFile'], apk)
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
                 'LICENSE', 'native.ps1', 'README.md', 'settings.gradle.kts', 'tests.py',
                 'build.ps1', 'tools/package.py', 'downloads/Install-MotoTubeCodex.cmd'):
        path = root / item
        for p in sorted(path.rglob('*')) if path.is_dir() else [path]:
            if not p.is_dir():
                z.write(p, 'MotoTubeCodex/' + p.relative_to(root).as_posix())
for path in (apk, usb, source):
    with zipfile.ZipFile(path) as z:
        if z.testzip():
            raise ValueError(path)
print(out)
