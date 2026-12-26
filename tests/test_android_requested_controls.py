"""Exercise physical face-button swaps and Bionic fit/fill geometry."""
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

class RequestedControlsTests(unittest.TestCase):
    @unittest.skipUnless(shutil.which('cc'), 'C compiler required')
    def test_fit_and_fullscreen_geometry(self):
        with tempfile.TemporaryDirectory() as directory:
            work = Path(directory)
            source = work/'geometry.c'
            source.write_text('''#include <assert.h>
#include "tools/android/bionic/present/geometry.h"
int main(void) {
 int w,h;
 gow3_display_size(2400,1080,1280,720,0,&w,&h); assert(w==1920 && h==1080);
 gow3_display_size(2400,1080,1280,720,1,&w,&h); assert(w==2400 && h==1080);
 gow3_display_size(1080,1080,1280,720,0,&w,&h); assert(w==1080 && h==607);
 gow3_display_size(1080,1080,1280,720,1,&w,&h); assert(w==1080 && h==1080);
}''')
            subprocess.run(['cc','-std=c11','-Wall','-Wextra','-Werror','-I'+str(ROOT),str(source),'-o',str(work/'check')],check=True)
            subprocess.run([str(work/'check')],check=True)

    @unittest.skipUnless(shutil.which('java'), 'JDK required')
    def test_physical_swap_keeps_touch_labels_and_other_buttons(self):
        production=(ROOT/'android-launcher/app/src/main/java/ro/cobrabm/fexdroid/PadBridge.java').read_text()
        constants=lambda cls: ','.join(f'{name}={index}' for index,name in enumerate(sorted(set(re.findall(cls+r'\.([A-Z][A-Z_0-9]+)',production))),1))
        sources={
            'android/os/SystemClock.java':'package android.os; public class SystemClock { public static long uptimeMillis(){return 117L;} }',
            'ro/cobrabm/fexdroid/InputLatency.java':(ROOT/'android-launcher/app/src/main/java/ro/cobrabm/fexdroid/InputLatency.java').read_text(),
            'android/os/Looper.java':'package android.os; public class Looper { public static Looper getMainLooper(){return null;} }',
            'android/os/Handler.java':'package android.os; public class Handler { public Handler(Looper l){} public void postDelayed(Runnable r,int n){} }',
            'android/util/Log.java':'package android.util; public class Log { public static int e(String a,String b,Throwable c){return 0;} }',
            'android/view/InputDevice.java':'''package android.view; public class InputDevice {
                public static final int SOURCE_JOYSTICK=1,SOURCE_GAMEPAD=2;
                public static InputDevice getDevice(int id) { return new InputDevice(); }
                public String getDescriptor(){ return "fake-hid"; }
                public String getName(){ return "HID"; }
                public boolean isVirtual(){ return false; }
            }''',
            'android/content/SharedPreferences.java':'''package android.content;
            public class SharedPreferences {
                private final java.util.Map<String,Object> map=new java.util.HashMap<>();
                public boolean getBoolean(String k, boolean d) {return (Boolean)map.getOrDefault(k,d);}
                public String getString(String k,String d) {return (String)map.getOrDefault(k,d);}
                public SharedPreferences edit(){ return this; }
                public SharedPreferences putBoolean(String k,boolean v){map.put(k,v);return this;}
                public SharedPreferences putString(String k,String v){map.put(k,v);return this;}
                public void apply(){}
            }''',
            'android/content/Context.java':'''package android.content;
            public class Context {
                public static final int MODE_PRIVATE=0;
                public final SharedPreferences prefs=new SharedPreferences();
                public Context getApplicationContext(){return this;}
                public SharedPreferences getSharedPreferences(String k,int m){return prefs;}
                public <T> T getSystemService(Class<T> c){return null;}
            }''',
            'android/hardware/usb/UsbManager.java':'package android.hardware.usb; public class UsbManager {}',
            'ro/cobrabm/fexdroid/UsbXbox.java':'''package ro.cobrabm.fexdroid;
            final class UsbXbox {
                static int pid=11;
                static final class Port {
                    int type=1;
                    Port device=this;
                    String label(){return "XInput";}
                    int getVendorId(){return 7;}
                    int getProductId(){return pid;}
                }
                static Port find(android.hardware.usb.UsbManager usb){return new Port();}
            }''',
            'ro/cobrabm/fexdroid/PadProfiles.java':(ROOT/'android-launcher/app/src/main/java/ro/cobrabm/fexdroid/PadProfiles.java').read_text(),
            'ro/cobrabm/fexdroid/PadLayout.java':(ROOT/'android-launcher/app/src/main/java/ro/cobrabm/fexdroid/PadLayout.java').read_text(),
            'android/view/MotionEvent.java':'package android.view; public class MotionEvent {public long getEventTime(){return 110L;} public static final int '+constants('MotionEvent')+'; public boolean isFromSource(int s){return true;} public int getDeviceId(){return 77;} public float getAxisValue(int a){return 0;}}',
            'android/view/KeyEvent.java':'package android.view; public class KeyEvent {public long getEventTime(){return 110L;} public boolean isCanceled(){return false;} public static final int '+constants('KeyEvent')+'; int scan,key,action; boolean gamepad=true; public KeyEvent(int s,int k){this(s,k,ACTION_DOWN);} public KeyEvent(int s,int k,int a){scan=s;key=k;action=a;} public boolean isFromSource(int src){return gamepad;} public KeyEvent keyboard(){gamepad=false;return this;} public int getScanCode(){return scan;} public int getKeyCode(){return key;} public int getAction(){return action;} public int getDeviceId(){return 23;}}',
            'ro/cobrabm/fexdroid/PadBridge.java':production,
            'ro/cobrabm/fexdroid/PadPage.java':(ROOT/'android-launcher/app/src/main/java/ro/cobrabm/fexdroid/PadPage.java').read_text(),
            'ro/cobrabm/fexdroid/Harness.java':'''package ro.cobrabm.fexdroid;
import java.io.*; import android.view.KeyEvent; import java.nio.file.Files; import java.util.Set;
class Harness { public static void main(String[] args) throws Exception {
 File state=new File(args[0],"pad.state"); PadBridge pad=new PadBridge(state);
 pad.latency.setEnabled(true);
 var name=PadBridge.class.getDeclaredMethod("name",KeyEvent.class); name.setAccessible(true);
 assert name.invoke(pad,new KeyEvent(307,KeyEvent.KEYCODE_UNKNOWN)).equals("square");
 // Generic.kl, Bluetooth DualShock 4 v8000, and conflicting raw positions.
 int[] codes={KeyEvent.KEYCODE_BUTTON_A,KeyEvent.KEYCODE_BUTTON_B,KeyEvent.KEYCODE_BUTTON_X,KeyEvent.KEYCODE_BUTTON_Y};
 String[] pos={"cross","circle","square","triangle"};
 for(int[] scans:new int[][]{{304,305,307,308},{304,305,308,307},{305,304,308,307}}) {
  for(int i=0;i<4;i++) {
   assert pad.key(new KeyEvent(scans[i],codes[i]));
   assert pad.latency.reading(117L).equals("7 ms");
   assert Files.readString(state.toPath()).startsWith(pos[i]+" ");
   assert pad.key(new KeyEvent(scans[i],codes[i],KeyEvent.ACTION_UP));
   assert Files.readString(state.toPath()).startsWith("lx=");
  }
 }
 assert !pad.key(new KeyEvent(307,KeyEvent.KEYCODE_UNKNOWN).keyboard());
 assert !pad.key(new KeyEvent(307,9999));
 for(int i=0;i<4;i++) {
  pad.wired(new int[]{0x1000<<i,128,128,128,128,0,0},110L);
  assert Files.readString(state.toPath()).startsWith(pos[i]+" ");
 }
 PadBridge profiles=new PadBridge(new File(args[0],"profiles"));
 profiles.setProfileReader(id -> id==23);
 assert profiles.key(new KeyEvent(308,KeyEvent.KEYCODE_BUTTON_X));
 assert Files.readString(new File(args[0],"profiles").toPath()).startsWith("triangle ");
 profiles.reset();
 assert profiles.profileId()==23 && profiles.swapped();
 profiles.wired(new int[]{0x4000,128,128,128,128,0,0},110L);
 assert !profiles.swapped() && Files.readString(new File(args[0],"profiles").toPath()).startsWith("square ");
 assert profiles.key(new KeyEvent(307,KeyEvent.KEYCODE_BUTTON_Y));
 assert profiles.swapped() && Files.readString(new File(args[0],"profiles").toPath()).startsWith("square ");
 profiles.disconnected(23);
 assert profiles.profileId()==-1 && !profiles.swapped();
 System.out.println("PASS: SDL3 positions, PS4 and generic key maps, release, hotplug and isolated XInput");
 android.content.Context context=new android.content.Context();
 File remapFile=new File(args[0],"mapped.state");
 PadProfiles.find(context,23).save(context.prefs,PadLayout.DEFAULT.assign(2,5));
 PadProfiles.find(context,PadBridge.WIRED).save(context.prefs,PadLayout.DEFAULT.assign(0,10).assign(4,9));
 PadBridge mapped=new PadBridge(remapFile);
 mapped.useProfiles(context);
 assert mapped.key(new KeyEvent(308,KeyEvent.KEYCODE_BUTTON_X));
 assert Files.readString(remapFile.toPath()).startsWith("r1 ");
 assert mapped.key(new KeyEvent(308,KeyEvent.KEYCODE_BUTTON_X,KeyEvent.ACTION_UP));
 assert Files.readString(remapFile.toPath()).startsWith("lx=");
 mapped.wired(new int[]{0x101,128,128,128,128,12,99},110L);
 String wire=Files.readString(remapFile.toPath());
 assert wire.contains("touchpad ") && wire.contains("cross ") && wire.contains("l2=12 r2=99");
 assert mapped.saveButtons()==4;
 mapped.wired(new int[]{0x1000,128,128,128,128,0,0},110L);
 assert mapped.saveButtons()==1;
 mapped.disconnected(PadBridge.WIRED);
 UsbXbox.pid=12;
 mapped.wired(new int[]{0x1000,128,128,128,128,0,0},110L);
 assert mapped.saveButtons()==4;
 mapped.disconnected(PadBridge.WIRED);
 UsbXbox.pid=11;
 mapped.wired(new int[]{0x1000,128,128,128,128,0,0},110L);
 assert mapped.saveButtons()==1;
 PadProfiles.find(context,23).save(context.prefs,PadLayout.DEFAULT);
 assert mapped.key(new KeyEvent(308,KeyEvent.KEYCODE_BUTTON_X));
 assert Files.readString(remapFile.toPath()).startsWith("square ");
 System.out.println("PASS: remap HID, XInput D-pad, analog passthrough, save picker, device change and reset");
 pad.wired(new int[]{0x4911,0,255,128,128,42,99},110L);
 String raw=Files.readString(state.toPath());
 assert raw.contains("square ") && raw.contains("options ") && raw.contains("up ") && raw.contains("l1 ") && raw.contains("l2=42 r2=99");
 pad.setSwapFaceButtons(true);
 pad.wired(new int[]{0x4000,128,128,128,128,0,0},110L);
 assert Files.readString(state.toPath()).startsWith("triangle ");
 int[] analog={0,128,128,128,128,0,0};
 pad.wired(analog,110L);
 var held=Files.readAttributes(state.toPath(),java.nio.file.attribute.BasicFileAttributes.class).fileKey();
 for (int j=0;j<250;j++) { analog[1]=j; pad.wired(analog,110L); }
 assert java.util.Objects.equals(held,Files.readAttributes(state.toPath(),java.nio.file.attribute.BasicFileAttributes.class).fileKey());
 analog[6]=255;
 pad.wired(analog,110L);
 assert Files.readString(state.toPath()).contains("lx=249 ly=128 rx=128 ry=128 l2=0 r2=255");
 pad.reset();
 assert name.invoke(pad,new KeyEvent(307,KeyEvent.KEYCODE_UNKNOWN)).equals("triangle");
 assert name.invoke(pad,new KeyEvent(308,KeyEvent.KEYCODE_UNKNOWN)).equals("square");
 assert name.invoke(pad,new KeyEvent(0,KeyEvent.KEYCODE_BUTTON_X)).equals("triangle");
 assert name.invoke(pad,new KeyEvent(0,KeyEvent.KEYCODE_BUTTON_Y)).equals("square");
 assert name.invoke(pad,new KeyEvent(304,KeyEvent.KEYCODE_UNKNOWN)).equals("cross");
 assert name.invoke(pad,new KeyEvent(305,KeyEvent.KEYCODE_UNKNOWN)).equals("circle");
 pad.virtual(Set.of("square"),128,128,128,128,false,false,0,0,110L);
 assert Files.readString(state.toPath()).startsWith("square ");
 var original=Files.readAttributes(state.toPath(),java.nio.file.attribute.BasicFileAttributes.class).fileKey();
 for(int i=0;i<250;i++) pad.virtual(Set.of("square"),128,128,128,128,false,false,0,0,110L);
 var current=Files.readAttributes(state.toPath(),java.nio.file.attribute.BasicFileAttributes.class).fileKey();
 assert java.util.Objects.equals(original,current);
 Files.delete(state.toPath());
 pad.virtual(Set.of("square"),128,128,128,128,false,false,0,0,110L);
 assert Files.readString(state.toPath()).startsWith("square ");
 pad.setSwapFaceButtons(false);
 assert !Files.readString(state.toPath()).contains("square ");
 assert name.invoke(pad,new KeyEvent(307,KeyEvent.KEYCODE_UNKNOWN)).equals("square");
 File fastFile=new File(args[0],"pad-input.v1"), compat=new File(args[0],"compat");
 PadBridge fast=new PadBridge(compat,fastFile);
 assert fast.page!=null && !fast.page.ready();
 try(RandomAccessFile f=new RandomAccessFile(fastFile,"rw")) {
  java.nio.ByteBuffer p=f.getChannel().map(java.nio.channels.FileChannel.MapMode.READ_WRITE,0,64)
        .order(java.nio.ByteOrder.LITTLE_ENDIAN);
  assert p.getInt(0)==0x31444150;
  fast.virtual(Set.of("circle"),128,128,128,128,false,false,0,0,110L);
  assert Files.readString(compat.toPath()).startsWith("circle ");
  p.putInt(4,0x31444150);
  assert fast.page.ready();
  java.util.ArrayList<Integer> menu=new java.util.ArrayList<>();
  assert fast.saveButtons()==8;
  fast.setSavePicker(menu::add);
  assert menu.isEmpty() && fast.saveButtons()==8;
  int baseGen=p.getInt(8);
  assert p.getInt(16+16*(baseGen&1))==0;
  fast.virtual(Set.of(),128,128,128,128,false,false,0,0,110L);
  for (int button : new int[]{1,2,0x1000,0x2000}) {
   fast.wired(new int[]{button,128,128,128,128,0,0},110L);
   fast.wired(new int[]{0,128,128,128,128,0,0},110L);
  }
  assert menu.equals(java.util.List.of(0,1,0,2,0,4,0,8,0)) : menu;
  menu.clear();
  fast.wired(new int[]{0,128,14,128,128,0,0},110L);
  fast.wired(new int[]{0,128,251,128,128,0,0},110L);
  fast.disconnected(PadBridge.WIRED);
  assert fast.key(new KeyEvent(304,KeyEvent.KEYCODE_UNKNOWN));
  fast.disconnected(23);
  assert fast.key(new KeyEvent(305,KeyEvent.KEYCODE_UNKNOWN));
  fast.disconnected(23);
  fast.virtual(Set.of("down"),128,128,128,128,false,false,0,0,110L);
  assert menu.equals(java.util.List.of(1,2,0,4,0,8,0,2)) : menu;
  assert p.getInt(8)==baseGen;
  fast.setSavePicker(null);
  assert fast.source()==-1 && fast.saveButtons()==0;
  assert p.getInt(16+16*(p.getInt(8)&1))==0;
  System.out.println("PASS: save list consumes wired, HID, stick and overlay inputs and releases the game pad");
  int n=2500;
  Set<String> pressed=Set.of("touchpad_right","square","l2");
  for(int j=0;j<500;j++) fast.virtual(pressed,j%256,4,8,16,true,true,45,250,110L);
  long t=System.nanoTime();
  for(int j=0;j<n;j++) fast.virtual(pressed,j%256,4,8,16,true,true,45,250,110L);
  long shared=System.nanoTime()-t;
  for(int j=0;j<100;j++) pad.virtual(pressed,j%256,4,8,16,true,true,45,250,110L);
  t=System.nanoTime();
  for(int j=0;j<n;j++) pad.virtual(pressed,j%256,4,8,16,true,true,45,250,110L);
  long legacy=System.nanoTime()-t;
  System.out.printf(java.util.Locale.ROOT,"PadBridge host benchmark: %d changed snapshots, file %.2f ms, page %.2f ms%n",n,legacy/1e6,shared/1e6);
  assert Files.readString(compat.toPath()).startsWith("circle ");
  int slot=16+16*(p.getInt(8)&1);
  assert p.getInt(slot)==0x308000 && p.getInt(slot+4)==(0x10080400|((n-1)%256));
  assert p.getInt(slot+8)==(45|(250<<8));
  fast.reset();
  fast.wired(new int[]{0x1000,0,255,128,128,0,0},110L);
  assert fast.source()==PadBridge.WIRED;
  assert fast.motion(new android.view.MotionEvent());
  assert fast.source()==PadBridge.WIRED;
  assert fast.key(new KeyEvent(305,KeyEvent.KEYCODE_UNKNOWN));
  assert fast.source()==23;
  fast.wired(new int[]{0,128,128,128,128,0,0},110L);
  assert fast.source()==23;
  assert p.getInt(16+16*(p.getInt(8)&1))==0x2000;
  fast.virtual(Set.of("triangle"),128,128,128,128,false,false,0,0,110L);
  fast.disconnected(23);
  assert fast.source()==-1 && p.getInt(16+16*(p.getInt(8)&1))==0x1000;
  fast.virtual(pressed,254,4,8,16,true,true,45,250,110L);
  assert p.getInt(16+16*(p.getInt(8)&1))==0x308000;
  int gen=p.getInt(8);
  for(int j=0;j<n;j++) fast.virtual(pressed,254,4,8,16,true,true,45,250,110L);
  assert p.getInt(8)==gen;
 }
}}'''
        }
        with tempfile.TemporaryDirectory() as directory:
            work=Path(directory); files=[]
            for name,content in sources.items():
                path=work/name; path.parent.mkdir(parents=True,exist_ok=True); path.write_text(content); files.append(str(path))
            subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-d',str(work/'classes'),*files],check=True)
            subprocess.run(['java','-ea','-cp',str(work/'classes'),'ro.cobrabm.fexdroid.Harness',str(work)],check=True)
            if shutil.which('cc'):
                subprocess.run(['cc','-std=c11','-O2','-I.','-Isrc','-pthread','tests/test_pad_bionic.c','-o',str(work/'page-test')],cwd=ROOT,check=True)
                subprocess.run([str(work/'page-test'),str(work/'pad-input.v1')],check=True)
