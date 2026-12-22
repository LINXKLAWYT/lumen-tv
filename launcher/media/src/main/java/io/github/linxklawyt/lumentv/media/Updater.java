package io.github.linxklawyt.lumentv.media;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Lumen Media updates (the launcher's updater, for this app's own media-update.json) from the project's GitHub releases.
 *
 * Once a day, when Home comes to the front, the launcher reads the latest release's update.json:
 * {"versionCode": 10100, "versionName": "1.1.0", "apk": "https://...", "sha256": "...", "notes": "..."}.
 * A newer version is offered in a dialog; on Update the APK is downloaded, its SHA-256 checked, and handed to
 * Android's PackageInstaller, which asks the owner to confirm with the remote. Android itself refuses an APK
 * signed with another key. Nothing runs in the background between checks.
 */
final class Updater {
    private static final String TAG = "LumenUpdater";
    private static final String PREFS = "lumen_updater";
    private static final String LAST_CHECK = "last_check";
    private static final String SKIPPED = "skipped_version";
    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static final int TIMEOUT_MS = 15000;
    private static final long MAX_APK = 64L * 1024 * 1024;
    private static volatile boolean busy;

    private Updater() {}

    static final class Release {
        final long versionCode;
        final String versionName, apk, sha256, notes;

        Release(JSONObject j) {
            versionCode = j.optLong("versionCode", 0);
            versionName = j.optString("versionName", "?");
            apk = j.optString("apk", "");
            sha256 = j.optString("sha256", "").toLowerCase(java.util.Locale.ROOT);
            notes = j.optString("notes", "");
        }
    }

    /** From Home's onResume: at most one check a day, silent unless there is something new. */
    static void maybeCheck(Activity activity) {
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long last = prefs.getLong(LAST_CHECK, 0);
        if (now - last < DAY_MS && now >= last) return;
        prefs.edit().putLong(LAST_CHECK, now).apply();
        check(activity, false);
    }

    /** From Launcher settings: always checks and says when there is nothing new. */
    static void checkNow(Activity activity) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(LAST_CHECK, System.currentTimeMillis()).remove(SKIPPED).apply();
        check(activity, true);
    }

    static String installedVersion(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private static long installedCode(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    private static void check(Activity activity, boolean manual) {
        if (busy) return;
        busy = true;
        Context app = activity.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Release release = null;
            String error = null;
            try {
                release = new Release(new JSONObject(new String(get(BuildConfig.UPDATE_URL, 64 * 1024),
                        StandardCharsets.UTF_8)));
            } catch (Exception e) {
                error = e.getMessage();
                Log.w(TAG, "update check failed: " + error);
            }
            final Release r = release;
            final String err = error;
            main.post(() -> {
                busy = false;
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (r == null) {
                    if (manual) toast(app, app.getString(R.string.update_failed, String.valueOf(err)));
                    return;
                }
                long skipped = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(SKIPPED, -1);
                if (r.versionCode <= installedCode(app) || r.apk.isEmpty() || r.sha256.length() != 64) {
                    if (manual) toast(app, app.getString(R.string.lumen_up_to_date, installedVersion(app)));
                    return;
                }
                if (!manual && r.versionCode == skipped) return;
                offer(activity, r);
            });
        }, "lumen-update-check").start();
    }

    private static void offer(Activity activity, Release r) {
        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.update_title, r.versionName))
                .setPositiveButton(R.string.update_install, (d, w) -> install(activity, r))
                .setNegativeButton(R.string.update_later, null)
                .setNeutralButton(R.string.lumen_update_skip, (d, w) ->
                        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putLong(SKIPPED, r.versionCode).apply());
        if (!r.notes.isEmpty()) b.setMessage(r.notes);
        try {
            b.show();
        } catch (RuntimeException e) {
            Log.w(TAG, "could not show the update dialog: " + e.getMessage());
        }
    }

    private static void install(Activity activity, Release r) {
        Context app = activity.getApplicationContext();
        if (Build.VERSION.SDK_INT >= 26 && !app.getPackageManager().canRequestPackageInstalls()) {
            toast(app, app.getString(R.string.lumen_update_allow));
            try {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + app.getPackageName())));
                return;
            } catch (ActivityNotFoundException e) {
                // Some TV firmware has no such screen; PackageInstaller asks for the permission itself.
            }
        }
        if (busy) return;
        busy = true;
        toast(app, app.getString(R.string.update_downloading));
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String error = null;
            File apk = new File(app.getCacheDir(), "lumen-update.apk");
            try {
                download(r.apk, apk);
                String sum = sha256(apk);
                if (!sum.equals(r.sha256)) throw new IOException("SHA-256 mismatch");
                commit(app, apk);
            } catch (Exception e) {
                error = e.getMessage();
                Log.w(TAG, "update failed: " + error);
                apk.delete();
            }
            final String err = error;
            main.post(() -> {
                busy = false;
                if (err != null) toast(app, app.getString(R.string.update_failed, err));
            });
        }, "lumen-update-install").start();
    }

    private static void commit(Context app, File apk) throws IOException {
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = session.openWrite("lumen.apk", 0, apk.length())) {
                copy(in, out, Long.MAX_VALUE);
                session.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            Intent status = new Intent(app, UpdateStatusReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(app, id, status, flags);
            session.commit(pi.getIntentSender());
        }
    }

    private static byte[] get(String url, int max) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out, max);
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private static void download(String url, File to) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            copy(in, out, MAX_APK);
        } finally {
            c.disconnect();
        }
    }

    /** HTTPS only, following GitHub's redirects to its download host by hand (also https). */
    private static HttpURLConnection open(String url) throws IOException {
        for (int hops = 0; hops < 5; hops++) {
            if (!url.startsWith("https://")) throw new IOException("not https: " + url);
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "LumenMedia-Updater");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String next = c.getHeaderField("Location");
                c.disconnect();
                if (next == null) throw new IOException("redirect without Location");
                url = new URL(new URL(url), next).toString();
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("HTTP " + code);
            }
            return c;
        }
        throw new IOException("too many redirects");
    }

    private static void copy(InputStream in, OutputStream out, long max) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new IOException("download too large");
            out.write(buf, 0, n);
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(java.util.Locale.ROOT, "%02x", b));
        return sb.toString();
    }

    static void toast(Context ctx, String text) {
        Toast.makeText(ctx, text, Toast.LENGTH_LONG).show();
    }
}
