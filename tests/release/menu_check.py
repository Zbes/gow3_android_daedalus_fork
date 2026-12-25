"""Exercise the real game dialog layouts in an isolated, game-free Android test Activity."""
import shutil
import xml.etree.ElementTree as ET
from pathlib import Path
src=Path('android-launcher/app/src/main')
java=src/'java/ro/cobrabm/fexdroid'
work=Path('/tmp/menu-check')
r=work/'res/values'
r.mkdir(parents=True)
shutil.copy(src/'res/values/game_styles.xml',r)
xml=ET.parse(src/'res/values-ko/strings.xml')
for element in list(xml.getroot()):
    if element.get('name') not in ('drawer_opacity','drawer_opacity_hint','popup_apply','popup_cancel','model4_title','model4_hint','fg_rates','fg_wait','fg_target_hint'):
        xml.getroot().remove(element)
xml.write(r/'strings.xml',encoding='utf-8')
(work/'AndroidManifest.xml').write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="test.gow3.dialogs">
<uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34"/>
<application android:theme="@style/GameTheme">
<activity android:name="ro.cobrabm.fexdroid.CheckActivity" android:exported="true" android:screenOrientation="landscape"/>
</application></manifest>''')
# The test Activity uses the same two menu methods and widgets. Record a
# reference to the dialog created by the platform to measure after layout.
for name in ['FrameGenDialog','PerfHudMetrics','ConsoleUi']:
    content=(java/(name+'.java')).read_text()
    if name=='ConsoleUi':
        content=content.replace('return dialog;', 'CheckActivity.shown=dialog; return dialog;')
    (work/(name+'.java')).write_text(content)
game=(java/'GameActivity.java').read_text()
assert 'edgeGesture=!drawerOpen && touchX<dp(28)' in game
methods=game[game.index('    private int handleOpacity()'):game.index('    private void chooseControllerStyle()')]
key=next(l for l in game.splitlines() if 'String HANDLE_OPACITY=' in l)
(work/'CheckActivity.java').write_text(r'''package ro.cobrabm.fexdroid;
import android.app.*;
import android.view.*;
import android.widget.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Rect;
import android.os.Bundle;
import com.gow3.android.R;
import android.util.Log;

class UiText {
  static String get(Activity a,String v) {
      if (v.equals("Apply live")) return "즉시 적용";
      if (v.equals("Cancel")) return "취소";
      return v;
  }
}
public class CheckActivity extends Activity {
    static AlertDialog shown;
    private View handle;
    private LinearLayout handleItem;
    private int dp(float n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private TextView text(String v,int size,int c) {
        TextView t=new TextView(this); t.setText(v); t.setTextSize(size); t.setTextColor(c);return t;
    }
    static void setDetail(LinearLayout row,String v) {}
''' + key + '\n' + methods + r'''
    private static SeekBar slider(View v) {
        if (v instanceof SeekBar) return (SeekBar)v;
        if (v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for (int i=0;i<g.getChildCount();++i) {
                SeekBar found=slider(g.getChildAt(i));
                if (found!=null) return found;
            }
        }
        return null;
    }
    private void checkButtons(String name) {
        for (int id:new int[]{AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_POSITIVE}) {
            Button b=shown.getButton(id);
            Rect visible=new Rect();
            if (!b.getLocalVisibleRect(visible) || visible.top>dp(4) || visible.bottom<b.getHeight()-dp(4)
                || visible.left>0 || visible.right<b.getWidth()
                || b.getLayout().getHeight()>b.getHeight()-b.getPaddingTop()-b.getPaddingBottom())
                throw new AssertionError(name+" clipped "+b.getText()+" visible="+visible+" height="+b.getHeight());
            Log.i("DialogProbe",name+" "+b.getText()+" visible="+visible+" height="+b.getHeight());
        }
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        handle=new View(this);
        setContentView(handle);
        handle.postDelayed(()->{
            getSharedPreferences("gow3",MODE_PRIVATE).edit().remove(HANDLE_OPACITY)
                .putBoolean("port_lsfg4",true).putInt("framegen_multiplier",2).apply();
            if (handleOpacity()!=70) throw new AssertionError();
            chooseHandleOpacity();
            handle.postDelayed(()->{
                checkButtons("opacity");
                SeekBar s=slider(shown.getWindow().getDecorView());
                if (s.getProgress()!=70 || s.getMax()!=100) throw new AssertionError();
                s.setProgress(0);
                shown.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                handle.postDelayed(()->{
                    if (handle.getAlpha()!=0 || handleOpacity()!=0 || handle.getVisibility()!=View.VISIBLE) throw new AssertionError();
                    chooseHandleOpacity();
                    handle.postDelayed(()->{
                        SeekBar again=slider(shown.getWindow().getDecorView());
                        if (again.getProgress()!=0) throw new AssertionError();
                        again.setProgress(100);
                        shown.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                        handle.postDelayed(()->{
                            if (handleOpacity()!=0) throw new AssertionError();
                            new FrameGenDialog(this,getFilesDir(),null).show();
                            handle.postDelayed(()->{
                                checkButtons("LSFG");
                                Log.i("DialogProbe","PASS: drawer 70 to 0, reopen, cancel, Korean button bounds and LSFG dialog");
                            },750);
                        },350);
                    },450);
                },350);
            },650);
        },550);
    }
}
''')
