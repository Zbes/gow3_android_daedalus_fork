package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.view.InputDevice;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import com.gow3.android.R;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A focusable, two-step source → target picker. No USB claim or key interception. */
public final class PadMappingDialog {
    private final Activity owner;
    private final SharedPreferences prefs;
    private final PadProfiles.Device device;
    private final String[] inputs,outputs;
    private PadLayout draft;

    public static void open(Context context) {
        while(!(context instanceof Activity) && context instanceof ContextWrapper)
            context=((ContextWrapper)context).getBaseContext();
        if(!(context instanceof Activity)) return;
        Activity activity=(Activity)context;
        if(activity.isFinishing() || activity.isDestroyed()) return;
        Map<String,PadProfiles.Device> pads=new LinkedHashMap<>();
        PadProfiles.Device usb=PadProfiles.find(activity,PadBridge.WIRED);
        if(usb!=null) pads.put(usb.key,usb);
        for(int id:InputDevice.getDeviceIds()) {
            InputDevice input=InputDevice.getDevice(id);
            if(input==null || !(input.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
                                  input.supportsSource(InputDevice.SOURCE_JOYSTICK))) continue;
            PadProfiles.Device pad=PadProfiles.find(activity,id);
            if(pad!=null) pads.put(pad.key,pad);
        }
        AlertDialog.Builder select=ConsoleUi.dialog(activity).setTitle(activity.getString(R.string.pad_map_title))
            .setNegativeButton(android.R.string.cancel,null);
        if(pads.isEmpty()) {
            select.setMessage(R.string.pad_map_connect).show();
            return;
        }
        List<PadProfiles.Device> choices=new ArrayList<>(pads.values());
        String[] labels=new String[choices.size()];
        for(int i=0;i<labels.length;i++) {
            PadProfiles.Device pad=choices.get(i);
            labels[i]=pad.usb ? pad.label : "Android  ·  "+pad.label;
        }
        AlertDialog dialog=select.setItems(labels,(d,i) ->
            new PadMappingDialog(activity,choices.get(i)).edit()).show();
        focus(dialog,0);
    }

    private static void focus(AlertDialog dialog,int index) {
        ListView list=dialog.getListView();
        list.requestFocus();
        list.setSelection(index);
    }

    private PadMappingDialog(Activity activity,PadProfiles.Device device) {
        owner=activity;
        prefs=owner.getSharedPreferences("gow3",Context.MODE_PRIVATE);
        this.device=device;
        draft=device.layout(prefs);
        if(device.swapped(prefs)) draft=draft.swapFaces();
        inputs=activity.getResources().getStringArray(R.array.pad_map_sources);
        outputs=activity.getResources().getStringArray(R.array.pad_map_targets);
    }

    private void refresh(ArrayAdapter<String> adapter) {
        adapter.setNotifyOnChange(false);
        adapter.clear();
        for(int i=0;i<inputs.length;i++)
            adapter.add(inputs[i]+"     →     "+outputs[draft.target(i)]);
        adapter.notifyDataSetChanged();
    }

    private void edit() {
        ArrayAdapter<String> rows=new ArrayAdapter<>(owner,android.R.layout.simple_list_item_1);
        refresh(rows);
        AlertDialog dialog=ConsoleUi.dialog(owner)
            .setTitle(device.label)
            .setSingleChoiceItems(rows,-1,(editor,source) -> {
                AlertDialog target=ConsoleUi.dialog(owner)
                    .setTitle(owner.getString(R.string.pad_map_assign,inputs[source]))
                    .setSingleChoiceItems(outputs,draft.target(source),(picker,index) -> {
                        draft=draft.assign(source,index);
                        refresh(rows);
                        picker.dismiss();
                        focus((AlertDialog)editor,source);
                    })
                    .setNegativeButton(android.R.string.cancel,null).show();
                focus(target,draft.target(source));
            })
            .setNegativeButton(android.R.string.cancel,null)
            .setNeutralButton(R.string.pad_map_reset,null)
            .setPositiveButton(R.string.pad_map_save,(d,which) -> device.save(prefs,draft))
            .show();
        // Reset updates the preview only. Cancel always preserves the saved mapping.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            draft=PadLayout.DEFAULT;
            refresh(rows);
            focus(dialog,0);
        });
        focus(dialog,0);
    }
}
