package ro.cobrabm.fexdroid;

import com.gow3.android.R;

/** Shared launcher and in-game options. The VRS opt-in is shared with the Sync2 launcher. */
public enum ScreenEffect {
    VIEWS("sync2_views", R.string.sync2_views, R.string.sync2_views_hint),
    UBO("sync2_ubo", R.string.sync2_ubo, R.string.sync2_ubo_hint),
    VRS("sync2_vrs", R.string.sync2_vrs, R.string.sync2_vrs_hint),
    DEFER("sync2_defer", R.string.sync2_defer, R.string.sync2_defer_hint);

    public final String key;
    public final int label;
    public final int hint;

    public boolean enabled(String value) {
        return this == VRS ? "1".equals(value) : !"0".equals(value);
    }

    ScreenEffect(String key, int label, int hint) {
        this.key = key;
        this.label = label;
        this.hint = hint;
    }
}
