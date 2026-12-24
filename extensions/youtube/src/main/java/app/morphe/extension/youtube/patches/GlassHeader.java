package app.morphe.extension.youtube.patches;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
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
        GlassCapsuleDrawable glass = new GlassCapsuleDrawable(toolbar, host, 1f, false, 1f);
        glass.setAppBackground(null);

        toolbar.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                if (toolbar.getBackground() != glass) {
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

        HeaderHost(View toolbar) {
            this.toolbar = toolbar;
        }

        @Override
        public void getCapsule(Rect bounds, RectF capsule) {
            float margin = Dim.dp12;
            float vertical = Dim.dp(4);
            capsule.set(bounds.left + margin, bounds.top + vertical,
                    bounds.right - margin, bounds.bottom - vertical);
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
