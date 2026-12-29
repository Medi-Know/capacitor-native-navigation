package app.capgo.nativenavigation;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TabSpacingTest {

    @Test
    public void longLabelsGetTheirWidthAndTheOthersShareTheRest() {
        // The labels of the app's bar on an iPhone, whose cells were measured there.
        float[] widths = TabSpacing.widths(new float[] { 23f, 48f, 48f, 25f, 35f }, 333f, 23.3f);

        assertArrayEquals(new float[] { 63.5f, 71.3f, 71.3f, 63.5f, 63.5f }, widths, 0.1f);
    }

    @Test
    public void equalLabelsShareTheRoomEvenly() {
        assertArrayEquals(new float[] { 50f, 50f }, TabSpacing.widths(new float[] { 20f, 20f }, 100f, 10f), 0.01f);
    }

    @Test
    public void tabsNeverTakeMoreThanTheRoom() {
        float sum = 0f;
        for (float width : TabSpacing.widths(new float[] { 90f, 120f, 80f }, 200f, 20f)) {
            sum += width;
        }

        assertEquals(200f, sum, 0.1f);
    }

    @Test
    public void noTabsNeedNoRoom() {
        assertEquals(0, TabSpacing.widths(new float[0], 300f, 20f).length);
    }

    @Test
    public void aBarAtTheTopGivesEveryWordTheSameRoom() {
        assertArrayEquals(new float[] { 72, 107, 50 }, TabSpacing.natural(new float[] { 40, 75, 18 }, 229), 0.01f);
    }
}
