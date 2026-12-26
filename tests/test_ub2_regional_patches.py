# SPDX-License-Identifier: GPL-2.0-or-later
"""Synthetic relocated images only: test regional patch discovery and the launch plan."""
import json
from pathlib import Path
import struct
import sys
import tempfile
import unittest

ROOT=Path(__file__).resolve().parent.parent
SCRIPTS=ROOT/'scripts'
if SCRIPTS.is_dir(): sys.path.insert(0,str(SCRIPTS))
import patches
import launch_env
from unittest.mock import patch

XML=Path(__file__).resolve().parent/'God_of_War_III_Remastered.xml'
if not XML.is_file(): XML=ROOT/'patches/God_of_War_III_Remastered.xml'

# Nine independent signature sites from the existing resolution fixture, shifted
# independently to mimic a regional build. No proprietary executable is needed.
FRAGMENTS=[(0x140, '48 8d 75 a0 89 c7 e8 b9 9d 0f 00 41 c7 45 0c 80 07 00 00'
                ' 41 c7 45 10 38 04 00 00 66 41 c7 45 14 80 07 66 41 c7 45 16 38 04'),
           (0x300, 'c7 04 24 38 04 00 00 48 8d 3d 42 e6 28 00'
                ' 41 b9 80 07 00 00 4c 89 f9 4d 89 e0 e8 21 01 00 00'),
           (0x500, 'bf 00 01 00 00 b9 80 07 00 00 41 b8 38 04 00 00'),
           (0x700, '83 bb 80 01 00 00 00 74 28 4c 8d 7d a8'),
           (0x900, '00 00 00 43 00 00 80 3f 00 00 00 50 00 00 00 00 00 04 00 00'),
           (0xb00, '00 00 00 00 0a e0 f2 00 c0 03 00 00 1c 02 00 00 01 00 00 00 00 00 00 00')]

def sample():
    image=bytearray(b'\xcc'*0x2000)
    for at,raw in FRAGMENTS:
        data=bytes.fromhex(raw)
        image[at:at+len(data)]=data
    return image

def elf(image):
    # Minimal ELF program table, consumed by the patch compiler after the
    # Android native preparer has validated the real executable.
    data=bytearray(0x1000)
    struct.pack_into('<16sHHIQQQIHHHHHH',data,0,b'\x7fELF\x02\x01\x01',2,62,1,0,64,0,0,64,56,1,64,0,0)
    struct.pack_into('<IIQQQQQQ',data,64,1,5,0x1000,0,0,len(image),len(image),0x1000)
    return bytes(data)+bytes(image)

