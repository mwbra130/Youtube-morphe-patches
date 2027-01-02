package app.morphe.extension.youtube.videoplayer;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class OverlayButtonScaleTest {
    @Test public void supportsFullRangeWhenSpaceAllows() {
        assertEquals(.01f, OverlayButtonScale.fit(1, 40, 120, 120, 120), .0001f);
        assertEquals(1f, OverlayButtonScale.fit(100, 40, 120, 120, 120), .0001f);
        assertEquals(3f, OverlayButtonScale.fit(300, 40, 120, 120, 120), .0001f);
    }

    @Test public void allRequestedSizesInRoomySlot() {
        int[] values = {1, 60, 100, 200, 300};
        for (int percent : values) {
            assertEquals(percent / 100f,
                    OverlayButtonScale.fitContent(percent, 24, 24, 72, 72), .0001f);
            assertEquals(percent / 100f,
                    OverlayButtonScale.fit(percent, 48, 144, 144, 144), .0001f);
        }
    }

    @Test public void topAndBottomUseActualIconDimensions() {
        int[] values = {1, 60, 100, 200, 300};
        float[] top = {.01f, .6f, 1f, 2f, 2f};
        float[] bottom = {.01f, .6f, 1f, 2f, 2.5f};
        for (int i = 0; i < values.length; i++) {
            assertEquals(top[i], OverlayButtonScale.fitContent(values[i], 24, 24, 48, 48), .0001f);
            assertEquals(bottom[i], OverlayButtonScale.fitContent(values[i], 24, 24, 60, 60), .0001f);
        }
        // Even when a full-size background cannot grow, the icon can use the spare padding.
        assertEquals(1f, OverlayButtonScale.fit(300, 48, 48, 48, 48), .0001f);
        assertEquals(2f, OverlayButtonScale.fitContent(300, 24, 24, 48, 48), .0001f);
    }

    @Test public void boundsImportedValuesAndDenseRows() {
        assertEquals(.01f, OverlayButtonScale.fit(-1, 40, 120, 120, 120), .0001f);
        assertEquals(3f, OverlayButtonScale.fit(400, 40, 120, 120, 120), .0001f);
        assertEquals(1.25f, OverlayButtonScale.fit(300, 40, 60, 60, 50), .0001f);
        assertEquals(1f, OverlayButtonScale.fit(300, 40, 40, 40, 30), .0001f);
        assertEquals(1f, OverlayButtonScale.fit(300, 40, 0, 0, 0), .0001f);
    }
}
