package com.sannu7.harness;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import rikka.shizuku.Shizuku;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class RuleEngine {
    static final String NL = String.valueOf((char) 10);
    static int notifId = 100;

    public static class Ctx {
        public final Activity act;
        public final File rulesDir;
        public final File extDir;
        public final File filesDir;
        public final Consumer<String> log;
        public CloudConfig cfg;
        public CloudClient cloud;
        public CloudClient.Window window;

        public Ctx(Activity a, File r, File e, File f, Consumer<String> l) {
            act = a;
            rulesDir = r;
            extDir = e;
            filesDir = f;
            log = l;
        }

        public Ctx withCloud(CloudConfig c, CloudClient cl, CloudClient.Window w) {
            cfg = c; cloud = cl; window = w;
            return this;
        }

        public void say(String s) {
            log.accept(s);
        }
    }

    public static void applyRules(Ctx c) {
        File[] files = listBySuffix(c.rulesDir, ".txt");
        if (files.length == 0) {
            c.say("No rule files yet. Folder: " + c.rulesDir.getAbsolutePath());
            return;
        }
        int done = 0;
        for (File f : files) {
            c.say("== " + f.getName());
            for (String raw : readLines(f)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                try {
                    applyLine(c, line);
                    done++;
                } catch (Exception e) {
                    c.say("ERR " + line + " -> " + e);
                }
            }
        }
        c.say("Applied " + done + " rules. No rebuild needed.");
    }

    static void applyLine(Ctx c, String line) throws Exception {
        int sp = line.indexOf(' ');
        String cmd = sp < 0 ? line : line.substring(0, sp);
        String rest = sp < 0 ? "" : line.substring(sp + 1).trim();
        if (cmd.equals("toast")) {
            c.act.runOnUiThread(() -> Toast.makeText(c.act, rest, Toast.LENGTH_SHORT).show());
            c.say("toast: " + rest);
        } else if (cmd.equals("notify")) {
            notify(c, rest);
            c.say("notified: " + rest);
        } else if (cmd.equals("launch")) {
            Intent i = c.act.getPackageManager().getLaunchIntentForPackage(rest);
            if (i == null) {
                c.say("launch failed, app not found: " + rest);
            } else {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.act.startActivity(i);
                c.say("launched " + rest);
            }
        } else if (cmd.equals("open")) {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(rest));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.act.startActivity(i);
            c.say("opened " + rest);
        } else if (cmd.equals("setting")) {
            applySetting(c, rest);
        } else if (cmd.equals("fetch")) {
            if (c.cloud == null) { c.say("fetch unavailable: cloud not initialised"); return; }
            c.say("fetch (cloud r.jina.ai)> " + rest + NL + c.cloud.fetchCached(rest) + NL + c.cloud.meterLine());
        } else if (cmd.equals("search")) {
            if (c.cloud == null) { c.say("search unavailable: cloud not initialised"); return; }
            c.say("search (cloud s.jina.ai)> " + rest + NL + c.cloud.searchCached(rest) + NL + c.cloud.meterLine());
        } else if (cmd.equals("research")) {
            if (c.cloud == null) { c.say("research unavailable: cloud not initialised"); return; }
            int n = 100; String q = rest;
            int sp2 = rest.indexOf(' ');
            if (sp2 > 0) {
                try { n = Integer.parseInt(rest.substring(0, sp2).trim()); q = rest.substring(sp2 + 1).trim(); }
                catch (Exception ignored) { }
            }
            final int nn = n; final String qq = q;
            c.say("research x" + nn + " (cloud)> " + qq + NL
                    + c.cloud.research(qq, nn, s -> c.say(s)) + NL + c.cloud.meterLine());
        } else if (cmd.equals("chat")) {
            if (c.cloud == null || c.window == null) { c.say("chat unavailable: cloud not initialised"); return; }
            c.window.add("user", rest);
            String reply = c.cloud.chat(c.window.msgs());
            c.window.add("assistant", reply);
            c.say("chat> " + rest + NL + reply + NL + c.cloud.meterLine());
        } else if (cmd.equals("cloudsh")) {
            if (c.cloud == null) { c.say("cloudsh unavailable: cloud not initialised"); return; }
            c.say("cloudsh (remote terminal)> " + rest + NL + c.cloud.execRemote(rest) + NL + c.cloud.meterLine());
        } else if (cmd.equals("sh")) {
            // CLOUD-ONLY (always): sh runs on the remote terminal VM, never on
            // this phone, regardless of local_termux in sannu7-cloud.json.
            // No local fallback: an unconfigured terminal is an error, not a
            // silent on-device shell touching phone storage.
            if (c.cloud == null) { c.say("sh unavailable: cloud not initialised (cloud-only, no local fallback)"); return; }
            if (c.cfg == null || c.cfg.terminalEndpoint.trim().isEmpty()) {
                c.say("sh cloud-only: terminal_endpoint NOT SET in sannu7-cloud.json — set it (see Cloud setup help). No local shell will run."); return;
            }
            c.say("sh -> cloud terminal> " + rest + NL + c.cloud.execRemote(rest) + NL + c.cloud.meterLine());
        } else if (cmd.equals("localsh")) {
            // Cloud-only mode: on-device shell is disabled on purpose.
            c.say("localsh DISABLED (cloud-only mode): use 'sh' / 'cloudsh' so commands run on the cloud terminal, never on this phone."); return;
        } else if (cmd.equals("acc")) {
            boolean ok = SannuAccessibilityService.request(rest);
            c.say(ok ? "accessibility queued: " + rest : "accessibility OFF - enable Sannu7 in Settings, Accessibility");
        } else if (cmd.equals("sleep")) {
            long ms = 0;
            try {
                ms = Long.parseLong(rest);
            } catch (Exception ignored) {
            }
            if (ms > 0) Thread.sleep(Math.min(ms, 10000));
        } else if (cmd.equals("installapk")) {
            File apk = new File(rest);
            if (!apk.isAbsolute()) apk = new File(c.rulesDir, rest);
            installApk(c, apk);
        } else {
            c.say("unknown rule: " + line);
        }
    }

    static void applySetting(Ctx c, String rest) {
        String[] parts = rest.split(" ", 3);
        if (parts.length < 3) {
            c.say("setting needs: setting <global|secure|system> <key> <value>");
            return;
        }
        String ns = parts[0];
        String key = parts[1];
        String val = parts[2];
        if (!val.contains(" ") && !val.contains("\"") && !val.contains("'")) {
            String sz = execShizuku("settings put " + ns + " " + key + " " + val, null);
            if (sz != null) {
                c.say("setting via shizuku " + ns + " " + key + " = " + val);
                return;
            }
        }
        try {
            if (ns.equals("global")) Settings.Global.putString(c.act.getContentResolver(), key, val);
            else if (ns.equals("secure")) Settings.Secure.putString(c.act.getContentResolver(), key, val);
            else if (ns.equals("system")) Settings.System.putString(c.act.getContentResolver(), key, val);
            else {
                c.say("setting ns must be global, secure or system");
                return;
            }
            c.say("setting set " + ns + " " + key + " = " + val);
        } catch (SecurityException e) {
            c.say("setting needs permission (WRITE_SETTINGS or Shizuku): " + ns + " " + key);
        }
    }

    static void notify(Ctx c, String text) {
        NotificationManager nm = (NotificationManager) c.act.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("sannu7", "Sannu7", NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(ch);
        }
        Notification n = new Notification.Builder(c.act, "sannu7")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Sannu7")
                .setContentText(text)
                .build();
        try {
            nm.notify(notifId++, n);
        } catch (SecurityException e) {
            c.say("notify blocked by system");
        }
    }

    public static void runExtensions(Ctx c) {
        File[] zips = listBySuffix(c.extDir, ".zip");
        if (zips.length == 0) {
            c.say("No extension zips in " + c.extDir.getAbsolutePath());
            return;
        }
        for (File zip : zips) {
            String base = zip.getName().substring(0, zip.getName().length() - 4);
            File dest = new File(new File(c.filesDir, "ext"), base);
            c.say("== extension " + zip.getName());
            try {
                extractZip(c, zip, dest);
            } catch (Exception e) {
                c.say("extract failed: " + e);
                continue;
            }
            File main = new File(dest, "main.sh");
            if (main.exists()) c.say(execShell("sh " + main.getAbsolutePath(), dest));
            File dex = new File(dest, "extension.dex");
            if (dex.exists()) runDexExtension(c, dex, dest);
            List<File> apks = new ArrayList<>();
            collect(dest, ".apk", apks);
            for (File apk : apks) installApk(c, apk);
        }
        c.say("Extensions done.");
    }

    public static void installApksInFolder(Ctx c) {
        List<File> apks = new ArrayList<>();
        collect(c.extDir, ".apk", apks);
        collect(c.rulesDir, ".apk", apks);
        File extRoot = new File(c.filesDir, "ext");
        if (extRoot.exists()) collect(extRoot, ".apk", apks);
        if (apks.isEmpty()) {
            c.say("No .apk files in extensions or rules folders.");
            return;
        }
        for (File apk : apks) installApk(c, apk);
    }

    static void installApk(Ctx c, File apk) {
        try {
            if (!apk.exists()) {
                c.say("APK not found: " + apk);
                return;
            }
            PackageInstaller pi = c.act.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            int sid = pi.createSession(params);
            PackageInstaller.Session session = pi.openSession(sid);
            OutputStream out = session.openWrite("base", 0, apk.length());
            FileInputStream in = new FileInputStream(apk);
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) != -1) out.write(b, 0, n);
            in.close();
            session.fsync(out);
            out.close();
            Intent i = new Intent(c.act, MainActivity.class);
            i.setAction("com.sannu7.INSTALL_RESULT");
            PendingIntent pending = PendingIntent.getActivity(c.act, sid, i, 0);
            session.commit(pending.getIntentSender());
            session.close();
            c.say("Install requested: " + apk.getName() + " - confirm in the system dialog.");
        } catch (Exception e) {
            c.say("install failed " + apk.getName() + ": " + e);
        }
    }

    static void extractZip(Ctx c, File zip, File dest) throws Exception {
        dest.mkdirs();
        String destPath = dest.getCanonicalPath();
        ZipInputStream zin = new ZipInputStream(new FileInputStream(zip));
        ZipEntry e;
        while ((e = zin.getNextEntry()) != null) {
            File out = new File(dest, e.getName());
            if (!out.getCanonicalPath().startsWith(destPath)) {
                c.say("skip unsafe zip entry: " + e.getName());
                continue;
            }
            if (e.isDirectory()) {
                out.mkdirs();
                continue;
            }
            File parent = out.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(out);
            byte[] b = new byte[8192];
            int n;
            while ((n = zin.read(b)) != -1) fos.write(b, 0, n);
            fos.close();
        }
        zin.close();
    }

    static String execShell(String cmd, File workDir) {
        String sz = execShizuku(cmd, workDir);
        if (sz != null) return sz;
        try {
            ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd);
            if (workDir != null) pb.directory(workDir);
            pb.redirectErrorStream(true);
            return readProcess(pb.start());
        } catch (Exception e) {
            return "sh failed: " + e;
        }
    }

    static String execShizuku(String cmd, File workDir) {
        try {
            if (!Shizuku.pingBinder()) return null;
            if (!(Shizuku.isPreV11() || Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED)) return null;
            // Shizuku.newProcess is private in api 13.1.5 — call it reflectively
            // so elevated (uid 2000) execution still works; any failure falls back to local sh.
            java.lang.reflect.Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            Process p = (Process) m.invoke(null, new String[]{"/system/bin/sh", "-c", cmd}, null, workDir == null ? null : workDir.getAbsolutePath());
            return "[shizuku uid2000] " + readProcess(p);
        } catch (Exception e) {
            return null;
        }
    }

    static String readProcess(Process p) {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try {
                    InputStream in = p.getInputStream();
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = in.read(b)) != -1) {
                        synchronized (buf) {
                            int room = 65536 - buf.size();
                            if (room <= 0) break;
                            buf.write(b, 0, Math.min(n, room));
                        }
                    }
                } catch (Exception ignored) {
                }
            });
            reader.start();
            boolean finished = p.waitFor(25, TimeUnit.SECONDS);
            if (!finished) {
                p.destroy();
                p.waitFor(2, TimeUnit.SECONDS);
            }
            reader.join(1000);
            String out;
            synchronized (buf) {
                out = new String(buf.toByteArray(), StandardCharsets.UTF_8).trim();
            }
            return "exit=" + p.exitValue() + NL + out;
        } catch (Exception e) {
            return "sh failed: " + e;
        }
    }

    static void runDexExtension(Ctx c, File dex, File dir) {
        try {
            String entry = "com.sannu7.ext.Main";
            File cfg = new File(dir, "extension.txt");
            if (cfg.exists()) {
                for (String l : readLines(cfg)) {
                    String t = l.trim();
                    if (t.startsWith("entry=")) entry = t.substring(6).trim();
                }
            }
            File opt = new File(dir, "odex");
            opt.mkdirs();
            dalvik.system.DexClassLoader loader = new dalvik.system.DexClassLoader(dex.getAbsolutePath(), opt.getAbsolutePath(), null, c.act.getClassLoader());
            Class<?> clazz = loader.loadClass(entry);
            Object inst = clazz.getDeclaredConstructor().newInstance();
            if (inst instanceof SannuExtension) {
                String r = ((SannuExtension) inst).run(c);
                c.say("extension " + entry + " -> " + r);
            } else {
                c.say("extension class does not implement SannuExtension: " + entry);
            }
        } catch (Exception e) {
            c.say("dex extension failed: " + e);
        }
    }

    static List<String> readLines(File f) {
        List<String> lines = new ArrayList<>();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) lines.add(line);
            r.close();
        } catch (Exception ignored) {
        }
        return lines;
    }

    static File[] listBySuffix(File dir, String suffix) {
        File[] all = dir.listFiles();
        if (all == null) return new File[0];
        List<File> out = new ArrayList<>();
        for (File f : all) {
            if (f.isFile() && f.getName().toLowerCase().endsWith(suffix)) out.add(f);
        }
        File[] arr = out.toArray(new File[0]);
        Arrays.sort(arr);
        return arr;
    }

    static void collect(File dir, String suffix, List<File> out) {
        if (dir == null || !dir.exists()) return;
        if (dir.isFile()) {
            if (dir.getName().toLowerCase().endsWith(suffix)) out.add(dir);
            return;
        }
        File[] all = dir.listFiles();
        if (all == null) return;
        Arrays.sort(all);
        for (File f : all) collect(f, suffix, out);
    }
}
