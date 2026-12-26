package ro.cobrabm.fexdroid;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.*;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import com.gow3.android.R;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;

/** Optional foreground-only wired XInput driver. On these devices the motors
 * share an interface with input, so claiming output alone loses all controls. */
final class UsbXbox implements PadRumble.Output {
    static final String PREF="usb_xinput";
    static final class Port {
        final UsbDevice device;
        final UsbInterface face;
        final UsbEndpoint input,output;
        final int type;
        Port(UsbDevice d,UsbInterface f,UsbEndpoint i,UsbEndpoint o,int t) {
            device=d; face=f; input=i; output=o; type=t;
        }
        String label() {
            return String.format(Locale.ROOT,"USB %s · %04X:%04X",
                type==WiredXbox.X360 ? "XInput 360" : "Xbox GIP",device.getVendorId(),device.getProductId());
        }
    }

    // Match the wired interface, not an assumed Kishi PID in XInput mode.
    // Multiple wired controllers are ambiguous. Never claim HID, audio or chat.
    static Port find(UsbManager usb) {
        if (usb==null) return null;
        Port match=null;
        for (UsbDevice d:usb.getDeviceList().values()) {
            for (int k=0;k<d.getInterfaceCount();k++) {
                UsbInterface f=d.getInterface(k);
                if (f.getId()!=0 || f.getAlternateSetting()!=0) continue;
                int t=WiredXbox.protocol(f.getInterfaceClass(),f.getInterfaceSubclass(),f.getInterfaceProtocol());
                if (t==WiredXbox.OTHER) continue;
                UsbEndpoint in=null,out=null;
                for (int e=0;e<f.getEndpointCount();e++) {
                    UsbEndpoint ep=f.getEndpoint(e);
                    if (ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_INT) continue;
                    if (ep.getDirection()==UsbConstants.USB_DIR_IN) in=ep; else out=ep;
                }
                if (in==null || out==null || in.getMaxPacketSize()<(t==WiredXbox.X360?20:18)
                    || out.getMaxPacketSize()<(t==WiredXbox.X360?8:13)) continue;
                if (match!=null) return null;
                match=new Port(d,f,in,out,t);
            }
        }
        return match;
    }

