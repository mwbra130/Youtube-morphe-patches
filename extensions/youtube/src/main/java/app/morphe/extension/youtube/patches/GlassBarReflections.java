/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.View;
import android.view.Window;

import java.util.Arrays;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.Dim;

/** Reflected light follows the page at the top edge of the capsule, without sampling the buttons. */
final class GlassBarReflections {
    private static final int COLUMNS = 8;
    private static final int ROWS = 2;
    private static final int MIN_CHROMA = 16;
    private static final int INTERVAL_MS = 125;
    private static final int MAX_ALPHA = 76;
    private static final int RIM_ALPHA = 155;

    private final boolean edge = YouTubeGlassNavigationBar.getRimScale() > 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Bitmap strip = Bitmap.createBitmap(COLUMNS, ROWS, Bitmap.Config.ARGB_8888);
    private final int[] location = new int[2];
    private final int[] samples = new int[COLUMNS * ROWS];
    private final int[] pixels = new int[COLUMNS];
    private final int[] colors = new int[COLUMNS];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rim = new RectF();
    private long nextSample;
    private boolean pending;
    private boolean hasColor;

    void sample(View bar, int capsuleTop) {
        if (pending || SystemClock.uptimeMillis() < nextSample || !bar.isShown()
                || !bar.isAttachedToWindow() || bar.getAlpha() == 0) return;
        nextSample = SystemClock.uptimeMillis() + INTERVAL_MS;
        Activity activity = Utils.getActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Window window = activity.getWindow();
        if (window.getDecorView() != bar.getRootView() || !window.getDecorView().isShown()) return;
        bar.getLocationInWindow(location);
        final int left = location[0] + bar.getPaddingLeft();
        final int right = location[0] + bar.getWidth() - bar.getPaddingRight();
        // Straddle the top edge. One row sees through the glass and the other samples
        // the untinted page, limiting feedback from the previous reflection.
        final int bottom = location[1] + capsuleTop + Dim.dp8;
        if (left < 0 || right <= left || right > bar.getRootView().getWidth()
                || bottom < 2 * Dim.dp8 || bottom > bar.getRootView().getHeight()) return;
        Rect source = new Rect(left, bottom - 2 * Dim.dp8, right, bottom);
        pending = true;
        // PixelCopy can block on Android versions before 14. Only one copy can be in flight.
        Utils.runOnBackgroundThread(() -> {
            try {
                PixelCopy.request(window, source, strip, result -> {
                    pending = false;
                    if (!bar.isAttachedToWindow()) return;
                    try {
                        if (result == PixelCopy.SUCCESS) {
                            strip.getPixels(samples, 0, COLUMNS, 0, 0, COLUMNS, ROWS);
                            for (int i = 0; i < COLUMNS; i++) {
                                pixels[i] = reflection(samples[i], samples[i + COLUMNS]);
                            }
                        } else {
                            Arrays.fill(pixels, 0);
                        }
                        if (Arrays.equals(pixels, colors)) return;
                        System.arraycopy(pixels, 0, colors, 0, COLUMNS);
                        hasColor = false;
                        for (int color : colors) {
                            if (color != 0) {
                                hasColor = true;
                                break;
                            }
                        }
                        paint.setShader(null);
                        bar.invalidate();
                    } catch (Exception ex) {
                        Logger.printDebug(() -> "Glass reflection update failure", ex);
                    }
                }, handler);
            } catch (Exception ex) {
                handler.post(() -> pending = false);
                Logger.printDebug(() -> "Glass reflection copy failure", ex);
            }
        });
    }

    /** Keep neutral pages untinted. Vivid images produce a brighter reflection. */
    static int reflection(int above, int behind) {
        final int r = (((above >> 16) & 255) + ((behind >> 16) & 255)) / 2;
        final int g = (((above >> 8) & 255) + ((behind >> 8) & 255)) / 2;
        final int b = ((above & 255) + (behind & 255)) / 2;
        final int chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
        if (chroma < MIN_CHROMA) return 0;
        return (Math.min(255, chroma * 2) << 24) | (r << 16) | (g << 8) | b;
    }

    private float lastLeft;
    private float lastRight;

    void draw(Canvas canvas, RectF capsule, float radius) {
        if (!hasColor || capsule.isEmpty()) return;
        if (paint.getShader() == null || lastLeft != capsule.left || lastRight != capsule.right) {
            lastLeft = capsule.left;
            lastRight = capsule.right;
            paint.setShader(new LinearGradient(lastLeft, 0, lastRight, 0, colors, null, Shader.TileMode.CLAMP));
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(MAX_ALPHA);
        canvas.drawRoundRect(capsule, radius, radius, paint);
        if (!edge) return;
        final float stroke = Dim.dp2;
        rim.set(capsule);
        rim.inset(stroke / 2, stroke / 2);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setAlpha(RIM_ALPHA);
        final float innerRadius = Math.max(0, radius - stroke / 2);
        canvas.drawRoundRect(rim, innerRadius, innerRadius, paint);
    }
}
