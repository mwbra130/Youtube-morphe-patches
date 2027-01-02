package app.morphe.extension.shared.returnyoutubedislike;

/** Independent visibility of the two counts, not the voting buttons. */
final class ActionBarCountVisibility {
    private ActionBarCountVisibility() {}

    static boolean isHidden(boolean isLike, boolean hideLikes, boolean hideDislikes) {
        return isLike ? hideLikes : hideDislikes;
    }

    /**
     * Compact/minimal bar counts sit below the icon and stock shows none there,
     * so hiding restored dislikes hides the compact like count too. Counts
     * beside the icon belong to one/two-row bars, which keep their likes.
     */
    static boolean isCompactCountHidden(boolean hideDislikes, boolean besideIcon) {
        return hideDislikes && !besideIcon;
    }
}
