package app.capgo.nativenavigation;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import com.getcapacitor.JSObject;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The floating tab bar: a capsule with the tabs and, beside it, the search tab.
 *
 * Selecting search folds the capsule into a round button for the previous tab and opens the
 * search tab into a field, the morph iOS 26 does with UISearchTab.
 */
final class GlassTabbar extends ViewGroup {

    static final int HEIGHT_DP = 62;
    private static final int SEARCH_HEIGHT_DP = 50;
    private static final int MARGIN_DP = 21;
    private static final int GAP_DP = 8;
    private static final int MAX_TAB_WIDTH_DP = 104;
    private static final long MORPH_MS = 340;

    private enum Mode {
        TABS,
        /** Search is selected; the field rests in the bar. */
        SEARCH,
        /** The field is being edited, with a button to leave search beside it. */
        EDITING
    }

    /** Horizontal place of the three pieces, plus how far the bar has turned into a field. */
    private record Frame(float capsuleX, float capsuleWidth, float searchX, float searchWidth, float cancelX, float cancelWidth, float open) {
        Frame towards(Frame other, float t) {
            return new Frame(
                mix(capsuleX, other.capsuleX, t),
                mix(capsuleWidth, other.capsuleWidth, t),
                mix(searchX, other.searchX, t),
                mix(searchWidth, other.searchWidth, t),
                mix(cancelX, other.cancelX, t),
                mix(cancelWidth, other.cancelWidth, t),
                mix(open, other.open, Math.max(0f, Math.min(1f, t)))
            );
        }

        private static float mix(float from, float to, float t) {
            return from + (to - from) * t;
        }
    }

    /** A tab as JavaScript sent it; `sourceIndex` is its position in that list. */
    private record Entry(TabRow.Tab tab, int sourceIndex) {}

    private final GlassChrome chrome;
    private final GlassView capsule;
    private final TabRow row;
    private final ImageView folded;
    private final GlassView search;
    private final SearchField field;
    private final GlassView cancel;
    private List<Entry> entries = List.of();
    private Entry searchEntry;
    private String contentKey = "";
    private TabRow.TabColors colors;
    private int lastTab = 0;
    private Mode mode = Mode.TABS;
    private Frame shown;
    private ValueAnimator morph;

