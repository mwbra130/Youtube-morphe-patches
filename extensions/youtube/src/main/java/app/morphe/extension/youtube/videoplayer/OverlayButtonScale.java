package app.morphe.extension.youtube.videoplayer;

/** Geometry of a visual button within its original unscaled touch slot. */
final class OverlayButtonScale {
    private OverlayButtonScale() {}

    static float fit(int percent, float diameter, float width, float height, float spacing) {
        float requested = Math.max(1, Math.min(300, percent)) / 100f;
        if (requested <= 1f) return requested;
        if (diameter <= 0 || width <= 0 || height <= 0 || spacing <= 0) return 1f;
        float room = Math.min(Math.min(width, height), spacing);
        // Do not make the stock appearance smaller just because the stock row is dense.
        return Math.min(requested, Math.max(1f, room / diameter));
    }
}
