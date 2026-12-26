package ro.cobrabm.fexdroid;

import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

/** Android gamepad events -> gow3port's atomic pad-state file, without /dev/input permissions. */
final class PadBridge {
    private final File state;
    final PadPage page;
    static final int WIRED=-2;
    private int source=-1;
    private int physicalMask, virtualMask, hatMask;
    private final Set<String> hats=new LinkedHashSet<>();
    private android.content.Context profileContext;
    private android.content.SharedPreferences preferences;
    private PadLayout layout=PadLayout.DEFAULT;

    void useProfiles(android.content.Context context) {
        profileContext=context.getApplicationContext();
        preferences=context.getSharedPreferences("gow3",android.content.Context.MODE_PRIVATE);
        profileId=-1;
    }
    int source() { return source; }
    private boolean swapFaceButtons;
    // The drawer resets pressed buttons but must remember whose layout is being edited.
    private int profileId=-1;
    private java.util.function.IntPredicate profileSwap;
    void setProfileReader(java.util.function.IntPredicate reader) { profileSwap=reader; }
    int profileId() { return profileId; }
    boolean swapped() { return swapFaceButtons; }
    void selectProfile(int id) {
        if (id==profileId) return;
        profileId=id;
        if (profileContext!=null) {
            PadProfiles.Device device=PadProfiles.find(profileContext,id);
            layout=device==null ? PadLayout.DEFAULT : device.layout(preferences);
            swapFaceButtons=device!=null && device.swapped(preferences);
        } else {
            swapFaceButtons=profileSwap!=null && profileSwap.test(id);
        }
    }
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> keys = new LinkedHashSet<>();
    private final Set<String> virtualKeys = new LinkedHashSet<>();
    private int lx=128, ly=128, rx=128, ry=128, l2, r2, hatX, hatY;
    private int virtualLx=128, virtualLy=128, virtualRx=128, virtualRy=128, virtualL2, virtualR2;
    private boolean virtualLeftActive, virtualRightActive;
    private boolean queued;
    private int wiredButtons=-1;
    private void publishAxes() {
        if (page!=null && page.ready()) { write(); return; }
        if (!queued) {
            queued=true;
            handler.postDelayed(() -> { queued=false; write(); },8);
        }
    }
    private String published;

    PadBridge(File state) { this(state,null); }

    PadBridge(File state,File shared) {
        this.state=state;
        PadPage mapping=null;
        if (shared!=null) {
            try { mapping=new PadPage(shared); }
            catch (java.io.IOException | RuntimeException | LinkageError error) {
                android.util.Log.e("God of War III","Using text controller fallback",error);
            }
        }
        page=mapping;
        reset();
    }

    // Changing pads drops the old physical buttons without cancelling touch input.
    void releasePhysical() {
        source=-1; wiredButtons=-1;
        keys.clear(); hats.clear(); physicalMask=hatMask=0;
        lx=ly=rx=ry=128; l2=r2=hatX=hatY=0;
    }
    void disconnected(int id) {
        if (id==WIRED) { lastUsbButtons=0; drainUsb=false; }
        else {
            drainJoysticks.remove(id);
            drainKeys.removeIf(key -> (int)(key>>32)==id);
        }
        if (source==id) { releasePhysical(); write(); }
        if (profileId==id) { profileId=-1; swapFaceButtons=false; layout=PadLayout.DEFAULT; }
    }
    private void switchTo(int id) {
        if (source==id) return;
        releasePhysical();
        // The USB input service can reopen a different device after a pause.
        if(id==WIRED && profileContext!=null) profileId=-1;
        selectProfile(id);
        source=id;
    }

    void setSwapFaceButtons(boolean enabled) { reset(); swapFaceButtons=enabled; }

