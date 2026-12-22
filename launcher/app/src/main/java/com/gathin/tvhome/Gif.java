package com.gathin.tvhome;

import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Moving pictures, for the background and the screensaver. Android decodes them frame by frame from version 9 on; before
 * that, and whenever one cannot be read, the still first frame (BitmapFactory) stays.
 */
final class Gif {
    /** Decoded no bigger than this: every frame is unpacked by the processor, and the GPU scales it up for free. */
    static final int MAX_W = 960, MAX_H = 540;

    private Gif() {}

    /** By content: the desktop app sends the background as wallpaper.jpg whatever it is. */
    static boolean is(File file) {
        byte[] head = new byte[6];
        try (InputStream in = new FileInputStream(file)) {
            return in.read(head) == 6 && isHeader(head);
        } catch (IOException e) {
            return false;
        }
    }

    static boolean isHeader(byte[] h) {
        return h.length >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8' && (h[4] == '7' || h[4] == '9') && h[5] == 'a';
    }

    /** The size to decode at: covers MAX_W x MAX_H, never bigger than the picture. */
    static int[] size(int w, int h) {
        float k = Math.min(1, Math.max((float) MAX_W / w, (float) MAX_H / h));
        return new int[]{Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k))};
    }

    /** Null when it is not a moving picture this Android can play. Call it off the main thread. */
    static Drawable load(File file) {
        if (Build.VERSION.SDK_INT < 28 || !is(file)) return null;
        try {
            Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file), (decoder, info, source) -> {
                int[] to = size(info.getSize().getWidth(), info.getSize().getHeight());
                decoder.setTargetSize(to[0], to[1]);
            });
            return d instanceof AnimatedImageDrawable ? d : null;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("Gif", "cannot play " + file.getName() + ": " + e);
            return null;
        }
    }

    static void play(Drawable d, boolean on) {
        if (Build.VERSION.SDK_INT < 28 || !(d instanceof AnimatedImageDrawable)) return;
        if (on) ((AnimatedImageDrawable) d).start(); else ((AnimatedImageDrawable) d).stop();
    }
}
