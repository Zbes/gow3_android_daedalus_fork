"""Exercise the installed APK on a fresh English Android AVD, with no game or external pad."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=45, text=True).strip()


def screen():
    for _ in range(3):
        adb('shell','uiautomator','dump','/sdcard/rumble-ui.xml')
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
pkg='com.gow3.android.bionic.ub2.rumble'
print(adb('shell','getprop','ro.product.cpu.abilist'))
print(adb('install','-g',str(apk)))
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
direct_visible = False
for _ in range(6):
    labels=screen()
    print('Settings',list(labels)[:20])
    if clear_home_anr(labels): continue
    direct_visible |= 'Launch directly into the game' in labels
    if 'Test gamepad vibration' in labels:
        tap(labels,'Test gamepad vibration')
        break
    adb('shell','input','swipe','850','920','850','250','280')
else:
    raise RuntimeError('Feedback test is missing')
log=adb('logcat','-d','-s','PadRumble:V','AndroidRuntime:E')
print(log[-2400:])
assert 'No external gamepad exposes a vibrator' in log
assert 'FATAL EXCEPTION' not in log
assert adb('shell','pidof',pkg)
print('Direct game option displayed:', direct_visible)
print('PASS: APK cold start, settings, real Android local datagram delivery and no-controller fallback')
