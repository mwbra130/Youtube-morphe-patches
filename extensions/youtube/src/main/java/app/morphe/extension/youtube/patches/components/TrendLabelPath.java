package app.morphe.extension.youtube.patches.components;

/**
 * Matches only the New/Trending label buttons inside the Shorts player
 * metapanel carousel, so the whole button (icon, background, text) is hidden
 * without touching other carousel buttons or metadata.
 */
final class TrendLabelPath {
    static final String NEW_LABEL = "button_inner.e$New";
    static final String TRENDING_LABEL = "button_inner.e$yt_outline_experimental_trending";

    private TrendLabelPath() {}

    static boolean isTrendLabel(CharSequence path) {
        if (path == null) {
            return false;
        }
        String text = path.toString();
        int overlay = text.indexOf("reel_player_overlay");
        int metapanel = text.indexOf("reel_metapanel.e");
        int carousel = text.indexOf("reel_carousel.e");
        int label = labelIndex(text, NEW_LABEL);
        if (label < 0) {
            label = labelIndex(text, TRENDING_LABEL);
        }
        return overlay >= 0 && metapanel > overlay && carousel > metapanel && label > carousel;
    }

    private static int labelIndex(String text, String label) {
        int index = text.indexOf(label);
        if (index < 0) {
            return -1;
        }
        int end = index + label.length();
        // The label must end the path segment, so $New does not match $Newer.
        return end == text.length() || !Character.isLetterOrDigit(text.charAt(end)) ? index : -1;
    }
}
