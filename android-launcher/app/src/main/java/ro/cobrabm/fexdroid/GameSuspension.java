// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

/** Only controls this launcher's foreground game child. The shell must stay
 * alive to report status and clean up the transient content view on exit. */
final class GameSuspension {
    static final String MARKER = "PORT_GAME_PID ";
    private Process owner;
    private int child, shell;
    private long birth;
    private boolean background, stopped;
    private long stopElapsed, stopUptime;
    private String lastResume;

    private static long startTime(int pid, int parent) {
        if (pid <= 1 || parent <= 1 || pid == android.os.Process.myPid()) return -1;
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/" + pid + "/stat"))) {
            String line = reader.readLine();
            if (line == null || !line.startsWith(pid + " (")) return -1;
            int end = line.lastIndexOf(')');
            if (end < 0) return -1;
            // Fields after comm begin at 3 (state). PPID is 4, starttime is 22.
            String[] fields = line.substring(end + 2).split(" ");
            if (fields.length < 20 || "Z".equals(fields[0]) ||
                    Integer.parseInt(fields[1]) != parent) return -1;
            return Long.parseLong(fields[19]);
        } catch (IOException | RuntimeException ignored) { return -1; }
    }

    synchronized void begin(Process process) {
        owner = process;
        child = shell = 0;
        stopped = false;
    }

    synchronized void attach(Process process, String line) {
        if (owner != process || child != 0 || !line.startsWith(MARKER) || !process.isAlive()) return;
        String[] ids = line.substring(MARKER.length()).split(" ");
        if (ids.length != 2) return;
        try {
            int target = Integer.parseInt(ids[0]), launcher = Integer.parseInt(ids[1]);
            if (startTime(launcher, android.os.Process.myPid()) < 0) return;
            long ticks = startTime(target, launcher);
            if (ticks < 0) return;
            child = target;
            shell = launcher;
            birth = ticks;
            apply();
        } catch (NumberFormatException ignored) { }
    }

    synchronized void setBackground(boolean value) {
        background = value;
        apply();
    }

    /** Inspect the return under the same lock as the PID reader. An app that
     * came back before a child attached must not suspend its next launch. */
    synchronized Process pendingConfirmation() {
        if (stopped && owner != null && owner.isAlive()) return owner;
        background = false;
        return null;
    }

    synchronized boolean confirmResume(Process expected) {
        if (expected == null || owner != expected || !stopped) return false;
        setBackground(false);
        if (!stopped) {
            long elapsed = android.os.SystemClock.elapsedRealtime() - stopElapsed;
            long awake = android.os.SystemClock.uptimeMillis() - stopUptime;
            lastResume = "resume pausedMs=" + elapsed + " deepSleepEstimateMs=" + sleepEstimate(elapsed, awake);
        }
        if (stopped) background = true; // Signal failed. Keep the gate and allow another attempt.
        return !stopped;
    }

    // elapsedRealtime includes system suspend. uptimeMillis excludes it.
    // Sample only on entry and confirmation, with no recurring wake-up.
    static long sleepEstimate(long elapsed, long awake) {
        return Math.max(0L, elapsed - Math.max(0L, awake));
    }

    synchronized String resumeReport() { return lastResume; }

    private boolean signal(int sig) {
        if (child <= 1 || owner == null || !owner.isAlive() ||
                startTime(shell, android.os.Process.myPid()) < 0 || startTime(child, shell) != birth)
            return false;
        try {
            Os.kill(child, sig);
            return true;
        } catch (ErrnoException | SecurityException e) {
            android.util.Log.w("GameSuspension", "Game lifecycle signal failed", e);
            return false;
        }
    }

    private void apply() {
        if (background == stopped || child == 0) return;
        if (signal(background ? OsConstants.SIGSTOP : OsConstants.SIGCONT)) {
            stopped = background;
            if (stopped) {
                stopUptime = android.os.SystemClock.uptimeMillis();
                stopElapsed = android.os.SystemClock.elapsedRealtime();
                lastResume = null;
            }
            android.util.Log.i("GameSuspension", stopped ? "Game suspended" : "Game resumed");
        }
    }

    synchronized void finish(Process process) {
        if (owner == null || owner != process) return;
        // Explicit stop/restart already destroys the shell. A stopped child
        // cannot notice a closed presenter and must not be orphaned.
        if (stopped && !signal(OsConstants.SIGKILL)) signal(OsConstants.SIGCONT);
        owner = null;
        child = shell = 0;
        stopped = false;
    }
}
