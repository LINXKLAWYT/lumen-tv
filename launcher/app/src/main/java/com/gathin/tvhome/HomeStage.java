package com.gathin.tvhome;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Lumen TV's Home screens. One view draws the whole screen: the apps in the places HomeLayout gives them, the clock
 * and the names. There is no view per app, and only a move, a new minute or a change of apps draws again.
 */
final class HomeStage extends View {
    interface Host {
        void onAppSelected(int adapterPosition);
        void onAppOpened(int adapterPosition);
        /** The direction where the top buttons are was pressed. */
        void onButtonsRequested();
        /** Curtain: how open it is, 0 to 1; the buttons fade with it. */
        void onCurtain(float open);
        int colorOf(int adapterPosition);
    }

    private static final class App {
        int position;
        String label;
        Drawable art;
        Paint tile;              // made the first time the app is drawn
        float artW, artH;
        int color;
    }

    private static final long CURTAIN_MS = 8_000;
    private static final long TIME_VALID_AFTER_MS = 1_735_689_600_000L;

    private final HomeLayout layout;
    private final Host host;
    private final boolean animate, colourRing, picture;
    private final String clockFormat;
    private final List<App> apps = new ArrayList<>();
    private final TextPaint light, regular;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Matrix matrix = new Matrix();
    private final float[] at = new float[4];
    private final ArgbEvaluator mix = new ArgbEvaluator();
    private LinearGradient wash;

