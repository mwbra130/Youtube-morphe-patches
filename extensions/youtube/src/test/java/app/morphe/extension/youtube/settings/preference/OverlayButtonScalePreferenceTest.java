package app.morphe.extension.youtube.settings.preference;

import org.junit.Test;
import static org.junit.Assert.*;

public class OverlayButtonScalePreferenceTest {
    @Test public void exactEntryAcceptsWholeRange() {
        for (int i = 1; i <= 300; i++) {
            assertEquals(Integer.valueOf(i), OverlayButtonScalePreference.exactValue(Integer.toString(i), 1, 300));
        }
    }
    @Test public void exactEntryRejectsInvalidValues() {
        for (String value : new String[]{"", "0", "301", "-1", "1.5", "99999999999", "abc"}) {
            assertNull(OverlayButtonScalePreference.exactValue(value, 1, 300));
        }
    }
}
