package app.capgo.nativenavigation;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ScrollDirectionTest {

    @Test
    public void turnsDownOnlyBeyondTheThreshold() {
        ScrollDirection direction = new ScrollDirection(10, 300);

        assertFalse(direction.update(10));
        assertTrue(direction.update(11));
    }

    @Test
    public void smallMovementsKeepTheDirection() {
        ScrollDirection direction = new ScrollDirection(10, 300);
        direction.update(100);

        assertTrue(direction.update(95));
        assertFalse(direction.update(80));
    }

    @Test
    public void theTopOfThePageAlwaysCountsAsUp() {
        ScrollDirection direction = new ScrollDirection(10, 300);
        direction.update(100);

        assertFalse(direction.update(0));
    }

    @Test
    public void aJumpIsANewPageAndCountsAsUp() {
        ScrollDirection direction = new ScrollDirection(10, 300);
        direction.update(100);

        assertFalse(direction.update(3000));
        assertTrue(direction.update(3020));
    }

    @Test
    public void resetMeasuresFromTheNewPosition() {
        ScrollDirection direction = new ScrollDirection(10, 300);
        direction.update(100);
        direction.reset(500);

        assertFalse(direction.update(505));
        assertTrue(direction.update(520));
    }
}
