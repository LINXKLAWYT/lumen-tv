package com.gathin.tvhome;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lumen TV's own Settings: sections on the left, their settings on the right. What an app may change is changed here
 * (volume, key sounds, ad-blocking DNS, screensaver, sleep, animations); everything else opens the exact screen of the
 * TV's Settings, which always stay one row away and are never replaced.
 *
 * Some rows need a permission only the Lumen TV desktop app can give (over ADB): without it they say so.
 * The internal-storage screen is left out on purpose: on some Sony sets that action opens the factory reset.
 */
public final class LumenSettingsActivity extends Activity {
    private static final String DNS = "dns.adguard-dns.com";
    private static final String DISPLAY_SOUND = "com.sony.dtv.settings.displaysound.DisplaySoundActivity";
    private static final int ACCENT = 0xFFFF3B5C, ACCENT2 = 0xFFFF8A3B, WHITE = 0xFFF5F5FA, DIM = 0xFFA1A1B3;
    private static final int[] SECTIONS = {R.string.ls_sound, R.string.ls_screen, R.string.ls_network, R.string.ls_apps,
            R.string.ls_idle, R.string.ls_look, R.string.ls_system};
    private static final int[] IDLE_MIN = {2, 5, 10, 15, 30, 60, 120};

    private static final java.util.Map<String, Boolean> REAL = new java.util.HashMap<>();

    private final TextView[] nav = new TextView[SECTIONS.length];
    private LinearLayout rows;
    private ScrollView scroll;
    private TextView heading;
    private AudioManager audio;
    private int section = -1;

    /** One line of the right side. */
    private static final class Row {
        String title, value;
        boolean toggle, on;
        float level = -1;            // 0..1 draws a slider
        Drawable icon;
        Runnable ok;
        Runnable less, more;         // Left and Right on a slider
    }

    @Override
    protected void attachBaseContext(Context base) { super.attachBaseContext(LauncherLocale.wrap(base)); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setBackground(aurora());

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(px(44), px(34), px(18), px(20));
        left.setBackgroundColor(0x33000000);
        TextView name = text(getString(R.string.ls_title), 26, WHITE, R.font.outfit_light);
        name.setPadding(px(14), 0, 0, px(20));
        left.addView(name);
        for (int i = 0; i < SECTIONS.length; i++) {
            final int s = i;
            TextView v = text(getString(SECTIONS[i]), 16, WHITE, R.font.outfit_medium);
            v.setPadding(px(16), px(10), px(16), px(10));
            v.setBackground(state(14));
            v.setFocusable(true);
            v.setOnFocusChangeListener((x, f) -> { if (f) show(s); });
            v.setOnClickListener(x -> focusRow(0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = px(5);
            left.addView(v, lp);
            nav[i] = v;
        }
        root.addView(left, new LinearLayout.LayoutParams(px(270), -1));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(px(36), px(34), px(48), 0);
        heading = text("", 26, WHITE, R.font.outfit_light);
        heading.setPadding(px(6), 0, 0, px(16));
        right.addView(heading);
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, 0, 0, px(40));
        scroll.addView(rows);
        right.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        setContentView(root);
        int first = state == null ? 0 : state.getInt("section");
        nav[Math.max(0, Math.min(first, nav.length - 1))].requestFocus();
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("section", Math.max(0, section)); }

    @Override protected void onResume() {
        super.onResume();
        if (section >= 0) refresh();        // back from a TV screen that may have changed something
    }

    // ---------------------------------------------------------------- sections

    private void show(int s) {
        if (s == section) return;
        section = s;
        for (int i = 0; i < nav.length; i++) nav[i].setSelected(i == s);
        heading.setText(SECTIONS[s]);
        scroll.scrollTo(0, 0);
        build();
    }

    private void refresh() {
        View f = getCurrentFocus();
        int at = f == null || f.getParent() != rows ? -1 : rows.indexOfChild(f);
        build();
        if (at >= 0) focusRow(at);
    }

    private void build() {
        // Removing the focused row would hand focus to the first section, which would show itself halfway through this.
        View f = getCurrentFocus();
        if (f != null && f.getParent() == rows) nav[section].requestFocus();
        rows.removeAllViews();
        for (Row r : content(section)) rows.addView(view(r));
    }

    private List<Row> content(int s) {
        List<Row> l = new ArrayList<>();
        int id = SECTIONS[s];
        if (id == R.string.ls_sound) sound(l);
        else if (id == R.string.ls_screen) screen(l);
        else if (id == R.string.ls_network) network(l);
        else if (id == R.string.ls_apps) apps(l);
        else if (id == R.string.ls_idle) idle(l);
        else if (id == R.string.ls_look) look(l);
        else system(l);
        return l;
    }

    private void sound(List<Row> l) {
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), now = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (!audio.isVolumeFixed() && max > 0) {
            Row v = new Row();
            v.title = getString(R.string.ls_volume);
            v.value = String.valueOf(now);
            v.level = (float) now / max;
            v.less = () -> volume(AudioManager.ADJUST_LOWER);
            v.more = () -> volume(AudioManager.ADJUST_RAISE);
            v.ok = () -> volume(AudioManager.ADJUST_TOGGLE_MUTE);
            l.add(v);
            l.add(toggle(R.string.ls_mute, audio.isStreamMute(AudioManager.STREAM_MUSIC), () -> volume(AudioManager.ADJUST_TOGGLE_MUTE)));
        }
        boolean clicks = Settings.System.getInt(getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1) == 1;
        l.add(Settings.System.canWrite(this) ? toggle(R.string.ls_clicks, clicks, () ->
                Settings.System.putInt(getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, clicks ? 0 : 1)) : locked(R.string.ls_clicks));
        // Sony's sound page only holds the key sounds; its speakers and sound modes are in "Display & sound".
        if (!link(l, R.string.ls_sound_more, sony(DISPLAY_SOUND))) link(l, R.string.ls_sound_more, new Intent(Settings.ACTION_SOUND_SETTINGS));
    }

