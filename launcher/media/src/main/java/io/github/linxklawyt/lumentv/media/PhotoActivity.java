package io.github.linxklawyt.lumentv.media;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Photos full screen: Left and Right change photo, OK starts and pauses the slideshow. */
public final class PhotoActivity extends Activity {
    private static final long SLIDE_MS = 6000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Runnable next = () -> step(1);
    private List<Item> items;
    private int index, request;
    private boolean slideshow;
    private ImageView front, back;
    private TextView caption;
    private final Runnable hideCaption = () -> caption.animate().alpha(0f).setDuration(400).start();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        back = new ImageView(this);
        front = new ImageView(this);
        root.addView(back, new FrameLayout.LayoutParams(-1, -1));
        root.addView(front, new FrameLayout.LayoutParams(-1, -1));
        caption = Ui.text(this, "", 16, Ui.WHITE, R.font.outfit_regular);
        caption.setBackground(Ui.round(0xB3101016, Ui.dp(this, 18)));
        caption.setPadding(Ui.dp(this, 18), Ui.dp(this, 9), Ui.dp(this, 18), Ui.dp(this, 9));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.dp(this, 32);
        root.addView(caption, lp);
        setContentView(root);

        items = new ArrayList<>();
        if (getIntent().getData() != null) {
            items.add(new Item(getIntent().getData(), getIntent().getData().getLastPathSegment(), Item.PHOTO));
        } else {
            items.addAll(LibraryActivity.queue);
            index = state != null ? state.getInt("index") : getIntent().getIntExtra("index", 0);
        }
        if (items.isEmpty()) { finish(); return; }
        index = Math.max(0, Math.min(index, items.size() - 1));
        load();
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("index", index); }

    @Override protected void onStop() { super.onStop(); if (slideshow) toggle(); }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        loader.shutdownNow();
        super.onDestroy();
    }

    private void step(int by) {
        if (items.size() < 2) return;
        index = (index + by + items.size()) % items.size();
        load();
    }

    private void load() {
        final int id = ++request;
        final Item item = items.get(index);
        main.removeCallbacks(next);
        loader.execute(() -> {
            if (id != request) return;      // the owner already moved on
            Bitmap b = null;
            try {
                int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
                if (item.path != null) b = Thumbs.photo(item.path, w, h);
                else {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    try (InputStream in = getContentResolver().openInputStream(item.uri)) { BitmapFactory.decodeStream(in, null, o); }
                    o.inSampleSize = Thumbs.sample(o.outWidth, o.outHeight, w, h);
                    o.inJustDecodeBounds = false;
                    try (InputStream in = getContentResolver().openInputStream(item.uri)) { b = BitmapFactory.decodeStream(in, null, o); }
                }
            } catch (Exception | OutOfMemoryError ignored) {
                // shown as an error below
            }
            final Bitmap done = b;
            main.post(() -> { if (id == request && !isDestroyed()) show(item, done); });
        });
    }

    private void show(Item item, Bitmap b) {
        back.setImageDrawable(front.getDrawable());
        front.setImageBitmap(b);
        front.setAlpha(0f);
        front.animate().alpha(1f).setDuration(350).withEndAction(() -> back.setImageDrawable(null)).start();
        tell(b == null ? getString(R.string.photo_error) : item.title + (items.size() > 1 ? "  ·  " + (index + 1) + " / " + items.size() : ""));
        if (slideshow) main.postDelayed(next, SLIDE_MS);
    }

    private void tell(String s) {
        caption.setText(s);
        caption.animate().cancel();
        caption.setAlpha(1f);
        main.removeCallbacks(hideCaption);
        main.postDelayed(hideCaption, 2500);
    }

    private void toggle() {
        slideshow = !slideshow;
        main.removeCallbacks(next);
        if (slideshow) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            main.postDelayed(next, SLIDE_MS / 2);
        } else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        tell(getString(slideshow ? R.string.slideshow_on : R.string.slideshow_off));
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_MEDIA_PREVIOUS: step(-1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_MEDIA_NEXT: step(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (e.getRepeatCount() == 0 && items.size() > 1) toggle();
                return true;
            default: return super.onKeyDown(code, e);
        }
    }
}
