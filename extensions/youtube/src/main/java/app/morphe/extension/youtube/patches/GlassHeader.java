package app.morphe.extension.youtube.patches;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.settings.preference.SeekBarPreference;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.glass.GlassBackdrop;
import app.morphe.extension.shared.ui.glass.GlassCapsuleDrawable;
import app.morphe.extension.youtube.settings.Settings;
import app.morphe.extension.youtube.shared.PlayerType;
import app.morphe.extension.youtube.shared.ShortsPlayerState;

@SuppressWarnings("unused")
public final class GlassHeader {

    private static final Set<View> applied = Collections.newSetFromMap(new WeakHashMap<>());

    public static void apply(View toolbar) {
        if (toolbar == null || !Settings.FROSTED_HEADER.get() || !applied.add(toolbar)) return;

        HeaderHost host = new HeaderHost(toolbar);
        MaskOverlay overlay = new MaskOverlay(toolbar, host);
        toolbar.post(() -> {
            View root = toolbar.getRootView();
            if (root != null) {
                overlay.setBounds(0, 0, root.getWidth(), root.getHeight());
                root.getOverlay().add(overlay);
            }
        });
        GlassCapsuleDrawable glass = new GlassCapsuleDrawable(toolbar, host,
                SeekBarPreference.clampToRange(Settings.NAVIGATION_BAR_GLASS_OPACITY) / 50f, false, 1f);
        glass.setAppBackground(null);

        toolbar.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                if (toolbar.getBackground() != glass) {
                    toolbar.setBackground(glass);
                    glass.setAppBackground(null);
                }
                glass.updateStyle();
                overlay.refresh();
            } catch (Exception ex) {
                Logger.printException(() -> "Glass header pre draw failure", ex);
            }
            return true;
        });
        toolbar.invalidate();
    }

    private static final class HeaderHost implements GlassCapsuleDrawable.Host {
        private final View toolbar;
        @Nullable
        private GlassBackdrop backdrop;
        final RectF lastCapsule = new RectF();

        static boolean maskEnabled() {
            return !ShortsPlayerState.isOpen()
                    && !PlayerType.getCurrent().isMaximizedOrFullscreen();
        }

        @Override
        public boolean drawCapsule(GlassCapsuleDrawable drawable, Canvas canvas, RectF capsule) {
            lastCapsule.set(capsule);
            if (maskEnabled()) {
                canvas.drawColor(ThemeUtils.getAppBackgroundColor());
            }
            return false;
        }

        HeaderHost(View toolbar) {
            this.toolbar = toolbar;
        }

        @Override
        public void getCapsule(Rect bounds, RectF capsule) {
            float vertical = Dim.dp(4);
            float[] content = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
            if (toolbar instanceof ViewGroup group) {
                collectContent(group, 0f, bounds.width(), content);
            }
            if (content[1] <= content[0]) {
                capsule.set(0, 0, 0, 0);
                return;
            }
            float padding = Dim.dp(6);
            float edge = Dim.dp(8);
            float left = Math.max(bounds.left + edge, bounds.left + content[0] - padding);
            float right = Math.min(bounds.right - edge, bounds.left + content[1] + padding);
            float height = bounds.height() - 2 * vertical;
            if (right - left < height) {
                float center = (left + right) / 2;
                left = Math.max(bounds.left + edge, center - height / 2);
                right = Math.min(bounds.right - edge, left + height);
                left = Math.max(bounds.left + edge, right - height);
            }
            capsule.set(left, bounds.top + vertical, right, bounds.bottom - vertical);
        }

        private void collectContent(ViewGroup parent, float offset, float toolbarWidth, float[] content) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0.01f
                        || child.getWidth() <= 0 || child.getHeight() <= 0) {
                    continue;
                }
                float left = offset + child.getLeft() + child.getTranslationX();
                float right = left + child.getWidth();
                if (right <= 0 || left >= toolbarWidth) continue;
                if (child instanceof ViewGroup group && child.getWidth() > toolbarWidth * 0.6f
                        && group.getChildCount() > 0) {
                    float[] inner = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
                    collectContent(group, left, toolbarWidth, inner);
                    if (inner[1] > inner[0]) {
                        content[0] = Math.min(content[0], inner[0]);
                        content[1] = Math.max(content[1], inner[1]);
                        continue;
                    }
                }
                if (child.getWidth() >= toolbarWidth * 0.98f) continue;
                content[0] = Math.min(content[0], left);
                content[1] = Math.max(content[1], right);
            }
        }

        @Nullable
        @Override
        public View getSelectedTabView() {
            return null;
        }

        @Override
        public void drawBackdrop(Canvas canvas) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !canvas.isHardwareAccelerated()) {
                canvas.drawColor(ThemeUtils.getAppBackgroundColor());
                return;
            }
            if (backdrop == null) {
                backdrop = new GlassBackdrop("GlassHeader", Dim.dp(20));
            }
            List<View> behind = new ArrayList<>();
            GlassBackdrop.collectViewsBehind(toolbar, toolbar, behind);
            backdrop.draw(canvas, toolbar, behind, ThemeUtils.getAppBackgroundColor());
        }
    }

    private static final class MaskOverlay extends Drawable {
        private final View toolbar;
        private final HeaderHost host;
        private final Paint paint = new Paint();
        private int lastKey;

        MaskOverlay(View toolbar, HeaderHost host) {
            this.toolbar = toolbar;
            this.host = host;
        }

        void refresh() {
            View root = toolbar.getRootView();
            if (root == null) return;
            if (getBounds().width() != root.getWidth() || getBounds().height() != root.getHeight()) {
                setBounds(0, 0, root.getWidth(), root.getHeight());
            }
            int[] toolbarLocation = new int[2];
            int[] rootLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            root.getLocationOnScreen(rootLocation);
            int top = toolbarLocation[1] - rootLocation[1] + Math.round(host.lastCapsule.top);
            int key = HeaderHost.maskEnabled() ? top : -1;
            if (key != lastKey) {
                lastKey = key;
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            if (!HeaderHost.maskEnabled() || host.lastCapsule.isEmpty()) return;
            View root = toolbar.getRootView();
            if (root == null) return;
            int[] toolbarLocation = new int[2];
            int[] rootLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            root.getLocationOnScreen(rootLocation);
            int top = toolbarLocation[1] - rootLocation[1] + Math.round(host.lastCapsule.top);
            if (top <= 0) return;
            paint.setColor(ThemeUtils.getAppBackgroundColor());
            canvas.drawRect(0, 0, getBounds().width(), top, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable android.graphics.ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }

    private GlassHeader() {
    }
}
