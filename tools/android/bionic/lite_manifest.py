#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Describe the pinned inputs for the local importer. No libraries or weights."""
from pathlib import Path
import hashlib
import struct
import sys

from stage_lite import ARM, LITE, SMALL, expected_files, verify_tier, FULL, FULL_SHA, SMALL_SHA


def geometry(data, small):
    # Every 720p modification is a layout integer. Exclude executable code and
    # coefficients even if the upstream generator or its inputs change.
    if len(data) != len(small) or len(data) % 4:
        raise ValueError('Lite layout alignment')
    allowed = {640,360,320,180,641,361,321,181,642,322,642*16,322*16}
    high, low = 642*362, 322*182
    offset = (high*32 + 4095) & ~4095
    allowed.update((362,182,high,low,16*high,16*low,16*low+4,16*low+8,16*low+12,
                    32*low,offset,offset//16,offset//16+low))
    edits = []
    for i in range(0, len(data), 4):
        if data[i:i+4] != small[i:i+4]:
            value, = struct.unpack_from('<I', small, i)
            if value not in allowed:
                raise ValueError(f'Unknown geometry constant {value}')
            edits.append(f'{i}:{value}')
    return ','.join(edits) or '-'


def generate(root):
    folder = root/LITE
    verify_tier(folder,FULL,FULL_SHA)
    verify_tier(folder,SMALL,SMALL_SHA)
    for path in sorted(expected_files(True)):
        data = (root/path).read_bytes()
        edits = '-'
        if Path(path).name in SMALL:
            edits = geometry((folder/Path(path).name[4:]).read_bytes(), data)
        yield f'{path[len(ARM):]} {hashlib.sha256(data).hexdigest()} {len(data)} {edits}'


if __name__ == "__main__":
    rows = list(generate(Path(sys.argv[1])))
    assert len(rows) == 36
    Path(sys.argv[2]).write_text('\n'.join(rows)+'\n', encoding='ascii')
    print('PASS: 36 private V79 input fingerprints and checked 720p geometry')
