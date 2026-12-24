/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MusicBarPositionTest {
    @Test
    public void presetsKeepCustomValuesIndependent() {
        assertFalse(MusicBarPosition.stretch("compact", true));
        assertTrue(MusicBarPosition.stretch("expanded", false));
        assertEquals(100, MusicBarPosition.widthPercent("expanded", 65));
        assertEquals(65, MusicBarPosition.widthPercent("custom", 65));
        assertFalse(MusicBarPosition.stretch("custom", false));
        assertTrue(MusicBarPosition.stretch("custom", true));
    }

    @Test
    public void offsetUsesFreeSpaceAndStaysInsideBothMargins() {
        assertEquals(-100, MusicBarPosition.shift(116, 16, "left", 0));
        assertEquals(100, MusicBarPosition.shift(116, 16, "right", 0));
        assertEquals(0, MusicBarPosition.shift(116, 16, "center", 0));
        assertEquals(-50, MusicBarPosition.shift(116, 16, "left", 25));
        assertEquals(-100, MusicBarPosition.shift(216, 16, "left", 25));
        assertEquals(0, MusicBarPosition.shift(16, 16, "right", -50));
        assertEquals(100, MusicBarPosition.shift(116, 16, "right", 80));
        assertEquals(-100, MusicBarPosition.shift(116, 16, "center", -90));
    }
}
