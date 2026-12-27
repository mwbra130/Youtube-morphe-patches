/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7(b) and 7(c) terms that apply to this code.
 */

package app.morphe.extension.youtube.patches;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.WindowListeners;
import app.morphe.extension.shared.ui.glass.GlassBackdrop;
import app.morphe.extension.shared.ui.glass.GlassCapsuleDrawable;
import app.morphe.extension.youtube.settings.Settings;

/**
 * Draws the top header full width as frosted glass, in place of its solid background:
 * the page behind the header is blurred with the same backdrop the glass snackbar and
 * the glass miniplayer use, tinted by {@link GlassCapsuleDrawable} stretched to the
 * whole header with square corners, and the status bar is made transparent so it
 * follows the header instead of ending in a solid strip above it.
 * <p>
 * This is not the floating liquid glass capsule. The header keeps its place and size,
 * and only its background changes.
 */
@SuppressWarnings("unused")
public final class FrostedGlassHeader {

    private static final Set<View> applied = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * Injection point. Called with the toolbar of the browse pages and with the
     * toolbar of the Morphe settings.
     */
    public static void apply(View toolbar) {
        // Precedence if both header styles are on: the floating liquid glass capsule
        // (FROSTED_HEADER) wins and this full-width frosted glass yields, so the two
        // never fight over the toolbar background. Turning the capsule off and
        // restarting brings the frosted glass back.
        if (toolbar == null || !Settings.FROSTED_GLASS_HEADER.get()
                || Settings.FROSTED_HEADER.get() || !applied.add(toolbar)) return;

        GlassCapsuleDrawable glass = new GlassCapsuleDrawable(
                toolbar, new GlassHost(toolbar), 1, false, 0.35f);

        // The app hands the header its own background again, such as when a page is
        // opened or the theme changes, so the glass is put back whenever that happens,
        // as the glass navigation bar does. A blurred background of the app is kept
        // inside the glass by setAppBackground(); a plain color is dropped and the
        // page behind the header is blurred instead.
        toolbar.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                Drawable background = toolbar.getBackground();
                if (background != glass) {
                    toolbar.setBackground(glass);
                    glass.setAppBackground(background);
                }
                glass.updateStyle();
                if (toolbar.isShown()) {
                    makeStatusBarTransparent(toolbar);
                }
            } catch (Exception ex) {
                Logger.printException(() -> "Frosted glass header pre draw failure", ex);
            }
            return true;
        });
        toolbar.invalidate();
    }

    /**
     * The status bar follows the header: transparent, so no solid strip is left above
     * the glass. Only an opaque color of the app is replaced, as in PageAmbientColors;
     * a translucent scrim the app set itself is left alone. The app sets the color
     * again when another page is opened, and the pre draw listener above clears it
     * again while the header is shown. Over the Shorts player the header is hidden
     * and the color the app gives the player is kept.
     */
    @SuppressWarnings("deprecation")
    private static void makeStatusBarTransparent(View toolbar) {
        Activity activity = Utils.getActivity();
        if (activity == null) return;
        Window window = activity.getWindow();
        if (window.peekDecorView() != toolbar.getRootView()) return;
        if (Color.alpha(window.getStatusBarColor()) == 255) {
            window.setStatusBarColor(Color.TRANSPARENT);
        }
    }

    /**
     * Draws the page behind the header as its glass, full width.
     */
    private static final class GlassHost implements GlassCapsuleDrawable.Host {
        private static final float BLUR_RADIUS = Dim.dp20;

        private final View toolbar;
        private final List<View> viewsBehind = new ArrayList<>();
        private final Paint fadePaint = new Paint();
        @Nullable
        private GlassBackdrop backdrop;
        private boolean backdropFailed;
        private float fadeTop = Float.NaN;
        private float fadeBottom = Float.NaN;
        private int fadeColor;

        GlassHost(View toolbar) {
            this.toolbar = toolbar;
            // The page is blurred again when it scrolls under the header.
            ViewTreeObserver.OnScrollChangedListener scrollListener = toolbar::invalidate;
            WindowListeners.addWhileAttached(toolbar,
                    observer -> observer.addOnScrollChangedListener(scrollListener),
                    observer -> observer.removeOnScrollChangedListener(scrollListener));
        }

        @Override
        public void getCapsule(Rect bounds, RectF capsule) {
            // Full width, edge to edge. Not a floating capsule.
            capsule.set(bounds);
        }

        @Nullable
        @Override
        public View getSelectedTabView() {
            return null;
        }

        @Override
        public float getCornerRadius(RectF capsule) {
            return 0;
        }

        /**
         * A fade into the background of the app at the bottom edge, so the header
         * ends gradually over the page instead of in a hard line. The blur itself
         * has one radius; this only strengthens the tint towards the bottom.
         */
        @Override
        public void drawReflections(Canvas canvas, RectF capsule, float radius) {
            final int background = ThemeUtils.getAppBackgroundColor();
            if (capsule.top != fadeTop || capsule.bottom != fadeBottom || background != fadeColor) {
                fadeTop = capsule.top;
                fadeBottom = capsule.bottom;
                fadeColor = background;
                fadePaint.setShader(new LinearGradient(0, capsule.top, 0, capsule.bottom,
                        Color.TRANSPARENT,
                        Color.argb(90, Color.red(background), Color.green(background), Color.blue(background)),
                        Shader.TileMode.CLAMP));
            }
            canvas.drawRect(capsule, fadePaint);
        }

        /**
         * The page behind the header is blurred on Android 12 and later, like the
         * glass snackbar. Before, or if blurring fails, the header is covered by
         * the background of the app under the tint of the glass, so the sharp page
         * never shows through.
         */
        @Override
        public void drawBackdrop(Canvas canvas) {
            final int background = ThemeUtils.getAppBackgroundColor();
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || backdropFailed
                    || !canvas.isHardwareAccelerated()) {
                canvas.drawColor(background);
                return;
            }

            try {
                GlassBackdrop.collectViewsBehind(toolbar, null, viewsBehind);
                if (backdrop == null) {
                    backdrop = new GlassBackdrop("FrostedGlassHeader", BLUR_RADIUS);
                }
                backdrop.draw(canvas, toolbar, viewsBehind, background);
            } catch (Exception ex) {
                backdropFailed = true;
                Logger.printException(() -> "Frosted glass header backdrop failure", ex);
                canvas.drawColor(background);
            } finally {
                viewsBehind.clear();
            }
        }
    }

    private FrostedGlassHeader() {
    }
}
