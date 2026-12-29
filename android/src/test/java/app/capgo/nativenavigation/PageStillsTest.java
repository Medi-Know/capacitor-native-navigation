package app.capgo.nativenavigation;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PageStillsTest {

    @Test
    public void onlyAFullHistoryDropsItsOldestPage() {
        assertFalse(PageStills.dropsOldest(48));
        assertTrue(PageStills.dropsOldest(49));
    }
}
