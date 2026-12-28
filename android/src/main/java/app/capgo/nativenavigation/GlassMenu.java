package app.capgo.nativenavigation;

import android.annotation.SuppressLint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.ViewCompat;
import com.getcapacitor.JSObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The menu a navbar button opens, the counterpart of UIMenu: it grows out of its button, whose
 * place it takes, ticks the option in force and lays a submenu over the row it belongs to. While
 * it is up it covers the screen, so a tap beside it only closes it.
 */
@SuppressLint("ViewConstructor")
final class GlassMenu extends FrameLayout {

    private static final int EDGE_DP = 27;
    private static final int BOTTOM_GAP_DP = 12;
    /** How far a submenu lies below the top of the row that opened it. */
    private static final int SUBMENU_OFFSET_DP = -14;
    private static final int BESIDE_GAP_DP = 12;
    /** Height of the selection handles, which hang below the text. */
    private static final int HANDLES_DP = 32;
    private static final long BUTTON_FADE_MS = 160;

    private final GlassChrome chrome;
    private final MenuCard card;
    private final MenuCard submenu;
    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (openParent == null) {
                dismiss();
            } else {
                closeSubmenu();
            }
        }
    };
    /** The bar the menu belongs to; null for one that opened at a place in the page. */
    private ViewGroup owner;
    private Consumer<String> onPick;
    private Runnable onClosed;
    private View anchorGlass;
    private String anchorId;
    private BarItem openParent;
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
        card = new MenuCard(chrome);
        submenu = new MenuCard(chrome);
        submenu.setVisibility(GONE);
        addView(card, new LayoutParams(chrome.px(MenuCard.WIDTH_DP), LayoutParams.WRAP_CONTENT));
        addView(submenu, new LayoutParams(chrome.px(MenuCard.WIDTH_DP), LayoutParams.WRAP_CONTENT));
    }

    /** Opens the menu of `item` over `anchor`, a button inside `bar`. */
    void show(ViewGroup bar, View anchor, BarItem item) {
        dismiss();
        owner = bar;
        anchorId = item.id();
        onPick = (id) -> chrome.emit("navbarItemTap", new JSObject().put("id", id));
        onClosed = () -> {};
        card.fill(null, item.children(), this::onEntryTap, () -> {});
        place(anchor);
        open(item.title());
        fadeAnchor(anchor);
    }

    /** Opens a menu beside `target`, a place in the page in window coordinates. */
    void showAt(Rect target, String title, List<BarItem> entries, Consumer<String> pick, Runnable closed) {
        dismiss();
        owner = null;
        anchorId = null;
        onPick = pick;
        onClosed = closed;
        card.fill(null, entries, this::onEntryTap, () -> {});
        card.addTitle(title);
        placeBeside(target);
        open(title);
    }

    private void open(String title) {
        openParent = null;
        isOpen = true;
        card.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        submenu.setVisibility(GONE);
        setVisibility(VISIBLE);
        bringToFront();
        card.grow();
        listenForBack();
        ViewCompat.setAccessibilityPaneTitle(card, title);
        coverPage();
        focusFirstRow(card);
    }

    /** The button's glass turns into the menu, so it is gone while the menu is up. */
    private void fadeAnchor(View anchor) {
        showAnchor();
        View glass = anchor;
        while (!(glass instanceof GlassView) && glass.getParent() instanceof View parent) {
            glass = parent;
        }
        anchorGlass = glass;
        glass.animate().alpha(0f).setDuration(BUTTON_FADE_MS).start();
    }

    private void showAnchor() {
        if (anchorGlass != null) {
            anchorGlass.animate().alpha(1f).setDuration(BUTTON_FADE_MS).start();
            anchorGlass = null;
        }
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

    private void focusFirstRow(MenuCard target) {
        // After the layout, before which a row cannot take the focus.
        post(() -> {
            if (isOpen && target.firstRow() != null) {
                focus(target.firstRow());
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
        openParent = null;
        backCallback.setEnabled(false);
        uncoverPage();
        showAnchor();
        View anchor = owner == null ? null : owner.findViewWithTag(anchorId);
        if (anchor != null) {
            focus(anchor);
        }
        if (submenu.getVisibility() == VISIBLE) {
            submenu.shrink(() -> {});
        }
        card.shrink(() -> setVisibility(GONE));
        onClosed.run();
    }

    /** Follows a bar that was drawn anew: updates the entries, or closes if the button is gone. */
    void refresh(ViewGroup bar, List<BarItem> items) {
        if (!isOpen || owner != bar) {
            return;
        }
        for (BarItem item : items) {
            if (item.id().equals(anchorId) && item.hasMenu()) {
                update(item);
                return;
            }
        }
        dismiss();
    }

    private void update(BarItem item) {
        card.fill(null, item.children(), this::onEntryTap, () -> {});
        View anchor = owner.findViewWithTag(anchorId);
        if (anchor != null) {
            fadeAnchor(anchor);
        }
        if (openParent == null) {
            return;
        }
        for (BarItem entry : item.children()) {
            if (entry.id().equals(openParent.id()) && entry.hasMenu()) {
                openParent = entry;
                submenu.fill(entry, entry.children(), this::onEntryTap, this::closeSubmenu);
                return;
            }
        }
        closeSubmenu();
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
        Rect button = frameOf(anchor);
        int width = chrome.px(MenuCard.WIDTH_DP);
        int edge = chrome.px(EDGE_DP);
        int right = chrome.getWidth() - chrome.systemInsets().right;
        boolean isTrailing = button.centerX() > chrome.getWidth() / 2;
        int wanted = isTrailing ? button.right - width : button.left;
        int left = Math.max(chrome.systemInsets().left + edge, Math.min(wanted, right - width - edge));
        position(card, left, button.top);
        card.setPivotX(button.centerX() - left);
        card.setPivotY(button.height() / 2f);
    }

    /** Above the place, as the edit menu of iOS, or below it where there is no room. */
    private void placeBeside(Rect target) {
        int[] own = new int[2];
        chrome.getLocationInWindow(own);
        target.offset(-own[0], -own[1]);
        int width = chrome.px(MenuCard.WIDTH_DP);
        int gap = chrome.px(BESIDE_GAP_DP);
        card.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(chrome.getHeight(), MeasureSpec.AT_MOST)
        );
        int height = card.getMeasuredHeight();
        int highest = chrome.systemInsets().top + gap;
        int lowest = chrome.getHeight() - chrome.systemInsets().bottom - gap - height;
        int above = target.top - gap - height;
        int wanted = above >= highest ? above : target.bottom + chrome.px(HANDLES_DP);
        int top = Math.max(highest, Math.min(wanted, lowest));
        int left = Math.max(gap, Math.min(target.centerX() - width / 2, chrome.getWidth() - gap - width));
        position(card, left, top);
        card.setPivotX(target.centerX() - left);
        card.setPivotY(above >= highest ? height : 0f);
    }

    private void position(MenuCard target, int left, int top) {
        LayoutParams params = new LayoutParams(chrome.px(MenuCard.WIDTH_DP), LayoutParams.WRAP_CONTENT);
        params.leftMargin = left;
        params.topMargin = top;
        params.bottomMargin = chrome.systemInsets().bottom + chrome.px(BOTTOM_GAP_DP);
        target.setLayoutParams(params);
    }

    private Rect frameOf(View view) {
        int[] viewAt = new int[2];
        int[] chromeAt = new int[2];
        view.getLocationInWindow(viewAt);
        chrome.getLocationInWindow(chromeAt);
        int left = viewAt[0] - chromeAt[0];
        int top = viewAt[1] - chromeAt[1];
        return new Rect(left, top, left + view.getWidth(), top + view.getHeight());
    }

    private void openSubmenu(View row, BarItem parent) {
        openParent = parent;
        submenu.fill(parent, parent.children(), this::onEntryTap, this::closeSubmenu);
        Rect source = frameOf(row);
        position(submenu, card.getLeft(), source.top + chrome.px(SUBMENU_OFFSET_DP));
        submenu.setPivotX(chrome.px(MenuCard.WIDTH_DP) / 2f);
        submenu.setPivotY(source.height() / 2f);
        submenu.grow();
        card.setBehind(true);
        card.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        ViewCompat.setAccessibilityPaneTitle(submenu, parent.title());
        focusFirstRow(submenu);
    }

    private void closeSubmenu() {
        openParent = null;
        submenu.shrink(() -> {});
        card.setBehind(false);
        card.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        focusFirstRow(card);
    }

    private void onEntryTap(View row, BarItem entry) {
        if (entry.hasMenu()) {
            openSubmenu(row, entry);
            return;
        }
        // Before the menu closes, so its owner can tell a choice from a tap beside it.
        onPick.accept(entry.id());
        if (!entry.keepsMenuOpen()) {
            dismiss();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        // A closing menu must not take the tap that belongs to the page.
        return isOpen && super.dispatchTouchEvent(event);
    }
}
