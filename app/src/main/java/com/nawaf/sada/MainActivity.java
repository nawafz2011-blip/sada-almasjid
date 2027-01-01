package com.nawaf.sada;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity {
    static final int BG = 0xFF0F3D2E, CARD = 0xFF145240, GOLD = 0xFFE9B949, RED = 0xFFE0574A, INK = 0xFFF3EFE2, MUTE = 0xFFBCD3C6;
    static final int FS = 48000;

    // id, title, min, max, default, unit
    static final String[][] CTL = {
            {"mic", "صوت المايك", "0", "300", "70", "%"},
            {"rev", "التردد (ريفيرب)", "0", "100", "35", "%"},
            {"size", "حجم المكان", "0", "100", "50", "%"},
            {"echo", "الصدى", "0", "100", "20", "%"},
            {"time", "وقت الصدى", "80", "600", "250", " ms"},
            {"vol", "الصوت العام", "0", "150", "80", "%"},
    };
    static final String[] PRESET_NAMES = {"مسجد كبير", "قاعة", "خفيف"};
    static final int[][] PRESETS = { // rev,size,echo,time
            {60, 85, 30, 300}, {45, 55, 18, 220}, {25, 25, 8, 150}};

    Dsp dsp;
    volatile boolean running;
    SharedPreferences prefs;
    Button go;
    TextView status;
    ProgressBar meter;
    final SeekBar[] bars = new SeekBar[CTL.length];
    final TextView[] vals = new TextView[CTL.length];
    Switch anti, cam;
    final Handler ui = new Handler(Looper.getMainLooper());
    String deviceName = "";
    Button upd;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        prefs = getSharedPreferences("sada", MODE_PRIVATE);
        dsp = Engine.dsp();
        setContentView(buildUi());
        for (int i = 0; i < CTL.length; i++) apply(i);
        dsp.antiFeedback = anti.isChecked();
    }

    volatile boolean updating;

    void checkUpdate() {
        if (updating) return;
        new Thread(() -> {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                        "https://api.github.com/repos/nawafz2011-blip/sada-almasjid/releases/latest").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                java.io.InputStream is = c.getInputStream();
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int r;
                while ((r = is.read(buf)) > 0) bo.write(buf, 0, r);
                is.close();
                org.json.JSONObject j = new org.json.JSONObject(bo.toString("UTF-8"));
                int latest = Integer.parseInt(j.getString("tag_name").replaceAll("\\D", ""));
                String url = j.getJSONArray("assets").getJSONObject(0).getString("browser_download_url");
                long mine = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
                if (latest > mine) ui.post(() -> autoUpdate(url));
            } catch (Exception ignored) {}
        }).start();
    }

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(2), stroke);
        return g;
    }

    View buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(18), dp(22), dp(18), dp(40));
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText("صدى المسجد");
        title.setTextColor(INK);
        title.setTextSize(34);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        TextView sub = text("تكلّم في المايك، ويطلع صوتك بصدى على السماعة.", 15, MUTE);
        root.addView(sub);

        upd = new Button(this);
        upd.setAllCaps(false);
        upd.setTextColor(BG);
        upd.setTextSize(17);
        upd.setTypeface(Typeface.DEFAULT_BOLD);
        upd.setBackground(round(GOLD, 14, 0));
        upd.setVisibility(View.GONE);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-1, dp(52));
        ulp.setMargins(0, dp(14), 0, 0);
        root.addView(upd, ulp);

        LinearLayout stage = new LinearLayout(this);
        stage.setOrientation(LinearLayout.VERTICAL);
        stage.setGravity(Gravity.CENTER_HORIZONTAL);
        stage.setBackground(round(CARD, 22, 0));
        stage.setPadding(dp(18), dp(22), dp(18), dp(18));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(0, dp(18), 0, dp(18));
        root.addView(stage, slp);

        go = new Button(this);
        go.setText("ابدأ");
        go.setTextSize(26);
        go.setTypeface(Typeface.DEFAULT_BOLD);
        go.setTextColor(BG);
        go.setAllCaps(false);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(GOLD);
        go.setBackground(circle);
        go.setOnClickListener(v -> { if (running) stopAudio(); else startAudio(); });
        stage.addView(go, new LinearLayout.LayoutParams(dp(170), dp(170)));

        meter = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        meter.setMax(100);
        meter.setProgressTintList(android.content.res.ColorStateList.valueOf(GOLD));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, dp(14));
        mlp.setMargins(0, dp(16), 0, 0);
        stage.addView(meter, mlp);

        status = text("اضغط «ابدأ». الأفضل سماعة أذن أو سماعة بعيدة عن المايك.", 15, MUTE);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, -2);
        stlp.setMargins(0, dp(10), 0, 0);
        stage.addView(status, stlp);

        anti = new Switch(this);
        anti.setText("منع الصفير");
        anti.setTextColor(INK);
        anti.setTextSize(18);
        anti.setTypeface(Typeface.DEFAULT_BOLD);
        anti.setChecked(prefs.getBoolean("anti", true));
        anti.setThumbTintList(android.content.res.ColorStateList.valueOf(GOLD));
        anti.setOnCheckedChangeListener((c, on) -> {
            dsp.antiFeedback = on;
            prefs.edit().putBoolean("anti", on).apply();
        });
        anti.setPadding(0, dp(8), 0, dp(8));
        root.addView(anti, new LinearLayout.LayoutParams(-1, dp(56)));

        cam = new Switch(this);
        cam.setText("وضع الكاميرا (يكمل وأنت تصوّر)");
        cam.setTextColor(INK);
        cam.setTextSize(18);
        cam.setTypeface(Typeface.DEFAULT_BOLD);
        cam.setChecked(prefs.getBoolean("cam", false));
        cam.setThumbTintList(android.content.res.ColorStateList.valueOf(GOLD));
        cam.setOnCheckedChangeListener((c, on) -> {
            prefs.edit().putBoolean("cam", on).apply();
            if (running) { stopAudio(); startAudio(); }
        });
        cam.setPadding(0, dp(8), 0, dp(8));
        root.addView(cam, new LinearLayout.LayoutParams(-1, dp(56)));
        root.addView(text("شغّله إذا تبي الصدى يكمل وأنت تصوّر فيديو بالكاميرا. التأخير يزيد شوي.", 13, MUTE));

        LinearLayout pr = new LinearLayout(this);
        pr.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(-1, -2);
        prlp.setMargins(0, dp(6), 0, dp(14));
        root.addView(pr, prlp);
        for (int p = 0; p < PRESET_NAMES.length; p++) {
            Button pb = new Button(this);
            pb.setText(PRESET_NAMES[p]);
            pb.setAllCaps(false);
            pb.setTextColor(INK);
            pb.setTextSize(16);
            pb.setBackground(round(Color.TRANSPARENT, 12, GOLD));
            final int idx = p;
            pb.setOnClickListener(v -> preset(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
            lp.setMargins(dp(4), 0, dp(4), 0);
            pr.addView(pb, lp);
        }

        for (int i = 0; i < CTL.length; i++) {
            final int idx = i;
            String[] c = CTL[i];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = text(c[1], 17, INK);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            vals[i] = text("", 17, GOLD);
            row.addView(vals[i]);
            root.addView(row);
            SeekBar sb = new SeekBar(this);
            int min = Integer.parseInt(c[2]), max = Integer.parseInt(c[3]);
            sb.setMax(max - min);
            sb.setProgress(prefs.getInt(c[0], Integer.parseInt(c[4])) - min);
            sb.setProgressTintList(android.content.res.ColorStateList.valueOf(GOLD));
            sb.setThumbTintList(android.content.res.ColorStateList.valueOf(GOLD));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean u) { apply(idx); }
                public void onStartTrackingTouch(SeekBar s) {}
                public void onStopTrackingTouch(SeekBar s) {
                    prefs.edit().putInt(CTL[idx][0], value(idx)).apply();
                }
            });
            bars[i] = sb;
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(44));
            blp.setMargins(0, 0, 0, dp(10));
            root.addView(sb, blp);
        }

        TextView tips = text("نصيحة: الصفير يصير إذا المايك قريب من السماعة. بعّد السماعة، أو نزّل صوت المايك، أو شغّل «منع الصفير».", 14, MUTE);
        tips.setBackground(round(CARD, 16, 0));
        tips.setPadding(dp(14), dp(12), dp(14), dp(12));
        root.addView(tips);
        return sv;
    }

    TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    int value(int i) { return bars[i].getProgress() + Integer.parseInt(CTL[i][2]); }

    void apply(int i) {
        int v = value(i);
        vals[i].setText(v + CTL[i][5]);
        switch (CTL[i][0]) {
            case "mic": dsp.micGain = v / 100f; break;
            case "rev": dsp.revWet = v / 100f; break;
            case "size": dsp.roomSize = v / 100f; break;
            case "echo": dsp.echoWet = v / 100f; break;
            case "time": dsp.echoMs = v; break;
            case "vol": dsp.outVol = v / 100f; break;
        }
    }

    void preset(int p) {
        String[] ids = {"rev", "size", "echo", "time"};
        SharedPreferences.Editor e = prefs.edit();
        for (int k = 0; k < ids.length; k++)
            for (int i = 0; i < CTL.length; i++)
                if (CTL[i][0].equals(ids[k])) {
                    bars[i].setProgress(PRESETS[p][k] - Integer.parseInt(CTL[i][2]));
                    e.putInt(ids[k], PRESETS[p][k]);
                }
        e.apply();
    }

    void showUpd(String t, View.OnClickListener l) {
        upd.setText(t);
        upd.setVisibility(View.VISIBLE);
        upd.setOnClickListener(l);
    }

    void autoUpdate(String url) {
        if (updating) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            showUpd("⬇ فيه تحديث — اضغط واسمح للتطبيق يحدّث نفسه (مرة وحدة)", v -> {
                try {
                    startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            android.net.Uri.parse("package:" + getPackageName())));
                } catch (Exception ignored) {}
            });
            return;
        }
        updating = true;
        showUpd("⬇ جاري تنزيل التحديث…", null);
        new Thread(() -> {
            try {
                android.content.pm.PackageInstaller pi = getPackageManager().getPackageInstaller();
                android.content.pm.PackageInstaller.SessionParams p = new android.content.pm.PackageInstaller.SessionParams(
                        android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                if (Build.VERSION.SDK_INT >= 31)
                    p.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                int id = pi.createSession(p);
                android.content.pm.PackageInstaller.Session ses = pi.openSession(id);
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                int total = c.getContentLength();
                java.io.InputStream in = c.getInputStream();
                java.io.OutputStream out = ses.openWrite("app.apk", 0, total > 0 ? total : -1);
                byte[] buf = new byte[65536];
                int r, got = 0, lastPct = -1;
                while ((r = in.read(buf)) > 0) {
                    out.write(buf, 0, r);
                    got += r;
                    if (total > 0) {
                        int pct = got * 100 / total;
                        if (pct != lastPct) { lastPct = pct; final int pp = pct; ui.post(() -> upd.setText("⬇ جاري تنزيل التحديث… " + pp + "%")); }
                    }
                }
                ses.fsync(out);
                out.close();
                in.close();
                android.content.Intent cb = new android.content.Intent(this, MainActivity.class).setAction("SADA_INSTALL");
                int fl = PendingIntentFlags();
                android.app.PendingIntent pend = android.app.PendingIntent.getActivity(this, 7, cb, fl);
                ses.commit(pend.getIntentSender());
                ses.close();
                ui.post(() -> upd.setText("⬇ جاري تثبيت التحديث…"));
            } catch (Exception e) {
                updating = false;
                final String m = e.getClass().getSimpleName();
                ui.post(() -> showUpd("⚠ ما قدر يحدّث (" + m + ") — اضغط للمحاولة", v -> checkUpdate()));
            }
        }).start();
    }

    int PendingIntentFlags() {
        int f = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) f |= android.app.PendingIntent.FLAG_MUTABLE;
        return f;
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        if (!"SADA_INSTALL".equals(intent.getAction())) return;
        int st = intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999);
        if (st == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
            android.content.Intent confirm = intent.getParcelableExtra(android.content.Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(confirm); } catch (Exception ignored) {}
            }
            showUpd("⬇ اضغط «تحديث» في النافذة اللي طلعت", null);
        } else if (st != android.content.pm.PackageInstaller.STATUS_SUCCESS) {
            updating = false;
            String m = intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE);
            showUpd("⚠ ما تم التحديث" + (m != null ? " (" + m + ")" : "") + " — اضغط للمحاولة", v -> checkUpdate());
        }
    }

    void startAudio() {
        java.util.ArrayList<String> need = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("askedNotif", false)) {
            need.add("android.permission.POST_NOTIFICATIONS");
            prefs.edit().putBoolean("askedNotif", true).apply();
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 1);
            return;
        }
        Engine.cameraMode = cam.isChecked();
        android.content.Intent it = new android.content.Intent(this, AudioService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(it); else startService(it);
        showRunning(true);
    }

    void stopAudio() {
        stopService(new android.content.Intent(this, AudioService.class));
        Engine.stop();
        showRunning(false);
        status.setText("متوقف.");
    }

    void showRunning(boolean on) {
        running = on;
        go.setText(on ? "إيقاف" : "ابدأ");
        ((GradientDrawable) go.getBackground()).setColor(on ? RED : GOLD);
        go.setTextColor(on ? Color.WHITE : BG);
        if (on) { ui.removeCallbacks(meterTick); ui.post(meterTick); } else meter.setProgress(0);
    }

    final Runnable meterTick = new Runnable() {
        public void run() {
            if (!running) return;
            if (!Engine.running && Engine.error != null) {
                String e = Engine.error;
                stopAudio();
                status.setText(e);
                return;
            }
            meter.setProgress((int) Math.min(100, dsp.level * 110));
            status.setText(dsp.ducking ? "⚠ فيه صفير، خفّضت الصوت تلقائيًا" : "شغّال: " + Engine.deviceName);
            ui.postDelayed(this, 60);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        showRunning(Engine.running);
        checkUpdate();
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(meterTick);
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] res) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startAudio();
        else status.setText("لازم تسمح للتطبيق يستخدم المايك.");
    }
}
