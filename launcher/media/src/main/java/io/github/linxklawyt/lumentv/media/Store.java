package io.github.linxklawyt.lumentv.media;

import android.content.Context;
import android.content.SharedPreferences;

/** Where each video was left: position and length, in milliseconds. Kept on the TV only. */
final class Store {
    private static final long MIN_MS = 30_000;
    private final SharedPreferences prefs;

    Store(Context ctx) { prefs = ctx.getSharedPreferences("resume", Context.MODE_PRIVATE); }

    void save(String key, long pos, long dur) {
        if (dur <= 0) return;
        // The first half minute and the credits don't count as "left halfway".
        if (pos < MIN_MS || pos > dur * 95 / 100) prefs.edit().remove(key).apply();
        else prefs.edit().putString(key, pos + "|" + dur + "|" + System.currentTimeMillis()).apply();
    }

    void forget(String key) { prefs.edit().remove(key).apply(); }
    long position(String key) { return field(key, 0); }
    long when(String key) { return field(key, 2); }

    /** 0..1, or 0 when it was not left halfway. */
    float progress(String key) {
        long d = field(key, 1);
        return d <= 0 ? 0 : Math.min(1f, (float) field(key, 0) / d);
    }

    private long field(String key, int i) {
        String v = prefs.getString(key, null);
        if (v == null) return 0;
        String[] p = v.split("\\|");
        try { return i < p.length ? Long.parseLong(p[i]) : 0; } catch (NumberFormatException e) { return 0; }
    }
}
