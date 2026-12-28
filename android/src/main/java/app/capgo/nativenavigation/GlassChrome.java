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
    private boolean isKeyboardOpen = false;
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::onPageScroll;

    GlassChrome(Activity activity, ViewGroup root, View webView, BiConsumer<String, JSObject> emitter, Runnable onInsetsChanged) {
        super(activity);
        this.activity = activity;
        this.root = root;
        this.webView = webView;
        this.emitter = emitter;
        this.onInsetsChanged = onInsetsChanged;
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

        root.addView(this, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        webView.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (l != oldL || t != oldT || r != oldR || b != oldB) {
                onInsetsChanged.run();
            }
        });
        listenForInsets();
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

    Insets systemInsets() {
        return systemInsets;
    }

    void emit(String event, JSObject data) {
        emitter.accept(event, data);
    }

    boolean isKeyboardOpen() {
        return isKeyboardOpen;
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
        return navbarOptions != null || showsSearch();
    }

    /** Pages with a title have an edge under their navbar; on the others the page runs through. */
    private boolean hasBand() {
        return navbarOptions != null && !showsSearch() && navbar.hasTitle();
    }

    private void showTopBar() {
        boolean isSearch = showsSearch();
        searchBar.setOpen(isSearch);
        navbar.setVisibility(navbarOptions == null || isSearch ? GONE : VISIBLE);
        fade.setVisibility(hasTopBar() ? VISIBLE : GONE);
        fade.setBand(hasBand());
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
                bar.setTranslationY(dp(48));
                bar.setVisibility(VISIBLE);
            }
            bar.animate().alpha(1f).translationY(0f).setDuration(SHOW_MS).withEndAction(null).start();
            return;
        }
        bar.animate().alpha(0f).translationY(dp(96)).setDuration(SHOW_MS).withEndAction(() -> bar.setVisibility(GONE)).start();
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
        int barHeight = tabbarOptions != null ? GlassTabbar.HEIGHT_DP : toolbarOptions != null ? GlassToolbar.HEIGHT_DP + TOOLBAR_LIFT_DP : 0;
        int bottom = barHeight == 0 ? 0 : pageBottom - (root.getHeight() - bottomMargin() - px(barHeight));
        float density = getResources().getDisplayMetrics().density;
        return new Rect(0, Math.round(Math.max(0, top) / density), 0, Math.round(Math.max(0, bottom) / density));
    }

    boolean isTabbarShown() {
        return tabbarOptions != null;
    }

    private int bottomMargin() {
        int bar = systemInsets.bottom;
        int gap = bar > px(GESTURE_BAR_MAX_DP) ? px(GAP_ABOVE_BUTTONS_DP) : 0;
        return Math.max(bar + gap, px(MIN_BOTTOM_GAP_DP));
    }

    private void placeBars() {
        LayoutParams band = (LayoutParams) fade.getLayoutParams();
        band.height = systemInsets.top + (hasBand() ? px(GlassNavbar.HEIGHT_DP) : 0);
        fade.setLayoutParams(band);
        for (View bar : List.of(navbar, searchBar)) {
            LayoutParams top = (LayoutParams) bar.getLayoutParams();
            top.setMargins(systemInsets.left, systemInsets.top, systemInsets.right, 0);
            bar.setLayoutParams(top);
        }
        for (View bar : List.of(toolbar, tabbar)) {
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

    /** Closed with the system's back gesture the keyboard leaves its focus behind. */
    private void setKeyboardOpen(boolean open) {
        if (isKeyboardOpen && !open) {
            searchBar.endEditing();
        }
        isKeyboardOpen = open;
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
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            // A WebView before 140 may have dropped its safe area while the window was away.
            webView.requestApplyInsets();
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
