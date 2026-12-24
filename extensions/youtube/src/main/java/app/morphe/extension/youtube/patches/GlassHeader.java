package app.morphe.extension.youtube.patches;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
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

@SuppressWarnings("unused")
public final class GlassHeader {

    private static final Set<View> applied = Collections.newSetFromMap(new WeakHashMap<>());

    public static void apply(View toolbar) {
        if (toolbar == null || !Settings.FROSTED_HEADER.get() || !applied.add(toolbar)) return;

        HeaderHost host = new HeaderHost(toolbar);
        host.setMaskBackground(toolbar.getBackground());
        GlassCapsuleDrawable glass = new GlassCapsuleDrawable(toolbar, host,
                SeekBarPreference.clampToRange(Settings.NAVIGATION_BAR_GLASS_OPACITY) / 50f, false, 1f);
        glass.setAppBackground(null);

        toolbar.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                if (toolbar.getBackground() != glass) {
                    host.setMaskBackground(toolbar.getBackground());
                    toolbar.setBackground(glass);
                    glass.setAppBackground(null);
                }
                glass.updateStyle();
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
        @Nullable
        private Drawable maskBackground;

        void setMaskBackground(@Nullable Drawable background) {
            if (background instanceof ColorDrawable color && Color.alpha(color.getColor()) == 0) {
                maskBackground = null;
                return;
            }
            maskBackground = background;
        }

        @Override
        public boolean drawCapsule(GlassCapsuleDrawable drawable, Canvas canvas, RectF capsule) {
            if (maskBackground != null) {
                maskBackground.setBounds(0, 0, toolbar.getWidth(), toolbar.getHeight());
                maskBackground.draw(canvas);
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

    private GlassHeader() {
    }
}
