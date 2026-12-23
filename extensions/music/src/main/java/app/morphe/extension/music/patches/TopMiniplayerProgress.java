/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.music.shared.VideoInformation;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.Dim;

final class TopMiniplayerProgress extends Drawable implements View.OnAttachStateChangeListener, Runnable {
    private static final int MINI_PLAYER = ResourceUtils.getIdentifier(ResourceType.ID, "mini_player");
    static final boolean ENABLED = Settings.MINIPLAYER_TOP_PROGRESS.get() && MINI_PLAYER != 0;
    private static WeakReference<View> currentView = new WeakReference<>(null);
    private static boolean lookupPosted;

    private final View miniplayer;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] location = new int[2];
    private final Rect visibleRect = new Rect();
    private float fraction = -1;
    private int color = Color.WHITE;

    private TopMiniplayerProgress(View miniplayer) {
        this.miniplayer = miniplayer;
        miniplayer.addOnAttachStateChangeListener(this);
        if (miniplayer.isAttachedToWindow()) onViewAttachedToWindow(miniplayer);
    }

    static void findMiniplayer(View anchor) {
        if (!ENABLED || lookupPosted) return;
        View previous = currentView.get();
        if (previous != null && previous.isAttachedToWindow()) return;

        lookupPosted = true;
        anchor.post(() -> {
            lookupPosted = false;
            try {
                View found = anchor.getRootView().findViewById(MINI_PLAYER);
                if (found != null && found != currentView.get()) {
                    currentView = new WeakReference<>(found);
                    new TopMiniplayerProgress(found);
                }
            } catch (Exception ex) {
                Logger.printException(() -> "Top miniplayer progress lookup failure", ex);
            }
        });
    }

    @Override
    public void onViewAttachedToWindow(@NonNull View view) {
        view.getOverlay().add(this);
        view.removeCallbacks(this);
        run();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View view) {
        view.removeCallbacks(this);
        view.getOverlay().remove(this);
    }

    @Override
    public void run() {
        if (!miniplayer.isAttachedToWindow()) return;
        try {
            update();
        } catch (Exception ex) {
            Logger.printException(() -> "Top miniplayer progress update failure", ex);
        }
        miniplayer.postDelayed(this, 500);
    }

    private void update() {
        float next = -1;
        miniplayer.getLocationInWindow(location);
        final boolean top = location[1] < miniplayer.getRootView().getHeight() / 2f;
        final boolean hideGlassProgress = Settings.MINIPLAYER_GLASS.get()
                && !Settings.MINIPLAYER_GLASS_NORMAL_IN_PANELS.get()
                && Settings.MINIPLAYER_GLASS_HIDE_PROGRESS_BAR.get();
        if (top && !hideGlassProgress && miniplayer.isShown()
                && miniplayer.getAlpha() >= 0.85f && miniplayer.getHeight() > 0
                && !nativeTimeBarVisible()) {
            long length = VideoInformation.getVideoLength();
            long time = VideoInformation.getVideoTime();
            if (length > 0 && time >= 0 && !VideoInformation.getVideoId().isEmpty()) {
                next = Math.min(1f, (float) time / length);
            }
        }

        boolean changed = fraction != next;
        fraction = next;
        int foreground = Color.luminance(ThemeUtils.getAppBackgroundColor() | 0xFF000000) > 0.5f
                ? Color.BLACK : Color.WHITE;
        changed |= color != foreground;
        color = foreground;
        if (getBounds().width() != miniplayer.getWidth() || getBounds().height() != miniplayer.getHeight()) {
            setBounds(0, 0, miniplayer.getWidth(), miniplayer.getHeight());
            changed = true;
        }
        if (changed) invalidateSelf();
    }

    private boolean nativeTimeBarVisible() {
        if (miniplayer.getParent() instanceof ViewGroup parent) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child instanceof MusicGlassMiniplayer.TimeBar && child.isShown()
                        && child.getAlpha() >= 0.85f && child.getGlobalVisibleRect(visibleRect)) {
                    Rect clip = child.getClipBounds();
                    if (clip == null || !clip.isEmpty()) return true;
                }
            }
        }
        return false;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (fraction < 0) return;
        Rect bounds = getBounds();
        float inset = Dim.dp(12);
        float left = bounds.left + inset;
        float right = Math.max(left, bounds.right - inset);
        float bottom = bounds.bottom;
        float top = bottom - Dim.dp(2);
        paint.setColor((color & 0x00FFFFFF) | 0x44000000);
        canvas.drawRect(left, top, right, bottom, paint);
        paint.setColor(color);
        canvas.drawRect(left, top, left + fraction * (right - left), bottom, paint);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
