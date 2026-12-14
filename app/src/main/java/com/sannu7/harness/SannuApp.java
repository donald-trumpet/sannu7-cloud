package com.sannu7.harness;

import android.app.Application;
import android.content.Intent;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Installs a global crash handler that shows the stack trace on screen (diagnostic aid). */
public class SannuApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                // Write the stack to every writable place we can — including the
                // shared backups folder — so it can be retrieved without the user
                // having to read a crash screen.
                java.util.List<java.io.File> targets = new java.util.ArrayList<>();
                try {
                    java.io.File dir = getExternalFilesDir(null);
                    if (dir != null) targets.add(new java.io.File(dir, "crash.txt"));
                } catch (Exception ignored2) {
                }
                targets.add(new java.io.File("/storage/emulated/0/backups/crash-sannu7.txt"));
                for (java.io.File f : targets) {
                    try {
                        java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                        o.write(sw.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        o.close();
                    } catch (Exception ignored2) {
                    }
                }
                Intent i = new Intent(this, CrashActivity.class);
                i.putExtra("stack", sw.toString());
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                // Direct launch (may be blocked by background-activity limits on some Android versions)
                try { startActivity(i); } catch (Exception ignored3) {
                }
                // Fallback that always works: a notification carrying the full stack.
                // Tapping it opens CrashActivity (with Copy stack), and the expanded
                // notification itself shows the top frames for a screenshot.
                try {
                    android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    if (nm != null) {
                        if (android.os.Build.VERSION.SDK_INT >= 26) {
                            nm.createNotificationChannel(new android.app.NotificationChannel(
                                    "crash", "Crashes", android.app.NotificationManager.IMPORTANCE_HIGH));
                        }
                        android.app.Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26
                                ? new android.app.Notification.Builder(this, "crash")
                                : new android.app.Notification.Builder(this);
                        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                                this, 4242, i,
                                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
                        b.setSmallIcon(android.R.drawable.stat_notify_error)
                                .setContentTitle("Sannu7 Cloud crashed — tap for stack trace")
                                .setContentText("Tap to open the crash screen")
                                .setStyle(new android.app.Notification.BigTextStyle().bigText(sw.toString()))
                                .setContentIntent(pi)
                                .setAutoCancel(true);
                        nm.notify(4242, b.build());
                    }
                } catch (Exception ignored3) {
                }
            } catch (Exception ignored) {
            }
            android.os.Process.killProcess(android.os.Process.myPid());
        });
    }
}
