"""Exercise the installed APK on a fresh English Android AVD, with no game or external pad."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=110, text=True).strip()


def screen():
    for _ in range(5):
        adb('shell','rm','-f','/sdcard/rumble-ui.xml')
        result=adb('shell','uiautomator','dump','/sdcard/rumble-ui.xml')
        if 'dumped' not in result.lower():
            time.sleep(1)
            continue
        data = adb('shell','cat','/sdcard/rumble-ui.xml')
        if '<hierarchy' in data:
            return {node.get('text'): node.get('bounds') for node in ET.fromstring(data).iter('node')
                    if node.get('text')}
        time.sleep(1)
    raise RuntimeError('Could not read app UI')


def tap(labels, key):
    x1,y1,x2,y2=map(int,re.findall(r'\d+',labels[key]))
    print('Tap',key)
    adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
    time.sleep(1)


apk=next(Path('delivery').glob('*.apk'))
pkg='com.gow3.android.port'
print(adb('shell','getprop','ro.product.cpu.abilist'))
assert adb('shell','getprop','ro.kernel.qemu')=='1'
assert adb('shell','getprop','ro.build.version.sdk')=='34'
def installed(code, name):
    p=adb('shell','dumpsys','package',pkg)
    assert f'versionCode={code} ' in p and f'versionName={name}' in p
    stamp=re.search(r'firstInstallTime=([^\r\n]+)',p)
    uid=adb('shell','pm','list','packages','-U',pkg)
    assert pkg in uid and 'uid:' in uid
    return (uid,stamp.group(1).strip() if stamp else None)
assert 'Success' in adb('install','/tmp/fixture.apk')
before=installed(1,'upgrade-check')
time.sleep(2)
print('Before',before)
assert 'Success' in adb('install','-r','-g','/tmp/prev.apk')
original=installed(61,'0.61')
print('Installed signed 0.61',original)
assert before==original
# Run the actual installed DEX inside the disposable AVD, using only a fresh test file.
base=adb('shell','pm','path',pkg).splitlines()[0].removeprefix('package:')
assert base.startswith('/data/app/') and base.endswith('/base.apk')
adb('push','/tmp/device-check/classes.dex','/data/local/tmp/port-check.dex')
adb('shell','chmod','0444','/data/local/tmp/port-check.dex')
app_cp='/data/local/tmp/port-check.dex:'+base
def check_art(version='0.61'):
    for args in (['app_process','/system/bin','ro.cobrabm.fexdroid.DeviceCheck','/data/local/tmp',version],
                 ['dalvikvm64','-cp',app_cp,'ro.cobrabm.fexdroid.DeviceCheck','/data/local/tmp',version]):
        adb('shell','rm','-f','/data/local/tmp/port-check-result.txt')
        check=subprocess.run(['adb','shell','CLASSPATH='+app_cp,*args],text=True,capture_output=True,timeout=40)
        print('Android IPC result',args[0],check.returncode,check.stdout[-700:],check.stderr[-700:])
        report=subprocess.run(['adb','shell','cat','/data/local/tmp/port-check-result.txt'],capture_output=True,text=True)
        print(report.stdout[:2700])
        if 'PASS: Android ART' in report.stdout:
            if version=='0.62':
                assert 'PASS: installed 0.62 retains battery metadata when USB is unavailable' in report.stdout
                assert 'PASS: installed 0.62 DEX retained Python linker error' in report.stdout
                assert 'PASS: installed SDL3 positions' in report.stdout
                assert 'PASS: Android runtime migration' in report.stdout
                assert 'PASS: migration keeps MSAA 1x disabled and GSR1 selected' in report.stdout
            return True
        print(adb('logcat','-d','-s','AndroidRuntime:E','System.err:W')[-1800:])
        crash=adb('logcat','-b','crash','-d')
        print(crash[-3600:])
    return False
assert check_art(), 'Run update policy from the actual public 0.61 DEX'
assert 'Success' in adb('install','-r','-g',str(apk))
after=installed(62,'0.62')
print('After',after)
assert original==after
print('PASS: Android 14 upgraded the public 0.61 APK to signed 0.62, preserving UID and install time')
base=adb('shell','pm','path',pkg).splitlines()[0].removeprefix('package:')
app_cp='/data/local/tmp/port-check.dex:'+base
# Exercise the packaged upgrade on the Android filesystem independently of a game launch.
from zipfile import ZipFile
import hashlib
with ZipFile(apk) as zip_apk:
    data=zip_apk.read('assets/runtime.payload')
    assert hashlib.sha256(data).hexdigest()==zip_apk.read('assets/runtime.sha256').decode().strip()
    Path('/tmp/port-runtime.tar.gz').write_bytes(data)
adb('push','/tmp/port-runtime.tar.gz','/data/local/tmp/port-runtime.tar.gz')
adb('shell','mkdir','-p','/data/local/tmp/port-stage')
adb('shell','/system/bin/tar','-oxzf','/data/local/tmp/port-runtime.tar.gz','-C','/data/local/tmp/port-stage')
# Run the exact staged gate under Android's shell. Use synthetic cache and game
# programs because the emulator has neither the game nor a Qualcomm DSP.
stage='/data/local/tmp/port-stage/gow3port'
runner=adb('shell','cat',stage+'/run-bionic.sh')
fragment=runner[runner.index('# BEGIN PORT OUTPUT'):]
pre=r"""set -eu
base=$(mktemp -d /data/local/tmp/gow3gate.XXXXXX)
files=$base
runtime=$base/arm64
game=$base/game
out=$base/out
python=/system/bin/sh
probe=$base/probe
turnip=fixture
chip=fixture
mode=game
pack=$base/port-lite-v79/ready
mkdir -p "$runtime/aot/bin" "$base/scripts" "$pack/fsr4/fsr412_lite" "$pack/fsr4/adsp" "$pack/lib"
ln -s /system/bin/sh "$runtime/aot/bin/libbbrecomp.so"
for f in complete fsr4/fsr412_lite/weights.bin fsr4/adsp/libQnnHtpV79Skel.so lib/libQnnHtpV79Stub.so; do
    echo test > "$pack/$f"
