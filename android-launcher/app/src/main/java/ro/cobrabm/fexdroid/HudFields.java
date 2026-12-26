package ro.cobrabm.fexdroid;

/** Persisted Android strip selection, independent of the native PC overlay flags. */
public final class HudFields {
    public static final String KEY = "overlay_metrics";
    // The first six bits follow the drawing order. The graph is part of the FPS cell.
    public static final int FPS = 1, CPU = 2, GPU = 4, RAM = 8, TEMP = 16, POWER = 32, GRAPH = 64;
    private static final int CELLS = FPS | CPU | GPU | RAM | TEMP | POWER;
    public static final int ALL = CELLS | GRAPH;
    private static final int[] CONTROLS = {FPS, GRAPH, CPU, GPU, RAM, TEMP, POWER};

    private HudFields() {}
    public static int control(int index) { return CONTROLS[index]; }
    public static int parse(String value) {
        if (value == null) return ALL;
        try {
            int mask = Integer.parseInt(value.trim());
            // Ignore the retired 0.51 bit without changing other field selections.
            if (mask >= 128 && mask <= 255) mask &= ALL;
            if ((mask & ~ALL) == 0 && (mask & CELLS) != 0) return mask;
        } catch (NumberFormatException ignored) { }
        return ALL;
    }

    public static boolean selected(int mask, int field) { return (mask & field) != 0; }
    public static boolean editable(int mask, int field) {
        if (field == GRAPH) return selected(mask, FPS);
        return (mask & CELLS & ~field) != 0; // Keep at least one value when the HUD is enabled.
    }
    public static int set(int mask, int field, boolean checked) {
        if (!editable(mask, field)) return mask;
        return checked ? mask | field : mask & ~field;
    }
    public static boolean graph(int mask) { return (mask & (FPS | GRAPH)) == (FPS | GRAPH); }
    public static boolean visible(int mask, int column) { return (mask & CELLS & (1 << column)) != 0; }
}
