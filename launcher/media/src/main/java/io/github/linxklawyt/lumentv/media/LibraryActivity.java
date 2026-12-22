package io.github.linxklawyt.lumentv.media;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** The library: Continue, Videos, Photos and Music from every drive, as a grid the remote walks through. */
public final class LibraryActivity extends Activity {
    private static final int CONTINUE = 3, COLUMNS = 4;
    private static final int[] TABS = {CONTINUE, Item.VIDEO, Item.PHOTO, Item.MUSIC};
    private static final int[] TAB_NAMES = {R.string.tab_continue, R.string.tab_videos, R.string.tab_photos, R.string.tab_music};

    /** What the player and the photo viewer step through; same process, so no copy is needed. */
    static List<Item> queue = new ArrayList<>();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView[] tabs = new TextView[TABS.length];
    private final List<Item> shown = new ArrayList<>();
    private List<Item> all = new ArrayList<>();
    private RecyclerView grid;
    private LinearLayout message;
    private TextView messageTitle, messageText;
    private Store store;
    private Grid adapter;
    private int tab = -1;
    private int scanId;
    private boolean scanned;
    private boolean restored;

    private final BroadcastReceiver drives = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            main.removeCallbacks(rescan);
            main.postDelayed(rescan, 800);      // a drive announces itself several times
        }
    };
    private final Runnable rescan = this::scan;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackground(Ui.aurora(this));
        root.setClipChildren(false);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(48), dp(26), dp(48), 0);
        head.addView(Ui.text(this, getString(R.string.app_name), 28, Ui.WHITE, R.font.outfit_light),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        for (int i = 0; i < TABS.length; i++) {
            final int t = TABS[i];
            TextView v = Ui.text(this, getString(TAB_NAMES[i]), 15, Ui.WHITE, R.font.outfit_medium);
            v.setBackground(Ui.pill(this));
            v.setPadding(dp(18), dp(9), dp(18), dp(9));
            v.setFocusable(true);
            v.setOnClickListener(x -> select(t));
            v.setOnFocusChangeListener((x, f) -> { if (f) select(t); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dp(8));
            head.addView(v, lp);
            tabs[i] = v;
        }
        tabs[0].setVisibility(View.GONE);      // until something was left halfway

        grid = new RecyclerView(this);
        grid.setLayoutManager(new GridLayoutManager(this, COLUMNS));
        grid.setPadding(dp(38), dp(14), dp(38), dp(40));
        grid.setClipToPadding(false);
        grid.setItemAnimator(null);
        grid.setHasFixedSize(true);
        adapter = new Grid();
        grid.setAdapter(adapter);
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(-1, -1);
        gp.topMargin = dp(84);
        root.addView(grid, gp);
        root.addView(head, new FrameLayout.LayoutParams(-1, -2));

        message = new LinearLayout(this);
        message.setOrientation(LinearLayout.VERTICAL);
        message.setGravity(Gravity.CENTER);
        messageTitle = Ui.text(this, "", 26, Ui.WHITE, R.font.outfit_light);
        messageTitle.setGravity(Gravity.CENTER);
        messageText = Ui.text(this, "", 16, Ui.DIM, R.font.outfit_regular);
        messageText.setGravity(Gravity.CENTER);
        messageText.setPadding(0, dp(10), 0, 0);
        message.addView(messageTitle);
        message.addView(messageText, new LinearLayout.LayoutParams(dp(520), -2));
        root.addView(message, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_MEDIA_MOUNTED);
        f.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        f.addAction(Intent.ACTION_MEDIA_REMOVED);
        f.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        f.addDataScheme("file");
        registerReceiver(drives, f);

        if (allowed()) scan();
        else {
            say(R.string.app_name, R.string.need_permission);
            requestPermissions(wanted(), 1);
        }
        Updater.maybeCheck(this);
    }

    @Override protected void onDestroy() {
        unregisterReceiver(drives);
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!scanned) return;
        // Back from the player: progress bars, and the Continue tab, may have changed.
        if (tab == CONTINUE) fill();
        else adapter.notifyItemRangeChanged(0, shown.size(), "progress");
        refreshTabs();
    }

    // ---------------------------------------------------------------- permission

    private static String[] wanted() {
        return Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO}
                : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    private boolean allowed() {
        for (String p : wanted()) if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) return true;
        return false;
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (allowed()) scan();
        else say(R.string.app_name, R.string.need_permission);
    }

    /** Up from the first row lands on the open tab, never on a neighbour (which would switch sections); Down from
     *  the tabs lands on the first tile. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            View f = getCurrentFocus();
            RecyclerView.ViewHolder h = f == null ? null : grid.findContainingViewHolder(f);
            if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP && h != null && h.getBindingAdapterPosition() < COLUMNS) {
                if (e.getRepeatCount() == 0) for (int i = 0; i < TABS.length; i++) if (TABS[i] == tab) tabs[i].requestFocus();
                return true;
            }
            boolean left = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT, right = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT;
            if ((left || right) && f != null) {
                // The ends hold: Android's focus finder would otherwise jump between the tabs and the tiles.
                if (h != null) {
                    int pos = h.getBindingAdapterPosition();
                    if (left ? pos % COLUMNS == 0 : pos % COLUMNS == COLUMNS - 1 || pos == shown.size() - 1) return true;
                } else {
                    for (int i = 0; i < TABS.length; i++) if (tabs[i] == f) {
                        int to = i + (left ? -1 : 1);
                        if (to >= 0 && to < TABS.length && tabs[to].getVisibility() == View.VISIBLE) tabs[to].requestFocus();
                        return true;
                    }
                }
            }
            if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN && h == null && f != null) {
                if (!shown.isEmpty()) focusStart();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (!allowed() && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
            requestPermissions(wanted(), 1);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    // ---------------------------------------------------------------- content

    private void scan() {
        if (!allowed()) return;
        final int id = ++scanId;
        if (all.isEmpty()) say(R.string.scanning, 0);
        Context app = getApplicationContext();
        new Thread(() -> {
            List<Item> found = Scanner.scan(app);
            main.post(() -> {
                if (id != scanId || isDestroyed()) return;
                all = found;
                scanned = true;
                refreshTabs();
                if (tab < 0 || count(tab) == 0) {
                    int first = Item.VIDEO;
                    for (int t : TABS) if (count(t) > 0) { first = t; break; }
                    tab = first;
                }
                markTabs();
                fill();
                if (!restored || getCurrentFocus() == null) { restored = true; focusStart(); }
            });
        }, "scan").start();
    }

    private int count(int t) {
        int n = 0;
        for (Item i : all) if (t == CONTINUE ? i.type == Item.VIDEO && store.progress(i.key()) > 0 : i.type == t) n++;
        return n;
    }

    private void refreshTabs() { tabs[0].setVisibility(count(CONTINUE) > 0 ? View.VISIBLE : View.GONE); }

    private void markTabs() { for (int i = 0; i < TABS.length; i++) tabs[i].setSelected(TABS[i] == tab); }

    private void select(int t) {
        if (t == tab || !scanned) return;
        tab = t;
        markTabs();
        fill();
        grid.scrollToPosition(0);
    }

    private void fill() {
        shown.clear();
        for (Item i : all)
            if (tab == CONTINUE ? i.type == Item.VIDEO && store.progress(i.key()) > 0 : i.type == tab) shown.add(i);
        if (tab == CONTINUE) shown.sort((a, b) -> Long.compare(store.when(b.key()), store.when(a.key())));
        adapter.notifyDataSetChanged();
        if (all.isEmpty()) say(R.string.empty_title, R.string.empty_text);
        else if (shown.isEmpty()) say(R.string.empty_tab, 0);
        else message.setVisibility(View.GONE);
    }

    private void focusStart() {
        grid.post(() -> {
            RecyclerView.ViewHolder h = grid.findViewHolderForAdapterPosition(0);
            if (h != null) h.itemView.requestFocus();
            else for (int i = 0; i < TABS.length; i++) if (TABS[i] == tab) tabs[i].requestFocus();
        });
    }

    private void say(int title, int text) {
        messageTitle.setText(title);
        messageText.setText(text == 0 ? "" : getString(text));
        message.setVisibility(View.VISIBLE);
    }

    private void open(int pos) {
        if (pos < 0 || pos >= shown.size()) return;
        queue = new ArrayList<>(shown);
        Class<?> c = shown.get(pos).type == Item.PHOTO ? PhotoActivity.class : PlayerActivity.class;
        startActivity(new Intent(this, c).putExtra("index", pos));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private int dp(float v) { return Ui.dp(this, v); }

    // ---------------------------------------------------------------- tiles

    private static final class Tile extends RecyclerView.ViewHolder {
        final ImageView picture;
        final TextView glyph, title, folder;
        final View progress;
        final FrameLayout frame;

        Tile(LinearLayout v, FrameLayout frame, ImageView picture, TextView glyph, View progress, TextView title, TextView folder) {
            super(v);
            this.frame = frame; this.picture = picture; this.glyph = glyph; this.progress = progress; this.title = title; this.folder = folder;
        }
    }

    private final class Grid extends RecyclerView.Adapter<Tile> {
        @Override public int getItemCount() { return shown.size(); }

        @Override public Tile onCreateViewHolder(ViewGroup parent, int type) {
            Context c = LibraryActivity.this;
            int cell = (getResources().getDisplayMetrics().widthPixels - dp(76)) / COLUMNS, pad = dp(10), w = cell - pad * 2, h = w * 9 / 16;
            LinearLayout v = new LinearLayout(c);
            v.setOrientation(LinearLayout.VERTICAL);
            v.setPadding(pad, dp(12), pad, dp(8));
            v.setFocusable(true);
            v.setClipChildren(false);
            v.setClipToPadding(false);
            v.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));

            FrameLayout frame = new FrameLayout(c);
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF2A1620, 0xFF14141C});
            bg.setCornerRadius(dp(14));
            frame.setBackground(bg);
            frame.setClipToOutline(true);
            frame.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View x, Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), dp(14)); }
            });
            TextView glyph = Ui.text(c, "", 34, 0x66FFFFFF, R.font.outfit_light);
            glyph.setGravity(Gravity.CENTER);
            frame.addView(glyph, new FrameLayout.LayoutParams(-1, -1));
            ImageView pic = new ImageView(c);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
            View bar = new View(c);
            bar.setBackgroundColor(Ui.ACCENT);
            frame.addView(bar, new FrameLayout.LayoutParams(0, dp(4), Gravity.BOTTOM));
            v.addView(frame, new LinearLayout.LayoutParams(w, h));

            TextView title = Ui.text(c, "", 14, Ui.WHITE, R.font.outfit_medium);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            title.setMarqueeRepeatLimit(-1);
            title.setPadding(dp(4), dp(9), dp(4), 0);
            v.addView(title, new LinearLayout.LayoutParams(w, -2));
            TextView folder = Ui.text(c, "", 12, Ui.DIM, R.font.outfit_regular);
            folder.setSingleLine(true);
            folder.setEllipsize(TextUtils.TruncateAt.END);
            folder.setPadding(dp(4), 0, dp(4), 0);
            v.addView(folder, new LinearLayout.LayoutParams(w, -2));

            Tile t = new Tile(v, frame, pic, glyph, bar, title, folder);
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(dp(14));
            ring.setStroke(dp(3), Ui.ACCENT);
            v.setOnFocusChangeListener((x, on) -> {
                frame.setForeground(on ? ring : null);
                title.setSelected(on);      // a long name scrolls only on the focused tile
                x.animate().scaleX(on ? 1.07f : 1f).scaleY(on ? 1.07f : 1f).setDuration(160).start();
                x.setZ(on ? dp(8) : 0);
            });
            v.setOnClickListener(x -> open(t.getBindingAdapterPosition()));
            return t;
        }

        @Override public void onBindViewHolder(Tile t, int pos, List<Object> what) {
            if (what.isEmpty()) onBindViewHolder(t, pos);
            else progress(t, shown.get(pos));
        }

        @Override public void onBindViewHolder(Tile t, int pos) {
            Item i = shown.get(pos);
            t.title.setText(i.title);
            t.folder.setText(i.folder);
            t.glyph.setText(i.type == Item.MUSIC ? "♪" : i.type == Item.VIDEO ? "▶\uFE0E" : "");
            Thumbs.into(t.picture, i);
            progress(t, i);
        }

        private void progress(Tile t, Item i) {
            ViewGroup.LayoutParams lp = t.progress.getLayoutParams();
            int w = ((LinearLayout.LayoutParams) t.frame.getLayoutParams()).width;
            lp.width = i.type == Item.VIDEO ? Math.round(w * store.progress(i.key())) : 0;
            t.progress.setLayoutParams(lp);
        }
    }
}
