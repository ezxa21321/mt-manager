package app.twinfiles;

import android.app.Dialog;
import android.graphics.*;
import android.media.MediaPlayer;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;

final class Player {
    private final MainActivity a;
    private final List<File> tracks = new ArrayList<>();
    private final TreeMap<Integer, String> timed = new TreeMap<>();
    private MediaPlayer media;
    private int index, shown = Integer.MIN_VALUE;
    private final TextView title, lyrics, time;
    private final ScrollView scroll;
    private final Wave wave;
    private final MaterialButton play;
    private final TextView artist;
    private final ImageView backdrop;

    static void open(MainActivity a, File f) { new Player(a, f); }

    private Player(MainActivity a, File start) {
        this.a = a;
        File[] all = start.getParentFile().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|wav|ogg|m4a|flac|aac|opus)"));
        if (all != null) tracks.addAll(Arrays.asList(all));
        tracks.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        if (!tracks.contains(start)) tracks.add(start);
        index = tracks.indexOf(start);

        Dialog dialog = new Dialog(a, R.style.App);
        LinearLayout box = column();
        box.setFitsSystemWindows(true);
        box.setPadding(dp(24), dp(8), dp(24), dp(24));

        com.google.android.material.appbar.MaterialToolbar bar = new com.google.android.material.appbar.MaterialToolbar(a);
        bar.setTitle("Now playing");
        bar.setNavigationIcon(Tools.glyph(a, "M7.4,8.6L12,13.2l4.6,-4.6L18,10l-6,6 -6,-6z"));
        bar.setNavigationOnClickListener(v -> dialog.dismiss());

        backdrop = new ImageView(a);
        lyrics = label(18);
        lyrics.setLineSpacing(0, 1.5f);
        lyrics.setPadding(dp(20), dp(20), dp(20), dp(20));
        scroll = new ScrollView(a);
        scroll.addView(lyrics);
        scroll.setVisibility(View.GONE);
        com.google.android.material.card.MaterialCardView card = new com.google.android.material.card.MaterialCardView(a);
        card.setRadius(dp(28));
        card.setStrokeWidth(0);
        card.setCardBackgroundColor(MaterialColors.getColor(a,
                com.google.android.material.R.attr.colorSurfaceContainerHigh, 0x22888888));
        card.addView(backdrop, -1, -1);
        card.addView(scroll, -1, -1);

        title = label(22);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        artist = label(15);
        artist.setAlpha(0.7f);
        wave = new Wave();
        time = label(12);

        MaterialButton toggle = new MaterialButton(a, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        toggle.setText("Lyrics");
        toggle.setOnClickListener(v -> {
            boolean show = scroll.getVisibility() == View.GONE;
            scroll.setVisibility(show ? View.VISIBLE : View.GONE);
            backdrop.setVisibility(show ? View.GONE : View.VISIBLE);
            toggle.setText(show ? "Cover" : "Lyrics");
        });

        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER);
        button(buttons, "M6,5h2v14H6z M19,5v14L9,12z", 64, false, v -> change(-1));
        play = button(buttons, "M8,5v14l11,-7z", 96, true, v -> {
            if (media == null) return;
            if (media.isPlaying()) media.pause(); else media.start();
        });
        button(buttons, "M16,5h2v14h-2z M5,5l10,7 -10,7z", 64, false, v -> change(1));
        button(buttons, "M6,6h12v12H6z", 56, false, v -> {
            if (media == null) return;
            if (media.isPlaying()) media.pause();
            media.seekTo(0);
        });

        box.addView(bar);
        box.addView(card, new LinearLayout.LayoutParams(-1, 0, 1));
        box.addView(title);
        box.addView(artist);
        box.addView(wave, new LinearLayout.LayoutParams(-1, dp(48)));
        box.addView(time);
        box.addView(buttons);
        LinearLayout.LayoutParams center = new LinearLayout.LayoutParams(-2, -2);
        center.gravity = Gravity.CENTER_HORIZONTAL;
        center.topMargin = dp(12);
        box.addView(toggle, center);

        Runnable tick = new Runnable() {
            boolean playing;
            @Override public void run() {
                if (media != null) {
                    int at = media.getCurrentPosition();
                    time.setText(clock(at) + " / " + clock(media.getDuration()));
                    if (playing != media.isPlaying()) {
                        playing = media.isPlaying();
                        play.setIcon(Tools.glyph(a, playing ? "M6,5h4v14H6z M14,5h4v14h-4z" : "M8,5v14l11,-7z"));
                    }
                    follow(at);
                    wave.invalidate();
                }
                wave.postDelayed(this, 40);
            }
        };
        dialog.setContentView(box);
        dialog.getWindow().setWindowAnimations(android.R.style.Animation_InputMethod);
        dialog.setOnDismissListener(d -> { wave.removeCallbacks(tick); release(); });
        dialog.show();
        load();
        wave.post(tick);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(int sp) {
        TextView t = new TextView(a);
        t.setTextSize(sp);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private int dp(int value) { return Math.round(value * a.getResources().getDisplayMetrics().density); }

    private MaterialButton button(LinearLayout row, String icon, int size, boolean main, View.OnClickListener click) {
        MaterialButton b = new MaterialButton(a, null, main
                ? com.google.android.material.R.attr.materialIconButtonFilledStyle
                : com.google.android.material.R.attr.materialIconButtonFilledTonalStyle);
        b.setIcon(Tools.glyph(a, icon));
        b.setIconSize(dp(size / 2));
        b.setIconPadding(0);
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        b.setPadding(0, 0, 0, 0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setGravity(Gravity.CENTER);
        b.setCornerRadius(dp(main ? 28 : size / 2));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(size), dp(size));
        p.setMargins(dp(6), 0, dp(6), 0);
        row.addView(b, p);
        b.setIconPadding(0);
        return b;
    }

    /** Embedded cover art and artist name, with a note icon as the fallback. */
    private void artwork(File f) {
        Bitmap cover = null;
        String name = null;
        android.media.MediaMetadataRetriever info = new android.media.MediaMetadataRetriever();
        try {
            info.setDataSource(f.getPath());
            name = info.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST);
            byte[] data = info.getEmbeddedPicture();
            if (data != null) {
                BitmapFactory.Options small = new BitmapFactory.Options();
                small.inSampleSize = 2;
                cover = BitmapFactory.decodeByteArray(data, 0, data.length, small);
            }
        } catch (RuntimeException ignored) {
        } finally {
            try { info.release(); } catch (Exception ignored) { }
        }
        artist.setText(name == null ? "Unknown artist" : name);
        if (cover != null) {
            backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            backdrop.setImageBitmap(cover);
        } else {
            backdrop.setScaleType(ImageView.ScaleType.CENTER);
            backdrop.setImageDrawable(Tools.glyph(a, "M12,3v10.6a4,4 0,1 0,2 3.4V7h4V3z"));
        }
    }

