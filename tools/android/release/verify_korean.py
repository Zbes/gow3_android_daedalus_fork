"""Use the package's SFO reader, regional launch planner and AOT input handler."""
from test_ub2_regional_patches import *
import aot_local

def metadata():
    keys, values, indices = bytearray(), bytearray(), bytearray()
    for key,text in [('TITLE_ID','CUSA01741'),('APP_VER','01.00'),('TITLE','한국어판')]:
        value = text.encode()+bytes(1)
        indices.extend(struct.pack('<HHIII',len(keys),0x204,len(value),len(value),len(values)))
        keys.extend(key.encode()+bytes(1))
        values.extend(value)
    off=20+len(indices)
    return struct.pack('<4sIIII',b'\0PSF',257,off,off+len(keys),3)+indices+keys+values

with tempfile.TemporaryDirectory() as t:
    root=Path(t)
    game=root/'game'
    (game/'sce_sys').mkdir(parents=True)
    (game/'sce_sys/param.sfo').write_bytes(metadata())
    (game/'eboot.bin').write_bytes(b'fixture')
    out=root/'out'
    out.mkdir()
    image=sample()
    (out/'eboot.elf').write_bytes(elf(image))
    config=root/'gow3.ini'
    config.write_text('render_resolution=native\nengine_fps=60\nexpand_video_arena=1\n')
    env={'GOW3_ANDROID_PORT':'1','GOW3_BIONIC_RUNNER':'run-bionic.sh','GOW3_DEVICE_MEM_MB':'16000'}
    result=launch_env.derive(game,config,root/'state.json',env,regional_out=out)
    assert result['updates']['GOW3_GAME_TITLE']=='CUSA01741'
    assert result['updates']['GOW3_PATCH_STATUS']=='validated'
    assert result['dmem']==7104
    plan=out/'patches.bin'
    raw=plan.read_bytes()
    magic,base,count,offset,size=struct.unpack_from('<8s4Q',raw)
    assert magic==b'G3PATCH2' and base==0x400000 and count==1 and size==4 and len(raw)==44
    expected=bytearray(image)
    expected[offset:offset+4]=raw[40:]
    assert expected!=image
    boot=root/'linked'
    dest=root/'aot-input'
    header=aot_local.BOOT.pack(b'G3PROBE5',len(image),0,1,0,0,0,0,0,0,0,0,1)
    prefix=header+bytes(56)+struct.pack('<4Q',0,0,len(image),5)
    boot.write_bytes(prefix+image)
    aot_local.patched_boot(boot,plan,dest)
    assert dest.read_bytes()==prefix+expected
    assert boot.read_bytes()==prefix+image and (game/'eboot.bin').read_bytes()==b'fixture'
    print('PASS: Korean SFO identification through one verified 4-byte AOT table entry, source unchanged')
    for preset,w,h in [('540p',960,540),('720p',1280,720),('900p',1600,900)]:
        config.write_text(f'render_resolution={preset}\nengine_fps=60\nexpand_video_arena=1\nport_scaler=sgsr1\n')
        result=launch_env.derive(game,config,root/'state.json',env,regional_out=out)
        assert result['dmem']==7104 and result['updates']['GOW3_PATCH_INPUT_RES']==f'{w}x{h}'
        aot_local.patched_boot(boot,plan,dest)
        actual=dest.read_bytes()[len(prefix):]
        assert struct.unpack_from('<I',actual,0x14f)[0]==w
        assert struct.unpack_from('<I',actual,0x157)[0]==h
        assert struct.unpack_from('<II',actual,0xb08)==(w//2,h//2)
        assert actual[offset:offset+4]==raw[40:]
        assert boot.read_bytes()==prefix+image and (game/'eboot.bin').read_bytes()==b'fixture'
        expected_out='1280x720' if h==540 else '1920x1080'
        assert result['updates']['GOW3_PORT_OUTPUT']==expected_out
        original=plan.read_bytes()
        for method,ready in [('off',False),('fsr1',False),('sgsr1',False),('fsr41',False),('fsr41',True),('npu15',True),('npu15',False)]:
            config.write_text(f'render_resolution={preset}\nengine_fps=60\nexpand_video_arena=1\nport_scaler={method}\n')
            probe=launch_env.derive(game,config,root/'state.json',dict(env,GOW3_PORT_LITE_ELIGIBLE=str(int(ready))),regional_out=out)
            active='off' if method=='fsr41' and not ready else method
            if method=='npu15':
                can_use=ready and h==720
                active='fsr41' if can_use else 'sgsr1'
                assert probe['updates'].get('GOW3_PORT_NPU_SPATIAL')==('1' if can_use else None)
                if can_use:
                    assert probe['updates']['GOW3_PORT_LITE_FALLBACK']=='sgsr1'
            assert probe['updates']['GOW3_PORT_SCALER']==active
            assert probe['updates']['GOW3_PORT_OUTPUT']==('' if active=='off' else expected_out)
            assert probe['updates']['GOW3_PATCH_INPUT_RES']==f'{w}x{h}'
            assert plan.read_bytes()==original
        # A stale Lite key must never override a newly selected GSR2 pass.
        config.write_text(f'render_resolution={preset}\nengine_fps=60\nexpand_video_arena=1\nupscaler=gsr2\nport_scaler=fsr41\npreset=0\n')
        gsr=launch_env.derive(game,config,root/'state.json',dict(env,GOW3_PORT_LITE_ELIGIBLE='1'),regional_out=out)['updates']
        assert gsr['GOW3_UPSCALER']=='gsr2' and gsr['GOW3_GSR2_SPATIAL_ONLY']=='1'
        assert gsr['GOW3_PORT_SCALER']=='off' and gsr['GOW3_PORT_OUTPUT']==''
        assert gsr['GOW3_PATCH_INPUT_RES']==f'{w}x{h}'
        assert plan.read_bytes()==original
    print('PASS: 24 Korean display plans including NPU 1.5x routing, GSR2 isolation, verified inputs and Lite eligibility, same AOT data')
