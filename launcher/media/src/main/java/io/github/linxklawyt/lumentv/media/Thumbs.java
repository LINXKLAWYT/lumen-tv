package io.github.linxklawyt.lumentv.media;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tile pictures, made two at a time in the background and kept in a small memory cache. */
final class Thumbs {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(20 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Thumbs() {}

    static void into(ImageView view, Item item) {
        String key = item.key() + "@" + item.modified;
        view.setTag(key);
        Bitmap hit = CACHE.get(key);
        view.setImageBitmap(hit);
        view.setAlpha(hit == null ? 0f : 1f);
        if (hit != null) return;
        POOL.execute(() -> {
            if (!key.equals(view.getTag())) return;     // scrolled away before its turn
            Bitmap b = make(item);
            if (b == null) return;
            CACHE.put(key, b);
            MAIN.post(() -> {
                if (!key.equals(view.getTag())) return;
                view.setImageBitmap(b);
                view.animate().alpha(1f).setDuration(220).start();
            });
        });
    }

    private static Bitmap make(Item item) {
        try {
            if (item.type == Item.PHOTO) return photo(item.path, 480, 270);
            try (Closer c = new Closer()) {
                c.r.setDataSource(item.path);
                if (item.type == Item.MUSIC) return cover(c.r, 360);
                String d = c.r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                long at = d == null ? 0 : Math.min(Long.parseLong(d) / 8, 120_000) * 1000;   // past logos and black
                Bitmap f = c.r.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                return f == null ? null : fit(f, 480);
            }
        } catch (Throwable t) {     // damaged file, unsupported codec, out of memory: the tile keeps its icon
            return null;
        }
    }

    static Bitmap cover(MediaMetadataRetriever r, int max) {
        byte[] art = r.getEmbeddedPicture();
        if (art == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(art, 0, art.length, o);
        o.inSampleSize = sample(o.outWidth, o.outHeight, max, max);
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(art, 0, art.length, o);
    }

    /** A photo no larger than about twice the asked size, turned the way the camera was held. */
    static Bitmap photo(String path, int w, int h) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        if (o.outWidth <= 0) return null;
        o.inSampleSize = sample(o.outWidth, o.outHeight, w, h);
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeFile(path, o);
        return b == null ? null : turn(b, new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1));
    }

    static Bitmap turn(Bitmap b, int orientation) {
        int deg = orientation == 6 ? 90 : orientation == 3 ? 180 : orientation == 8 ? 270 : 0;
        if (deg == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    static int sample(int w, int h, int tw, int th) {
        int s = 1;
        while (w / (s * 2) >= tw && h / (s * 2) >= th) s *= 2;
        return s;
    }

    private static Bitmap fit(Bitmap b, int w) {
        if (b.getWidth() <= w) return b;
        return Bitmap.createScaledBitmap(b, w, Math.max(1, b.getHeight() * w / b.getWidth()), true);
    }

    /** MediaMetadataRetriever is only AutoCloseable from Android 10. */
    static final class Closer implements AutoCloseable {
        final MediaMetadataRetriever r = new MediaMetadataRetriever();
        @Override public void close() { try { r.release(); } catch (Exception ignored) { } }
    }
}
