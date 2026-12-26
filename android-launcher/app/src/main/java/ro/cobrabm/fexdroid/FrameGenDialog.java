package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.gow3.android.R;
import com.gow3.android.data.FrameGenStorage;
import java.io.File;
import java.util.Locale;

/** In-game controls adapted from ducvd89/Bloodborne-Android. */
final class FrameGenDialog {
    private static final int[] VALUES={0,2,3,4};
    private static final String[] NAMES={"Off","2× frames","3× frames","4× frames"};
    private final Activity activity;
    private final File base;
    private final SharedPreferences prefs;
    private final FrameGenStorage storage;
    private final boolean canZero,lite;
    private final Runnable applied;

    FrameGenDialog(Activity activity, File base, boolean canZero, boolean lite, Runnable applied) {
        this.activity=activity; this.base=base; this.applied=applied;
        this.canZero=canZero; this.lite=lite;
        prefs=activity.getSharedPreferences("gow3",Activity.MODE_PRIVATE);
        storage=new FrameGenStorage(activity);
    }

    private int dp(float n) {
        return Math.round(n*activity.getResources().getDisplayMetrics().density);
    }
    private TextView note(LinearLayout parent,String text,float alpha) {
        TextView view=new TextView(activity); view.setTextSize(13); view.setAlpha(alpha);
        view.setText(UiText.get(activity,text)); view.setPadding(0,dp(5),0,dp(5)); parent.addView(view);
        return view;
    }
    private static int selected(RadioGroup buttons) {
        for(int i=0;i<buttons.getChildCount();i++)
            if(((RadioButton)buttons.getChildAt(i)).isChecked()) return i;
        return 0;
    }

    private void addChoice(RadioGroup group,String name,boolean checked) {
        RadioButton button=new RadioButton(activity);
        button.setId(View.generateViewId());
        button.setText(UiText.get(activity,name)); button.setTextSize(15);
        button.setMinHeight(dp(42)); group.addView(button);
        if (checked) group.check(button.getId());
    }

    private String engineStatus() {
        int requested=storage.enabledMultiplier();
        if (requested<2) return UiText.get(activity,"Off");
        boolean zero=storage.zeroFg();
        if (zero && !canZero) return activity.getString(R.string.zero_unavailable);
        PerfHudMetrics.FrameRates rates=PerfHudMetrics.FrameRates.read(
            new File(base,"framegen.stats"),System.currentTimeMillis());
        if (rates==null || !rates.matches(requested,zero)) return activity.getString(R.string.fg_wait);
        int hz=Math.round(activity.getWindowManager().getDefaultDisplay().getRefreshRate());
        String engine=zero ? "ZeroFG" : "LSFG";
        if (rates.zeroPacer) engine+=" + ZeroPacer";
        return engine+" · "+activity.getString(R.string.fg_rates,
            rates.source,rates.generated,rates.output)+" · "+hz+" Hz";
    }

