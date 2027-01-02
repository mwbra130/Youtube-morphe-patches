package app.morphe.extension.youtube.videoplayer;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewParent;
import android.widget.ImageView;

import java.util.WeakHashMap;

import app.morphe.extension.shared.settings.preference.SeekBarPreference;
import app.morphe.extension.youtube.settings.Settings;

/**
 * Rendering hooks for YouTube's native TouchImageView player controls.
 *
 * Scale the drawing, never the View or its parent: native hit rectangles, layout,
 * accessibility bounds, padding, and image scale modes remain unchanged.
 */
@SuppressWarnings("unused")
public final class NativeOverlayButtonScale {
    private NativeOverlayButtonScale() {}

    // Only populated during a draw call. All calls are on the UI thread.
    private static final WeakHashMap<View, Float> drawing = new WeakHashMap<>();

    private static boolean isPlayerButton(View view) {
        if (view.getId() == View.NO_ID) return false;
        try {
            return NativeOverlayButtonIds.contains(view.getResources().getResourceEntryName(view.getId()));
        } catch (Resources.NotFoundException ignored) {
            return false;
        }
    }

    // Top-row buttons (autoplay toggle, Cast) are not TouchImageViews and their
    // ids also occur outside the player, so require a player/overlay ancestor.
    private static boolean isTopButton(View view) {
        try {
            String name = view.getResources().getResourceEntryName(view.getId());
            if (!name.equals("autonav_toggle") && !name.equals("autonav_toggle_button")
                    && !name.equals("media_route_button")
                    && !name.equals("player_mdx_entry_point_button")) {
                return false;
            }
        } catch (Resources.NotFoundException ignored) {
            return false;
        }
        for (ViewParent parent = view.getParent(); parent instanceof View ancestor;
             parent = ancestor.getParent()) {
            String className = ancestor.getClass().getName().toLowerCase();
            if (className.contains("player") || className.contains("overlay")) return true;
            try {
                if (ancestor.getId() != View.NO_ID) {
                    String id = ancestor.getResources().getResourceEntryName(ancestor.getId());
                    if (id.contains("player") || id.contains("overlay")) return true;
                }
            } catch (Resources.NotFoundException ignored) {
            }
        }
        return false;
    }

    private static final WeakHashMap<View, Integer> topCheckpoints = new WeakHashMap<>();

    /** Injection point for the autoplay toggle and Cast button draw methods. */
    public static void beginTopDraw(View view, Canvas canvas) {
        if (!isTopButton(view)) return;
        int percent = SeekBarPreference.clampToRange(Settings.PLAYER_OVERLAY_BUTTON_SCALE);
        if (percent >= 100 || view.getWidth() <= 0 || view.getHeight() <= 0) return;
        float factor = percent / 100f;
        topCheckpoints.put(view, canvas.save());
        canvas.scale(factor, factor, view.getWidth() / 2f, view.getHeight() / 2f);
    }

    public static void endTopDraw(View view, Canvas canvas) {
        Integer checkpoint = topCheckpoints.remove(view);
        if (checkpoint != null) canvas.restoreToCount(checkpoint);
    }

    private static int percent(View view) {
        if (!isPlayerButton(view)) return 100;
        return SeekBarPreference.clampToRange(Settings.PLAYER_OVERLAY_BUTTON_SCALE);
    }

    /** Before View.draw: shrink the background in its original slot, without replacing its drawable. */
    public static int beginDraw(View view, Canvas canvas) {
        int percent = percent(view);
        if (percent >= 100 || view.getWidth() <= 0 || view.getHeight() <= 0) return -1;
        float factor = percent / 100f;
        int checkpoint = canvas.save();
        drawing.put(view, factor);
        canvas.scale(factor, factor, view.getWidth() / 2f, view.getHeight() / 2f);
        return checkpoint;
    }

    public static void endDraw(View view, Canvas canvas, int checkpoint) {
        if (checkpoint < 0) return;
        drawing.remove(view);
        canvas.restoreToCount(checkpoint);
    }

    /**
     * Before ImageView.onDraw: honor the stock image matrix, including CENTER,
     * FIT_CENTER, CENTER_INSIDE, and runtime changes such as play/pause.
     * Also works if Android records onDraw directly into a hardware display list.
     */
    public static int beginContent(ImageView view, Canvas canvas) {
        int percent = percent(view);
        if (percent == 100 || view.getWidth() <= 0 || view.getHeight() <= 0) return -1;
        Drawable icon = view.getDrawable();
        if (icon == null) return -1;
        RectF bounds = new RectF(icon.getBounds());
        if (bounds.isEmpty()) return -1;
        view.getImageMatrix().mapRect(bounds);
        bounds.offset(view.getPaddingLeft(), view.getPaddingTop());

        float cx = view.getWidth() / 2f;
        float cy = view.getHeight() / 2f;
        float factor = OverlayButtonScale.fitAroundCenter(percent, bounds.left, bounds.top,
                bounds.right, bounds.bottom, view.getWidth(), view.getHeight());
        // draw() may already have shrunk both the background and icon.
        Float outer = drawing.get(view);
        if (outer != null) factor /= outer;
        if (factor == 1f) return -1;
        int checkpoint = canvas.save();
        canvas.scale(factor, factor, cx, cy);
        return checkpoint;
    }

    public static void endContent(Canvas canvas, int checkpoint) {
        if (checkpoint >= 0) canvas.restoreToCount(checkpoint);
    }
}
