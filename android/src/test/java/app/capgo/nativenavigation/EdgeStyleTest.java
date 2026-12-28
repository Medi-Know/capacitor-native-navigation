package app.capgo.nativenavigation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EdgeStyleTest {

    @Test
    public void aTabsOwnPageAndTheSearchHaveTheSoftEdge() {
        assertEquals(EdgeStyle.SOFT, EdgeStyle.of(true, false, false, false));
        assertEquals(EdgeStyle.SOFT, EdgeStyle.of(true, true, true, true));
    }

    @Test
    public void aTitleBringsTheBand() {
        assertEquals(EdgeStyle.BAND, EdgeStyle.of(false, false, true, true));
        assertEquals(EdgeStyle.BAND, EdgeStyle.of(true, false, true, false));
    }

    @Test
    public void aPageUnderADialogIsNotTinted() {
        assertEquals(EdgeStyle.CLEAR, EdgeStyle.of(false, false, false, false));
    }

    @Test
    public void aPageWithOnlyAWayBackHasTheVeil() {
        assertEquals(EdgeStyle.VEIL, EdgeStyle.of(false, false, false, true));
    }
}
