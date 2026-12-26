// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.service.notification.StatusBarNotification;
import android.content.*;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.TextView;
import java.io.*;

/** Stand-in for the foreground probe, without loading game data or touching the installed APK. */
public final class PauseProbe extends Activity {
    private final GameSuspension gate = new GameSuspension();
    private Process owner;
    private int child, stops, returns;
    private boolean paused, foreground, ready, tapped;
    private android.view.View cross;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) { suspendGame(); }
    };
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (GameKeepAlive.isReturn(getIntent())) throw new AssertionError("notification launched a second activity");
        if (GameSuspension.sleepEstimate(65000L, 5000L)!=60000L ||
                GameSuspension.sleepEstimate(10L, 11L)!=0L ||
                GameSuspension.sleepEstimate(500L, 500L)!=0L) throw new AssertionError("sleep estimate");
        GameResumePrompt prompt=new GameResumePrompt(this, "게임 재개",
                "재개", v -> confirm("tap"));
        if (GameResumePrompt.controllerGlyph(0x054c,"Wireless Controller")!=GameResumePrompt.CROSS ||
            GameResumePrompt.controllerGlyph(0,"DualSense Wireless Controller")!=GameResumePrompt.CROSS ||
            GameResumePrompt.controllerGlyph(0x1532,"Razer Kishi V3 Pro")!=GameResumePrompt.SOUTH ||
            GameResumePrompt.controllerGlyph(0x045e,"Xbox Controller")!=GameResumePrompt.SOUTH)
            throw new AssertionError("controller classification");
        cross=prompt.action;
        prompt.setGlyph(GameResumePrompt.CROSS);
        if (!"재개  ×".contentEquals(cross.getContentDescription())) throw new AssertionError("PS");
        prompt.setGlyph(GameResumePrompt.TOUCH);
        if (!"재개".contentEquals(cross.getContentDescription())) throw new AssertionError("touch");
        prompt.setGlyph(GameResumePrompt.SOUTH);
        if (!"재개  A".contentEquals(cross.getContentDescription())) throw new AssertionError("XInput");
        Log.i("PauseProbe","PASS: touch, PS and Xbox glyphs");
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(prompt);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED);
        try {
            owner = new ProcessBuilder("/system/bin/sh","-c",
                    "trap 'echo cleanup' EXIT; /system/bin/sh -c 'echo \"PORT_GAME_PID $$ $0\"; exec \"$@\"' \"$$\" /system/bin/sleep 600; exit $?")
                    .redirectErrorStream(true).start();
            String line = new BufferedReader(new InputStreamReader(owner.getInputStream())).readLine();
            if (line==null || !line.startsWith(GameSuspension.MARKER)) throw new AssertionError(line);
            child = Integer.parseInt(line.split(" ")[1]);
            // Leaving setup and coming back before launch must not freeze the next child.
            gate.setBackground(true);
            if (gate.pendingConfirmation()!=null) throw new AssertionError("phantom stop");
            gate.begin(owner);
            gate.setBackground(true); // App left during startup, before the PID was attached.
            gate.attach(owner, "PORT_GAME_PID " + child + " 1");
            checkState(false);
            gate.attach(owner, line);
            checkState(true);
            Process unrelated=new ProcessBuilder("/system/bin/sh","-c","exit 0").start();
            try {
                if (gate.pendingConfirmation()!=owner || gate.confirmResume(null) ||
                        gate.confirmResume(unrelated)) throw new AssertionError("wrong owner accepted");
                checkState(true);
            } finally { unrelated.destroy(); }
            if (!gate.confirmResume(owner) || gate.confirmResume(owner) ||
                    gate.pendingConfirmation()!=null) throw new AssertionError("confirmation must be single-use");
            checkState(false);
            Log.i("PauseProbe","PASS: late attachment and unrelated parent rejection");
        } catch (IOException e) { throw new AssertionError(e); }
    }
    private void checkState(boolean stopped) {
        long limit = SystemClock.uptimeMillis() + 1200;
        while (SystemClock.uptimeMillis() < limit) {
            try (BufferedReader in = new BufferedReader(new FileReader("/proc/"+child+"/stat"))) {
                String s = in.readLine();
                char state = s.charAt(s.lastIndexOf(')')+2);
                if (owner.isAlive() && (stopped ? state=='T' : state=='S' || state=='R')) return;
            } catch (IOException e) { throw new AssertionError(e); }
            SystemClock.sleep(10);
        }
        throw new AssertionError("Expected stopped=" + stopped);
    }
    private Notification gameNotice() {
        NotificationManager manager=getSystemService(NotificationManager.class);
        for (StatusBarNotification entry : manager.getActiveNotifications()) {
            if (entry.getId()==GameKeepAlive.ID) return entry.getNotification();
        }
        return null;
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        Log.i("PauseProbe","config diff="+Integer.toHexString(getResources().getConfiguration().diff(config))+" "+config);
        super.onConfigurationChanged(config);
    }
    private void assertKept() {
        if (!"foreground".equals(GameKeepAlive.status(owner)) || gameNotice()==null)
            throw new AssertionError("session lost state="+GameKeepAlive.status(owner)+" notification="+(gameNotice()!=null)+" changing="+isChangingConfigurations()+" mask="+Integer.toHexString(getChangingConfigurations()));
    }
    private void tapNotice() {
        if (!foreground || tapped || isFinishing()) return;
        Notification notice=gameNotice();
        if (notice==null || !hasWindowFocus()) {
            cross.postDelayed(this::tapNotice,100);
            return;
        }
        assertKept();
        NotificationManager manager=getSystemService(NotificationManager.class);
        int flags=Notification.FLAG_FOREGROUND_SERVICE | Notification.FLAG_ONGOING_EVENT;
        if ((notice.flags & flags)!=flags || notice.contentIntent==null ||
                !notice.contentIntent.isImmutable() || !notice.contentIntent.isActivity() ||
                manager.getNotificationChannel(GameKeepAlive.CHANNEL).getImportance()!=NotificationManager.IMPORTANCE_LOW ||
                !notice.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("게임 세션"))
            throw new AssertionError("invalid foreground notification");
        Log.i("PauseProbe","notification sending");
        tapped=true;
        try { notice.contentIntent.send(); }
        catch (PendingIntent.CanceledException ex) { throw new AssertionError(ex); }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (GameKeepAlive.isReturn(intent)) {
            if (!tapped || !owner.isAlive()) throw new AssertionError("lost game");
            assertKept();
            Log.i("PauseProbe","PASS: notification returned to the same session");
        }
    }
    private void checkStopped() {
        if (gameNotice()!=null) {
            cross.postDelayed(this::checkStopped,100);
            return;
        }
        if (!"off".equals(GameKeepAlive.status(owner))) throw new AssertionError("stale game session");
        Log.i("PauseProbe","PASS: session notification removed");
        finish();
    }
    private void suspendGame() {
        if (paused || isFinishing()) return;
        if (returns==2) return;
        assertKept();
        paused=true;
        gate.setBackground(true);
        gate.setBackground(true);
        checkState(true);
        Log.i("PauseProbe","PASS: stopped " + (++stops));
    }
    @Override protected void onStop() { suspendGame(); super.onStop(); }
    @Override protected void onPause() {
        foreground=ready=false;
        cross.removeCallbacks(checkReturn);
        super.onPause();
    }
    @Override protected void onResume() {
        super.onResume();
        foreground=true;
        GameKeepAlive.start(this,owner,true,android.R.drawable.ic_media_play);
        if (!tapped) cross.postDelayed(this::tapNotice,100);
        if (paused) cross.postDelayed(checkReturn,500);
    }
    private final Runnable checkReturn = new Runnable() {
        @Override public void run() {
            if (!paused || !foreground || isFinishing()) return;
            if (!hasWindowFocus() || !getSystemService(android.os.PowerManager.class).isInteractive() ||
                    getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()) {
                Log.d("PauseProbe","awaiting focus / unlock");
                cross.postDelayed(this,100);
                return;
            }
            assertKept();
            if (gate.pendingConfirmation()!=owner) throw new AssertionError("missing stop on return");
            if (stops==2) {
                int mask = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                if (mask != android.content.res.Configuration.UI_MODE_NIGHT_YES)
                    throw new AssertionError("no night transition");
                Log.i("PauseProbe","PASS: same child survived night mode change");
            }
            checkState(true);
            if (stops==2) ((GameResumePrompt)cross.getParent()).setGlyph(GameResumePrompt.CROSS);
            int[] pos=new int[2];
            cross.getLocationOnScreen(pos);
            if (cross.getWidth()<=0 || cross.getHeight()<=0 || !cross.isShown())
                throw new AssertionError("missing foreground cross");
            Log.i("PauseProbe","CrossCenter " + (pos[0]+cross.getWidth()/2) + " " + (pos[1]+cross.getHeight()/2));
            ready=true;
            Log.i("PauseProbe","PASS: awaiting confirmation " + stops);
        }
    };
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key=event.getKeyCode();
        if (key!=KeyEvent.KEYCODE_BUTTON_A && key!=KeyEvent.KEYCODE_BUTTON_B)
            return super.dispatchKeyEvent(event);
        if (event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0 && ready) {
            if (key==KeyEvent.KEYCODE_BUTTON_A) confirm("A");
            else {
                checkState(true);
                Log.i("PauseProbe","PASS: B ignored " + stops);
            }
        }
        return true;
    }
    private void confirm(String input) {
        if (!ready || !foreground || !hasWindowFocus() || !paused) return;
        checkState(true);
        if (!gate.confirmResume(owner)) throw new AssertionError("resume rejected");
        checkState(false);
        String report=gate.resumeReport();
        if (report==null || !report.matches("resume pausedMs=[0-9]+ deepSleepEstimateMs=[0-9]+"))
            throw new AssertionError(report);
        Log.i("PauseProbe", "PASS: " + report);
        ready=paused=false;
        Log.i("PauseProbe","PASS: resumed " + (++returns) + " via " + input);
        if (returns==2) {
            gate.setBackground(true);
            checkState(true);
            gate.finish(owner);
            try {
                if (!owner.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("orphan");
            } catch (InterruptedException e) { throw new AssertionError(e); }
            if (gate.pendingConfirmation()!=null || gate.confirmResume(owner)) throw new AssertionError("stale owner");
            Log.i("PauseProbe","PASS: stopped child cleaned up");
            GameKeepAlive.stop(this,owner);
            cross.postDelayed(this::checkStopped,100);
        }
    }
    @Override protected void onDestroy() {
        GameKeepAlive.stop(this,null);
        unregisterReceiver(screenOff);
        gate.finish(owner);
        if (owner!=null) owner.destroyForcibly();
        super.onDestroy();
    }
}
