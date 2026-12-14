package com.sannu7.harness;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shows the crash stack trace so it can be screenshotted and sent back for fixing. */
public class CrashActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setTextSize(12);
        t.setText("Sannu7 Cloud crashed — screenshot this and send it back:\n\n" + getIntent().getStringExtra("stack"));
        t.setTextIsSelectable(true);
        ScrollView sc = new ScrollView(this);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        sc.setPadding(pad, pad, pad, pad);
        sc.addView(t);
        setContentView(sc);
    }
}
