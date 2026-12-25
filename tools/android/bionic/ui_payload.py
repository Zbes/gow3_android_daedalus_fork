#!/usr/bin/env python3
"""Keep the exact signed 0.24 runtime in an Android HUD and display update."""
from pathlib import Path
from zipfile import ZipFile
import sys

from rumble_payload import ASSETS, TARGETS, prepare, payload
from stage_dual_release import digest, pin

BASE = Path('out/port-0.24.apk')
SHA256 = '06914fea851d19fe67f7ad339233cc41a167fdacc323411e9a4391a5b993e0ba'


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
    pin(BASE, SHA256)
    with ZipFile(BASE) as reference:
        if sys.argv[1:] == ['prepare']:
            prepare(reference)
            for prefix in TARGETS:
                data = payload(reference, prefix)
                (ASSETS / (prefix + '.payload')).write_bytes(data)
                (ASSETS / (prefix + '.sha256')).write_bytes(reference.read('assets/'+prefix+'.sha256'))
        elif len(sys.argv) == 3 and sys.argv[1] == 'verify':
            with ZipFile(sys.argv[2]) as built:
                a, b = contents(reference), contents(built)
                changed = [name for name in a.keys() | b.keys() if a.get(name) != b.get(name)]
                if changed:
                    raise ValueError('Unexpected packaged changes: '+str(changed))
                print('PASS: all',len(a),'native libraries, runtime payloads and assets match signed 0.24')
        else:
            raise ValueError('Expected prepare or verify APK')


if __name__ == '__main__':
    main()
