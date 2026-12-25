package app.twinfiles;

import android.graphics.*;
import android.util.Xml;
import androidx.core.graphics.PathParser;
import org.xmlpull.v1.XmlPullParser;
import java.io.StringReader;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

final class Thumbs {
    private static final LruCache<String, Bitmap> cache = new LruCache<>(200);
    private static final ExecutorService worker = Executors.newFixedThreadPool(2);
    private static final Handler main = new Handler(Looper.getMainLooper());

    static void load(ImageView view, File f) {
        String name = f.getName().toLowerCase();
        boolean xml = name.endsWith(".xml");
        boolean video = name.matches(".*\\.(mp4|mkv|webm|3gp|mov)");
        if (!video && !xml && !name.matches(".*\\.(png|jpe?g|webp|gif|bmp|heic)")) return;
        String key = f.getPath() + f.lastModified() + f.length();
        Bitmap ready = cache.get(key);
        if (ready != null) { show(view, ready); return; }
        worker.execute(() -> {
            try {
                Bitmap made = video ? frame(f) : xml ? render(f) : ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, info, s) -> {
                    int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                    float scale = Math.min(1f, 128f / Math.max(w, h));
                    d.setTargetSize(Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)));
                });
                if (made == null) return;
                cache.put(key, made);
                main.post(() -> {
                    show(view, made);
                    view.setAlpha(0f);
                    view.animate().alpha(1f).setDuration(180);
                });
            } catch (Exception ignored) { }
        });
    }

    private static void show(ImageView view, Bitmap bitmap) {
        view.setPadding(0, 0, 0, 0);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setClipToOutline(true);
        view.clearColorFilter();
        view.setImageBitmap(bitmap);
        view.setVisibility(android.view.View.VISIBLE);
    }

    /** A frame of the video with a play mark on it. */
    private static Bitmap frame(File f) throws java.io.IOException {
        Bitmap shot = android.media.ThumbnailUtils.createVideoThumbnail(f, new android.util.Size(128, 128), null)
                .copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(shot);
        float x = shot.getWidth() / 2f, y = shot.getHeight() / 2f, r = Math.min(x, y) * 0.45f;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0x99000000);
        canvas.drawCircle(x, y, r, paint);
        paint.setColor(Color.WHITE);
        Path play = new Path();
        play.moveTo(x - r * 0.3f, y - r * 0.45f);
        play.lineTo(x + r * 0.5f, y);
        play.lineTo(x - r * 0.3f, y + r * 0.45f);
        play.close();
        canvas.drawPath(play, paint);
        return shot;
    }

    /** Draws vector and shape drawables; returns null for other XML. */
    private static Bitmap render(File f) throws Exception {
        byte[] data = Axml.read(f);
        String body = Axml.isBinary(data) ? new Axml(data).xml : new String(data, StandardCharsets.UTF_8);
        XmlPullParser x = Xml.newPullParser();
        x.setInput(new StringReader(body));
        Bitmap bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        String root = null;
        int fill = 0xFFB0B0B0;
        float radius = 0;
        for (int e = x.next(); e != XmlPullParser.END_DOCUMENT; e = x.next()) {
            if (e == XmlPullParser.END_TAG && x.getName().equals("group")) canvas.restore();
            if (e != XmlPullParser.START_TAG) continue;
            String tag = x.getName();
            if (root == null) {
                root = tag;
                if (!tag.equals("vector") && !tag.equals("shape")) return null;
                if (tag.equals("vector")) {
                    canvas.drawColor(0xFF606060);
                    canvas.scale(128 / number(x, "viewportWidth", 24), 128 / number(x, "viewportHeight", 24));
                }
            }
            if (tag.equals("group")) {
                canvas.save();
                float px = number(x, "pivotX", 0), py = number(x, "pivotY", 0);
                canvas.translate(number(x, "translateX", 0) + px, number(x, "translateY", 0) + py);
                canvas.rotate(number(x, "rotation", 0));
                canvas.scale(number(x, "scaleX", 1), number(x, "scaleY", 1));
                canvas.translate(-px, -py);
            }
            if (tag.equals("path") && attr(x, "pathData") != null) {
                Path path = PathParser.createPathFromPathData(attr(x, "pathData"));
                if ("evenOdd".equals(attr(x, "fillType")) || "1".equals(attr(x, "fillType"))) path.setFillType(Path.FillType.EVEN_ODD);
                if (attr(x, "fillColor") != null) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(color(attr(x, "fillColor")));
                    canvas.drawPath(path, paint);
                }
                if (attr(x, "strokeColor") != null) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(number(x, "strokeWidth", 1));
                    paint.setColor(color(attr(x, "strokeColor")));
                    canvas.drawPath(path, paint);
                }
            }
            if (tag.equals("solid") && attr(x, "color") != null) fill = color(attr(x, "color"));
            if (tag.equals("corners")) radius = number(x, "radius", 0);
        }
        if (root == null) return null;
        if (root.equals("shape")) {
            paint.setColor(fill);
            canvas.drawRoundRect(8, 8, 120, 120, radius * 2, radius * 2, paint);
        }
        return bitmap;
    }

    private static String attr(XmlPullParser x, String name) {
        for (int i = 0; i < x.getAttributeCount(); i++) {
            String key = x.getAttributeName(i);
            if (key.equals(name) || key.endsWith(":" + name)) return x.getAttributeValue(i);
        }
        return null;
    }

    private static float number(XmlPullParser x, String name, float fallback) {
        String value = attr(x, name);
        if (value == null) return fallback;
        try { return Float.parseFloat(value.replaceAll("[a-z%]+$", "")); }
        catch (NumberFormatException e) { return fallback; }
    }

    private static int color(String value) {
        try {
            if (value.matches("#[0-9a-fA-F]{3,4}")) value = value.replaceAll("([0-9a-fA-F])", "$1$1");
            return Color.parseColor(value);
        } catch (IllegalArgumentException e) { return Color.WHITE; }
    }
}
