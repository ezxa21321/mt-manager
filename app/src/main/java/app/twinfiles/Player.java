package app.twinfiles;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.Slider;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Player {
    private final MainActivity a;
    private final List<File> tracks = new ArrayList<>();
    private final TreeMap<Integer, String> timed = new TreeMap<>();
    private final Random random = new Random();
    private MediaPlayer media;
    private int index, shown = Integer.MIN_VALUE;
    private boolean seeking, shuffle;
    private int repeatMode; // 0 = off, 1 = all, 2 = one

    private final TextView title, lyrics, elapsed, remaining, artist, album;
    private final ScrollView lyricsScroll;
    private final ImageView backdrop;
    private final Slider seek;
    private final MaterialButton play, shuffleButton, repeatButton;

    static void open(MainActivity a, File f) {
        new Player(a, f);
    }

    private Player(MainActivity a, File start) {
        this.a = a;
        repeatMode = 1;

        File[] all = start.getParentFile().listFiles((d, n) ->
                n.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|wav|ogg|m4a|flac|aac|opus)"));
        if (all != null) tracks.addAll(Arrays.asList(all));
        tracks.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        if (!tracks.contains(start)) tracks.add(start);
        index = tracks.indexOf(start);

        Dialog dialog = new Dialog(a, R.style.App);
        LinearLayout box = column();
        box.setFitsSystemWindows(true);
        box.setPadding(dp(16), dp(4), dp(16), dp(12));
        box.setBackgroundColor(surface(com.google.android.material.R.attr.colorSurface));

        MaterialToolbar bar = new MaterialToolbar(a);
        bar.setTitle("Now playing");
        bar.setTitleTextAppearance(a, com.google.android.material.R.style.TextAppearance_Material3_TitleLarge);
        bar.setNavigationIcon(Tools.glyph(a, "M7.4,8.6L12,13.2l4.6,-4.6L18,10l-6,6 -6,-6z"));
        bar.setNavigationContentDescription("Close");
        bar.setNavigationOnClickListener(v -> dialog.dismiss());

        backdrop = new ImageView(a);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);

        lyrics = new TextView(a);
        lyrics.setTextSize(19);
        lyrics.setLineSpacing(0, 1.55f);
        lyrics.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        lyrics.setGravity(Gravity.CENTER);
        lyrics.setPadding(dp(22), dp(28), dp(22), dp(28));

        lyricsScroll = new ScrollView(a);
        lyricsScroll.setVisibility(View.GONE);
        lyricsScroll.setFillViewport(true);
        lyricsScroll.addView(lyrics);

        MaterialCardView cover = new MaterialCardView(a);
        cover.setRadius(dp(32));
        cover.setCardElevation(0);
        cover.setStrokeWidth(0);
        cover.setCardBackgroundColor(surface(com.google.android.material.R.attr.colorSurfaceContainerHighest));
        cover.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        cover.addView(lyricsScroll, new FrameLayout.LayoutParams(-1, -1));
        box.addView(bar);
        box.addView(cover, new LinearLayout.LayoutParams(-1, 0, 1));

        title = label(21, Typeface.BOLD);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, dp(14), 0, dp(2));

        artist = label(15, Typeface.NORMAL);
        artist.setAlpha(0.78f);
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);

        album = label(12, Typeface.NORMAL);
        album.setAlpha(0.55f);
        album.setMaxLines(1);
        album.setEllipsize(TextUtils.TruncateAt.END);

        LinearLayout metadata = column();
        metadata.setGravity(Gravity.CENTER_HORIZONTAL);
        metadata.addView(title);
        metadata.addView(artist);
        metadata.addView(album);
        box.addView(metadata);

        seek = new Slider(a);
        seek.setValueFrom(0);
        seek.setValueTo(100);
        seek.setValue(0);
        seek.setLabelBehavior(Slider.LABEL_GONE);
        seek.setTrackHeight(dp(4));
        seek.setThumbRadius(dp(8));
        seek.setHaloRadius(dp(16));
        seek.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(Slider slider) { seeking = true; }
            @Override public void onStopTrackingTouch(Slider slider) {
                seeking = false;
                if (media != null) media.seekTo((int) slider.getValue());
            }
        });

        elapsed = label(12, Typeface.NORMAL);
        remaining = label(12, Typeface.NORMAL);
        elapsed.setAlpha(0.72f);
        remaining.setAlpha(0.72f);
        LinearLayout times = new LinearLayout(a);
        times.setPadding(dp(4), 0, dp(4), 0);
        times.addView(elapsed, new LinearLayout.LayoutParams(-2, -2));
        times.addView(remaining, new LinearLayout.LayoutParams(-2, -2, 1));
        remaining.setGravity(Gravity.END);

        box.addView(seek, new LinearLayout.LayoutParams(-1, dp(44)));
        box.addView(times);

        LinearLayout controls = new LinearLayout(a);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, dp(8), 0, dp(4));
        shuffleButton = secondaryButton("M16.1,13.1l1.8,1.8c-0.5,1.8 -2.1,3.1 -4,3.1h-1v-2h1c1.2,0 2.2,-0.8 2.5,-2zM18.8,7.8L21,10l-2.2,2.2v-1.2l-2.1,-0.1c-1.3,-0.1 -2.5,-0.6 -3.4,-1.6l-4,-4H7v-2h3.2l4.4,4.4c0.5,0.5 1.2,0.8 2,0.8l2.2,0.1zM7,16.9h2.3l2.8,-2.8l1.4,1.4l-3.2,3.2H7z");
        repeatButton = secondaryButton("M7,7h10v3l4,-4l-4,-4v3H5v6h2zM17,17H7v-3l-4,4l4,4v-3h12v-6h-2z");
        controls.addView(shuffleButton, controlParams(48));

        button(controls, "M6,5h2v14H6z M19,5v14L9,12z", 56, false, v -> change(-1));
        play = button(controls, "M8,5v14l11,-7z", 72, true, v -> {
            if (media == null) return;
            if (media.isPlaying()) media.pause();
            else media.start();
        });
        button(controls, "M16,5h2v14h-2z M5,5l10,7 -10,7z", 56, false, v -> change(1));
        controls.addView(repeatButton, controlParams(48));

        box.addView(controls);

        LinearLayout extras = new LinearLayout(a);
        extras.setGravity(Gravity.CENTER);
        extras.setPadding(0, dp(4), 0, 0);
        MaterialButton lyricsButton = secondaryTextButton("Lyrics");
        lyricsButton.setOnClickListener(v -> {
            boolean show = lyricsScroll.getVisibility() == View.GONE;
            lyricsScroll.setVisibility(show ? View.VISIBLE : View.GONE);
            backdrop.setVisibility(show ? View.GONE : View.VISIBLE);
            lyricsButton.setText(show ? "Cover" : "Lyrics");
        });
        extras.addView(lyricsButton);
        box.addView(extras);

        shuffleButton.setOnClickListener(v -> {
            shuffle = !shuffle;
            updateToggle(shuffleButton, shuffle);
        });
        repeatButton.setContentDescription("Repeat all");
        repeatButton.setOnClickListener(v -> {
            repeatMode = (repeatMode + 1) % 3;
            updateToggle(repeatButton, repeatMode != 0);
            repeatButton.setContentDescription(repeatMode == 2 ? "Repeat one" : repeatMode == 1 ? "Repeat all" : "Repeat off");
            if (repeatMode == 2) repeatButton.setIcon(Tools.glyph(a, "M7,7h10v3l4,-4l-4,-4v3H5v6h2zM17,17H7v-3l-4,4l4,4v-3h12v-6h-2zM12.8,10.8v4.4h1.1v-5.2h-1l-1.2,0.8v1z"));
            else repeatButton.setIcon(Tools.glyph(a, "M7,7h10v3l4,-4l-4,-4v3H5v6h2zM17,17H7v-3l-4,4l4,4v-3h12v-6h-2z"));
        });
        updateToggle(repeatButton, true);

        Runnable tick = new Runnable() {
            boolean playing;
            @Override public void run() {
                if (media != null) {
                    int duration = media.getDuration();
                    int at = media.getCurrentPosition();
                    if (duration > 0) {
                        seek.setValueTo(duration);
                        if (!seeking) seek.setValue(Math.min(at, duration));
                        elapsed.setText(clock(at));
                        remaining.setText("-" + clock(Math.max(0, duration - at)));
                    }
                    if (playing != media.isPlaying()) {
                        playing = media.isPlaying();
                        play.setIcon(Tools.glyph(a, playing
                                ? "M6,5h4v14H6z M14,5h4v14h-4z"
                                : "M8,5v14l11,-7z"));
                    }
                    follow(at);
                }
                if (dialog.isShowing()) seek.postDelayed(this, 250);
            }
        };

        dialog.setContentView(box);
        dialog.setOnDismissListener(d -> { seek.removeCallbacks(tick); release(); });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(-1, -1);
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        dialog.show();
        load();
        seek.post(tick);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(int sp, int style) {
        TextView t = new TextView(a);
        t.setTextSize(sp);
        t.setTypeface(Typeface.DEFAULT, style);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private int dp(int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }

    private int surface(int attr) {
        return MaterialColors.getColor(a, attr, 0);
    }

    private LinearLayout.LayoutParams controlParams(int size) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(size), dp(size));
        p.setMargins(dp(4), 0, dp(4), 0);
        return p;
    }

    private MaterialButton secondaryButton(String icon) {
        MaterialButton b = new MaterialButton(a, null, com.google.android.material.R.attr.materialIconButtonStyle);
        b.setIcon(Tools.glyph(a, icon));
        b.setIconSize(dp(22));
        b.setIconPadding(0);
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setPadding(0, 0, 0, 0);
        b.setBackgroundTintList(ColorStateList.valueOf(0));
        b.setRippleColor(ColorStateList.valueOf(
                (surface(com.google.android.material.R.attr.colorPrimary) & 0x00FFFFFF) | 0x1A000000));
        b.setContentDescription("Shuffle");
        return b;
    }

    private MaterialButton secondaryTextButton(String text) {
        MaterialButton b = new MaterialButton(a, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setCornerRadius(dp(20));
        b.setMinHeight(dp(40));
        b.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        return b;
    }

    private void updateToggle(MaterialButton button, boolean active) {
        int primary = surface(com.google.android.material.R.attr.colorPrimary);
        int secondary = MaterialColors.getColor(button,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        button.setIconTintList(ColorStateList.valueOf(active ? primary : secondary));
    }

    private MaterialButton button(LinearLayout row, String icon, int size, boolean main,
                                  View.OnClickListener click) {
        MaterialButton b = new MaterialButton(a, null, main
                ? com.google.android.material.R.attr.materialIconButtonFilledStyle
                : com.google.android.material.R.attr.materialIconButtonFilledTonalStyle);
        b.setIcon(Tools.glyph(a, icon));
        b.setIconSize(dp(main ? 32 : 24));
        b.setIconPadding(0);
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        b.setPadding(0, 0, 0, 0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setGravity(Gravity.CENTER);
        b.setCornerRadius(dp(main ? size / 2 : size / 2));
        b.setOnClickListener(click);
        row.addView(b, controlParams(size));
        return b;
    }

    private void artwork(File f) {
        Bitmap cover = null;
        String trackName = null, artistName = null, albumName = null;
        MediaMetadataRetriever info = new MediaMetadataRetriever();
        try {
            info.setDataSource(f.getPath());
            trackName = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            artistName = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            albumName = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            byte[] data = info.getEmbeddedPicture();
            if (data != null) {
                BitmapFactory.Options small = new BitmapFactory.Options();
                small.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, small);
                int maxSide = Math.max(small.outWidth, small.outHeight);
                small.inJustDecodeBounds = false;
                small.inSampleSize = Math.max(1, maxSide / 1000);
                cover = BitmapFactory.decodeByteArray(data, 0, data.length, small);
            }
        } catch (RuntimeException ignored) {
        } finally {
            try { info.release(); } catch (Exception ignored) { }
        }

        String filename = f.getName();
        int dot = filename.lastIndexOf('.');
        if (dot > 0) filename = filename.substring(0, dot);
        title.setText(empty(trackName) ? filename : trackName);
        artist.setText(empty(artistName) ? "Unknown artist" : artistName);
        album.setText(empty(albumName) ? "Local audio" : albumName);

        if (cover != null) {
            backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            backdrop.setImageBitmap(cover);
        } else {
            backdrop.setScaleType(ImageView.ScaleType.CENTER);
            backdrop.setBackgroundColor(surface(com.google.android.material.R.attr.colorSurfaceContainerHighest));
            backdrop.setImageDrawable(Tools.glyph(a, "M12,3v10.1a4,4 0,1 0,2 3.6V7h4V3z"));
            backdrop.setImageTintList(ColorStateList.valueOf(
                    surface(com.google.android.material.R.attr.colorPrimary)));
        }
    }

    private boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private void change(int step) {
        release();
        if (shuffle && tracks.size() > 1) {
            int next;
            do next = random.nextInt(tracks.size()); while (next == index);
            index = next;
        } else {
            index = (index + step + tracks.size()) % tracks.size();
        }
        load();
    }

    private void release() {
        if (media != null) {
            media.release();
            media = null;
        }
    }

    private void load() {
        release();
        timed.clear();
        shown = Integer.MIN_VALUE;
        File f = tracks.get(index);
        loadLyrics(f);
        artwork(f);

        MediaPlayer next = new MediaPlayer();
        try {
            next.setDataSource(f.getPath());
            next.prepare();
        } catch (IOException e) {
            next.release();
            a.toast("Could not open: " + f.getName());
            return;
        }
        media = next;
        media.setOnCompletionListener(m -> {
            if (repeatMode == 2) {
                m.seekTo(0);
                m.start();
            } else if (repeatMode == 1) {
                change(1);
            }
        });
        media.start();
    }

    private void loadLyrics(File f) {
        timed.clear();
        shown = Integer.MIN_VALUE;
        String base = f.getPath().substring(0, f.getPath().lastIndexOf('.'));
        String text = "";
        try {
            File file = new File(base + ".lrc");
            if (!file.exists()) file = new File(base + ".txt");
            if (file.exists() && file.length() < 200_000)
                text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            else text = embedded(f);
        } catch (IOException | RuntimeException ignored) { }

        Matcher m = Pattern.compile("(?m)^\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)$").matcher(text);
        while (m.find())
            timed.put((int) (Integer.parseInt(m.group(1)) * 60000
                    + Float.parseFloat(m.group(2)) * 1000), m.group(3).trim());
        if (timed.isEmpty())
            lyrics.setText(text.isEmpty()
                    ? "No lyrics\nAdd a .lrc or .txt file with the same name"
                    : text);
        lyricsScroll.scrollTo(0, 0);
    }

    private void follow(int at) {
        if (timed.isEmpty()) return;
        Integer now = timed.floorKey(at);
        int key = now == null ? -1 : now;
        if (key == shown) return;
        shown = key;
        SpannableStringBuilder all = new SpannableStringBuilder();
        int offset = 0, activeOffset = 0;
        for (Map.Entry<Integer, String> e : timed.entrySet()) {
            offset = all.length();
            all.append(e.getValue());
            all.append('\n');
            if (e.getKey() == key) {
                activeOffset = offset;
                int primary = surface(com.google.android.material.R.attr.colorPrimary);
                all.setSpan(new ForegroundColorSpan(primary), offset, all.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                all.setSpan(new StyleSpan(Typeface.BOLD), offset, all.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                all.setSpan(new RelativeSizeSpan(1.12f), offset, all.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        lyrics.setText(all);
        int scrollOffset = activeOffset;
        lyrics.post(() -> {
            if (lyrics.getLayout() != null) {
                int line = lyrics.getLayout().getLineForOffset(scrollOffset);
                int y = lyrics.getLayout().getLineTop(line) - lyricsScroll.getHeight() / 3;
                lyricsScroll.smoothScrollTo(0, Math.max(0, y));
            }
        });
    }

    private static String embedded(File f) throws IOException {
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            byte[] head = new byte[10];
            in.readFully(head);
            if (head[0] != 'I' || head[1] != 'D' || head[2] != '3' || head[3] < 3) return "";
            int left = safe(head, 6);
            while (left > 10) {
                byte[] frame = new byte[10];
                in.readFully(frame);
                int size = head[3] == 4 ? safe(frame, 4)
                        : ByteBuffer.wrap(frame, 4, 4).getInt();
                if (frame[0] == 0 || size <= 0 || size > left) return "";
                byte[] data = new byte[size];
                in.readFully(data);
                left -= 10 + size;
                if (!new String(frame, 0, 4, StandardCharsets.US_ASCII).equals("USLT") || size < 5) continue;
                Charset set = data[0] == 0 ? StandardCharsets.ISO_8859_1
                        : data[0] == 1 ? StandardCharsets.UTF_16
                        : data[0] == 2 ? StandardCharsets.UTF_16BE
                        : StandardCharsets.UTF_8;
                String body = new String(data, 4, size - 4, set);
                int split = body.indexOf('\0');
                return (split < 0 ? body : body.substring(split + 1))
                        .replace("\uFEFF", "").replace("\r", "\n");
            }
            return "";
        }
    }

    private static int safe(byte[] b, int at) {
        return (b[at] & 127) << 21
                | (b[at + 1] & 127) << 14
                | (b[at + 2] & 127) << 7
                | (b[at + 3] & 127);
    }

    private static String clock(int ms) {
        ms = Math.max(0, ms);
        return String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60);
    }
}