    private void volume(int how) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, how, 0);
    }

    private void screen(List<Row> l) {
        // Sony does not answer ACTION_DISPLAY_SETTINGS: its picture page sits in "Display & sound".
        if (!link(l, R.string.ls_picture, sony(DISPLAY_SOUND))) link(l, R.string.ls_picture, SystemSettings.displayIntent(this));
        link(l, R.string.ls_hdmi_format, sony("com.sony.dtv.settings.watching.externalinputs.HdmiSignalFormatActivity"));
        if (secure()) {
            float scale = Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            Row r = row(R.string.ls_animations, getString(scale == 0 ? R.string.ls_anim_off : scale < 1 ? R.string.ls_anim_fast : R.string.ls_anim_normal));
            r.ok = () -> choose(R.string.ls_animations, new String[]{getString(R.string.ls_anim_normal), getString(R.string.ls_anim_fast),
                    getString(R.string.ls_anim_off)}, scale == 0 ? 2 : scale < 1 ? 1 : 0, w -> {
                float to = w == 0 ? 1f : w == 1 ? 0.5f : 0f;
                for (String k : new String[]{Settings.Global.ANIMATOR_DURATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.WINDOW_ANIMATION_SCALE})
                    Settings.Global.putFloat(getContentResolver(), k, to);
            });
            l.add(r);
        } else l.add(locked(R.string.ls_animations));
    }

    private void network(List<Row> l) {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        Network n = cm.getActiveNetwork();
        NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
        boolean online = c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        String how = c == null ? getString(R.string.ls_offline) : getString(c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? R.string.ls_cable : R.string.ls_wifi)
                + " · " + getString(online ? R.string.ls_online : R.string.ls_no_internet);
        Intent wifi = new Intent(Settings.ACTION_WIFI_SETTINGS);
        Row state = row(R.string.ls_connection, how);
        state.ok = () -> go(wifi);
        l.add(state);
        String ip = "—";
        LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
        if (lp != null) for (LinkAddress a : lp.getLinkAddresses()) if (a.getAddress() instanceof Inet4Address) { ip = a.getAddress().getHostAddress(); break; }
        Row address = row(R.string.lumen_status_ip, ip);
        address.ok = () -> go(wifi);
        l.add(address);
        if (Build.VERSION.SDK_INT >= 28) {
            boolean on = "hostname".equals(Settings.Global.getString(getContentResolver(), "private_dns_mode"))
                    && DNS.equals(Settings.Global.getString(getContentResolver(), "private_dns_specifier"));
            if (!secure()) l.add(locked(R.string.ls_adblock));
            else {
                Row r = toggle(R.string.ls_adblock, on, () -> {
                    if (!on) Settings.Global.putString(getContentResolver(), "private_dns_specifier", DNS);
                    Settings.Global.putString(getContentResolver(), "private_dns_mode", on ? "opportunistic" : "hostname");
                });
                r.value = getString(R.string.ls_adblock_hint);
                l.add(r);
            }
        }
        link(l, R.string.ls_network_more, wifi);
    }

    private void apps(List<Row> l) {
        link(l, R.string.ls_apps_all, new Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS));
        PackageManager pm = getPackageManager();
        Set<String> seen = new HashSet<>();
        List<Row> found = new ArrayList<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER})
            for (ResolveInfo i : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                String pkg = i.activityInfo.packageName;
                if (!seen.add(pkg)) continue;
                Row r = new Row();
                r.title = String.valueOf(i.activityInfo.applicationInfo.loadLabel(pm));
                try { r.value = pm.getPackageInfo(pkg, 0).versionName; } catch (PackageManager.NameNotFoundException ignored) { }
                r.icon = i.activityInfo.applicationInfo.loadIcon(pm);
                r.ok = () -> go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
                found.add(r);
            }
        found.sort((a, b) -> a.title.compareToIgnoreCase(b.title));
        l.addAll(found);
    }

    private void idle(List<Row> l) {
        if (secure()) {
            boolean on = Settings.Secure.getInt(getContentResolver(), "screensaver_enabled", 1) == 1;
            l.add(toggle(R.string.ls_saver, on, () -> Settings.Secure.putInt(getContentResolver(), "screensaver_enabled", on ? 0 : 1)));
        } else l.add(locked(R.string.ls_saver));
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 0) / 60000;
        if (Settings.System.canWrite(this)) {
            Row r = row(R.string.ls_saver_after, minutes(now));
            r.ok = () -> {
                String[] names = new String[IDLE_MIN.length];
                int at = -1;
                for (int i = 0; i < names.length; i++) { names[i] = minutes(IDLE_MIN[i]); if (IDLE_MIN[i] == now) at = i; }
                choose(R.string.ls_saver_after, names, at, w ->
                        Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, IDLE_MIN[w] * 60000));
            };
            l.add(r);
        } else l.add(locked(R.string.ls_saver_after));
        SaverConfig saver = SaverConfig.load(this);
        Row look = row(R.string.ls_saver_look, getString(SaverConfig.labelOf(saver.template)));
        look.ok = () -> {
            List<String> ids = new ArrayList<>(), names = new ArrayList<>();
            for (int i = 0; i < SaverConfig.IDS.length; i++) {
                String id = SaverConfig.IDS[i];       // photos and message only once something was sent
                if (!id.equals(SaverConfig.usable(id, !saver.photos.isEmpty(), !saver.text.isEmpty()))) continue;
                ids.add(id);
                names.add(getString(SaverConfig.LABELS[i]));
            }
            choose(R.string.ls_saver_look, names.toArray(new String[0]), ids.indexOf(saver.template), w ->
                    getSharedPreferences(LumenStyle.PREFS, MODE_PRIVATE).edit().putString(SaverConfig.KEY, ids.get(w)).commit());
        };
        l.add(look);
        link(l, R.string.ls_saver_try, new Intent(this, ClockActivity.class));
        link(l, R.string.ls_power, sony("com.sony.dtv.settings.power.EcoActivity"));
    }

    /** The picture sent from the desktop app: shown, or put aside without deleting it. */
    private void picture(List<Row> l) {
        java.io.File dir = Config.dir(this);
        if (dir == null || !new java.io.File(dir, Config.WALLPAPER_NAME).isFile()) {
            Row r = row(R.string.ls_picture_own, getString(R.string.ls_picture_none));
            r.ok = () -> Toast.makeText(this, R.string.ls_picture_how, Toast.LENGTH_LONG).show();
            l.add(r);
            return;
        }
        android.content.SharedPreferences p = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        boolean on = !"none".equals(p.getString(Config.WALLPAPER_CHOICE_KEY, null));
        l.add(toggle(R.string.ls_picture_own, on, () -> {
            if (on) p.edit().putString(Config.WALLPAPER_CHOICE_KEY, "none").commit();
            else p.edit().remove(Config.WALLPAPER_CHOICE_KEY).commit();
            MainActivity.bumpRevision(this);
        }));
    }

    private void look(List<Row> l) {
        HomeLayout shown = HomeLayout.current(this);
        Row home = row(R.string.ls_home, getString(shown.label));
        home.ok = () -> {
            HomeLayout[] all = HomeLayout.values();
            String[] names = new String[all.length];
            for (int i = 0; i < all.length; i++) names[i] = getString(all[i].label);
            choose(R.string.ls_home, names, shown.ordinal(), w -> {
                HomeLayout.set(this, all[w]);
                MainActivity.bumpRevision(this);
            });
        };
        l.add(home);
        String current = LumenStyle.current(this);
        Row style = row(R.string.lumen_style_label, getString(LumenStyle.labelRes(current)));
        style.ok = () -> {
            String[] names = new String[LumenStyle.IDS.length];
            int at = 0;
            for (int i = 0; i < names.length; i++) {
                names[i] = getString(LumenStyle.labelRes(LumenStyle.IDS[i]));
                if (LumenStyle.IDS[i].equals(current)) at = i;
            }
            choose(R.string.lumen_style_label, names, at, w -> {
                LumenStyle.set(this, LumenStyle.IDS[w]);
                MainActivity.bumpRevision(this);
            });
        };
        l.add(style);
        picture(l);
        link(l, R.string.ls_look_more, new Intent(this, MainActivity.class).setAction(MainActivity.ACTION_LAUNCHER_SETTINGS));
        Row up = row(R.string.lumen_check_updates, getString(R.string.lumen_version, Updater.installedVersion(this)));
        up.ok = () -> Updater.checkNow(this);
        l.add(up);
    }

    private void system(List<Row> l) {
        link(l, R.string.lumen_status_title, new Intent(this, SystemInfoActivity.class));
        link(l, R.string.ls_remotes, sony("com.sony.dtv.settings.networkaccessories.bluetooth.BluetoothActivity"));
        link(l, R.string.ls_accessibility, sony("com.sony.dtv.settings.accessibility.AccessibilityActivity"));
        link(l, R.string.ls_language, new Intent(Settings.ACTION_LOCALE_SETTINGS));
        link(l, R.string.ls_date, new Intent(Settings.ACTION_DATE_SETTINGS));
        link(l, R.string.ls_keyboard, new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        link(l, R.string.ls_security, new Intent(Settings.ACTION_SECURITY_SETTINGS));
        link(l, R.string.ls_developer, new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        link(l, R.string.ls_all, SystemSettings.intent(this, Settings.ACTION_SETTINGS));
    }

    // ---------------------------------------------------------------- building rows

    private boolean secure() {
        return checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    private String minutes(int m) {
        return m <= 0 ? "—" : m < 60 ? getString(R.string.ls_min, m) : getString(R.string.ls_hours, m / 60);
    }

    private Intent sony(String cls) { return new Intent().setComponent(new ComponentName("com.android.tv.settings", cls)); }

    private Row row(int title, String value) {
        Row r = new Row();
        r.title = getString(title);
        r.value = value;
        return r;
    }

    private Row toggle(int title, boolean on, Runnable flip) {
        Row r = row(title, null);
        r.toggle = true;
        r.on = on;
        r.ok = flip;
        return r;
    }

    private Row locked(int title) {
        Row r = row(title, getString(R.string.ls_locked));
        r.ok = () -> Toast.makeText(this, R.string.ls_locked_long, Toast.LENGTH_LONG).show();
        return r;
    }

    /** A row that opens a screen, only when this TV has that screen and lets other apps open it. */
    private boolean link(List<Row> l, int title, Intent to) {
        if (to == null) return false;
        ResolveInfo i = getPackageManager().resolveActivity(to, 0);
        boolean own = i != null && getPackageName().equals(i.activityInfo.packageName);
        if (i == null || !own && (!i.activityInfo.exported || i.activityInfo.name.contains("Stub") || i.activityInfo.permission != null
                && checkSelfPermission(i.activityInfo.permission) != PackageManager.PERMISSION_GRANTED || !real(i))) return false;
        Row r = row(title, "›");
        r.ok = () -> go(to);
        l.add(r);
        return true;
    }

    /**
     * Whether the screen's code is really in its app. A Sony BRAVIA (Android 9) declares ExternalInputsActivity without
     * shipping the class: opening it crashes the TV's Settings, which takes this screen down with it. The answer is kept,
     * since looking inside another app takes a moment.
     */
    private boolean real(ResolveInfo i) {
        String cls = i.activityInfo.targetActivity != null ? i.activityInfo.targetActivity : i.activityInfo.name;
        Boolean known = REAL.get(cls);
        if (known != null) return known;
        boolean there = true;
        try {
            createPackageContext(i.activityInfo.packageName, CONTEXT_INCLUDE_CODE | CONTEXT_IGNORE_SECURITY).getClassLoader().loadClass(cls);
        } catch (ClassNotFoundException e) {
            there = false;
        } catch (Exception | LinkageError e) {
            // The code cannot be read from here, which says nothing either way: trust the declaration.
        }
        REAL.put(cls, there);
        return there;
    }

    private void go(Intent to) {
        try {
            startActivity(to);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    private interface Pick { void at(int which); }

    private void choose(int title, String[] names, int now, Pick pick) {
        new AlertDialog.Builder(this, R.style.LumenDialog).setTitle(title).setSingleChoiceItems(names, now, (d, w) -> {
            pick.at(w);
            d.dismiss();
            refresh();
        }).show();
    }

    private View view(Row r) {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(px(20), px(12), px(20), px(12));
        v.setMinimumHeight(px(56));
        v.setBackground(state(16));
        v.setFocusable(true);
        v.setTag(r);
        if (r.icon != null) {
            ImageView i = new ImageView(this);
            i.setImageDrawable(r.icon);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(32), px(32));
            lp.setMarginEnd(px(16));
            v.addView(i, lp);
        }
        TextView t = text(r.title, 17, WHITE, R.font.outfit_medium);
        v.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (r.level >= 0) {
            FrameLayout track = new FrameLayout(this);
            track.setBackground(round(0x40000000, 4));
            View fill = new View(this);
            fill.setBackground(round(WHITE, 4));
            track.addView(fill, new FrameLayout.LayoutParams(Math.round(px(260) * r.level), -1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(260), px(8));
            lp.setMarginEnd(px(16));
            v.addView(track, lp);
        }
        if (r.value != null) {
            TextView x = text(r.value, 15, DIM, R.font.outfit_regular);
            x.setDuplicateParentStateEnabled(true);
            x.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{0xFFFFE3E8, DIM}));
            x.setMaxWidth(px(430));
            v.addView(x);
        }
        if (r.toggle) {
            TextView s = text(getString(r.on ? R.string.ls_on : R.string.ls_off), 14, r.on ? 0xFF111118 : WHITE, R.font.outfit_medium);
            s.setBackground(round(r.on ? 0xFFF5F5FA : 0x26FFFFFF, 14));
            s.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(64), px(28));
            lp.setMarginStart(px(16));
            v.addView(s, lp);
        }
        v.setOnClickListener(x -> {
            if (r.ok == null) return;
            r.ok.run();
            if (r.toggle || r.level >= 0) refresh();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = px(8);
        v.setLayoutParams(lp);
        return v;
    }

    // ---------------------------------------------------------------- remote

    private void focusRow(int i) {
        if (rows.getChildCount() == 0) return;
        rows.getChildAt(Math.max(0, Math.min(i, rows.getChildCount() - 1))).requestFocus();
    }

    /** Right goes into the rows, Left and Back return to the section, and the ends hold. A slider keeps Left and Right. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        View f = getCurrentFocus();
        boolean inRows = f != null && f.getParent() == rows;
        if (inRows && code == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) nav[section].requestFocus();
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN || f == null) return super.dispatchKeyEvent(e);
        if (inRows) {
            Row r = (Row) f.getTag();
            int at = rows.indexOfChild(f);
            if (r.level >= 0 && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                (code == KeyEvent.KEYCODE_DPAD_LEFT ? r.less : r.more).run();
                refresh();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { nav[section].requestFocus(); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            if (code == KeyEvent.KEYCODE_DPAD_UP) { if (at > 0) focusRow(at - 1); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) { if (at < rows.getChildCount() - 1) focusRow(at + 1); return true; }
        } else {
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { focusRow(0); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) return true;
            if (code == KeyEvent.KEYCODE_DPAD_UP) { if (section > 0) nav[section - 1].requestFocus(); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) { if (section < nav.length - 1) nav[section + 1].requestFocus(); return true; }
        }
        return super.dispatchKeyEvent(e);
    }

    /** The remote's own volume keys move the slider too. */
    @Override public boolean onKeyUp(int code, KeyEvent e) {
        boolean done = super.onKeyUp(code, e);
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE)
                && section >= 0 && SECTIONS[section] == R.string.ls_sound) rows.postDelayed(this::refresh, 120);
        return done;
    }

    // ---------------------------------------------------------------- look

    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(CharSequence s, float sp, int color, int font) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(getResources().getFont(font));
        return t;
    }

    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(r));
        return g;
    }

    private Drawable state(float r) {
        GradientDrawable on = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, ACCENT2});
        on.setCornerRadius(px(r));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{android.R.attr.state_selected}, round(0x29FFFFFF, r));
        s.addState(new int[]{}, round(0x0FFFFFFF, r));
        return s;
    }

    private Drawable aurora() {
        GradientDrawable base = new GradientDrawable();
        base.setColor(0xFF06060A);
        return new LayerDrawable(new Drawable[]{base, glow(0x806D0F25, 0.05f, 0f, 440), glow(0x663A0D40, 1f, 0.9f, 420)});
    }

    private GradientDrawable glow(int color, float x, float y, float r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{color, color & 0x00FFFFFF});
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientCenter(x, y);
        g.setGradientRadius(px(r));
        return g;
    }
}
