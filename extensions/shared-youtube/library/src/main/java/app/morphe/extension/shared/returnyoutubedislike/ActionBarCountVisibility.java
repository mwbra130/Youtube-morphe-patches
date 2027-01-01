package app.morphe.extension.shared.returnyoutubedislike;

/** Independent visibility of the two counts, not the voting buttons. */
final class ActionBarCountVisibility {
    private ActionBarCountVisibility() {}

    static boolean isHidden(boolean isLike, boolean hideLikes, boolean hideDislikes) {
        return isLike ? hideLikes : hideDislikes;
    }
}
