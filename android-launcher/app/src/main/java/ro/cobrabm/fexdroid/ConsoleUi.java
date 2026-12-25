package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.gow3.android.R;

/** Shared surfaces for the pause drawer, Android dialogs and save picker. */
public final class ConsoleUi {
    static final int ICE=0xff8de6ff, SECONDARY=0xffbedcfc, WHITE=0xffffffff;

    private ConsoleUi() {}

    private static int dp(Context c,int value) {
        return Math.round(value*c.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable fill(Context c,int from,int to,int edge,int radius) {
        GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{from,to});
        shape.setCornerRadius(dp(c,radius));
        if(edge!=0) shape.setStroke(Math.max(1,dp(c,1)),edge);
        return shape;
    }

    static GradientDrawable panel(Context c) {
        return fill(c,0xff084185,0xff031939,0x7689ceff,12);
    }

    static GradientDrawable row(Context c,boolean selected) {
        return selected ? fill(c,0xff087bd3,0xff0056aa,0xff93e5ff,6)
            : fill(c,0x3b2677cc,0x24114d93,0x269ddfff,6);
    }

    static StateListDrawable focus(Context c,boolean primary) {
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},fill(c,0xff0b99db,0xff0866bb,WHITE,6));
        states.addState(new int[]{android.R.attr.state_focused},row(c,true));
        states.addState(new int[]{android.R.attr.state_hovered},row(c,true));
        states.addState(new int[]{},primary?fill(c,0xff006acc,0xff0051a6,0x858de6ff,6):row(c,false));
        return states;
    }

    static View rule(Context c) {
        View rule=new View(c);
        rule.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xb78de6ff,0x5576caff,0x1076caff}));
        return rule;
    }

    /** Keep the platform dialog's accessibility, list selection, IME and lifecycle. */
    public static AlertDialog.Builder dialog(Activity owner) {
        return new AlertDialog.Builder(owner,R.style.GoW3DialogTheme) {
            @Override public AlertDialog.Builder setTitle(CharSequence value) {
                LinearLayout band=new LinearLayout(owner);
                band.setOrientation(LinearLayout.VERTICAL);
                int inset=dp(owner,22);
                TextView title=new TextView(owner);
                title.setText(value);
                title.setTextColor(WHITE);
                title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                title.setTextSize(21);
                title.setAccessibilityHeading(true);
                title.setPadding(inset,dp(owner,16),inset,dp(owner,12));
                band.addView(title,new LinearLayout.LayoutParams(-1,-2));
                LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,dp(owner,1));
                line.leftMargin=inset;
                band.addView(rule(owner),line);
                return super.setCustomTitle(band);
            }

            @Override public AlertDialog create() {
                AlertDialog dialog=super.create();
                Window window=dialog.getWindow();
                if (window!=null) {
                    window.setBackgroundDrawable(panel(owner));
                    window.setDimAmount(0.56f);
                    window.getDecorView().setSystemUiVisibility(owner.getWindow().getDecorView().getSystemUiVisibility());
                }
                dialog.setOnShowListener(ignored -> {
                    if (window!=null) {
                        int w=owner.getWindow().getDecorView().getWidth();
                        if (w>0) window.setLayout(Math.min(dp(owner,538),Math.round(.91f*w)),-2);
                    }
                    styleButton(dialog,AlertDialog.BUTTON_NEGATIVE);
                    styleButton(dialog,AlertDialog.BUTTON_NEUTRAL);
                    styleButton(dialog,AlertDialog.BUTTON_POSITIVE);
                    TextView message=dialog.findViewById(android.R.id.message);
                    if (message!=null) {
                        message.setTextColor(0xffe0efff);
                        message.setLineSpacing(dp(owner,3),1f);
                        message.setTextSize(16);
                    }
                });
                dialog.setOnKeyListener((d,key,event) -> {
                    if(key!=KeyEvent.KEYCODE_BUTTON_B && key!=KeyEvent.KEYCODE_BUTTON_A) return false;
                    if(event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled()) {
                        if(key==KeyEvent.KEYCODE_BUTTON_B) dialog.onBackPressed();
                        else {
                            View focused=dialog.getCurrentFocus();
                            if (focused==dialog.getListView() && focused!=null) {
                                android.widget.ListView list=dialog.getListView();
                                int pos=list.getSelectedItemPosition();
                                if (pos>=0) list.performItemClick(list.getSelectedView(),pos,list.getItemIdAtPosition(pos));
                            } else if(focused!=null && focused.isEnabled() && focused.isClickable()) focused.performClick();
                        }
                    }
                    return true;
                });
                return dialog;
            }
        };
    }

    private static void styleButton(AlertDialog dialog,int which) {
        Button button=dialog.getButton(which);
        if (button==null || button.getVisibility()!=View.VISIBLE) return;
        Context c=button.getContext();
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setTextSize(15);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(dp(c,92));
        // Keep the focus stroke inside the OEM button panel even if its height is fixed.
        button.setMinHeight(dp(c,48));
        button.setIncludeFontPadding(true);
        button.setStateListAnimator(null);
        button.setBackground(new android.graphics.drawable.InsetDrawable(
            focus(c,which==AlertDialog.BUTTON_POSITIVE),0,dp(c,4),0,dp(c,4)));
        button.setPadding(dp(c,16),dp(c,6),dp(c,16),dp(c,6));
        if(button.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)button.getLayoutParams();
            lp.height=android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.setMargins(dp(c,4),0,dp(c,4),0);
            button.setLayoutParams(lp);
        }
    }
}
