package app.capgo.nativenavigation;

import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;
import com.getcapacitor.JSObject;
import org.json.JSONObject;

/** The bottom action bar of the article screen. It slides away while the reader scrolls down. */
final class GlassToolbar extends LinearLayout {

    static final int HEIGHT_DP = 48;
    private static final int GROUP_PADDING_DP = 3;
    private static final int MARGIN_DP = 16;
    private static final int GAP_DP = 12;
    private static final int SCROLL_THRESHOLD_DP = 8;
    private static final long SLIDE_MS = 250;
    private static final String DEFAULT_SEARCH_ID = "article-search";

    private final GlassChrome chrome;
    private boolean isScrolledAway = false;
    private int lastScrollY = 0;

    GlassToolbar(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        setClipChildren(false);
        setClipToPadding(false);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(chrome.px(MARGIN_DP), 0, chrome.px(MARGIN_DP), 0);
    }

    /** Shows the state of a `setToolbar` call. */
    void render(JSObject options) {
        removeAllViews();
        addGroup(options, "leftItems");
        JSONObject search = options.optJSONObject("search");
        if (search == null) {
            addView(new Space(getContext()), new LayoutParams(chrome.px(GAP_DP), 1, 1f));
        } else {
            LayoutParams params = new LayoutParams(0, chrome.px(HEIGHT_DP), 1f);
            params.leftMargin = getChildAt(0).getVisibility() == GONE ? 0 : chrome.px(GAP_DP);
            params.rightMargin = chrome.px(GAP_DP);
            addView(makeSearchField(search), params);
        }
        addGroup(options, "rightItems");
    }

    private void addGroup(JSObject options, String key) {
        LinearLayout row = BarButtons.makeRow(chrome);
        new BarButtons(chrome, HEIGHT_DP, GROUP_PADDING_DP, (view, item) -> emitTap(item.id(), item.title())).fill(
            row,
            BarItem.listFrom(options.optJSONArray(key))
        );
        row.setVisibility(row.getChildCount() == 0 ? GONE : VISIBLE);
        addView(row, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, chrome.px(HEIGHT_DP)));
    }

    /** Looks like a search field but only reports a tap; the app opens its own search. */
    private View makeSearchField(JSONObject search) {
        String id = search.optString("id", DEFAULT_SEARCH_ID);
        String placeholder = search.optString("placeholder", "");
        GlassView glass = new GlassView(chrome);
        TextView field = new TextView(getContext());
        ChromeIcons.Icon magnifier = ChromeIcons.builtIn(getContext(), ChromeIcons.MAGNIFIER, 18);
        magnifier.drawable().setTint(chrome.theme().secondaryLabel());
        field.setCompoundDrawables(magnifier.drawable(), null, null, null);
        field.setCompoundDrawablePadding(chrome.px(8));
        field.setText(placeholder);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, chrome.dp(15));
        field.setTextColor(chrome.theme().secondaryLabel());
        field.setSingleLine(true);
        field.setEllipsize(TextUtils.TruncateAt.END);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setPadding(chrome.px(16), 0, chrome.px(16), 0);
        field.setOnClickListener((view) -> emitTap(id, placeholder));
        BarButtons.lightUpOnTouch(field, glass);
        glass.addView(field, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return glass;
    }

    private void emitTap(String id, String title) {
        JSObject event = new JSObject();
        event.put("id", id);
        event.put("title", title);
        chrome.emit("toolbarItemTap", event);
    }

    /** Brings the bar back and measures the next scroll from here. */
    void resetScroll(int scrollY) {
        lastScrollY = scrollY;
        setScrolledAway(false);
    }

    /** Down hides the bar, up shows it; it always shows at the top of the page. */
    void onPageScroll(int scrollY) {
        int delta = scrollY - lastScrollY;
        if (scrollY > 0 && Math.abs(delta) <= chrome.px(SCROLL_THRESHOLD_DP)) {
            return;
        }
        lastScrollY = scrollY;
        setScrolledAway(scrollY > 0 && delta > 0);
    }

    private void setScrolledAway(boolean away) {
        if (isScrolledAway == away) {
            return;
        }
        isScrolledAway = away;
        // The reported inset stays, so the page never reflows in the middle of a scroll.
        float distance = away ? ((View) getParent()).getHeight() - getTop() + chrome.dp(24) : 0f;
        animate().translationY(distance).setDuration(SLIDE_MS).start();
    }
}
