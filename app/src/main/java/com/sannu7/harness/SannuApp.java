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
                try {
                    java.io.File dir = getExternalFilesDir(null);
                    if (dir != null) {
                        java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(dir, "crash.txt"));
                        o.write(sw.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        o.close();
                    }
                } catch (Exception ignored2) {
                }
                Intent i = new Intent(this, CrashActivity.class);
                i.putExtra("stack", sw.toString());
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
            } catch (Exception ignored) {
            }
            android.os.Process.killProcess(android.os.Process.myPid());
        });
    }
}
