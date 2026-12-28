package app.capgo.nativenavigation;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.getcapacitor.JSObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The menu a navbar button opens, the counterpart of UIMenu: it grows out of its button, ticks
 * the option in force and opens submenus in place. While it is up it covers the screen, so a tap
 * beside it only closes it.
 */
@SuppressLint("ViewConstructor")
final class GlassMenu extends FrameLayout {

    private static final int WIDTH_DP = 260;
    private static final int ROW_DP = 46;
    private static final int CORNER_DP = 26;
    private static final int EDGE_DP = 12;
    private static final int OFFSET_DP = 6;
    private static final int ICON_BOX_DP = 24;
    private static final int TEXT_SP = 16;
    private static final int PADDING_DP = 8;
    private static final float DISABLED_ALPHA = 0.35f;
    private static final float CLOSED_SCALE = 0.35f;
    private static final long OPEN_MS = 260;
    private static final long CLOSE_MS = 150;

    private final GlassChrome chrome;
    private final GlassView card;
    private final ScrollView scroll;
    private final LinearLayout rows;
    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            dismiss();
        }
    };
    private ViewGroup owner;
    private String anchorId;
    private List<BarItem> shownEntries = List.of();
    private boolean isOpen = false;
    /** The views behind the open menu, with the accessibility setting to give back. */
    private final Map<View, Integer> covered = new LinkedHashMap<>();

    GlassMenu(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        setVisibility(GONE);
        setClipChildren(false);
        setOnClickListener((view) -> dismiss());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        rows = new LinearLayout(getContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, chrome.px(PADDING_DP), 0, chrome.px(PADDING_DP));
        scroll = new ScrollView(getContext());
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        scroll.setClipToOutline(true);
        scroll.setOutlineProvider(
            new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), chrome.dp(CORNER_DP));
                }
            }
        );
        card = new GlassView(chrome);
        card.setMenuMaterial();
        card.setCornerRadius(chrome.dp(CORNER_DP));
        // Keeps taps between the rows from reaching the closing area behind the card.
        card.setClickable(true);
        card.addView(scroll);
        addView(card, new LayoutParams(chrome.px(WIDTH_DP), LayoutParams.WRAP_CONTENT));
    }

    /** Opens the menu of `item` below `anchor`, a button inside `bar`. */
    void show(ViewGroup bar, View anchor, BarItem item) {
        owner = bar;
        anchorId = item.id();
        isOpen = true;
        showEntries(item.children());
        place(anchor);
        setVisibility(VISIBLE);
        bringToFront();
        card.animate().cancel();
        card.setScaleX(CLOSED_SCALE);
        card.setScaleY(CLOSED_SCALE);
        card.setAlpha(0f);
        card
            .animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setInterpolator(new PathInterpolator(0.2f, 1.15f, 0.35f, 1f))
            .setDuration(OPEN_MS)
            .withEndAction(null)
            .start();
        listenForBack();
        ViewCompat.setAccessibilityPaneTitle(card, item.title());
        coverPage();
        focusFirstRow();
    }

    /** Hides everything behind the menu from TalkBack, as a dialog would. */
    private void coverPage() {
        uncoverPage();
        for (ViewGroup parent = chrome, child = this; parent != null; child = parent, parent = parentInContent(parent)) {
            for (int index = 0; index < parent.getChildCount(); index++) {
                View view = parent.getChildAt(index);
                if (view != child) {
                    covered.put(view, view.getImportantForAccessibility());
                    view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                }
            }
        }
    }

    private static ViewGroup parentInContent(ViewGroup view) {
        return view.getId() != android.R.id.content && view.getParent() instanceof ViewGroup parent ? parent : null;
    }

    private void uncoverPage() {
        covered.forEach(View::setImportantForAccessibility);
        covered.clear();
    }

    private void focusFirstRow() {
        // After the layout, before which a row cannot take the focus.
        post(() -> {
            if (isOpen && rows.getChildCount() > 0) {
                focus(rows.getChildAt(0));
            }
        });
    }

    private static void focus(View view) {
        view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
    }

    void dismiss() {
        if (!isOpen) {
            return;
        }
        isOpen = false;
        backCallback.setEnabled(false);
        uncoverPage();
        View anchor = owner.findViewWithTag(anchorId);
        if (anchor != null) {
            focus(anchor);
        }
        card
            .animate()
            .scaleX(CLOSED_SCALE)
            .scaleY(CLOSED_SCALE)
            .alpha(0f)
            .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
            .setDuration(CLOSE_MS)
            .withEndAction(() -> setVisibility(GONE))
            .start();
    }

    /** Follows a bar that was drawn anew: updates the entries, or closes if the button is gone. */
    void refresh(ViewGroup bar, List<BarItem> items) {
        if (!isOpen || owner != bar) {
            return;
        }
        for (BarItem item : items) {
            if (item.id().equals(anchorId) && item.hasMenu()) {
                showEntries(item.children());
                return;
            }
        }
        dismiss();
    }

    private void listenForBack() {
        if (chrome.activity() instanceof ComponentActivity activity) {
            // Added anew each time, so it is asked before every callback registered meanwhile.
            backCallback.remove();
            activity.getOnBackPressedDispatcher().addCallback(backCallback);
            backCallback.setEnabled(true);
        }
    }

    private void place(View anchor) {
        int[] anchorAt = new int[2];
        int[] chromeAt = new int[2];
        anchor.getLocationInWindow(anchorAt);
        chrome.getLocationInWindow(chromeAt);
        int anchorLeft = anchorAt[0] - chromeAt[0];
        int anchorBottom = anchorAt[1] - chromeAt[1] + anchor.getHeight();
        int width = chrome.px(WIDTH_DP);
        int edge = chrome.px(EDGE_DP);
        boolean isTrailing = anchorLeft + anchor.getWidth() / 2 > chrome.getWidth() / 2;
        int wanted = isTrailing ? anchorLeft + anchor.getWidth() - width : anchorLeft;
        int left = Math.max(edge, Math.min(wanted, chrome.getWidth() - width - edge));

        LayoutParams params = new LayoutParams(width, LayoutParams.WRAP_CONTENT);
        params.leftMargin = left;
        params.topMargin = anchorBottom + chrome.px(OFFSET_DP);
        params.bottomMargin = chrome.systemInsets().bottom + edge;
        card.setLayoutParams(params);
        card.setPivotX(anchorLeft + anchor.getWidth() / 2f - left);
        card.setPivotY(0f);
    }

    private void showEntries(List<BarItem> entries) {
        shownEntries = entries;
        rows.removeAllViews();
        for (BarItem entry : entries) {
            rows.addView(makeRow(entry));
        }
    }

    /** Replaces the entries by those of a submenu, under a header that leads back. */
    private void openSubmenu(BarItem parent, List<BarItem> siblings) {
        shownEntries = parent.children();
        rows.removeAllViews();
        View header = makeHeader(parent);
        header.setOnClickListener((view) -> crossfade(() -> showEntries(siblings)));
        rows.addView(header);
        View line = new View(getContext());
        line.setBackgroundColor(chrome.theme().separator());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, chrome.px(1));
        params.setMargins(chrome.px(18), chrome.px(4), chrome.px(18), chrome.px(4));
        rows.addView(line, params);
        for (BarItem child : parent.children()) {
            rows.addView(makeRow(child));
        }
    }

    private void crossfade(Runnable change) {
        change.run();
        focusFirstRow();
        rows.setAlpha(0f);
        rows.animate().alpha(1f).setDuration(CLOSE_MS).start();
    }

    private View makeHeader(BarItem parent) {
        LinearLayout row = makeRowFrame(true);
        row.addView(makeIcon(ChromeIcons.builtIn(getContext(), ChromeIcons.CHEVRON_LEFT, 16), chrome.theme().secondaryLabel()));
        row.addView(makeLabel(parent.title(), chrome.theme().label(), true));
        row.setContentDescription(parent.title() + ", zurück");
        return row;
    }

    private View makeRow(BarItem entry) {
        ChromeTheme theme = chrome.theme();
        int color = entry.destructive() ? theme.destructive() : theme.label();
        LinearLayout row = makeRowFrame(entry.enabled());
        ChromeIcons.Icon icon = ChromeIcons.from(getContext(), entry.icon());
        row.addView(makeIcon(icon, entry.tint() == null ? color : entry.tint()));
        row.addView(makeLabel(entry.title(), color, false));
        if (entry.hasMenu()) {
            row.addView(makeIcon(ChromeIcons.builtIn(getContext(), ChromeIcons.CHEVRON_RIGHT, 14), theme.secondaryLabel()));
        } else if (entry.checked()) {
            row.addView(makeIcon(ChromeIcons.builtIn(getContext(), ChromeIcons.CHECKMARK, 18), theme.label()));
        }
        row.setContentDescription(entry.title());
        ViewCompat.setAccessibilityDelegate(row, new EntryDelegate(entry.checked()));
        row.setOnClickListener((view) -> onEntryTap(entry));
        return row;
    }

    private void onEntryTap(BarItem entry) {
        if (entry.hasMenu()) {
            List<BarItem> siblings = shownEntries;
            crossfade(() -> openSubmenu(entry, siblings));
            return;
        }
        if (!entry.keepsMenuOpen()) {
            dismiss();
        }
        chrome.emit("navbarItemTap", new JSObject().put("id", entry.id()));
    }

    private LinearLayout makeRowFrame(boolean enabled) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(chrome.px(14), 0, chrome.px(14), 0);
        row.setMinimumHeight(chrome.px(ROW_DP));
        row.setEnabled(enabled);
        row.setAlpha(enabled ? 1f : DISABLED_ALPHA);
        Drawable mask = new ColorDrawable(0xFFFFFFFF);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(chrome.theme().pill()), null, mask));
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private TextView makeLabel(String text, int color, boolean strong) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextColor(color);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        label.setTypeface(Typeface.create(strong ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        label.setMaxLines(2);
        label.setPadding(chrome.px(10), chrome.px(8), chrome.px(8), chrome.px(8));
        label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return label;
    }

    /** An icon in a fixed box, so the labels line up whether or not an entry has one. */
    private View makeIcon(ChromeIcons.Icon icon, int color) {
        ImageView image = new ImageView(getContext());
        image.setLayoutParams(new LinearLayout.LayoutParams(chrome.px(ICON_BOX_DP), chrome.px(ICON_BOX_DP)));
        if (icon == null) {
            return image;
        }
        Drawable drawable = icon.drawable().mutate();
        if (icon.template()) {
            drawable.setTint(color);
        }
        image.setImageDrawable(drawable);
        float limit = Math.min(1f, 20f / Math.max(icon.widthDp(), icon.heightDp()));
        int horizontal = Math.round(chrome.dp(ICON_BOX_DP - icon.widthDp() * limit) / 2f);
        int vertical = Math.round(chrome.dp(ICON_BOX_DP - icon.heightDp() * limit) / 2f);
        image.setPadding(horizontal, vertical, horizontal, vertical);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return image;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        // A closing menu must not take the tap that belongs to the page.
        return isOpen && super.dispatchTouchEvent(event);
    }

    /** Announces an entry as a menu item and says whether it is ticked. */
    private static final class EntryDelegate extends AccessibilityDelegateCompat {

        private final boolean checked;

        EntryDelegate(boolean checked) {
            this.checked = checked;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName("android.widget.Button");
            info.setSelected(checked);
        }
    }
}
