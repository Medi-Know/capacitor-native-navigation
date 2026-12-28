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

    private static final int FADE_BELOW_NAVBAR_DP = 24;
    private static final int MIN_BOTTOM_GAP_DP = 12;
    private static final int GAP_ABOVE_BUTTONS_DP = 8;
    /** Tallest gesture bar the floating bars may rest directly on; button bars get a gap. */
    private static final int GESTURE_BAR_MAX_DP = 32;
    private static final int GAP_ABOVE_KEYBOARD_DP = 8;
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
    private final GlassMenu menu;
    private ChromeTheme theme;
    private Integer pageColor;
    private JSObject navbarOptions;
    private JSObject toolbarOptions;
    private JSObject tabbarOptions;
    private Insets systemInsets = Insets.NONE;
    private int keyboardHeight = 0;
    private boolean isKeyboardMoving = false;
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
        menu = new GlassMenu(this);
        addView(fade, new LayoutParams(LayoutParams.MATCH_PARENT, 0, Gravity.TOP));
        addView(navbar, new LayoutParams(LayoutParams.MATCH_PARENT, px(GlassNavbar.HEIGHT_DP), Gravity.TOP));
        addView(toolbar, new LayoutParams(LayoutParams.MATCH_PARENT, px(GlassToolbar.HEIGHT_DP), Gravity.BOTTOM));
        addView(tabbar, new LayoutParams(LayoutParams.MATCH_PARENT, px(GlassTabbar.HEIGHT_DP), Gravity.BOTTOM));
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

    Insets systemInsets() {
        return systemInsets;
    }

    void emit(String event, JSObject data) {
        emitter.accept(event, data);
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
        int visibility = navbarOptions == null ? GONE : VISIBLE;
        navbar.setVisibility(visibility);
        fade.setVisibility(visibility);
        placeBars();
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
            bar.animate().alpha(1f).translationY(tabbarLift()).setDuration(SHOW_MS).withEndAction(null).start();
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
        return new Rect(0, navbarOptions == null ? 0 : px(GlassNavbar.HEIGHT_DP), 0, 0);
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
        int top = navbarOptions == null ? 0 : systemInsets.top + px(GlassNavbar.HEIGHT_DP) - pageTop;
        int barHeight = tabbarOptions != null ? GlassTabbar.HEIGHT_DP : toolbarOptions != null ? GlassToolbar.HEIGHT_DP : 0;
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
        band.height = systemInsets.top + px(GlassNavbar.HEIGHT_DP + FADE_BELOW_NAVBAR_DP);
        fade.setLayoutParams(band);
        LayoutParams top = (LayoutParams) navbar.getLayoutParams();
        top.setMargins(systemInsets.left, systemInsets.top, systemInsets.right, 0);
        navbar.setLayoutParams(top);
        for (View bar : List.of(toolbar, tabbar)) {
            LayoutParams bottom = (LayoutParams) bar.getLayoutParams();
            bottom.setMargins(systemInsets.left, 0, systemInsets.right, bottomMargin());
            bar.setLayoutParams(bottom);
        }
    }

    private void listenForInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(this, (view, insets) -> {
            readSystemInsets(insets);
            if (!isKeyboardMoving) {
                setKeyboardHeight(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            }
            return insets;
        });
        ViewCompat.setWindowInsetsAnimationCallback(
            this,
            new WindowInsetsAnimationCompat.Callback(WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                @Override
                public void onPrepare(WindowInsetsAnimationCompat animation) {
                    isKeyboardMoving |= (animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0;
                }

                @Override
                public WindowInsetsCompat onProgress(WindowInsetsCompat insets, List<WindowInsetsAnimationCompat> running) {
                    setKeyboardHeight(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
                    return insets;
                }

                @Override
                public void onEnd(WindowInsetsAnimationCompat animation) {
                    if ((animation.getTypeMask() & WindowInsetsCompat.Type.ime()) == 0) {
                        return;
                    }
                    isKeyboardMoving = false;
                    WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(GlassChrome.this);
                    if (insets != null) {
                        setKeyboardHeight(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
                    }
                }
            }
        );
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

    private void setKeyboardHeight(int height) {
        boolean wasOpen = keyboardHeight > 0;
        keyboardHeight = height;
        if (wasOpen && height == 0 && !isKeyboardMoving && tabbar.isEditing()) {
            // Closed with the system back gesture: the field goes back to rest.
            tabbar.endEditing();
        }
        if (isTabbarShown()) {
            tabbar.setTranslationY(tabbarLift());
        }
    }

    /** Only the search field rides on the keyboard; the tabs stay behind it, as on iOS. */
    private float tabbarLift() {
        if (!tabbar.isEditing() && keyboardHeight == 0) {
            return 0f;
        }
        return tabbar.isInSearch() ? -Math.max(0, keyboardHeight + px(GAP_ABOVE_KEYBOARD_DP) - bottomMargin()) : 0f;
    }

    private void onPageScroll() {
        if (toolbarOptions != null) {
            toolbar.onPageScroll(webView.getScrollY());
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
