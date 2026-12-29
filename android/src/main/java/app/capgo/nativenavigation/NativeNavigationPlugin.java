package app.capgo.nativenavigation;

import android.app.Activity;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.webkit.WebView;
import android.widget.TextView;
import androidx.annotation.RequiresApi;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.Toolbar;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

@CapacitorPlugin(name = "NativeNavigation")
public class NativeNavigationPlugin extends Plugin {

    private static final int DEFAULT_NAVBAR_DP = 56;
    private static final int DEFAULT_TABBAR_DP = 64;
    private static final int DEFAULT_TRANSITION_MS = 350;
    private static final int MENU_ITEM_BASE = 10_000;
    private static final int DEFAULT_TABBAR_BACKGROUND_COLOR = Color.WHITE;

    private final NativeNavigation implementation = new NativeNavigation();
    private FrameLayout navbarContainer;
    private FrameLayout tabbarContainer;
    private View tabbarBackdrop;
    private Toolbar toolbar;
    private NativeTabbarLayout tabbar;
    private GlassBackdropView navbarGlassBackdrop;
    private View navbarGlassSurface;
    private GlassBackdropView tabbarGlassBackdrop;
    private View tabbarGlassSurface;
    private GlassChrome glassChrome;
    private PageTransition pageTransition;
    private final ComponentCallbacks2 memoryCallbacks = new ComponentCallbacks2() {
        @Override
        public void onTrimMemory(int level) {
            // Leaving the app for a moment is no shortage; being in the background for long is.
            if (level != TRIM_MEMORY_UI_HIDDEN && pageTransition != null) {
                pageTransition.trimMemory();
            }
        }

        @Override
        public void onLowMemory() {
            onTrimMemory(TRIM_MEMORY_COMPLETE);
        }

        @Override
        public void onConfigurationChanged(Configuration newConfig) {}
    };
    private ImageView transitionSnapshot;
    private boolean enabled = true;
    private boolean navbarVisible = false;
    private boolean tabbarVisible = false;
    private String contentInsetMode = "css";
    private GlassOptions defaultGlassOptions = GlassOptions.defaults();
    private GlassOptions navbarGlassOptions = GlassOptions.defaults();
    private GlassOptions tabbarGlassOptions = GlassOptions.defaults();
    private JSObject navbarGlassConfig;
    private JSObject tabbarGlassConfig;
    private int defaultTransitionMs = DEFAULT_TRANSITION_MS;
    private int activeTransitionMs = DEFAULT_TRANSITION_MS;
    private int tintColor = Color.rgb(0, 122, 255);
    private int inactiveTintColor = Color.rgb(120, 126, 137);
    private int navbarBackgroundColor = Color.argb(225, 255, 255, 255);
    private int tabbarBackgroundColor = Color.argb(235, 255, 255, 255);
    private int badgeBackgroundColor = Color.rgb(255, 59, 48);
    private int badgeTextColor = Color.WHITE;
    private TabbarStyle tabbarStyle = TabbarStyle.defaults(Color.rgb(0, 122, 255));
    private String activeTransitionId;
    private String activeTransitionDirection = "forward";
    private RectF activeZoomSourceFrame;
    private float activeZoomCornerRadius = 0f;
    private Drawable activeTransitionRootBackground;
    private boolean activeTransitionRootBackgroundCaptured = false;
    private final Map<Integer, String> menuActionIds = new HashMap<>();
    private final Map<Integer, String> menuActionTitles = new HashMap<>();
    private final Map<Integer, String> menuActionPlacements = new HashMap<>();
    private final List<NativeTabItem> tabItems = new ArrayList<>();
    private int selectedTabIndex = 0;

    @Override
    public void load() {
        Activity activity = getActivity();
        if (activity != null) {
            activity.runOnUiThread(this::enableEdgeToEdge);
        }
        // Read from capacitor.config, so the very first bar already has its look.
        JSONObject glass = getConfig().getObject("glass");
        if (glass != null) {
            defaultGlassOptions = GlassOptions.from(toJsObject(glass), defaultGlassOptions);
        }
    }

    @Override
    protected void handleOnConfigurationChanged(Configuration newConfig) {
        super.handleOnConfigurationChanged(newConfig);
        if (glassChrome == null) {
            return;
        }
        if (glassChrome.hasOtherDensity()) {
            glassChrome = glassChrome.rebuilt();
            updateInsetsAndNotify();
        } else {
            glassChrome.refreshTheme();
            glassChrome.refreshPlacement();
        }
    }

    @Override
    protected void handleOnDestroy() {
        getContext().getApplicationContext().unregisterComponentCallbacks(memoryCallbacks);
        super.handleOnDestroy();
    }

    /** Whether the bars are drawn by {@link GlassChrome}; curved bars stay with the plain path. */
    private boolean usesGlassChrome() {
        return defaultGlassOptions.isLiquidGlass();
    }

    private GlassChrome glassChrome() {
        if (glassChrome == null) {
            glassChrome = new GlassChrome(
                getActivity(),
                contentRoot(),
                getBridge().getWebView(),
                this::notifyListeners,
                this::updateInsetsAndNotify
            );
        }
        glassChrome.refreshTheme();
        return glassChrome;
    }

    private static JSObject toJsObject(JSONObject raw) {
        try {
            return JSObject.fromJSONObject(raw);
        } catch (JSONException error) {
            return new JSObject();
        }
    }

    /** Hands a bar's state to the glass chrome and resolves the call with the new insets. */
    private void showInGlassChrome(PluginCall call, Consumer<JSObject> show) {
        JSObject options = call.getData();
        if (!enabled) {
            options.put("hidden", true);
        }
        show.accept(options);
        updateInsetsAndNotify();
        call.resolve(insetsResult());
    }

    @PluginMethod
    public void configure(PluginCall call) {
        runOnUiThread(() -> {
            enabled = call.getBoolean("enabled", true);
            contentInsetMode = call.getString("contentInsetMode", contentInsetMode);
            defaultGlassOptions = GlassOptions.from(call.getObject("glass", null), defaultGlassOptions);
            navbarGlassOptions = GlassOptions.from(navbarGlassConfig, defaultGlassOptions);
            tabbarGlassOptions = GlassOptions.from(tabbarGlassConfig, defaultGlassOptions);
            Double duration = call.getDouble("animationDuration");
            if (duration != null) {
                defaultTransitionMs = Math.max(0, duration.intValue());
            }
            if (!enabled) {
                navbarVisible = false;
                tabbarVisible = false;
                if (navbarContainer != null) {
                    navbarContainer.setVisibility(View.GONE);
                }
                if (tabbar != null) {
                    tabbar.setVisibility(View.GONE);
                }
                if (tabbarContainer != null) {
                    tabbarContainer.setVisibility(View.GONE);
                }
                if (tabbarBackdrop != null) {
                    tabbarBackdrop.setVisibility(View.GONE);
                }
            }
            if (!enabled && glassChrome != null) {
                JSObject hidden = new JSObject().put("hidden", true);
                glassChrome.setNavbar(hidden);
                glassChrome.setTabbar(hidden);
                glassChrome.setToolbar(hidden);
            }
            if (enabled) {
                reapplyVisibleChromeBackgrounds();
            }
            updateInsetsAndNotify();
            call.resolve(insetsResult());
        });
    }

    @PluginMethod
    public void setNavbar(PluginCall call) {
        runOnUiThread(() -> {
            if (usesGlassChrome()) {
                showInGlassChrome(call, glassChrome()::setNavbar);
                return;
            }
            if (!enabled) {
                navbarVisible = false;
                updateInsetsAndNotify();
                call.resolve(insetsResult());
                return;
            }

            boolean hidden = call.getBoolean("hidden", false);
            navbarVisible = !hidden;
            if (hidden) {
                if (navbarContainer != null) {
                    navbarContainer.setVisibility(View.GONE);
                }
                updateInsetsAndNotify();
                call.resolve(insetsResult());
                return;
            }

            Toolbar nativeToolbar = ensureToolbar();
            nativeToolbar.setTitle(call.getString("title", ""));
            nativeToolbar.setSubtitle(call.getString("subtitle", null));
            nativeToolbar.getMenu().clear();
            menuActionIds.clear();
            menuActionTitles.clear();
            menuActionPlacements.clear();

            JSObject backButton = call.getObject("backButton", null);
            if (backButton != null && Boolean.TRUE.equals(backButton.getBool("visible"))) {
                nativeToolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
                nativeToolbar.setNavigationContentDescription(backButton.getString("title", "Back"));
                nativeToolbar.setNavigationOnClickListener((v) -> notifyListeners("navbarBack", new JSObject().put("source", "navbar")));
            } else {
                nativeToolbar.setNavigationIcon(null);
                nativeToolbar.setNavigationOnClickListener(null);
                addToolbarItems(nativeToolbar, call.getArray("leftItems", new JSArray()), "left");
            }

            addToolbarItems(nativeToolbar, call.getArray("rightItems", new JSArray()), "right");
            JSObject colors = call.getObject("colors", new JSObject());
            navbarGlassConfig = call.getObject("glass", null);
            navbarGlassOptions = GlassOptions.from(navbarGlassConfig, defaultGlassOptions);
            applyToolbarColors(nativeToolbar, colors);
            navbarContainer.setVisibility(View.VISIBLE);
            layoutChrome();
            updateInsetsAndNotify();
            call.resolve(insetsResult());
        });
    }

