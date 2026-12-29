package app.capgo.nativenavigation;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import com.getcapacitor.JSObject;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The floating tab bar: one capsule with all tabs, search among them.
 *
 * While the reader scrolls down it folds into two circles, the current tab on the left and search
 * on the right, and unfolds on the way up, as the bar of iOS does with `.onScrollDown`.
 *
 * In a wide window it stands in the navbar's row instead and never folds, see {@link TabPlacement}.
 */
@SuppressLint("ViewConstructor")
final class GlassTabbar extends ViewGroup {

    static final int HEIGHT_DP = 62;
    static final int TOP_HEIGHT_DP = 44;
    private static final int CIRCLE_DP = 48;
    private static final int MARGIN_DP = 21;
    private static final int CIRCLE_MARGIN_DP = 27;
    private static final int MAX_TAB_WIDTH_DP = 104;
    private static final int SCROLL_THRESHOLD_DP = 8;
    /** More than any fling covers between two frames. */
    static final int JUMP_DP = 400;
    private static final long FOLD_MS = 380;

    /** A tab as JavaScript sent it; `sourceIndex` is its position in that list. */
    private record Entry(TabRow.Tab tab, int sourceIndex) {}

    private final GlassChrome chrome;
    private final GlassView capsule;
    private final GlassView searchCircle;
    private final TabRow row;
    private final ScrollDirection scroll;
    private List<Entry> entries = List.of();
    private String contentKey = "";
    private int selected = 0;
    /** The tab search returns to; an id, since tabs come and go with the connection. */
    private String lastTab = "";
    private boolean isTop = false;
    private float fold = 0f;
    private boolean isFolded = false;
    private ValueAnimator folding;

    GlassTabbar(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        scroll = new ScrollDirection(chrome.px(SCROLL_THRESHOLD_DP), chrome.px(JUMP_DP));
        setClipChildren(false);
        capsule = new GlassView(chrome);
        searchCircle = new GlassView(chrome);
        row = new TabRow(chrome, this::onTabTap, () -> setFolded(false));
        for (GlassView circle : List.of(capsule, searchCircle)) {
            circle.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            BarButtons.lightUpOnTouch(circle, circle);
            addView(circle);
        }
        // Reached only while the bar is folded; before that the row lies over both.
        capsule.setOnClickListener((view) -> setFolded(false));
        searchCircle.setOnClickListener((view) -> onTabTap(searchIndex()));
        addView(row);
    }

    /** Moves the bar into the navbar's row or back to the lower edge. */
    void setTop(boolean top) {
        if (isTop == top) {
            return;
        }
        isTop = top;
        isFolded = false;
        if (folding != null) {
            folding.cancel();
        }
        fold = 0f;
        row.setTop(top);
        requestLayout();
    }

    /** Hides the tabs while the search field needs their place. */
    void setCovered(boolean covered) {
        for (View piece : List.of(capsule, row)) {
            piece.setVisibility(covered ? INVISIBLE : VISIBLE);
        }
    }

    /** Right edge of the tabs when they stand in the middle of `width`. */
    float topEnd(float width) {
        return (width + row.topWidth()) / 2f;
    }

    /** Whether the search tab is selected, so the field belongs at the top. */
    boolean isInSearch() {
        return !entries.isEmpty() && entries.get(selected).tab().isSearch();
    }

    /** Shows the state of a visible `setTabbar` call; false when there is no tab to show. */
    boolean render(JSObject options) {
        JSONArray tabs = options.optJSONArray("tabs");
        if (tabs == null) {
            return !entries.isEmpty();
        }
        String selectedId = options.optString("selectedId", "");
        // The theme is part of the key, since icons and labels are coloured when they are made.
        String key = withoutSelection(options) + chrome.theme().dark();
        boolean isNew = !key.equals(contentKey);
        if (isNew) {
            contentKey = key;
            entries = readTabs(tabs, selectedId);
        }
        if (entries.isEmpty()) {
            return false;
        }
        if (isNew) {
            row.setTabs(entries.stream().map(Entry::tab).collect(Collectors.toList()), readColors(options));
        }
        int index = indexOf(selectedId);
        select(index >= 0 ? index : Math.min(selected, entries.size() - 1), !isNew);
        requestLayout();
        return true;
    }

    private void select(int index, boolean animated) {
        if (index != selected) {
            setFolded(false);
        }
        selected = index;
        if (!entries.get(index).tab().isSearch()) {
            lastTab = entries.get(index).tab().id();
        }
        row.select(index, animated);
    }

    private static String withoutSelection(JSObject options) {
        try {
            JSObject copy = JSObject.fromJSONObject(options);
            copy.remove("selectedId");
            copy.remove("contentBackground");
            copy.remove("hidden");
            return copy.toString();
        } catch (org.json.JSONException error) {
            return options.toString();
        }
    }

    private List<Entry> readTabs(JSONArray raw, String selectedId) {
        List<Entry> normal = new ArrayList<>();
        List<Entry> trailing = new ArrayList<>();
        for (int index = 0; index < raw.length(); index++) {
            JSONObject tab = raw.optJSONObject(index);
            if (tab == null) {
                continue;
            }
            String id = tab.optString("id", "tab-" + index);
            if (tab.optBoolean("hidden", false) && !id.equals(selectedId)) {
                continue;
            }
            boolean isSearch = "search".equalsIgnoreCase(tab.optString("role", ""));
            if (isSearch) {
                chrome.searchBar().style(tab.optString("searchPlaceholder", ""));
            }
            (isSearch ? trailing : normal).add(new Entry(readTab(tab, id, isSearch), index));
        }
        normal.addAll(trailing);
        return List.copyOf(normal);
    }

