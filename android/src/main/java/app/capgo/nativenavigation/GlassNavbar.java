package app.capgo.nativenavigation;

import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.getcapacitor.JSObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The navigation bar: glass buttons at both ends, the title between them, no bar behind. A title
 * stands in the middle of the screen, with a subtitle it moves to the left beside the button. In a
 * wide window it always stands in the middle, and tabs at the top take its place.
 */
final class GlassNavbar extends ViewGroup {

    static final int HEIGHT_DP = 54;
    private static final int BUTTON_DP = 44;
    private static final BarButtons.Style BUTTONS = new BarButtons.Style(BUTTON_DP, 16, 16, 4);
    private static final int MARGIN_DP = 16;
    private static final int TITLE_GAP_DP = 12;
    private static final int TITLE_SIZE_DP = 17;
    private static final int SUBTITLE_SIZE_DP = 12;
    private static final int SEMIBOLD = 600;
    private static final int BACK_ICON_DP = 25;
    private static final long TITLE_DELAY_MS = 160;
    private static final long TITLE_FADE_MS = 160;

    private final GlassChrome chrome;
    private final LinearLayout left;
    private final LinearLayout right;
    private final LinearLayout titles;
    private final TextView title;
    private final TextView subtitle;
    private boolean isTitleCovered = false;

