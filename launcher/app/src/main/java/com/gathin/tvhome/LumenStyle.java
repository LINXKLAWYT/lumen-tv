package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * Lumen TV's three built-in looks (assets/styles/*.json), chosen on the TV in Launcher settings.
 * A style is a set of ordinary theme keys laid under the theme's config.json: keys the theme sets win.
 */
final class LumenStyle {
    private static final String TAG = "LumenStyle";
    static final String PREFS = "lumen";
    static final String KEY = "style";
    static final String CRISTAL = "cristal";
    static final String NEON = "neon";
    static final String CINE = "cine";
    static final String[] IDS = {CRISTAL, NEON, CINE};
    static final String DEFAULT = CRISTAL;

    private LumenStyle() {}

    static String current(Context ctx) {
        String id = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, DEFAULT);
        for (String known : IDS) if (known.equals(id)) return id;
        return DEFAULT;
    }

    static void set(Context ctx, String id) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY, id).commit();
    }

    static int labelRes(String id) {
        if (NEON.equals(id)) return R.string.lumen_style_neon;
        if (CINE.equals(id)) return R.string.lumen_style_cine;
        return R.string.lumen_style_cristal;
    }

    /** The current style's keys with the theme's keys over them; the theme alone if the style cannot be read. */
    static JSONObject merge(Context ctx, JSONObject theme) {
        JSONObject base = read(ctx, current(ctx));
        if (base == null) return theme;
        if (theme != null) {
            try {
                for (Iterator<String> it = theme.keys(); it.hasNext(); ) {
                    String k = it.next();
                    base.put(k, theme.get(k));
                }
            } catch (Exception e) {
                Log.w(TAG, "could not merge the theme over the style: " + e.getMessage());
                return theme;
            }
        }
        return base;
    }

    private static JSONObject read(Context ctx, String id) {
        try (InputStream in = ctx.getAssets().open("styles/" + id + ".json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "style " + id + " unreadable: " + e.getMessage());
            return null;
        }
    }
}