    void show() {
        // LSFG model selection is fixed by the process environment at launch.
        // The presenter can switch between that model and ZeroFG while playing.
        final boolean model4=storage.model4(), zero=canZero && storage.zeroFg();
        final String lsfgName=model4 ? "LSFG 4.0" : "LSFG 3.1";
        final int requested=storage.zeroFg() && !canZero ? 0 : storage.enabledMultiplier();
        float flowStart=0.75f;
        try { flowStart=Float.parseFloat(prefs.getString("framegen_flow","0.75")); }
        catch (RuntimeException ignored) {}
        LinearLayout box=new LinearLayout(activity); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22),dp(8),dp(22),dp(10));
        TextView rates=note(box,engineStatus(),1f); rates.setTextColor(ConsoleUi.ICE);
        RadioGroup engine=new RadioGroup(activity);
        addChoice(engine,lsfgName,!zero);
        if (canZero) addChoice(engine,"ZeroFG 1.3",zero);
        box.addView(engine);
        TextView help=note(box,"",0.86f);
        TextView hdr=note(box,activity.getString(R.string.fg_multiplier),1f);
        hdr.setTextColor(ConsoleUi.ICE); hdr.setTypeface(Typeface.DEFAULT,Typeface.BOLD); hdr.setTextSize(16);
        RadioGroup mult=new RadioGroup(activity);
        for(int i=0;i<VALUES.length;i++) addChoice(mult,NAMES[i],VALUES[i]==requested);
        box.addView(mult);
        if(lite) note(box,activity.getString(R.string.lite_v79_conflict),0.90f);
        Switch pacer=new Switch(activity);
        pacer.setText(R.string.zero_pacer); pacer.setChecked(storage.zeroPacer());
        pacer.setMinHeight(dp(48)); box.addView(pacer);
        LinearLayout lsfgOptions=new LinearLayout(activity);
        lsfgOptions.setOrientation(LinearLayout.VERTICAL); box.addView(lsfgOptions);
        TextView flowLabel=note(lsfgOptions,"",0.9f);
        SeekBar flow=new SeekBar(activity); flow.setMax(15);
        flow.setProgress(Math.round((Math.max(0.25f,Math.min(1f,flowStart))-0.25f)/0.05f));
        flow.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s,int progress,boolean user) {
                flowLabel.setText(String.format(Locale.ROOT,
                  UiText.get(activity,"Motion flow: %.2f (lower = faster)"),0.25f+progress*0.05f));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        flowLabel.setText(String.format(Locale.ROOT,UiText.get(activity,"Motion flow: %.2f (lower = faster)"),
                            0.25f+flow.getProgress()*0.05f));
        lsfgOptions.addView(flow);
        Switch performance=new Switch(activity);
        performance.setText(UiText.get(activity,"Performance model (recommended)"));
        performance.setChecked(prefs.getBoolean("framegen_performance",true));
        performance.setMinHeight(dp(48)); if(!model4) lsfgOptions.addView(performance);
        Switch half=new Switch(activity);
        half.setText(UiText.get(activity,"FP16 shaders · Adreno 830 (recommended)"));
        half.setChecked(prefs.getBoolean("framegen_fp16",true)); half.setMinHeight(dp(48));
        lsfgOptions.addView(half);
        if (!model4) note(lsfgOptions,"The Bloodborne fix uses the original FP16 / FP32 SPIR-V shaders from Lossless.dll. "
            +"Old DXBC translations may cause ghosting on Adreno 8xx.",0.7f);
        if (model4) note(lsfgOptions,activity.getString(R.string.model4_hint),0.85f);
        note(box,activity.getString(R.string.fg_target_hint),0.86f);
        final Runnable enabled=() -> {
            boolean useZero=selected(engine)==1;
            boolean on=selected(mult)>0;
            boolean available=useZero || storage.hasDll();
            help.setText(useZero ? activity.getString(R.string.zero_hint) :
                available ? UiText.get(activity,"Lossless.dll found") : activity.getString(R.string.framegen_missing_hint));
            lsfgOptions.setVisibility(useZero ? View.GONE : View.VISIBLE);
            pacer.setVisibility(useZero ? View.VISIBLE : View.GONE);
            for (int i=1;i<VALUES.length;i++) mult.getChildAt(i).setEnabled(available);
            flow.setEnabled(on && available); performance.setEnabled(on && available);
            half.setEnabled(on && available);
        };
        mult.setOnCheckedChangeListener((g,id)->enabled.run());
        engine.setOnCheckedChangeListener((g,id)->enabled.run()); enabled.run();
        ScrollView scroll=new ScrollView(activity); scroll.addView(box);
        AlertDialog shown=ConsoleUi.dialog(activity).setTitle(UiText.get(activity,"Frame generation"))
            .setView(scroll).setNegativeButton(UiText.get(activity,"Cancel"),null)
            .setPositiveButton(UiText.get(activity,"Apply live"),null).show();
        shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int value=VALUES[selected(mult)];
            boolean useZero=selected(engine)==1;
            if (!useZero && value>0 && !storage.hasDll()) {
                Toast.makeText(activity,R.string.framegen_import_first,Toast.LENGTH_LONG).show();
                return;
            }
            String flowString=String.format(Locale.ROOT,"%.2f",0.25f+flow.getProgress()*0.05f);
            if (!storage.configure(value,useZero,pacer.isChecked(),model4,flowString,
                    performance.isChecked(),half.isChecked())) {
                Toast.makeText(activity,R.string.settings_save_failed,Toast.LENGTH_LONG).show();
                return;
            }
            shown.dismiss();
            if(applied!=null) applied.run();
            String status=value==0 ? activity.getString(R.string.framegen_status_off) :
                activity.getString(R.string.fg_request,useZero ? "ZeroFG" : lsfgName,value);
            if (lite && value>2) status+="\n"+activity.getString(R.string.lite_v79_conflict);
            Toast.makeText(activity,status,Toast.LENGTH_LONG).show();
        });
        Runnable refresh=new Runnable() {
            public void run() {
                if (!shown.isShowing()) return;
                rates.setText(engineStatus());
                rates.postDelayed(this,1000);
            }
        };
        shown.setOnDismissListener(dialog -> rates.removeCallbacks(refresh));
        rates.postDelayed(refresh,1000);
    }
}