    GlassNavbar(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        setClipChildren(false);
        left = BarButtons.makeRow(chrome);
        right = BarButtons.makeRow(chrome);
        titles = new LinearLayout(getContext());
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setGravity(Gravity.CENTER);
        title = makeLine(TITLE_SIZE_DP, "sans-serif-medium");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            title.setTypeface(Typeface.create(Typeface.SANS_SERIF, SEMIBOLD, false));
        }
        subtitle = makeLine(SUBTITLE_SIZE_DP, "sans-serif");
        // Not the default MATCH_PARENT: with it a line keeps its width when only its text changes.
        titles.addView(title, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        titles.addView(subtitle, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(titles);
        addView(left);
        addView(right);
    }

    /** Shows the state of a `setNavbar` call. */
    void render(JSObject options) {
        ChromeTheme theme = chrome.theme();
        showLine(title, options.optString("title", ""), theme.label());
        showLine(subtitle, options.optString("subtitle", ""), theme.secondaryLabel());
        titles.setGravity(isTitleAside() ? Gravity.START : Gravity.CENTER);

        List<BarItem> leftItems = BarItem.listFrom(options.optJSONArray("leftItems"));
        JSObject backButton = options.getJSObject("backButton");
        boolean hasBack = backButton != null && backButton.optBoolean("visible", false);
        new BarButtons(chrome, BUTTONS, (view, item) -> onTap(view, item, "left")).fill(
            left,
            hasBack ? List.of() : leftItems
        );
        if (hasBack) {
            left.addView(makeBackButton(backButton.optString("title", "")));
        }

        // The first right item sits in the corner, the order UINavigationItem uses.
        List<BarItem> rightItems = new ArrayList<>(BarItem.listFrom(options.optJSONArray("rightItems")));
        Collections.reverse(rightItems);
        new BarButtons(chrome, BUTTONS, (view, item) -> onTap(view, item, "right")).fill(right, rightItems);

        List<BarItem> all = new ArrayList<>(leftItems);
        all.addAll(rightItems);
        chrome.menu().refresh(this, all);
    }

    /** Whether this is the bar of a page below a tab; a tab's own page shows buttons only. */
    boolean hasTitle() {
        return !isTitleCovered && title.getVisibility() == VISIBLE;
    }

    /** Leaves the title out while the tabs stand in its place. */
    void setTitleCovered(boolean covered) {
        if (isTitleCovered && !covered) {
            // The tabs still fade out over it.
            titles.setAlpha(0f);
            titles.animate().alpha(1f).setStartDelay(TITLE_DELAY_MS).setDuration(TITLE_FADE_MS).start();
        }
        isTitleCovered = covered;
        titles.setVisibility(covered ? INVISIBLE : VISIBLE);
        titles.setGravity(isTitleAside() ? Gravity.START : Gravity.CENTER);
        requestLayout();
    }

    private boolean isTitleAside() {
        return hasSubtitle() && !chrome.isWide();
    }

    /** Where the room between the buttons begins. */
    int buttonsStart() {
        return edge(left);
    }

    /** Width the right buttons take, with the gap before them. */
    int buttonsEnd() {
        return edge(right);
    }

    private int edge(View row) {
        int width = getVisibility() == GONE ? 0 : row.getMeasuredWidth();
        return chrome.px(MARGIN_DP) + (width == 0 ? 0 : width + chrome.px(TITLE_GAP_DP));
    }

    /** Whether a button leads the bar, such as the way back. */
    boolean hasLeading() {
        return left.getChildCount() > 0;
    }

    private boolean hasSubtitle() {
        return subtitle.getVisibility() == VISIBLE;
    }

    private void onTap(View view, BarItem item, String placement) {
        if (item.hasMenu()) {
            chrome.menu().show(this, view, item);
            return;
        }
        JSObject event = new JSObject();
        event.put("id", item.id());
        event.put("title", item.title());
        event.put("placement", placement);
        chrome.emit("navbarItemTap", event);
    }

    private View makeBackButton(String label) {
        GlassView glass = new GlassView(chrome);
        TextView button = makeLine(TITLE_SIZE_DP, "sans-serif");
        ChromeIcons.Icon chevron = ChromeIcons.builtIn(getContext(), ChromeIcons.CHEVRON_LEFT, BACK_ICON_DP);
        chevron.drawable().setTint(chrome.theme().label());
        button.setCompoundDrawables(chevron.drawable(), null, null, null);
        button.setCompoundDrawablePadding(label.isEmpty() ? 0 : chrome.px(4));
        button.setText(label);
        button.setTextColor(chrome.theme().label());
        button.setContentDescription(label.isEmpty() ? "Zurück" : label);
        int padding = chrome.px((BUTTON_DP - BACK_ICON_DP) / 2);
        button.setPadding(padding - chrome.px(1), 0, padding + chrome.px(label.isEmpty() ? 1 : 2), 0);
        button.setOnClickListener((view) -> chrome.emit("navbarBack", new JSObject().put("source", "navbar")));
        BarButtons.lightUpOnTouch(button, glass);
        glass.addView(button, new LayoutParams(LayoutParams.WRAP_CONTENT, chrome.px(BUTTON_DP)));
        return glass;
    }

    private TextView makeLine(int sizeDp, String family) {
        TextView line = new TextView(getContext());
        line.setTextSize(TypedValue.COMPLEX_UNIT_PX, chrome.dp(sizeDp));
        line.setTypeface(Typeface.create(family, Typeface.NORMAL));
        line.setSingleLine(true);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setGravity(Gravity.CENTER);
        line.setIncludeFontPadding(false);
        return line;
    }

    private static void showLine(TextView view, String text, int color) {
        view.setText(text);
        view.setTextColor(color);
        view.setVisibility(text.isEmpty() ? GONE : VISIBLE);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = chrome.px(HEIGHT_DP);
        int room = width - 2 * chrome.px(MARGIN_DP);
        int heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST);
        right.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), heightSpec);
        int gap = chrome.px(TITLE_GAP_DP);
        left.measure(MeasureSpec.makeMeasureSpec(Math.max(0, room - right.getMeasuredWidth() - gap), MeasureSpec.AT_MOST), heightSpec);
        int titleRoom = room - left.getMeasuredWidth() - right.getMeasuredWidth() - 2 * gap;
        titles.measure(MeasureSpec.makeMeasureSpec(Math.max(0, titleRoom), MeasureSpec.AT_MOST), heightSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = r - l;
        int margin = chrome.px(MARGIN_DP);
        place(left, margin);
        place(right, width - margin - right.getMeasuredWidth());

        // Without a subtitle centred on the screen, moved aside only as far as the buttons require.
        int gap = chrome.px(TITLE_GAP_DP);
        int titleWidth = titles.getMeasuredWidth();
        int min = margin + left.getMeasuredWidth() + gap;
        int max = width - margin - right.getMeasuredWidth() - gap - titleWidth;
        place(titles, isTitleAside() ? min : Math.max(min, Math.min((width - titleWidth) / 2, max)));
    }

    private void place(View view, int x) {
        int y = (chrome.px(BUTTON_DP) - view.getMeasuredHeight()) / 2;
        view.layout(x, y, x + view.getMeasuredWidth(), y + view.getMeasuredHeight());
    }
}
