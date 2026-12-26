#!/usr/bin/env python3
"""Stage the optional V79 Lite payload for an explicitly private test build.

Supply local, unmodified inputs. No downloads, APK installation, helper app,
vendor FastRPC library or game files are part of this operation. The launcher
must provide the private arm64/lib on LD_LIBRARY_PATH and pass arm64/fsr4 as
the writable model root. libcdsprpc.so comes from the device, if available.

Pins and asset layout from Link-248/asterwake at
d9d6cf756fc3d62716ab88863042a1b804214421:
android/{NPU.md,tools/stage_npu.py,app/npu.gradle}, dm/gfx/tools/fsr4_lite_720.py.
Keep this input out of public workflows and releases.
"""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
from tempfile import TemporaryDirectory, TemporaryFile
from zipfile import ZipFile

# pellaaa93/asterwake v1.0.13-odin3-fsr4, com.qualcomm.qti:qnn-runtime:2.52.0.
MODEL_SHA = '85d43fd29b74858023ba9391edc9242235b97c7ef220498aaf0577079b17c96d'
QNN_SHA = '02fb79bc70368e86a27c4d26f54cb030f51575f18ee1cc9bd5f2fdf195b30f6c'
GENERATOR_SHA = 'f73514ddb76165f556034556a75c2440180a6edd59c59eba001956c5742b9623'
FULL_SHA = '8b5a74ef6d12cc28a7607e79c9302e5655e70cb1bfd846c863d0eac7eed09a7b'
SMALL_SHA = 'bbc15e3da4f53acb467e13469447fdc75a57eef220149caf40fc6430eb797485'

ARM = 'gow3port/arm64/'
LITE = ARM + 'fsr4/fsr412_lite/'
GRAPH = ('fsr412_lite_zc_s8.wpack', 'fsr412_lite_zc_i8.wpack')
SHADERS = tuple(f'{n:04}.spv' for n in (*range(11), 13))
FULL = (*SHADERS, *GRAPH, 'weights.bin')
SMALL = tuple('720_' + name for name in SHADERS + GRAPH)
MODEL = {'assets/fsr4/fsr412_lite/' + name: LITE + name for name in FULL}
JNI = 'jni/arm64-v8a/'
SKEL = 'libQnnHtpV79Skel.so'
QNN = {JNI + name: ARM + 'lib/' + name for name in
       ('libQnnHtp.so', 'libQnnSystem.so', 'libQnnHtpPrepare.so', 'libQnnHtpV79Stub.so')}
QNN[JNI + SKEL] = ARM + 'fsr4/adsp/' + SKEL
for notice in ('LICENSE.pdf', 'NOTICE.txt'):
    QNN[notice] = ARM + 'fsr4/notices/qnn/' + notice

MAX_MEMBER = 128 << 20
MAX_TOTAL = 512 << 20


def expected_files(with_720: bool):
    files = set(MODEL.values()) | set(QNN.values())
    if with_720:
        files.update(LITE + name for name in SMALL)
    return files


def verified_copy(path, target, expected, limit):
    # Hash exactly the bytes later consumed, even if the input path changes.
    digest = hashlib.sha256()
    if path.is_symlink() or not path.is_file():
        raise ValueError(f'Expected a regular input file: {path}')
    with path.open('rb') as source:
        info = os.fstat(source.fileno())
        if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= limit:
            raise ValueError(f'Unexpected input type or size: {path}')
        for chunk in iter(lambda: source.read(1 << 20), b''):
            if target.tell() + len(chunk) > limit:
                raise ValueError(f'Oversized input: {path}')
            digest.update(chunk)
            target.write(chunk)
    if digest.hexdigest() != expected:
        raise ValueError(f'Unexpected SHA-256 for {path.name}')