class RegionalDiscovery(unittest.TestCase):
    def test_korean_texture_plan(self):
        fix = 'Bug Fix - Texture Corruption Fix'
        sfo = {'TITLE_ID':'CUSA01741', 'APP_VER':'01.00', 'TITLE':'한국어판'}
        with tempfile.TemporaryDirectory() as t, patch.object(patches, 'game_sfo', return_value=sfo):
            d=Path(t); game=d/'game'; game.mkdir(); out=d/'out'; out.mkdir()
            (game/'eboot.bin').write_bytes(b'test identity only')
            self.assertTrue(patches.game_profile_for(game))
            self.assertFalse(patches.patch_profile_status(game)['patch_sites_match'])
            def plan(data, enabled=True, ram=16000, compile_only=False):
                (out/'eboot.elf').write_bytes(elf(data))
                config=d/'gow3.ini'
                config.write_text('render_resolution=native\nengine_fps=60\nexpand_video_arena='+
                                  str(int(enabled))+'\n')
                result=launch_env.derive(game,config,d/'state.json',
                    {'GOW3_ANDROID_PORT':'1','GOW3_BIONIC_RUNNER':'1','GOW3_DEVICE_MEM_MB':str(ram),
                     'GOW3_AOT_COMPILE_ONLY':str(int(compile_only))},
                    regional_out=out)
                report=json.loads((out/'patch_status.json').read_text())
                self.assertNotIn('GOW3_PATCH_INPUT_RES',result['updates'])
                self.assertEqual(report['applied'],result['patch_names'])
                self.assertEqual(report['requested'],[fix] if enabled else [])
                self.assertEqual(report['dmem_mb'],result['dmem'])
                return report,(out/'patches.bin').read_bytes()
            good,compiled=plan(sample(),compile_only=True)
            self.assertEqual(good['applied'],[fix])
            self.assertEqual(len(good['resolved_sites'][fix]),1)
            self.assertEqual(good['dmem_mb'],7104)
            self.assertEqual(compiled,plan(sample())[1])
            missing=sample(); missing[0x908]^=1
            duplicate=sample(); duplicate[0x1900:0x1914]=duplicate[0x900:0x914]
            disabled,empty=plan(sample(),False)
            self.assertEqual(disabled['applied'],[])
            self.assertNotEqual(empty,compiled)
            for data,mem in [(missing,16000),(duplicate,16000),(sample(),6144)]:
                with self.subTest(mem=mem, offset=data[0x908]):
                    status,current=plan(data,True,mem)
                    self.assertEqual(status['applied'],[])
                    self.assertIn(fix,status['skipped'])
                    self.assertEqual(status['dmem_mb'],5056)
                    self.assertEqual(empty,current)
            self.assertEqual(compiled,plan(sample())[1])

    def test_korean_render_and_output(self):
        sfo={'TITLE_ID':'CUSA01741','APP_VER':'01.00','TITLE':'한국어판'}
        with tempfile.TemporaryDirectory() as tmp, patch.object(patches,'game_sfo',return_value=sfo):
            d=Path(tmp); game=d/'game'; out=d/'out'; game.mkdir(); out.mkdir()
            (game/'eboot.bin').write_bytes(b'regional test')
            def run(data, size, arena=True, scaler='off', compile=False, executable=True, ram=16000, lite=False):
                img=bytearray(elf(data))
                if not executable: struct.pack_into('<I',img,68,4)
                (out/'eboot.elf').write_bytes(img)
                cfg=d/'gow3.ini'
                cfg.write_text(f'render_resolution={size}\nengine_fps=60\nexpand_video_arena={int(arena)}\nport_scaler={scaler}\n')
                env={'GOW3_ANDROID_PORT':'1','GOW3_BIONIC_RUNNER':'1','GOW3_DEVICE_MEM_MB':str(ram),
                     'GOW3_AOT_COMPILE_ONLY':str(int(compile))}
                if lite: env['GOW3_PORT_LITE_ELIGIBLE']='1'
                plan=launch_env.derive(game,cfg,d/'state.json',env,regional_out=out)
                status=json.loads((out/'patch_status.json').read_text())
                return plan['updates'],status,(out/'patches.bin').read_bytes()
            for size,render in [('540p','960x540'),('720p','1280x720'),('900p','1600x900')]:
                for arena in (True,False):
                    for scaler in ('sgsr1','fsr1','off'):
                        with self.subTest(size=size,arena=arena,scaler=scaler):
                            env,report,binary=run(sample(),size,arena,scaler)
                            self.assertEqual(env.get('GOW3_PATCH_INPUT_RES'),render,report)
                            self.assertEqual(env['GOW3_PORT_SCALER'],scaler)
                            self.assertEqual(env['GOW3_PORT_OUTPUT'],'' if scaler=='off' else
                                             '1280x720' if size=='540p' else '1920x1080')
                            self.assertEqual(report['dmem_mb'],7104 if arena else 5056)
                            info=report['android_native_resolution']
                            self.assertEqual(info['render'],render)
                            self.assertEqual(len(info['half_resolution_sites']),2)
                            self.assertEqual(struct.unpack_from('<Q',binary,16)[0],10+int(arena))
                            self.assertEqual(binary,run(sample(),size,arena,scaler,True)[2])
                    # Presentation is allowed only after the verified patch plan,
                    # and must leave the ARM64 AOT input byte-identical.
                    lite,_,lite_binary=run(sample(),size,arena,'fsr41',lite=True)
                    self.assertEqual(lite['GOW3_PORT_LITE_INPUT'],render)
                    self.assertEqual(lite['GOW3_PORT_SCALER'],'fsr41')
                    self.assertEqual(lite['GOW3_PORT_OUTPUT'],'1280x720' if size=='540p' else '1920x1080')
                    self.assertEqual(lite_binary,binary)
                    for enabled in (False, True):
                        sr,_,sr_binary=run(sample(),size,arena,'npu15',lite=enabled)
                        self.assertEqual(sr_binary,binary)
                        allowed=enabled and size=='720p'
                        self.assertEqual(sr['GOW3_PORT_SCALER'],'fsr41' if allowed else 'sgsr1')
                        self.assertEqual(sr.get('GOW3_PORT_NPU_SPATIAL'), '1' if allowed else None)
                        if allowed:
                            self.assertEqual(sr['GOW3_PORT_LITE_FALLBACK'],'sgsr1')
                            self.assertEqual(sr['GOW3_PORT_OUTPUT'],'1920x1080')
                    disabled,_,other=run(sample(),size,arena,'fsr41')
                    self.assertNotIn('GOW3_PORT_LITE_INPUT',disabled)
                    self.assertEqual(disabled['GOW3_PORT_SCALER'],'off')
                    self.assertEqual(disabled['GOW3_PORT_OUTPUT'],'')
                    self.assertEqual(other,binary)
            missing=sample(); missing[0x500]^=1
            dup=sample(); dup[0x1500:0x1510]=dup[0x500:0x510]
            for data,code in ((missing,True),(dup,True),(sample(),False)):
                lite,_,_=run(data,'720p',True,'fsr41',executable=code,lite=True)
                self.assertNotIn('GOW3_PORT_LITE_INPUT',lite)
                self.assertEqual(lite['GOW3_PORT_SCALER'],'off')
                env,report,_=run(data,'720p',True,'fsr1',executable=code)
                self.assertNotIn('GOW3_PATCH_INPUT_RES',env)
                self.assertEqual(env['GOW3_PORT_SCALER'],'off')
                self.assertEqual(report['applied'],['Bug Fix - Texture Corruption Fix'])
            self.assertEqual(run(sample(),'900p',ram=6144)[1]['dmem_mb'],5056)

    def test_effect_preflight_and_opt_in(self):
        import contextlib, io
        import xml.etree.ElementTree as ET
        # Synthesize the distinct catalog sites with relocated offsets.
        image = sample()
        data = patches.REGIONAL_EFFECTS
        self.assertEqual(7,len(data))
        effects = [name for name,_ in data.values()]
        catalog = {m.get('Name'):m for m in ET.parse(XML).iter('Metadata')}
        sites={}
        for name in effects:
            if name=='Disable Dynamic Shadows': continue  # already at 0x700
            for line in catalog[name].iter('Line'):
                pattern=line.get('Pattern')
                if pattern in sites: continue
                pos=0xc00+128*len(sites)
                sites[pattern]=pos
                fragment=bytes(0 if b is None else b for b in patches.parse_pattern(pattern))
                image[pos:pos+len(fragment)]=fragment
                if name=='Disable SSAO':
                    struct.pack_into('<i',image,pos+12,32)
        fix='Bug Fix - Texture Corruption Fix'
        sfo={'TITLE_ID':'CUSA01741','APP_VER':'01.00','TITLE':'한국어판'}
        with tempfile.TemporaryDirectory() as tmp, patch.object(patches,'game_sfo',return_value=sfo):
            d=Path(tmp); game=d/'game'; out=d/'out'
            game.mkdir();out.mkdir()
            binary=game/'eboot.bin'; binary.write_bytes(b'regional test')
            digest=patches.eboot_sha256(game)
            cfg=d/'gow3.ini'
            result=out/'patch_status.json'; table=out/'patches.bin'
            env={'GOW3_ANDROID_PORT':'1','GOW3_BIONIC_RUNNER':'run-bionic.sh',
                 'GOW3_DEVICE_MEM_MB':'16000'}
            def check(sample, code=True):
                buf=bytearray(elf(sample))
                if not code: struct.pack_into('<I',buf,68,4)
                (out/'eboot.elf').write_bytes(buf)
                preview=io.StringIO()
                before={x:x.read_bytes() if x.exists() else None for x in (table,result)}
                with contextlib.redirect_stdout(preview):
                    patches.check_effects(game,out)
                self.assertEqual(before,{x:x.read_bytes() if x.exists() else None for x in before})
                parts=preview.getvalue().strip().split()
                self.assertEqual(parts[:3],['PORT_EFFECT_CHECK',sfo['TITLE_ID'],digest])
                return set() if parts[3]=='-' else set(parts[3].split(','))
            legacy=''.join(k+'=1\n' for k in data)
            def run(keys=(),sha=digest,old=legacy,compile_only=False):
                cfg.write_text('render_resolution=native\nengine_fps=60\nexpand_video_arena=1\n'
                    'patch_startup_black_screen=0\n'+old+'kr_effects_eboot='+sha+'\n'+
                    ''.join('kr_'+k+'=1\n' for k in keys))
                plan=launch_env.derive(game,cfg,d/'state.json',
                    dict(env,GOW3_AOT_COMPILE_ONLY=str(int(compile_only))),regional_out=out)
                status=json.loads(result.read_text())
                self.assertEqual(plan['patch_names'],status['applied'])
                explicit=('patch_msaa_1x' in keys and sha==digest) if sfo['TITLE_ID']=='CUSA01741' else 'patch_msaa_1x=1' in old
                self.assertEqual(plan['updates']['GOW3_PORT_MSAA_1X'],
                    '1' if explicit and 'Disable MSAA (1x)' in status['applied'] else '0')
                return status,table.read_bytes()
            self.assertEqual(check(image),set(data))
            base,original=run()
            self.assertEqual(base['applied'],[fix])
            self.assertEqual(original,run(data,sha='a'*64)[1])  # stale check
            for key,(name,sizes) in data.items():
                with self.subTest(key=key):
                    status,single=run([key])
                    self.assertEqual(status['applied'],[fix,name])
                    self.assertEqual([s['size'] for s in status['resolved_sites'][name]],list(sizes))
                    self.assertEqual(status['dmem_mb'],7104)
                    self.assertNotEqual(single,original)
                    self.assertEqual(single,run([key],compile_only=True)[1])
            good,all_on=run(data)
            self.assertEqual(good['applied'],[fix]+effects)
            self.assertEqual(struct.unpack_from('<Q',all_on,16)[0],13)
            self.assertEqual(original,run()[1])
            self.assertEqual(check(image,False),set())
            self.assertEqual(run(data)[1],original)
            bad=bytearray(image)
            first=sites[next(catalog['Disable Motion Blur'].iter('Line')).get('Pattern')]
            bad[first]^=1
            bad[0x1800:0x180d]=bad[0x700:0x70d]
            struct.pack_into('<i',bad,0xc00+12,2**25)
            self.assertEqual(check(bad),set(data)-{'patch_disable_ssao','patch_disable_motion_blur','disable_dynamic_shadows'})
            partial,_=run(data)
            self.assertEqual(set(partial['skipped']),{'Disable SSAO','Disable Motion Blur','Disable Dynamic Shadows'})
            self.assertEqual(partial['applied'][0],fix)
            self.assertEqual(len(partial['applied']),5)
            self.assertEqual(original,run()[1])
            for title in ('CUSA01623','CUSA01715','CUSA01720','CUSA01725'):
                sfo['TITLE_ID']=title
                sfo['TITLE']='localized title'
                self.assertEqual(check(image),set(data))
                # Korean preferences cannot change the existing regional selection.
                plain,before=run()
                self.assertTrue(set(effects).issubset(plain['applied']))
                self.assertEqual(before,run(data)[1])
                off,_=run(data,old=''.join(k+'=0\n' for k in data))
                self.assertTrue(set(effects).isdisjoint(off['applied']))
            print('PASS: seven effect toggles, revalidation, no preview writes, isolated Korean and four regional profiles')

    def test_shifted_geometry_and_half_resolution(self):
        image=sample(); spans=[(0,len(image))]
        for res in ('426x240','640x360','752x424','854x480','960x540','1280x720','1600x900'):
            with self.subTest(res=res):
                writes,proof=patches.android_native_resolution_writes(XML,image,spans,'a'*64,res,
                    ['Resolution Patch - 720p'],allow_regional=True,signature_segments=spans)
                self.assertEqual(len(writes),10)
                self.assertEqual(proof['discovery'],'local-signatures')
                self.assertEqual(proof['render'],res)
                w,h=map(int,res.split('x'))
                self.assertEqual(int.from_bytes(writes[0x14f],'little'),w)
                self.assertEqual(int.from_bytes(writes[0xb08],'little'),w//2)
                self.assertEqual(int.from_bytes(writes[0xb0c],'little'),h//2)
    def test_ambiguous_missing_and_bad_operand_fail(self):
        image=sample(); spans=[(0,len(image))]
        for change in ('duplicate','changed'):
            bad=bytearray(image)
            if change=='duplicate': bad[0x1000:0x102b]=image[0x140:0x16b]
            else: bad[0x14f]^=1
            with self.assertRaises(ValueError):
                patches.android_native_resolution_writes(XML,bad,spans,'a'*64,'640x360',
                    ['Resolution Patch - 720p'],allow_regional=True,signature_segments=spans)
    def test_alternate_short_branch_retains_target(self):
        image=sample(); spans=[(0,len(image))]
        writes=patches.compile_patches(XML,['Disable Dynamic Shadows'],'01.02',spans,image,
                                      signature_segments=spans)
        self.assertEqual(writes,[(0x707,b'\xeb\x28')])
        image[0xe00:0xe0d]=image[0x700:0x70d]
        with self.assertRaises(ValueError):
            patches.compile_patches(XML,['Disable Dynamic Shadows'],'01.02',spans,image,
                                    signature_segments=spans)
        # The same bytes outside a file-backed segment are not valid evidence.
        self.assertEqual(patches.compile_patches(XML,['Disable Dynamic Shadows'],'01.02',spans,image,
                                    signature_segments=[(0,0xd00)],skipped={}),[(0x707,b'\xeb\x28')])
        self.assertEqual(patches.compile_patches(XML,['Disable Dynamic Shadows'],'01.02',spans,image,
                                    signature_segments=[(0,0x700)],skipped={}),[])
    def test_launch_resolves_real_selection_and_report(self):
        with tempfile.TemporaryDirectory() as t:
            d=Path(t); game=d/'game'; game.mkdir(); out=d/'out'; out.mkdir()
            config=d/'gow3.ini'; config.write_text('render_resolution=360p\nengine_fps=60\n'
                'disable_dynamic_shadows=1\npatch_startup_black_screen=0\npatch_skip_video=0\n')
            (out/'eboot.elf').write_bytes(elf(sample()))
            identity={'title_id':'CUSA01715','app_version':'01.00','eboot_sha256':'4'*64,
                      'reason':'unsupported-app-version','supported':True,'eboot_matches':None}
            profile=({'CUSA01715'},XML,'01.02','God of War III')
            with patch.object(patches,'patch_profile_status',return_value=identity), \
                 patch.object(patches,'game_profile_for',return_value=profile):
                plan=launch_env.derive(game,config,d/'state.json',{'GOW3_ANDROID_PORT':'1',
                      'GOW3_DEVICE_MEM_MB':'16000'},regional_out=out)
            status=json.loads((out/'patch_status.json').read_text())
            self.assertIn('Resolution Patch - 720p',plan['patch_names'])
            self.assertIn('Disable Dynamic Shadows',plan['patch_names'])
            self.assertEqual(plan['updates']['GOW3_PATCH_INPUT_RES'],'640x360')
            self.assertEqual(status['app_version'],'01.00')
            self.assertEqual(len(status['resolved_sites']['Resolution Patch - 720p']),11)
            self.assertTrue((out/'patches.bin').read_bytes().startswith(b'G3PATCH2'))
    def test_failed_direct_never_reports_requested_pixels(self):
        with tempfile.TemporaryDirectory() as t:
            d=Path(t); game=d/'game'; game.mkdir(); out=d/'out'; out.mkdir()
            config=d/'gow3.ini'; config.write_text('render_resolution=360p\nengine_fps=60\n')
            image=sample(); image[0x14f]^=1
            (out/'eboot.elf').write_bytes(elf(image))
            identity={'title_id':'CUSA01715','app_version':'01.00','eboot_sha256':'4'*64,
                      'reason':'unsupported-app-version','supported':True,'eboot_matches':None}
            profile=({'CUSA01715'},XML,'01.02','God of War III')
            with patch.object(patches,'patch_profile_status',return_value=identity), \
                 patch.object(patches,'game_profile_for',return_value=profile):
                plan=launch_env.derive(game,config,d/'state.json',{'GOW3_ANDROID_PORT':'1',
                      'GOW3_DEVICE_MEM_MB':'16000'},regional_out=out)
            status=json.loads((out/'patch_status.json').read_text())
            self.assertNotIn('Resolution Patch - 720p',plan['patch_names'])
            self.assertNotIn('GOW3_PATCH_INPUT_RES',plan['updates'])
            self.assertIn('Resolution Patch - 720p',status['skipped'])
            self.assertIn('Bug Fix - Texture Corruption Fix',status['applied'])
            self.assertIsNone(status['android_native_resolution'])

if __name__=='__main__': unittest.main()
