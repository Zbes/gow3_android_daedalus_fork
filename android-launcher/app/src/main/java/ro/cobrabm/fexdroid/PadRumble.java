package ro.cobrabm.fexdroid;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.os.Handler;
import android.hardware.usb.UsbManager;
import java.util.function.Consumer;
import com.gow3.android.R;
import android.hardware.input.InputManager;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Build;
import android.os.CombinedVibration;
import android.os.Looper;
import android.os.MessageQueue;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.view.InputDevice;
import java.io.File;
import java.io.IOException;
import static android.os.MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT;

/** Main-thread, event-driven return path for scePadSetVibration. The only
 * vibration endpoints used here belong to an external Android controller. */
public final class PadRumble implements InputManager.InputDeviceListener {
    private static final String TAG="PadRumble";
    private static final int PULSE_MS=300;
    private final Context context;
    private final InputManager inputs;
    private int prompted=-1;
    private final boolean testing;
    private final PadBridge pad;
    private final Runnable menu;
    private final Consumer<String> result;
    private UsbXbox xbox;
    private GameResumePrompt returnPrompt;

    void setReturnPrompt(GameResumePrompt prompt) {
        returnPrompt=prompt;
        refreshGlyph(-1);
    }
    // Track the last physical controller, including Android HID and our direct USB queue.
    // Called on the main thread on hotplug / resume, never from the frame loop.
    private void refreshGlyph(int removed) {
        if (returnPrompt==null || inputs==null) return;
        InputDevice target=preferred<0 || preferred==removed ? null : inputs.getInputDevice(preferred);
        if (!controller(target) && xbox!=null) {
            returnPrompt.setGlyph(GameResumePrompt.SOUTH);
            return;
        }
        if (!controller(target)) {
            target=null;
            for (int id:inputs.getInputDeviceIds()) {
                if (id==removed) continue;
                InputDevice d=inputs.getInputDevice(id);
                if (controller(d)) { target=d; break; }
            }
        }
        returnPrompt.setGlyph(target==null ? GameResumePrompt.TOUCH :
                GameResumePrompt.controllerGlyph(target.getVendorId(),target.getName()));
    }
    private int usbPrompt=-1;
    private boolean usbEnabled;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable refreshUsb=this::findXbox;
    private static PadRumble currentTest;
    private static int lastDevice=-1;
    private static String lastDescriptor;
    private long retryHidAt;

    public static void remember(InputDevice device) {
        if (controller(device)) {
            lastDevice=device.getId();
            lastDescriptor=device.getDescriptor();
        }
    }
    private void restoreTarget() {
        if (lastDevice<0) return;
        InputDevice d=inputs.getInputDevice(lastDevice);
        if (controller(d) && d.getDescriptor().equals(lastDescriptor)) preferred=lastDevice;
        else { preferred=-1; lastDevice=-1; }
    }
    private final File address;
    private final MessageQueue queue=Looper.getMainLooper().getQueue();
    private final byte[] packet=new byte[3]; // Detect trailing bytes as malformed.
    private LocalSocket socket;
    private int preferred=-1, selected=-1;
    private Output motors;
    private boolean running, warned;

    PadRumble(Context context,PadBridge pad,Runnable menu) { this(context,pad,menu,null); }

    private PadRumble(Context context,PadBridge pad,Runnable menu,Consumer<String> result) {
        this.pad=pad;
        this.menu=menu;
        this.result=result;
        boolean testing=result!=null;
        // Preserve the app-selected locale when Android itself uses another language.
        this.context=context.getApplicationContext().createConfigurationContext(
                context.getResources().getConfiguration());
        this.testing=testing;
        inputs=context.getSystemService(InputManager.class);
        address=new File(context.getFilesDir(),testing?"pad-test.sock":"pad-rumble.sock");
    }

