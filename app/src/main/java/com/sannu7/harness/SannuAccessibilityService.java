package com.sannu7.harness;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;

public class SannuAccessibilityService extends AccessibilityService {
    static volatile SannuAccessibilityService instance;
    static volatile String pending;
    final Handler handler = new Handler(Looper.getMainLooper());
    final Runnable poll = new Runnable() {
        public void run() {
            String a = pending;
            pending = null;
            if (a != null) {
                int act = 0;
                if (a.equals("back")) act = GLOBAL_ACTION_BACK;
                else if (a.equals("home")) act = GLOBAL_ACTION_HOME;
                else if (a.equals("recents")) act = GLOBAL_ACTION_RECENTS;
                else if (a.equals("notifications")) act = GLOBAL_ACTION_NOTIFICATIONS;
                if (act != 0) performGlobalAction(act);
            }
            handler.postDelayed(this, 250);
        }
    };

    public static boolean request(String a) {
        if (instance == null) return false;
        pending = a;
        return true;
    }

    protected void onServiceConnected() {
        instance = this;
        handler.postDelayed(poll, 250);
    }

    public void onAccessibilityEvent(AccessibilityEvent e) {
    }

    public void onInterrupt() {
    }

    public void onDestroy() {
        handler.removeCallbacks(poll);
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
