package ro.cobrabm.fexdroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.usb.UsbManager;
import android.view.InputDevice;

/** Android device IDs and USB bus addresses are temporary. Persist by descriptor or
 * USB protocol/VID/PID. The USB transport accepts a single matching interface. */
public final class PadProfiles {
    private static final String LEGACY_USB="sdl_swap.usb_xinput";
    static final class Device {
        final String key, label;
        final boolean usb;
        Device(String key,String label,boolean usb) {
            this.key=key;
            this.label=label;
            this.usb=usb;
        }
        String swapKey() { return "sdl_swap."+key; }
        String layoutKey() { return "sdl_layout.v1."+key; }
        boolean swapped(SharedPreferences prefs) {
            return prefs.getBoolean(swapKey(),usb && prefs.getBoolean(LEGACY_USB,false));
        }
        PadLayout layout(SharedPreferences prefs) {
            return PadLayout.decode(prefs.getString(layoutKey(),null));
        }
        void save(SharedPreferences prefs,PadLayout current) {
            // Store the effective layout in a single edit, including any old drawer swap.
            prefs.edit().putString(layoutKey(),current.encode()).putBoolean(swapKey(),false).apply();
        }
    }

    static Device find(Context context,int id) {
        if(id==PadBridge.WIRED) {
            try {
                UsbXbox.Port p=UsbXbox.find(context.getSystemService(UsbManager.class));
                if(p!=null) return new Device("usb."+p.type+"."+p.device.getVendorId()+"."+
                    p.device.getProductId(),p.label(),true);
            } catch (RuntimeException unavailable) { /* USB detached during enumeration */ }
            return null;
        }
        InputDevice d=id<0 ? null : InputDevice.getDevice(id);
        if(d==null || d.isVirtual()) return null;
        String descriptor=d.getDescriptor();
        if(descriptor==null || descriptor.isEmpty()) return null;
        return new Device("android."+descriptor,d.getName(),false);
    }

    static String swapKey(Context context,int id) {
        Device device=find(context,id);
        return device==null ? null : device.swapKey();
    }

    private PadProfiles() {}
}