done
export GOW3_PORT_RENDERER=sync2 GOW3_PORT_LITE_ELIGIBLE=1 GOW3_PORT_OUTPUT=1920x1080
export GOW3_PORT_SCALER=fsr41 GOW3_PORT_NPU_SPATIAL=1 GOW3_UI_SCALER=npu15
export TEST_ROOT="$base" ORIGINAL="$runtime/lib/sync2:$runtime/lib"
export LD_LIBRARY_PATH="$ORIGINAL" ADSP_LIBRARY_PATH=/test/dsp
cat > "$base/scripts/aot_local.py" <<'EOF'
[ "$LD_LIBRARY_PATH" = "$ORIGINAL" ] && [ "$ADSP_LIBRARY_PATH" = /test/dsp ] || exit 90
echo "$TEST_ROOT/cache"
EOF
cat > "$probe" <<'EOF'
#!/system/bin/sh
[ "$1" = "$TEST_ROOT/cache/boot-native.bin" ] && [ "$2" = --content-profile ] || exit 91
expected="$TEST_ROOT/port-lite-v79/ready/lib:$ORIGINAL"
if [ -r /vendor/lib64/libcdsprpc.so ] || [ "$SIMULATE_RPC" = 1 ]; then
    expected="$expected:/system/lib64:/system_ext/lib64:/vendor/lib64"
