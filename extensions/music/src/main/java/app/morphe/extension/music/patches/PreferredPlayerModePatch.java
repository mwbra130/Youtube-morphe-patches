/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import android.view.View;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.music.shared.VideoInformation;
import app.morphe.extension.shared.Logger;

@SuppressWarnings("unused")
public final class PreferredPlayerModePatch {
    public interface SongSelection {
        boolean patch_isSongSelected();
    }

    private static final long SWITCH_DELAY_MS = 500;
    private static final long SWITCH_COOLDOWN_MS = 3000;
    private static String attemptedId = "";
    private static long lastAttempt;

    private PreferredPlayerModePatch() {}

    public static void onModeBound(View toggle) {
        if ("DEFAULT".equals(Settings.PREFERRED_PLAYER_MODE.get())) return;
        toggle.postDelayed(() -> applyPreference(toggle), SWITCH_DELAY_MS);
    }

    private static void applyPreference(View toggle) {
        try {
            String preference = Settings.PREFERRED_PLAYER_MODE.get();
            if ("DEFAULT".equals(preference) || !toggle.isAttachedToWindow()
                    || !toggle.isEnabled() || !toggle.hasOnClickListeners()
                    || !(toggle instanceof SongSelection selection)) return;
            final boolean audio = "AUDIO".equals(preference);
            if (selection.patch_isSongSelected() == audio) return;
            String videoId = VideoInformation.getVideoId();
            final long now = android.os.SystemClock.elapsedRealtime();
            if (videoId.isEmpty() || attemptedId.equals(videoId)
                    || now - lastAttempt < SWITCH_COOLDOWN_MS) return;
            attemptedId = videoId;
            lastAttempt = now;
            toggle.performClick();
        } catch (Exception ex) {
            Logger.printException(() -> "applyPreference failure", ex);
        }
    }
}
