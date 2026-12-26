#!/usr/bin/env python3
"""Add a second GPU library and a fixed-path selector to the verified 0.25 runtime."""
from pathlib import Path
from zipfile import ZipFile
import io
import sys
import tarfile

from rumble_payload import ASSETS, TARGETS, START, prepare, payload
from stage_dual_release import digest, pin, tar_members

BASE = Path('out/port-0.25.apk')
SHA256 = '4ddbce39d91542e7264c7e95fcbca60d19b40b955850fb24cd43ef1bc30a7d7f'


EXTRA = 'gow3port/arm64/lib/sync2/libgow3gpu.so'
GPU = Path('out/bionic/lib/libgow3gpu.so')
# Both AOT and gameplay run these scripts from the installed archive.
REGIONAL = {'gow3port/scripts/' + name: Path('scripts') / name
            for name in ('patches.py', 'launch_env.py')}


def select_renderer(start):
    script = Path(__file__).with_name('run-bionic.sh').read_bytes()
    marker, end = b'# BEGIN PORT RENDERER', b'# END PORT RENDERER'
    old = b"""if [ "$mode" != aot-compile ]; then
    "$probe" --vulkan-only || { echo 'Bionic Vulkan driver initialization failed' >&2; exit 4; }
fi"""
    if start.count(old) != 1 or marker in start:
        raise ValueError('Unrecognized Vulkan preflight')
    section = script[script.index(marker):script.index(end)+len(end)]
    check = b'# BEGIN PORT PATCH CHECK'
    finish = b'# END PORT PATCH CHECK'
    anchor = b'# Graphics options, patch selection and the direct memory (DMEM)/VBlank the selected patches need.'
    if start.count(anchor) != 1 or check in start:
        raise ValueError('Unrecognized regional preflight')
    probe = script[script.index(check):script.index(finish)+len(finish)]
    begin, end = b'# BEGIN PORT OUTPUT', b'# END PORT OUTPUT'
    output = script[script.index(begin):script.index(end)+len(end)]
    before = b'cd "$base"\ncompiler='
    if start.count(before) != 1: raise ValueError("Unsupported handoff to local compiler")
    return (start.replace(old, section).replace(anchor, probe+b'\n'+anchor)
            .replace(before, output+b'\n'+before))


def add_renderer(original):
    result = io.BytesIO()
    with tarfile.open(fileobj=io.BytesIO(original),mode='r:gz') as src, \
            tarfile.open(fileobj=result,mode='w:gz',compresslevel=5) as dst:
        for member in src:
            if member.name == EXTRA:
                raise ValueError('Duplicate renderer')
            if member.name == START or member.name in REGIONAL:
                if not member.isfile():
                    raise ValueError('Not a runtime script')
                script = (select_renderer(src.extractfile(member).read()) if member.name == START
                          else REGIONAL[member.name].read_bytes())
                member.size = len(script)
                dst.addfile(member, io.BytesIO(script))
            else:
                dst.addfile(member, src.extractfile(member) if member.isfile() else None)
        info = tarfile.TarInfo(EXTRA)
        info.mode,info.size = 0o755,GPU.stat().st_size
        with GPU.open('rb') as f:
            dst.addfile(info, f)
    return result.getvalue()


def verify_renderer(reference, built):
    original = payload(reference, 'runtime')
    expected = tar_members(original)
    with tarfile.open(fileobj=io.BytesIO(original),mode='r:gz') as src:
        script = select_renderer(src.extractfile(START).read())
    expected[START] = (*expected[START][:3],digest(script))
    for name, local in REGIONAL.items():
        expected[name] = (*expected[name][:3], digest(local.read_bytes()))
    expected[EXTRA] = (0o755,tarfile.REGTYPE,'',digest(GPU.read_bytes()))
    actual = tar_members(payload(built, 'runtime'))
    if expected != actual:
        raise ValueError('Unapproved native payload delta')
    print('PASS: verified 0.25 runtime members, only selector, regional scripts and Sync2 GPU changed',len(actual))


def contents(z):
    names = z.namelist()
    if len(names) != len(set(names)):
        raise ValueError('Duplicate APK entry')
    for name in names:
        if name.lower().endswith(('.pkg','.sprx','.sfo','.self','.dll','eboot.bin','boot-linked.bin','patches.bin')):
            raise ValueError('Unexpected game data or external DLL')
    return {name: digest(z.read(name)) for name in names
            if name.startswith(('assets/', 'lib/')) and not name.endswith('/')
            and not name.startswith('assets/dexopt/')}


def main():
    notice = Path('gpu/shadps4/video_core/host_shaders/SPATIAL-NOTICES.md').read_bytes()
    pin(BASE, SHA256)
    with ZipFile(BASE) as reference:
        if sys.argv[1:] == ['prepare']:
            prepare(reference)
            (ASSETS / 'upscaler_notices.txt').write_bytes(notice)
            for prefix in TARGETS:
                data = payload(reference, prefix)
                if prefix == 'runtime':
                    data = add_renderer(data)
                    checksum = (digest(data) + '\n').encode()
                else:
                    checksum = reference.read('assets/'+prefix+'.sha256')
                (ASSETS / (prefix + '.payload')).write_bytes(data)
                (ASSETS / (prefix + '.sha256')).write_bytes(checksum)
        elif len(sys.argv) == 3 and sys.argv[1] == 'verify':
            with ZipFile(sys.argv[2]) as built:
                a, b = contents(reference), contents(built)
                if b.pop('assets/upscaler_notices.txt', None) != digest(notice):
                    raise ValueError('Missing or altered spatial shader notices')
                changed = [name for name in a.keys() | b.keys() if a.get(name) != b.get(name)]
                if set(changed) != {'assets/runtime.payload','assets/runtime.sha256'}:
                    raise ValueError('Unexpected packaged changes: '+str(changed))
                verify_renderer(reference, built)
                print('PASS: unchanged 0.25 Mali, driver, JNI and notice entries',len(a)-len(changed))
        else:
            raise ValueError('Expected prepare or verify APK')


if __name__ == '__main__':
    main()
