package app.capgo.nativenavigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ChromeThemeTest {

    @Test
    public void readsCssColoursWithTheAlphaLast() {
        assertEquals(0xFF112233, (int) ChromeTheme.parseCssColor("#112233"));
        assertEquals(0x80112233, (int) ChromeTheme.parseCssColor("#11223380"));
        assertEquals(0xFFFFFFFF, (int) ChromeTheme.parseCssColor("#FFFFFFFF"));
    }

    @Test
    public void rejectsWhatIsNoHexColour() {
        assertNull(ChromeTheme.parseCssColor(null));
        assertNull(ChromeTheme.parseCssColor(""));
        assertNull(ChromeTheme.parseCssColor("#fff"));
        assertNull(ChromeTheme.parseCssColor("red"));
    }
}
