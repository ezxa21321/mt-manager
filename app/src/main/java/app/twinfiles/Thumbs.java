package app.twinfiles;

import android.graphics.*;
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
        if (!xml && !name.matches(".*\\.(png|jpe?g|webp|gif|bmp|heic)")) return;
        String key = f.getPath() + f.lastModified() + f.length();
        Bitmap ready = cache.get(key);
        if (ready != null) { show(view, ready); return; }
        worker.execute(() -> {
            try {
                Bitmap made = xml ? text(f) : ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, info, s) -> {
                    int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                    float scale = Math.min(1f, 128f / Math.max(w, h));
                    d.setTargetSize(Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)));
                });
                cache.put(key, made);
                main.post(() -> show(view, made));
            } catch (Exception ignored) { }
        });
    }

    private static void show(ImageView view, Bitmap bitmap) {
        view.setPadding(0, 0, 0, 0);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setClipToOutline(true);
        view.setImageBitmap(bitmap);
    }

    private static Bitmap text(File f) throws Exception {
        byte[] data = Axml.read(f);
        String body = Axml.isBinary(data) ? new Axml(data).xml : new String(data, StandardCharsets.UTF_8);
        Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF1E1E1E);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(9);
        paint.setTypeface(Typeface.MONOSPACE);
        String[] lines = body.split("\n", 10);
        for (int i = 0; i < Math.min(9, lines.length); i++) {
            paint.setColor(i == 0 ? 0xFF7F848E : 0xFF98C379);
            canvas.drawText(lines[i], 4, 11 + i * 10, paint);
        }
        return bitmap;
    }
}