    static void ask(Context c,UsbManager usb,Port p) {
        Intent result=new Intent(c.getPackageName()+".XINPUT_USB").setPackage(c.getPackageName());
        usb.requestPermission(p.device,PendingIntent.getBroadcast(c,p.device.getDeviceId(),result,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    final Port port;
    private final UsbManager usb;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final HandlerThread writer=new HandlerThread("USB gamepad output");
    private final Handler tx;
    private final WiredXbox.TimedInput input;
    private final Consumer<Integer> status;
    private final WiredXbox.InputQueue pending;
    private volatile boolean closed;
    private volatile int level;
    private volatile long expiry;
    private UsbDeviceConnection link;
    private Thread reader;
    private int sequence, last, failures;
    private boolean claimed, sent;
    private final Runnable flush=this::write;
    private final Runnable expire=this::write;

    UsbXbox(UsbManager manager,Port p,WiredXbox.TimedInput sink,Runnable guide,Consumer<Integer> result) {
        usb=manager; port=p; input=sink; status=result;
        pending=new WiredXbox.InputQueue((state,received) -> {
            if (closed) return;
            if (state!=null) input.accept(state,received);
            else if (guide!=null) guide.run();
        }, ui::post);
        writer.start(); tx=new Handler(writer.getLooper());
        tx.post(this::open);
    }

    private void open() {
        if (closed) return;
        try {
            link=usb.openDevice(port.device);
            if (link==null || !(claimed=link.claimInterface(port.face,true))) {
                failed(R.string.xinput_busy); return;
            }
            if (port.type==WiredXbox.GIP && !send(new byte[]{5,32,(byte)sequence++,1,0})) {
                failed(R.string.xinput_write_failed); return;
            }
            if (input!=null && !closed) {
                reader=new Thread(this::read,"USB gamepad input");
                reader.start();
            }
        } catch (RuntimeException e) { failed(R.string.xinput_busy); }
    }

    private void read() {
        byte[] buf=new byte[Math.max(64,port.input.getMaxPacketSize())];
        int[] current=new int[7], previous=new int[7];
        boolean guide=false,first=true;
        int immediateErrors=0;
        try {
            while (!closed) {
                long start=SystemClock.uptimeMillis();
                int n=link.bulkTransfer(port.input,buf,buf.length,100);
                long received=SystemClock.uptimeMillis(); // Before decoding or waiting on the UI queue.
                if (closed) return;
                if (n<=0) {
                    if (received-start<20) {
                        if (++immediateErrors>=5) { failed(R.string.xinput_input_failed); return; }
                        SystemClock.sleep(20);
                    } else immediateErrors=0; // normal read timeout
                    continue;
                }
                immediateErrors=0;
                if (port.type==WiredXbox.GIP && n>=6 && buf[0]==7) {
                    if (buf[1]==0x30) {
                        byte seq=buf[2];
                        tx.post(() -> { if (!closed) send(new byte[]{1,32,seq,9,0,7,32,2,0,0,0,0,0}); });
                    }
                    boolean down=(buf[4]&1)!=0;
                    if (guide && !down) postMenu();
                    guide=down;
                    continue;
                }
                if (!WiredXbox.decode(port.type,buf,n,current)) continue;
                if (!first && Arrays.equals(previous,current)) continue;
                if (port.type==WiredXbox.X360 && (previous[0]&1024)!=0 && (current[0]&1024)==0) postMenu();
                first=false;
                System.arraycopy(current,0,previous,0,7);
                pending.offer(current,received);
            }
        } catch (RuntimeException e) { if (!closed) failed(R.string.xinput_input_failed); }
    }
    private void postMenu() { pending.offer(null); }

    public void play(int strong,int weak) {
        if (closed) return;
        level=(strong<<8)|weak;
        expiry=SystemClock.uptimeMillis()+300;
        if (!tx.hasCallbacks(flush)) tx.post(flush);
    }
    public void cancel() {
        expiry=0;
        if (!closed) tx.post(flush);
    }
    private boolean send(byte[] packet) {
        return link.bulkTransfer(port.output,packet,packet.length,60)==packet.length;
    }
    private void write() {
        if (!claimed || closed) return;
        tx.removeCallbacks(expire);
        long end=expiry;
        int value=SystemClock.uptimeMillis()<end ? level : 0;
        try {
            if (value!=last || (port.type==WiredXbox.GIP && value!=0)) {
                if (!send(WiredXbox.motors(port.type,sequence++,value>>>8,value&255))) {
                    if (++failures>=3) { failed(R.string.xinput_write_failed); return; }
                    tx.postDelayed(expire,30);
                    return;
                }
                failures=0;
                last=value;
                if (value!=0 && !sent) {
                    sent=true;
                    ui.post(() -> { if (!closed) status.accept(R.string.xinput_sent); });
                }
            }
            if (value!=0) tx.postAtTime(expire,end);
        } catch (RuntimeException e) { failed(R.string.xinput_write_failed); }
    }

    private void failed(int message) {
        if (closed) return;
        Log.w("PadRumble","USB XInput unavailable on "+port.label());
        ui.post(() -> status.accept(message));
        close();
    }
    public synchronized void close() {
        if (closed) return;
        closed=true;
        pending.stop();
        tx.removeCallbacksAndMessages(null);
        tx.post(() -> {
            try {
                if (claimed) send(WiredXbox.motors(port.type,sequence++,0,0));
            } catch (RuntimeException ignored) {}
            if (reader!=null) {
                try { reader.join(150); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            if (link!=null) {
                try { if (claimed) link.releaseInterface(port.face); } catch (RuntimeException ignored) {}
                link.close();
            }
            writer.quitSafely();
        });
    }
}
