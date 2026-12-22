package io.github.linxklawyt.lumentv.media;

import android.content.Context;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Finds the media on the TV's own storage and on every mounted USB drive. Runs on a background thread. */
final class Scanner {
    private static final int MAX_DEPTH = 8, MAX_ITEMS = 6000;

    private Scanner() {}

    static List<Item> scan(Context ctx) {
        List<Item> out = new ArrayList<>();
        for (Map.Entry<File, String> v : volumes(ctx).entrySet()) walk(v.getKey(), v.getValue(), 0, out);
        out.sort(Item.ORDER);
        return out;
    }

    /** Root folder of each volume and the name to show for it. */
    static Map<File, String> volumes(Context ctx) {
        Map<File, String> roots = new LinkedHashMap<>();
        roots.put(Environment.getExternalStorageDirectory(), ctx.getString(R.string.internal));
        Map<String, String> names = new LinkedHashMap<>();
        StorageManager sm = (StorageManager) ctx.getSystemService(Context.STORAGE_SERVICE);
        for (StorageVolume v : sm.getStorageVolumes())
            if (v.getUuid() != null) names.put(v.getUuid(), v.getDescription(ctx));
        // The app's own folder on each volume gives the volume's root on every Android version.
        for (File f : ctx.getExternalFilesDirs(null)) {
            if (f == null) continue;
            int cut = f.getPath().indexOf("/Android/");
            if (cut > 0) add(roots, names, new File(f.getPath().substring(0, cut)));
        }
        // Drives some firmware mounts without telling apps: /storage/XXXX-XXXX.
        File[] mounted = new File("/storage").listFiles();
        if (mounted != null) for (File f : mounted)
            if (!f.getName().equals("emulated") && !f.getName().equals("self") && !f.getName().startsWith("sdcard")) add(roots, names, f);
        for (String uuid : names.keySet()) add(roots, names, new File("/storage/" + uuid));
        return roots;
    }

    private static void add(Map<File, String> roots, Map<String, String> names, File root) {
        if (roots.containsKey(root) || !root.isDirectory() || root.getPath().startsWith("/storage/emulated")) return;
        String n = names.get(root.getName());
        roots.put(root, n == null || n.isEmpty() ? "USB" : n);
    }

    private static void walk(File dir, String volume, int depth, List<Item> out) {
        if (depth > MAX_DEPTH || out.size() >= MAX_ITEMS) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith(".") || (depth == 0 && (n.equals("Android") || n.equals("LOST.DIR") || n.equals("System Volume Information")))) continue;
            if (f.isDirectory()) walk(f, volume, depth + 1, out);
            else {
                int t = Item.typeOf(n);
                if (t >= 0 && out.size() < MAX_ITEMS) out.add(new Item(f, t, volume));
            }
        }
    }
}
