/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.requests;

final class NetEaseLoginBackoff {
    private static final long INITIAL_DELAY_MS = 30_000L;
    private static final long MAX_DELAY_MS = 15 * 60_000L;
    private long delayMs;
    private long retryAtMs;

    boolean canAttempt(long nowMs) {
        return delayMs == 0 || nowMs >= retryAtMs;
    }

    void failed(long nowMs) {
        delayMs = delayMs == 0 ? INITIAL_DELAY_MS : Math.min(MAX_DELAY_MS, delayMs * 2);
        retryAtMs = nowMs + delayMs;
    }

    void reset() {
        delayMs = 0;
        retryAtMs = 0;
    }
}
