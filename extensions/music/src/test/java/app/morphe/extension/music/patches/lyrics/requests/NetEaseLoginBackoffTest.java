/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.requests;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NetEaseLoginBackoffTest {
    @Test
    public void firstFailureAndSuccess() {
        NetEaseLoginBackoff backoff = new NetEaseLoginBackoff();
        assertTrue(backoff.canAttempt(-100));
        backoff.failed(1000);
        assertFalse(backoff.canAttempt(30_999));
        assertTrue(backoff.canAttempt(31_000));
        backoff.failed(31_000);
        assertFalse(backoff.canAttempt(90_999));
        assertTrue(backoff.canAttempt(91_000));
        backoff.reset();
        assertTrue(backoff.canAttempt(31_000));
    }

    @Test
    public void cappedDelay() {
        NetEaseLoginBackoff backoff = new NetEaseLoginBackoff();
        long now = 0;
        for (int i = 0; i < 20; i++) {
            backoff.failed(now);
            now += 900_000;
            assertTrue(backoff.canAttempt(now));
        }
        backoff.failed(now);
        assertFalse(backoff.canAttempt(now + 899_999));
        assertTrue(backoff.canAttempt(now + 900_000));
    }
}
