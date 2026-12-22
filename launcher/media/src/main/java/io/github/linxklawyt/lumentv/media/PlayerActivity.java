package io.github.linxklawyt.lumentv.media;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.SubtitleView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Plays a video or a song. With the controls hidden: Left/Right jump 10 s, OK pauses, Up/Down open the controls.
 * With them open the remote walks along the buttons; Back closes them, and Back again leaves.
 */
@OptIn(markerClass = UnstableApi.class)
public final class PlayerActivity extends Activity implements Player.Listener {
    private static final long JUMP_MS = 10_000, HIDE_MS = 4000;
    private static final float[] SPEEDS = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hide = this::hidePanel;
    private final Runnable tick = new Runnable() {
        @Override public void run() { progress(); main.postDelayed(this, 500); }
    };

    private List<Item> items = new ArrayList<>();
    private int index;
    private Store store;
    private ExoPlayer player;
    private AspectRatioFrameLayout video;
    private SubtitleView subtitles;
    private LinearLayout music, panel, buttons;
    private ImageView cover;
    private TextView note, songTitle, songArtist, title, position, duration, play;
    private FrameLayout bar;
    private View filled;
    private boolean controls;      // the buttons have the remote
    private boolean warnedAudio;
    private long pendingSeek = -1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        Uri data = getIntent().getData();
        if (data != null) {
            String mime = getIntent().getType(), name = data.getLastPathSegment();
            boolean song = mime != null ? mime.startsWith("audio/") : name != null && Item.typeOf(name) == Item.MUSIC;
            items.add(new Item(data, name, song ? Item.MUSIC : Item.VIDEO));
        } else {
            items.addAll(LibraryActivity.queue);
            index = state != null ? state.getInt("index") : getIntent().getIntExtra("index", 0);
        }
        if (items.isEmpty()) { finish(); return; }
        index = Math.max(0, Math.min(index, items.size() - 1));
        build();
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("index", index); }

    @Override protected void onStart() {
        super.onStart();
        if (items.isEmpty()) return;
        // Extension decoders are not bundled; if the preferred hardware decoder fails, try the next one.
        player = new ExoPlayer.Builder(this, new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        player.addListener(this);
        player.setVideoSurfaceView((SurfaceView) video.getChildAt(0));
        // Subtitles and audio in the TV's language when the file offers them.
        String lang = Locale.getDefault().getLanguage();
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setPreferredTextLanguage(lang).setPreferredAudioLanguage(lang).build());
        start();
        main.post(tick);
    }

    @Override protected void onStop() {
        super.onStop();
        main.removeCallbacksAndMessages(null);
        if (player != null) {
            remember();
            player.release();
            player = null;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    // ---------------------------------------------------------------- playing

    private Item item() { return items.get(index); }

    private void start() {
        Item i = item();
        warnedAudio = false;
        pendingSeek = -1;
        boolean song = i.type == Item.MUSIC;
        MediaItem.Builder b = new MediaItem.Builder().setUri(i.uri);
        if (!song && i.path != null) b.setSubtitleConfigurations(Subs.beside(this, i.path));
        long from = song ? 0 : store.position(i.key());
        player.setMediaItem(b.build(), from > 0 ? from : 0);
        player.setPlaybackParameters(PlaybackParameters.DEFAULT);
        player.prepare();
        player.play();
        title.setText(i.title);
        music.setVisibility(song ? View.VISIBLE : View.GONE);
        video.setVisibility(song ? View.INVISIBLE : View.VISIBLE);
        subtitles.setCues(null);
        if (song) song(i);
        note.animate().cancel();
        note.setAlpha(from > 0 ? 1f : 0f);
        if (from > 0) {
            note.setText(getString(R.string.resumed, Ui.time(from)));
            note.animate().alpha(0f).setStartDelay(4500).setDuration(400).start();
        }
        showPanel(false);
    }

    private void song(Item i) {
        songTitle.setText(i.title);
        songArtist.setText(i.folder);
        cover.setImageBitmap(null);
        if (i.path == null) return;
        new Thread(() -> {
            Bitmap art = null;
            try (Thumbs.Closer c = new Thumbs.Closer()) {
                c.r.setDataSource(i.path);
                art = Thumbs.cover(c.r, 700);
            } catch (Exception ignored) {
                // no cover: the note stays
            }
            Bitmap done = art;
            main.post(() -> { if (!isDestroyed() && item() == i) cover.setImageBitmap(done); });
        }, "cover").start();
    }

    private void go(int by) {
        int to = index + by;
        if (to < 0 || to >= items.size()) return;
        remember();
        index = to;
        start();
    }

    private void remember() {
        if (player == null || item().type != Item.VIDEO || player.getDuration() == C.TIME_UNSET) return;
        store.save(item().key(), player.getCurrentPosition(), player.getDuration());
    }

    private void jump(long ms) {
        if (player == null || !player.isCurrentMediaItemSeekable()) return;
        long dur = player.getDuration();
        // Holding the key adds up from where the last jump was heading, not from the frame still on screen.
        long base = pendingSeek >= 0 ? pendingSeek : player.getCurrentPosition();
        pendingSeek = Math.max(0, dur == C.TIME_UNSET ? base + ms : Math.min(base + ms, Math.max(0, dur - 1000)));
        player.seekTo(pendingSeek);
        progress();
        showPanel(controls);
    }

    private void toggle() {
        if (player == null) return;
        if (player.isPlaying()) player.pause(); else player.play();
        showPanel(controls);
    }

    // ---------------------------------------------------------------- player events

    @Override public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_READY) pendingSeek = -1;
        if (state != Player.STATE_ENDED) return;
        if (item().type == Item.VIDEO) store.forget(item().key());
        if (index + 1 < items.size()) { index++; start(); }
        else finish();
    }

    @Override public void onIsPlayingChanged(boolean on) {
        play.setText(on ? "❚❚" : "▶\uFE0E");
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (on) arm(); else main.removeCallbacks(hide);
    }

    @Override public void onVideoSizeChanged(VideoSize s) {
        if (s.height > 0) video.setAspectRatio(s.width * s.pixelWidthHeightRatio / s.height);
    }

    @Override public void onCues(CueGroup g) { subtitles.setCues(g.cues); }

    @Override public void onMediaMetadataChanged(MediaMetadata m) {
        if (item().type != Item.MUSIC) return;
        if (m.title != null) { songTitle.setText(m.title); title.setText(m.title); }
        if (m.artist != null) songArtist.setText(m.albumTitle != null ? m.artist + "  ·  " + m.albumTitle : m.artist);
    }

    @Override public void onTracksChanged(Tracks t) {
        if (!warnedAudio && t.containsType(C.TRACK_TYPE_AUDIO) && !t.isTypeSupported(C.TRACK_TYPE_AUDIO)) {
            warnedAudio = true;
            Toast.makeText(this, R.string.audio_unsupported, Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onPlayerError(PlaybackException e) {
        Toast.makeText(this, getString(R.string.play_error, e.getErrorCodeName().replace("ERROR_CODE_", "")), Toast.LENGTH_LONG).show();
        finish();
    }

    // ---------------------------------------------------------------- keys

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (player == null) return super.dispatchKeyEvent(e);
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: if (first) toggle(); return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY: if (first) { player.play(); showPanel(controls); } return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: if (first) { player.pause(); showPanel(controls); } return true;
            case KeyEvent.KEYCODE_MEDIA_STOP: if (first) finish(); return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT: if (first) go(1); return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: if (first) go(-1); return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: if (down) jump(JUMP_MS); return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND: if (down) jump(-JUMP_MS); return true;
            default: break;
        }
        if (controls) {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) hidePanel();
                return true;
            }
            if (down) arm();
            return super.dispatchKeyEvent(e);
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: if (down) jump(-JUMP_MS); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) jump(JUMP_MS); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_SPACE:
                if (first) toggle();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_MENU:
                if (first) showPanel(true);
                return true;
            default: return super.dispatchKeyEvent(e);
        }
    }

    // ---------------------------------------------------------------- controls

    private void showPanel(boolean focus) {
        if (focus && !controls) {
            controls = true;
            buttons.setVisibility(View.VISIBLE);
            play.requestFocus();
        }
        panel.animate().cancel();
        panel.setVisibility(View.VISIBLE);
        panel.animate().alpha(1f).translationY(0).setDuration(180).withEndAction(null).start();
        subtitles.animate().translationY(-dp(controls ? 130 : 80)).setDuration(180).start();
        arm();
    }

    private void hidePanel() {
        controls = false;
        main.removeCallbacks(hide);
        if (item().type == Item.MUSIC) { buttons.setVisibility(View.GONE); return; }   // a song keeps its time line
        subtitles.animate().translationY(0).setDuration(250).start();
        panel.animate().alpha(0f).translationY(dp(24)).setDuration(250).withEndAction(() -> {
            panel.setVisibility(View.INVISIBLE);
            buttons.setVisibility(View.GONE);
        }).start();
    }

    private void arm() {
        main.removeCallbacks(hide);
        if (player != null && player.isPlaying()) main.postDelayed(hide, controls ? HIDE_MS * 2 : HIDE_MS);
    }

    private void progress() {
        if (player == null) return;
        long dur = player.getDuration(), pos = pendingSeek >= 0 ? pendingSeek : player.getCurrentPosition();
        position.setText(Ui.time(pos));
        duration.setText(dur == C.TIME_UNSET ? "" : Ui.time(dur));
        int w = bar.getWidth();
        filled.getLayoutParams().width = dur > 0 && w > 0 ? (int) (w * Math.min(1.0, (double) pos / dur)) : 0;
        filled.requestLayout();
    }

    private void tracks(int type, int name) {
        List<Tracks.Group> groups = new ArrayList<>();
        List<Integer> where = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        boolean text = type == C.TRACK_TYPE_TEXT;
        int chosen = text ? 0 : -1;
        if (text) labels.add(getString(R.string.none));
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != type) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                if (g.isTrackSelected(i)) chosen = labels.size();
                groups.add(g);
                where.add(i);
                labels.add(label(g.getTrackFormat(i), groups.size()));
            }
        }
        if (groups.isEmpty()) { Toast.makeText(this, R.string.no_tracks, Toast.LENGTH_SHORT).show(); return; }
        choose(name, labels, chosen, which -> {
            int k = text ? which - 1 : which;
            if (k < 0) {
                player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(type, true).build());
                subtitles.setCues(null);
            } else {
                player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(type, false)
                        .setOverrideForType(new TrackSelectionOverride(groups.get(k).getMediaTrackGroup(), where.get(k))).build());
            }
        });
    }

    private String label(Format f, int n) {
        String s = f.language != null && !f.language.equals("und") ? Locale.forLanguageTag(f.language).getDisplayLanguage() : "";
        if (!s.isEmpty()) s = s.substring(0, 1).toUpperCase(Locale.getDefault()) + s.substring(1);
        if (f.label != null && !f.label.isEmpty()) s = s.isEmpty() ? f.label : s + " · " + f.label;
        if (f.channelCount >= 6) s += (s.isEmpty() ? "" : " · ") + (f.channelCount == 6 ? "5.1" : f.channelCount == 8 ? "7.1" : f.channelCount + " ch");
        return s.isEmpty() ? getString(R.string.track, n) : s;
    }

    private void speeds() {
        List<String> labels = new ArrayList<>();
        int now = 2;
        for (int i = 0; i < SPEEDS.length; i++) {
            labels.add((SPEEDS[i] + "×").replace(".0×", "×"));
            if (Math.abs(player.getPlaybackParameters().speed - SPEEDS[i]) < 0.01f) now = i;
        }
        choose(R.string.speed, labels, now, w -> player.setPlaybackSpeed(SPEEDS[w]));
    }

    private interface Pick { void at(int which); }

    private void choose(int name, List<String> labels, int chosen, Pick pick) {
        main.removeCallbacks(hide);
        new AlertDialog.Builder(this, R.style.Dialog).setTitle(name)
                .setSingleChoiceItems(labels.toArray(new String[0]), chosen, (d, w) -> { if (player != null) pick.at(w); d.dismiss(); })
                .setOnDismissListener(d -> arm()).show();
    }

    // ---------------------------------------------------------------- views

    private int dp(float v) { return Ui.dp(this, v); }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        video = new AspectRatioFrameLayout(this);
        video.addView(new SurfaceView(this), new FrameLayout.LayoutParams(-1, -1));
        root.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        music = new LinearLayout(this);
        music.setBackground(Ui.aurora(this));
        music.setGravity(Gravity.CENTER_VERTICAL);
        music.setPadding(dp(80), 0, dp(80), dp(90));
        FrameLayout art = new FrameLayout(this);
        GradientDrawable ab = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF6D0F25, 0xFF1A1220});
        ab.setCornerRadius(dp(22));
        art.setBackground(ab);
        art.setClipToOutline(true);
        TextView glyph = Ui.text(this, "♪", 90, 0x80FFFFFF, R.font.outfit_light);
        glyph.setGravity(Gravity.CENTER);
        art.addView(glyph, new FrameLayout.LayoutParams(-1, -1));
        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        music.addView(art, new LinearLayout.LayoutParams(dp(270), dp(270)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(40), 0, 0, 0);
        songTitle = Ui.text(this, "", 38, Ui.WHITE, R.font.outfit_light);
        songTitle.setMaxLines(3);
        songArtist = Ui.text(this, "", 19, Ui.DIM, R.font.outfit_regular);
        words.addView(songTitle);
        words.addView(songArtist);
        music.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(music, new FrameLayout.LayoutParams(-1, -1));

        subtitles = new SubtitleView(this);
        subtitles.setStyle(new CaptionStyleCompat(0xFFFFFFFF, 0, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE, 0xFF000000,
                getResources().getFont(R.font.outfit_medium)));
        subtitles.setFractionalTextSize(0.055f);
        root.addView(subtitles, new FrameLayout.LayoutParams(-1, -1));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(56), dp(60), dp(56), dp(28));
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF0000000, 0xA6000000, 0}));
        title = Ui.text(this, "", 21, Ui.WHITE, R.font.outfit_regular);
        title.setSingleLine(true);
        panel.addView(title);
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(10), 0, 0);
        position = Ui.text(this, "0:00", 14, Ui.WHITE, R.font.outfit_regular);
        duration = Ui.text(this, "", 14, Ui.DIM, R.font.outfit_regular);
        bar = new FrameLayout(this);
        bar.setBackground(Ui.round(0x33FFFFFF, dp(3)));
        filled = new View(this);
        GradientDrawable fg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Ui.ACCENT, Ui.ACCENT2});
        fg.setCornerRadius(dp(3));
        filled.setBackground(fg);
        bar.addView(filled, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, dp(6), 1);
        bl.setMargins(dp(14), 0, dp(14), 0);
        line.addView(position);
        line.addView(bar, bl);
        line.addView(duration);
        panel.addView(line);
        buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(0, dp(16), 0, 0);
        buttons.setVisibility(View.GONE);
        play = button("❚❚", getString(R.string.play_pause), this::toggle);
        if (items.size() > 1) button("◀◀", getString(R.string.previous), () -> go(-1));
        if (items.size() > 1) button("▶▶", getString(R.string.next), () -> go(1));
        button(getString(R.string.restart), null, () -> { player.seekTo(0); store.forget(item().key()); });
        button(getString(R.string.subtitles), null, () -> tracks(C.TRACK_TYPE_TEXT, R.string.subtitles));
        button(getString(R.string.audio), null, () -> tracks(C.TRACK_TYPE_AUDIO, R.string.audio));
        button(getString(R.string.speed), null, this::speeds);
        panel.addView(buttons);
        root.addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        note = Ui.text(this, "", 16, Ui.WHITE, R.font.outfit_regular);
        note.setBackground(Ui.round(0xCC101016, dp(20)));
        note.setPadding(dp(20), dp(10), dp(20), dp(10));
        note.setAlpha(0f);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        np.topMargin = dp(32);
        root.addView(note, np);
        setContentView(root);
    }

    private TextView button(String text, String spoken, Runnable action) {
        TextView b = Ui.text(this, text, 15, Ui.WHITE, R.font.outfit_medium);
        b.setBackground(Ui.pill(this));
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        if (spoken != null) b.setContentDescription(spoken);
        b.setOnClickListener(v -> { if (player != null) action.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(42));
        lp.setMarginEnd(dp(10));
        buttons.addView(b, lp);
        return b;
    }
}