    private void change(int step) {
        index = (index + step + tracks.size()) % tracks.size();
        load();
    }

    private void release() {
        if (media != null) media.release();
        media = null;
    }

    private void load() {
        release();
        File f = tracks.get(index);
        title.setText(f.getName());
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
        media.setOnCompletionListener(m -> change(1));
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
            timed.put((int) (Integer.parseInt(m.group(1)) * 60000 + Float.parseFloat(m.group(2)) * 1000), m.group(3).trim());
        if (timed.isEmpty())
            lyrics.setText(text.isEmpty() ? "No lyrics. Put a .lrc or .txt file with the same name next to the track." : text);
        scroll.scrollTo(0, 0);
    }

    /** Highlights the current line of timed (.lrc) lyrics. */
    private void follow(int at) {
        if (timed.isEmpty()) return;
        Integer now = timed.floorKey(at);
        int key = now == null ? -1 : now;
        if (key == shown) return;
        shown = key;
        SpannableStringBuilder all = new SpannableStringBuilder();
        int line = 0;
        for (Map.Entry<Integer, String> e : timed.entrySet()) {
            int from = all.length();
            all.append(e.getValue()).append('\n');
            if (e.getKey() == key) {
                line = from;
                int color = MaterialColors.getColor(a, com.google.android.material.R.attr.colorPrimary, 0xFF6750A4);
                all.setSpan(new ForegroundColorSpan(color), from, all.length(), 0);
                all.setSpan(new StyleSpan(Typeface.BOLD), from, all.length(), 0);
            }
        }
        lyrics.setText(all);
        int target = line;
        lyrics.post(() -> {
            if (lyrics.getLayout() != null)
                scroll.smoothScrollTo(0, lyrics.getLayout().getLineTop(lyrics.getLayout().getLineForOffset(target)) - scroll.getHeight() / 3);
        });
    }

    /** Unsynchronized lyrics (USLT) from an ID3v2.3/2.4 tag. */
    private static String embedded(File f) throws IOException {
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            byte[] head = new byte[10];
            in.readFully(head);
            if (head[0] != 'I' || head[1] != 'D' || head[2] != '3' || head[3] < 3) return "";
            int left = safe(head, 6);
            while (left > 10) {
                byte[] frame = new byte[10];
                in.readFully(frame);
                int size = head[3] == 4 ? safe(frame, 4) : java.nio.ByteBuffer.wrap(frame, 4, 4).getInt();
                if (frame[0] == 0 || size <= 0 || size > left) return "";
                byte[] data = new byte[size];
                in.readFully(data);
                left -= 10 + size;
                if (!new String(frame, 0, 4, StandardCharsets.US_ASCII).equals("USLT") || size < 5) continue;
                Charset set = data[0] == 0 ? StandardCharsets.ISO_8859_1 : data[0] == 1 ? StandardCharsets.UTF_16
                        : data[0] == 2 ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_8;
                String body = new String(data, 4, size - 4, set);
                return body.substring(body.indexOf('\0') + 1).replace("\uFEFF", "").replace("\r", "\n");
            }
            return "";
        }
    }

    private static int safe(byte[] b, int at) {
        return (b[at] & 127) << 21 | (b[at + 1] & 127) << 14 | (b[at + 2] & 127) << 7 | (b[at + 3] & 127);
    }

    private static String clock(int ms) { return String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60); }

    /** Seek bar whose played part is a moving wave. */
    private final class Wave extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float phase, height;

        Wave() {
            super(a);
            paint.setStrokeWidth(10);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (media == null || media.getDuration() <= 0) return;
            boolean playing = media.isPlaying();
            height += ((playing ? 16 : 0) - height) * 0.15f;
            if (playing) phase += 0.25f;
            float left = 10, right = getWidth() - 10, mid = getHeight() / 2f;
            float x = left + (right - left) * media.getCurrentPosition() / media.getDuration();
            int primary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary);
            paint.setColor(primary & 0x00FFFFFF | 0x44000000);
            canvas.drawLine(x, mid, right, mid, paint);
            paint.setColor(primary);
            Path path = new Path();
            path.moveTo(left, mid + height * (float) Math.sin(-phase));
            for (float i = left; i <= x; i += 4)
                path.lineTo(i, mid + height * (float) Math.sin((i - left) / 14 - phase));
            canvas.drawPath(path, paint);
            canvas.drawLine(x, mid - 30, x, mid + 30, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (media == null) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
            float part = Math.max(0, Math.min(1, (e.getX() - 10) / (getWidth() - 20)));
            media.seekTo((int) (part * media.getDuration()));
            return true;
        }
    }
}
