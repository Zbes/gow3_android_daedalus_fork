package ro.cobrabm.fexdroid;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbRequest;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import java.util.function.Consumer;
import java.io.IOException;
import java.nio.ByteBuffer;
import com.gow3.android.R;

/** Optional Android USB Host output for the V3 Pro's separate HID haptics interface.
 * No changes to the button/stick driver, controller mode or Nexus settings. */
final class KishiHaptics implements PadRumble.Output {
    private static final int VID=0x1532, PID=0x0724;
    // Process total, not a motor-energy estimate. Count only nonzero
    // in-game writes followed by a successful response on this interface.
    private static final java.util.concurrent.atomic.AtomicLong reports =
            new java.util.concurrent.atomic.AtomicLong();

    // Called by the background battery sampler only. No serials, USB open,
    // permission request, polling loop or additional traffic to the pad.
    static String powerTag(Context context) {
        String visible="unknown";
        try {
            UsbManager manager=context.getSystemService(UsbManager.class);
            if (manager!=null) visible=findDevice(manager)==null ? "0" : "1";
        } catch (RuntimeException ignored) {}
        return " kishiUsb="+visible+" kishiReports="+reports.get();
    }

    private final Context context;
    private final UsbManager usb;
    private final UsbDevice device;
    private final UsbInterface haptics;
    private final UsbEndpoint out,in;
    private final Consumer<String> testResult;
    private int missed;
    private final HandlerThread thread=new HandlerThread("Kishi haptics");
    private final Handler worker;
    private final KishiFrame frame=new KishiFrame();
    private final ByteBuffer tx=ByteBuffer.allocateDirect(20), rx=ByteBuffer.allocateDirect(64);
    private final Runnable tick=this::send;
    private UsbDeviceConnection link;
    private UsbRequest writer,reader;
    private boolean playing,confirmed;
    private volatile boolean closed;
    private volatile long until;
    private volatile int effect;

    static boolean matches(InputDevice dev) {
        return dev.getVendorId()==VID && dev.getProductId()==PID;
    }

    static UsbDevice find(Context context) {
        UsbManager manager=context.getSystemService(UsbManager.class);
        return manager==null ? null : findDevice(manager);
    }

    private static UsbDevice findDevice(UsbManager manager) {
        for (UsbDevice dev:manager.getDeviceList().values()) {
            if (dev.getVendorId()==VID && dev.getProductId()==PID) return dev;
        }
        return null;
    }

    // Only request this model. The system dialog owns the grant, and every
    // future open checks UsbManager.hasPermission again, including after replug.
    static boolean request(Context context,UsbDevice dev) {
        UsbManager manager=context.getSystemService(UsbManager.class);
        if (manager==null || dev==null || manager.hasPermission(dev)) return false;
        Intent result=new Intent(context.getPackageName()+".KISHI_USB").setPackage(context.getPackageName());
        manager.requestPermission(dev,PendingIntent.getBroadcast(context,dev.getDeviceId(),result,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return true;
    }

    boolean unavailable() { return closed; }

    static KishiHaptics create(Context context,UsbDevice dev,Consumer<String> testResult) {
        UsbManager manager=context.getSystemService(UsbManager.class);
        if (dev==null || !manager.hasPermission(dev)) return null;
        for (int i=0;i<dev.getInterfaceCount();i++) {
            UsbInterface face=dev.getInterface(i);
            if (face.getId()!=4 || face.getInterfaceClass()!=UsbConstants.USB_CLASS_HID) continue;
            UsbEndpoint out=null,in=null;
            for (int j=0;j<face.getEndpointCount();j++) {
                UsbEndpoint ep=face.getEndpoint(j);
                if (ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_INT) continue;
                if (ep.getAddress()==0x04 && ep.getMaxPacketSize()>=20) out=ep;
                if (ep.getAddress()==0x84) in=ep;
            }
            if (out!=null && in!=null)
                return new KishiHaptics(context,manager,dev,face,out,in,testResult);
        }
        return null;
    }

    private KishiHaptics(Context c,UsbManager u,UsbDevice d,UsbInterface f,
            UsbEndpoint output,UsbEndpoint input,Consumer<String> test) {
        context=c; usb=u; device=d; haptics=f; out=output; in=input; testResult=test;
        thread.start();
        worker=new Handler(thread.getLooper());
    }

    public void play(int strong,int weak) {
        if (closed) return;
        effect=(strong<<8)|weak;
        until=SystemClock.uptimeMillis()+300;
        if (!worker.hasCallbacks(tick)) worker.post(tick);
    }

    public void cancel() {
        until=0;
        if (!closed) {
            worker.removeCallbacks(tick);
            worker.post(tick);
        }
    }

    public void close() {
        if (closed) return;
        closed=true;
        until=0;
        worker.removeCallbacks(tick);
        worker.post(this::release);
    }

    private void connect() throws IOException {
        link=usb.openDevice(device);
        if (link==null || !link.claimInterface(haptics,true))
            throw new IOException("Haptics interface unavailable");
        writer=new UsbRequest();
        reader=new UsbRequest();
        if (!writer.initialize(link,out) || !reader.initialize(link,in))
            throw new IOException("Haptics endpoints unavailable");
    }

    private void transfer(UsbRequest request,ByteBuffer buffer) throws Exception {
        if (!request.queue(buffer)) throw new IOException("USB queue rejected");
        if (link.requestWait(80)!=request || buffer.position()==0)
            throw new IOException("No USB completion");
    }

    private void send() {
        if (closed) return;
        long now=SystemClock.uptimeMillis();
        boolean active=now<until;
        if (!active && !playing) return; // no idle traffic
        try {
            if (link==null) connect();
            if (closed) return;
            int value=active && SystemClock.uptimeMillis()<until ? effect : 0;
            tx.clear();
            tx.put(frame.encode(value>>>8,value&255));
            tx.flip();
            transfer(writer,tx);
            if (tx.hasRemaining()) throw new IOException("Short haptics write");
            rx.clear();
            transfer(reader,rx);
            missed=0;
            if (value!=0 && testResult==null) reports.incrementAndGet();
            if (!confirmed && value!=0) {
                confirmed=true;
                Log.i("PadRumble","Kishi V3 Pro acknowledged HD Haptics report");
                if (testResult!=null) status(R.string.rumble_usb_ok);
            }
            playing=value!=0;
            if (playing && !closed && !worker.hasCallbacks(tick))
                worker.postAtTime(tick,now+KishiFrame.MS);
        } catch (Exception e) {
            // A timed-out request can still be outstanding. Never reuse its
            // buffer until the old USB session has been released.
            if (e instanceof java.util.concurrent.TimeoutException && !closed && ++missed<=2) {
                disconnect();
                if (SystemClock.uptimeMillis()<until) worker.postDelayed(tick,KishiFrame.MS);
                return;
            }
            Log.w("PadRumble","Kishi USB haptics unavailable",e);
            if (testResult!=null) status(R.string.rumble_usb_error);
            close();
        }
    }

    private void status(int res) {
        new Handler(context.getMainLooper()).post(() -> testResult.accept("Kishi HID · "+context.getString(res)));
    }
    private void disconnect() {
        if (writer!=null) { writer.cancel(); writer.close(); }
        if (reader!=null) { reader.cancel(); reader.close(); }
        if (link!=null) { link.releaseInterface(haptics); link.close(); }
        link=null;
        reader=writer=null;
        playing=false;
    }
    private void release() {
        disconnect();
        thread.quitSafely();
    }
}
