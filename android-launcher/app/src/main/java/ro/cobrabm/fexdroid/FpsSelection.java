package ro.cobrabm.fexdroid;

import java.util.LinkedHashMap;
import java.util.Map;

/** fps_limit is the only user choice. Engine and presentation are derived. */
public final class FpsSelection {
    public static String selected(String limit,String legacyEngine) {
        String value="0".equals(limit)?legacyEngine:limit;
        return value!=null && value.matches("30|60|120|240")?value:"60";
    }
    public static String selected(Map<String,String> values) {
        return selected(values.get("fps_limit"),values.get("engine_fps"));
    }
    public static Map<String,String> settings(String value) {
        String target=selected(value,null);
        Map<String,String> result=new LinkedHashMap<>();
        result.put("fps_limit",target);
        result.put("engine_fps","30".equals(target)?"60":target);
        result.put("vsync","0");
        return result;
    }
    // Only accept the exact regional validation error emitted by android_fps.timing.
    static int rejected(String line) {
        if (line==null || !line.contains("FPS: requested ")) return 0;
        for (int rate:new int[]{120,240}) {
            String reason="FPS: requested "+rate+" FPS but the regional "+rate+" FPS patch was not validated";
            if (line.startsWith(reason) || line.startsWith("ValueError: "+reason)) return rate;
        }
        return 0;
    }

    // This is a display hint only. It must never change game timing or enable a patch.
    static int outputTarget(int source,int multiplier) {
        if (source!=30 && source!=60 && source!=120 && source!=240) source=60;
        return multiplier>=2 && multiplier<=4 ? Math.min(240,source*multiplier) : source;
    }

    // LSFG 4 waits for both copy and generation on the host. Let the next
    // game frame start during these waits on high refresh displays. The
    // presenter still owns all fences. Never remove the queue bound.
    static int queuedFrames(int source,int multiplier,float maxHz,boolean lsfg4) {
        return lsfg4 && source==60 && (multiplier==2 || multiplier==0) && maxHz>=119f ? 2 : 1;
    }

    private FpsSelection() {}
}
