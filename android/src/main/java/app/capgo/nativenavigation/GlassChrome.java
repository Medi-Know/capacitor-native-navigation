package app.capgo.nativenavigation;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;
import com.getcapacitor.JSObject;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The transparent layer over the WebView that carries the glass bars.
 *
 * It fills the window but takes no touches itself: only the bars' own shapes do, everything
 * between them reaches the page.
 */
@SuppressLint("ViewConstructor")
final class GlassChrome extends FrameLayout {

    /** The article toolbar floats higher than the tab bar, as on iOS. */
    private static final int TOOLBAR_LIFT_DP = 12;
    private static final int MIN_BOTTOM_GAP_DP = 12;
    private static final int GAP_ABOVE_BUTTONS_DP = 8;
    /** Tallest gesture bar the floating bars may rest directly on; button bars get a gap. */
    private static final int GESTURE_BAR_MAX_DP = 32;
    private static final long SHOW_MS = 280;
    /** Least room for the search field beside tabs at the top; with less it takes their place. */
    private static final int MIN_SEARCH_DP = 300;
    private static final int SEARCH_GAP_DP = 12;

    private final Activity activity;
    private final ViewGroup root;
    private final View webView;
    private final BiConsumer<String, JSObject> emitter;
    private final Runnable onInsetsChanged;
    private final GlassBackdrop backdrop;
    private final EdgeFadeView fade;
    private final GlassNavbar navbar;
    private final GlassToolbar toolbar;
    private final GlassTabbar tabbar;
    private final GlassSearchBar searchBar;
    private final GlassMenu menu;
    private ChromeTheme theme;
    private Integer pageColor;
    private JSObject navbarOptions;
    private JSObject toolbarOptions;
    private JSObject tabbarOptions;
    private Insets systemInsets = Insets.NONE;
    /** Whether the window is wide enough for the tabs in the navbar's row. */
    private boolean isWide;
    private boolean isKeyboardOpen = false;
    private boolean isKeyboardMoving = false;
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::onPageScroll;
    private final OnLayoutChangeListener pageListener = this::onPageLayout;
    /** The bars' sizes are fixed for this density. */
    private final int density;

