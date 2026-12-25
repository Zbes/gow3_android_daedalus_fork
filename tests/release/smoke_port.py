"""Exercise the installed APK on a fresh English Android AVD, with no game or external pad."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=45, text=True).strip()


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
print(adb('install','-g',str(apk)))
# Run the actual installed DEX inside the disposable AVD, using only a fresh test file.
base=adb('shell','pm','path',pkg).splitlines()[0].removeprefix('package:')
assert base.startswith('/data/app/') and base.endswith('/base.apk')
adb('push','/tmp/device-check/classes.dex','/data/local/tmp/port-check.dex')
adb('shell','chmod','0444','/data/local/tmp/port-check.dex')
app_cp='/data/local/tmp/port-check.dex:'+base
def check_art():
    for args in (['app_process','/system/bin','ro.cobrabm.fexdroid.DeviceCheck','/data/local/tmp'],
                 ['dalvikvm64','-cp',app_cp,'ro.cobrabm.fexdroid.DeviceCheck','/data/local/tmp']):
        adb('shell','rm','-f','/data/local/tmp/port-check-result.txt')
        check=subprocess.run(['adb','shell','CLASSPATH='+app_cp,*args],text=True,capture_output=True,timeout=40)
        print('Android IPC result',args[0],check.returncode,check.stdout[-700:],check.stderr[-700:])
        report=subprocess.run(['adb','shell','cat','/data/local/tmp/port-check-result.txt'],capture_output=True,text=True)
        print(report.stdout[:1600])
        if 'PASS: Android ART' in report.stdout: return True
        print(adb('logcat','-d','-s','AndroidRuntime:E','System.err:W')[-1800:])
        crash=adb('logcat','-b','crash','-d')
        print(crash[-3600:])
    return False
art_passed=check_art()
def launch():
    print(adb('shell','am','start','-W','-n',pkg+'/com.gow3.android.MainActivity'))

def clear_home_anr(labels):
    if "Pixel Launcher isn't responding" not in labels:
        return False
    tap(labels,'Close app')
    launch()
    time.sleep(2)
    return True

time.sleep(8)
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
        assert 'God of War III - Android' in labels and 'Version 0.1' in labels
        assert all('DAEDALUS' not in s and 'Rumble' not in s for s in labels)
        tap(labels,options['settings'])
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

def locate(*choices, direction='up', skip=()):
    for _ in range(6):
        labels=screen()
        if clear_home_anr(labels):
            continue
        print('Screen',list(labels)[:18])
        for key in choices:
            if key in labels: return labels,key
        for key in skip:
            if key in labels:
                tap(labels,key)
                break
        else:
            xy=('1580','540') if direction=='up' else ('540','1580')
            adb('shell','input','swipe','540',xy[0],'540',xy[1],'350')
    raise RuntimeError('Cannot find '+str(choices))

labels,key=locate('한국어')
assert 'English' in labels
assert 'Follow system' not in labels and 'Português (Brasil)' not in labels
assert list(labels).index('English') < list(labels).index('한국어')
tap(labels,key)
time.sleep(2)
labels,key=locate('설정','게임패드 진동 테스트','언어')
if key=='설정' and '언어' not in labels:
    assert 'God of War III - Android' in labels and '버전 0.1' in labels
    tap(labels,'정보')
    labels,key=locate('업데이트 확인')
    assert 'God of War III - Android' in labels
    assert any('erickmendes22' in line for line in labels) and any('zFitness' in line for line in labels)
    tap(labels,'설정')
labels,key=locate('게임패드 진동 테스트')
assert '게임 바로 실행' in labels
tap(labels,key)
labels,key=locate('USB XInput')
# Verify user opt-in. Tapping the center of the descriptive label does not
# toggle a Compose switch, so use the on-screen switch bounds in the row.
data=adb('shell','cat','/sdcard/rumble-ui.xml')
def toggle_bounds(data):
    doc=ET.fromstring(data)
    switches=[el for el in doc.iter('node') if el.get('checkable')=='true']
    def box(node): return list(map(int,re.findall(r'\d+',node.get('bounds'))))
    name=next(el for el in doc.iter('node') if el.get('text')=='USB XInput')
    target=box(name)[1]
    candidates=[s for s in switches if box(s)[3]>target and box(s)[0]>box(name)[0]]
    return min(candidates,key=lambda s:abs((box(s)[1]+box(s)[3])//2-target)) if candidates else None
switch=toggle_bounds(data)
if switch is None or int(re.findall(r'\d+',switch.get('bounds'))[-1])>2120:
    adb('shell','input','swipe','540','1600','540','1030','390')
    labels=screen()
    switch=toggle_bounds(adb('shell','cat','/sdcard/rumble-ui.xml'))
assert switch is not None and switch.get('checked')=='false'
tap({'USB XInput':switch.get('bounds')},'USB XInput')
labels=screen()
assert toggle_bounds(adb('shell','cat','/sdcard/rumble-ui.xml')).get('checked')=='true'
labels,key=locate('게임패드 진동 테스트',direction='down')
tap(labels,key)
labels=screen()
assert any('USB XInput 또는' in l for l in labels),list(labels)
labels,key=locate('English',direction='down')
tap(labels,key)
time.sleep(2)
labels,key=locate('SETTINGS','LANGUAGE','Test gamepad vibration')
if key=='SETTINGS' and 'LANGUAGE' not in labels: tap(labels,key)
labels,key=locate('Test gamepad vibration')
assert 'Launch directly into the game' in labels
assert 'Follow system' not in labels and 'Português (Brasil)' not in labels
labels,key=locate('ABOUT',direction='down')
tap(labels,key)
labels,key=locate('Check for updates')
assert 'Version 0.1' in labels
tap(labels,key)
for _ in range(12):
    labels=screen()
    if 'Checking GitHub…' not in labels:
        break
    time.sleep(1)
print('Update UI',list(labels)[:9])
# Before publication the latest stable release endpoint is expected to return 404.
assert any(('Could not check GitHub.' in l or 'You have the latest version.' in l) for l in labels)
print('PASS: 0.1 name, credits, English default, only EN/KO, manual update action')
log=adb('logcat','-d','-s','PadRumble:V','AndroidRuntime:E')
print(log[-1600:])
assert 'No external gamepad exposes a vibrator' in log
assert 'FATAL EXCEPTION' not in log
assert art_passed, 'ART shared page check failed, see Android IPC result above'
assert adb('shell','pidof',pkg)
print('PASS: cold start, English -> Korean -> English, direct launch option, XInput opt-in, both no-controller paths')
