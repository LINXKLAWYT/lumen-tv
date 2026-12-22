package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.view.View;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * Every screensaver template but the first (ClockScene). Draws once a minute, in a slightly different place each time so
 * nothing burns in; photos also draw while one fades into the next.
 */
final class SaverView extends View {
    private final SaverConfig cfg;
    private final String clockFormat;
    private final TextPaint thin, regular;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF whole = new RectF();
    private final Random random = new Random();
    private float dx, dy;            // where the content has drifted to, -1..1
    private Bitmap shown, next;
    private float fade;
    /** The photo on screen when it is a GIF: drawn in place of its first frame until the next photo is in. */
    private Drawable moving;
    private ValueAnimator fading;
    private int photo = -1, failures;
    /** Changes with every start and stop: a picture decoded for an earlier run is dropped. */
    private int run;

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            dx = random.nextFloat() * 2 - 1;
            dy = random.nextFloat() * 2 - 1;
            invalidate();
            postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 20);
        }
    };
    private final Runnable advance = this::nextPhoto;

    SaverView(Context ctx, SaverConfig cfg) {
        super(ctx);
        this.cfg = cfg;
        clockFormat = Config.load(ctx).clockFormat;
        thin = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        thin.setTypeface(UiFont.get(ctx, R.string.font_extralight));
        thin.setFontFeatureSettings("tnum");
        regular = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        regular.setTypeface(UiFont.get(ctx, R.string.font_regular));
        line.setStrokeCap(Paint.Cap.ROUND);
        setBackgroundColor(0xFF000000);
    }

    /** The owner's template, or null when it is the clock over a glow (ClockScene). */
    static SaverView of(Context ctx) {
        SaverConfig c = SaverConfig.load(ctx);
        return SaverConfig.LIGHT.equals(c.template) ? null : new SaverView(ctx, c);
    }

    void start() {
        stop();
        minute.run();
        if (photos()) nextPhoto();
    }

    void stop() {
        run++;
        removeCallbacks(minute);
        removeCallbacks(advance);
        if (fading != null) fading.cancel();
        Gif.play(moving, false);
    }

    @Override protected boolean verifyDrawable(Drawable d) { return d == moving || super.verifyDrawable(d); }

    /** Swaps a GIF's first frame, already on screen, for the moving picture. */
    private void animate(java.io.File file) {
        int mine = run, at = photo;
        new Thread(() -> {
            Drawable d = Gif.load(file);
            if (d != null) post(() -> {
                if (mine != run || at != photo) return;
                moving = d;
                d.setCallback(this);
                Gif.play(d, true);
                invalidate();
            });
        }, "saver-gif").start();
    }

    private boolean photos() { return SaverConfig.PHOTOS.equals(cfg.template); }

    private void nextPhoto() {
        int n = cfg.photos.size(), mine = run;
        if (n == 0 || shown != null && n == 1) return;
        photo = (photo + 1) % n;
        java.io.File file = cfg.photos.get(photo);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        new Thread(() -> {
            Bitmap b = ClockScene.decode(file, dm.widthPixels, dm.heightPixels, true);
            post(() -> {
                if (mine != run) {
                    if (b != null) b.recycle();
                    return;
                }
                if (b == null) {
                    if (++failures < n) nextPhoto();     // skip a picture that cannot be read
                    return;
                }
                failures = 0;
                reveal(b);
                if (n > 1) postDelayed(advance, cfg.seconds * 1000L);
            });
        }, "saver-photo").start();
    }

    private void reveal(Bitmap b) {
        if (next != null) settle();
        next = b;
        fading = ValueAnimator.ofFloat(0, 1);
        fading.setDuration(1200);
        fading.addUpdateListener(v -> {
            fade = (float) v.getAnimatedValue();
            if (fade >= 1) settle();
            invalidate();
        });
        fading.start();
    }

    private void settle() {
        Gif.play(moving, false);
        moving = null;
        if (Gif.is(cfg.photos.get(photo))) animate(cfg.photos.get(photo));
        shown = next;                // the old one is left to the collector: a queued frame may still use it
        next = null;
        fade = 0;
    }

    // ---------------------------------------------------------------- drawing, on a 960x540 canvas

    @Override protected void onDraw(Canvas c) {
        if (getWidth() == 0) return;
        float s = getWidth() / 960f;
        c.scale(s, s);
        Calendar t = Calendar.getInstance();
        switch (cfg.template) {
            case SaverConfig.HANDS: hands(c, t); break;
            case SaverConfig.PHOTOS: photo(c); break;
            case SaverConfig.MESSAGE: message(c); break;
            default:
                float x = 480 + dx * 270, y = 285 + dy * 170;
                if (cfg.clock) time(c, x, y, 84, Paint.Align.CENTER, 0xB3FFFFFF);
                if (cfg.date) date(c, x, y + 32, Paint.Align.CENTER, 0x73FFFFFF);
        }
    }

    private void hands(Canvas c, Calendar t) {
        float x = 480 + dx * 190, y = 270 + dy * 50, radius = 185;
        line.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 60; i++) {
            boolean hour = i % 5 == 0;
            line.setColor(hour ? 0xB3FFFFFF : 0x33FFFFFF);
            line.setStrokeWidth(hour ? 2.5f : 1.2f);
            ray(c, x, y, i * 6, radius - (hour ? 14 : 7), radius);
        }
        float minute = t.get(Calendar.MINUTE), hour = t.get(Calendar.HOUR) + minute / 60;
        line.setColor(0xE6FFFFFF);
        line.setStrokeWidth(6);
        ray(c, x, y, hour * 30, 0, radius * 0.52f);
        line.setColor(cfg.color);
        line.setStrokeWidth(4);
        ray(c, x, y, minute * 6, 0, radius * 0.8f);
        line.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, 7, line);
        if (cfg.date) date(c, x, y + 78, Paint.Align.CENTER, 0x8CFFFFFF);
    }

    private void ray(Canvas c, float x, float y, float degrees, float from, float to) {
        double a = Math.toRadians(degrees - 90);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        c.drawLine(x + cos * from, y + sin * from, x + cos * to, y + sin * to, line);
    }

    private void photo(Canvas c) {
        if (moving == null) draw(c, shown, 255);
        else {
            cover(moving.getIntrinsicWidth(), moving.getIntrinsicHeight());
            moving.setBounds(Math.round(whole.left), Math.round(whole.top), Math.round(whole.right), Math.round(whole.bottom));
            moving.draw(c);
        }
        draw(c, next, Math.round(fade * 255));
        if (cfg.dim > 0) c.drawColor((cfg.dim * 255 / 100) << 24);
        if (!cfg.clock && !cfg.date && cfg.text.isEmpty()) return;
        line.setStyle(Paint.Style.FILL);
        line.setColor(0xFFFFFFFF);
        if (line.getShader() == null) line.setShader(new LinearGradient(0, 350, 0, 540, 0, 0xB3000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 350, 960, 540, line);
        float x = 60 + dx * 12, y = 484 + dy * 10;
        if (cfg.date) date(c, x + 3, y, Paint.Align.LEFT, 0xD9FFFFFF);
        if (cfg.clock) time(c, x, cfg.date ? y - 24 : y, 62, Paint.Align.LEFT, 0xFFFFFFFF);
        if (!cfg.text.isEmpty()) {
            regular.setTextSize(20);
            regular.setColor(0xF2FFFFFF);
            regular.setTextAlign(Paint.Align.RIGHT);
            String one = cfg.text.replace('\n', ' ');
            c.drawText(android.text.TextUtils.ellipsize(one, regular, 520, android.text.TextUtils.TruncateAt.END).toString(), 900 + dx * 12, y, regular);
        }
    }

    /** Fills the screen, cropping what sticks out. */
    private void draw(Canvas c, Bitmap b, int alpha) {
        if (b == null || alpha <= 0) return;
        cover(b.getWidth(), b.getHeight());
        image.setAlpha(alpha);
        c.drawBitmap(b, null, whole, image);
    }

    private void cover(float width, float height) {
        float k = Math.max(960 / width, 540 / height), w = width * k, h = height * k;
        whole.set(480 - w / 2, 270 - h / 2, 480 + w / 2, 270 + h / 2);
    }

    private void message(Canvas c) {
        // As big as it can be on three lines or so.
        StaticLayout text = null;
        for (float size = 84; size >= 28; size -= 8) {
            thin.setTextSize(size);
            thin.setTextAlign(Paint.Align.LEFT);
            thin.setColor(cfg.color);
            text = StaticLayout.Builder.obtain(cfg.text, 0, cfg.text.length(), thin, 760)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build();
            if (text.getHeight() <= 270) break;
        }
        boolean foot = cfg.clock || cfg.date;
        float top = 270 - (text.getHeight() + (foot ? 60 : 0)) / 2f + dy * 50, left = 100 + dx * 70;
        c.save();
        c.translate(left, top);
        text.draw(c);
        c.restore();
        String when = (cfg.clock ? clock() : "") + (cfg.clock && cfg.date ? "  ·  " : "") + (cfg.date ? dateText() : "");
        regular.setTextSize(22);
        regular.setColor(0x99FFFFFF);
        regular.setTextAlign(Paint.Align.CENTER);
        c.drawText(when, left + 380, top + text.getHeight() + 54, regular);
    }

    private String clock() {
        return DateFormat.format(ClockFormat.is24(getContext(), clockFormat) ? "HH:mm" : "h:mm", new Date()).toString();
    }

    private String dateText() {
        Locale l = getResources().getConfiguration().getLocales().get(0);
        String d = DateFormat.format(DateFormat.getBestDateTimePattern(l, "EEEEdMMMM"), new Date()).toString();
        return d.isEmpty() ? d : d.substring(0, 1).toUpperCase(l) + d.substring(1);
    }

    private void time(Canvas c, float x, float y, float size, Paint.Align align, int color) {
        thin.setTextSize(size);
        thin.setColor(color);
        thin.setTextAlign(align);
        c.drawText(clock(), x, y, thin);
    }

    private void date(Canvas c, float x, float y, Paint.Align align, int color) {
        regular.setTextSize(17);
        regular.setColor(color);
        regular.setTextAlign(align);
        c.drawText(dateText(), x, y, regular);
    }
}
