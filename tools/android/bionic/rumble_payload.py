#!/usr/bin/env python3
"""Install the verified Android probe and the opt-in LSFG 4 provider.

The release bundles two different renderers and probes. Extract link inputs
from the official, pinned APK and keep every other runtime member byte-identical.
"""
import io
from pathlib import Path
import sys
import tarfile
import zipfile

from validate_apk import validate_payload
from stage_dual_release import digest, pin, tar_members

ORIGINAL = Path('out/upstream.apk')
SHA256 = '69d5bbcbdc41663a98ecfb5cc0dc081742f1a26263fad6692ce0a51d666bea2a'
JNI = Path('out/bionic/apk-jni/arm64-v8a')
ASSETS = Path('out/android-release/assets')
LIB = Path('out/bionic/lib')
PROBE = 'gow3port/arm64/bin/gow3-probe'
START = 'gow3port/run-bionic.sh'
MODEL = 'gow3port/arm64/lib/libgow3lsfg4.so'
NOTICES = 'gow3port/licenses/lsfg4-license.txt'
def model_files():
    lib = Path('out/libgow3lsfg4.so').read_bytes()
    license = Path('out/lsfg4-license.txt').read_bytes()
    if not (lib.startswith(b'\x7fELF\x02\x01') and lib[18:20] == b'\xb7\x00' and
            all((b'bb_lsfg_'+sym+b'\x00') in lib for sym in [b'init',b'present',b'wait',b'shutdown'])
            and b'GPL-3.0-or-later' in license):
        raise ValueError('Unverified LSFG 4 model or missing licenses')
    return {MODEL: lib, NOTICES: license}

def select_engine(start):
    old=b'export GOW3_LSFG_LIB="$runtime/lib/libbloodframe.so"'
    if start.count(old)!=1:
        raise ValueError('Unknown frame generation loader')
    return start.replace(old,old + b"""
if [ "${GOW3_PORT_LSFG4:-0}" = 1 ]; then
    export GOW3_LSFG_LIB="$runtime/lib/libgow3lsfg4.so"
    export GOW3_LSFG_SYNC=host
    echo 'Experimental LSFG 4 provider selected'
fi""")

TARGETS = {'runtime': 'com.gow3.android.bionic', 'runtime.mali': 'com.gow3.android.bionic.malitest'}


def payload(apk, prefix):
    data = apk.read('assets/' + prefix + '.payload')
    checksum = apk.read('assets/' + prefix + '.sha256').decode()
    validate_payload(data, checksum, native_only=True, application_id=TARGETS[prefix])
    return data


def prepare(apk):
    JNI.mkdir(parents=True, exist_ok=True)
    for name in apk.namelist():
        if name.endswith('/') or '..' in Path(name).parts:
            continue
        if name.startswith(('assets/drivers/', 'assets/release-notices/')):
            path = ASSETS / Path(name).relative_to('assets')
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(apk.read(name))
        if name.startswith('lib/arm64-v8a/') and Path(name).name not in ('libfxdisplay.so','libfxio.so'):
            (JNI / Path(name).name).write_bytes(apk.read(name))


def link_inputs(apk, prefix):
    LIB.mkdir(parents=True, exist_ok=True)
    with tarfile.open(fileobj=io.BytesIO(payload(apk, prefix)), mode='r:gz') as archive:
        for name in ('libgow3cpu.so','libgow3gpu.so','libc++_shared.so'):
            (LIB / name).write_bytes(archive.extractfile('gow3port/arm64/lib/' + name).read())
        Path('out/reference-probe').write_bytes(archive.extractfile(PROBE).read())


def replace(apk, prefix):
    old = payload(apk, prefix)
    probe = Path('out/bionic/bin/gow3-probe').read_bytes()
    if not probe.startswith(b'\x7fELF') or b'GOW3_PAD_RUMBLE_SOCKET' not in probe:
        raise ValueError('Not a rumble-enabled runtime')
    data = io.BytesIO()
    with tarfile.open(fileobj=io.BytesIO(old),mode='r:gz') as src, \
            tarfile.open(fileobj=data,mode='w:gz',compresslevel=4) as out:
        for member in src:
            if member.name in (MODEL, NOTICES):
                raise ValueError('Duplicate model')
            if member.name == START:
                content = select_engine(src.extractfile(member).read())
                member.size = len(content)
                out.addfile(member, io.BytesIO(content))
            elif member.name == PROBE:
                member.size = len(probe)
                out.addfile(member, io.BytesIO(probe))
            else:
                out.addfile(member, src.extractfile(member) if member.isfile() else None)
        for name, content in model_files().items():
            info = tarfile.TarInfo(name)
            info.mode = 0o755 if name == MODEL else 0o644
            info.size = len(content)
            out.addfile(info,io.BytesIO(content))
    ASSETS.mkdir(parents=True,exist_ok=True)
    (ASSETS / (prefix + '.payload')).write_bytes(data.getvalue())
    (ASSETS / (prefix + '.sha256')).write_text(digest(data.getvalue()) + '\n')


def verify(original, final):
    if len(final.namelist()) != len(set(final.namelist())):
        raise ValueError('Duplicate APK entries')
    for name in final.namelist():
        if name.lower().endswith(('.pkg','.sprx','.sfo','.self','eboot.bin','boot-linked.bin','patches.bin')):
            raise ValueError('Unexpected game data: '+name)
    for prefix in TARGETS:
        old = tar_members(payload(original, prefix))
        new = tar_members(payload(final, prefix))
        changed = {k for k in old.keys() | new.keys() if old.get(k) != new.get(k)}
        if changed != {PROBE, START, MODEL, NOTICES} or old[PROBE][:3] != new[PROBE][:3] or old[START][:3] != new[START][:3]:
            raise ValueError(f'{prefix} unexpected component changes: {changed}')
        with tarfile.open(fileobj=io.BytesIO(payload(original, prefix)),mode='r:gz') as src, \
             tarfile.open(fileobj=io.BytesIO(payload(final, prefix)),mode='r:gz') as out:
            expected = {START: select_engine(src.extractfile(START).read()), **model_files()}
            for path, data in expected.items():
                if out.extractfile(path).read()!=data:
                    raise ValueError('Provider mismatch: '+path)
        print(prefix, 'verified',len(old)-2,'original members, both frame generators, CPU, AOT, GPU, regional scripts and drivers')
    def assets(z):
        return {n: digest(z.read(n)) for n in z.namelist()
                if n.startswith(('assets/','lib/')) and not n.endswith('/')
                and not n.startswith(('assets/runtime.', 'assets/dexopt/'))}
    a,b = assets(original), assets(final)
    if a != b:
        raise ValueError('Asset or JNI mismatch: '+str([n for n in a.keys() | b.keys() if a.get(n)!=b.get(n)]))
    print('All original JNI libraries, driver assets, overlays and notices match')


if __name__ == '__main__':
    pin(ORIGINAL, SHA256)
    with zipfile.ZipFile(ORIGINAL) as apk:
        action = sys.argv[1]
        if action == 'prepare':
            prepare(apk)
        elif action == 'verify':
            with zipfile.ZipFile(sys.argv[2]) as result:
                verify(apk, result)
        else:
            {'link': link_inputs, 'replace': replace}[action](apk, sys.argv[2])