    GlassChrome(Activity activity, ViewGroup root, View webView, BiConsumer<String, JSObject> emitter, Runnable onInsetsChanged) {
        super(activity);
        this.activity = activity;
        this.root = root;
        this.webView = webView;
        this.emitter = emitter;
        this.onInsetsChanged = onInsetsChanged;
        density = getResources().getConfiguration().densityDpi;
        theme = readTheme();
        backdrop = new GlassBackdrop(root, this, webView);
        backdrop.setPageColor(theme.background());
        setClipChildren(false);
        setClipToPadding(false);

        fade = new EdgeFadeView(this);
        navbar = new GlassNavbar(this);
        toolbar = new GlassToolbar(this);
        tabbar = new GlassTabbar(this);
        searchBar = new GlassSearchBar(this, tabbar::leaveSearch);
        menu = new GlassMenu(this);
        addView(fade, new LayoutParams(LayoutParams.MATCH_PARENT, 0, Gravity.TOP));
        addView(navbar, new LayoutParams(LayoutParams.MATCH_PARENT, px(GlassNavbar.HEIGHT_DP), Gravity.TOP));
        addView(toolbar, new LayoutParams(LayoutParams.MATCH_PARENT, px(GlassToolbar.HEIGHT_DP), Gravity.BOTTOM));
        addView(tabbar, new LayoutParams(LayoutParams.MATCH_PARENT, px(GlassTabbar.HEIGHT_DP), Gravity.BOTTOM));
        addView(searchBar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));
        addView(menu, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        for (View bar : List.of(fade, navbar, toolbar, tabbar)) {
            bar.setVisibility(GONE);
        }
        for (View bar : List.of(navbar, searchBar, toolbar, tabbar)) {
            // Otherwise TalkBack sees only the buttons and not the bar whose order is set below.
            bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        readPlacement();

        root.addView(this, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        webView.addOnLayoutChangeListener(pageListener);
        listenForInsets();
    }

    private void readPlacement() {
        // Not this view's own size, which the keyboard changes.
        Configuration window = activity.getResources().getConfiguration();
        isWide = TabPlacement.isTop(window.screenWidthDp, window.screenHeightDp);
        tabbar.setTop(isWide);
        LayoutParams params = (LayoutParams) tabbar.getLayoutParams();
        params.height = px(isWide ? GlassTabbar.TOP_HEIGHT_DP : GlassTabbar.HEIGHT_DP);
        params.gravity = isWide ? Gravity.TOP : Gravity.BOTTOM;
        tabbar.setLayoutParams(params);
        orderForScreenReader();
    }

    /** Has TalkBack read the top bar before the page and the bottom bar after it, as VoiceOver does. */
    private void orderForScreenReader() {
        navbar.setAccessibilityTraversalBefore(webView.getId());
        searchBar.setAccessibilityTraversalBefore(webView.getId());
        toolbar.setAccessibilityTraversalAfter(webView.getId());
        tabbar.setAccessibilityTraversalBefore(isWide ? webView.getId() : View.NO_ID);
        tabbar.setAccessibilityTraversalAfter(isWide ? View.NO_ID : webView.getId());
    }

    // --- What the bars need from their host ---

    Activity activity() {
        return activity;
    }

    ChromeTheme theme() {
        return theme;
    }

    GlassBackdrop backdrop() {
        return backdrop;
    }

    GlassMenu menu() {
        return menu;
    }

    GlassSearchBar searchBar() {
        return searchBar;
    }

    boolean isWide() {
        return isWide;
    }

    private boolean hasTabsAtTop() {
        return isWide && tabbarOptions != null;
    }

    /** Left end of the room for tabs at the top. */
    float topBarStart() {
        return navbar.buttonsStart();
    }

    /** Right end of the room for tabs at the top in a row of `width`; a hidden navbar has no size of its own. */
    float topBarEnd(float width) {
        return width - navbar.buttonsEnd();
    }

    /** Where the search field may begin in a row of `width`: beside tabs at the top if both fit. */
    float searchStart(int width) {
        return hasRoomForSearch(width) ? tabbar.topEnd(width) + dp(SEARCH_GAP_DP) : dp(GlassSearchBar.MARGIN_DP);
    }

    private boolean hasRoomForSearch(int width) {
        return hasTabsAtTop() && width - tabbar.topEnd(width) - dp(SEARCH_GAP_DP + GlassSearchBar.MARGIN_DP) >= dp(MIN_SEARCH_DP);
    }

    Insets systemInsets() {
        return systemInsets;
    }

    void emit(String event, JSObject data) {
        emitter.accept(event, data);
    }

    boolean isKeyboardOpen() {
        return isKeyboardOpen;
    }

    /** Whether the keyboard slides or follows the finger of a back gesture. */
    boolean isKeyboardMoving() {
        return isKeyboardMoving;
    }

    void focusPage() {
        webView.requestFocus();
    }

    float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    int px(float value) {
        return Math.round(dp(value));
    }

    // --- State from JavaScript ---

    void setNavbar(JSObject options) {
        navbarOptions = options.optBoolean("hidden", false) ? null : options;
        if (navbarOptions == null) {
            menu.dismiss();
        } else {
            navbar.render(navbarOptions);
        }
        showTopBar();
        placeBars();
    }

    /** Whether the search field stands where the navbar would be. */
    private boolean showsSearch() {
        return tabbarOptions != null && tabbar.isInSearch();
    }

    private boolean hasTopBar() {
        return navbarOptions != null || showsSearch() || hasTabsAtTop();
    }

    private EdgeStyle edgeStyle() {
        boolean hasNavbar = navbarOptions != null;
        return EdgeStyle.of(tabbarOptions != null, showsSearch(), hasNavbar && navbar.hasTitle(), hasNavbar && navbar.hasLeading());
    }

    private void showTopBar() {
        boolean isSearch = showsSearch();
        searchBar.setOpen(isSearch);
        navbar.setVisibility(navbarOptions == null || isSearch ? GONE : VISIBLE);
        navbar.setTitleCovered(hasTabsAtTop());
        if (tabbarOptions != null) {
            // Not while the bar leaves, or tabs that search had covered would flash up on the way.
            tabbar.setCovered(isWide && isSearch && !hasRoomForSearch(barRowWidth()));
        }
        // The buttons that came or went limit the room of tabs at the top.
        tabbar.requestLayout();
        fade.setVisibility(hasTopBar() ? VISIBLE : GONE);
        fade.setStyle(edgeStyle());
    }

    private int barRowWidth() {
        return root.getWidth() - systemInsets.left - systemInsets.right;
    }

    /** The user chose a tab. The field opens at once, before the page reports the new route. */
    void onTabChosen() {
        boolean isSearch = tabbar.isInSearch();
        if (!isSearch) {
            searchBar.clear();
        }
        showTopBar();
        if (isSearch) {
            searchBar.beginEditing();
        }
        onInsetsChanged.run();
    }

    void setToolbar(JSObject options) {
        boolean wasHidden = toolbarOptions == null;
        toolbarOptions = options.optBoolean("hidden", false) ? null : options;
        if (toolbarOptions != null) {
            toolbar.render(toolbarOptions);
            if (wasHidden) {
                toolbar.resetScroll(webView.getScrollY());
            }
        }
        toolbar.setVisibility(toolbarOptions == null ? GONE : VISIBLE);
        placeBars();
    }

    void setTabbar(JSObject options) {
        pageColor = ChromeTheme.parseCssColor(options.optString("contentBackground", null));
        backdrop.setPageColor(pageColor == null ? theme.background() : pageColor);
        boolean isHidden = options.optBoolean("hidden", false);
        if (isHidden) {
            tabbarOptions = null;
        } else {
            tabbarOptions = tabbar.render(options) ? options : null;
        }
        slide(tabbar, tabbarOptions != null);
        showTopBar();
        placeBars();
    }

    /** Lets a bar rise into view or sink below the screen. */
    private void slide(View bar, boolean show) {
        boolean isShowing = bar.getVisibility() == VISIBLE && !Boolean.TRUE.equals(bar.getTag());
        if (show == isShowing) {
            return;
        }
        bar.setTag(!show);
        bar.animate().cancel();
        if (show) {
            if (bar.getVisibility() != VISIBLE) {
                bar.setAlpha(0f);
                bar.setTranslationY(isAtTop(bar) ? -dp(48) : dp(48));
                bar.setVisibility(VISIBLE);
            }
            bar.animate().alpha(1f).translationY(0f).setDuration(SHOW_MS).withEndAction(null).start();
            return;
        }
        bar.animate().alpha(0f).translationY(isAtTop(bar) ? -dp(96) : dp(96)).setDuration(SHOW_MS).withEndAction(() -> bar.setVisibility(GONE)).start();
    }

    private boolean isAtTop(View bar) {
        return bar == tabbar && isWide;
    }

    /** Moves the tabs when the window became wide or narrow: turned, split or unfolded. */
    void refreshPlacement() {
        boolean wasWide = isWide;
        readPlacement();
        if (wasWide != isWide && navbarOptions != null) {
            navbar.render(navbarOptions);
        }
        showTopBar();
        placeBars();
        onInsetsChanged.run();
    }

    /** Applies the current colour scheme; the app calls it through its configuration change. */
    void refreshTheme() {
        ChromeTheme current = readTheme();
        if (current == theme) {
            return;
        }
        theme = current;
        if (pageColor == null) {
            backdrop.setPageColor(theme.background());
        }
        if (navbarOptions != null) {
            navbar.render(navbarOptions);
        }
        if (toolbarOptions != null) {
            toolbar.render(toolbarOptions);
        }
        if (tabbarOptions != null) {
            tabbar.render(tabbarOptions);
        }
        invalidate();
    }

    boolean hasOtherDensity() {
        return density != getResources().getConfiguration().densityDpi;
    }

    /** New bars in the current density with the content of these, which take their place. */
    GlassChrome rebuilt() {
        int place = root.indexOfChild(this);
        String query = searchBar.query();
        webView.removeOnLayoutChangeListener(pageListener);
        root.removeView(this);
        GlassChrome next = new GlassChrome(activity, root, webView, emitter, onInsetsChanged);
        root.removeView(next);
        root.addView(next, Math.min(place, root.getChildCount()), getLayoutParams());
        if (tabbarOptions != null) {
            next.setTabbar(tabbarOptions);
        }
        if (navbarOptions != null) {
            next.setNavbar(navbarOptions);
        }
        if (toolbarOptions != null) {
            next.setToolbar(toolbarOptions);
        }
        next.pageColor = pageColor;
        next.backdrop.setPageColor(backdrop.pageColor());
        if (!query.isEmpty()) {
            next.searchBar.setQuery(query);
        }
        return next;
    }

    private ChromeTheme readTheme() {
        int mode = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ChromeTheme.of(mode == Configuration.UI_MODE_NIGHT_YES);
    }

    // --- Layout and insets ---

    /** Height of the navbar inside the page, in px and without the status bar. */
    Rect additionalInsets() {
        return new Rect(0, hasTopBar() ? px(GlassNavbar.HEIGHT_DP) : 0, 0, 0);
    }

    /**
     * The strips of the WebView that lie under the bars, in CSS px. Measured against the
     * WebView's own frame, so they hold whether it fills the window or starts below the status bar.
     */
    Rect coveredByBars() {
        int[] page = new int[2];
        int[] own = new int[2];
        webView.getLocationInWindow(page);
        root.getLocationInWindow(own);
        int pageTop = page[1] - own[1] - Math.round(webView.getTranslationY());
        int pageBottom = pageTop + webView.getHeight();
        int top = hasTopBar() ? systemInsets.top + px(GlassNavbar.HEIGHT_DP) - pageTop : 0;
        int barHeight = tabbarOptions != null && !isWide ? GlassTabbar.HEIGHT_DP : toolbarOptions != null ? GlassToolbar.HEIGHT_DP + TOOLBAR_LIFT_DP : 0;
        int bottom = barHeight == 0 ? 0 : pageBottom - (root.getHeight() - bottomMargin() - px(barHeight));
        float density = getResources().getDisplayMetrics().density;
        return new Rect(0, Math.round(Math.max(0, top) / density), 0, Math.round(Math.max(0, bottom) / density));
    }

    boolean isTabbarAtBottom() {
        return tabbarOptions != null && !isWide;
    }

    private int bottomMargin() {
        int bar = systemInsets.bottom;
        int gap = bar > px(GESTURE_BAR_MAX_DP) ? px(GAP_ABOVE_BUTTONS_DP) : 0;
        return Math.max(bar + gap, px(MIN_BOTTOM_GAP_DP));
    }

    private void placeBars() {
        LayoutParams band = (LayoutParams) fade.getLayoutParams();
        band.height = systemInsets.top + px(EdgeFadeView.heightBelowStatusBar(edgeStyle()));
        fade.setLayoutParams(band);
        for (View bar : isWide ? List.of(navbar, searchBar, tabbar) : List.of(navbar, searchBar)) {
            LayoutParams top = (LayoutParams) bar.getLayoutParams();
            top.setMargins(systemInsets.left, systemInsets.top, systemInsets.right, 0);
            bar.setLayoutParams(top);
        }
        for (View bar : isWide ? List.of(toolbar) : List.of(toolbar, tabbar)) {
            LayoutParams bottom = (LayoutParams) bar.getLayoutParams();
            int lift = bar == toolbar ? px(TOOLBAR_LIFT_DP) : 0;
            bottom.setMargins(systemInsets.left, 0, systemInsets.right, bottomMargin() + lift);
            bar.setLayoutParams(bottom);
        }
    }

    private void listenForInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(this, (view, insets) -> {
            readSystemInsets(insets);
            setKeyboardOpen(insets.isVisible(WindowInsetsCompat.Type.ime()));
            return insets;
        });
        ViewCompat.setWindowInsetsAnimationCallback(this, new KeyboardMotion());
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(activity.getWindow().getDecorView());
        if (insets != null) {
            readSystemInsets(insets);
        }
    }

    private void readSystemInsets(WindowInsetsCompat insets) {
        Insets next = insets.getInsetsIgnoringVisibility(
            WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
        );
        if (next.equals(systemInsets)) {
            return;
        }
        systemInsets = next;
        placeBars();
        onInsetsChanged.run();
    }

    /**
     * Closed with the system's back gesture the keyboard leaves its focus behind. It counts as closed
     * from the first move of the finger on; hiding it or moving the focus then would end the gesture.
     */
    private void setKeyboardOpen(boolean open) {
        if (isKeyboardOpen && !open) {
            searchBar.leaveEditing();
        }
        isKeyboardOpen = open;
    }

    /** Knows when the keyboard has come to rest. */
    private final class KeyboardMotion extends WindowInsetsAnimationCompat.Callback {

        KeyboardMotion() {
            super(DISPATCH_MODE_CONTINUE_ON_SUBTREE);
        }

        @Override
        public void onPrepare(WindowInsetsAnimationCompat animation) {
            if (isKeyboard(animation)) {
                isKeyboardMoving = true;
            }
        }

        @Override
        public WindowInsetsCompat onProgress(WindowInsetsCompat insets, List<WindowInsetsAnimationCompat> running) {
            return insets;
        }

        @Override
        public void onEnd(WindowInsetsAnimationCompat animation) {
            if (!isKeyboard(animation)) {
                return;
            }
            isKeyboardMoving = false;
            if (!isKeyboardOpen) {
                searchBar.leaveEditing();
            }
        }

        private boolean isKeyboard(WindowInsetsAnimationCompat animation) {
            return (animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0;
        }
    }

    private void onPageLayout(View page, int l, int t, int r, int b, int oldL, int oldT, int oldR, int oldB) {
        if (l != oldL || t != oldT || r != oldR || b != oldB) {
            onInsetsChanged.run();
        }
    }

    private void onPageScroll() {
        if (toolbarOptions != null) {
            toolbar.onPageScroll(webView.getScrollY());
        }
        if (tabbarOptions != null) {
            tabbar.onPageScroll(webView.getScrollY());
        }
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        // An open menu keeps the place its button had before the screen turned or was split.
        post(menu::dismiss);
        if (width != oldWidth) {
            // Whether search fits beside the tabs depends on the width.
            post(this::showTopBar);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(backdrop);
        getViewTreeObserver().addOnScrollChangedListener(scrollListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(backdrop);
        getViewTreeObserver().removeOnScrollChangedListener(scrollListener);
        super.onDetachedFromWindow();
    }
}