    @PluginMethod
    public void setTabbar(PluginCall call) {
        runOnUiThread(() -> {
            if (usesGlassChrome()) {
                showInGlassChrome(call, glassChrome()::setTabbar);
                return;
            }
            if (!enabled) {
                tabbarVisible = false;
                updateInsetsAndNotify();
                call.resolve(insetsResult());
                return;
            }

            boolean hidden = call.getBoolean("hidden", false);
            tabbarVisible = !hidden;
            if (hidden) {
                if (tabbar != null) {
                    tabbar.setVisibility(View.GONE);
                }
                if (tabbarContainer != null) {
                    tabbarContainer.setVisibility(View.GONE);
                }
                if (tabbarBackdrop != null) {
                    tabbarBackdrop.setVisibility(View.GONE);
                }
                updateInsetsAndNotify();
                call.resolve(insetsResult());
                return;
            }

            NativeTabbarLayout nativeTabbar = ensureTabbar();
            nativeTabbar.removeAllViews();
            tabItems.clear();
            selectedTabIndex = -1;

            boolean labels = call.getBoolean("labels", true);
            boolean icons = call.getBoolean("icons", true);
            String labelVisibilityMode = call.getString("labelVisibilityMode", labels ? "labeled" : "unlabeled");
            JSONArray tabs = call.getArray("tabs", new JSArray());
            String selectedId = call.getString("selectedId", null);
            JSObject colors = call.getObject("colors", new JSObject());
            tabbarGlassConfig = call.getObject("glass", null);
            tabbarGlassOptions = GlassOptions.from(tabbarGlassConfig, defaultGlassOptions);
            badgeBackgroundColor = colorOption(call, colors, "badgeBackgroundColor", "badgeBackground", Color.rgb(255, 59, 48));
            badgeTextColor = colorOption(call, colors, "badgeTextColor", "badgeText", Color.WHITE);

            for (int sourceIndex = 0; sourceIndex < tabs.length(); sourceIndex++) {
                JSONObject tab = tabs.optJSONObject(sourceIndex);
                if (tab == null) {
                    continue;
                }
                String id = tab.optString("id", "tab-" + sourceIndex);
                boolean isHidden = tab.optBoolean("hidden", false);
                if (isHidden && !id.equals(selectedId)) {
                    continue;
                }

                String title = tab.optString("title", "");
                Drawable icon = icons ? iconFrom(tab.optJSONObject("icon")) : new ColorDrawable(Color.TRANSPARENT);
                Drawable selectedIcon = icons ? iconFrom(tab.optJSONObject("selectedIcon")) : null;
                String badge = tab.has("badge") ? String.valueOf(tab.opt("badge")) : null;
                String role = tab.optString("role", "normal");
                boolean detachedTrailing = "search".equalsIgnoreCase(role) || "prominent".equalsIgnoreCase(role);
                tabItems.add(
                    new NativeTabItem(id, title, icon, selectedIcon, badge, tab.optBoolean("enabled", true), detachedTrailing, sourceIndex)
                );
            }

            applyTabbarColors(call, colors);
            tabbarStyle = makeTabbarStyle(call.getObject("style", new JSObject()));

            // Keep at most one detached trailing action for floating bars.
            // Curve bars ignore role so tab order / center selection stay stable.
            if (!tabbarStyle.isCurve()) {
                NativeTabItem trailingItem = null;
                for (int index = tabItems.size() - 1; index >= 0; index--) {
                    if (tabItems.get(index).detachedTrailing) {
                        trailingItem = tabItems.remove(index);
                        break;
                    }
                }
                if (trailingItem != null) {
                    tabItems.removeIf((item) -> item.detachedTrailing);
                    tabItems.add(trailingItem);
                }
            }
            for (int index = 0; index < tabItems.size(); index++) {
                if (tabItems.get(index).id.equals(selectedId)) {
                    selectedTabIndex = index;
                    break;
                }
            }

            if (tabItems.isEmpty()) {
                tabbarVisible = false;
                if (tabbarContainer != null) {
                    tabbarContainer.setVisibility(View.GONE);
                }
                nativeTabbar.setVisibility(View.GONE);
                layoutChrome();
                updateInsetsAndNotify();
                call.resolve(insetsResult());
                return;
            }

            if (selectedTabIndex < 0 || selectedTabIndex >= tabItems.size()) {
                selectedTabIndex = 0;
            }

            applyTabbarBackground(centerTabIndex());
            renderTabbarItems(labelVisibilityMode, icons);
            if (tabbarContainer != null) {
                tabbarContainer.setVisibility(View.VISIBLE);
            }
            if (tabbarBackdrop != null) {
                tabbarBackdrop.setVisibility(View.VISIBLE);
            }
            nativeTabbar.setVisibility(View.VISIBLE);
            layoutChrome();
            updateInsetsAndNotify();
            call.resolve(insetsResult());
        });
    }

    /** The article toolbar exists only as glass, so it needs no plain counterpart. */
    @PluginMethod
    public void setToolbar(PluginCall call) {
        runOnUiThread(() -> showInGlassChrome(call, glassChrome()::setToolbar));
    }

    /**
     * Nothing to uncover on Android: the WebView stays where it is when the tab changes and keeps
     * showing the old page until the new one is painted.
     */
    @PluginMethod
    public void finishTabTransition(PluginCall call) {
        call.resolve();
    }

