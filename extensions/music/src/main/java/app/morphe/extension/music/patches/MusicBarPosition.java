/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

/** Positions the capsule and its touch targets together, in physical screen coordinates. */
public final class MusicBarPosition {
    private MusicBarPosition() {
    }

    public static int widthPercent(String mode, int custom) {
        return "custom".equals(mode) ? custom : 100;
    }

    public static boolean stretch(String mode, boolean stretchCustom) {
        return "expanded".equals(mode) || ("custom".equals(mode) && stretchCustom);
    }

    /** Signed displacement from the center. Recompute when the window or the visible buttons change. */
    public static int shift(int padding, int margin, String alignment, int offsetPercent) {
        final int travel = Math.max(0, padding - margin);
        final int anchor = switch (alignment) {
            case "left" -> -travel;
            case "right" -> travel;
            default -> 0;
        };
        final int offset = Math.round(travel * (offsetPercent / 50f));
        return Math.max(-travel, Math.min(travel, anchor + offset));
    }
}
