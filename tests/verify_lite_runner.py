#!/usr/bin/env python3
"""Check the actual presentation block inserted into the pinned Bionic runner."""
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools/android/bionic"))
from ui_payload import BASE, START, select_renderer, payload
import io
import tarfile

with ZipFile(BASE) as apk:
    with tarfile.open(fileobj=io.BytesIO(payload(apk, "runtime")), mode="r:gz") as tar:
        script = select_renderer(tar.extractfile(START).read()).decode()
subprocess.run(["sh", "-n"], text=True, input=script, check=True)
block = script.split("# BEGIN PORT OUTPUT", 1)[1].split("# END PORT OUTPUT", 1)[0]
# Use the actual packaged cache gate and child handoff. On the host the
# compiler and probe are stand-ins that enforce their process environments.
gate = script.index('cd "$base"\ncompiler=')
handoff = script[gate:].replace("/system/bin/sh -c ", "/bin/sh -c ")
assert "PORT_AOT phase=" in handoff and "PORT_QNN scope=game" in handoff
assert not any("/vendor/lib64" in line and "LD_LIBRARY_PATH" in line for line in script[:gate].splitlines())
assert handoff.count('candidate="$LD_LIBRARY_PATH:/system/lib64:/system_ext/lib64:/vendor/lib64"') == 1
assert handoff.index('AOT: local ARM64 code ready') < handoff.index('candidate="$LD_LIBRARY_PATH')
# Stand in for the optional vendor file on the Linux host. Leave the actual
# library search order unchanged for the child environment assertions.
handoff = handoff.replace('/vendor/lib64/libcdsprpc.so', '"$TEST_ROOT/rpc.so"')
block = '''
base=$TEST_ROOT
files=$base
runtime=$base/arm64
game=$base/game
out=$base/out
python=$base/python
probe=$base/probe
turnip=test
chip=test
''' + block + '''
[ "$LD_LIBRARY_PATH" = "$ORIGINAL_LD" ] && [ "$ADSP_LIBRARY_PATH" = /test/dsp ] || exit 20
''' + handoff + '''
[ "$LD_LIBRARY_PATH" = "$ORIGINAL_LD" ] && [ "$ADSP_LIBRARY_PATH" = /test/dsp ] || exit 21
'''
compiler_check = """#!/bin/sh
[ "$LD_LIBRARY_PATH" = "$ORIGINAL_LD" ] && [ "$ADSP_LIBRARY_PATH" = /test/dsp ] || exit 22
if [ "$FAIL_CACHE" != 0 ]; then exit "$FAIL_CACHE"; fi
echo "$TEST_ROOT/cache"
"""
probe_check = """#!/bin/sh
set -eu
[ "$1" = "$TEST_ROOT/cache/boot-native.bin" ] && [ "$2" = --content-profile ] || exit 23
expected=$ORIGINAL_LD
dsp=/test/dsp
if [ "$GOW3_PORT_SCALER" = fsr41 ]; then
    dsp="$GOW3_PORT_LITE_DIR/adsp;$dsp"
    if [ "$GOW3_PORT_LITE_DIR" != "$TEST_ROOT/arm64/fsr4" ]; then
        expected="$TEST_ROOT/port-lite-v79/ready/lib:$expected"
    fi
    if [ "$EXPECT_RPC" = system_first ]; then
        expected="$expected:/system/lib64:/system_ext/lib64:/vendor/lib64"
    fi
fi
[ "$LD_LIBRARY_PATH" = "$expected" ] && [ "$ADSP_LIBRARY_PATH" = "$dsp" ] || exit 24
echo "PROBE $$"
"""
block += '\nprintf "%s|%s|%s|%s\\n" "$GOW3_PORT_SCALER" "$GOW3_SCREEN_W" "$GOW3_SCREEN_H" "${GOW3_PORT_LITE_DIR:-}"\n'
with TemporaryDirectory() as tmp:
    base = Path(tmp)
    runtime = base / 'arm64'
    def fixtures():
        for path, body in [(base/'probe', probe_check), (base/'python', compiler_check),
                           (runtime/'aot/bin/libbbrecomp.so', '#!/bin/sh\nexit 1\n')]:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(body)
            path.chmod(0o755)
    fixtures()
    pack = [runtime/p for p in ('fsr4/adsp/libQnnHtpV79Skel.so','lib/libQnnHtpV79Stub.so',
                                 'fsr4/fsr412_lite/weights.bin')]
    for p in pack:
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(b'synthetic presence marker')

    def run(*, mode='game', renderer='sync2', eligible='1', multiplier='0',
            zero=False, output='1920x1080', scaler='fsr41', spatial='0', fail=0, rpc='system_first'):
        (base/'rpc.so').unlink(missing_ok=True)
        if rpc != 'unavailable':
            (base/'rpc.so').touch()
        command=block
        if rpc == 'probe_failed':
            command=block.replace('/bin/sh -c ":"', '/bin/sh -c "exit 1"')
        env = dict(PATH=os.environ['PATH'], TEST_ROOT=tmp, mode=mode,
                   ORIGINAL_LD=f'{runtime}/lib/sync2:{runtime}/lib:/custom-gpu',
                   ADSP_LIBRARY_PATH='/test/dsp', GOW3_PORT_NPU_SPATIAL=spatial, FAIL_CACHE=str(fail),
                   EXPECT_RPC=rpc,
                   LD_LIBRARY_PATH=f'{runtime}/lib/sync2:{runtime}/lib:/custom-gpu',
                   GOW3_PORT_RENDERER=renderer, GOW3_PORT_LITE_ELIGIBLE=eligible,
                   GOW3_SCREEN_W='1280', GOW3_SCREEN_H='720', GOW3_PORT_OUTPUT=output,
                   GOW3_PORT_SCALER=scaler, GOW3_PORT_LITE_DIR='/should-never-survive')
        (base/'framegen.state').write_text(f'multiplier={multiplier}\nflow=0.75\nzero_fg={int(zero)}\n')
        p = subprocess.run(['sh', '-eu'], input=command, env=env, text=True, capture_output=True)
        if fail:
            assert p.returncode == (7 if fail == 7 else 5), p
            assert f'PORT_AOT phase=--require-cache rc={fail}' in p.stderr and 'PORT_GAME_PID' not in p.stdout
            return
        assert p.returncode == 0, p
        if mode == 'aot-compile':
            assert 'PORT_GAME_PID' not in p.stdout and 'PORT_OUTPUT scaler=off' in p.stdout
            return
        lines = p.stdout.splitlines()
        pid = next(line.split()[1] for line in lines if line.startswith('PORT_GAME_PID '))
        assert f'PROBE {pid}' in lines
        if spatial == '1':
            assert 'PORT_SR loading' in p.stdout
        if lines[-1].startswith('fsr41|'):
            assert f'PORT_QNN scope=game rpc_order={rpc}' in lines
        else:
            assert 'PORT_QNN scope=game' not in p.stdout
        return lines[-1]

    assert run() == f'fsr41|1920|1080|{runtime}/fsr4'
    assert run(output='1280x720') == f'fsr41|1280|720|{runtime}/fsr4'
    for scaler in ('fsr1','sgsr1'):
        assert run(scaler=scaler) == f'{scaler}|1920|1080|'
    disabled = 'off|1280|720|'
    for zero in (False,True):
        assert run(multiplier='2',zero=zero) == f'fsr41|1920|1080|{runtime}/fsr4'
    assert run(renderer='classic',multiplier='2',zero=True) == disabled
    assert 'multiplier=0' in (base/'framegen.state').read_text()
    assert run(renderer='classic',multiplier='2',zero=False) == disabled
    assert 'multiplier=2' in (base/'framegen.state').read_text()
    for fg in ('3','4','invalid'):
        assert run(multiplier=fg) == disabled
    assert run(eligible='0') == disabled
    assert run(renderer='classic') == disabled
    run(mode='aot-compile')
    for p in pack:
        p.write_bytes(b'')
        assert run() == disabled
        p.write_bytes(b'synthetic presence marker')
    local = base/'port-lite-v79'/'ready'
    local.parent.mkdir()
    runtime.rename(local)
    fixtures()
    assert run(multiplier='2') == disabled
    (local/'complete').write_text('verified')
    assert run(multiplier='2',zero=True) == f'fsr41|1920|1080|{local}/fsr4'
    assert run(spatial='1') == f'fsr41|1920|1080|{local}/fsr4'
    for reason in ('unavailable','probe_failed'):
        assert run(spatial='1',rpc=reason) == f'fsr41|1920|1080|{local}/fsr4'
    print('PASS: FastRPC after platform libraries for the game only, optional file and failed probe covered')
    run(spatial='1',fail=7)
    run(spatial='1',fail=127)
    print('PASS: NPU 1.5x / Lite game-only paths, clean AOT and cleanup, cache failures and game PID')
    print('PASS: Lite + both 2x engines, 3x/4x isolation, classic fallback, local pack, AOT and spatial filters')