    private int selected;
    /** Where the apps are now, on the way to target; both keep counting past the ends of a loop. */
    private float now;
    private int target;
    private ValueAnimator slide, curtain;
    private float open;
    private boolean pressed;

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            invalidate();
            postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 20);
        }
    };
    private final Runnable shut = () -> curtain(false);

    HomeStage(Context ctx, HomeLayout layout, Config cfg, Host host) {
        super(ctx);
        this.layout = layout;
        this.host = host;
        animate = cfg.animations && !cfg.reducedMotion;
        colourRing = cfg.appGlow;
        picture = cfg.wallpaperEnabled && !cfg.wallpapers.isEmpty();
        clockFormat = cfg.clockFormat;
        light = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        light.setTypeface(UiFont.get(ctx, R.string.font_light));
        light.setFontFeatureSettings("tnum");
        regular = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        regular.setTypeface(UiFont.get(ctx, R.string.font_regular));
        if (picture) {
            light.setShadowLayer(6, 0, 1, 0xB3000000);
            regular.setShadowLayer(6, 0, 1, 0xB3000000);
        }
        ring.setStyle(Paint.Style.STROKE);
        open = layout == HomeLayout.CORTINA ? 0 : 1;
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
    }

    /** The apps in their current order. Selects the one at this adapter position, or the nearest one left. */
    void load(AppAdapter adapter, int position) {
        apps.clear();
        int pick = 0;
        for (int i = 0; i < adapter.appCount(); i++) {
            if (adapter.isEmptyAt(i)) continue;
            App a = new App();
            a.position = i;
            a.label = adapter.labelAt(i);
            a.art = adapter.artworkAt(i);
            if (i <= position) pick = apps.size();
            apps.add(a);
        }
        jump(pick);
    }

    /** Lets go of the artwork (memory is short and Home is hidden); load() brings it back. */
    void clear() {
        stop();
        apps.clear();
        invalidate();
    }

    /** Moves straight to an app, without sliding there. */
    private void jump(int index) {
        if (slide != null) slide.cancel();
        selected = apps.isEmpty() ? 0 : Math.max(0, Math.min(index, apps.size() - 1));
        target = selected;
        now = selected;
        announce();
        invalidate();
    }

    void selectPosition(int position) {
        for (int i = 0; i < apps.size(); i++) if (apps.get(i).position == position) {
            if (i != selected) jump(i); else announce();
            return;
        }
    }

    boolean isEmpty() { return apps.isEmpty(); }

    /** The selected app's place in the adapter, or -1. */
    int adapterPosition() { return apps.isEmpty() ? -1 : apps.get(selected).position; }

    /** Where the selected app rests, in this view's pixels; the tile menu opens next to it. */
    Rect selectedRect() {
        layout.place(0, selected, Math.max(1, apps.size()), at);
        float s = getWidth() / HomeLayout.W, w = at[2] * s, h = w * 9 / 16;
        return new Rect(Math.round(at[0] * s - w / 2), Math.round(at[1] * s - h / 2),
                Math.round(at[0] * s + w / 2), Math.round(at[1] * s + h / 2));
    }

    private void announce() {
        if (apps.isEmpty()) return;
        App a = apps.get(selected);
        setContentDescription(a.label);
        host.onAppSelected(a.position);
    }

    private boolean step(int by) {
        int n = apps.size();
        if (n == 0) return false;
        int to = target + by;
        if (!layout.loops(n) && (to < 0 || to >= n)) return false;
        target = to;
        selected = Math.floorMod(to, n);
        announce();
        if (slide != null) slide.cancel();
        if (!animate) {
            now = target;
            invalidate();
            return true;
        }
        slide = ValueAnimator.ofFloat(now, target);
        slide.setDuration(240);
        slide.setInterpolator(new DecelerateInterpolator(1.8f));
        slide.addUpdateListener(v -> {
            now = (float) v.getAnimatedValue();
            invalidate();
        });
        slide.start();
        return true;
    }

    // ---------------------------------------------------------------- remote

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        boolean ok = isOk(code), arrow = code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!ok && !arrow) return super.onKeyDown(code, e);
        if (layout == HomeLayout.CORTINA && !wake()) {
            pressed = false;       // the press that raises the curtain does nothing else
            return true;
        }
        if (ok) {
            if (e.getRepeatCount() == 0) pressed = true;
            return true;
        }
        if (code == (layout.vertical ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_LEFT)) step(-1);
        else if (code == (layout.vertical ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_RIGHT)) step(1);
        else if (code == buttonsKey() && e.getRepeatCount() == 0) host.onButtonsRequested();
        return true;               // never let the focus finder leave a full-screen view on its own
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (!isOk(code)) return super.onKeyUp(code, e);
        boolean go = pressed && !e.isCanceled() && !apps.isEmpty();
        pressed = false;
        if (go) host.onAppOpened(apps.get(selected).position);
        return true;
    }

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;
    }

    /** The arrow that goes from the apps to the buttons. */
    int buttonsKey() {
        return layout.vertical ? KeyEvent.KEYCODE_DPAD_RIGHT
                : layout == HomeLayout.CARRUSEL ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
    }

    // ---------------------------------------------------------------- curtain

    /** Keeps the curtain up a while longer. False when it was down, and this raised it. */
    boolean wake() {
        if (layout != HomeLayout.CORTINA) return true;
        removeCallbacks(shut);
        postDelayed(shut, CURTAIN_MS);
        if (open > 0.5f && (curtain == null || !curtain.isRunning())) return true;
        if (curtain != null && curtain.isRunning() && up) return true;
        curtain(true);
        return false;
    }

    private boolean up;

    private void curtain(boolean raise) {
        if (!raise && !(isFocused() && hasWindowFocus())) {      // on the buttons or in a menu: look again later
            postDelayed(shut, CURTAIN_MS);
            return;
        }
        up = raise;
        if (curtain != null) curtain.cancel();
        float to = raise ? 1 : 0;
        if (!animate) {
            setOpen(to);
            return;
        }
        curtain = ValueAnimator.ofFloat(open, to);
        curtain.setDuration(raise ? 300 : 500);
        curtain.setInterpolator(new DecelerateInterpolator(1.6f));
        curtain.addUpdateListener(v -> setOpen((float) v.getAnimatedValue()));
        curtain.start();
    }

    private void setOpen(float to) {
        open = to;
        host.onCurtain(to);
        invalidate();
    }

    /** Home is on screen: the clock follows the minutes. */
    void start() {
        removeCallbacks(minute);
        minute.run();
        host.onCurtain(open);
        if (open > 0) wake();
    }

    void stop() {
        removeCallbacks(minute);
        removeCallbacks(shut);
        pressed = false;
        if (slide != null) slide.cancel();
        if (curtain != null) curtain.cancel();
        now = target;
        if (layout == HomeLayout.CORTINA) {
            up = false;
            open = 0;
        }
    }

    // ---------------------------------------------------------------- drawing

    @Override protected void onDraw(Canvas c) {
        if (getWidth() == 0) return;
        c.save();
        float s = getWidth() / HomeLayout.W;
        c.scale(s, s);
        int n = apps.size();
        App a = n == 0 ? null : apps.get(selected);
        String name = a == null ? "" : a.label;
        switch (layout) {
            case ESFERA:
                clock(c, 480, 306, 76, Paint.Align.CENTER);
                date(c, 480, 338, Paint.Align.CENTER);
                label(c, name, 480, 226, 22, 330, Paint.Align.CENTER, 0xF2FFFFFF);
                // The bottom place stays free when the ring cannot hold them all: say where in the list this is.
                if (n > HomeLayout.RING) label(c, (selected + 1) + " / " + n, 480, 476, 15, 100, Paint.Align.CENTER, 0xB3FFFFFF);
                break;
            case CARRUSEL:
                clock(c, 480, 76, 46, Paint.Align.CENTER);
                date(c, 480, 104, Paint.Align.CENTER);
                label(c, name, 480, 392, 36, 700, Paint.Align.CENTER, 0xFFFFFFFF);
                break;
            case RAIL:
                fill.setShader(null);
                fill.setColor(picture ? 0x8C000000 : 0x14FFFFFF);
                c.drawRect(0, 0, 150, HomeLayout.H, fill);
                label(c, name, 232, 284, 44, 660, Paint.Align.LEFT, 0xFFFFFFFF);
                clock(c, 904, 460, 104, Paint.Align.RIGHT);
                date(c, 902, 496, Paint.Align.RIGHT);
                break;
            case INDICE:
                if (n > 0 && !picture) wash(c, n);
                label(c, name, 904, 290, 58, 520, Paint.Align.RIGHT, 0xFFFFFFFF);
                clock(c, 904, 470, 46, Paint.Align.RIGHT);
                date(c, 903, 496, Paint.Align.RIGHT);
                break;
            default:
                clock(c, 60, 300 - 60 * open, 150, Paint.Align.LEFT);
                date(c, 68, 340 - 60 * open, Paint.Align.LEFT);
                if (open > 0.01f && n > 0) {
                    fill.setShader(null);
                    fill.setColor(picture ? 0x99000000 : 0x1AFFFFFF);
                    float top = 372 + 180 * (1 - open);
                    c.drawRect(0, top, HomeLayout.W, HomeLayout.H, fill);
                    label(c, name, 60, top - 18, 26, 700, Paint.Align.LEFT, ((int) (open * 255) << 24) | 0xFFFFFF);
                    c.translate(0, 180 * (1 - open));
                }
        }
        if (n > 0 && open > 0.01f) {
            // Furthest first, so the selected app ends on top.
            for (int i = 0; i < n; i++) if (i != selected) tile(c, i, n);
            tile(c, selected, n);
        }
        c.restore();
    }

    private void tile(Canvas c, int i, int n) {
        float d = layout.distance(i, now, n);
        if (!layout.place(d, now, n, at)) return;
        App a = apps.get(i);
        if (a.tile == null) prepare(a);
        float w = at[2], h = w * 9 / 16, near = Math.max(0, 1 - Math.abs(d)), radius = w * 0.075f;
        r.set(at[0] - w / 2, at[1] - h / 2, at[0] + w / 2, at[1] + h / 2);
        float k = Math.max(w / a.artW, h / a.artH);
        matrix.setScale(k, k);
        matrix.postTranslate(at[0] - a.artW * k / 2, at[1] - a.artH * k / 2);
        a.tile.getShader().setLocalMatrix(matrix);
        a.tile.setAlpha(Math.round(at[3] * 255));
        c.drawRoundRect(r, radius, radius, a.tile);
        if (near <= 0) return;
        int ink = colourRing ? color(a) : 0xFFFFFFFF;
        float gap = 4;
        r.inset(-gap, -gap);
        if (colourRing) {
            ring.setColor(ink);
            ring.setAlpha(Math.round(near * 70));
            ring.setStrokeWidth(9);
            c.drawRoundRect(r, radius + gap, radius + gap, ring);
        }
        ring.setColor(ink);
        ring.setAlpha(Math.round(near * (isFocused() ? 255 : 90)));
        ring.setStrokeWidth(2.5f);
        c.drawRoundRect(r, radius + gap, radius + gap, ring);
    }

    /** The app's banner as it is; its icon on a plate of its own colour when it has none. */
    private void prepare(App a) {
        Bitmap b = a.art instanceof BitmapDrawable ? ((BitmapDrawable) a.art).getBitmap() : null;
        boolean banner = a.art != null && AppAdapter.isBannerShaped(a.art.getIntrinsicWidth(), a.art.getIntrinsicHeight());
        if (b == null || !banner) {
            b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            if (banner) {
                a.art.setBounds(0, 0, 320, 180);
            } else {
                c.drawColor((int) mix.evaluate(0.72f, color(a), 0xFF15151B));
                if (a.art != null) a.art.setBounds(105, 35, 215, 145);
            }
            if (a.art != null) a.art.draw(c);
        }
        a.artW = b.getWidth();
        a.artH = b.getHeight();
        a.tile = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        a.tile.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
    }

    private int color(App a) {
        if (a.color == 0) a.color = 0xFF000000 | host.colorOf(a.position);
        return a.color;
    }

    /** Index: the selected app's colour over the right side, changing with the move. */
    private void wash(Canvas c, int n) {
        int below = (int) Math.floor(now);
        int colour = (int) mix.evaluate(now - below, color(apps.get(Math.floorMod(below, n))), color(apps.get(Math.floorMod(below + 1, n))));
        if (wash == null) wash = new LinearGradient(330, 0, HomeLayout.W, 0, 0x00FFFFFF, 0x99FFFFFF, Shader.TileMode.CLAMP);
        fill.setColor(0xFFFFFFFF);
        fill.setShader(wash);
        fill.setColorFilter(new android.graphics.PorterDuffColorFilter(colour, android.graphics.PorterDuff.Mode.SRC_IN));
        c.drawRect(330, 0, HomeLayout.W, HomeLayout.H, fill);
        fill.setColorFilter(null);
        fill.setShader(null);
    }

    private boolean timeKnown() { return System.currentTimeMillis() >= TIME_VALID_AFTER_MS; }

    private void clock(Canvas c, float x, float y, float size, Paint.Align align) {
        if (!timeKnown()) return;
        light.setTextSize(size);
        light.setColor(0xFFFFFFFF);
        light.setLetterSpacing(-0.03f);
        light.setTextAlign(align);
        c.drawText(DateFormat.format(ClockFormat.is24(getContext(), clockFormat) ? "HH:mm" : "h:mm", new Date()).toString(), x, y, light);
        light.setLetterSpacing(0);
    }

    private void date(Canvas c, float x, float y, Paint.Align align) {
        if (!timeKnown()) return;
        Locale l = getResources().getConfiguration().getLocales().get(0);
        String text = DateFormat.format(DateFormat.getBestDateTimePattern(l, "EEEEdMMMM"), new Date()).toString();
        if (!text.isEmpty()) text = text.substring(0, 1).toUpperCase(l) + text.substring(1);
        regular.setTextSize(15);
        regular.setColor(picture ? 0xE6FFFFFF : 0xB3FFFFFF);
        regular.setTextAlign(align);
        c.drawText(text, x, y, regular);
    }

    private void label(Canvas c, String text, float x, float y, float size, float max, Paint.Align align, int colour) {
        light.setTextSize(size);
        light.setColor(colour);
        light.setTextAlign(align);
        c.drawText(TextUtils.ellipsize(text, light, max, TextUtils.TruncateAt.END).toString(), x, y, light);
    }

    @Override protected void onFocusChanged(boolean gain, int direction, Rect from) {
        super.onFocusChanged(gain, direction, from);
        if (!gain) pressed = false;
        invalidate();
    }
}
