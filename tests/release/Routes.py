"""Run the actual PadRumble selector on isolated, synthetic Android devices."""
from pathlib import Path
import subprocess, tempfile, sys

root=Path(sys.argv[1])
pkg='ro.cobrabm.fexdroid'
files={}
def fake(name, code):
    package, typ=name.rsplit('.',1)
    files[name.replace('.','/')+'.java']='package '+package+'; '+code.replace('@T',typ)

fake('android.annotation.TargetApi','public @interface TargetApi {int value();}')
fake('android.content.Context','''import android.hardware.input.*; import java.io.*;
public class Context {
 public static final int MODE_PRIVATE=0;
 public InputManager manager=new InputManager();
 public Context getApplicationContext(){return this;}
 public Context createConfigurationContext(Object o){return this;}
 public Context getResources(){return this;}
 public Object getConfiguration(){return this;}
 public File getFilesDir(){return new File(".");}
 public Context getSharedPreferences(String s,int m){return this;}
 public boolean getBoolean(String s,boolean b){return b;}
 public String getString(int id,Object...args){return "msg";}
 public <T>T getSystemService(Class<T> c){return c==InputManager.class ? c.cast(manager):null;}
}''')
fake('android.hardware.input.InputManager','''import android.view.InputDevice; import java.util.*;
public class InputManager {
 public interface InputDeviceListener {
 void onInputDeviceAdded(int id); void onInputDeviceChanged(int id); void onInputDeviceRemoved(int id); }
 public final Map<Integer,InputDevice> devices=new LinkedHashMap<>();
 public InputDevice getInputDevice(int n){return devices.get(n);}
 public int[] getInputDeviceIds(){return devices.keySet().stream().mapToInt(n->n).toArray();}
 public void registerInputDeviceListener(InputDeviceListener l,Object h){}
 public void unregisterInputDeviceListener(InputDeviceListener l){}
}''')
fake('android.hardware.usb.UsbDevice','public class UsbDevice { public int getDeviceId(){return 2;} public int getVendorId(){return 0x1532;} public int getProductId(){return 0x0724;} }')
fake('android.hardware.usb.UsbManager','public class UsbManager { public boolean hasPermission(UsbDevice d){return true;} }')
fake('android.view.InputDevice','''import android.os.*;
public class InputDevice {
 public static final int SOURCE_GAMEPAD=1, SOURCE_JOYSTICK=2;
 public int id; public String name;
 public Vibrator motor=new Vibrator();
 public VibratorManager dual;
 public InputDevice(int id, String n) {this.id=id;name=n;}
 public int getId(){return id;}
 public boolean isExternal(){return id>0;}
 public boolean isVirtual(){return id<0;}
 public boolean supportsSource(int s){return true;}
 public String getName(){return name;}
 public String getDescriptor(){return name+id;}
 public int getVendorId(){return id==2?0x1532:0x054c;}
 public int getProductId(){return id==2?0x0724:0;}
 public VibratorManager getVibratorManager(){return dual;}
 public Vibrator getVibrator(){return motor;}
}''')
fake('android.os.VibrationEffect','public class VibrationEffect {public int value; public static final int DEFAULT_AMPLITUDE=-1; public static VibrationEffect createOneShot(long t,int a){VibrationEffect v=new VibrationEffect(); v.value=a; return v;} }')
fake('android.os.Vibrator','public class Vibrator {public int last,count; public boolean hasVibrator(){return true;} public boolean hasAmplitudeControl(){return true;} public void vibrate(VibrationEffect v){last=v.value;count++;} public void cancel(){last=0;} }')
fake('android.os.VibratorManager','public class VibratorManager {public int[] last; public int[] getVibratorIds(){return new int[]{0,1};} public Vibrator getVibrator(int n){return new Vibrator();} public void vibrate(int[] p){last=p;} public void cancel(){last=null;}}')
fake('android.os.CombinedVibration','''public class CombinedVibration {public static ParallelCombination startParallel(){return new ParallelCombination();}
public static class ParallelCombination {int[] levels=new int[2]; public void addVibrator(int motor,VibrationEffect v){levels[motor]=v.value;} public int[] combine(){return levels;}}}''')
fake('android.os.Build','public class Build {public static class VERSION {public static int SDK_INT=35;}}')
fake('android.os.SystemClock','public class SystemClock {public static long uptimeMillis(){return 1000;}}')
fake('android.os.Handler','public class Handler {public Handler(Looper l){} public void removeCallbacks(Runnable r){} public void postDelayed(Runnable r,int n){} }')
fake('android.os.Looper','public class Looper {public static Looper getMainLooper(){return new Looper();} public MessageQueue getQueue(){return new MessageQueue();}}')
fake('android.os.MessageQueue','''public class MessageQueue {public interface OnFileDescriptorEventListener {int EVENT_INPUT=1;int run(Object fd,int events);}
 public void addOnFileDescriptorEventListener(Object fd,int e,OnFileDescriptorEventListener cb){} public void removeOnFileDescriptorEventListener(Object fd){} }''')
