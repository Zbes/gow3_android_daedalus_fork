"""Exercise the installed APK on a fresh English Android AVD, with no game or external pad."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=120, text=True).strip()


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
assert 'Success' in adb('install','-g','/tmp/prev.apk')
original_uid=adb('shell','pm','list','packages','-U',pkg)
assert 'uid:' in original_uid
# Run the actual installed DEX inside the disposable AVD, using only a fresh test file.
base=adb('shell','pm','path',pkg).splitlines()[0].removeprefix('package:')
assert base.startswith('/data/app/') and base.endswith('/base.apk')
adb('push','/tmp/device-check/classes.dex','/data/local/tmp/port-check.dex')
adb('shell','chmod','0444','/data/local/tmp/port-check.dex')
app_cp='/data/local/tmp/port-check.dex:'+base
def check_art(version='0.54'):
    for args in (['app_process','/system/bin','ro.cobrabm.fexdroid.DeviceCheck','/data/local/tmp',version],
                 ['dalvikvm64','-cp',app_cp,'ro.cobrabm.fexdroid.DeviceCheck','/data/local/tmp',version]):
        adb('shell','rm','-f','/data/local/tmp/port-check-result.txt')
        check=subprocess.run(['adb','shell','CLASSPATH='+app_cp,*args],text=True,capture_output=True,timeout=40)
        print('Android IPC result',args[0],check.returncode,check.stdout[-700:],check.stderr[-700:])
        report=subprocess.run(['adb','shell','cat','/data/local/tmp/port-check-result.txt'],capture_output=True,text=True)
        print(report.stdout[:3800])
        if 'PASS: Android ART' in report.stdout:
            if version=='0.56':
                assert 'PASS: installed 0.56 DEX' in report.stdout
                assert 'PASS: Android runtime migration' in report.stdout
                assert 'PASS: migration keeps MSAA 1x disabled and GSR1 selected' in report.stdout
                assert 'PASS: installed SDL3 positions' in report.stdout
            return True
        print(adb('logcat','-d','-s','AndroidRuntime:E','System.err:W')[-1800:])
        crash=adb('logcat','-b','crash','-d')
        print(crash[-3600:])
    return False
def probe_feed():
    result=subprocess.run(['adb','shell','CLASSPATH='+app_cp,'app_process','/system/bin','ro.cobrabm.fexdroid.DeviceCheck','/data/local/tmp','feed'],text=True,capture_output=True,timeout=40)
    print("Feed diagnostics", result.stdout[-400:],result.stderr[-900:])
    info=subprocess.run(['adb','shell','cat','/data/local/tmp/port-feed-status.txt'],text=True,capture_output=True)
    print('Observed network status',info.stdout[:1200])
    print('Network status', [line.strip()[:160] for line in adb('shell','dumpsys','connectivity').splitlines() if 'Active default network:' in line][:2])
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
assert adb('shell','getprop','ro.kernel.qemu')=='1'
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
        tap(labels,options['about'])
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
            xy=('596','215') if direction=='up' else ('215','596')
            adb('shell','input','swipe','540',xy[0],'540',xy[1],'350')
    raise RuntimeError('Cannot find '+str(choices))

labels,key=locate('Check for updates')
assert 'Version 0.54' in labels
for attempt in range(3):
    tap(labels,key)
    time.sleep(2)
    for _ in range(12):
        labels=screen()
        if 'Checking GitHub…' not in labels: break
        time.sleep(1)
    print('Update offer',list(labels)[:14])
    if 'Download and install' in labels: break
    if not attempt: probe_feed()
    time.sleep(10)
    labels,key=locate('Check for updates')
assert any(s.startswith('Version 0.56 is available') for s in labels) and 'Download and install' in labels, list(labels)
print('PASS: actual 0.54 About screen offers public 0.56 from GitHub')
assert 'Success' in adb('install','-r','-g',str(apk))
assert original_uid==adb('shell','pm','list','packages','-U',pkg)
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
assert check_art('0.56')
print('PASS: public 0.54 to 0.56 upgrade retained UID and input mapping')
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
        tap(labels,options['about'])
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


labels,key=locate('Check for updates')
assert 'Version 0.56' in labels
for attempt in range(3):
    tap(labels,key)
    for _ in range(16):
        labels=screen()
        if 'Checking GitHub…' not in labels:
            break
        time.sleep(1)
    print('Update UI',list(labels)[:8])
    if 'You have the latest version.' in labels: break
    if not attempt: probe_feed()
    time.sleep(6)
    labels,key=locate('Check for updates')
assert 'You have the latest version.' in labels, list(labels)
print('PASS: installed APK sees the current public GitHub release')

def verify_thanks(lang):
    for _ in range(6):
        labels=screen()
        found=[s for s in labels if 'pellaaa93' in s and 'Winlator-NeuralScale' in s]
        if found:
            print('About credit',lang,found)
            assert all(('감사드립니다' in t and 'Thanks to' not in t) if lang=='ko' else ('Thanks to' in t and '감사드립니다' not in t) for t in found)
            print('PASS: About thanks localized',lang)
            return
        adb('shell','input','swipe','623','607','623','306','450')
        time.sleep(0.5)
    raise AssertionError('About thanks not visible '+str(list(labels)[:15]))
verify_thanks('en')

assert art_passed, 'Android input mapping failed'
assert adb('shell','pidof',pkg)
assert 'FATAL EXCEPTION' not in adb('logcat','-d','-s','AndroidRuntime:E')
print('PASS: signed public release starts, handles Android input and checks GitHub')

labels,key=locate('SETTINGS')
tap(labels,key)
labels,key=locate('한국어')
tap(labels,key)
time.sleep(3)
labels=screen()
print('Setting selected',list(labels)[:9])
assert '설정' in labels or '한국어' in labels or '폴더 선택' in labels
labels,key=locate('정보')
tap(labels,key)
verify_thanks('ko')
labels,key=locate('설정')
tap(labels,key)
uid=adb('shell','pm','list','packages','-U',pkg)
assert 'Success' in adb('install','-r','-g',str(apk))
assert uid==adb('shell','pm','list','packages','-U',pkg)
launch()
for _ in range(8):
    time.sleep(2)
    labels=screen()
    print('Reinstall',list(labels)[:10])
    if any(k in labels for k in ('폴더 선택','게임 폴더 선택','게임 설정','설정','게임 파일')):
        print('PASS: 0.56 reinstall retained Korean preferences and app UID')
        break
else:
    raise RuntimeError('Unable to verify persisted locale')
