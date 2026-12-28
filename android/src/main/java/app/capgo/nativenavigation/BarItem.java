package app.capgo.nativenavigation;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** One button of the navbar or the toolbar, or one entry of a menu, as JavaScript describes it. */
record BarItem(
    String id,
    String title,
    JSONObject icon,
    Integer tint,
    Integer badge,
    boolean hasBadgeMark,
    boolean enabled,
    boolean prominent,
    boolean destructive,
    boolean checked,
    boolean keepsMenuOpen,
    List<BarItem> children
) {
    /** Reads a list of items; entries that are not objects are skipped. */
    static List<BarItem> listFrom(JSONArray raw) {
        List<BarItem> items = new ArrayList<>();
        for (int index = 0; raw != null && index < raw.length(); index++) {
            JSONObject item = raw.optJSONObject(index);
            if (item != null) {
                items.add(from(item, "item-" + index));
            }
        }
        return List.copyOf(items);
    }

    /** `menu` of a button and `children` of a menu entry are the same thing one level apart. */
    private static BarItem from(JSONObject raw, String fallbackId) {
        JSONArray children = raw.has("menu") ? raw.optJSONArray("menu") : raw.optJSONArray("children");
        return new BarItem(
            raw.optString("id", fallbackId),
            raw.optString("title", ""),
            raw.optJSONObject("icon"),
            ChromeTheme.parseCssColor(raw.optString("tintColor", null)),
            ChromeTheme.parseCssColor(raw.optString("badgeColor", null)),
            !raw.optString("badgeSymbol", "").isEmpty(),
            raw.optBoolean("enabled", true),
            raw.optBoolean("prominent", false),
            raw.optBoolean("destructive", false),
            raw.optBoolean("checked", false),
            raw.optBoolean("keepsMenuOpen", false),
            listFrom(children)
        );
    }

    boolean hasMenu() {
        return !children.isEmpty();
    }
}
