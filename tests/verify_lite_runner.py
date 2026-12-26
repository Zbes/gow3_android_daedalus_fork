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
block += """
if [ "${GOW3_PORT_SCALER:-}" = fsr41 ]; then
    [ "${ADSP_LIBRARY_PATH%%;*}" = "$GOW3_PORT_LITE_DIR/adsp" ] || exit 22
    case "$LD_LIBRARY_PATH" in
        *:/vendor/lib64) ;;
        *) exit 24 ;;
    esac
    case "$LD_LIBRARY_PATH" in
        *"$runtime/lib/sync2:$runtime/lib:/custom-gpu:/vendor/lib64") ;;
        *) exit 25 ;;
    esac
    if [ "$GOW3_PORT_LITE_DIR" != "$runtime/fsr4" ]; then
        [ "${LD_LIBRARY_PATH%%:*}" = "$lite_root/lib" ] || exit 23
    fi
else
    [ "$LD_LIBRARY_PATH" = "$runtime/lib/sync2:$runtime/lib:/custom-gpu" ] || exit 26
fi
"""
block += '\nprintf "%s|%s|%s|%s\\n" "$GOW3_PORT_SCALER" "$GOW3_SCREEN_W" "$GOW3_SCREEN_H" "${GOW3_PORT_LITE_DIR:-}"\n'
with TemporaryDirectory() as tmp:
    base = Path(tmp)
    runtime = base / 'arm64'
    pack = [runtime/p for p in ('fsr4/adsp/libQnnHtpV79Skel.so','lib/libQnnHtpV79Stub.so',
                                 'fsr4/fsr412_lite/weights.bin')]
    for p in pack:
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(b'synthetic presence marker')

    def run(*, mode='game', renderer='sync2', eligible='1', multiplier='0',
            zero=False, output='1920x1080', scaler='fsr41'):
        env = dict(PATH=os.environ['PATH'], base=tmp, files=tmp, runtime=str(runtime), mode=mode,
                   LD_LIBRARY_PATH=f'{runtime}/lib/sync2:{runtime}/lib:/custom-gpu',
                   GOW3_PORT_RENDERER=renderer, GOW3_PORT_LITE_ELIGIBLE=eligible,
                   GOW3_SCREEN_W='1280', GOW3_SCREEN_H='720', GOW3_PORT_OUTPUT=output,
                   GOW3_PORT_SCALER=scaler, GOW3_PORT_LITE_DIR='/should-never-survive')
        (base/'framegen.state').write_text(f'multiplier={multiplier}\nflow=0.75\nzero_fg={int(zero)}\n')
        return subprocess.check_output(['sh', '-eu'], input=block, env=env, text=True).splitlines()[-1]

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
    assert run(mode='aot-compile') == disabled
    for p in pack:
        p.write_bytes(b'')
        assert run() == disabled
        p.write_bytes(b'synthetic presence marker')
    local = base/'port-lite-v79'/'ready'
    local.parent.mkdir()
    runtime.rename(local)
    assert run(multiplier='2') == disabled
    (local/'complete').write_text('verified')
    assert run(multiplier='2',zero=True) == f'fsr41|1920|1080|{local}/fsr4'
    print('PASS: Lite + both 2x engines, 3x/4x isolation, classic fallback, local pack, AOT and spatial filters')