fake('android.system.ErrnoException','public class ErrnoException extends Exception {public int errno;}')
fake('android.system.OsConstants','public class OsConstants {public static int F_SETFL=1,O_NONBLOCK=2,EAGAIN=3,EINTR=4;}')
fake('android.system.Os','public class Os {public static void fcntlInt(Object fd,int a,int b){} public static int read(Object fd,byte[] p,int a,int b)throws ErrnoException{return 0;} }')
fake('android.net.LocalSocketAddress','public class LocalSocketAddress {public enum Namespace {FILESYSTEM} public LocalSocketAddress(String s,Namespace n){} }')
fake('android.net.LocalSocket','''import java.io.*; public class LocalSocket implements Closeable {public static int SOCKET_DGRAM=1; public LocalSocket(int type){} public Object getFileDescriptor(){return null;} public void connect(LocalSocketAddress a){} public void bind(LocalSocketAddress a){} public OutputStream getOutputStream(){return new ByteArrayOutputStream();} public void close()throws IOException{} }''')
fake('android.widget.Toast','public class Toast {public static int LENGTH_LONG=1;public static Toast makeText(Object c,String s,int d){return new Toast();} public void show(){} }')
fake('android.util.Log','public class Log {public static void w(String tag,String s,Throwable t){} public static void i(String tag,String s){} }')
fake('com.gow3.android.R','public class R {public static class string {public static int rumble_usb_grant,xinput_sent,xinput_no_pad,rumble_unavailable,rumble_sent;}}')
fake(pkg+'.UsbXbox','''import android.hardware.usb.*; import android.content.*; import java.util.function.*;
class UsbXbox implements PadRumble.Output {static final String PREF="usb_xinput"; static class Port{UsbDevice device; String label(){return "";}}
Port port; static Port find(UsbManager u){return null;} static void ask(Context c,UsbManager u,Port p){} UsbXbox(UsbManager u,Port p,Consumer<int[]> in,Runnable menu,Consumer<Integer> result){}
public void cancel(){} public void play(int a,int b){} }''')
fake(pkg+'.PadBridge','class PadBridge {static final int WIRED=-2;public void disconnected(int i){} public void reset(){} public int source(){return 1;} public void wired(int[] p){}}')
fake(pkg+'.KishiHaptics','''import android.view.*; import android.content.*; import android.hardware.usb.*; import java.util.function.*;
class KishiHaptics implements PadRumble.Output {
 static boolean attached; static int left,right,count;
 static boolean matches(InputDevice d){return d.getVendorId()==0x1532 && d.getProductId()==0x0724;}
 static UsbDevice find(Context c){return attached?new UsbDevice():null;}
 static boolean request(Context c,UsbDevice d){return false;}
 static KishiHaptics create(Context c,UsbDevice d,Consumer<String> s){return new KishiHaptics();}
 boolean unavailable(){return false;}
 public void cancel(){left=right=0;}
 public void play(int a,int b){left=a;right=b;count++;}
}''')
fake(pkg+'.RoutingTest','''import android.view.*; import android.content.*; import android.os.*;
public class RoutingTest {
 public static void main(String[] args) throws Exception {
    Context c=new Context();
    InputDevice tablet=new InputDevice(0,"Internal"),virtual=new InputDevice(-1,"Onscreen");
    InputDevice x=new InputDevice(1,"X5s PS"),k=new InputDevice(2,"Kishi V3 Pro");
    c.manager.devices.put(0,tablet); c.manager.devices.put(-1,virtual);
    c.manager.devices.put(1,x);
    PadRumble r=new PadRumble(c,new PadBridge(),null);
    var send=PadRumble.class.getDeclaredMethod("play",int.class,int.class);
    send.setAccessible(true); r.start();
    send.invoke(r,152,80);
    assert x.motor.last==152;
    c.manager.devices.put(2,k);
    KishiHaptics.attached=true;
    r.onInputDeviceAdded(2); r.active(2);
    assert x.motor.last==0;
    send.invoke(r,175,31);
    assert KishiHaptics.left==175 && KishiHaptics.right==31;
    assert k.motor.count==0;
    r.active(1); send.invoke(r,30,191);
    assert KishiHaptics.left==0 && x.motor.last==191;
    x.dual=new VibratorManager(); r.onInputDeviceChanged(1);
    send.invoke(r,33,44);
    assert x.dual.last[0]==33 && x.dual.last[1]==44;
    r.stop(); assert x.dual.last==null;
    PadRumble.remember(k); r.start(); send.invoke(r,201,17);
    assert KishiHaptics.left==201 && KishiHaptics.right==17;
    c.manager.devices.remove(2); KishiHaptics.attached=false; r.onInputDeviceRemoved(2);
    assert KishiHaptics.left==0;
    send.invoke(r,0,98);
    assert x.dual.last[1]==98;
    c.manager.devices.remove(1); r.onInputDeviceRemoved(1);
    assert x.dual.last==null;
    send.invoke(r,12,34);
    assert tablet.motor.count==0 && virtual.motor.count==0;
    r.stop();
    System.out.println("PASS: actual PadRumble selection on mocked X5s PS, Kishi HID, switch, reconnect, dual motors, no tablet or virtual output");
 }
}''')
with tempfile.TemporaryDirectory() as td:
    tmp=Path(td)
    for name,code in files.items():
        dest=tmp/name
        dest.parent.mkdir(exist_ok=True,parents=True)
        dest.write_text(code)
    sources=list(tmp.rglob('*.java'))
    sources.append(root/'android-launcher/app/src/main/java/ro/cobrabm/fexdroid/PadRumble.java')
    subprocess.run(['javac','-d',tmp,*sources],check=True)
    subprocess.run(['java','-ea','-cp',tmp,pkg+'.RoutingTest'],cwd=tmp,check=True)
