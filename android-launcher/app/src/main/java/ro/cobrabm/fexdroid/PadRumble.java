package ro.cobrabm.fexdroid;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.os.Handler;
import android.widget.Toast;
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
    private static PadRumble currentTest;
    private final File address;
    private final MessageQueue queue=Looper.getMainLooper().getQueue();
    private final byte[] packet=new byte[3]; // Detect trailing bytes as malformed.
    private LocalSocket socket;
    private int preferred=-1, selected=-1;
    private Output motors;
    private boolean running, warned;

    PadRumble(Context context) { this(context,false); }

    private PadRumble(Context context,boolean testing) {
        this.context=context.getApplicationContext();
        this.testing=testing;
        inputs=context.getSystemService(InputManager.class);
        address=new File(context.getFilesDir(),testing?"pad-test.sock":"pad-rumble.sock");
    }

    // Exercise the same datagram receiver and Android outputs without launching a game.
    public static void test(Context context) {
        stopTest();
        PadRumble test=new PadRumble(context,true);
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
        },500);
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

    void stop() {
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
        if (controller(inputs.getInputDevice(id))) {
            preferred=id;
            if (selected!=id) cancel();
            warned=false;
        }
    }

    @Override public void onInputDeviceAdded(int id) { warned=false; }
    @Override public void onInputDeviceChanged(int id) {
        if (id==selected) cancel();
        warned=false;
    }
    @Override public void onInputDeviceRemoved(int id) {
        if (id==selected || (motors instanceof KishiHaptics && selected<0)) cancel();
        if (id==preferred) preferred=-1;
        warned=false;
    }

    private void warn(String what,Exception ex) {
        if (!warned) {
            Log.w(TAG,what,ex);
            if (testing) Toast.makeText(context,R.string.rumble_unavailable,Toast.LENGTH_LONG).show();
        }
        warned=true;
    }

    void cancel() {
        if (motors!=null) {
            try { motors.close(); } catch (RuntimeException ignored) {}
        }
        motors=null;
        selected=-1;
    }

    private void play(int strong,int weak) {
        if ((strong|weak)==0) {
            if (motors!=null) motors.cancel();
            return;
        }
        if (motors==null) {
            if (warned) return;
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
                        if (testing) Toast.makeText(context,R.string.rumble_usb_grant,Toast.LENGTH_LONG).show();
                        return;
                    }
                    motors=KishiHaptics.create(context,testing);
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
            if (device!=null) Toast.makeText(context,
                context.getString(R.string.rumble_sent,device.getName()),Toast.LENGTH_LONG).show();
        }
    }

    @SuppressWarnings("deprecation")
    private boolean select(int id) {
        InputDevice d=inputs.getInputDevice(id);
        if (!controller(d)) return false;
        if (Build.VERSION.SDK_INT>=31) motors=Multi.output(d);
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
