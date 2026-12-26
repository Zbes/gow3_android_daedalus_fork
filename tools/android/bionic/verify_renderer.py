#!/usr/bin/env python3
"""Check the second renderer against the real dynamic interfaces in the pinned APK."""
import io
import os
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import tempfile
from zipfile import ZipFile

def symbols(path, defined):
    dyn = subprocess.check_output(['readelf', '--dyn-syms', '--wide', path], text=True)
    return {p[7].split('@')[0] for p in (line.split() for line in dyn.splitlines())
            if len(p) >= 8 and p[0].endswith(':') and (p[6] != 'UND') == defined and
            p[4] in (('GLOBAL', 'WEAK') if defined else ('GLOBAL',))}

def links(path):
    data = subprocess.check_output(['readelf', '-dW', path], text=True)
    assert 'Library soname: [libgow3gpu.so]' in data
    return set(re.findall(r'Shared library: \[([^\]]+)\]', data))

def check(apk, renderer, temp):
    with ZipFile(apk) as z, tarfile.open(mode='r:gz', fileobj=io.BytesIO(z.read('assets/runtime.payload'))) as tar:
        for rel in ['bin/gow3-probe', 'lib/libgow3gpu.so', 'lib/libgow3cpu.so', 'lib/libc++_shared.so']:
            (temp/Path(rel).name).write_bytes(tar.extractfile('gow3port/arm64/'+rel).read())
    prior = temp/'libgow3gpu.so'
    probe = temp/'gow3-probe'
    cpu = temp/'libgow3cpu.so'
    assert '[libgow3gpu.so]' in subprocess.check_output(['readelf','-dW',probe],text=True)
    old, new = links(prior), links(renderer)
    lite = os.environ.get("GOW3_BUILD_LITE") == "1"
    if lite:
        if old - new or new - old - {'liblog.so'}:
            raise ValueError('Unexpected Lite DT_NEEDED change: '+str(old ^ new))
    else:
        assert old == new
    clients = symbols(probe,False) | symbols(cpu,False)
    required = symbols(prior, True) & clients
    missing = sorted(required - symbols(renderer,True))
    if not required or missing:
        raise ValueError('Incompatible renderer exports: '+str(missing[:12]))
    available = symbols(prior,False) | symbols(cpu,True) | symbols(probe,True) | symbols(temp/'libc++_shared.so',True)
    if lite:
        # Allow only public ARM64 symbols exported by the target API stubs.
        # Do not assume the V79 runtime exists at link time.
        stubs = Path(os.environ["GOW3_NDK"])/"toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/30"
        for soname in new & {'liblog.so','libandroid.so','libnativewindow.so','libc.so','libdl.so','libm.so'}:
            available |= symbols(stubs/soname,True)
    extra = sorted(symbols(renderer,False) - available)
    if extra:
        raise ValueError('Unverified new GPU dependencies: '+str(extra[:12]))
    data = renderer.read_bytes()
    assert data[:6] == b'\x7fELF\x02\x01' and data[18:20] == b'\xb7\x00'
    for token in (b'PORT_RENDERER active=', b'PORT_TEXTURE op=', b'PORT_TEXTURE op=split', b'PORT_EFFECTS views=', b'PORT_REUSE op=', b'vkQueueSubmit2',
                  b'vkCmdPipelineBarrier2', b'GOW3_LSFG_FRAMES', b'GOW3_LSFG_STATS',
                  b'framegen.stats', b'driver-sync2-v1', b'GOW3_PORT_RENDERER'):
        if token not in data: raise ValueError('Missing feature: '+repr(token))
    print('PASS: ARM64 renderer ABI, Vulkan Sync2, scoped layers, isolated cache and LSFG controls',len(required))

if __name__ == '__main__':
    with tempfile.TemporaryDirectory() as tmp:
        check(Path(sys.argv[1]),Path(sys.argv[2]),Path(tmp))
