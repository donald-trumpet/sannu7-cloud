package com.sannu7.harness;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Shows the crash stack trace so it can be screenshotted and sent back for fixing. */
public class CrashActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final String stack = getIntent().getStringExtra("stack");
        TextView t = new TextView(this);
        t.setTextSize(12);
        t.setText("Sannu7 Cloud crashed — tap Copy stack (top), then paste it into the chat:\n\n" + stack);
        t.setTextIsSelectable(true);
        ScrollView sc = new ScrollView(this);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        sc.setPadding(pad, pad, pad, pad);
        sc.addView(t);
        Button copy = new Button(this);
        copy.setText("Copy stack");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("crash", stack));
            Toast.makeText(this, "Crash stack copied — paste it in chat", Toast.LENGTH_LONG).show();
        });
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(copy);
        root.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }
}
