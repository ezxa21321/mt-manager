package app.twinfiles;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.LinearLayout;
import com.google.android.material.button.MaterialButton;
import java.io.*;
import java.nio.file.*;

final class Crop {
    static void open(MainActivity a, File f, File folder) {
        Bitmap bitmap;
        try {
            bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, info, s) -> {
                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                d.setTargetSampleSize(Math.max(1, Math.max(info.getSize().getWidth(), info.getSize().getHeight()) / 4096));
            });
        } catch (IOException e) { a.toast("Could not open: " + e.getMessage()); return; }
        Dialog dialog = new Dialog(a, R.style.App);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setFitsSystemWindows(true);
        CropView view = new CropView(a, bitmap);
        box.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
        MaterialButton save = new MaterialButton(a);
        save.setText("Save cropped copy");
        save.setOnClickListener(v -> {
            Rect r = view.selection();
            File out = new File(folder, f.getName().replaceAll("\\.\\w+$", "") + "_cropped.png");
            dialog.dismiss();
            a.run(() -> {
                try (OutputStream o = Files.newOutputStream(out.toPath(), StandardOpenOption.CREATE_NEW)) {
                    Bitmap.createBitmap(bitmap, r.left, r.top, r.width(), r.height()).compress(Bitmap.CompressFormat.PNG, 100, o);
                }
            });
        });
        box.addView(save, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(box);
        dialog.getWindow().setWindowAnimations(android.R.style.Animation_InputMethod);
        view.setScaleX(0.9f);
        view.setScaleY(0.9f);
        view.animate().scaleX(1f).scaleY(1f).setStartDelay(100).setDuration(250);
        dialog.show();
    }

    private static final class CropView extends View {
        private final Bitmap bitmap;
        private final RectF image = new RectF(), crop = new RectF();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int corner = -1;
        private float lastX, lastY;

        CropView(MainActivity a, Bitmap bitmap) { super(a); this.bitmap = bitmap; }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            float scale = Math.min((w - 60f) / bitmap.getWidth(), (h - 60f) / bitmap.getHeight());
            float iw = bitmap.getWidth() * scale, ih = bitmap.getHeight() * scale;
            image.set((w - iw) / 2, (h - ih) / 2, (w + iw) / 2, (h + ih) / 2);
            crop.set(image);
        }

        @Override protected void onDraw(Canvas c) {
            c.drawBitmap(bitmap, null, image, paint);
            paint.setColor(0x99000000);
            paint.setStyle(Paint.Style.FILL);
            c.save();
            c.clipOutRect(crop);
            c.drawRect(image, paint);
            c.restore();
            paint.setColor(Color.WHITE);
            for (int i = 0; i < 4; i++)
                c.drawCircle(i % 2 == 0 ? crop.left : crop.right, i < 2 ? crop.top : crop.bottom, 24, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4);
            c.drawRect(crop, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                corner = -1;
                for (int i = 0; i < 4; i++)
                    if (Math.hypot(x - (i % 2 == 0 ? crop.left : crop.right), y - (i < 2 ? crop.top : crop.bottom)) < 90) corner = i;
            } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                if (corner < 0) {
                    float dx = Math.max(image.left - crop.left, Math.min(x - lastX, image.right - crop.right));
                    float dy = Math.max(image.top - crop.top, Math.min(y - lastY, image.bottom - crop.bottom));
                    crop.offset(dx, dy);
                } else {
                    if (corner % 2 == 0) crop.left = Math.max(image.left, Math.min(x, crop.right - 60));
                    else crop.right = Math.min(image.right, Math.max(x, crop.left + 60));
                    if (corner < 2) crop.top = Math.max(image.top, Math.min(y, crop.bottom - 60));
                    else crop.bottom = Math.min(image.bottom, Math.max(y, crop.top + 60));
                }
                invalidate();
            }
            lastX = x;
            lastY = y;
            return true;
        }

        Rect selection() {
            float k = bitmap.getWidth() / image.width();
            int left = Math.max(0, (int) ((crop.left - image.left) * k)), top = Math.max(0, (int) ((crop.top - image.top) * k));
            int w = Math.max(1, Math.min(bitmap.getWidth() - left, Math.round(crop.width() * k)));
            int h = Math.max(1, Math.min(bitmap.getHeight() - top, Math.round(crop.height() * k)));
            return new Rect(left, top, left + w, top + h);
        }
    }
}
