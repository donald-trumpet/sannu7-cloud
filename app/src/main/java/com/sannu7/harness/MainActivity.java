package com.sannu7.harness;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Bundle;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import rikka.shizuku.Shizuku;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    static final String NL = String.valueOf((char) 10);
    TextView logView;
    TextView statusView;
    TextView liveView; // streaming tokens, shown as they arrive (GPT-style)
    EditText inputView;
    File rulesDir;
    File extDir;
    File configFile;
    CloudConfig cfg;
    CloudClient cloud;
    CloudClient.Window window;
    final Handler autoHandler = new Handler(Looper.getMainLooper());
    final Runnable autoRules = () -> runBg(() -> RuleEngine.applyRules(ctx()));
    final Runnable autoExt = () -> runBg(() -> RuleEngine.runExtensions(ctx()));
    FileObserver rulesObserver;
    FileObserver extObserver;

    protected void onCreate(Bundle b) {
        super.onCreate(b);
        File base = getExternalFilesDir(null);
        if (base == null) base = getFilesDir();
        rulesDir = new File(base, "rules");
        extDir = new File(base, "extensions");
        configFile = new File(base, "sannu7-cloud.json");
        seedExamples();
        try {
            reloadConfig(false);
        } catch (Throwable t) {
            // Never let config loading kill launch: fall back to built-in defaults.
            cfg = new CloudConfig();
            cloud = new CloudClient(cfg);
            window = new CloudClient.Window(4);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (14 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Sannu7 Cloud — thin client");
        title.setTextSize(22);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Phone sends text only (~1–10 KB/msg). Pages, search and commands run in the cloud — like the GPT app. No local scraping, no on-phone terminal by default.");
        root.addView(sub);

        statusView = new TextView(this);
        statusView.setTextSize(13);
        root.addView(statusView);

        liveView = new TextView(this);
        liveView.setTextSize(14);
        liveView.setMovementMethod(new ScrollingMovementMethod());
        liveView.setVisibility(View.GONE);
        root.addView(liveView, new LinearLayout.LayoutParams(-1, 0, 0.35f));

        inputView = new EditText(this);
        inputView.setHint("Message LLM, or a URL for Fetch, words for Search, a command for Terminal…");
        inputView.setSingleLine(false);
        inputView.setMinLines(2);
        root.addView(inputView);

        LinearLayout row1 = new LinearLayout(this);
        row1.addView(btn("Send (chat)", v -> doChat()));
        row1.addView(btn("Fetch URL", v -> doFetch()));
        root.addView(row1);
        LinearLayout row2 = new LinearLayout(this);
        row2.addView(btn("Search", v -> doSearch()));
        row2.addView(btn("Run terminal cmd", v -> doTerminal()));
        root.addView(row2);
        LinearLayout row2b = new LinearLayout(this);
        row2b.addView(btn("Research ×100 (type ×500 for 500)", v -> doResearch()));
        root.addView(row2b);
        LinearLayout row3 = new LinearLayout(this);
        row3.addView(btn("New chat", v -> { window.clear(); log("New chat. Window cleared — nothing old re-uploaded."); refreshStatus(); }));
        row3.addView(btn("Reload config", v -> { reloadConfig(true); log("Config reloaded. " + cfg.statusLine()); }));
        root.addView(row3);
        LinearLayout row4 = new LinearLayout(this);
        row4.addView(btn("Cloud setup help", v -> log(CloudConfig.helpText())));
        row4.addView(btn("Copy sannu7-cloud.json path", v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("sannu7-cloud.json", configFile.getAbsolutePath()));
            toast("sannu7-cloud.json path copied");
        }));
        root.addView(row4);

        TextView deviceHdr = new TextView(this);
        deviceHdr.setText("On-device (0 data):");
        root.addView(deviceHdr);
        LinearLayout row5 = new LinearLayout(this);
        row5.addView(btn("Apply rules", v -> runBg(() -> RuleEngine.applyRules(ctx()))));
        row5.addView(btn("Run extensions", v -> runBg(() -> RuleEngine.runExtensions(ctx()))));
        root.addView(row5);
        LinearLayout row6 = new LinearLayout(this);
        row6.addView(btn("Install APKs in folder", v -> runBg(() -> RuleEngine.installApksInFolder(ctx()))));
        row6.addView(btn("Shizuku: grant / status", v -> onShizukuButton()));
        root.addView(row6);

        logView = new TextView(this);
        logView.setMovementMethod(new ScrollingMovementMethod());
        ScrollView sc = new ScrollView(this);
        sc.addView(logView);
        root.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        refreshStatus();
        log("Ready — cloud thin client. " + cfg.statusLine());
        log(cloud.meterLine());
        log("Rules: " + countFiles(rulesDir, ".txt") + " txt, Extensions: " + countFiles(extDir, ".zip") + " zip");
        handleIntent(getIntent());
        try { startWatchers(); } catch (Throwable ignored) { }
        try { initShizuku(); } catch (Throwable ignored) { }
    }

    void reloadConfig(boolean announce) {
        cfg = CloudConfig.load(configFile);
        cloud = new CloudClient(cfg);
        // CLOUD-ONLY: no webcache dir on phone storage. Fetch/search/research
        // always go to the cloud (see CloudClient.fetchCached/searchCached).
        window = new CloudClient.Window(cfg.slidingWindow);
        if (announce) refreshStatus();
    }

    void refreshStatus() {
        runOnUiThread(() -> {
            if (statusView != null) statusView.setText(cfg.statusLine() + NL + cloud.meterLine()
                    + " | window " + window.size() + "/" + window.max);
        });
    }

    String input() {
        String s = inputView.getText().toString().trim();
        return s;
    }

    void doChat() {
        String s = input();
        if (s.isEmpty()) { toast("Type a message first"); return; }
        inputView.setText("");
        runBg(() -> {
            StringBuilder live = new StringBuilder();
            long[] lastUi = {0};
            setLive("AI: waiting for first token… (free models queue; tokens appear live once streaming)");
            try {
                window.add("user", s);
                String reply = cloud.chat(window.msgs(), delta -> {
                    live.append(delta);
                    long now = System.currentTimeMillis();
                    if (now - lastUi[0] >= 150) { // throttle: token-rate UI updates only
                        lastUi[0] = now;
                        String snap = live.toString();
                        setLive("AI: " + (snap.length() > 4000 ? snap.substring(snap.length() - 4000) : snap));
                    }
                });
                window.add("assistant", reply);
                log("You: " + s + NL + "AI: " + reply + NL + cloud.meterLine());
            } catch (Exception e) {
                log("Chat failed: " + e + NL + cloud.meterLine());
            } finally {
                setLive("");
            }
            refreshStatus();
        });
    }

    void doFetch() {
        String s = input();
        if (s.isEmpty()) { toast("Paste a URL, then tap Fetch URL"); return; }
        runBg(() -> {
            try {
                log("Fetch (r.jina.ai, cloud) " + s + NL + cloud.fetchCached(s) + NL + cloud.meterLine());
            } catch (Exception e) {
                log("Fetch failed: " + e + NL + cloud.meterLine());
            }
            refreshStatus();
        });
    }

    void doSearch() {
        String s = input();
        if (s.isEmpty()) { toast("Type search words, then tap Search"); return; }
        runBg(() -> {
            try {
                log("Search (s.jina.ai, cloud) " + s + NL + cloud.searchCached(s) + NL + cloud.meterLine());
            } catch (Exception e) {
                log("Search failed: " + e + NL + cloud.meterLine());
            }
            refreshStatus();
        });
    }

    void doResearch() {
        String s = input();
        if (s.isEmpty()) { toast("Type query (×100 default), or 500 <query>"); return; }
        int n = 100; String q = s;
        // accept "500 query", "x500 query", "×500 query"
        String t = s.replace('×', 'x').trim();
        if (t.startsWith("x") || t.startsWith("X")) t = t.substring(1).trim();
        int sp = t.indexOf(' ');
        if (sp > 0) {
            try { n = Integer.parseInt(t.substring(0, sp)); q = t.substring(sp + 1).trim(); } catch (Exception ignored) { }
        }
        final int nn = Math.max(1, Math.min(500, n));
        final String qq = q;
        runBg(() -> {
            try {
                log("Research x" + nn + " (cloud reads, 600 tok/page, cloud-only, no phone cache) " + qq);
                log(cloud.research(qq, nn, prog -> log(prog)) + NL + cloud.meterLine());
            } catch (Exception e) {
                log("Research failed: " + e + NL + cloud.meterLine());
            }
            refreshStatus();
        });
    }

    void doTerminal() {
        String s = input();
        if (s.isEmpty()) { toast("Type a command, then tap Run terminal cmd"); return; }
        runBg(() -> {
            try {
                log("$ (cloud terminal) " + s + NL + cloud.execRemote(s) + NL + cloud.meterLine());
            } catch (Exception e) {
                log("Terminal failed: " + e + NL + cloud.meterLine());
            }
            refreshStatus();
        });
    }

    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
    }

    void startWatchers() {
        try {
            rulesObserver = new FileObserver(rulesDir.getAbsolutePath(), FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO | FileObserver.CREATE | FileObserver.DELETE) {
                public void onEvent(int e, String path) {
                    scheduleRules();
                }
            };
            rulesObserver.startWatching();
            extObserver = new FileObserver(extDir.getAbsolutePath(), FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO | FileObserver.CREATE) {
                public void onEvent(int e, String path) {
                    if (path != null && path.toLowerCase().endsWith(".zip")) scheduleExt();
                }
            };
            extObserver.startWatching();
            log("Auto-apply ON: edited rule/extension files apply without taps. (sh rules go to the cloud terminal.)");
        } catch (Throwable e) {
            log("Auto-apply watcher failed: " + e);
        }
    }

    void scheduleRules() {
        autoHandler.removeCallbacks(autoRules);
        autoHandler.postDelayed(autoRules, 600);
    }

    void scheduleExt() {
        autoHandler.removeCallbacks(autoExt);
        autoHandler.postDelayed(autoExt, 600);
    }

    void initShizuku() {
        try {
            Shizuku.addBinderReceivedListenerSticky(() -> log("Shizuku binder received. Granted=" + shizukuGranted()));
            Shizuku.addRequestPermissionResultListener((code, result) -> log("Shizuku permission granted=" + (result == android.content.pm.PackageManager.PERMISSION_GRANTED)));
        } catch (Exception ignored) {
        }
        log("Shizuku: " + shizukuStatus());
    }

    boolean shizukuGranted() {
        try {
            return Shizuku.pingBinder() && (Shizuku.isPreV11() || Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED);
        } catch (Exception e) {
            return false;
        }
    }

    String shizukuStatus() {
        try {
            if (!Shizuku.pingBinder()) return "not running (open Shizuku app, start it, then tap Grant)";
            return shizukuGranted() ? "GRANTED - device rules run as shell uid 2000" : "running, not granted - tap Grant button";
        } catch (Exception e) {
            return "error " + e;
        }
    }

    void onShizukuButton() {
        try {
            if (!Shizuku.pingBinder()) {
                log("Shizuku not running. Open the Shizuku app and start it, then tap again.");
                return;
            }
            if (shizukuGranted()) {
                log("Shizuku GRANTED - device rules run elevated (uid 2000). Cloud fetch/search/terminal unaffected.");
                return;
            }
            log("Requesting Shizuku permission - approve in dialog...");
            Shizuku.requestPermission(42);
        } catch (Exception e) {
            log("Shizuku error: " + e);
        }
    }

    void handleIntent(Intent i) {
        if (i == null) return;
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        if (st != -999) {
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            log("APK install status=" + st + (msg == null ? "" : " " + msg));
        }
    }

    RuleEngine.Ctx ctx() {
        return new RuleEngine.Ctx(this, rulesDir, extDir, getFilesDir(), this::log).withCloud(cfg, cloud, window);
    }

    Button btn(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        int m = (int) (4 * getResources().getDisplayMetrics().density);
        lp.setMargins(m, m, m, m);
        b.setLayoutParams(lp);
        return b;
    }

    void runBg(Runnable r) {
        new Thread(r).start();
    }

    public void log(String s) {
        runOnUiThread(() -> {
            if (logView == null) return;
            String t = s + NL + "—" + NL + logView.getText().toString();
            if (t.length() > 20000) t = t.substring(0, 20000);
            logView.setText(t);
        });
    }

    void setLive(String s) {
        runOnUiThread(() -> {
            if (liveView == null) return;
            liveView.setText(s);
            liveView.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    void toast(String s) {
        runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    int countFiles(File d, String suffix) {
        File[] f = d.listFiles();
        if (f == null) return 0;
        int n = 0;
        for (File x : f) {
            if (x.isFile() && x.getName().toLowerCase().endsWith(suffix)) n++;
        }
        return n;
    }

    void seedExamples() {
        try {
            rulesDir.mkdirs();
            extDir.mkdirs();
            if (!configFile.exists()) {
                writeText(configFile, CloudConfig.defaultJson());
            }
            File rules = new File(rulesDir, "sannu7.txt");
            if (!rules.exists()) {
                String r = "# sannu7 CLOUD rules - device lines cost 0 data, network lines run in the cloud." + NL
                        + "# Lines starting with # are comments." + NL
                        + "toast Sannu7 cloud rules applied live" + NL
                        + "notify Sannu7: cloud rules applied" + NL
                        + "# fetch https://example.com" + NL
                        + "# search androidharness cloud terminal" + NL
                        + "# research 100 androidharness cloud terminal" + NL
                        + "# research 500 androidharness cloud terminal" + NL
                        + "# chat hello, keep it short" + NL
                        + "# sh ls -la   (runs on the CLOUD terminal VM, not this phone)" + NL
                        + "# cloudsh pwd" + NL
                        + "# localsh is DISABLED (cloud-only): use sh/cloudsh" + NL
                        + "# launch com.android.settings" + NL
                        + "# open https://example.com" + NL
                        + "# setting global always_finish_activities 0" + NL
                        + "# acc back" + NL;
                writeText(rules, r);
            }
            File readme = new File(extDir, "README.txt");
            if (!readme.exists()) {
                writeText(readme,
                        "Drop extension ZIPs here. Zip contains main.sh (FILENAME only is extracted; run on tap) and/or .apk files (installed on tap)." + NL
                        + "Drop .apk files here and tap Install APKs in folder." + NL
                        + "New zips auto-run when dropped. Rule edits auto-apply (no tap needed)." + NL
                        + "'sh' rules run on the cloud terminal (see sannu7-cloud.json), never locally, unless local_termux=true." + NL
                        + "CLOUD-ONLY: 'localsh' is disabled, no web cache is kept on this phone. All network work belongs in fetch/search/sh/cloudsh/chat (cloud)." + NL
                        + "Code extensions: zip with extension.dex + extension.txt (entry=<fully.qualified.Main>) implementing com.sannu7.harness.SannuExtension." + NL);
            }
        } catch (Throwable ignored) {
        }
    }

    static void writeText(File f, String s) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        o.write(s.getBytes(StandardCharsets.UTF_8));
        o.close();
    }
}
