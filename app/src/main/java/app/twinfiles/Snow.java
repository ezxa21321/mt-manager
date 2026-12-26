package app.twinfiles;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Random;

/** Falling snow and a drift lying on top of the bottom bar. Never takes touches. */
final class Snow extends View {
    private static final int COUNT = 70;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path drift = new Path();
    private final View bar;
    private final float[] x = new float[COUNT], y = new float[COUNT], size = new float[COUNT];
    private final float density;
    private long last;

    Snow(Context context, View bar) {
        super(context);
        this.bar = bar;
        density = getResources().getDisplayMetrics().density;
        Random random = new Random();
        for (int i = 0; i < COUNT; i++) {
            x[i] = random.nextFloat();
            y[i] = random.nextFloat();
            size[i] = 1.2f + random.nextFloat() * 2.3f;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        long now = System.currentTimeMillis();
        float seconds = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1000f);
        last = now;
        // measured on screen, so system bar padding cannot shift the drift
        int[] own = new int[2], panel = new int[2];
        getLocationInWindow(own);
        bar.getLocationInWindow(panel);
        float ground = panel[1] - own[1];
        paint.setColor(Color.WHITE);
        paint.setAlpha(200);
        for (int i = 0; i < COUNT; i++) {
            // bigger flakes are closer, so they fall faster
            y[i] += seconds * size[i] * 0.025f;
            if (y[i] > 1) y[i] -= 1;
            float sway = (float) Math.sin(now / 900.0 + i) * 8 * density;
            canvas.drawCircle(x[i] * getWidth() + sway, y[i] * ground, size[i] * density, paint);
        }
        drawDrift(canvas, getWidth(), ground);
        postInvalidateOnAnimation();
    }

    private void drawDrift(Canvas canvas, float w, float top) {
        float d = density, left = 14 * d, right = w - 14 * d, span = right - left;
        drift.reset();
        drift.moveTo(left, top + 14 * d);
        // upper edge: uneven soft mounds
        drift.cubicTo(left + 8 * d, top - 2 * d, left + 24 * d, top - 9 * d, left + span * 0.14f, top - 9 * d);
        drift.cubicTo(left + span * 0.26f, top - 13 * d, left + span * 0.34f, top - 7 * d, left + span * 0.48f, top - 11 * d);
        drift.cubicTo(left + span * 0.62f, top - 8 * d, left + span * 0.72f, top - 9 * d, left + span * 0.82f, top - 14 * d);
        drift.cubicTo(right - 30 * d, top - 13 * d, right - 6 * d, top - 2 * d, right, top + 14 * d);
        // lower edge
        drift.cubicTo(right - 6 * d, top + 17 * d, right - 16 * d, top + 4 * d, left + span * 0.66f, top + 3 * d);
        drift.cubicTo(left + span * 0.4f, top + 5 * d, left + span * 0.2f, top + d, left + 36 * d, top + 4 * d);
        drift.cubicTo(left + 16 * d, top + 5 * d, left + 4 * d, top + 19 * d, left, top + 14 * d);
        drift.close();
        paint.setAlpha(255);
        paint.setShader(new LinearGradient(0, top - 14 * d, 0, top + 14 * d, 0xFFFFFFFF, 0xFFDCE6F2, Shader.TileMode.CLAMP));
        canvas.drawPath(drift, paint);
        paint.setShader(null);
    }
}
