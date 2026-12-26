package app.twinfiles;

import android.app.Dialog;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Full-screen pictures: swipe between the images of a folder or archive, crop, copy. */
final class ImageViewer {
    private final MainActivity a;
    private final List<File> images;
    private final File other;
    private int index;
    private File shown;
    private final ImageView picture;
    private final MaterialToolbar bar;

    static boolean isImage(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|webp|gif|bmp|heic)");
    }

    ImageViewer(MainActivity a, List<File> images, int start, File other) {
        this.a = a;
        this.images = images;
        this.other = other;
        index = start;
        Dialog dialog = new Dialog(a, R.style.App);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setFitsSystemWindows(true);
        bar = new MaterialToolbar(a);
        bar.getMenu().add("Close").setOnMenuItemClickListener(i -> { dialog.dismiss(); return true; });
        picture = new ImageView(a);
        GestureDetector swipes = new GestureDetector(a, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent from, MotionEvent to, float vx, float vy) {
                if (Math.abs(vx) <= Math.abs(vy)) return false;
                step(vx < 0 ? 1 : -1);
                return true;
            }
        });
        picture.setOnTouchListener((v, e) -> swipes.onTouchEvent(e));
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER);
        buttons.setPadding(16, 8, 16, 16);
        button(buttons, "Crop", () -> { if (shown != null) Crop.open(a, shown, folder()); });
        button(buttons, "Copy", this::copy);
        box.addView(bar);
        box.addView(picture, new LinearLayout.LayoutParams(-1, 0, 1));
        box.addView(buttons);
        dialog.setContentView(box);
        dialog.getWindow().setWindowAnimations(android.R.style.Animation_InputMethod);
        dialog.show();
        load(0);
    }

    private void button(LinearLayout row, String text, Runnable action) {
        MaterialButton button = new MaterialButton(a, null, com.google.android.material.R.attr.materialIconButtonFilledTonalStyle);
        button.setText(text);
        button.setPadding(48, 0, 48, 0);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
        size.setMargins(12, 0, 12, 0);
        row.addView(button, size);
    }

    private void step(int by) {
        int next = index + by;
        if (next < 0 || next >= images.size()) return;
        index = next;
        load(by);
    }

    /** Where new files go: next to the picture, or the other pane for pictures in an archive. */
    private File folder() {
        File f = images.get(index);
        File archive = Arc.find(f);
        return archive == null && !f.getPath().startsWith(a.getCacheDir().getPath()) ? f.getParentFile() : other;
    }

    private void load(int direction) {
        int wanted = index;
        File f = images.get(wanted);
        bar.setTitle(f.getName());
        bar.setSubtitle((wanted + 1) + " / " + images.size());
        shown = null;
        new Thread(() -> {
            try {
                File real = Arc.real(a, f);
                Drawable drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(real), (d, info, s) ->
                        d.setTargetSampleSize(Math.max(1, Math.max(info.getSize().getWidth(), info.getSize().getHeight()) / 2048)));
                a.runOnUiThread(() -> {
                    if (wanted != index) return;
                    shown = real;
                    picture.setImageDrawable(drawable);
                    if (drawable instanceof Animatable) ((Animatable) drawable).start();
                    picture.setTranslationX(direction * picture.getWidth() / 3f);
                    picture.setAlpha(0f);
                    picture.animate().translationX(0).alpha(1f).setDuration(220);
                });
            } catch (IOException e) {
                a.runOnUiThread(() -> a.toast("Could not open: " + e.getMessage()));
            }
        }).start();
    }

    private void copy() {
        File source = shown;
        if (source == null) return;
        new MaterialAlertDialogBuilder(a).setTitle("Copy image")
                .setItems(new String[]{"To the other pane", "To clipboard"}, (d, w) -> {
                    if (w == 0) a.run(() -> {
                        File out = new File(other, source.getName());
                        Files.copy(source.toPath(), out.toPath());
                    });
                    else {
                        Uri uri = androidx.core.content.FileProvider.getUriForFile(a, a.getPackageName() + ".files", source);
                        a.getSystemService(ClipboardManager.class)
                                .setPrimaryClip(ClipData.newUri(a.getContentResolver(), source.getName(), uri));
                        a.toast("Copied to clipboard");
                    }
                }).show();
    }
}
