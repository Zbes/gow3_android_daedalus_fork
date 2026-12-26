// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** A single foreground action. Nothing animates or polls while the game is asleep. */
final class GameResumePrompt extends LinearLayout {
    static final int TOUCH=0, SOUTH=1, CROSS=2;
    final LinearLayout action;
    private final TextView badge;
    private final String label;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wave=new Path();
    private int glyph=-1;

    static int controllerGlyph(int vendor, String deviceName) {
        String name=deviceName==null ? "" : deviceName.toLowerCase(Locale.ROOT);
        return vendor==0x054c || name.contains("dualshock") || name.contains("dual shock") ||
               name.contains("dualsense") || name.contains("dual sense") ||
               name.contains("playstation") || name.contains("ps4 controller") ||
               name.contains("ps5 controller") ? CROSS : SOUTH;
    }

    GameResumePrompt(Context context, String title, String label, View.OnClickListener onResume) {
        super(context);
        this.label=label;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setElevation(dp(24));
        setClickable(true);
        setWillNotDraw(false);
        setPadding(dp(16),dp(10),dp(16),dp(10));

        TextView heading=new TextView(context);
        heading.setText(title);
        heading.setTypeface(Typeface.create("sans-serif-light",Typeface.NORMAL));
        heading.setTextSize(32);
        heading.setLetterSpacing(0.035f);
        heading.setTextColor(0xffffffff);
        heading.setGravity(Gravity.CENTER);
        heading.setShadowLayer(dp(6),0,dp(1),0x50002050);
        heading.setAccessibilityHeading(true);
        addView(heading,new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT));

        action=new LinearLayout(context);
        action.setOrientation(HORIZONTAL);
        action.setGravity(Gravity.CENTER);
        action.setMinimumWidth(dp(258));
        action.setMinimumHeight(dp(58));
        action.setPadding(dp(24),dp(8),dp(24),dp(8));
        action.setFocusable(true);
        action.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        action.setAccessibilityDelegate(new AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View view,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view,info);
                info.setClassName("android.widget.Button");
            }
        });
        GradientDrawable tile=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xdf147bce,0xeb064aa1});
        tile.setStroke(dp(2),0xffeffcff);
        tile.setCornerRadius(dp(2));
        action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66ffffff),tile,null));
        action.setOnClickListener(v -> onResume.onClick(this));

        badge=new TextView(context);
        badge.setGravity(Gravity.CENTER);
        badge.setIncludeFontPadding(false);
        badge.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        badge.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable disc=new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(0xff081d42);
        disc.setStroke(dp(1),0xffcdeeff);
        badge.setBackground(disc);
        LayoutParams iconBox=new LayoutParams(dp(28),dp(28));
        iconBox.setMarginEnd(dp(10));
        action.addView(badge,iconBox);
        TextView text=new TextView(context);
        text.setText(label);
        text.setTextColor(0xffffffff);
        text.setTextSize(20);
        text.setGravity(Gravity.CENTER);
        text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        action.addView(text);
        LayoutParams box=new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT);
        box.topMargin=dp(30);
        addView(action,box);
        setGlyph(TOUCH);
    }

    void setGlyph(int type) {
        if (glyph==type) return;
        glyph=type;
        badge.setVisibility(type==TOUCH ? GONE : VISIBLE);
        badge.setText(type==CROSS ? "×" : type==SOUTH ? "A" : "");
        badge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,type==CROSS ? 23 : 16);
        badge.setTextColor(type==CROSS ? 0xff99d5ff : 0xff9bf5af);
        action.setContentDescription(type==TOUCH ? label : label+"  "+badge.getText());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w=getWidth(),h=getHeight();
        if (w<=0 || h<=0) return;
        ink.setStyle(Paint.Style.FILL);
        ink.setShader(new LinearGradient(0,0,w*.18f,h,
                new int[]{0xff021536,0xff044390,0xff0164b8,0xff062359},
                new float[]{0,.41f,.74f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,ink);
        ink.setShader(new RadialGradient(.86f*w,h*.23f,w*.72f,0x94229dfd,0x00055bcc,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,ink);
        // Original light trails, with the bright crests away from the title.
        for (int i=0;i<3;i++) {
            float k=i*.065f;
            wave.reset();
            wave.moveTo(-.04f*w,h*(.42f+k));
            wave.cubicTo(.32f*w,h*(.96f-k),.58f*w,h*(.98f+k),1.06f*w,h*(.23f+k));
            wave.cubicTo(.59f*w,h*(1.14f-k),.22f*w,h*(1.04f+k),-.04f*w,h*(.46f+k));
            wave.close();
            ink.setShader(new LinearGradient(0,0,w,h*.23f,
                    new int[]{0x5465ddff,0x0600caff,0x3d40d9ff,0x518aeaff},
                    new float[]{0,.42f,.73f,1},Shader.TileMode.CLAMP));
            c.drawPath(wave,ink);
        }
        ink.setShader(null);
        ink.setStyle(Paint.Style.STROKE);
        for (int i=0;i<18;i++) {
            float t=i/17f;
            wave.reset();
            wave.moveTo(-.03f*w,h*(.44f+.18f*t));
            wave.cubicTo(.35f*w,h*(1.07f-.29f*t),.63f*w,h*(.86f+.16f*t),1.04f*w,h*(.31f+.18f*t));
            ink.setStrokeWidth(i==0 ? dp(1) : .75f);
            ink.setColor(i==0 ? 0x85befaff : 0x205edfff);
            c.drawPath(wave,ink);
        }
        // A quiet focus frame around the only available action.
        ink.setColor(0x70acf1ff);
        ink.setStrokeWidth(dp(1));
        int gap=dp(4);
        c.drawRect(action.getLeft()-gap,action.getTop()-gap,action.getRight()+gap,action.getBottom()+gap,ink);
    }
}
