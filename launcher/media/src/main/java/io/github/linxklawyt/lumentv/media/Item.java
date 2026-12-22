package io.github.linxklawyt.lumentv.media;

import android.net.Uri;

import java.io.File;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** One file of the library: a video, a photo or a song. */
final class Item {
    static final int VIDEO = 0, PHOTO = 1, MUSIC = 2;
    private static final Set<String> VIDEOS = set("mp4 m4v mkv webm avi mov ts m2ts mts mpg mpeg 3gp flv wmv vob");
    private static final Set<String> PHOTOS = set("jpg jpeg png webp gif bmp heic heif");
    private static final Set<String> SONGS = set("mp3 m4a aac flac ogg opus wav wma mka");

    final Uri uri;
    final String path;      // null for something another app handed over
    final String title;
    final String folder;
    final int type;
    final long modified;

    Item(File f, int type, String volume) {
        this.uri = Uri.fromFile(f);
        this.path = f.getPath();
        this.title = pretty(f.getName());
        File dir = f.getParentFile();
        String name = dir == null ? "" : dir.getName();
        // A file in the drive's root shows the drive's name instead of its ID (1A2B-3C4D).
        this.folder = dir != null && dir.getParentFile() != null && "storage".equals(dir.getParentFile().getName()) ? volume : name;
        this.type = type;
        this.modified = f.lastModified();
    }

    Item(Uri uri, String title, int type) {
        this.uri = uri;
        this.path = "file".equals(uri.getScheme()) ? uri.getPath() : null;
        this.title = title == null || title.isEmpty() ? "Lumen Media" : pretty(title);
        this.folder = "";
        this.type = type;
        this.modified = 0;
    }

    String key() { return path != null ? path : uri.toString(); }

    /** VIDEO, PHOTO, MUSIC, or -1 for anything else (and for macOS "._" companions, which are not media). */
    static int typeOf(String name) {
        if (name.startsWith(".")) return -1;
        String e = ext(name);
        return VIDEOS.contains(e) ? VIDEO : PHOTOS.contains(e) ? PHOTO : SONGS.contains(e) ? MUSIC : -1;
    }

    static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static String base(String name) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }

    /** "La.pelicula_1080p.mkv" reads as "La pelicula 1080p"; a name that already has spaces keeps its dots. */
    static String pretty(String name) {
        String b = typeOf(name) >= 0 ? base(name) : name;
        if (!b.contains(" ")) b = b.replace('.', ' ').replace('_', ' ');
        b = b.replaceAll("\\s+", " ").trim();
        return b.isEmpty() ? name : b;
    }

    /** Folder, then name, with numbers in counting order: episode 2 before episode 10. */
    static final Comparator<Item> ORDER = (a, b) -> {
        int c = natural(a.folder, b.folder);
        return c != 0 ? c : natural(a.title, b.title);
    };

    static int natural(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int si = i, sj = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                String m = a.substring(si, i).replaceFirst("^0+(?=.)", ""), n = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
                int c = m.length() != n.length() ? m.length() - n.length() : m.compareTo(n);
                if (c != 0) return c;
            } else {
                int c = Character.toLowerCase(x) - Character.toLowerCase(y);
                if (c != 0) return c;
                i++; j++;
            }
        }
        return (a.length() - i) - (b.length() - j);
    }

    private static Set<String> set(String words) {
        List<String> l = Arrays.asList(words.split(" "));
        return new HashSet<>(l);
    }
}
