// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import java.io.*;

/** Stand-in for the foreground probe, without loading game data or touching the installed APK. */
public final class PauseProbe extends Activity {
    private final GameSuspension gate = new GameSuspension();
    private Process owner;
    private int child, stops, returns;
    private boolean paused;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) { suspendGame(); }
    };
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED);
        try {
            owner = new ProcessBuilder("/system/bin/sh","-c",
                    "trap 'echo cleanup' EXIT; /system/bin/sh -c 'echo \"PORT_GAME_PID $$ $0\"; exec \"$@\"' \"$$\" /system/bin/sleep 180; exit $?")
                    .redirectErrorStream(true).start();
            String line = new BufferedReader(new InputStreamReader(owner.getInputStream())).readLine();
            if (line==null || !line.startsWith(GameSuspension.MARKER)) throw new AssertionError(line);
            child = Integer.parseInt(line.split(" ")[1]);
            gate.begin(owner);
            gate.setBackground(true); // App left during startup, before the PID was attached.
            gate.attach(owner, "PORT_GAME_PID " + child + " 1");
            checkState(false);
            gate.attach(owner, line);
            checkState(true);
            gate.setBackground(false);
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
    private void suspendGame() {
        if (paused || isFinishing()) return;
        paused=true;
        gate.setBackground(true);
        gate.setBackground(true);
        checkState(true);
        Log.i("PauseProbe","PASS: stopped " + (++stops));
    }
    @Override protected void onStop() { suspendGame(); super.onStop(); }
    @Override protected void onResume() {
        super.onResume();
        if (paused) {
            gate.setBackground(false);
            gate.setBackground(false);
            checkState(false);
            paused=false;
            Log.i("PauseProbe","PASS: resumed " + (++returns));
            if (returns==2) {
                gate.setBackground(true);
                checkState(true);
                gate.finish(owner);
                try {
                    if (!owner.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("orphan");
                } catch (InterruptedException e) { throw new AssertionError(e); }
                Log.i("PauseProbe","PASS: stopped child cleaned up");
                finish();
            }
        }
    }
    @Override protected void onDestroy() {
        unregisterReceiver(screenOff);
        gate.finish(owner);
        if (owner!=null) owner.destroyForcibly();
        super.onDestroy();
    }
}
