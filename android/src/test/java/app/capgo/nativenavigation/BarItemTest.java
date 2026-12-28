package app.capgo.nativenavigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.json.JSONArray;
import org.junit.Test;

public class BarItemTest {

    @Test
    public void readsMenusAndTheirSubmenus() throws Exception {
        JSONArray raw = new JSONArray(
            "[{'id':'profile','menu':[{'id':'look','children':[{'id':'dark','checked':true}]},{'id':'out','destructive':true}]}]"
        );

        BarItem profile = BarItem.listFrom(raw).get(0);

        assertTrue(profile.hasMenu());
        assertTrue(profile.children().get(0).children().get(0).checked());
        assertTrue(profile.children().get(1).destructive());
        assertFalse(profile.children().get(1).hasMenu());
    }

    @Test
    public void fillsInDefaultsAndSkipsWhatIsNoItem() throws Exception {
        List<BarItem> items = BarItem.listFrom(new JSONArray("[null, 'text', {'title':'Inhalt'}]"));

        assertEquals(1, items.size());
        assertEquals("item-2", items.get(0).id());
        assertTrue(items.get(0).enabled());
        assertNull(items.get(0).tint());
    }

    @Test
    public void takesAMissingListAsEmpty() {
        assertTrue(BarItem.listFrom(null).isEmpty());
    }

    @Test
    public void readsTintAndBadge() throws Exception {
        BarItem item = BarItem.listFrom(new JSONArray("[{'tintColor':'#00D68F','badgeColor':'#ff0000','badgeSymbol':'checkmark'}]")).get(0);

        assertEquals(0xFF00D68F, (int) item.tint());
        assertEquals(0xFFFF0000, (int) item.badge());
        assertTrue(item.hasBadgeMark());
    }
}
