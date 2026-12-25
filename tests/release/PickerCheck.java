package qa.port;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.graphics.Rect;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class PickerCheck extends Instrumentation {
    private FrameLayout container;
    private Object pad, panel;
    private File request, answer;
    private int token;
    private Throwable failed;

    @Override public void onCreate(Bundle b) { super.onCreate(b); start(); }
    private Object invoke(Object object, String method, Class<?>[] sig, Object...args) throws Exception {
        Method m=object.getClass().getDeclaredMethod(method,sig);
        m.setAccessible(true);
        return m.invoke(object,args);
    }
    private Object make(String name,Class<?>[] types,Object...args) throws Exception {
        Class<?> t=getTargetContext().getClassLoader().loadClass("ro.cobrabm.fexdroid."+name);
        Constructor<?> c=t.getDeclaredConstructor(types);
        c.setAccessible(true);
        return c.newInstance(args);
    }
    interface Task { void execute() throws Exception; }
    private void ui(Task task) throws Throwable {
        runOnMainSync(()->{try {task.execute();} catch(Throwable t) {failed=t;}});
        if(failed!=null) throw failed;
    }
    private void check(boolean pass,String what) {
        if(!pass) throw new AssertionError(what);
    }
    private void wired(int mask) throws Throwable {
        ui(()->invoke(pad,"wired",new Class[]{int[].class},new int[]{mask,128,128,128,128,0,0}));
    }
    private void key(int code) throws Throwable {
        for(int action=0;action<=1;action++) {
            KeyEvent event=new KeyEvent(action,code);
            ui(()->invoke(pad,"key",new Class[]{KeyEvent.class},event));
        }
    }
    private void poll() throws Throwable { ui(()->invoke(panel,"poll",new Class[0])); }
    private void show(int mode,boolean fresh) throws Throwable {
        token++;
        try(DataOutputStream d=new DataOutputStream(new FileOutputStream(request))) {
            d.writeInt(0x534c3031); d.writeInt(token); d.writeInt(mode); d.writeInt(2); d.writeInt(fresh?1:0);
            for(String name : new String[]{"Slot 1","한글 세이브\n2026-12-25\n저장한 위치"}) {
                byte[] bytes=name.getBytes(StandardCharsets.UTF_8);
                d.writeInt(bytes.length); d.write(bytes); d.writeInt(0);
            }
        }
        poll(); waitForIdleSync(); SystemClock.sleep(300);
    }
    private void expect(int selected) throws Throwable {
        try(DataInputStream d=new DataInputStream(new FileInputStream(answer))) {
            check(d.readInt()==token,"token");
            int actual=d.readInt();
            check(actual==selected,"expected "+selected+", got "+actual);
            check(d.read()==-1,"trailing bytes");
        }
        answer.delete(); request.delete(); poll();
        ui(()->check(container.getChildCount()==0,"dismiss"));
    }
    private View find(View v, String label) {
        if(v instanceof TextView && ((TextView)v).getText().toString().equals(label)) return v;
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) {
                View match=find(group.getChildAt(i),label);
                if(match!=null)return match;
            }
        }
        return null;
    }
    private void touch(String label) throws Throwable {
        int[] point=new int[2];
        ui(()->{
            View v=find(container,label);
            check(v!=null,label);
            v.getLocationOnScreen(point);
            point[0]+=v.getWidth()/2; point[1]+=v.getHeight()/2;
        });
        long t=SystemClock.uptimeMillis();
        for(int action : new int[]{0,1}) {
            MotionEvent event=MotionEvent.obtain(t,SystemClock.uptimeMillis(),action,point[0],point[1],0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            sendPointerSync(event); event.recycle();
            SystemClock.sleep(85);
        }
        waitForIdleSync();
    }
    @Override public void onStart() {
        Bundle result=new Bundle(); int status=Activity.RESULT_CANCELED;
        try {
            Context context=getTargetContext();
            Intent launch=new Intent().setClassName(context.getPackageName(),"com.gow3.android.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
            Activity a=startActivitySync(launch); waitForIdleSync();
            File dir=new File(context.getCacheDir(),"synthetic-picker");
            dir.mkdirs();
            request=new File(dir,"save-list.ui"); answer=new File(dir,"save-list.ui.reply");
            answer.delete(); request.delete();
            SystemClock.sleep(1100);
            ui(()->{
                container=new FrameLayout(a);
                Dialog d=new Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen);
                d.setContentView(container);
                d.show();
                pad=make("PadBridge",new Class[]{File.class},new File(dir,"controller"));
                panel=make("SaveListPanel",new Class[]{Context.class,FrameLayout.class,pad.getClass(),File.class,Runnable.class},
                    a,container,pad,dir,(Runnable)()->{});
            });
            waitForIdleSync();
            wired(0x1000); show(1,true); wired(0x1000);
            check(!answer.exists(),"opening button confirmed selection");
            wired(0); wired(2); wired(0); wired(0x1000); wired(0);
            expect(1);
            show(2,false); key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_BUTTON_A); expect(1);
            show(2,false); wired(2); wired(0); key(KeyEvent.KEYCODE_BUTTON_B); expect(-2);
            show(1,true); touch("한글 세이브"); check(!answer.exists(),"first tap needs selection");
            touch("한글 세이브"); expect(1);
            show(1,true); touch("New save"); expect(0);
            show(2,false); touch("Back"); expect(-2);
            ui(()->invoke(panel,"release",new Class[0]));
            context.getSharedPreferences("gow3",0).edit().putString("language","ko").commit();
            File prefs=new File(context.getFilesDir(),"gow3port/gow3.ini");
            prefs.getParentFile().mkdirs();
            try (FileWriter out=new FileWriter(prefs)) { out.write("show_fps=1\noverlay_corner=4\noverlay_anchor_y=0\n"); }
            Intent game=new Intent().setClassName(context.getPackageName(),"ro.cobrabm.fexdroid.GameActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
            Activity gameScreen=startActivitySync(game);
            waitForIdleSync(); SystemClock.sleep(1700);
            Bundle ack=new Bundle(); ack.putString("console","ready"); sendStatus(2,ack);
            for (int n=0;n<95;n++) { if (gameScreen.isFinishing()) break; SystemClock.sleep(1000); }
            result.putString("picker","PASS touch-new touch-select touch-back USB HID switch held UTF-8");
            status=Activity.RESULT_OK;
        } catch(Throwable t) {result.putString("picker",android.util.Log.getStackTraceString(t));}
        finish(status,result);
    }
}
