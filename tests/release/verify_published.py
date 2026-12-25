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
            xy=('1580','540') if direction=='up' else ('540','1580')
            adb('shell','input','swipe','540',xy[0],'540',xy[1],'350')
    raise RuntimeError('Cannot find '+str(choices))

labels,key=locate('Check for updates')
assert 'Version 0.1' in labels
for attempt in range(3):
    tap(labels,key)
    for _ in range(16):
        labels=screen()
        if 'Checking GitHub…' not in labels:
            break
        time.sleep(1)
    print('Update UI',list(labels)[:8])
    if 'You have the latest version.' in labels: break
    time.sleep(6)
    labels,key=locate('Check for updates')
assert 'You have the latest version.' in labels, list(labels)
print('PASS: installed APK sees the current public GitHub release')
assert art_passed, 'Android input mapping failed'
assert adb('shell','pidof',pkg)
assert 'FATAL EXCEPTION' not in adb('logcat','-d','-s','AndroidRuntime:E')
print('PASS: signed public release starts, handles Android input and checks GitHub')
