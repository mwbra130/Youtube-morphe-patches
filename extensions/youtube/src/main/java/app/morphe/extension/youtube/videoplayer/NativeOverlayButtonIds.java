package app.morphe.extension.youtube.videoplayer;

/** Native player-only icon IDs, shared with the regression test. */
final class NativeOverlayButtonIds {
    private NativeOverlayButtonIds() {}

    static boolean contains(String name) {
        return switch (name) {
            case "player_collapse_button", "player_overflow_button", "new_player_overflow_button",
                    "live_chat_overlay_button", "music_app_deeplink_button_view",
                    "player_subtitle_button", "player_mdx_entry_point_button",
                    "player_control_play_pause_replay_button", "player_control_previous_button",
                    "player_control_next_button", "player_control_rewind_button",
                    "player_control_fast_forward_button", "mute_toggle_button", "fullscreen_button",
                    "cf_fullscreen_button", "autonav_toggle", "autonav_toggle_button",
                    "media_route_button" -> true;
            default -> false;
        };
    }
}