    private TabRow.Tab readTab(JSONObject tab, String id, boolean isSearch) {
        return new TabRow.Tab(
            id,
            tab.optString("title", ""),
            ChromeIcons.from(getContext(), tab.optJSONObject("icon")),
            ChromeIcons.from(getContext(), tab.optJSONObject("selectedIcon")),
            tab.isNull("badge") ? null : tab.optString("badge"),
            tab.optBoolean("enabled", true),
            isSearch
        );
    }

    private TabRow.TabColors readColors(JSObject options) {
        ChromeTheme theme = chrome.theme();
        JSObject raw = options.optJSONObject("colors") == null ? new JSObject() : options.getJSObject("colors");
        String labels = options.optString("labelVisibilityMode", options.optBoolean("labels", true) ? "labeled" : "unlabeled");
        return new TabRow.TabColors(
            color(raw, "tint", theme.tint()),
            color(raw, "inactiveTint", theme.label()),
            color(raw, "indicator", theme.pill()),
            color(raw, "badgeBackground", theme.destructive()),
            color(raw, "badgeText", Color.WHITE),
            !"unlabeled".equals(labels),
            options.optBoolean("icons", true)
        );
    }

    private static int color(JSObject colors, String key, int fallback) {
        Integer parsed = ChromeTheme.parseCssColor(colors.optString(key, null));
        return parsed == null ? fallback : parsed;
    }

    private int indexOf(String id) {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).tab().id().equals(id)) {
                return index;
            }
        }
        return -1;
    }

    private int searchIndex() {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).tab().isSearch()) {
                return index;
            }
        }
        return -1;
    }

    private void onTabTap(int index) {
        if (index < 0 || !entries.get(index).tab().enabled()) {
            return;
        }
        select(index, true);
        chrome.onTabChosen();
        Entry entry = entries.get(index);
        JSObject event = new JSObject();
        event.put("id", entry.tab().id());
        event.put("index", entry.sourceIndex());
        event.put("title", entry.tab().title());
        chrome.emit("tabSelect", event);
    }

    /** Back to the tab search was opened from, as the X beside the iOS field does. */
    void leaveSearch() {
        if (isInSearch()) {
            // Search is the last tab, so the first one is always another page.
            onTabTap(Math.max(0, indexOf(lastTab)));
        }
    }

    // --- Folding ---

    void onPageScroll(int scrollY) {
        boolean isDown = scroll.update(scrollY);
        if (!isInSearch()) {
            setFolded(isDown);
        }
    }

    private void setFolded(boolean folded) {
        if (isFolded == folded || (folded && (isTop || searchIndex() < 0))) {
            return;
        }
        isFolded = folded;
        if (folding != null) {
            folding.cancel();
        }
        folding = ValueAnimator.ofFloat(fold, folded ? 1f : 0f).setDuration(FOLD_MS);
        folding.setInterpolator(new PathInterpolator(0.3f, 0.9f, 0.3f, 1f));
        folding.addUpdateListener((animation) -> {
            fold = (float) animation.getAnimatedValue();
            requestLayout();
        });
        folding.start();
    }

    // --- Layout ---

    private float barWidth() {
        if (isTop) {
            return Math.max(0f, Math.min(row.topWidth(), chrome.topBarEnd(getMeasuredWidth()) - chrome.topBarStart()));
        }
        float room = getMeasuredWidth() - 2 * chrome.dp(MARGIN_DP);
        return Math.min(room, chrome.dp(MAX_TAB_WIDTH_DP) * Math.max(1, entries.size()));
    }

    private float barLeft(float viewWidth, float width) {
        return isTop
            ? TabPlacement.left(viewWidth, width, chrome.topBarStart(), chrome.topBarEnd(viewWidth))
            : (viewWidth - width) / 2f;
    }

    private int barHeightDp() {
        return isTop ? TOP_HEIGHT_DP : HEIGHT_DP;
    }

    private float mix(float from, float to) {
        return from + (to - from) * fold;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), chrome.px(barHeightDp()));
        float width = barWidth();
        float left = barLeft(getMeasuredWidth(), width);
        row.setBar(left, width);
        row.setFold(fold, left + chrome.dp(CIRCLE_MARGIN_DP - MARGIN_DP + CIRCLE_DP / 2f));
        measurePiece(row, getMeasuredWidth(), getMeasuredHeight());
        float height = chrome.dp(mix(barHeightDp(), CIRCLE_DP));
        measurePiece(capsule, mix(width, chrome.dp(CIRCLE_DP)), height);
        measurePiece(searchCircle, height, height);
    }

    private static void measurePiece(View piece, float width, float height) {
        piece.measure(
            MeasureSpec.makeMeasureSpec(Math.round(width), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(Math.round(height), MeasureSpec.EXACTLY)
        );
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        row.layout(0, 0, r - l, b - t);
        float left = barLeft(r - l, barWidth());
        float side = left + chrome.dp(CIRCLE_MARGIN_DP - MARGIN_DP) * fold;
        placePiece(capsule, side);
        placePiece(searchCircle, r - l - side - searchCircle.getMeasuredWidth());
        // Hidden while the capsule still lies under it, or the glass would show twice.
        searchCircle.setVisibility(isTop || capsule.getRight() > searchCircle.getLeft() ? INVISIBLE : VISIBLE);
        capsule.setClickable(fold > 0f);
        searchCircle.setClickable(fold > 0f);
    }

    private void placePiece(View piece, float x) {
        int left = Math.round(x);
        int top = (getHeight() - piece.getMeasuredHeight()) / 2;
        piece.layout(left, top, left + piece.getMeasuredWidth(), top + piece.getMeasuredHeight());
    }
}
