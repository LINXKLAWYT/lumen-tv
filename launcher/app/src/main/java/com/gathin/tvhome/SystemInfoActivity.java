package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.Inet4Address;
import java.util.Locale;

/**
 * Lumen TV: "Estado de la tele" — the TV's specs and live memory, storage, core speeds and temperature.
 * Android 8+ does not let an app read system-wide CPU use or other apps' memory, so those stay in the desktop app.
 * Everything here is read locally once a second while the screen is open; nothing leaves the TV.
 */
public final class SystemInfoActivity extends Activity {
    private static final int BG = 0xFF07070B, CARD = 0x14FFFFFF, LINE = 0x22FFFFFF, DIM = 0xFFA1A1B3, ACCENT = 0xFFFF3B5C;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float dp;
    private Meter ram, disk, cpu, temp;
    private TextView uptime;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 1000); }
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        dp = getResources().getDisplayMetrics().density;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        // Nothing on this screen takes focus, so the ScrollView itself does: Up and Down scroll the page.
        scroll.setFocusable(true);
        scroll.setFocusableInTouchMode(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(px(64), px(36), px(64), px(36));
        scroll.addView(page);

        page.addView(text(getString(R.string.lumen_status_title), 34, Color.WHITE, false));
        TextView lead = text(getString(R.string.lumen_status_lead), 15, DIM, false);
        lead.setPadding(0, px(4), 0, px(22));
        page.addView(lead);

        LinearLayout meters = new LinearLayout(this);
        meters.setOrientation(LinearLayout.HORIZONTAL);
        ram = new Meter(getString(R.string.lumen_status_ram));
        disk = new Meter(getString(R.string.lumen_status_storage));
        cpu = new Meter(getString(R.string.lumen_status_cpu));
        temp = new Meter(getString(R.string.lumen_status_temp));
        for (Meter m : new Meter[]{ram, disk, cpu, temp}) meters.addView(m.root, weighted());
        page.addView(meters);

        LinearLayout specs = card();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(18);
        page.addView(specs, lp);
        specs.addView(text(getString(R.string.lumen_status_specs), 19, Color.WHITE, true));
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        DisplayMetrics real = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(real);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        row(specs, R.string.lumen_status_tv, (Build.MANUFACTURER + " " + Build.MODEL).trim());
        row(specs, R.string.lumen_status_device, Build.DEVICE);
        row(specs, R.string.lumen_status_android, "Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        row(specs, R.string.lumen_status_patch, Build.VERSION.SECURITY_PATCH);
        row(specs, R.string.lumen_status_cpu_model, Build.HARDWARE + " · " + Runtime.getRuntime().availableProcessors() + " " + getString(R.string.lumen_status_cores));
        row(specs, R.string.lumen_status_ram, size(mi.totalMem));
        row(specs, R.string.lumen_status_storage, size(fs.getTotalBytes()));
        row(specs, R.string.lumen_status_screen, real.widthPixels + " × " + real.heightPixels + " · " + real.densityDpi + " dpi");
        row(specs, R.string.lumen_status_ip, ip());
        row(specs, R.string.lumen_status_build, Build.DISPLAY);
        row(specs, R.string.lumen_status_app, "Lumen TV " + Updater.installedVersion(this));
        uptime = text("", 14, DIM, false);
        uptime.setPadding(0, px(14), 0, 0);
        specs.addView(uptime);
        setContentView(scroll);
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }

    private void refresh() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long used = mi.totalMem - available(mi);
        ram.set(100f * used / Math.max(1, mi.totalMem), size(used) + " / " + size(mi.totalMem), 75, 90);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        long total = fs.getTotalBytes(), free = fs.getAvailableBytes();
        disk.set(100f * (total - free) / Math.max(1, total), size(total - free) + " / " + size(total), 80, 92);
        // Core speeds: what an app may still read about the processor's load.
        int cores = Runtime.getRuntime().availableProcessors();
        long cur = 0, max = 0;
        for (int i = 0; i < cores; i++) {
            cur += readLong("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
            max += readLong("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
        }
        if (max > 0) {
            // The speed itself, not a percentage: many TV chips run at a fixed clock, and "100 %" would read as overload.
            cpu.set(100f * cur / max, getString(R.string.lumen_status_cpu_max, max / 1000 / Math.max(1, cores)), 101, 101);
            cpu.value.setText(String.format(Locale.ROOT, "%d MHz", cur / 1000 / Math.max(1, cores)));
        }
        else cpu.unavailable(getString(R.string.lumen_status_na));
        float t = maxTemp();
        if (t > 0) temp.set(t, String.format(Locale.ROOT, "%.0f °C", t), 65, 80);
        else temp.unavailable(getString(R.string.lumen_status_na));
        long s = SystemClock.elapsedRealtime() / 1000;
        uptime.setText(getString(R.string.lumen_status_uptime, s / 3600, (s % 3600) / 60));
    }

    /**
     * What new apps can really get: the kernel's own MemAvailable, the figure the desktop app shows too.
     * ActivityManager's availMem counts the whole file cache as free, part of which cannot be given back, so on a
     * 2 GB Sony it read 61 % in use when the kernel said 79 %.
     */
    private static long available(ActivityManager.MemoryInfo mi) {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"))) {
            for (String line; (line = r.readLine()) != null; )
                if (line.startsWith("MemAvailable:")) return Long.parseLong(line.replaceAll("\\D", "")) * 1024;
        } catch (Exception ignored) {
            // kept from apps on this firmware: Android's estimate below
        }
        return mi.availMem;
    }

    private float maxTemp() {
        float best = 0;
        File[] zones = new File("/sys/class/thermal").listFiles((d, n) -> n.startsWith("thermal_zone"));
        if (zones == null) return 0;
        for (File z : zones) {
            long v = readLong(new File(z, "temp").getPath());
            float c = v > 200 ? v / 1000f : v;
            if (c > 10 && c < 130 && c > best) best = c;
        }
        return best;
    }

    private static long readLong(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            String line = r.readLine();
            return line == null ? 0 : Long.parseLong(line.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private String ip() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null) for (LinkAddress a : lp.getLinkAddresses())
                if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
        } catch (Exception ignored) {
            // no network permission edge cases: show a dash
        }
        return "—";
    }

    private static String size(long bytes) {
        double gb = bytes / 1073741824.0;
        return gb >= 1 ? String.format(Locale.ROOT, "%.1f GB", gb) : String.format(Locale.ROOT, "%.0f MB", bytes / 1048576.0);
    }

    // ---------------------------------------------------------------- small view helpers

    private int px(float v) { return Math.round(v * dp); }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(px(24), px(20), px(24), px(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(px(20));
        bg.setStroke(Math.max(1, px(1)), LINE);
        c.setBackground(bg);
        return c;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(px(14));
        return lp;
    }

    private void row(LinearLayout parent, int label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, px(8), 0, 0);
        TextView l = text(getString(label), 15, DIM, false);
        r.addView(l, new LinearLayout.LayoutParams(px(230), ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(text(value == null || value.isEmpty() ? "—" : value, 15, Color.WHITE, false));
        parent.addView(r);
    }

    /** A card with a label, a big number and a bar that turns amber and red as it fills. */
    private final class Meter {
        final LinearLayout root = card();
        final TextView value, sub;
        final View fill;
        final FrameLayout track = new FrameLayout(SystemInfoActivity.this);

        Meter(String label) {
            root.setFocusable(false);
            root.addView(text(label, 15, DIM, false));
            value = text("—", 30, Color.WHITE, false);
            value.setSingleLine(true);
            root.addView(value);
            GradientDrawable tb = new GradientDrawable();
            tb.setColor(0x14FFFFFF);
            tb.setCornerRadius(px(4));
            track.setBackground(tb);
            fill = new View(SystemInfoActivity.this);
            track.addView(fill, new FrameLayout.LayoutParams(0, px(8), Gravity.START));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(8));
            lp.topMargin = px(10);
            root.addView(track, lp);
            sub = text("", 13, DIM, false);
            sub.setPadding(0, px(8), 0, 0);
            root.addView(sub);
        }

        void set(float pct, String detail, float warnAt, float hotAt) {
            pct = Math.max(0, Math.min(100, pct));
            value.setText(String.format(Locale.ROOT, "%.0f%s", pct, this == temp ? "°" : " %"));
            sub.setText(detail);
            int color = pct >= hotAt ? 0xFFF87171 : pct >= warnAt ? 0xFFFBBF24 : ACCENT;
            GradientDrawable fb = new GradientDrawable();
            fb.setColor(color);
            fb.setCornerRadius(px(4));
            fill.setBackground(fb);
            int w = track.getWidth();
            if (w > 0) {
                ViewGroup.LayoutParams p = fill.getLayoutParams();
                p.width = Math.round(w * pct / 100f);
                fill.setLayoutParams(p);
            }
        }

        void unavailable(String why) {
            value.setText("—");
            sub.setText(why);
        }
    }
}