    // Exercise the same datagram receiver and Android outputs without launching a game.
    public static void test(Context context,Consumer<String> result) {
        stopTest();
        PadRumble test=new PadRumble(context,null,null,result);
        currentTest=test;
        test.start();
        if (!test.running) { stopTest(); return; }
        try (LocalSocket client=new LocalSocket(LocalSocket.SOCKET_DGRAM)) {
            client.connect(new LocalSocketAddress(test.path(),LocalSocketAddress.Namespace.FILESYSTEM));
            client.getOutputStream().write(new byte[]{(byte)210,(byte)128});
        } catch (IOException | RuntimeException e) {
            test.warn("Controller test failed",e);
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (currentTest==test) stopTest();
        },900);
    }

    public static void stopTest() {
        if (currentTest!=null) currentTest.stop();
        currentTest=null;
    }

    String path() { return address.getAbsolutePath(); }

    void start() {
        if (running || inputs==null) return;
        try {
            warned=false;
            address.delete(); // stale endpoint after a process kill
            socket=new LocalSocket(LocalSocket.SOCKET_DGRAM);
            socket.bind(new LocalSocketAddress(path(),LocalSocketAddress.Namespace.FILESYSTEM));
            Os.fcntlInt(socket.getFileDescriptor(),OsConstants.F_SETFL,OsConstants.O_NONBLOCK);
            inputs.registerInputDeviceListener(this,null);
            running=true;
            preferred=-1;
            restoreTarget();
            usbEnabled=context.getSharedPreferences("gow3",Context.MODE_PRIVATE).getBoolean(UsbXbox.PREF,false);
            findXbox();
            refreshGlyph(-1);
            queue.addOnFileDescriptorEventListener(socket.getFileDescriptor(),EVENT_INPUT,
                (fd,events) -> {
                    if (!running) return 0;
                    if ((events & EVENT_INPUT)==0) { stop(); return 0; }
                    try {
                        if (Os.read(fd,packet,0,packet.length)==2)
                            play(packet[0]&255,packet[1]&255);
                    } catch (android.system.ErrnoException e) {
                        if (e.errno!=OsConstants.EAGAIN && e.errno!=OsConstants.EINTR) {
                            Log.w(TAG,"Controller feedback socket closed",e);
                            stop();
                            return 0;
                        }
                    } catch (Exception e) {
                        warn("Gamepad feedback unavailable",e);
                        cancel();
                    }
                    return EVENT_INPUT;
                });
        } catch (Exception e) {
            warn("Cannot start gamepad feedback",e);
            stop();
        }
    }

    private void findXbox() {
        if (!running || !usbEnabled || xbox!=null) return;
        try {
            UsbManager manager=context.getSystemService(UsbManager.class);
            UsbXbox.Port port=UsbXbox.find(manager);
            if (port==null) return; // HID stays on Android or the Kishi haptics interface
            int id=port.device.getDeviceId();
            InputDevice active=preferred<0 ? null : inputs.getInputDevice(preferred);
            boolean other=active!=null && (active.getVendorId()!=port.device.getVendorId() ||
                active.getProductId()!=port.device.getProductId());
            if (testing && other) return;
            if (!manager.hasPermission(port.device)) {
                if (usbPrompt!=id) {
                    usbPrompt=id;
                    UsbXbox.ask(context,manager,port);
                }
                report(port.label()+" · "+context.getString(R.string.rumble_usb_grant));
                return;
            }
            if (!other) { cancel(); preferred=-1; }
            if (pad!=null) pad.wiredOpening();
            xbox=new UsbXbox(manager,port,pad==null ? null : state -> {
                pad.wired(state);
                if (pad.source()==PadBridge.WIRED && preferred>=0) {
                    preferred=-1;
                    lastDevice=-1;
                    cancel();
                    warned=false;
                }
            },menu,message -> {
                if (!running || xbox==null || xbox.port!=port) return;
                String note=port.label()+" · "+context.getString(message);
                report(note);
                if (message!=R.string.xinput_sent) {
                    xbox=null;
                    refreshGlyph(-1);
                    if (pad!=null) {
                        pad.disconnected(PadBridge.WIRED);
                        android.widget.Toast.makeText(context,note,android.widget.Toast.LENGTH_LONG).show();
                    }
                }
            });
            refreshGlyph(-1);
        } catch (RuntimeException e) { Log.w(TAG,"USB XInput unavailable",e); }
    }

    private void report(String text) {
        if (testing && currentTest==this) result.accept(text);
    }

    void stop() {
        main.removeCallbacks(refreshUsb);
        if (xbox!=null) { xbox.close(); xbox=null; }
        if (pad!=null && running && usbEnabled) pad.reset();
        if (running) {
            running=false;
            inputs.unregisterInputDeviceListener(this);
            queue.removeOnFileDescriptorEventListener(socket.getFileDescriptor());
        }
        cancel();
        if (socket!=null) {
            try { socket.close(); } catch (IOException ignored) {}
            socket=null;
            address.delete();
        }
    }

    static boolean controller(InputDevice d) {
        return d!=null && !d.isVirtual() && (d.isExternal() || KishiHaptics.matches(d)) &&
            (d.supportsSource(InputDevice.SOURCE_GAMEPAD) || d.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    // Called only for physical buttons/axes. Virtual controls never change the target.
    void active(int id) {
        if (!running || preferred==id || id<0) return;
        InputDevice d=inputs.getInputDevice(id);
        if (controller(d)) {
            remember(d);
            preferred=id;
            if (selected!=id) cancel();
            warned=false; retryHidAt=0;
        }
    }

    @Override public void onInputDeviceAdded(int id) {
        refreshGlyph(-1);
        warned=false; retryHidAt=0;
        if (usbEnabled && xbox==null) {
            main.removeCallbacks(refreshUsb);
            main.postDelayed(refreshUsb,250);
        }
    }
    @Override public void onInputDeviceChanged(int id) {
        refreshGlyph(-1);
        if (id==selected) cancel();
        warned=false;
    }
    @Override public void onInputDeviceRemoved(int id) {
        if (id==selected || (motors instanceof KishiHaptics && selected<0)) cancel();
        if (id==preferred) preferred=-1;
        if (id==lastDevice) lastDevice=-1;
        if (pad!=null) pad.disconnected(id);
        refreshGlyph(id);
        warned=false; retryHidAt=0;
    }

    private void warn(String what,Exception ex) {
        if (!warned) {
            Log.w(TAG,what,ex);
            report(context.getString(usbEnabled ? R.string.xinput_no_pad : R.string.rumble_unavailable));
        }
        warned=true;
    }

    void cancel() {
        if (xbox!=null) xbox.cancel();
        if (motors!=null) {
            try { motors.close(); } catch (RuntimeException ignored) {}
        }
        motors=null;
        selected=-1;
    }

    private void play(int strong,int weak) {
        if (xbox!=null && preferred<0) {
            if ((strong|weak)==0) xbox.cancel(); else xbox.play(strong,weak);
            return;
        }
        if (testing && usbEnabled && xbox==null && usbPrompt>=0) return;
        if ((strong|weak)==0) {
            if (motors!=null) motors.cancel();
            return;
        }
        if (motors instanceof KishiHaptics && ((KishiHaptics)motors).unavailable()) {
            cancel();
            retryHidAt=android.os.SystemClock.uptimeMillis()+1000;
        }
        if (motors==null) {
            if (warned || android.os.SystemClock.uptimeMillis()<retryHidAt) return;
            if (preferred>=0 && controller(inputs.getInputDevice(preferred))) {
                // A non-rumbling active controller must not shake a different controller.
                select(preferred);
            } else {
                preferred=-1;
                for (int id:inputs.getInputDeviceIds()) if (select(id)) break;
            }
            InputDevice current=preferred<0 ? null : inputs.getInputDevice(preferred);
            if (motors==null && (preferred<0 || (current!=null && KishiHaptics.matches(current)))) {
                UsbDevice kishi=KishiHaptics.find(context);
                if (kishi!=null) {
                    if (prompted!=kishi.getDeviceId() && KishiHaptics.request(context,kishi)) {
                        prompted=kishi.getDeviceId();
                        report(context.getString(R.string.rumble_usb_grant));
                        return;
                    }
                    motors=KishiHaptics.create(context,kishi,testing ? this::report : null);
                    if (motors!=null) {
                        selected=preferred;
                        Log.i(TAG,"Selected Kishi V3 Pro USB HD Haptics");
                    }
                }
            }
            if (motors==null) {
                warn("No external gamepad exposes a vibrator. Check the controller mode.",null);
                return;
            }
        }
        motors.play(strong,weak);
        if (testing && !(motors instanceof KishiHaptics)) {
            InputDevice device=inputs.getInputDevice(selected);
            if (device!=null) report(context.getString(R.string.rumble_sent,device.getName()));
        }
    }

    @SuppressWarnings("deprecation")
    private boolean select(int id) {
        InputDevice d=inputs.getInputDevice(id);
        if (!controller(d)) return false;
        if (KishiHaptics.matches(d)) {
            UsbDevice usb=KishiHaptics.find(context);
            if (usb!=null) motors=KishiHaptics.create(context,usb,testing ? this::report : null);
        }
        if (motors==null && Build.VERSION.SDK_INT>=31) {
            try { motors=Multi.output(d); }
            catch (RuntimeException unsupported) { Log.w(TAG,"Using controller vibrator fallback",unsupported); }
        }
        if (motors==null) {
            Vibrator v=d.getVibrator();
            if (v!=null && v.hasVibrator()) motors=new Single(v);
        }
        if (motors==null) return false;
        selected=id;
        Log.i(TAG,"Selected "+d.getName()+" id="+id+" via "+motors.getClass().getSimpleName());
        return true;
    }

    private static VibrationEffect pulse(Vibrator v,int strength) {
        return VibrationEffect.createOneShot(PULSE_MS,
            v.hasAmplitudeControl() ? strength : VibrationEffect.DEFAULT_AMPLITUDE);
    }

    interface Output {
        void play(int strong,int weak);
        void cancel();
        default void close() { cancel(); }
    }

    private static final class Single implements Output {
        final Vibrator motor;
        Single(Vibrator motor) { this.motor=motor; }
        public void play(int strong,int weak) { motor.vibrate(pulse(motor,Math.max(strong,weak))); }
        public void cancel() { motor.cancel(); }
    }

    @android.annotation.TargetApi(31)
    private static final class Multi implements Output {
        final VibratorManager manager;
        final int left,right;
        Multi(VibratorManager manager,int left,int right) {
            this.manager=manager; this.left=left; this.right=right;
        }
        static Output output(InputDevice d) {
            VibratorManager m=d.getVibratorManager();
            if (m==null) return null;
            int first=-1;
            for (int id:m.getVibratorIds()) {
                if (!m.getVibrator(id).hasVibrator()) continue;
                if (first>=0) return new Multi(m,first,id);
                first=id;
            }
            return first<0 ? null : new Single(m.getVibrator(first));
        }
        public void play(int strong,int weak) {
            CombinedVibration.ParallelCombination pair=CombinedVibration.startParallel();
            if (strong>0) pair.addVibrator(left,pulse(manager.getVibrator(left),strong));
            if (weak>0) pair.addVibrator(right,pulse(manager.getVibrator(right),weak));
            manager.vibrate(pair.combine());
        }
        public void cancel() { manager.cancel(); }
    }
}
