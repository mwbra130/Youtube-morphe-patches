package app.morphe.extension.youtube.videoplayer;

/** Geometry of a visual button within its original unscaled touch slot. */
final class OverlayButtonScale {
    private OverlayButtonScale() {}

    static float fit(int percent, float diameter, float width, float height, float spacing) {
        return fitContent(percent, diameter, diameter, Math.min(width, spacing), height);
    }

    /** The actual content can have considerably more space than its background circle. */
    static float fitContent(int percent, float contentWidth, float contentHeight,
                            float roomWidth, float roomHeight) {
        float requested = Math.max(1, Math.min(300, percent)) / 100f;
        if (requested <= 1f) return requested;
        if (contentWidth <= 0 || contentHeight <= 0 || roomWidth <= 0 || roomHeight <= 0) return 1f;
        float limit = Math.min(roomWidth / contentWidth, roomHeight / contentHeight);
        // Preserve the stock rendering at 100%, including existing dense-row behavior.
        return Math.min(requested, Math.max(1f, limit));
    }

    /** Limit growth to the original View bounds, including asymmetric native padding. */
    static float fitAroundCenter(int percent, float left, float top, float right, float bottom,
                                 float width, float height) {
        float cx = width / 2f;
        float cy = height / 2f;
        float reachX = Math.max(Math.abs(left - cx), Math.abs(right - cx));
        float reachY = Math.max(Math.abs(top - cy), Math.abs(bottom - cy));
        return fitContent(percent, 2 * reachX, 2 * reachY, width, height);
    }
}