def unpack(path, expected, mapping, root):
    # A source member name is never used as a filesystem path. Only the
    # exact host libraries, DSP skeleton, notices and model data are read.
    with TemporaryFile(dir=root.parent) as snapshot:
        verified_copy(path, snapshot, expected, 1 << 30)
        snapshot.seek(0)
        with ZipFile(snapshot) as archive:
            entries = {}
            total = 0
            for entry in archive.infolist():
                name = entry.filename
                if (entry.orig_filename != name or '\\' in name or ':' in name or
                        name.startswith('/') or '..' in name.split('/')):
                    raise ValueError(f'Unsafe archive name: {name!r}')
                if name not in mapping:
                    continue
                kind = stat.S_IFMT(entry.external_attr >> 16)
                if (name in entries or kind not in (0, stat.S_IFREG) or
                        entry.flag_bits & 1 or not 0 < entry.file_size <= MAX_MEMBER):
                    raise ValueError(f'Invalid or duplicate archive member: {name}')
                total += entry.file_size
                if total > MAX_TOTAL:
                    raise ValueError('Oversized payload')
                entries[name] = entry
            if entries.keys() != mapping.keys():
                raise ValueError(f'Missing members: {sorted(mapping.keys() - entries.keys())}')
            for name, dest in mapping.items():
                target = root / dest
                target.parent.mkdir(parents=True, exist_ok=True)
                with archive.open(entries[name]) as source, target.open('xb') as out:
                    shutil.copyfileobj(source, out, 1 << 20)
                    if out.tell() != entries[name].file_size:
                        raise ValueError(f'Incomplete member: {name}')


def verify_tier(folder, names, expected):
    digest = hashlib.sha256()
    for name in sorted(names):
        path = folder / name
        if path.is_symlink() or not path.is_file() or not 0 < path.stat().st_size <= MAX_MEMBER:
            raise ValueError(f'Invalid model asset: {name}')
        with path.open('rb') as source:
            for chunk in iter(lambda: source.read(1 << 20), b''):
                digest.update(chunk)
    if digest.hexdigest() != expected:
        raise ValueError('Unexpected Lite shader/graph set')


def stage(apk, aar, output, *, private=False, generator=None):
    if private is not True:
        raise ValueError('Only private builds may stage Lite')
    output = Path(output)
    if os.path.lexists(output):
        raise FileExistsError(f'Use a new staging directory: {output}')
    output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=output.parent) as tmp:
        root = Path(tmp) / 'payload'
        unpack(Path(apk), MODEL_SHA, MODEL, root)
        unpack(Path(aar), QNN_SHA, QNN, root)
        folder = root / LITE
        if (folder / 'weights.bin').stat().st_size != 27392:
            raise ValueError('Unexpected Lite weight size')
        verify_tier(folder, FULL, FULL_SHA)
        if generator is not None:
            tool = Path(tmp) / 'fsr4_lite_720.py'
            with tool.open('xb') as script:
                verified_copy(Path(generator), script, GENERATOR_SHA, 1 << 20)
            if not shutil.which('spirv-val'):
                raise RuntimeError('The 720p tier requires spirv-val from spirv-tools')
            subprocess.run([sys.executable, '-I', '-S', str(tool), str(folder)],
                           check=True, timeout=120)
            verify_tier(folder, FULL, FULL_SHA)
            verify_tier(folder, SMALL, SMALL_SHA)
        files = set()
        for path in root.rglob('*'):
            if path.is_symlink():
                raise ValueError('Unexpected staged link')
            if not path.is_dir():
                files.add(path.relative_to(root).as_posix())
        if files != expected_files(generator is not None):
            raise ValueError('Unexpected staged files')
        if os.path.lexists(output):
            raise FileExistsError(output)
        root.rename(output)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument('--private', required=True, action='store_true',
                        help='Confirm this is an opt-in private experiment')
    parser.add_argument('model_apk', type=Path)
    parser.add_argument('qnn_aar', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--generator', type=Path, help='Pinned fsr4_lite_720.py to include 720p')
    args = parser.parse_args(argv)
    stage(args.model_apk, args.qnn_aar, args.output, private=args.private, generator=args.generator)
    print('Private Lite V79 assets verified:', args.output, '1080p + 720p' if args.generator else '1080p')


if __name__ == '__main__':
    main()
