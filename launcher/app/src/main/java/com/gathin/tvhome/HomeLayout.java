package com.gathin.tvhome;

import android.content.Context;

/**
 * Lumen TV's five Home screens: where each app sits, as plain arithmetic on a 960x540 canvas (HomeStage scales it).
 * The style (LumenStyle: colours and highlight) is a separate choice, so any screen goes with any style.
 */
enum HomeLayout {
    ESFERA("esfera", R.string.home_esfera, false, true),
    CARRUSEL("carrusel", R.string.home_carrusel, false, true),
    RAIL("rail", R.string.home_rail, true, true),
    INDICE("indice", R.string.home_indice, true, true),
    CORTINA("cortina", R.string.home_cortina, false, false);

    static final String KEY = "home";
    static final float W = 960, H = 540;
    /** The Sphere's places around the clock; with more apps the ring turns and they come round from below. */
    static final int RING = 10;

    final String id;
    final int label;
    /** Up and Down go through the apps; otherwise Left and Right. */
    final boolean vertical;
    /** After the last app comes the first one again. */
    final boolean loops;

    HomeLayout(String id, int label, boolean vertical, boolean loops) {
        this.id = id;
        this.label = label;
        this.vertical = vertical;
        this.loops = loops;
    }

    static HomeLayout byId(String id) {
        for (HomeLayout l : values()) if (l.id.equals(id)) return l;
        return null;
    }

    static HomeLayout current(Context ctx) {
        HomeLayout l = byId(ctx.getSharedPreferences(LumenStyle.PREFS, Context.MODE_PRIVATE).getString(KEY, ""));
        return l == null ? ESFERA : l;
    }

    static void set(Context ctx, HomeLayout l) {
        ctx.getSharedPreferences(LumenStyle.PREFS, Context.MODE_PRIVATE).edit().putString(KEY, l.id).commit();
    }

    /** With too few apps to fill the screen a loop would jump, so those screens stop at their ends then. */
    boolean loops(int count) {
        return loops && count >= (this == ESFERA ? 2 : this == RAIL ? 9 : 7);
    }

    /** How far app i is from the selected position, the short way round where the screen loops. */
    float distance(int i, float selected, int count) {
        float d = i - selected;
        if (!loops(count)) return d;
        d %= count;
        if (d > count / 2f) d -= count;
        if (d < -count / 2f) d += count;
        return d;
    }

    /**
     * Fills out with {centre x, centre y, width, alpha} for an app d places from the selected one; the height is 9/16
     * of the width. False when it is off the screen and need not be drawn.
     */
    boolean place(float d, float selected, int count, float[] out) {
        float a = Math.abs(d);
        float near = Math.max(0, 1 - a);          // 1 on the selected app, 0 from its neighbour on
        switch (this) {
            case ESFERA: {
                int places = Math.min(RING, Math.max(count, 2));
                if (a > places / 2f + 0.01f) return false;
                double angle = Math.toRadians(d * 360f / places - 90);
                out[0] = 480 + 252 * (float) Math.cos(angle);
                out[1] = 288 + 182 * (float) Math.sin(angle);
                out[2] = 98 + 58 * near;
                // Only where the ring hides apps does one fade out at the bottom as another comes in.
                out[3] = count > places ? Math.min(1, (places / 2f - a) * 2 + 0.0f) : 1;
                return out[3] > 0.01f;
            }
            case CARRUSEL: {
                if (a > 3.2f) return false;
                float x = steps(a, 0, 285, 470, 620, 740);
                out[0] = 480 + Math.signum(d) * x;
                out[1] = 235;
                out[2] = steps(a, 330, 190, 140, 110, 90);
                out[3] = steps(a, 1, 0.8f, 0.45f, 0.15f, 0);
                return true;
            }
            case RAIL: {
                if (a > 4.2f) return false;
                out[2] = 98 + 72 * near;
                out[0] = 26 + out[2] / 2;
                out[1] = 270 + Math.signum(d) * steps(a, 0, 90, 164, 238, 312);
                out[3] = 1;
                return true;
            }
            case INDICE: {
                if (a > 3.2f) return false;
                out[2] = steps(a, 256, 150, 118, 96, 80);
                out[0] = 60 + out[2] / 2;
                out[1] = 270 + Math.signum(d) * steps(a, 0, 134, 226, 304, 370);
                out[3] = steps(a, 1, 0.75f, 0.45f, 0.2f, 0);
                return true;
            }
            default: {
                // The row slides only as far as it must to keep the selected app away from the edges.
                float first = Math.max(0, Math.min(selected - 2, count - 5));
                float x = 142 + 169 * (d + selected - first);
                if (x < -100 || x > W + 100) return false;
                out[0] = x;
                out[1] = 452;
                out[2] = 142 + 26 * near;
                out[3] = 1;
                return true;
            }
        }
    }

    /** The value at a whole number of places is v[a]; in between, a straight line. */
    private static float steps(float a, float... v) {
        int i = Math.min((int) a, v.length - 2);
        return v[i] + (v[i + 1] - v[i]) * Math.min(1, a - i);
    }
}
