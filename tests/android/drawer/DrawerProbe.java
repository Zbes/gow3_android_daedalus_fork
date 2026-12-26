// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import java.util.Arrays;

/** Only the disposable fixture APK contains this entry point. */
public final class DrawerProbe extends Activity {
    private static final String TAG = "DrawerProbe";
    private DrawerScrollView scroll;
    private LinearLayout list;
    private int height, step, clicks, last = -1, beforeDrag;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        checkScalers();
        FrameLayout root = new FrameLayout(this);
        setContentView(root);
        root.post(() -> {
            // Five visible rows, with space above and below to move the whole menu.
            height = root.getHeight() / 10;
            require(height > ViewConfiguration.get(this).getScaledTouchSlop(), "viewport");
            scroll = new DrawerScrollView(this);
            list = new LinearLayout(this);
            list.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < 18; i++) {
                final int index = i;
                TextView row = new TextView(this);
                row.setText("Row " + i);
                row.setFocusable(true);
                row.setOnClickListener(v -> { clicks++; last = index; });
                list.addView(row, new LinearLayout.LayoutParams(-1, height));
            }
            scroll.addView(list);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(root.getWidth() * 3 / 4, height * 5);
            params.leftMargin = root.getWidth() / 12;
            params.topMargin = height;
            root.addView(scroll, params);
            scroll.postDelayed(this::next, 250);
        });
    }

    private static void require(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private RadioGroup radios(String[] keys, String selected) {
        RadioGroup group = new RadioGroup(this);
        for (String key : keys) {
            RadioButton item = new RadioButton(this);
            item.setId(View.generateViewId());
            item.setText(key);
            group.addView(item);
            if (selected.equals(key)) group.check(item.getId());
        }
        return group;
    }

    private void checkScalers() {
        require(!Arrays.asList(DrawerScaler.options(false, true)).contains("npu15"), "legacy renderer");
        require(!Arrays.asList(DrawerScaler.options(true, false)).contains("npu15"), "unsupported device");
        String[] keys = DrawerScaler.options(true, true);
        int npu = Arrays.asList(keys).indexOf("npu15");
        int lite = Arrays.asList(keys).indexOf("fsr41");
        int gsr = Arrays.asList(keys).indexOf("sgsr1");
        require(npu >= 0 && lite >= 0 && gsr >= 0, "scaler choices");
        for (String[] sizes : new String[][]{{"540p","720p","900p","native"},
                {"240p","360p","424p","480p","540p","720p","900p","native","1440p","1800p","4K","8K"}}) {
            RadioGroup renderer = radios(new String[]{"auto","classic"}, "classic");
            RadioGroup resolution = radios(sizes, "720p");
            RadioGroup scaler = radios(keys, "npu15");
            int hd = Arrays.asList(sizes).indexOf("720p");
            int other = Arrays.asList(sizes).indexOf("900p");
            int[] hints = {0};
            DrawerScaler.bind(scaler, keys, renderer, resolution, sizes, true, 2, () -> hints[0]++);
            require(scaler.getCheckedRadioButtonId() == scaler.getChildAt(npu).getId(), "saved NPU selection");
            require(renderer.getCheckedRadioButtonId() == renderer.getChildAt(1).getId(), "bind changed renderer");
            scaler.getChildAt(npu).performClick();
            require(renderer.getCheckedRadioButtonId() == renderer.getChildAt(0).getId(), "reselect Auto");
            resolution.getChildAt(other).performClick();
            require(scaler.getCheckedRadioButtonId() == scaler.getChildAt(gsr).getId(), "900p should select GSR 1");
            renderer.getChildAt(1).performClick();
            scaler.getChildAt(npu).performClick();
            require(renderer.getCheckedRadioButtonId() == renderer.getChildAt(0).getId(), "Auto");
            require(resolution.getCheckedRadioButtonId() == resolution.getChildAt(hd).getId(), "NPU needs 720p");
            require(hints[0] >= 3, "filter hints");
            scaler.getChildAt(lite).performClick();
            resolution.getChildAt(other).performClick();
            require(scaler.getCheckedRadioButtonId() == scaler.getChildAt(lite).getId(), "Lite supports 900p");
            for (int multiplier : new int[]{-1, 0, 2, 3, 4}) {
                RadioGroup saved = radios(keys, "npu15");
                boolean ready = multiplier >= 0;
                DrawerScaler.bind(saved, keys, renderer, resolution, sizes, ready, Math.max(0, multiplier), () -> {});
                require(saved.getChildAt(npu).isEnabled() == (ready && multiplier <= 2), "QNN / FG gate");
                require(saved.getCheckedRadioButtonId() == saved.getChildAt(npu).getId(), "lost saved preference");
            }
        }
        Log.i(TAG, "PASS: NPU drawer selection, Auto, 720p, GSR 1 switch, Lite and QNN / FG availability");
    }

    private void send(int action, int index, int shift, int movement, long down) {
        int[] location = new int[2], origin = new int[2];
        View row = list.getChildAt(index);
        row.getLocationOnScreen(location);
        scroll.getLocationOnScreen(origin);
        float x = location[0] + row.getWidth() / 2f;
        float y = location[1] + row.getHeight() / 2f + movement;
        require(y > origin[1] && y < origin[1] + scroll.getHeight(), "touch outside viewport");
        MotionEvent.PointerProperties finger = new MotionEvent.PointerProperties();
        finger.id = 0;
        finger.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords point = new MotionEvent.PointerCoords();
        point.x = x;
        point.y = y;
        point.pressure = action == MotionEvent.ACTION_UP ? 0f : 1f;
        point.size = 1f;
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1,
                new MotionEvent.PointerProperties[] {finger}, new MotionEvent.PointerCoords[] {point},
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            // offsetLocation alters local coordinates only. Preserve raw display
            // coordinates to model an OEM delivery offset of one complete row.
            e.offsetLocation(-origin[0], -origin[1] + shift);
            require(Math.abs(e.getRawY() - y) < 1f, "raw coordinates changed");
            if (shift != 0) require(Math.abs(e.getY() - (y - origin[1])) >= height - 1, "bad fixture offset");
            boolean accepted = scroll.dispatchTouchEvent(e);
            if (action == MotionEvent.ACTION_DOWN) require(accepted, "down rejected");
        } finally {
            e.recycle();
        }
    }

    private void tap(int index, int shift) {
        clicks = 0;
        last = -1;
        long down = SystemClock.uptimeMillis();
        send(MotionEvent.ACTION_DOWN, index, shift, 0, down);
        send(MotionEvent.ACTION_UP, index, shift, 0, down);
        // A View inside ScrollView may post the click after ACTION_UP.
        scroll.postDelayed(() -> {
            require(clicks == 1 && last == index, "step " + step + " expected " + index +
                    ", got " + last + " (" + clicks + " clicks)");
            Log.i(TAG, "row " + index + " shift " + shift + " passed");
            next();
        }, 180);
    }

    private void next() {
        switch (step++) {
            case 0:
                tap(2, 0);
                break;
            case 1:
                scroll.scrollTo(0, height * 4 + height / 4);
                scroll.postDelayed(this::next, 100);
                break;
            case 2:
                require(scroll.getScrollY() == height * 4 + height / 4, "scroll");
                tap(6, 0);
                break;
            case 3:
                scroll.setTranslationY(height);
                scroll.postDelayed(this::next, 100);
                break;
            case 4:
                tap(7, 0);
                break;
            case 5:
                tap(6, height);
                break;
            case 6:
                tap(6, -height);
                break;
            case 7:
                clicks = 0;
                beforeDrag = scroll.getScrollY();
                long down = SystemClock.uptimeMillis();
                send(MotionEvent.ACTION_DOWN, 7, 0, 0, down);
                send(MotionEvent.ACTION_MOVE, 7, 0, -height, down);
                send(MotionEvent.ACTION_MOVE, 7, 0, -height * 2, down);
                // Use the gesture's original screen position for release, even
                // when scrolling has moved the child under the pointer.
                send(MotionEvent.ACTION_UP, 7, 0, scroll.getScrollY() - beforeDrag - height * 2, down);
                scroll.postDelayed(this::next, 250);
                break;
            case 8:
                require(clicks == 0, "drag clicked a row");
                require(scroll.getScrollY() > beforeDrag, "drag did not scroll");
                Log.i(TAG, "PASS: Android drawer taps, scrolled and translated rows, both Y offsets and drag");
                // The script removes this fixture immediately after seeing PASS.
                break;
            default:
                throw new AssertionError("unexpected step");
        }
    }
}
