"""Compare both signed releases with the same localized, synthetic game profiles."""
import io, tarfile, zipfile, subprocess, sys, tempfile, shutil
from pathlib import Path

program=r"""
from test_ub2_regional_patches import *
from hashlib import sha256
import xml.etree.ElementTree as ET
from contextlib import redirect_stdout
from io import StringIO

image=sample()
base=0xc00
already=set()
for item in ET.parse(XML).iter('Metadata'):
    if item.get('Name') not in ('Disable SSAO','Disable Depth of Field','Disable Motion Blur',
                                'Disable Bloom','Disable Soft Particles','Disable MSAA (1x)'):continue
    for line in item.iter('Line'):
        p=line.get('Pattern')
        if p in already:continue
        already.add(p)
        row=bytes(0 if b==None else b for b in patches.parse_pattern(p))
        image[base:base+len(row)]=row
        if item.get('Name')=='Disable SSAO':struct.pack_into('<i',image,base+12,64)
        base+=128
keys=['patch_disable_ssao','patch_disable_motion_blur','patch_disable_dof','patch_disable_bloom',
      'patch_disable_soft_particles','disable_dynamic_shadows','patch_msaa_1x']
env={'GOW3_ANDROID_PORT':'1','GOW3_BIONIC_RUNNER':'run-bionic.sh','GOW3_DEVICE_MEM_MB':'16000'}
for title in ['CUSA01623','CUSA01715','CUSA01720','CUSA01725']:
    for version in ('01.00','01.02'):
        for mode in ('default','on','off'):
            with tempfile.TemporaryDirectory() as tmp:
                d=Path(tmp); game=d/'game'; out=d/'out'; game.mkdir(); out.mkdir()
                (game/'eboot.bin').write_bytes(b'local regional test')
                (out/'eboot.elf').write_bytes(elf(image))
                config=d/'gow3.ini'
                config.write_text('render_resolution=360p\nengine_fps=60\nexpand_video_arena=1\n'+
                    ('' if mode=='default' else ''.join(k+'='+str(int(mode=='on'))+'\n' for k in keys)))
                with patch.object(patches,'game_sfo',return_value={'TITLE_ID':title,'APP_VER':version,'TITLE':'Localized'}),redirect_stdout(StringIO()):
                    plan=launch_env.derive(game,config,d/'state.json',env,regional_out=out)
                status=json.loads((out/'patch_status.json').read_text())
                assert status['title_id']==title
                assert 'Resolution Patch - 720p' in status['applied']
                if mode=='on': assert 'Disable Bloom' in status['applied']
                if hasattr(patches,'KR_SIZES'):
                    updates=plan['updates']
                    assert updates.pop('GOW3_PORT_SCALER')=='off'
                    assert updates.pop('GOW3_PORT_OUTPUT')==''
                    assert updates.pop('GOW3_PORT_MSAA_1X')==str(int(mode=='on' and 'Disable MSAA (1x)' in status['applied']))
                print(json.dumps([title,version,mode,plan['patch_names'],plan['dmem'],plan['vblank'],
                    status['patches_sha256'],status['skipped'],plan['updates']],sort_keys=True))
"""
def results(path):
    with tempfile.TemporaryDirectory() as tmp,zipfile.ZipFile(path) as apk:
        d=Path(tmp)
        with tarfile.open(mode='r:gz',fileobj=io.BytesIO(apk.read('assets/runtime.payload'))) as t:
            for member in t:
                if not member.isfile():continue
                if not (member.name.startswith('gow3port/scripts/') and member.name.endswith('.py') or member.name=='gow3port/patches/God_of_War_III_Remastered.xml'):continue
                dest=d/member.name.removeprefix('gow3port/')
                assert dest.resolve().is_relative_to(d)
                dest.parent.mkdir(parents=True,exist_ok=True)
                dest.write_bytes(t.extractfile(member).read())
        (d/'tests').mkdir()
        shutil.copyfile('tests/test_ub2_regional_patches.py',d/'tests/test_ub2_regional_patches.py')
        (d/'tests/compare.py').write_text(program)
        p=subprocess.run([sys.executable,'tests/compare.py'],cwd=d,capture_output=True,text=True)
        if p.returncode: raise RuntimeError(p.stderr[-1250:])
        return p.stdout.splitlines()
baseline=results('/tmp/prev.apk')
candidate=results(next(Path('delivery').glob('*.apk')))
assert len(baseline)==24 and baseline==candidate
print('PASS: signed 0.60 and candidate produce identical overseas effect tables and launch settings across 24 synthetic cases')