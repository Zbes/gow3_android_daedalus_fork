// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import java.lang.ref.WeakReference;

/**
 * Keep the launcher process perceptible while GameSuspension stops its game.
 * All calls run on the main thread. No timer, wake lock, binding or saved session.
 */
public final class GameKeepAlive extends Service {
    static final String CHANNEL = "game-session";
    static final int ID = 5701;
    private static final String TAG = "GameKeepAlive";
    private static final String RETURN = "ro.cobrabm.fexdroid.RETURN_TO_GAME";
    private static int serial;
    private static Session requested;
    private Session serving;
    private PendingIntent content;

    private static final class Session {
        final int id = ++serial;
        final WeakReference<Activity> activity;
        final Process owner;
        final boolean korean;
        final int icon;
        boolean foreground;

        Session(Activity activity, Process owner, boolean korean, int icon) {
            this.activity = new WeakReference<>(activity);
            this.owner = owner;
            this.korean = korean;
            this.icon = icon;
        }
    }

    // The activity calls this only when resumed and after the game process exists.
    static void start(Activity activity, Process owner, boolean korean, int icon) {
        if (owner == null || !owner.isAlive() || activity.isFinishing() || activity.isDestroyed()) return;
        if (requested != null && requested.owner == owner) return;
        Session session = new Session(activity, owner, korean, icon);
        requested = session;
        try {
            Intent launch = new Intent(activity, GameKeepAlive.class).putExtra("session", session.id);
            if (activity.startForegroundService(launch) != null) return;
            Log.w(TAG, "Service unavailable");
        } catch (RuntimeException ex) {
            Log.w(TAG, "Could not start game session", ex);
        }
        requested = null;
        stopServiceSafely(activity);
    }

    // A late EOF from a previous game must never end its replacement.
    // A null owner means the whole activity is being destroyed.
    static void stop(Activity activity, Process owner) {
        if (requested == null || requested.activity.get() != activity ||
                (owner != null && requested.owner != owner)) return;
        requested = null;
        stopServiceSafely(activity);
    }

    private static void stopServiceSafely(Context context) {
        try { context.stopService(new Intent(context, GameKeepAlive.class)); }
        catch (RuntimeException ex) { Log.w(TAG, "Could not stop game session", ex); }
    }

    static String status(Process owner) {
        return requested == null || requested.owner != owner ? "off" :
            requested.foreground ? "foreground" : "starting";
    }

    static boolean isReturn(Intent intent) {
        return intent != null && RETURN.equals(intent.getAction());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Session next = requested;
        Activity target = next == null ? null : next.activity.get();
        if (intent == null || next == null || intent.getIntExtra("session", 0) != next.id ||
                target == null || target.isFinishing() || target.isDestroyed() || !next.owner.isAlive()) {
            Log.i(TAG, "Ignoring stale session");
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        serving = next;
        try {
            boolean ko = next.korean;
            NotificationManager manager = getSystemService(NotificationManager.class);
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                    ko ? "게임 세션 유지" : "Game session", NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
            Intent back = new Intent(RETURN).setComponent(target.getComponentName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            if (content != null) content.cancel();
            content = PendingIntent.getActivity(this, next.id, back, PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder notice = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(next.icon)
                    .setContentTitle(getApplicationInfo().loadLabel(getPackageManager()))
                    .setContentText(ko ? "게임 세션 유지 중 · 눌러서 게임으로 돌아가기"
                            : "Keeping your game session active. Tap to return.")
                    .setContentIntent(content)
                    .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false);
            if (Build.VERSION.SDK_INT >= 31)
                notice.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(ID, notice.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, notice.build());
            next.foreground = true;
            Log.i(TAG, "Session active, notifications=" + manager.areNotificationsEnabled());
        } catch (RuntimeException ex) {
            Log.w(TAG, "Foreground protection unavailable", ex);
            requested = null;
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (requested == serving) requested = null;
        if (content != null) content.cancel();
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.i(TAG, "Session ended");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
