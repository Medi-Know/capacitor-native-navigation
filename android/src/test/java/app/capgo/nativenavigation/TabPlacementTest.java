package app.capgo.nativenavigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TabPlacementTest {

    @Test
    public void tabletsAndUnfoldedPhonesCarryTheTabsAtTheTop() {
        assertTrue(TabPlacement.isTop(1280, 752));
        assertTrue(TabPlacement.isTop(800, 1232));
        assertTrue(TabPlacement.isTop(673, 792));
    }

    @Test
    public void phonesKeepThemAtTheBottomInBothOrientations() {
        assertFalse(TabPlacement.isTop(412, 870));
        assertFalse(TabPlacement.isTop(914, 388));
        // A large phone with the display size "Small", measured with its system bars.
        assertFalse(TabPlacement.isTop(1150, 527));
    }

    @Test
    public void aNarrowHalfOfASplitTabletIsAPhone() {
        assertFalse(TabPlacement.isTop(420, 752));
    }

    @Test
    public void theBarStandsInTheMiddleWhileThereIsRoom() {
        assertEquals(200f, TabPlacement.left(800, 400, 72, 640), 0.01f);
    }

    @Test
    public void wideButtonsPushTheBarAside() {
        assertEquals(150f, TabPlacement.left(800, 400, 72, 550), 0.01f);
        assertEquals(230f, TabPlacement.left(800, 400, 230, 700), 0.01f);
    }

    @Test
    public void theWayBackIsNeverCovered() {
        assertEquals(72f, TabPlacement.left(600, 400, 72, 430), 0.01f);
    }
}