    // Android has already applied the device's .kl map. Only fall back to Linux
    // button numbers for an unmapped controller event, never override a known key.
    static int buttonCode(KeyEvent e) {
        int code=e.getKeyCode();
        if (code!=KeyEvent.KEYCODE_UNKNOWN ||
            !(e.isFromSource(InputDevice.SOURCE_GAMEPAD) || e.isFromSource(InputDevice.SOURCE_JOYSTICK)))
            return code;
        switch (e.getScanCode()) {
            case 304: return KeyEvent.KEYCODE_BUTTON_A;
            case 305: return KeyEvent.KEYCODE_BUTTON_B;
            case 307: return KeyEvent.KEYCODE_BUTTON_X;
            case 308: return KeyEvent.KEYCODE_BUTTON_Y;
            case 310: return KeyEvent.KEYCODE_BUTTON_L1;
            case 311: return KeyEvent.KEYCODE_BUTTON_R1;
            case 312: return KeyEvent.KEYCODE_BUTTON_L2;
            case 313: return KeyEvent.KEYCODE_BUTTON_R2;
            case 314: return KeyEvent.KEYCODE_BUTTON_SELECT;
            case 315: return KeyEvent.KEYCODE_BUTTON_START;
            case 317: return KeyEvent.KEYCODE_BUTTON_THUMBL;
            case 318: return KeyEvent.KEYCODE_BUTTON_THUMBR;
            default: return code;
        }
    }

    private String name(KeyEvent e) { return name(buttonCode(e)); }

    // SDL3 Gamepad positions: A/B/X/Y are SOUTH/EAST/WEST/NORTH.
    private String name(int code) { return layout.map(defaultName(code)); }