    @PluginMethod
    public void beginTransition(PluginCall call) {
        runOnUiThread(() -> {
            View webView = getBridge().getWebView();
            FrameLayout root = contentRoot();
            if (webView == null || root == null || webView.getWidth() <= 0 || webView.getHeight() <= 0) {
                call.reject("WebView unavailable");
                return;
            }

            activeTransitionId = call.getString("id", "transition-" + System.currentTimeMillis());
            activeTransitionDirection = call.getString("direction", "forward");
            Double duration = call.getDouble("duration");
            activeTransitionMs = duration == null ? defaultTransitionMs : Math.max(0, duration.intValue());
            RectF zoomSourceRect = "zoom".equals(activeTransitionDirection) ? transitionRect(call.getObject("sourceRect", null)) : null;
            activeZoomSourceFrame = zoomSourceRect == null ? null : rootFrame(zoomSourceRect, webView);
            Double cornerRadius = call.getDouble("cornerRadius");
            activeZoomCornerRadius = cornerRadius == null ? 0f : cornerRadius.floatValue();

            if (transitionSnapshot != null) {
                root.removeView(transitionSnapshot);
                transitionSnapshot = null;
                restoreTransitionRootBackground();
            }

            if (zoomSourceRect == null) {
                if (!pageTransition().begin(activeTransitionDirection)) {
                    call.reject("WebView unavailable");
                    return;
                }
                JSObject started = transitionEvent(activeTransitionId, activeTransitionDirection, activeTransitionMs);
                notifyListeners("transitionStart", started);
                call.resolve(started);
                return;
            }

            int transitionSurface = transitionSurfaceColor(webView);
            prepareTransitionRootBackground(root, transitionSurface);
            Bitmap bitmap = Bitmap.createBitmap(webView.getWidth(), webView.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.translate(-webView.getScrollX(), -webView.getScrollY());
            webView.draw(canvas);
            Rect crop = bitmapCropRect(zoomSourceRect, bitmap);
            bitmap = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height());
            transitionSnapshot = new ImageView(getContext());
            transitionSnapshot.setImageBitmap(bitmap);
            transitionSnapshot.setBackgroundColor(transitionSurface);
            transitionSnapshot.setScaleType(ImageView.ScaleType.FIT_XY);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                Math.round(activeZoomSourceFrame.width()),
                Math.round(activeZoomSourceFrame.height())
            );
            params.leftMargin = Math.round(activeZoomSourceFrame.left);
            params.topMargin = Math.round(activeZoomSourceFrame.top);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && activeZoomCornerRadius > 0) {
                transitionSnapshot.setClipToOutline(true);
                transitionSnapshot.setOutlineProvider(roundRectOutlineProvider(activeZoomCornerRadius));
            }
            root.addView(transitionSnapshot, params);
            webView.setAlpha(0.01f);
            bringChromeToFront();

            JSObject event = transitionEvent(activeTransitionId, activeTransitionDirection, activeTransitionMs);
            notifyListeners("transitionStart", event);
            call.resolve(event);
        });
    }

    @PluginMethod
    public void finishTransition(PluginCall call) {
        runOnUiThread(() -> {
            View webView = getBridge().getWebView();
            if (webView == null) {
                call.reject("WebView unavailable");
                return;
            }

            String transitionId = call.getString(
                "id",
                activeTransitionId == null ? "transition-" + System.currentTimeMillis() : activeTransitionId
            );
            String direction = call.getString("direction", activeTransitionDirection);
            Double duration = call.getDouble("duration");
            int durationMs = duration == null ? activeTransitionMs : Math.max(0, duration.intValue());
            if ("zoom".equals(direction)) {
                RectF sourceRect = transitionRect(call.getObject("sourceRect", null));
                RectF targetRect = transitionRect(call.getObject("targetRect", null));
                Double cornerRadius = call.getDouble("cornerRadius");
                finishZoomTransition(
                    webView,
                    transitionSnapshot,
                    transitionId,
                    durationMs,
                    sourceRect == null ? null : rootFrame(sourceRect, webView),
                    targetRect == null ? null : rootFrame(targetRect, webView),
                    cornerRadius == null ? activeZoomCornerRadius : cornerRadius.floatValue(),
                    call
                );
                return;
            }
            JSObject event = transitionEvent(transitionId, direction, durationMs);
            pageTransition().finish(direction, durationMs, () -> {
                activeTransitionId = null;
                notifyListeners("transitionEnd", event);
                call.resolve(event);
            });
        });
    }

    /**
     * Shows the previous page under a back gesture. For the app, which owns the back callback; all
     * four calls belong on the main thread.
     *
     * @return False if there is no picture of the previous page; the gesture then shows nothing.
     */
    public boolean startBackGesture() {
        return pageTransition().startBackGesture();
    }

    /** Moves the current page `share` (0 to 1) of the width to the right. */
    public void moveBackGesture(float share) {
        pageTransition().backGesture().move(share);
    }

    /** Slides the current page back into place. */
    public void cancelBackGesture() {
        pageTransition().backGesture().cancel();
    }

    /** Slides the current page out; JavaScript goes back with a transition meanwhile. */
    public void commitBackGesture() {
        pageTransition().backGesture().commit();
    }

    private PageTransition pageTransition() {
        if (pageTransition == null) {
            WebView webView = getBridge().getWebView();
            pageTransition = new PageTransition(webView, () -> transitionSurfaceColor(webView));
            getContext().getApplicationContext().registerComponentCallbacks(memoryCallbacks);
        }
        return pageTransition;
    }

    @PluginMethod
    public void getPluginVersion(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("version", implementation.getPluginVersion());
        call.resolve(ret);
    }

    private void finishZoomTransition(
        View webView,
        View snapshot,
        String transitionId,
        int durationMs,
        RectF sourceFrame,
        RectF targetFrame,
        float cornerRadius,
        PluginCall call
    ) {
        RectF startFrame = sourceFrame == null ? activeZoomSourceFrame : sourceFrame;
        if (startFrame == null) {
            startFrame = new RectF(webView.getLeft(), webView.getTop(), webView.getRight(), webView.getBottom());
        }
        JSObject event = transitionEvent(transitionId, "zoom", durationMs);
        Runnable finish = () -> {
            FrameLayout root = contentRoot();
            if (root != null && transitionSnapshot != null) {
                root.removeView(transitionSnapshot);
            }
            restoreTransitionRootBackground();
            transitionSnapshot = null;
            activeTransitionId = null;
            activeZoomSourceFrame = null;
            webView.setTranslationX(0);
            webView.setTranslationY(0);
            webView.setScaleX(1f);
            webView.setScaleY(1f);
            webView.setAlpha(1f);
            notifyListeners("transitionEnd", event);
            call.resolve(event);
        };

        if (durationMs == 0) {
            finish.run();
            return;
        }

        if (targetFrame != null && snapshot != null) {
            webView.setAlpha(0.01f);
            snapshot.setX(startFrame.left);
            snapshot.setY(startFrame.top);
            snapshot.setPivotX(0f);
            snapshot.setPivotY(0f);
            float scaleX = targetFrame.width() / Math.max(startFrame.width(), 1f);
            float scaleY = targetFrame.height() / Math.max(startFrame.height(), 1f);
            webView.animate().alpha(1f).setDuration(durationMs).start();
            snapshot
                .animate()
                .x(targetFrame.left)
                .y(targetFrame.top)
                .scaleX(scaleX)
                .scaleY(scaleY)
                .alpha(0f)
                .setDuration(durationMs)
                .withEndAction(finish)
                .start();
            return;
        }

        float fullWidth = Math.max(webView.getWidth(), 1f);
        float fullHeight = Math.max(webView.getHeight(), 1f);
        float fullCenterX = webView.getLeft() + fullWidth / 2f;
        float fullCenterY = webView.getTop() + fullHeight / 2f;
        webView.setPivotX(fullWidth / 2f);
        webView.setPivotY(fullHeight / 2f);
        webView.setTranslationX(startFrame.centerX() - fullCenterX);
        webView.setTranslationY(startFrame.centerY() - fullCenterY);
        webView.setScaleX(Math.max(startFrame.width() / fullWidth, 0.01f));
        webView.setScaleY(Math.max(startFrame.height() / fullHeight, 0.01f));
        webView.setAlpha(1f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && cornerRadius > 0) {
            webView.setClipToOutline(true);
            webView.setOutlineProvider(roundRectOutlineProvider(cornerRadius));
        }

        if (snapshot != null) {
            snapshot.setX(startFrame.left);
            snapshot.setY(startFrame.top);
            snapshot.setPivotX(0f);
            snapshot.setPivotY(0f);
            snapshot
                .animate()
                .x(webView.getLeft())
                .y(webView.getTop())
                .scaleX(fullWidth / Math.max(startFrame.width(), 1f))
                .scaleY(fullHeight / Math.max(startFrame.height(), 1f))
                .alpha(0f)
                .setDuration(durationMs)
                .start();
        }

        webView
            .animate()
            .translationX(0)
            .translationY(0)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(durationMs)
            .withEndAction(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    webView.setClipToOutline(false);
                    webView.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
                }
                finish.run();
            })
            .start();
    }

    private void addToolbarItems(Toolbar nativeToolbar, JSONArray rawItems, String placement) {
        for (int index = 0; index < rawItems.length(); index++) {
            JSONObject rawItem = rawItems.optJSONObject(index);
            if (rawItem == null) {
                continue;
            }
            int itemId = MENU_ITEM_BASE + menuActionIds.size();
            String id = rawItem.optString("id", "item-" + itemId);
            String title = rawItem.optString("title", "");
            MenuItem item = nativeToolbar.getMenu().add(Menu.NONE, itemId, index, title);
            item.setEnabled(rawItem.optBoolean("enabled", true));
            Drawable icon = iconFrom(rawItem.optJSONObject("icon"));
            if (icon != null) {
                item.setIcon(icon);
            }
            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            menuActionIds.put(itemId, id);
            menuActionTitles.put(itemId, title);
            menuActionPlacements.put(itemId, placement);
        }
    }

    private RectF transitionRect(JSObject object) {
        if (object == null) {
            return null;
        }
        double width = object.optDouble("width", 0);
        double height = object.optDouble("height", 0);
        if (width <= 0 || height <= 0) {
            return null;
        }
        float x = dp(object.optDouble("x", 0));
        float y = dp(object.optDouble("y", 0));
        return new RectF(x, y, x + dp(width), y + dp(height));
    }

    private RectF rootFrame(RectF viewportRect, View webView) {
        return new RectF(
            webView.getLeft() + viewportRect.left,
            webView.getTop() + viewportRect.top,
            webView.getLeft() + viewportRect.right,
            webView.getTop() + viewportRect.bottom
        );
    }

    private Rect bitmapCropRect(RectF viewportRect, Bitmap bitmap) {
        int left = Math.max(0, Math.min(bitmap.getWidth() - 1, Math.round(viewportRect.left)));
        int top = Math.max(0, Math.min(bitmap.getHeight() - 1, Math.round(viewportRect.top)));
        int right = Math.max(left + 1, Math.min(bitmap.getWidth(), Math.round(viewportRect.right)));
        int bottom = Math.max(top + 1, Math.min(bitmap.getHeight(), Math.round(viewportRect.bottom)));
        return new Rect(left, top, right, bottom);
    }

    private ViewOutlineProvider roundRectOutlineProvider(float radius) {
        return new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        };
    }

    private Toolbar ensureToolbar() {
        if (toolbar != null) {
            return toolbar;
        }
        FrameLayout root = contentRoot();
        navbarContainer = new FrameLayout(getContext());
        navbarContainer.setElevation(dp(8));
        toolbar = new Toolbar(getContext());
        toolbar.setPopupTheme(androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light);
        navbarGlassBackdrop = new GlassBackdropView(getContext());
        navbarGlassSurface = new View(getContext());
        navbarGlassBackdrop.setVisibility(View.GONE);
        navbarGlassSurface.setVisibility(View.GONE);

        toolbar.setOnMenuItemClickListener((item) -> {
            int itemId = item.getItemId();
            JSObject event = new JSObject();
            event.put("id", menuActionIds.get(itemId));
            event.put("title", menuActionTitles.get(itemId));
            event.put("placement", menuActionPlacements.get(itemId));
            notifyListeners("navbarItemTap", event);
            return true;
        });

        navbarContainer.addView(navbarGlassBackdrop);
        navbarContainer.addView(navbarGlassSurface);
        navbarContainer.addView(toolbar);
        if (root != null) {
            root.addView(navbarContainer);
        } else {
            getActivity().addContentView(
                navbarContainer,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(DEFAULT_NAVBAR_DP))
            );
        }
        return toolbar;
    }

    private NativeTabbarLayout ensureTabbar() {
        if (tabbar != null) {
            return tabbar;
        }
        FrameLayout root = contentRoot();
        tabbarBackdrop = new View(getContext());
        tabbarBackdrop.setBackgroundColor(resolvedTabbarSurfaceColor());
        tabbarContainer = new FrameLayout(getContext());
        tabbarContainer.setClipChildren(false);
        tabbarContainer.setClipToPadding(false);
        tabbarContainer.setElevation(dp(12));

        tabbarGlassBackdrop = new GlassBackdropView(getContext());
        tabbarGlassSurface = new View(getContext());
        tabbarGlassBackdrop.setVisibility(View.GONE);
        tabbarGlassSurface.setVisibility(View.GONE);

        tabbar = new NativeTabbarLayout(getContext());
        tabbar.setClipChildren(false);
        tabbar.setClipToPadding(false);
        tabbar.setBackgroundColor(Color.TRANSPARENT);
        tabbarContainer.addView(tabbarGlassBackdrop);
        tabbarContainer.addView(tabbarGlassSurface);
        tabbarContainer.addView(
            tabbar,
            new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        );
        if (root != null) {
            root.addView(tabbarBackdrop);
            root.addView(tabbarContainer);
        } else {
            getActivity().addContentView(
                tabbarBackdrop,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM)
            );
            getActivity().addContentView(
                tabbarContainer,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(DEFAULT_TABBAR_DP))
            );
        }
        return tabbar;
    }

    private void renderTabbarItems(String labelVisibilityMode, boolean icons) {
        if (tabbar == null) {
            return;
        }
        tabbar.removeAllViews();
        int centerIndex = centerTabIndex();
        applyTabbarBackground(centerIndex);
        for (int index = 0; index < tabItems.size(); index++) {
            final int itemIndex = index;
            NativeTabItem item = tabItems.get(index);
            boolean selected = itemIndex == selectedTabIndex;
            boolean detachedTrailing = item.detachedTrailing && !tabbarStyle.isCurve();
            boolean showLabel = detachedTrailing
                ? !icons && shouldShowTabLabel(labelVisibilityMode, selected)
                : shouldShowTabLabel(labelVisibilityMode, selected);
            FrameLayout button = makeTabButton(item, selected, showLabel, icons, itemIndex == centerIndex);
            if (detachedTrailing) {
                button.setTag("detachedTrailing");
            }
            button.setSelected(selected);
            button.setEnabled(item.enabled);
            button.setAlpha(item.enabled ? 1f : 0.38f);
            button.setOnClickListener((view) -> {
                if (!item.enabled) {
                    return;
                }
                selectedTabIndex = itemIndex;
                renderTabbarItems(labelVisibilityMode, icons);
                JSObject event = new JSObject();
                event.put("id", item.id);
                event.put("index", item.sourceIndex);
                event.put("title", item.title);
                notifyListeners("tabSelect", event);
            });
            tabbar.addView(button, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private boolean shouldShowTabLabel(String mode, boolean selected) {
        if ("unlabeled".equals(mode)) {
            return false;
        }
        if ("selected".equals(mode)) {
            return selected;
        }
        return true;
    }

    private FrameLayout makeTabButton(NativeTabItem item, boolean selected, boolean showLabel, boolean icons, boolean center) {
        FrameLayout button = new FrameLayout(getContext());
        button.setClipChildren(false);
        button.setClipToPadding(false);
        button.setForeground(selectableItemBackground());
        if (center) {
            GradientDrawable centerBackground = new GradientDrawable();
            centerBackground.setShape(GradientDrawable.OVAL);
            centerBackground.setColor(tabbarStyle.centerButtonColor);
            View centerFill = new View(getContext());
            centerFill.setBackground(centerBackground);
            int centerFillDiameter = dp(Math.max(tabbarStyle.centerButtonDiameter - 14, 44));
            button.addView(centerFill, new FrameLayout.LayoutParams(centerFillDiameter, centerFillDiameter, Gravity.CENTER));
        }

        if (!center && selected) {
            GradientDrawable selectedBackground = new GradientDrawable();
            selectedBackground.setShape(GradientDrawable.OVAL);
            selectedBackground.setColor(withAlpha(tintColor, 34));
            View selectedCircle = new View(getContext());
            selectedCircle.setBackground(selectedBackground);
            button.addView(selectedCircle, new FrameLayout.LayoutParams(dp(58), dp(58), Gravity.CENTER));
        }

        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(4), dp(4), dp(4), dp(4));
        button.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Drawable currentIcon = selected && item.selectedIcon != null ? item.selectedIcon : item.icon;
        boolean labelVisible = center ? showLabel && (currentIcon == null || !icons) : showLabel;
        int itemColor = center ? tabbarStyle.centerButtonIconColor : (selected ? tintColor : inactiveTintColor);
        if (icons && currentIcon != null) {
            Drawable icon = currentIcon.mutate();
            icon.setTint(itemColor);
            ImageView image = new ImageView(getContext());
            image.setImageDrawable(icon);
            image.setColorFilter(itemColor);
            int imageSize = center ? dp(32) : dp(24);
            LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(imageSize, imageSize);
            imageParams.bottomMargin = labelVisible ? dp(2) : 0;
            content.addView(image, imageParams);
        }

        if (labelVisible) {
            TextView label = new TextView(getContext());
            label.setText(item.title);
            label.setTextColor(itemColor);
            label.setTextSize(12);
            label.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            content.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18)));
        }

        if (item.badge != null && !item.badge.isEmpty() && !"0".equals(item.badge)) {
            TextView badge = new TextView(getContext());
            badge.setText(item.badge);
            badge.setTextColor(badgeTextColor);
            badge.setTextSize(11);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable badgeBackground = new GradientDrawable();
            badgeBackground.setColor(badgeBackgroundColor);
            badgeBackground.setCornerRadius(dp(9));
            badge.setBackground(badgeBackground);
            int badgeWidth = Math.max(dp(18), item.badge.length() * dp(7) + dp(10));
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                badgeWidth,
                dp(18),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
            );
            badgeParams.topMargin = center ? 0 : dp(4);
            badge.setTranslationX(center ? dp(18) : dp(16));
            button.addView(badge, badgeParams);
        }

        button.setContentDescription(item.title);
        return button;
    }

    private Drawable iconFrom(JSONObject descriptor) {
        ChromeIcons.Icon icon = ChromeIcons.from(getContext(), descriptor);
        return icon == null ? null : icon.drawable();
    }

    private static final class NativeTabItem {

        final String id;
        final String title;
        final Drawable icon;
        final Drawable selectedIcon;
        final String badge;
        final boolean enabled;
        final boolean detachedTrailing;
        final int sourceIndex;

        NativeTabItem(
            String id,
            String title,
            Drawable icon,
            Drawable selectedIcon,
            String badge,
            boolean enabled,
            boolean detachedTrailing,
            int sourceIndex
        ) {
            this.id = id;
            this.title = title;
            this.icon = icon;
            this.selectedIcon = selectedIcon;
            this.badge = badge;
            this.enabled = enabled;
            this.detachedTrailing = detachedTrailing;
            this.sourceIndex = sourceIndex;
        }
    }

    private static final class TabbarStyle {

        final String shape;
        final int height;
        final int horizontalMargin;
        final int maxWidth;
        final int bottomGap;
        final int cornerRadius;
        final String centerItemId;
        final int centerButtonDiameter;
        final int centerButtonLift;
        final int centerButtonColor;
        final int centerButtonIconColor;

        TabbarStyle(
            String shape,
            int height,
            int horizontalMargin,
            int maxWidth,
            int bottomGap,
            int cornerRadius,
            String centerItemId,
            int centerButtonDiameter,
            int centerButtonLift,
            int centerButtonColor,
            int centerButtonIconColor
        ) {
            this.shape = shape;
            this.height = height;
            this.horizontalMargin = horizontalMargin;
            this.maxWidth = maxWidth;
            this.bottomGap = bottomGap;
            this.cornerRadius = cornerRadius;
            this.centerItemId = centerItemId;
            this.centerButtonDiameter = centerButtonDiameter;
            this.centerButtonLift = centerButtonLift;
            this.centerButtonColor = centerButtonColor;
            this.centerButtonIconColor = centerButtonIconColor;
        }

        static TabbarStyle defaults(int tintColor) {
            return new TabbarStyle("floating", 64, 24, 430, 10, 32, null, 56, 28, tintColor, Color.WHITE);
        }

        boolean isCurve() {
            return "curve".equals(shape);
        }

        int barTop() {
            return isCurve() ? centerButtonLift : 0;
        }

        int totalHeight() {
            return height + barTop();
        }
    }

    private static final class NativeTabbarLayout extends FrameLayout {

        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private TabbarStyle style = TabbarStyle.defaults(Color.rgb(0, 122, 255));
        private int backgroundColor = DEFAULT_TABBAR_BACKGROUND_COLOR;
        private int centerIndex = -1;

        NativeTabbarLayout(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        void setTabbarStyle(TabbarStyle style, int backgroundColor, int centerIndex) {
            this.style = style;
            this.backgroundColor = backgroundColor;
            this.centerIndex = centerIndex;
            requestLayout();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            backgroundPaint.setColor(backgroundColor);
            canvas.drawPath(backgroundPath(getWidth(), getHeight()), backgroundPaint);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            if (hasCenterButton()) {
                int barHeight = dp(style.height);
                int barTop = dp(style.barTop());
                int centerGap = Math.min(dp(style.centerButtonDiameter + 4), Math.round(width * 0.34f));
                int leftWidth = Math.max(0, Math.round(width / 2f - centerGap / 2f));
                int rightX = Math.min(width, Math.round(width / 2f + centerGap / 2f));
                measureRange(0, centerIndex, leftWidth, barHeight);
                measureChildExact(getChildAt(centerIndex), dp(style.centerButtonDiameter), dp(style.centerButtonDiameter));
                measureRange(centerIndex + 1, getChildCount(), width - rightX, barHeight);
                setMeasuredDimension(width, Math.max(height, barTop + barHeight));
                return;
            }

            int trailingIndex = detachedTrailingIndex();
            if (trailingIndex >= 0) {
                int trailingDiameter = dp(style.height);
                int capsuleWidth = Math.max(0, width - trailingDiameter - dp(10));
                measureRange(0, trailingIndex, capsuleWidth, height);
                measureChildExact(getChildAt(trailingIndex), trailingDiameter, trailingDiameter);
                measureRange(trailingIndex + 1, getChildCount(), 0, height);
                setMeasuredDimension(width, height);
                return;
            }

            int count = Math.max(getChildCount(), 1);
            int childWidth = width / count;
            for (int index = 0; index < getChildCount(); index++) {
                measureChildExact(getChildAt(index), childWidth, height);
            }
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int height = bottom - top;
            if (hasCenterButton()) {
                int barTop = dp(style.barTop());
                int barHeight = dp(style.height);
                int buttonDiameter = dp(style.centerButtonDiameter);
                int centerGap = Math.min(dp(style.centerButtonDiameter + 4), Math.round(width * 0.34f));
                int leftWidth = Math.max(0, Math.round(width / 2f - centerGap / 2f));
                int rightX = Math.min(width, Math.round(width / 2f + centerGap / 2f));
                View center = getChildAt(centerIndex);
                int centerTop = Math.max(0, barTop - dp(style.centerButtonLift));
                center.layout((width - buttonDiameter) / 2, centerTop, (width + buttonDiameter) / 2, centerTop + buttonDiameter);
                layoutRange(0, centerIndex, 0, barTop, leftWidth, barHeight);
                layoutRange(centerIndex + 1, getChildCount(), rightX, barTop, width - rightX, barHeight);
                return;
            }

            int trailingIndex = detachedTrailingIndex();
            if (trailingIndex >= 0) {
                int trailingDiameter = dp(style.height);
                int capsuleWidth = Math.max(0, width - trailingDiameter - dp(10));
                View trailing = getChildAt(trailingIndex);
                int trailingTop = Math.max(0, (height - trailingDiameter) / 2);
                trailing.layout(width - trailingDiameter, trailingTop, width, trailingTop + trailingDiameter);
                layoutRange(0, trailingIndex, 0, 0, capsuleWidth, height);
                return;
            }

            layoutRange(0, getChildCount(), 0, 0, width, height);
        }

        private boolean hasCenterButton() {
            return style.isCurve() && centerIndex >= 0 && centerIndex < getChildCount();
        }

        private int detachedTrailingIndex() {
            if (style.isCurve()) {
                return -1;
            }
            for (int index = 0; index < getChildCount(); index++) {
                Object tag = getChildAt(index).getTag();
                if ("detachedTrailing".equals(tag)) {
                    return index;
                }
            }
            return -1;
        }

        private int capsuleWidth(int width) {
            int trailingIndex = detachedTrailingIndex();
            if (trailingIndex < 0) {
                return width;
            }
            return Math.max(0, width - dp(style.height) - dp(10));
        }

        private void measureRange(int start, int end, int width, int height) {
            int count = Math.max(0, end - start);
            if (count == 0) {
                return;
            }
            int childWidth = Math.max(0, width / count);
            for (int index = start; index < end; index++) {
                measureChildExact(getChildAt(index), childWidth, height);
            }
        }

        private void layoutRange(int start, int end, int left, int top, int width, int height) {
            int count = Math.max(0, end - start);
            if (count == 0) {
                return;
            }
            int childWidth = Math.max(0, width / count);
            for (int index = start; index < end; index++) {
                int childLeft = left + (index - start) * childWidth;
                getChildAt(index).layout(childLeft, top, childLeft + childWidth, top + height);
            }
        }

        private void measureChildExact(View child, int width, int height) {
            child.measure(
                MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, height), MeasureSpec.EXACTLY)
            );
        }

        private Path backgroundPath(int width, int height) {
            Path path = new Path();
            if (!style.isCurve()) {
                float radius = dp(style.cornerRadius);
                int capsuleWidth = capsuleWidth(width);
                path.addRoundRect(new RectF(0, 0, capsuleWidth, height), radius, radius, Path.Direction.CW);
                int trailingIndex = detachedTrailingIndex();
                if (trailingIndex >= 0) {
                    float diameter = dp(style.height);
                    float left = width - diameter;
                    float top = (height - diameter) / 2f;
                    path.addRoundRect(
                        new RectF(left, top, left + diameter, top + diameter),
                        diameter / 2f,
                        diameter / 2f,
                        Path.Direction.CW
                    );
                }
                return path;
            }
            float barTop = dp(style.barTop());
            float barHeight = dp(style.height);
            float cornerRadius = Math.min(dp(style.cornerRadius), barHeight / 2f);
            float centerX = width / 2f;
            float centerRadius = dp(style.centerButtonDiameter) / 2f;
            float centerTop = Math.max(0f, barTop - dp(style.centerButtonLift));
            float centerY = centerTop + centerRadius;
            float dyToBarTop = barTop - centerY;
            float shoulderWidth = (float) Math.sqrt(Math.max(0f, centerRadius * centerRadius - dyToBarTop * dyToBarTop));
            float leftShoulder = Math.max(cornerRadius, centerX - shoulderWidth);
            float rightShoulder = Math.min(width - cornerRadius, centerX + shoulderWidth);
            RectF barRect = new RectF(0, barTop, width, barTop + barHeight);
            RectF centerRect = new RectF(centerX - centerRadius, centerY - centerRadius, centerX + centerRadius, centerY + centerRadius);
            float startAngle = (float) Math.toDegrees(Math.atan2(dyToBarTop, -shoulderWidth));
            float endAngle = (float) Math.toDegrees(Math.atan2(dyToBarTop, shoulderWidth));
            float sweepAngle = endAngle - startAngle;
            if (sweepAngle <= 0f) {
                sweepAngle += 360f;
            }

            path.moveTo(barRect.left + cornerRadius, barRect.top);
            path.lineTo(leftShoulder, barRect.top);
            if (shoulderWidth > 0f) {
                path.arcTo(centerRect, startAngle, sweepAngle, false);
            }
            path.lineTo(barRect.right - cornerRadius, barRect.top);
            path.quadTo(barRect.right, barRect.top, barRect.right, barRect.top + cornerRadius);
            path.lineTo(barRect.right, barRect.bottom - cornerRadius);
            path.quadTo(barRect.right, barRect.bottom, barRect.right - cornerRadius, barRect.bottom);
            path.lineTo(barRect.left + cornerRadius, barRect.bottom);
            path.quadTo(barRect.left, barRect.bottom, barRect.left, barRect.bottom - cornerRadius);
            path.lineTo(barRect.left, barRect.top + cornerRadius);
            path.quadTo(barRect.left, barRect.top, barRect.left + cornerRadius, barRect.top);
            path.close();
            return path;
        }

        private int dp(int value) {
            return Math.round(value * getResources().getDisplayMetrics().density);
        }
    }

    private void applyToolbarColors(Toolbar nativeToolbar, JSObject colors) {
        boolean dynamic = Boolean.TRUE.equals(colors.getBool("dynamic"));
        int tintFallback = dynamic ? dynamicColor("system_accent1_600", tintColor) : tintColor;
        int backgroundFallback = dynamic
            ? withAlpha(dynamicColor(isNightMode() ? "system_neutral1_900" : "system_neutral1_50", Color.WHITE), 235)
            : Color.argb(225, 255, 255, 255);
        int foregroundFallback = dynamic
            ? dynamicColor(isNightMode() ? "system_neutral1_50" : "system_neutral1_900", Color.rgb(20, 24, 32))
            : Color.rgb(20, 24, 32);
        int tint = parseColor(colors.getString("tint", null), tintFallback);
        int background = parseColor(colors.getString("background", null), backgroundFallback);
        navbarBackgroundColor = background;
        int foreground = parseColor(colors.getString("foreground", null), foregroundFallback);
        tintColor = tint;
        nativeToolbar.setTitleTextColor(foreground);
        nativeToolbar.setSubtitleTextColor(withAlpha(foreground, 190));
        Drawable navigationIcon = nativeToolbar.getNavigationIcon();
        if (navigationIcon != null) {
            Drawable tintedIcon = navigationIcon.mutate();
            tintedIcon.setTint(tint);
            nativeToolbar.setNavigationIcon(tintedIcon);
        }
        nativeToolbar.setBackgroundColor(Color.TRANSPARENT);
        applyChromeBackground(navbarContainer, navbarGlassBackdrop, navbarGlassSurface, background, navbarGlassOptions, 0f);
        for (int index = 0; index < nativeToolbar.getMenu().size(); index++) {
            Drawable icon = nativeToolbar.getMenu().getItem(index).getIcon();
            if (icon != null) {
                icon.mutate().setTint(tint);
            }
        }
    }

    private TabbarStyle makeTabbarStyle(JSObject rawStyle) {
        String requestedShape = rawStyle.getString("shape", "floating");
        boolean curve = "curve".equalsIgnoreCase(requestedShape);
        int centerButtonDiameter = Math.max(styleDimension(rawStyle, "centerButtonDiameter", 56), 44);
        int height = Math.max(styleDimension(rawStyle, "height", curve ? 76 : DEFAULT_TABBAR_DP), 44);
        int centerButtonLift = Math.max(styleDimension(rawStyle, "centerButtonLift", centerButtonDiameter / 2), 0);
        int bottomGap = Math.max(styleDimension(rawStyle, "bottomGap", curve ? 0 : 10), 0);
        int horizontalMargin = Math.max(styleDimension(rawStyle, "horizontalMargin", curve ? 0 : 24), 0);
        int maxWidth = Math.max(styleDimension(rawStyle, "maxWidth", curve ? 0 : 430), 0);
        int cornerRadius = Math.max(styleDimension(rawStyle, "cornerRadius", curve ? 0 : height / 2), 0);
        int centerButtonColor = parseColor(rawStyle.getString("centerButtonColor", null), tintColor);
        int centerButtonIconColor = parseColor(rawStyle.getString("centerButtonIconColor", null), Color.WHITE);
        return new TabbarStyle(
            curve ? "curve" : "floating",
            height,
            horizontalMargin,
            maxWidth,
            bottomGap,
            cornerRadius,
            rawStyle.getString("centerItemId", null),
            centerButtonDiameter,
            centerButtonLift,
            centerButtonColor,
            centerButtonIconColor
        );
    }

    private int styleDimension(JSObject rawStyle, String key, int fallback) {
        if (rawStyle == null || !rawStyle.has(key)) {
            return fallback;
        }
        return (int) Math.round(rawStyle.optDouble(key, fallback));
    }

    private int centerTabIndex() {
        if (!tabbarStyle.isCurve() || tabItems.isEmpty()) {
            return -1;
        }
        if (tabbarStyle.centerItemId != null) {
            for (int index = 0; index < tabItems.size(); index++) {
                if (tabbarStyle.centerItemId.equals(tabItems.get(index).id)) {
                    return index;
                }
            }
        }
        return tabItems.size() / 2;
    }

    private void applyTabbarColors(PluginCall call, JSObject colors) {
        boolean dynamic = Boolean.TRUE.equals(colors.getBool("dynamic"));
        int tintFallback = dynamic ? dynamicColor("system_accent1_600", tintColor) : tintColor;
        int inactiveFallback = dynamic ? dynamicColor("system_neutral2_600", inactiveTintColor) : inactiveTintColor;
        int backgroundFallback = dynamic
            ? dynamicColor(isNightMode() ? "system_neutral1_900" : "system_neutral1_50", DEFAULT_TABBAR_BACKGROUND_COLOR)
            : DEFAULT_TABBAR_BACKGROUND_COLOR;
        tintColor = parseColor(colors.getString("tint", null), tintFallback);
        inactiveTintColor = parseColor(colors.getString("inactiveTint", null), inactiveFallback);
        tabbarBackgroundColor = parseColor(colors.getString("background", null), backgroundFallback);
        applyTabbarBackground();
    }

    private void applyTabbarBackground() {
        applyTabbarBackground(centerTabIndex());
    }

    private void applyTabbarBackground(int centerIndex) {
        if (tabbar == null) {
            return;
        }
        int drawColor = resolvedTabbarSurfaceColor();
        if (tabbarBackdrop != null) {
            tabbarBackdrop.setBackgroundColor(drawColor);
        }

        GlassOptions resolvedGlassOptions = tabbarGlassOptions == null ? GlassOptions.defaults() : tabbarGlassOptions;
        if (resolvedGlassOptions.isLiquidGlass()) {
            if (tabbarContainer != null) {
                tabbarContainer.setBackgroundColor(Color.TRANSPARENT);
            }
            hideGlassBackground(null, tabbarGlassSurface);
            if (tabbarGlassBackdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                View webView = getBridge() == null ? null : getBridge().getWebView();
                tabbarGlassBackdrop.setClipPathProvider((width, height) -> tabbar.backgroundPath(width, height));
                tabbarGlassBackdrop.configure(webView, dp(resolvedGlassOptions.blurRadiusDp), drawColor);
                tabbarGlassBackdrop.setVisibility(View.VISIBLE);
            } else if (tabbarGlassBackdrop != null) {
                tabbarGlassBackdrop.setClipPathProvider((width, height) -> tabbar.backgroundPath(width, height));
                tabbarGlassBackdrop.clearEffect();
                tabbarGlassBackdrop.setVisibility(View.GONE);
            }
        } else {
            hideGlassBackground(tabbarGlassBackdrop, tabbarGlassSurface);
            if (tabbarGlassBackdrop != null) {
                tabbarGlassBackdrop.setClipPathProvider(null);
            }
            if (tabbarContainer != null) {
                tabbarContainer.setBackgroundColor(Color.TRANSPARENT);
            }
        }

        tabbar.setTabbarStyle(tabbarStyle, drawColor, centerIndex);
    }

    private int resolvedTabbarSurfaceColor() {
        GlassOptions resolvedGlassOptions = tabbarGlassOptions == null ? GlassOptions.defaults() : tabbarGlassOptions;
        return resolvedGlassOptions.isLiquidGlass()
            ? glassSurfaceColor(tabbarBackgroundColor, resolvedGlassOptions)
            : tabbarBackgroundColor;
    }

    private void reapplyVisibleChromeBackgrounds() {
        if (navbarContainer != null && navbarContainer.getVisibility() == View.VISIBLE) {
            applyChromeBackground(navbarContainer, navbarGlassBackdrop, navbarGlassSurface, navbarBackgroundColor, navbarGlassOptions, 0f);
        }
        if (tabbarContainer != null && tabbarContainer.getVisibility() == View.VISIBLE) {
            applyTabbarBackground();
        }
    }

    private void applyChromeBackground(
        ViewGroup container,
        GlassBackdropView backdrop,
        View surface,
        int background,
        GlassOptions glassOptions,
        float cornerRadius
    ) {
        if (container == null) {
            return;
        }
        GlassOptions resolvedGlassOptions = glassOptions == null ? GlassOptions.defaults() : glassOptions;
        if (!resolvedGlassOptions.isLiquidGlass()) {
            hideGlassBackground(backdrop, surface);
            container.setBackground(chromeBackgroundDrawable(background, cornerRadius));
            return;
        }

        container.setBackgroundColor(Color.TRANSPARENT);
        int surfaceColor = glassSurfaceColor(background, resolvedGlassOptions);
        if (surface != null) {
            surface.setBackground(chromeBackgroundDrawable(surfaceColor, cornerRadius));
            surface.setVisibility(View.VISIBLE);
        }
        if (backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            View webView = getBridge() == null ? null : getBridge().getWebView();
            backdrop.setClipPathProvider(null);
            backdrop.configure(webView, dp(resolvedGlassOptions.blurRadiusDp), surfaceColor);
            backdrop.setVisibility(View.VISIBLE);
        } else if (backdrop != null) {
            backdrop.clearEffect();
            backdrop.setVisibility(View.GONE);
        }
    }

    private void hideGlassBackground(GlassBackdropView backdrop, View surface) {
        if (backdrop != null) {
            backdrop.clearEffect();
            backdrop.setVisibility(View.GONE);
        }
        if (surface != null) {
            surface.setBackground(null);
            surface.setVisibility(View.GONE);
        }
    }

    private Drawable chromeBackgroundDrawable(int color, float cornerRadius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        if (cornerRadius > 0f) {
            drawable.setCornerRadius(cornerRadius);
        }
        return drawable;
    }

    private int glassSurfaceColor(int background, GlassOptions glassOptions) {
        return withAlpha(background, Math.round(Color.alpha(background) * (float) glassOptions.surfaceAlpha));
    }

    private int parseColor(String value, int fallback) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        if ("android:dynamicPrimary".equals(value) || "system:primary".equals(value)) {
            return dynamicColor("system_accent1_600", fallback);
        }
        if ("android:dynamicSurface".equals(value) || "system:surface".equals(value)) {
            return dynamicColor(isNightMode() ? "system_neutral1_900" : "system_neutral1_50", fallback);
        }
        try {
            return Color.parseColor(value);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private Integer parseColorOrNull(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if ("android:dynamicPrimary".equals(value) || "system:primary".equals(value)) {
            return dynamicColor("system_accent1_600", tintColor);
        }
        if ("android:dynamicSurface".equals(value) || "system:surface".equals(value)) {
            return dynamicColor(isNightMode() ? "system_neutral1_900" : "system_neutral1_50", Color.WHITE);
        }
        try {
            return Color.parseColor(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private Integer colorOption(PluginCall call, JSObject colors, String directKey, String colorKey, Integer fallback) {
        Integer direct = parseColorOrNull(call.getString(directKey, null));
        if (direct != null) {
            return direct;
        }
        Integer nested = parseColorOrNull(colors.getString(colorKey, null));
        return nested == null ? fallback : nested;
    }

    private int dynamicColor(String name, int fallback) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return fallback;
        }
        int id = Resources.getSystem().getIdentifier(name, "color", "android");
        if (id == 0) {
            return fallback;
        }
        return getContext().getColor(id);
    }

    private int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)), Color.red(color), Color.green(color), Color.blue(color));
    }

    private Drawable selectableItemBackground() {
        TypedValue outValue = new TypedValue();
        getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true);
        return AppCompatResources.getDrawable(getContext(), outValue.resourceId);
    }

    private boolean isNightMode() {
        int mode = getContext().getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private void fillContainer(View view) {
        if (view != null) {
            view.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private void layoutChrome() {
        FrameLayout root = contentRoot();
        if (root == null) {
            return;
        }
        int status = statusBarInset();
        int bottom = navigationBarInset();
        int navbarHeight = navbarVisible ? status + dp(DEFAULT_NAVBAR_DP) : 0;
        int tabbarHeight = dp(tabbarStyle.totalHeight());
        int tabbarBottomMargin = tabbarVisible ? bottom + dp(tabbarStyle.bottomGap) : bottom;

        if (navbarContainer != null) {
            FrameLayout.LayoutParams containerParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                navbarHeight,
                Gravity.TOP
            );
            navbarContainer.setLayoutParams(containerParams);
            FrameLayout.LayoutParams toolbarParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(DEFAULT_NAVBAR_DP),
                Gravity.TOP
            );
            toolbarParams.topMargin = status;
            toolbar.setLayoutParams(toolbarParams);
            fillContainer(navbarGlassBackdrop);
            fillContainer(navbarGlassSurface);
        }

        if (tabbarBackdrop != null) {
            int backdropHeight = tabbarVisible ? bottom + dp(tabbarStyle.bottomGap) : 0;
            FrameLayout.LayoutParams backdropParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                backdropHeight,
                Gravity.BOTTOM
            );
            tabbarBackdrop.setLayoutParams(backdropParams);
            tabbarBackdrop.setBackgroundColor(resolvedTabbarSurfaceColor());
            tabbarBackdrop.setVisibility(tabbarVisible && backdropHeight > 0 ? View.VISIBLE : View.GONE);
        }
        if (tabbarContainer != null) {
            int rootWidth = root.getWidth() > 0 ? root.getWidth() : Resources.getSystem().getDisplayMetrics().widthPixels;
            int availableWidth = Math.max(0, rootWidth - dp(tabbarStyle.horizontalMargin) * 2);
            int maxWidth = tabbarStyle.maxWidth > 0 ? dp(tabbarStyle.maxWidth) : availableWidth;
            boolean hasDetachedTrailing = !tabbarStyle.isCurve() && tabItems.stream().anyMatch((item) -> item.detachedTrailing);
            int trailingExtra = hasDetachedTrailing ? dp(tabbarStyle.height) + dp(10) : 0;
            int tabbarWidth = Math.min(availableWidth, maxWidth + trailingExtra);
            FrameLayout.LayoutParams tabbarContainerParams = new FrameLayout.LayoutParams(
                tabbarWidth,
                tabbarHeight,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
            );
            tabbarContainerParams.bottomMargin = tabbarBottomMargin;
            tabbarContainer.setLayoutParams(tabbarContainerParams);
            fillContainer(tabbarGlassBackdrop);
            fillContainer(tabbarGlassSurface);
        }

        if (tabbar != null) {
            FrameLayout.LayoutParams tabbarParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            );
            tabbar.setLayoutParams(tabbarParams);
            tabbar.setPadding(0, 0, 0, 0);
            applyTabbarBackground();
        }

        bringChromeToFront();
    }

    private void bringChromeToFront() {
        if (navbarContainer != null) {
            navbarContainer.bringToFront();
        }
        if (tabbarBackdrop != null) {
            tabbarBackdrop.bringToFront();
        }
        if (tabbar != null) {
            tabbar.bringToFront();
        }
        if (tabbarContainer != null) {
            tabbarContainer.bringToFront();
        }
    }

    private void updateInsetsAndNotify() {
        layoutChrome();
        publishAdditionalInsets();
        JSObject insets = currentInsets();
        JSObject event = new JSObject();
        event.put("insets", insets);
        notifyListeners("safeAreaChanged", event);
        if ("none".equals(contentInsetMode) || getBridge() == null || getBridge().getWebView() == null) {
            return;
        }
        String script =
            "(() => {" +
            "const root=document.documentElement;" +
            "root.style.setProperty('--cap-native-navigation-top','" +
            insets.getInteger("top", 0) +
            "px');" +
            "root.style.setProperty('--cap-native-navigation-right','" +
            insets.getInteger("right", 0) +
            "px');" +
            "root.style.setProperty('--cap-native-navigation-bottom','" +
            insets.getInteger("bottom", 0) +
            "px');" +
            "root.style.setProperty('--cap-native-navigation-left','" +
            insets.getInteger("left", 0) +
            "px');" +
            "root.style.setProperty('--cap-native-navbar-height','" +
            insets.getInteger("navbarHeight", 0) +
            "px');" +
            "root.style.setProperty('--cap-native-tabbar-height','" +
            insets.getInteger("tabbarHeight", 0) +
            "px');" +
            "window.dispatchEvent(new CustomEvent('capNativeNavigation:safeAreaChanged',{detail:{insets:" +
            insets.toString() +
            "}}));" +
            "})();";
        getBridge().getWebView().evaluateJavascript(script, null);
    }

    /** Hands the navbar's height to the app, which adds it to the WebView's window insets. */
    private void publishAdditionalInsets() {
        if (glassChrome == null) {
            return;
        }
        WebView webView = getBridge().getWebView();
        Rect insets = glassChrome.additionalInsets();
        if (insets.equals(webView.getTag(R.id.cap_native_navigation_additional_insets))) {
            return;
        }
        webView.setTag(R.id.cap_native_navigation_additional_insets, insets);
        webView.requestApplyInsets();
    }

    private JSObject currentInsets() {
        if (glassChrome != null) {
            Rect covered = glassChrome.coveredByBars();
            JSObject insets = new JSObject();
            insets.put("top", covered.top);
            insets.put("right", 0);
            insets.put("bottom", covered.bottom);
            insets.put("left", 0);
            insets.put("navbarHeight", covered.top);
            insets.put("tabbarHeight", glassChrome.isTabbarAtBottom() ? covered.bottom : 0);
            return insets;
        }
        float density = getContext().getResources().getDisplayMetrics().density;
        int top = navbarVisible ? Math.round(statusBarInset() / density) + DEFAULT_NAVBAR_DP : 0;
        int bottom = tabbarVisible ? Math.round(navigationBarInset() / density) + tabbarStyle.totalHeight() + tabbarStyle.bottomGap : 0;
        JSObject insets = new JSObject();
        insets.put("top", top);
        insets.put("right", 0);
        insets.put("bottom", bottom);
        insets.put("left", 0);
        insets.put("navbarHeight", top);
        insets.put("tabbarHeight", bottom);
        return insets;
    }

    private JSObject insetsResult() {
        JSObject result = new JSObject();
        result.put("insets", currentInsets());
        return result;
    }

    private JSObject transitionEvent(String id, String direction, int duration) {
        JSObject event = new JSObject();
        event.put("id", id);
        event.put("direction", direction);
        event.put("duration", duration);
        return event;
    }

    private void prepareTransitionRootBackground(FrameLayout root, int surfaceColor) {
        activeTransitionRootBackground = root.getBackground();
        activeTransitionRootBackgroundCaptured = true;
        if (needsTransitionSurface(activeTransitionRootBackground)) {
            root.setBackgroundColor(surfaceColor);
        }
    }

    private void restoreTransitionRootBackground() {
        if (!activeTransitionRootBackgroundCaptured) {
            return;
        }
        FrameLayout root = contentRoot();
        if (root != null) {
            root.setBackground(activeTransitionRootBackground);
        }
        activeTransitionRootBackground = null;
        activeTransitionRootBackgroundCaptured = false;
    }

    private boolean needsTransitionSurface(Drawable background) {
        if (background == null) {
            return true;
        }
        if (background instanceof ColorDrawable) {
            return Color.alpha(((ColorDrawable) background).getColor()) < 255;
        }
        return false;
    }

    private int transitionSurfaceColor(View webView) {
        if (glassChrome != null) {
            return withAlpha(glassChrome.backdrop().pageColor(), 255);
        }
        Drawable background = webView.getBackground();
        if (background instanceof ColorDrawable) {
            int color = ((ColorDrawable) background).getColor();
            if (Color.alpha(color) > 0) {
                return withAlpha(color, 255);
            }
        }
        int fallback = isNightMode() ? Color.rgb(18, 18, 18) : Color.WHITE;
        return dynamicColor(isNightMode() ? "system_neutral1_900" : "system_neutral1_50", fallback);
    }

    private FrameLayout contentRoot() {
        Activity activity = getActivity();
        return activity == null ? null : activity.findViewById(android.R.id.content);
    }

    private void enableEdgeToEdge() {
        Activity activity = getActivity();
        if (activity == null) {
            return;
        }
        Window window = activity.getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        } else {
            window
                .getDecorView()
                .setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                );
        }
    }

    private int statusBarInset() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            WindowInsets insets = getActivity().getWindow().getDecorView().getRootWindowInsets();
            if (insets != null) {
                return insets.getStableInsetTop();
            }
        }
        return systemDimension("status_bar_height");
    }

    private int navigationBarInset() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            WindowInsets insets = getActivity().getWindow().getDecorView().getRootWindowInsets();
            if (insets != null) {
                return insets.getStableInsetBottom();
            }
        }
        return systemDimension("navigation_bar_height");
    }

    private int systemDimension(String name) {
        int id = getContext().getResources().getIdentifier(name, "dimen", "android");
        return id == 0 ? 0 : getContext().getResources().getDimensionPixelSize(id);
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }

    private float dp(double value) {
        return (float) (value * getContext().getResources().getDisplayMetrics().density);
    }

    private static final class GlassOptions {

        private static final String EFFECT_NONE = "none";
        private static final String EFFECT_LIQUID_GLASS = "liquidGlass";
        private static final double DEFAULT_BLUR_RADIUS_DP = 18d;
        private static final double DEFAULT_SURFACE_ALPHA = 0.62d;

        final String effect;
        final double blurRadiusDp;
        final double surfaceAlpha;

        GlassOptions(String effect, double blurRadiusDp, double surfaceAlpha) {
            this.effect = effect;
            this.blurRadiusDp = Math.max(0d, blurRadiusDp);
            this.surfaceAlpha = Math.max(0d, Math.min(1d, surfaceAlpha));
        }

        static GlassOptions defaults() {
            return new GlassOptions(EFFECT_NONE, DEFAULT_BLUR_RADIUS_DP, DEFAULT_SURFACE_ALPHA);
        }

        static GlassOptions from(JSObject raw, GlassOptions fallback) {
            GlassOptions base = fallback == null ? defaults() : fallback;
            if (raw == null) {
                return base;
            }

            String effect = raw.optString("effect", base.effect);
            if (!EFFECT_NONE.equals(effect) && !EFFECT_LIQUID_GLASS.equals(effect)) {
                effect = base.effect;
            }
            double blurRadiusDp = raw.has("blurRadius") ? raw.optDouble("blurRadius", base.blurRadiusDp) : base.blurRadiusDp;
            double surfaceAlpha = raw.has("surfaceAlpha") ? raw.optDouble("surfaceAlpha", base.surfaceAlpha) : base.surfaceAlpha;
            return new GlassOptions(effect, blurRadiusDp, surfaceAlpha);
        }

        boolean isLiquidGlass() {
            return EFFECT_LIQUID_GLASS.equals(effect);
        }
    }

    private static final class GlassBackdropView extends View {

        interface PathProvider {
            Path path(int width, int height);
        }

        private static final long SOURCE_CONTENT_REFRESH_INTERVAL_MS = 250L;

        private final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] sourceLocation = new int[2];
        private final int[] viewLocation = new int[2];
        private final ViewTreeObserver.OnScrollChangedListener sourceScrollListener = this::markDirty;
        private final ViewTreeObserver.OnPreDrawListener sourcePreDrawListener = () -> {
            markDirtyFromSourcePreDraw();
            return true;
        };
        private final View.OnLayoutChangeListener sourceLayoutListener = (
            view,
            left,
            top,
            right,
            bottom,
            oldLeft,
            oldTop,
            oldRight,
            oldBottom
        ) -> markDirty();
        private View source;
        private PathProvider clipPathProvider;
        private int fallbackColor = Color.TRANSPARENT;
        private boolean dirty;
        private boolean redrawPending;
        private long lastSourcePreDrawRefreshMs;

        GlassBackdropView(android.content.Context context) {
            super(context);
            setWillNotDraw(false);
        }

        void configure(View source, float blurRadiusPx, int fallbackColor) {
            this.fallbackColor = fallbackColor;
            attachSource(source);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Api31RenderEffects.setBlur(this, blurRadiusPx);
            }
            markDirty();
        }

        void clearEffect() {
            attachSource(null);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Api31RenderEffects.clear(this);
            }
            markDirty();
        }

        void setClipPathProvider(PathProvider clipPathProvider) {
            this.clipPathProvider = clipPathProvider;
            markDirty();
        }

        private void attachSource(View nextSource) {
            if (source == nextSource) {
                return;
            }
            if (source != null) {
                source.removeOnLayoutChangeListener(sourceLayoutListener);
                ViewTreeObserver observer = source.getViewTreeObserver();
                if (observer.isAlive()) {
                    observer.removeOnScrollChangedListener(sourceScrollListener);
                    observer.removeOnPreDrawListener(sourcePreDrawListener);
                }
            }
            source = nextSource;
            if (source != null) {
                source.addOnLayoutChangeListener(sourceLayoutListener);
                ViewTreeObserver observer = source.getViewTreeObserver();
                if (observer.isAlive()) {
                    observer.addOnScrollChangedListener(sourceScrollListener);
                    observer.addOnPreDrawListener(sourcePreDrawListener);
                }
            }
            markDirty();
        }

        private void markDirty() {
            dirty = true;
            scheduleRedrawIfVisible();
        }

        private void markDirtyFromSourcePreDraw() {
            dirty = true;
            long now = System.currentTimeMillis();
            if (now - lastSourcePreDrawRefreshMs < SOURCE_CONTENT_REFRESH_INTERVAL_MS) {
                return;
            }
            lastSourcePreDrawRefreshMs = now;
            scheduleRedrawIfVisible();
        }

        private void scheduleRedrawIfVisible() {
            if (redrawPending || getVisibility() != View.VISIBLE || !isShown()) {
                return;
            }
            redrawPending = true;
            postInvalidateOnAnimation();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Path clipPath = clipPathProvider == null ? null : clipPathProvider.path(getWidth(), getHeight());
            if (clipPath == null) {
                drawSource(canvas);
            } else {
                int save = canvas.save();
                canvas.clipPath(clipPath);
                drawSource(canvas);
                canvas.restoreToCount(save);
            }

            dirty = false;
            redrawPending = false;
        }

        private void drawSource(Canvas canvas) {
            View currentSource = source;
            if (currentSource == null || currentSource.getWidth() <= 0 || currentSource.getHeight() <= 0) {
                fallbackPaint.setColor(fallbackColor);
                canvas.drawRect(0, 0, getWidth(), getHeight(), fallbackPaint);
                return;
            }
            currentSource.getLocationOnScreen(sourceLocation);
            getLocationOnScreen(viewLocation);
            canvas.save();
            canvas.translate(sourceLocation[0] - viewLocation[0], sourceLocation[1] - viewLocation[1]);
            currentSource.draw(canvas);
            canvas.restore();
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            if (width != oldWidth || height != oldHeight) {
                markDirty();
            }
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility != View.VISIBLE) {
                redrawPending = false;
                return;
            }
            if (dirty) {
                scheduleRedrawIfVisible();
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static final class Api31RenderEffects {

        static void setBlur(View view, float blurRadiusPx) {
            if (blurRadiusPx <= 0f) {
                view.setRenderEffect(null);
                return;
            }
            view.setRenderEffect(
                android.graphics.RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, android.graphics.Shader.TileMode.CLAMP)
            );
        }

        static void clear(View view) {
            view.setRenderEffect(null);
        }
    }

    private void runOnUiThread(Runnable runnable) {
        Activity activity = getActivity();
        if (activity == null) {
            runnable.run();
            return;
        }
        activity.runOnUiThread(runnable);
    }
}
