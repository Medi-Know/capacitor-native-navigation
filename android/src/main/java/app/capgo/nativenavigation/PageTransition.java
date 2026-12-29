package app.capgo.nativenavigation;

import android.animation.TimeInterpolator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.ImageView;
import java.util.function.IntSupplier;

/**
 * Slides the old page out and the new one in while JavaScript swaps the route.
 *
 * A still of the old page covers the WebView until the new page is on its surface, so neither a
 * blank frame nor the bare new page shows. The still lives next to the WebView in the same parent
 * and never outlives the transition: a second transition ends the first one, and a watchdog
 * removes a still whose end never came.
 */
final class PageTransition {

    /** Longer than the abandon timeout of the web side, which normally comes first. */
    private static final long WATCHDOG_MS = 2500;
    /** How long to wait for the WebView to report the new page as drawable. */
    private static final long PAINT_TIMEOUT_MS = 300;
    /** Share of the width the page underneath travels, for the parallax. */
    static final float PARALLAX = 0.3f;
    /** What is left of the page underneath while the other one covers it. */
    private static final float DIMMED = 0.75f;
    private static final float SPRING_STIFFNESS = 9f;
    /** A critically damped spring, which eases in as well as out, as UIKit's own push does. */
    static final TimeInterpolator SPRING = (time) -> springAt(time) / springAt(1f);

    private final WebView webView;
    private final IntSupplier pageColor;
    private final PageStills stills;
    private final BackGesture backGesture;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable watchdog = this::end;
    private ImageView still;
    private Runnable completion;
    private long paintRequest = 0;

    PageTransition(WebView webView, IntSupplier pageColor) {
        this.webView = webView;
        this.pageColor = pageColor;
        stills = new PageStills(webView);
        backGesture = new BackGesture(webView, stills, this::capture, pageColor);
    }

    private static float springAt(float time) {
        return 1f - (1f + SPRING_STIFFNESS * time) * (float) Math.exp(-SPRING_STIFFNESS * time);
    }

    BackGesture backGesture() {
        return backGesture;
    }

    /** Starts the back gesture; false while another transition's still covers the page. */
    boolean startBackGesture() {
        return still == null && backGesture.start();
    }

    /** Lets go of the kept pages when memory is short. */
    void trimMemory() {
        stills.clear();
    }

    /** Covers the page with a still of itself; false when there is nothing to capture. */
    boolean begin(String direction) {
        if (backGesture.isCommitted()) {
            backGesture.onAnswer();
            return true;
        }
        end();
        backGesture.end();
        if (webView.getWidth() <= 0 || webView.getHeight() <= 0 || !(webView.getParent() instanceof ViewGroup parent)) {
            return false;
        }
        still = new ImageView(webView.getContext());
        Bitmap bitmap = capture();
        if ("forward".equals(direction)) {
            stills.keep(bitmap);
        }
        still.setImageBitmap(bitmap);
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        still.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(still, parent.indexOfChild(webView) + 1, frameOf(webView, parent));
        handler.postDelayed(watchdog, WATCHDOG_MS);
        return true;
    }

    /** Layout parameters that put a sibling exactly over the WebView. */
    static ViewGroup.MarginLayoutParams frameOf(WebView webView, ViewGroup parent) {
        ViewGroup.MarginLayoutParams params = new ViewGroup.MarginLayoutParams(webView.getWidth(), webView.getHeight());
        params.leftMargin = webView.getLeft() - parent.getPaddingLeft();
        params.topMargin = webView.getTop() - parent.getPaddingTop();
        return params;
    }

    /** The visible part of the page. */
    private Bitmap capture() {
        Bitmap bitmap = Bitmap.createBitmap(webView.getWidth(), webView.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(pageColor.getAsInt());
        // A view drawn on its own does not apply its scroll position, its parent does.
        canvas.translate(-webView.getScrollX(), -webView.getScrollY());
        webView.draw(canvas);
        return bitmap;
    }

    /** Animates to the live page once it is drawable, then runs `onDone`. */
    void finish(String direction, int durationMs, Runnable onDone) {
        if (backGesture.isCommitted()) {
            whenPainted(() -> backGesture.onPageReady(onDone));
            return;
        }
        if (still == null || durationMs == 0) {
            end();
            onDone.run();
            return;
        }
        if (completion != null) {
            // Already on its way out; the second caller needs no animation of its own.
            onDone.run();
            return;
        }
        completion = onDone;
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, PAINT_TIMEOUT_MS + durationMs + WATCHDOG_MS);
        whenPainted(() -> animate(direction, durationMs));
    }

    /** Runs `action` once the WebView can draw the new page, or after a short wait. */
    private void whenPainted(Runnable action) {
        long request = ++paintRequest;
        Runnable start = () -> {
            if (paintRequest == request) {
                paintRequest++;
                action.run();
            }
        };
        webView.postVisualStateCallback(
            request,
            new WebView.VisualStateCallback() {
                @Override
                public void onComplete(long requestId) {
                    start.run();
                }
            }
        );
        handler.postDelayed(start, PAINT_TIMEOUT_MS);
    }

    private void animate(String direction, int durationMs) {
        if (still == null) {
            return;
        }
        float width = webView.getWidth();
        switch (direction) {
            case "back" -> {
                webView.setTranslationX(-width * PARALLAX);
                webView.animate().translationX(0).setInterpolator(SPRING).setDuration(durationMs).start();
                still.animate().translationX(width).setInterpolator(SPRING).setDuration(durationMs).withEndAction(this::end).start();
            }
            case "tab", "root", "none" -> still.animate().alpha(0f).setDuration(durationMs).withEndAction(this::end).start();
            default -> {
                // The new page comes in on top, so the still changes places with it first.
                ViewGroup parent = (ViewGroup) webView.getParent();
                parent.removeView(still);
                parent.addView(still, parent.indexOfChild(webView), frameOf(webView, parent));
                webView.setTranslationX(width);
                webView.animate().translationX(0).setInterpolator(SPRING).setDuration(durationMs).start();
                still
                    .animate()
                    .translationX(-width * PARALLAX)
                    .alpha(DIMMED)
                    .setInterpolator(SPRING)
                    .setDuration(durationMs)
                    .withEndAction(this::end)
                    .start();
            }
        }
    }

    /** Removes the still and puts the page in place, whatever state the transition is in. */
    void end() {
        handler.removeCallbacks(watchdog);
        paintRequest++;
        if (still != null) {
            still.animate().cancel();
            webView.animate().cancel();
            webView.setTranslationX(0);
            if (still.getParent() instanceof ViewGroup parent) {
                parent.removeView(still);
            }
            still = null;
        }
        Runnable done = completion;
        completion = null;
        if (done != null) {
            done.run();
        }
    }
}