    GlassTabbar(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        setClipChildren(false);

        capsule = new GlassView(chrome);
        row = new TabRow(chrome, this::onTabTap);
        folded = new ImageView(getContext());
        folded.setScaleType(ImageView.ScaleType.CENTER);
        folded.setOnClickListener((view) -> leaveSearch());
        BarButtons.lightUpOnTouch(folded, capsule);
        capsule.addView(row, matchParent());
        capsule.addView(folded, matchParent());

        search = new GlassView(chrome);
        field = new SearchField(
            chrome,
            (query) -> chrome.emit("searchQueryChanged", new JSObject().put("query", query)),
            (query) -> chrome.emit("searchSubmit", new JSObject().put("query", query)),
            (hasFocus) -> {
                if (mode != Mode.TABS) {
                    setMode(hasFocus ? Mode.EDITING : Mode.SEARCH, true);
                }
            }
        );
        search.addView(field, matchParent());
        search.setOnClickListener((view) -> openSearch());
        search.setAccessibilityDelegate(
            new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(Button.class.getName());
                }
            }
        );
        BarButtons.lightUpOnTouch(search, search);

        cancel = new GlassView(chrome);
        ImageView cross = new ImageView(getContext());
        cross.setScaleType(ImageView.ScaleType.CENTER);
        cross.setContentDescription("Suche schließen");
        cross.setOnClickListener((view) -> leaveSearch());
        BarButtons.lightUpOnTouch(cross, cancel);
        cancel.addView(cross, matchParent());

        addView(cancel);
        addView(search);
        addView(capsule);
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
    }

    boolean isEditing() {
        return field.isEditing();
    }

    boolean isInSearch() {
        return mode != Mode.TABS;
    }

    void endEditing() {
        field.endEditing();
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
            readTabs(tabs, selectedId);
            colors = readColors(options);
        }
        if (entries.isEmpty()) {
            return false;
        }
        boolean isSearch = searchEntry != null && searchEntry.tab().id().equals(selectedId);
        int index = indexOf(selectedId);
        if (index >= 0) {
            lastTab = index;
        }
        lastTab = Math.min(lastTab, entries.size() - 1);
        if (isNew) {
            row.setTabs(entries.stream().map(Entry::tab).collect(Collectors.toList()), colors);
            styleButtons();
        }
        row.select(isSearch ? -1 : lastTab, !isNew);
        styleFolded();
        if (isSearch) {
            setMode(field.isEditing() ? Mode.EDITING : Mode.SEARCH, true);
        } else {
            field.endEditing();
            setMode(Mode.TABS, true);
        }
        requestLayout();
        return true;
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

    private void readTabs(JSONArray raw, String selectedId) {
        List<Entry> normal = new ArrayList<>();
        Entry trailing = null;
        for (int index = 0; index < raw.length(); index++) {
            JSONObject tab = raw.optJSONObject(index);
            if (tab == null) {
                continue;
            }
            String id = tab.optString("id", "tab-" + index);
            if (tab.optBoolean("hidden", false) && !id.equals(selectedId)) {
                continue;
            }
            Entry entry = new Entry(
                new TabRow.Tab(
                    id,
                    tab.optString("title", ""),
                    ChromeIcons.from(getContext(), tab.optJSONObject("icon")),
                    ChromeIcons.from(getContext(), tab.optJSONObject("selectedIcon")),
                    tab.isNull("badge") ? null : tab.optString("badge"),
                    tab.optBoolean("enabled", true)
                ),
                index
            );
            if ("search".equalsIgnoreCase(tab.optString("role", ""))) {
                trailing = entry;
                field.style(entry.tab().icon(), tab.optString("searchPlaceholder", ""));
            } else {
                normal.add(entry);
            }
        }
        entries = List.copyOf(normal);
        searchEntry = trailing;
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

    private void styleButtons() {
        ImageView cross = (ImageView) cancel.getChildAt(0);
        Drawable glyph = ChromeIcons.builtIn(getContext(), ChromeIcons.XMARK, 20).drawable();
        glyph.setTint(chrome.theme().label());
        cross.setImageDrawable(glyph);
        search.setContentDescription(searchEntry == null ? "" : searchEntry.tab().title());
        search.setVisibility(searchEntry == null ? GONE : VISIBLE);
        search.setEnabled(searchEntry != null && searchEntry.tab().enabled());
    }

    private void styleFolded() {
        TabRow.Tab tab = entries.get(lastTab).tab();
        folded.setContentDescription(tab.title());
        if (tab.icon() == null || tab.icon().drawable().getConstantState() == null) {
            folded.setImageDrawable(null);
            return;
        }
        Drawable glyph = tab.icon().drawable().getConstantState().newDrawable(getResources()).mutate();
        glyph.setTint(chrome.theme().label());
        folded.setImageDrawable(glyph);
    }

    private int indexOf(String id) {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).tab().id().equals(id)) {
                return index;
            }
        }
        return -1;
    }

    private void onTabTap(int index) {
        lastTab = index;
        row.select(index, true);
        emitSelect(entries.get(index));
    }

    private void openSearch() {
        if (searchEntry == null || !searchEntry.tab().enabled()) {
            return;
        }
        boolean wasSelected = mode != Mode.TABS;
        row.select(-1, false);
        styleFolded();
        setMode(Mode.EDITING, true);
        field.beginEditing();
        if (!wasSelected) {
            emitSelect(searchEntry);
        }
    }

    /** Back to the tab search was opened from, as the X of the iOS field does. */
    private void leaveSearch() {
        if (mode == Mode.TABS) {
            return;
        }
        setMode(Mode.TABS, true);
        field.reset(false);
        field.endEditing();
        onTabTap(lastTab);
    }

    private void emitSelect(Entry entry) {
        JSObject event = new JSObject();
        event.put("id", entry.tab().id());
        event.put("index", entry.sourceIndex());
        event.put("title", entry.tab().title());
        chrome.emit("tabSelect", event);
    }

    private void setMode(Mode next, boolean animated) {
        if (mode == next) {
            return;
        }
        mode = next;
        if (getWidth() == 0 || shown == null || !animated || !isShown()) {
            stopMorph();
            shown = null;
            requestLayout();
            return;
        }
        Frame from = shown;
        stopMorph();
        morph = ValueAnimator.ofFloat(0f, 1f).setDuration(MORPH_MS);
        morph.setInterpolator(new PathInterpolator(0.25f, 1.05f, 0.35f, 1f));
        morph.addUpdateListener((animation) -> {
            shown = from.towards(target(), (float) animation.getAnimatedValue());
            requestLayout();
        });
        morph.addListener(
            new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    morph = null;
                    shown = null;
                    requestLayout();
                }
            }
        );
        morph.start();
    }

    private void stopMorph() {
        if (morph != null) {
            morph.removeAllListeners();
            morph.cancel();
            morph = null;
        }
    }

    /** Where everything rests in the current mode. */
    private Frame target() {
        float room = getMeasuredWidth() - 2 * chrome.dp(MARGIN_DP);
        float gap = chrome.dp(GAP_DP);
        float round = chrome.dp(HEIGHT_DP);
        float small = chrome.dp(SEARCH_HEIGHT_DP);
        float extra = searchEntry == null ? 0 : round + gap;
        float capsuleWidth = Math.min(room - extra, chrome.dp(MAX_TAB_WIDTH_DP) * Math.max(1, entries.size()));
        float total = capsuleWidth + extra;
        float left = (getMeasuredWidth() - total) / 2f;
        float right = left + total;
        return switch (mode) {
            case TABS -> new Frame(left, capsuleWidth, right - round, searchEntry == null ? 0 : round, right, 0, 0);
            case SEARCH -> new Frame(left, small, left + small + gap, total - small - gap, right, 0, 1);
            case EDITING -> new Frame(left, 0, left, total - small - gap, right - small, small, 1);
        };
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), chrome.px(HEIGHT_DP));
        Frame frame = frame();
        float height = chrome.dp(HEIGHT_DP) + chrome.dp(SEARCH_HEIGHT_DP - HEIGHT_DP) * frame.open();
        // The tabs keep their full width while the capsule folds, or they would crumple.
        row.getLayoutParams().width = Math.round(tabsWidth(frame));
        measurePiece(capsule, frame.capsuleWidth(), height);
        measurePiece(search, frame.searchWidth(), height);
        measurePiece(cancel, frame.cancelWidth(), height);
    }

    private float tabsWidth(Frame frame) {
        return mode == Mode.TABS ? target().capsuleWidth() : Math.max(frame.capsuleWidth(), chrome.dp(SEARCH_HEIGHT_DP));
    }

    private static void measurePiece(View piece, float width, float height) {
        piece.measure(
            MeasureSpec.makeMeasureSpec(Math.max(0, Math.round(width)), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(Math.round(height), MeasureSpec.EXACTLY)
        );
    }

    private Frame frame() {
        if (morph == null || shown == null) {
            shown = target();
        }
        return shown;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        Frame frame = frame();
        placePiece(capsule, frame.capsuleX());
        placePiece(search, frame.searchX());
        placePiece(cancel, frame.cancelX());
        float open = frame.open();
        row.setAlpha(Math.max(0f, 1f - 2f * open));
        row.setVisibility(open >= 0.5f ? INVISIBLE : VISIBLE);
        folded.setAlpha(Math.max(0f, 2f * open - 1f));
        folded.setVisibility(open <= 0.5f ? INVISIBLE : VISIBLE);
        field.setOpenness(open);
        float small = chrome.dp(SEARCH_HEIGHT_DP);
        capsule.setAlpha(Math.min(1f, Math.max(0f, frame.capsuleWidth() / small)));
        cancel.setAlpha(Math.min(1f, Math.max(0f, frame.cancelWidth() / small)));
    }

    private void placePiece(View piece, float x) {
        int left = Math.round(x);
        int top = (getHeight() - piece.getMeasuredHeight()) / 2;
        piece.layout(left, top, left + piece.getMeasuredWidth(), top + piece.getMeasuredHeight());
    }
}
