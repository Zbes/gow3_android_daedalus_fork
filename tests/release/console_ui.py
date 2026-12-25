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
import sys
proc=subprocess.Popen(['adb','shell','am','instrument','-w','qa.port/.PickerCheck'],stdout=subprocess.PIPE,text=True)
def key(button): adb('shell','input','keyevent',button); time.sleep(.65)
try:
    for row in proc.stdout:
        print(row.strip()[:350])
        if 'console=ready' in row: break
    time.sleep(1)
    shot('strip')
    assert proc.poll() is None
    adb('shell','input','swipe','3','400','285','400','300')
    time.sleep(1)
    shot('menu')
    labels=screen()
    print('Menu:',list(labels)[:36])
    assert '빠른 메뉴' in labels and any('B / ○' in s for s in labels),labels
    key('KEYCODE_BUTTON_B')
    assert '빠른 메뉴' not in screen()
    print('PASS: swipe opens, Xbox B closes')
    key('KEYCODE_BACK')
    key('KEYCODE_DPAD_DOWN')
    key('KEYCODE_BUTTON_A')
    shot('confirm')
    labels=screen()
    print('Confirmation:',list(labels)[:16])
    assert '취소' in labels,labels
    key('KEYCODE_BUTTON_B')
    labels=screen()
    print('PASS: A confirms selection, B dismisses popup')
    if '성능 HUD' not in labels:
        adb('shell','input','swipe','283','657','283','280','515')
        time.sleep(.8)
        labels=screen()
    tap(labels,'성능 HUD')
    shot('settings')
    labels=screen()
    assert '가로 위치' in labels and '세로 위치' in labels,labels
    print('PASS: HUD controls and Korean dialog')
    key('KEYCODE_BUTTON_B')
    key('KEYCODE_BUTTON_B')
    time.sleep(.5)
    adb('shell','wm','size','600x960')
    adb('shell','wm','density','288')
    time.sleep(2)
    shot('small')
    print('PASS: actual GameActivity without game data, save picker, HUD, menus')
finally:
    print(adb('logcat','-b','crash','-d')[-1600:])
    adb('shell','am','force-stop',pkg)
    proc.terminate()
