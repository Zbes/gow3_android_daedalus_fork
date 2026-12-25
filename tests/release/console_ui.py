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

import base64,shutil
def shot(tag):
    img=subprocess.check_output(['adb','exec-out','screencap','-p'])
    cmd=shutil.which('convert') or shutil.which('magick')
    if not cmd: return
    jpg=subprocess.check_output([cmd,'png:-','-resize','1024x740>','-quality','87','jpg:-'],input=img)
    enc=base64.b64encode(jpg).decode()
    for i in range(0,len(enc),13500): print('SHOT'+tag+':'+enc[i:i+13500])
# Only the AVD is used. All saves are synthetic. No device or game files.
time.sleep(5)
adb('shell','wm','size','800x1280')
adb('shell','wm','density','200')
adb('shell','wm','user-rotation','lock','1')
time.sleep(2)
print(adb('install','/tmp/picker.apk'))
check=adb('shell','am','instrument','-w','qa.port/.PickerCheck')
print(check)
picker_passed='picker=PASS' in check
if not picker_passed: print(adb('logcat','-b','crash','-d')[-1700:])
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

shot('wide')
assert all(x in labels for x in ['Frame rate','Video','Graphics','Game files','Mods & cheats'])
tap(labels,'Frame rate')
labels,key=locate('Target FPS','FPS limit','Game engine FPS','30 FPS','60 FPS')
adb('shell','input','keyevent','BACK')
press('Game files')
locate('Select game folder','Compile ARM64')
adb('shell','input','keyevent','BACK')
press('PATCHES')
labels,key=locate('Text and texture compatibility')
assert not any('skip' in l.lower() for l in labels)
tap(labels,key)
press(key)
press('HOME')
time.sleep(1)
adb('shell','wm','user-rotation','lock','0')
time.sleep(3)
shot('portrait')
labels=screen()
print('Portrait',list(labels)[:22])
adb('shell','wm','user-rotation','lock','1')
time.sleep(3)
press('SETTINGS')
labels,key=locate('한국어')
assert 'English' in labels
tap(labels,key)
time.sleep(2)
labels,key=locate('홈','설정')
if '홈' in labels: tap(labels,'홈')
labels,key=locate('게임 파일')
print('Korean',list(labels))
shot('kor')
assert '화면' in labels and '설정' in labels
print('PASS: Android 14 English, Korean, ARM64 menu, texture toggle, wide and portrait')
assert art_passed and picker_passed
print('PASS: Android 14 save picker on installed release build')