fi
[ "$LD_LIBRARY_PATH" = "$expected" ] || exit 92
[ "$ADSP_LIBRARY_PATH" = "$TEST_ROOT/port-lite-v79/ready/fsr4/adsp;/test/dsp" ] || exit 93
echo "TARGET $$"
EOF
chmod 700 "$probe"
echo "LAUNCHER $$"
"""
tail=r"""
[ "$LD_LIBRARY_PATH" = "$ORIGINAL" ] && [ "$ADSP_LIBRARY_PATH" = /test/dsp ] || exit 94
echo PARENT_CLEAN
"""
Path('/tmp/port-android-gate.sh').write_text('export SIMULATE_RPC=0\n'+pre+fragment+tail)
adb('push','/tmp/port-android-gate.sh','/data/local/tmp/port-android-gate.sh')
gate=adb('shell','/system/bin/sh','/data/local/tmp/port-android-gate.sh')
print(gate)
child,parent=re.search(r'PORT_GAME_PID (\d+) (\d+)',gate).groups()
assert 'PORT_SR loading' in gate and 'PORT_QNN scope=game' in gate and 'PARENT_CLEAN' in gate
assert 'TARGET '+child in gate.splitlines() and 'LAUNCHER '+parent in gate.splitlines()
print('PASS: Android 14 shell ran signed NPU launch gate with clean cache check, game-only paths and correct PIDs')
# Exercise both paths on a non-Qualcomm AVD. Only the readability check
# is simulated. The native Android shell resolves the real system libraries.
with_rpc=fragment.replace('[ -r /vendor/lib64/libcdsprpc.so ]', '[ -r /system/bin/sh ]')
assert with_rpc != fragment
Path('/tmp/port-android-gate.sh').write_text('export SIMULATE_RPC=1\n'+pre+with_rpc+tail)
adb('push','/tmp/port-android-gate.sh','/data/local/tmp/port-android-gate.sh')
gate=adb('shell','/system/bin/sh','/data/local/tmp/port-android-gate.sh')
print(gate)
assert 'PORT_QNN scope=game rpc_order=system_first' in gate and 'PARENT_CLEAN' in gate
print('PASS: Android 14 platform-first search path with simulated vendor file availability')
art_passed=check_art('0.62')
def launch():
    print(adb('shell','am','start','-W','-n',pkg+'/com.gow3.android.MainActivity'))

def clear_home_anr(labels):
    if "Pixel Launcher isn't responding" not in labels:
        return False
    tap(labels,'Close app')
    launch()
    time.sleep(2)
    return True

# Only the AVD is used. All saves are synthetic. No device or game files.
time.sleep(5)
adb('shell','wm','size','800x1280')
adb('shell','wm','density','200')
adb('shell','wm','user-rotation','lock','1')
time.sleep(2)
launch()
time.sleep(3)
for _ in range(12):
    labels=screen()
    print('Screen',list(labels)[:16])
    if clear_home_anr(labels): continue
    options={key.lower():key for key in labels}
    if 'select folder' in options:
        tap(labels, options['select folder'])
    elif 'choose game folder' in options:
        # The first-run explanation cannot be cancelled. Open the real
        # document picker, then back out there without any player data.
        tap(labels, options['choose game folder'])
        time.sleep(2)
        adb('shell','input','keyevent','BACK')
    elif 'settings' in options:
        assert 'God of War III - Android' in labels
        assert all('DAEDALUS' not in s and 'Rumble' not in s for s in labels)
        break
    elif 'close app' in options and 'wait' in options:
        tap(labels,options['wait'])
    elif 'allow' in options or 'ok' in options or 'continue' in options:
        tap(labels,next(options[k] for k in ('allow','ok','continue') if k in options))
    else:
        adb('shell','input','keyevent','BACK')
    time.sleep(1)
else:
    raise RuntimeError('Did not reach launcher')


def locate(*choices):
    for _ in range(6):
        labels=screen()
        print('View',list(labels)[:18])
        for key in choices:
            if key in labels: return labels,key
        if '폴더 선택' in labels or '게임 폴더 선택' in labels:
            tap(labels,'폴더 선택' if '폴더 선택' in labels else '게임 폴더 선택')
            time.sleep(1)
            adb('shell','input','keyevent','BACK')
        elif 'Select folder' in labels or 'SELECT FOLDER' in labels:
            tap(labels,'Select folder' if 'Select folder' in labels else 'SELECT FOLDER')
        elif 'CHOOSE GAME FOLDER' in labels or 'Choose game folder' in labels:
            tap(labels,'CHOOSE GAME FOLDER' if 'CHOOSE GAME FOLDER' in labels else 'Choose game folder')
            time.sleep(2)
            adb('shell','input','keyevent','BACK')
        else:
            adb('shell','input','swipe','550','613','550','215','400')
    raise RuntimeError('Not found '+str(choices))
def press(*choices):
    labels,key=locate(*choices)
    tap(labels,key)

assert all(x in labels for x in ['Frame rate','Video','Graphics','Game files','Mods & cheats'])
tap(labels,'Video')
locate('FSR 1 · EASU')
lite_labels,_=locate('Snapdragon GSR 1')
for i in range(4):
    if any('FSR 4.1 Lite unavailable' in l for l in lite_labels): break
    adb('shell','input','swipe','550','550','550','345','350')
    lite_labels=screen()
assert any('FSR 4.1 Lite unavailable' in l for l in lite_labels),list(lite_labels)
print('PASS: FSR 4.1 Lite hardware requirement shown on unsupported Android')
print('PASS: both spatial filters selectable in Video')
adb('shell','input','keyevent','BACK')
# Validate an actual Apply, a cancelled change, then a cold restart. The
# dashboard is populated by the launcher from the installed app's ini.
def verify_filter(expected):
    for _ in range(6):
        items=screen()
        if any(expected in s and 'FPS' in s for s in items):
            print('PASS: persisted launcher filter',expected)
            return
        time.sleep(1)
    raise AssertionError((expected,list(items)[:24]))
press('Video')
press('Snapdragon GSR 1')
press('Apply')
verify_filter('SGSR 1')
press('Video')
press('FSR 1 · EASU')
press('Cancel')
verify_filter('SGSR 1')
adb('shell','am','force-stop',pkg)
launch()
time.sleep(3)
locate('Video')
verify_filter('SGSR 1')
press('Video')
press('On · GSR2 spatial filter (not temporal upscaling)')
press('Apply')
verify_filter('GSR2 filter')
press('Video')
press('Snapdragon GSR 1')
press('Apply')
verify_filter('SGSR 1')
print('PASS: Apply and Cancel, process restart, GSR1 to GSR2 and back')
press('Frame rate')
labels,key=locate('Target FPS','FPS limit','Game engine FPS','30 FPS','60 FPS')
for rate in ('120','240'):
    patch=rate+' FPS · Patch required'
    if patch not in labels: labels,_=locate(patch)
    assert patch in labels, list(labels)
print('PASS: both high engine frame rates show patch requirements in the Android launcher')
adb('shell','input','keyevent','BACK')
press('Game files')
locate('Select game folder','Compile ARM64')
adb('shell','input','keyevent','BACK')
press('Graphics')
initial,_=locate('✓ Auto (recommended)')
assert 'Classic' in initial, list(initial)
press('Screen effect optimizations')
for name in ['Screen buffer reuse','Turnip fragment buffers','Variable rate shading (VRS)','Deferred GPU readbacks']:
    press(name+(' · OFF' if 'VRS' in name else ' · ON'))
    locate(name+(' · ON' if 'VRS' in name else ' · OFF'))
adb('shell','input','keyevent','BACK')
press('Graphics')
locate('✓ Auto (recommended)')
press('Screen effect optimizations')
for name in ['Screen buffer reuse','Turnip fragment buffers','Variable rate shading (VRS)','Deferred GPU readbacks']:
    locate(name+(' · ON' if 'VRS' in name else ' · OFF'))
print('PASS: VRS off by default and all four independent effect controls persisted')
adb('shell','input','keyevent','BACK')
press('Graphics')
models,control=locate('LSFG 4.0')
assert 'LSFG 3.1' in models and 'ZeroFG 1.3' in models, list(models)
tap(models,'ZeroFG 1.3')
labels,_=locate('ZeroPacer · Frame pacing')
assert any('No DLL' in s for s in labels), list(labels)
print('PASS: ZeroFG and ZeroPacer without a DLL on the automatic profile')
models,control=locate('LSFG 4.0')
tap(models,control)
time.sleep(1)
models,control=locate('LSFG 3.1')
assert any('Lossless.dll' in s and '3.3' in s and 'Import' in s for s in models), list(models)
print('PASS: English graphics help identifies Lossless.dll and the minimum version')
tap(models,control)
adb('shell','input','keyevent','BACK')
print('PASS: LSFG 4 and 3.1 selectors on the signed app')
press('PATCHES')
labels,key=locate('Disable SSAO','Disable Motion Blur')
assert 'Text and texture compatibility' not in labels
assert not any('skip' in l.lower() for l in labels)
print('PASS: retired preset absent, individual graphics controls remain')
press('HOME')
time.sleep(1)
press('SETTINGS')
labels,key=locate('한국어')
assert 'English' in labels
tap(labels,key)
time.sleep(2)
labels,key=locate('홈','설정')
if '홈' in labels: tap(labels,'홈')
labels,key=locate('게임 파일')
print('Korean',list(labels))
assert '화면' in labels and '설정' in labels
print('PASS: Android 14 English, Korean, ARM64 menu, patch list, wide layout')
press('그래픽')
saved,_=locate('✓ 자동 (권장)')
assert '기존' in saved, list(saved)
press('화면 효과 최적화')
press('화면 버퍼 재사용 · 끄기')
locate('화면 버퍼 재사용 · 켜기')
locate('Turnip 프래그먼트 버퍼 · 끄기')
adb('shell','input','keyevent','BACK')
press('그래픽')
press('기존')
locate('✓ 기존')
adb('shell','input','keyevent','BACK')
press('그래픽')
saved,_=locate('✓ 기존')
assert '화면 효과 최적화' not in saved, list(saved)
print('PASS: Korean Classic override persisted and effect controls hidden')
press('LSFG 4.0')
ko,_=locate('LSFG 3.1')
assert any('Lossless.dll' in s and '3.3' in s and '가져오기' in s for s in ko), list(ko)
print('PASS: Korean graphics help identifies Lossless.dll and the minimum version')
tap(ko,'LSFG 3.1')
adb('shell','input','keyevent','BACK')
press('설정')
mapping_seen=False
for page in range(15):
    labels=screen()
    if not mapping_seen and '게임패드 버튼 매핑' in labels:
        tap(labels,'게임패드 버튼 매핑')
        time.sleep(1)
        dialog=screen()
        assert '게임패드 버튼 매핑' in dialog or any('게임패드를 연결한 뒤' in t for t in dialog), list(dialog)
        adb('shell','input','keyevent','BACK')
        time.sleep(1)
        mapping_seen=True
        print('PASS: Korean controller mapping screen and no-device handling')
    labels=screen()
    if any('로컬 파일 보기' in s and 'Lossless.dll' in s and '3.3' in s for s in labels):
        assert mapping_seen
        print('PASS: Korean Settings includes Steam file location, version and filename')
        break
    adb('shell','input','swipe','580','618','580','310','420')
    time.sleep(0.35)
else:
    raise AssertionError('Missing Steam guidance '+repr(list(labels)[:20]))
# Finish in portrait. Switching the emulator back a second time crashes
# its host color-buffer backend on the current hosted image.
press('홈')
time.sleep(1)
adb('shell','wm','user-rotation','lock','0')
time.sleep(3)
labels,key=locate('게임 파일')
assert '화면' in labels and '설정' in labels, list(labels)
print('PASS: portrait home after landscape, Korean labels visible')
assert art_passed
assert adb('shell','pidof',pkg)
assert 'FATAL EXCEPTION' not in adb('logcat','-d','-s','AndroidRuntime:E')
print('PASS: final signed 0.62 package installed and launched')
