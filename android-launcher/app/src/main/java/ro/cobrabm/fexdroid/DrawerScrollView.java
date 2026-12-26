package ro.cobrabm.fexdroid;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.ScrollView;

/** The in-game drawer is an unscaled Android view, independent of the game viewport. */
final class DrawerScrollView extends ScrollView {
    private final int[] origin = new int[2];
    private float correctionY;

    DrawerScrollView(Context context) {
        super(context);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setSmoothScrollingEnabled(false);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            getLocationOnScreen(origin);
            float diff = event.getRawY() - origin[1] - event.getY();
            // Keep the same offset throughout the gesture. ScrollView handles scrollY.
            correctionY = Float.isFinite(diff) && Math.abs(diff) >= 1f ? diff : 0f;
        }
        if (correctionY == 0f) return super.dispatchTouchEvent(event);
        MotionEvent local = MotionEvent.obtain(event);
        try {
            local.offsetLocation(0f, correctionY);
            return super.dispatchTouchEvent(local);
        } finally {
            local.recycle();
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP)
                correctionY = 0f;
        }
    }
}
