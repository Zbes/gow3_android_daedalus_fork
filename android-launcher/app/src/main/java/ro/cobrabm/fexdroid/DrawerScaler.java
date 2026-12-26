// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.view.View;
import android.widget.RadioGroup;
import java.util.Arrays;

/** Requested filters for the graphics dialog. The HUD reports what the renderer actually used. */
final class DrawerScaler {
    private DrawerScaler() {}

    static String[] options(boolean spatial, boolean qnn) {
        if (!spatial) return new String[]{"off", "gsr2"};
        if (!qnn) return new String[]{"off", "fsr1", "sgsr1", "gsr2"};
        return new String[]{"off", "fsr1", "sgsr1", "npu15", "fsr41", "gsr2"};
    }

    private static View option(RadioGroup group, String[] values, String key) {
        return group.getChildAt(Arrays.asList(values).indexOf(key));
    }

    static void bind(RadioGroup scaler, String[] filters, RadioGroup renderer,
                     RadioGroup resolutions, String[] sizes, boolean ready, int multiplier,
                     Runnable refreshHint) {
        View npu = option(scaler, filters, "npu15");
        View lite = option(scaler, filters, "fsr41");
        View gsr = option(scaler, filters, "sgsr1");
        View hd = option(resolutions, sizes, "720p");
        boolean available = ready && multiplier <= 2;
        npu.setEnabled(available);
        lite.setEnabled(available);

        // Binding a saved selection must not change the renderer, resolution or preferences.
        // Handle a click on an already checked row too, e.g. after a Classic override.
        Runnable selectNpu = () -> {
            if (!available) return;
            renderer.check(renderer.getChildAt(0).getId());
            resolutions.check(hd.getId());
        };
        npu.setOnClickListener(v -> selectNpu.run());
        scaler.setOnCheckedChangeListener((group, id) -> {
            if (id == npu.getId()) selectNpu.run();
            refreshHint.run();
        });
        resolutions.setOnCheckedChangeListener((group, id) -> {
            if (id != hd.getId() && scaler.getCheckedRadioButtonId() == npu.getId())
                scaler.check(gsr.getId());
        });
        refreshHint.run();
    }
}
