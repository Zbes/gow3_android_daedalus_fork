// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Blocks touch-through while the foreground game is stopped. */
final class GameResumePrompt extends LinearLayout {
    final TextView cross;

    GameResumePrompt(Context context, String message, String label, View.OnClickListener onResume) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setElevation(dp(24));
        setBackgroundColor(0xd5061531);
        setPadding(dp(24),dp(12),dp(24),dp(12));
        setClickable(true);
        TextView hint = new TextView(context);
        hint.setText(message);
        hint.setTextSize(20);
        hint.setTextColor(0xffffffff);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0,0,0,dp(18));
        addView(hint,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT));
        cross = new TextView(context);
        cross.setText("×");
        cross.setTextSize(40);
        cross.setTextColor(0xffffffff);
        cross.setGravity(Gravity.CENTER);
        cross.setIncludeFontPadding(false);
        cross.setContentDescription(label);
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(0xff075fc5);
        disc.setStroke(dp(2),0xff8de6ff);
        cross.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66ffffff),disc,null));
        cross.setOnClickListener(v -> onResume.onClick(this));
        addView(cross,new LayoutParams(dp(76),dp(76)));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
