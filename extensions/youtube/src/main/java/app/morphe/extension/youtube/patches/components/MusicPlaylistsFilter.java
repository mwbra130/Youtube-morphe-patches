/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/6056
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches.components;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.patches.components.BufferAsciiStrings;
import app.morphe.extension.shared.patches.components.ContextInterface;
import app.morphe.extension.shared.patches.components.Filter;
import app.morphe.extension.shared.patches.components.StringFilterGroup;
import app.morphe.extension.youtube.patches.HideMusicPlaylistsPatch;
import app.morphe.extension.youtube.settings.Settings;

/**
 * Hides the music playlists from the Save to playlist menu and the 'You' tab list.
 */
@SuppressWarnings("unused")
public final class MusicPlaylistsFilter extends Filter {

    private final StringFilterGroup libraryPlaylist;

    public MusicPlaylistsFilter() {
        libraryPlaylist = new StringFilterGroup(
                null,
                "video_lockup_with_attachment.e",
                "lockup.e"
        );
        addIdentifierCallbacks(
                new StringFilterGroup(
                        Settings.HIDE_MUSIC_PLAYLISTS,
                        "toggleable_list_item.e"
                ),
                libraryPlaylist
        );
    }

    @Override
    public boolean isFiltered(ContextInterface contextInterface, String identifier, String accessibility,
                              CharSequence path, byte[] buffer, BufferAsciiStrings asciiStrings,
                              StringFilterGroup matchedGroup, FilterContentType contentType, int contentIndex) {
        if (matchedGroup == libraryPlaylist) {
            return isLibraryMusicPlaylist(path, buffer, asciiStrings);
        }
        String name = SaveToPlaylistFilter.getPlaylistRowName(buffer);
        if (name == null) {
            return false;
        }
        if (HideMusicPlaylistsPatch.hasMusicPlaylistWord(name)) {
            Logger.printDebug(() -> "Hiding music playlist by its name: " + name);
            return true;
        }
        // The id of the playlist is a string field of the row, as is the id of the video to save.
        for (String playlistId : HideMusicPlaylistsPatch.getMarkedIds()) {
            if (SaveToPlaylistFilter.hasStringField(buffer, playlistId)) {
                Logger.printDebug(() -> "Hiding marked music playlist: " + name);
                return true;
            }
        }
        return false;
    }

    private boolean isLibraryMusicPlaylist(CharSequence path, byte[] buffer, BufferAsciiStrings asciiStrings) {
        if (!"FElibrary".equals(LayoutComponentsFilter.browseId)
                || !path.toString().endsWith("|CellType|")) {
            return false;
        }
        String ascii = asciiStrings.getStrings();
        if (Settings.HIDE_YTM_PLAYLISTS_YOU_TAB.get()
                && (ascii.contains("/playlist?list=PL") || ascii.contains("VLPL")
                || ascii.contains("/playlist?list=OLAK") || ascii.contains("VLOLAK"))) {
            Logger.printDebug(() -> "Hiding YTM playlist on You tab");
            return true;
        }
        if (!Settings.HIDE_MUSIC_PLAYLISTS.get()) {
            return false;
        }
        for (String playlistId : HideMusicPlaylistsPatch.getMarkedIds()) {
            if (SaveToPlaylistFilter.hasStringField(buffer, playlistId)
                    || SaveToPlaylistFilter.hasStringField(buffer, "VL" + playlistId)) {
                Logger.printDebug(() -> "Hiding marked music playlist on You tab: " + playlistId);
                return true;
            }
        }
        if (HideMusicPlaylistsPatch.hasMusicPlaylistWord(ascii)) {
            Logger.printDebug(() -> "Hiding music playlist on You tab by its name");
            return true;
        }
        return false;
    }
}
