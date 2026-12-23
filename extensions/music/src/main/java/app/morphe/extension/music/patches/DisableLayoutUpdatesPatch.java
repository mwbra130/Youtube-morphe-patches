/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import java.util.List;

import app.morphe.extension.music.settings.Settings;

@SuppressWarnings("unused")
public final class DisableLayoutUpdatesPatch {
    private static final List<String> REQUEST_HEADER_KEYS = List.of(
            "X-Youtube-Cold-Config-Data",
            "X-Youtube-Cold-Hash-Data",
            "X-Youtube-Hot-Hash-Data"
    );

    public static String disableLayoutUpdates(String key, String value) {
        return Settings.DISABLE_LAYOUT_UPDATES.get() && REQUEST_HEADER_KEYS.contains(key) ? "" : value;
    }
}