    private String defaultName(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_BUTTON_A: return "cross";
            case KeyEvent.KEYCODE_BUTTON_B: return "circle";
            case KeyEvent.KEYCODE_BUTTON_X: return swapFaceButtons ? "triangle" : "square";
            case KeyEvent.KEYCODE_BUTTON_Y: return swapFaceButtons ? "square" : "triangle";
            case KeyEvent.KEYCODE_BUTTON_L1: return "l1";
            case KeyEvent.KEYCODE_BUTTON_R1: return "r1";
            case KeyEvent.KEYCODE_BUTTON_L2: return "l2";
            case KeyEvent.KEYCODE_BUTTON_R2: return "r2";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "l3";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "r3";
            case KeyEvent.KEYCODE_BUTTON_START: return "options";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "touchpad";
            case KeyEvent.KEYCODE_DPAD_UP: return "up";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "down";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "left";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "right";
            default: return null;
        }
    }

    // Key and motion dispatch and UsbXbox.InputQueue all run on the main looper.
    // Keep the resume barrier independent of pad resets, including those caused
    // by a USB reopen or save picker changes. Never publish the wake-up press.
    private Runnable resumeGate;
    private long resumeCutoff=-1;
    private int lastUsbButtons;
    private boolean drainUsb;
    private final Set<Long> drainKeys=new LinkedHashSet<>();
    private final Set<Integer> drainJoysticks=new LinkedHashSet<>();

    void setResumeGate(Runnable onCross) {
        if (resumeGate==null && onCross==null) return;
        resumeGate=onCross;
        resumeCutoff=android.os.SystemClock.uptimeMillis();
        if (onCross!=null) {
            if (lastUsbButtons!=0) drainUsb=true;
            reset();
        }
    }

    // Dispatch here before the drawer or save picker. downTime rejects an old
    // press even if its DOWN was queued before suspension. Also match releases
    // by device/button for controllers that reset timestamps on UP.
    boolean consumeResumeKey(KeyEvent e) {
        long time=e.getDownTime();
        boolean old=time>0 && time<=resumeCutoff;
        if (resumeGate==null && !old && drainKeys.isEmpty()) return false;
        int code=buttonCode(e);
        if (defaultName(code)==null && code!=KeyEvent.KEYCODE_BUTTON_MODE &&
                code!=KeyEvent.KEYCODE_BACK && !e.isFromSource(InputDevice.SOURCE_GAMEPAD) &&
                !e.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false;
        long key=((long)e.getDeviceId()<<32) | (code & 0xffffffffL);
        if (e.getAction()==KeyEvent.ACTION_UP)
            return drainKeys.remove(key) || resumeGate!=null || old;
        boolean fresh=e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0 && !old;
        if (resumeGate==null && !old) {
            if (fresh) drainKeys.remove(key); // UP may have been lost while unfocused
            return drainKeys.contains(key);
        }
        if (e.getAction()==KeyEvent.ACTION_DOWN) drainKeys.add(key);
        if (resumeGate!=null && fresh && !e.isCanceled()) {
            selectProfile(e.getDeviceId());
            if (code==KeyEvent.KEYCODE_BUTTON_A || "cross".equals(name(code))) resumeGate.run();
        }
        return true;
    }

    boolean consumeResumeMotion(MotionEvent e) {
        if (resumeGate==null && drainJoysticks.isEmpty()) return false;
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false;
        int id=e.getDeviceId();
        boolean held=drainJoysticks.contains(id);
        if (resumeGate==null && !held) return false;
        int x=Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_X));
        int y=Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_Y));
        if (x==0 && y==0 && Math.abs(e.getAxisValue(MotionEvent.AXIS_X))<0.18f &&
                Math.abs(e.getAxisValue(MotionEvent.AXIS_Y))<0.18f &&
                Math.abs(e.getAxisValue(MotionEvent.AXIS_Z))<0.18f &&
                Math.abs(e.getAxisValue(MotionEvent.AXIS_RZ))<0.18f &&
                e.getAxisValue(MotionEvent.AXIS_LTRIGGER)<0.12f &&
                e.getAxisValue(MotionEvent.AXIS_RTRIGGER)<0.12f &&
                e.getAxisValue(MotionEvent.AXIS_BRAKE)<0.12f &&
                e.getAxisValue(MotionEvent.AXIS_GAS)<0.12f) drainJoysticks.remove(id);
        else drainJoysticks.add(id);
        if (!held && resumeGate!=null && (x!=0 || y!=0)) {
            selectProfile(id);
            if ((x!=0 && "cross".equals(layout.map(x<0 ? "left" : "right"))) ||
                (y!=0 && "cross".equals(layout.map(y<0 ? "up" : "down")))) resumeGate.run();
        }
        return true;
    }

    // A newly claimed link may report buttons held while Android was asleep.
    // Its first snapshot establishes a baseline without confirming the prompt.
    void wiredOpening() {
        if (resumeGate!=null) {
            lastUsbButtons=-1;
            drainUsb=true;
            if (profileId==WIRED) profileId=-1;
        }
    }

    // Normalized XInput masks in PadLayout.BUTTONS order.
    private static final int[] USB_MASKS={0x1000,0x2000,0x4000,0x8000,
        0x100,0x200,0x40,0x80,0x10,0x20,1,2,4,8};

    private boolean wiredCross(int pressed) {
        if ((pressed&0x1000)!=0) return true;
        for (int i=0;i<USB_MASKS.length;i++) {
            if ((pressed&USB_MASKS[i])==0) continue;
            int slot=swapFaceButtons && (i==PadLayout.WEST || i==PadLayout.NORTH) ? i^1 : i;
            if (layout.target(slot)==0) return true;
        }
        return false;
    }

    boolean key(KeyEvent e) {
        if (consumeResumeKey(e)) return true;
        int code=buttonCode(e);
        if (defaultName(code)==null) return false;
        if (e.getAction()==KeyEvent.ACTION_DOWN) {
            switchTo(e.getDeviceId());
            String name=name(code);
            if (!keys.add(name)) return true;
        } else if (e.getAction()==KeyEvent.ACTION_UP) {
            if (source!=e.getDeviceId() || !keys.remove(name(code))) return true;
        } else return true;
        if (page!=null) physicalMask=PadPage.mask(keys);
        write();
        return true;
    }

    boolean motion(MotionEvent e) {
        if (consumeResumeMotion(e)) return true;
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false;
        int x=stick(e.getAxisValue(MotionEvent.AXIS_X)), y=stick(e.getAxisValue(MotionEvent.AXIS_Y));
        int z=stick(e.getAxisValue(MotionEvent.AXIS_Z)), rz=stick(e.getAxisValue(MotionEvent.AXIS_RZ));
        int left=trigger(Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER),e.getAxisValue(MotionEvent.AXIS_BRAKE)));
        int right=trigger(Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER),e.getAxisValue(MotionEvent.AXIS_GAS)));
        int hx=Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_X)), hy=Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_Y));
        if (source!=e.getDeviceId() && x==128 && y==128 && z==128 && rz==128
                && left<=8 && right<=8 && hx==0 && hy==0) return true;
        switchTo(e.getDeviceId());
        if (lx==x && ly==y && rx==z && ry==rz && l2==left && r2==right && hatX==hx && hatY==hy) return true;
        boolean edge=hx!=hatX || hy!=hatY || (left>30)!=(l2>30) || (right>30)!=(r2>30);
        lx=x; ly=y; rx=z; ry=rz; l2=left; r2=right; setHat(hx,hy);
        if (edge) write(); else publishAxes();
        return true;
    }

    // Keep HAT and KeyEvent state separate. Some Android drivers emit both.
    private void setHat(int x,int y) {
        if(hatX==x && hatY==y) return;
        hatX=x; hatY=y; hats.clear();
        if(x!=0) hats.add(layout.map(x<0 ? "left" : "right"));
        if(y!=0) hats.add(layout.map(y<0 ? "up" : "down"));
        if(page!=null) hatMask=PadPage.mask(hats);
    }

    private static int stick(float v) { return Math.abs(v)<0.06f ? 128 : Math.max(0,Math.min(255,Math.round((v+1)*127.5f))); }
    private static int trigger(float v) { return Math.max(0,Math.min(255,Math.round(v*255))); }

    // This method and Android key/motion events run on the main looper.
    void wired(int[] s) {
        int b=s[0];
        int pressed=b & ~lastUsbButtons;
        lastUsbButtons=b;
        if (resumeGate!=null || drainUsb) {
            drainUsb=b!=0 || Math.abs(s[1]-128)>22 || Math.abs(s[2]-128)>22 ||
                Math.abs(s[3]-128)>22 || Math.abs(s[4]-128)>22 || s[5]>30 || s[6]>30;
            if (resumeGate!=null && pressed!=0) {
                selectProfile(WIRED);
                if (wiredCross(pressed)) resumeGate.run();
            }
            return;
        }
        if (source!=WIRED && b==0 && s[1]==128 && s[2]==128 && s[3]==128 &&
                s[4]==128 && s[5]<=8 && s[6]<=8) return;
        switchTo(WIRED);
        boolean immediate=b!=wiredButtons || (l2==0)!=(s[5]==0) || (r2==0)!=(s[6]==0)
            || (l2>30)!=(s[5]>30) || (r2>30)!=(s[6]>30);
        wiredButtons=b;
        lx=s[1]; ly=s[2]; rx=s[3]; ry=s[4]; l2=s[5]; r2=s[6];
        if (!immediate) { publishAxes(); return; }
        keys.clear();
        if ((b&0x10)!=0) keys.add(layout.map("options"));
        if ((b&0x20)!=0) keys.add(layout.map("touchpad"));
        if ((b&0x40)!=0) keys.add(layout.map("l3"));
        if ((b&0x80)!=0) keys.add(layout.map("r3"));
        if ((b&0x100)!=0) keys.add(layout.map("l1"));
        if ((b&0x200)!=0) keys.add(layout.map("r1"));
        if ((b&0x1000)!=0) keys.add(name(KeyEvent.KEYCODE_BUTTON_A));
        if ((b&0x2000)!=0) keys.add(name(KeyEvent.KEYCODE_BUTTON_B));
        if ((b&0x4000)!=0) keys.add(name(KeyEvent.KEYCODE_BUTTON_X));
        if ((b&0x8000)!=0) keys.add(name(KeyEvent.KEYCODE_BUTTON_Y));
        if (page!=null) physicalMask=PadPage.mask(keys);
        setHat(((b>>3)&1)-((b>>2)&1),((b>>1)&1)-(b&1));
        write();
    }

    void virtual(Set<String> buttons, int leftX, int leftY, int rightX, int rightY,
                 boolean leftActive, boolean rightActive, int leftTrigger, int rightTrigger) {
        if (resumeGate!=null) return;
        if (!virtualKeys.equals(buttons)) {
            virtualKeys.clear(); virtualKeys.addAll(buttons);
            if (page!=null) virtualMask=PadPage.mask(virtualKeys);
        }
        virtualLx=leftX; virtualLy=leftY; virtualRx=rightX; virtualRy=rightY;
        virtualLeftActive=leftActive; virtualRightActive=rightActive;
        virtualL2=leftTrigger; virtualR2=rightTrigger;
        write();
    }

    void reset() {
        releasePhysical();
        virtualMask=0;
        virtualKeys.clear(); virtualLx=virtualLy=virtualRx=virtualRy=128;
        virtualL2=virtualR2=0; virtualLeftActive=virtualRightActive=false;
        write();
    }

    private java.util.function.IntConsumer picker;
    // Keep the current buttons until their release events arrive. Otherwise the
    // button used to open the list can confirm an overwrite on the first report.
    int saveButtons() {
        int b=0, y=virtualLeftActive ? virtualLy : ly;
        if (hats.contains("up") || y<52 || keys.contains("up") || virtualKeys.contains("up")) b|=1;
        if (hats.contains("down") || y>204 || keys.contains("down") || virtualKeys.contains("down")) b|=2;
        if (hats.contains("cross") || keys.contains("cross") || virtualKeys.contains("cross")) b|=4;
        if (hats.contains("circle") || keys.contains("circle") || virtualKeys.contains("circle")) b|=8;
        return b;
    }

    void setSavePicker(java.util.function.IntConsumer listener) {
        picker=listener;
        if (listener==null) { reset(); return; }
        if (page!=null) {
            page.publish(0,128,128,128,128,0,0);
            if (page.ready()) { published=null; return; }
        }
        publishText("lx=128 ly=128 rx=128 ry=128 l2=0 r2=0\n");
    }

    private void write() {
        if (picker!=null) { picker.accept(saveButtons()); return; }
        int leftTrigger=Math.max(l2,virtualL2), rightTrigger=Math.max(r2,virtualR2);
        if (page!=null) {
            int mask=physicalMask | virtualMask | hatMask;
            page.publish(mask,virtualLeftActive ? virtualLx : lx,virtualLeftActive ? virtualLy : ly,
                virtualRightActive ? virtualRx : rx,virtualRightActive ? virtualRy : ry,leftTrigger,rightTrigger);
            if (page.ready()) { published=null; return; }
        }
        StringBuilder text=new StringBuilder(96);
        Set<String> all=new LinkedHashSet<>(keys); all.addAll(virtualKeys); all.addAll(hats);
        for (String key:all) {
            if ((key.equals("l2") && leftTrigger>0) || (key.equals("r2") && rightTrigger>0)) continue;
            text.append(key).append(' ');
        }
        text.append("lx=").append(virtualLeftActive ? virtualLx : lx)
            .append(" ly=").append(virtualLeftActive ? virtualLy : ly)
            .append(" rx=").append(virtualRightActive ? virtualRx : rx)
            .append(" ry=").append(virtualRightActive ? virtualRy : ry)
            .append(" l2=").append(leftTrigger).append(" r2=").append(rightTrigger).append('\n');
        publishText(text.toString());
    }

    private void publishText(String next) {
        // Unchanged stick noise and held controls need no new inode or native reparse.
        if (next.equals(published) && state.isFile()) return;
        File temp=new File(state.getPath()+".tmp");
        try {
            state.getParentFile().mkdirs();
            try (FileOutputStream out=new FileOutputStream(temp)) {
                out.write(next.getBytes(StandardCharsets.US_ASCII));
            }
            if (!temp.renameTo(state)) throw new java.io.IOException("Cannot publish controller state");
            published=next;
        } catch (java.io.IOException ex) { android.util.Log.e("God of War III", "Controller bridge",ex); }
    }
}
