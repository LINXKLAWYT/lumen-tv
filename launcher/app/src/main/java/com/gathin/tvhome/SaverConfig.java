package com.gathin.tvhome;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

/**
 * The owner's screensaver: saver.json and the pictures in saver/, both sent by the desktop app into Config.dir. The
 * first three templates need nothing from a computer and can be picked on the TV.
 */
final class SaverConfig {
    static final String LIGHT = "reloj", MINIMAL = "minimal", HANDS = "agujas", PHOTOS = "fotos", MESSAGE = "mensaje";
    static final String[] IDS = {LIGHT, MINIMAL, HANDS, PHOTOS, MESSAGE};
    static final int[] LABELS = {R.string.saver_light, R.string.saver_minimal, R.string.saver_hands, R.string.saver_photos,
            R.string.saver_message};
    /** The template picked on the TV; sending one from the computer clears it. */
    static final String KEY = "saver";
    static final String FILE = "saver.json", DIR = "saver";

    String template = LIGHT, text = "";
    boolean clock = true, date = true;
    int color = 0xFFFF3B5C, seconds = 30, dim = 15;
    List<File> photos = Collections.emptyList();

    static SaverConfig load(Context ctx) {
        SaverConfig c = new SaverConfig();
        File dir = Config.dir(ctx);
        if (dir != null) {
            c.photos = WallpaperRotation.images(new File(dir, DIR));
            File f = new File(dir, FILE);
            if (f.isFile() && f.length() < 64 * 1024) try {
                JSONObject j = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                c.template = j.optString("template", LIGHT);
                c.text = clean(j.optString("text", ""));
                c.clock = j.optBoolean("clock", true);
                c.date = j.optBoolean("date", true);
                c.color = color(j.optString("color", ""), c.color);
                c.seconds = clamp(j.optInt("seconds", 30), 5, 3600);
                c.dim = clamp(j.optInt("dim", 15), 0, 80);
            } catch (Exception e) {
                android.util.Log.w("SaverConfig", "saver.json unreadable: " + e.getMessage());
            }
        }
        c.template = usable(ctx.getSharedPreferences(LumenStyle.PREFS, Context.MODE_PRIVATE).getString(KEY, c.template),
                !c.photos.isEmpty(), !c.text.isEmpty());
        return c;
    }

    /** The template asked for, or the clock when it is unknown or has nothing to show. */
    static String usable(String id, boolean hasPhotos, boolean hasText) {
        if (MINIMAL.equals(id) || HANDS.equals(id) || PHOTOS.equals(id) && hasPhotos || MESSAGE.equals(id) && hasText) return id;
        return LIGHT;
    }

    static int clamp(int v, int low, int high) { return Math.max(low, Math.min(high, v)); }

    static String clean(String s) {
        s = s.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").trim();
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    /** "#rrggbb", or the fallback. */
    static int color(String s, int fallback) {
        return s != null && s.matches("#[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(s.substring(1), 16) : fallback;
    }

    static int labelOf(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return LABELS[i];
        return LABELS[0];
    }
}
