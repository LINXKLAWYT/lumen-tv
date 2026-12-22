package io.github.linxklawyt.lumentv.media;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.TextView;

import java.util.Locale;

/** Lumen's look in one place: colours, pills, the aurora background and small helpers. */
final class Ui {
    static final int ACCENT = 0xFFFF3B5C, ACCENT2 = 0xFFFF8A3B, DIM = 0xFFA1A1B3, WHITE = 0xFFF5F5FA;

    private Ui() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView text(Context c, CharSequence s, float sp, int color, int font) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(c.getResources().getFont(font), Typeface.NORMAL);
        return t;
    }

    /** Near-black with a red glow top left and a violet one bottom right. */
    static Drawable aurora(Context c) {
        GradientDrawable base = new GradientDrawable();
        base.setColor(0xFF06060A);
        GradientDrawable a = glow(0x8C6D0F25, 0.12f, 0.0f, dp(c, 460)), b = glow(0x733A0D40, 0.95f, 0.75f, dp(c, 420));
        return new LayerDrawable(new Drawable[]{base, a, b});
    }

    private static GradientDrawable glow(int color, float x, float y, float radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{color, color & 0x00FFFFFF});
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientCenter(x, y);
        g.setGradientRadius(radius);
        return g;
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    /** Glass pill: red gradient while focused, lighter glass while selected. */
    static Drawable pill(Context c) {
        float r = dp(c, 22);
        GradientDrawable on = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, ACCENT2});
        on.setCornerRadius(r);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{android.R.attr.state_selected}, round(0x3DFFFFFF, r));
        s.addState(new int[]{}, round(0x14FFFFFF, r));
        return s;
    }

    static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
