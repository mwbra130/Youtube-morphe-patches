package app.morphe.extension.youtube.videoplayer;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class OverlayButtonScaleTest {
    @Test public void supportsFullRangeWhenSpaceAllows() {
        assertEquals(.01f, OverlayButtonScale.fit(1, 40, 120, 120, 120), .0001f);
        assertEquals(1f, OverlayButtonScale.fit(100, 40, 120, 120, 120), .0001f);
        assertEquals(3f, OverlayButtonScale.fit(300, 40, 120, 120, 120), .0001f);
    }

    @Test public void boundsImportedValuesAndDenseRows() {
        assertEquals(.01f, OverlayButtonScale.fit(-1, 40, 120, 120, 120), .0001f);
        assertEquals(3f, OverlayButtonScale.fit(400, 40, 120, 120, 120), .0001f);
        assertEquals(1.25f, OverlayButtonScale.fit(300, 40, 60, 60, 50), .0001f);
        assertEquals(1f, OverlayButtonScale.fit(300, 40, 40, 40, 30), .0001f);
        assertEquals(1f, OverlayButtonScale.fit(300, 40, 0, 0, 0), .0001f);
    }
}
