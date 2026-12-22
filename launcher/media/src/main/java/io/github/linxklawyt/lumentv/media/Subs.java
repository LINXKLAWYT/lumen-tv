package io.github.linxklawyt.lumentv.media;

import android.content.Context;
import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Subtitle files beside a video: film.srt, film.es.srt, film.vtt, film.ass. */
final class Subs {
    private Subs() {}

    static List<MediaItem.SubtitleConfiguration> beside(Context ctx, String videoPath) {
        List<MediaItem.SubtitleConfiguration> out = new ArrayList<>();
        File video = new File(videoPath);
        File[] near = video.getParentFile() == null ? null : video.getParentFile().listFiles();
        if (near == null) return out;
        String base = Item.base(video.getName()).toLowerCase(Locale.ROOT);
        for (File f : near) {
            String name = f.getName(), mime = mime(Item.ext(name));
            String sub = Item.base(name).toLowerCase(Locale.ROOT);
            if (mime == null || !(sub.equals(base) || sub.startsWith(base + ".")) || f.length() > 4_000_000) continue;
            String lang = sub.length() > base.length() + 1 ? sub.substring(base.length() + 1) : null;
            MediaItem.SubtitleConfiguration.Builder b = new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(utf8(ctx, f)))
                    .setMimeType(mime).setLabel(name).setId("file:" + name);
            if (lang != null && lang.matches("[a-z]{2,3}")) b.setLanguage(lang);
            if (out.isEmpty()) b.setSelectionFlags(C.SELECTION_FLAG_DEFAULT);
            out.add(b.build());
        }
        return out;
    }

    private static String mime(String ext) {
        switch (ext) {
            case "srt": return MimeTypes.APPLICATION_SUBRIP;
            case "vtt": return MimeTypes.TEXT_VTT;
            case "ass": case "ssa": return MimeTypes.TEXT_SSA;
            default: return null;
        }
    }

    /** Many Spanish .srt files are Windows-1252, which would show "canci?n": those are converted into the cache. */
    private static File utf8(Context ctx, File f) {
        try {
            byte[] raw = Files.readAllBytes(f.toPath());
            if (isUtf8(raw) || (raw.length > 1 && ((raw[0] == -1 && raw[1] == -2) || (raw[0] == -2 && raw[1] == -1)))) return f;
            File copy = new File(ctx.getCacheDir(), "sub-" + Integer.toHexString(f.getPath().hashCode()) + "." + Item.ext(f.getName()));
            try (FileOutputStream o = new FileOutputStream(copy)) {
                o.write(new String(raw, Charset.forName("windows-1252")).getBytes(StandardCharsets.UTF_8));
            }
            return copy;
        } catch (Exception e) {
            return f;
        }
    }

    static boolean isUtf8(byte[] raw) {
        try {
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }
}
