package app.morphe.extension.youtube.patches;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;

public class ShortsActionButtonsLayoutTest {

    @Test
    public void parsePositionsValid() {
        Map<String, Float> positions = ShortsActionButtonsPatch.Column.parsePositions(
                "like:0.20,comment:0.48,sound:0.90");
        assertEquals(0.20f, positions.get("like"), 0.001f);
        assertEquals(0.90f, positions.get("sound"), 0.001f);
    }

    @Test
    public void parsePositionsMalformed() {
        Map<String, Float> positions = ShortsActionButtonsPatch.Column.parsePositions(
                "like:abc,comment:2.5,broken,:0.5,share:0.62");
        assertEquals(1, positions.size());
        assertTrue(positions.containsKey("share"));
        assertTrue(ShortsActionButtonsPatch.Column.parsePositions(null).isEmpty());
        assertTrue(ShortsActionButtonsPatch.Column.parsePositions("").isEmpty());
    }

    @Test
    public void collisionFindsNearestFree() {
        float result = ShortsActionButtonsPatch.Column.resolveCollision(
                100f, 50f, new float[]{100f}, new float[]{50f}, 8f, 25f, 400f, 300f);
        assertTrue(Math.abs(result - 100f) >= 58f);
    }

    @Test
    public void collisionClampsToUsableArea() {
        float result = ShortsActionButtonsPatch.Column.resolveCollision(
                -500f, 50f, new float[]{}, new float[]{}, 8f, 25f, 400f, 300f);
        assertEquals(25f, result, 0.001f);
        float high = ShortsActionButtonsPatch.Column.resolveCollision(
                900f, 50f, new float[]{}, new float[]{}, 8f, 25f, 400f, 300f);
        assertEquals(400f, high, 0.001f);
    }

    @Test
    public void collisionCrossingAllowed() {
        float below = ShortsActionButtonsPatch.Column.resolveCollision(
                200f, 50f, new float[]{100f}, new float[]{50f}, 8f, 25f, 400f, 50f);
        assertEquals(200f, below, 0.001f);
        float above = ShortsActionButtonsPatch.Column.resolveCollision(
                40f, 50f, new float[]{200f}, new float[]{50f}, 8f, 25f, 400f, 300f);
        assertEquals(40f, above, 0.001f);
    }

    @Test
    public void collisionNoSpaceKeepsPrevious() {
        float result = ShortsActionButtonsPatch.Column.resolveCollision(
                100f, 50f, new float[]{50f, 110f, 170f}, new float[]{50f, 50f, 50f},
                8f, 25f, 195f, 123f);
        assertEquals(123f, result, 0.001f);
    }
}
