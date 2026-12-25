package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** Same performance HUD controls in Graphics settings and the in-game Android drawer. */
final class HudControls {
    private final Switch enabled;
    private final RadioGroup alignment;
    private final RadioGroup vertical;
    private final Activity activity;
    private final File ini;

    HudControls(Activity activity, File ini, LinearLayout parent, HudConfig cfg) {
        this.activity = activity;
        this.ini = ini;
        float density = activity.getResources().getDisplayMetrics().density;
        enabled = new Switch(activity);
        enabled.setText(UiText.get(activity,"Show performance HUD"));
        enabled.setTextSize(16);
        enabled.setMinHeight(Math.round(44*density));
        enabled.setChecked(cfg.enabled);
        parent.addView(enabled);
        TextView help=new TextView(activity);
        help.setText(UiText.get(activity,"RAM measures the device. BAT is battery temperature. Watts estimate total battery drain while unplugged."));
        help.setTextColor(ConsoleUi.SECONDARY);
        help.setTextSize(13);
        help.setLineSpacing(3*density,1f);
        parent.addView(help);

        TextView alignText = new TextView(activity);
        alignText.setText(UiText.get(activity,"Horizontal position"));
        alignText.setTextColor(ConsoleUi.ICE);
        alignText.setPadding(0,Math.round(14*density),0,0);
        parent.addView(alignText);
        alignment = new RadioGroup(activity);
        alignment.setOrientation(RadioGroup.HORIZONTAL);
        final int[] anchors = {0, 4, 1};
        final String[] choices = {"Left", "Center", "Right"};
        for (int i = 0; i < choices.length; i++) {
            RadioButton button = new RadioButton(activity);
            button.setId(View.generateViewId());
            button.setTag(anchors[i]);
            button.setText(UiText.get(activity,choices[i]));
            alignment.addView(button,new RadioGroup.LayoutParams(0,Math.round(44*density),1));
            if (cfg.anchor == anchors[i]) alignment.check(button.getId());
        }
        parent.addView(alignment);

        TextView positionY = new TextView(activity);
        positionY.setText(UiText.get(activity,"Vertical position"));
        positionY.setTextColor(ConsoleUi.ICE);
        positionY.setPadding(0,Math.round(10*density),0,0);
        parent.addView(positionY);
        vertical = new RadioGroup(activity);
        vertical.setOrientation(RadioGroup.HORIZONTAL);
        String[] verticalLabels = {"Top", "Center", "Bottom"};
        for (int i=0; i<verticalLabels.length; i++) {
            RadioButton button = new RadioButton(activity);
            button.setId(View.generateViewId());
            button.setTag(i);
            button.setText(UiText.get(activity,verticalLabels[i]));
            vertical.addView(button,new RadioGroup.LayoutParams(0,Math.round(44*density),1));
            if (cfg.vertical == i) vertical.check(button.getId());
        }
        parent.addView(vertical);
        enabled.setOnCheckedChangeListener((button, value) -> {
            for (int i=0; i<alignment.getChildCount(); i++)
                alignment.getChildAt(i).setEnabled(value);
            for (int i=0; i<vertical.getChildCount(); i++)
                vertical.getChildAt(i).setEnabled(value);
        });
        for (int i=0; i<alignment.getChildCount(); i++)
            alignment.getChildAt(i).setEnabled(cfg.enabled);
        for (int i=0; i<vertical.getChildCount(); i++)
            vertical.getChildAt(i).setEnabled(cfg.enabled);
    }

    Map<String,String> values() {
        int anchor = 4;
        for (int i = 0; i < alignment.getChildCount(); i++) {
            RadioButton item = (RadioButton)alignment.getChildAt(i);
            if (item.isChecked()) anchor = (Integer)item.getTag();
        }
        int anchorY = 0;
        for (int i=0; i<vertical.getChildCount(); i++) {
            RadioButton item = (RadioButton)vertical.getChildAt(i);
            if (item.isChecked()) anchorY = (Integer)item.getTag();
        }
        Map<String,String> result = new LinkedHashMap<>();
        result.put(HudConfig.ENABLED, enabled.isChecked() ? "1" : "0");
        result.put(HudConfig.ANCHOR, String.valueOf(anchor));
        result.put(HudConfig.VERTICAL, String.valueOf(anchorY));
        // Retire R4 sliders: old offsets must not override the selected anchors.
        result.put(HudConfig.DX, "0");
        result.put(HudConfig.DY, "0");
        return result;
    }

    static void show(Activity activity, File ini, Runnable updated) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(activity.getResources().getDisplayMetrics().density * 22);
        content.setPadding(pad, pad/3, pad, pad/3);
        HudControls controls = new HudControls(activity, ini, content, HudConfig.load(ini));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        ConsoleUi.dialog(activity)
            .setTitle(UiText.get(activity,"Performance HUD"))
            .setView(scroll)
            .setNegativeButton(UiText.get(activity,"Cancel"), null)
            .setPositiveButton(UiText.get(activity,"Apply"), (dialog, which) -> {
                if (HudConfig.update(ini, controls.values())) {
                    if (updated != null) updated.run();
                } else {
                    ConsoleUi.dialog(activity).setMessage(UiText.get(activity,"Cannot save performance HUD settings."))
                        .setPositiveButton(UiText.get(activity,"OK"), null).show();
                }
            }).show();
    }
}
