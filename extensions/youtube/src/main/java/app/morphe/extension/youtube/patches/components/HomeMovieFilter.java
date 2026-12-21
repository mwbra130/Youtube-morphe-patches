/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches.components;

import app.morphe.extension.shared.patches.components.BufferAsciiStrings;
import app.morphe.extension.shared.patches.components.ByteArrayFilterGroup;
import app.morphe.extension.shared.patches.components.ContextInterface;
import app.morphe.extension.shared.patches.components.Filter;
import app.morphe.extension.shared.patches.components.StringFilterGroup;
import app.morphe.extension.youtube.settings.Settings;

/** Home can recommend a movie as a normal video, without a Movies shelf or a Premium badge. */
@SuppressWarnings("unused")
public final class HomeMovieFilter extends Filter {
    private final StringFilterGroup movieCards = new StringFilterGroup(
            Settings.HIDE_HOME_MOVIES,
            "movie_card.e", "compact_movie", "compact_tvfilm_item", "horizontal_movie_shelf",
            "movie_and_show_upsell_card"
    );

    private final StringFilterGroup shelves = new StringFilterGroup(
            Settings.HIDE_HOME_MOVIES, "horizontal_shelf.e", "horizontal_shelf_slots.e"
    );
    private final ByteArrayFilterGroup movieShelf = new ByteArrayFilterGroup(
            null, HorizontalShelvesFilter.MOVIES_PAGE_BROWSE_ID, HorizontalShelvesFilter.MOVIES_PAGE_URL
    );

    // Match the destination and attachment, never words in a title or a localized badge.
    private final ByteArrayFilterGroup movieMetadata = new ByteArrayFilterGroup(
            null,
            HorizontalShelvesFilter.MOVIES_PAGE_BROWSE_ID,
            HorizontalShelvesFilter.MOVIES_PAGE_URL,
            HorizontalShelvesFilter.MOVIES_CHANNEL_ID,
            "tvfilm_attachment.e", "movie_card.e"
    );

    public HomeMovieFilter() {
        addPathCallbacks(movieCards, shelves, new StringFilterGroup(
                Settings.HIDE_HOME_MOVIES,
                "home_video_with_context.e", "video_with_context.e", "video_lockup_with_attachment.e",
                "lockup.e", "grid_video_wrapper.e", "compact_video.e"
        ));
    }

    @Override
    public boolean isFiltered(ContextInterface contextInterface, String identifier, String accessibility,
                              CharSequence path, byte[] buffer, BufferAsciiStrings asciiStrings,
                              StringFilterGroup matchedGroup, FilterContentType contentType, int contentIndex) {
        if (contentIndex != 0
                || WatchedVideoFilter.getCurrentScreen(contextInterface) != WatchedVideoFilter.Screen.HOME) {
            return false;
        }
        if (matchedGroup == shelves) return movieShelf.check(buffer).isFiltered();
        return matchedGroup == movieCards || movieMetadata.check(buffer).isFiltered();
    }
}
