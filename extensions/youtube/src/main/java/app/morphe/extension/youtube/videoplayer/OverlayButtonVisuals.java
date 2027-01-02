package app.morphe.extension.youtube.videoplayer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.libraries.youtube.common.ui.TouchImageView;

import app.morphe.extension.shared.settings.preference.SeekBarPreference;
import app.morphe.extension.youtube.settings.Settings;

/** Shared visual resizing for Morphe's top and bottom overlay buttons.
 *  The measured View, click coordinates and accessibility bounds are not transformed.
 */
final class OverlayButtonVisuals {
    private OverlayButtonVisuals() {}

    private interface Scalable {
        RenderScale renderScale();
    }

    static void apply(View button, float spacing) {
        final int percent = SeekBarPreference.clampToRange(Settings.PLAYER_OVERLAY_BUTTON_SCALE);
        float width = button.getWidth();
        float height = button.getHeight();
        if (width <= 0 || height <= 0) return;
        float roomWidth = Math.min(width, spacing > 0 ? spacing : width);
        float contentWidth = width;
        float contentHeight = height;
        float cx = width / 2f;
        float cy = height / 2f;

        if (button instanceof ImageView image) {
            Drawable icon = image.getDrawable();
            float availableWidth = width - image.getPaddingLeft() - image.getPaddingRight();
            float availableHeight = height - image.getPaddingTop() - image.getPaddingBottom();
            if (icon != null && icon.getIntrinsicWidth() > 0 && icon.getIntrinsicHeight() > 0
                    && availableWidth > 0 && availableHeight > 0) {
                float base = Math.min(1f, Math.min(availableWidth / icon.getIntrinsicWidth(),
                        availableHeight / icon.getIntrinsicHeight()));
                contentWidth = icon.getIntrinsicWidth() * base;
                contentHeight = icon.getIntrinsicHeight() * base;
                cx = image.getPaddingLeft() + availableWidth / 2f;
                cy = image.getPaddingTop() + availableHeight / 2f;
            }
        } else if (button instanceof TextView text) {
            Paint.FontMetrics fm = text.getPaint().getFontMetrics();
            contentWidth = Math.max(1, text.getPaint().measureText(text.getText().toString()));
            contentHeight = Math.max(1, fm.bottom - fm.top);
        }

        // A centered icon can grow into the padding around it, even if the circle
        // already occupies the whole slot. Use the actual content dimensions.
        float safeWidth = Math.max(0, roomWidth - 2 * Math.abs(cx - width / 2f));
        float safeHeight = Math.max(0, height - 2 * Math.abs(cy - height / 2f));
        float content = OverlayButtonScale.fitContent(percent, contentWidth, contentHeight,
                safeWidth, safeHeight);
        float background = OverlayButtonScale.fit(percent, PlayerOverlayButton.BUTTON_SIZE,
                safeWidth, safeHeight, roomWidth);

        if (button instanceof Scalable scalable) {
            if (button instanceof ImageView image && image.getCropToPadding()) image.setCropToPadding(false);
            scalable.renderScale().update(button, background, content, cx, cy);
        } else if (button instanceof ImageView image) {
            // Caller-provided add-on ImageViews retain their custom draw implementation.
            // Apply the image transform directly rather than shrinking their hit rectangle.
            if (percent == 100) {
                if (image.getScaleType() != ImageView.ScaleType.CENTER_INSIDE) {
                    image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                }
            } else {
                Drawable icon = image.getDrawable();
                if (icon == null || icon.getIntrinsicWidth() <= 0 || icon.getIntrinsicHeight() <= 0) return;
                Matrix matrix = new Matrix();
                float sx = contentWidth * content / icon.getIntrinsicWidth();
                float sy = contentHeight * content / icon.getIntrinsicHeight();
                matrix.setScale(sx, sy);
                matrix.postTranslate(cx - image.getPaddingLeft() - contentWidth * content / 2f,
                        cy - image.getPaddingTop() - contentHeight * content / 2f);
                if (image.getScaleType() != ImageView.ScaleType.MATRIX) {
                    image.setScaleType(ImageView.ScaleType.MATRIX);
                }
                if (!matrix.equals(image.getImageMatrix())) image.setImageMatrix(matrix);
            }
        }
    }

    /**
     * Scale the complete drawing for the background, and independently scale the
     * actual icon/text in onDraw. Android may call onDraw directly while recording
     * a hardware display list; that path still gets the full content scale.
     */
    private static final class RenderScale {
        private float background = 1f;
        private float content = 1f;
        private float cx;
        private float cy;
        private boolean drawing;

        void update(View view, float background, float content, float cx, float cy) {
            if (this.background == background && this.content == content
                    && this.cx == cx && this.cy == cy) return;
            this.background = background;
            this.content = content;
            this.cx = cx;
            this.cy = cy;
            view.invalidate();
        }

        int begin(Canvas canvas) {
            int checkpoint = canvas.save();
            drawing = true;
            if (background != 1f) {
                // Use the same pivot as the content, so their transforms compose.
                canvas.scale(background, background, cx, cy);
            }
            return checkpoint;
        }

        void end(Canvas canvas, int checkpoint) {
            drawing = false;
            canvas.restoreToCount(checkpoint);
        }

        int beginContent(Canvas canvas) {
            int checkpoint = canvas.save();
            float factor = drawing ? content / background : content;
            if (factor != 1f) canvas.scale(factor, factor, cx, cy);
            return checkpoint;
        }
    }

    static final class BottomImage extends ImageView implements Scalable {
        private final RenderScale scale = new RenderScale();
        BottomImage(Context context) { super(context); }
        @Override public RenderScale renderScale() { return scale; }
        @Override public void draw(@NonNull Canvas canvas) {
            int checkpoint = scale.begin(canvas);
            try { super.draw(canvas); } finally { scale.end(canvas, checkpoint); }
        }
        @Override protected void onDraw(@NonNull Canvas canvas) {
            int checkpoint = scale.beginContent(canvas);
            try { super.onDraw(canvas); } finally { canvas.restoreToCount(checkpoint); }
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return PlayerOverlayButton.acceptsTouch(this, event) && super.dispatchTouchEvent(event);
        }
    }

    static final class TopImage extends TouchImageView implements Scalable {
        private final RenderScale scale = new RenderScale();
        TopImage(Context context) { super(context); }
        @Override public RenderScale renderScale() { return scale; }
        @Override public void draw(@NonNull Canvas canvas) {
            int checkpoint = scale.begin(canvas);
            try { super.draw(canvas); } finally { scale.end(canvas, checkpoint); }
        }
        @Override protected void onDraw(@NonNull Canvas canvas) {
            int checkpoint = scale.beginContent(canvas);
            try { super.onDraw(canvas); } finally { canvas.restoreToCount(checkpoint); }
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return PlayerOverlayButton.acceptsTouch(this, event) && super.dispatchTouchEvent(event);
        }
    }

    static final class Text extends TextView implements Scalable {
        private final RenderScale scale = new RenderScale();
        Text(Context context) { super(context); }
        @Override public RenderScale renderScale() { return scale; }
        @Override public void draw(@NonNull Canvas canvas) {
            int checkpoint = scale.begin(canvas);
            try { super.draw(canvas); } finally { scale.end(canvas, checkpoint); }
        }
        @Override protected void onDraw(@NonNull Canvas canvas) {
            int checkpoint = scale.beginContent(canvas);
            try { super.onDraw(canvas); } finally { canvas.restoreToCount(checkpoint); }
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return PlayerOverlayButton.acceptsTouch(this, event) && super.dispatchTouchEvent(event);
        }
    }
}
