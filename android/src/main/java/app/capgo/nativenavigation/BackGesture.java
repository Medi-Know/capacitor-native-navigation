package app.capgo.nativenavigation;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Shows the previous page under the finger during Android's back gesture, as the back swipe of
 * iOS does.
 *
 * Only stills move: one of the current page slides off to the right over one of the previous page.
 * The WebView stays where it is, covered by both, until JavaScript has gone back and the page it
 * shows is the one underneath. A gesture that is let go slides back and changes nothing.
 */
final class BackGesture {

    private static final long SETTLE_MS = 300;
    /** How long a finished gesture waits for JavaScript to start going back. */
    private static final long ANSWER_TIMEOUT_MS = 700;
    /** How long it then waits for the page, a little more than the web side does. */
    private static final long PAGE_TIMEOUT_MS = 2500;
    private static final float DIMMED = 0.75f;

    private enum State {
        IDLE,
        MOVING,
        SETTLING,
        COMMITTED
    }

    private final WebView webView;
    private final PageStills stills;
    private final Supplier<Bitmap> capture;
    private final IntSupplier pageColor;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable watchdog = this::end;
    private State state = State.IDLE;
    private FrameLayout cover;
    private ImageView previous;
    private ImageView current;
    private boolean hasSlidOut = false;
    private Runnable onPageReady;

    BackGesture(WebView webView, PageStills stills, Supplier<Bitmap> capture, IntSupplier pageColor) {
        this.webView = webView;
        this.stills = stills;
        this.capture = capture;
        this.pageColor = pageColor;
    }

    /** Whether the page is on its way back already, so a transition must not cover it again. */
    boolean isCommitted() {
        return state == State.COMMITTED;
    }

    /** Lays both stills over the page; false if there is no still of the previous page. */
    boolean start() {
        if (state == State.COMMITTED || state == State.MOVING) {
            return false;
        }
        end();
        Bitmap below = stills.previous();
        if (below == null || !(webView.getParent() instanceof ViewGroup parent)) {
            return false;
        }
        cover = new FrameLayout(webView.getContext());
        cover.setBackgroundColor(pageColor.getAsInt() | Color.BLACK);
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        previous = addStill(below);
        current = addStill(capture.get());
        current.setElevation(8 * webView.getResources().getDisplayMetrics().density);
        parent.addView(cover, parent.indexOfChild(webView) + 1, PageTransition.frameOf(webView, parent));
        state = State.MOVING;
        move(0f);
        return true;
    }

    private ImageView addStill(Bitmap bitmap) {
        ImageView still = new ImageView(webView.getContext());
        still.setImageBitmap(bitmap);
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        cover.addView(still);
        return still;
    }

    /** Puts the current page `share` of the width to the right. */
    void move(float share) {
        if (state != State.MOVING) {
            return;
        }
        float progress = Math.max(0f, Math.min(share, 1f));
        float width = webView.getWidth();
        current.setTranslationX(width * progress);
        previous.setTranslationX(-width * PageTransition.PARALLAX * (1f - progress));
        previous.setAlpha(DIMMED + (1f - DIMMED) * progress);
    }

    /** The finger let go without going back. */
    void cancel() {
        if (state != State.MOVING) {
            return;
        }
        state = State.SETTLING;
        settle(0f, this::end);
    }

    /** The finger let go to go back; the web side has to follow with a transition. */
    void commit() {
        if (state != State.MOVING) {
            return;
        }
        state = State.COMMITTED;
        // The live page below is not the one the reader sees yet, so it must not get a tap.
        cover.setClickable(true);
        hasSlidOut = false;
        handler.postDelayed(watchdog, ANSWER_TIMEOUT_MS);
        settle(1f, () -> {
            hasSlidOut = true;
            revealWhenReady();
        });
    }

    private void settle(float share, Runnable onDone) {
        float width = webView.getWidth();
        previous
            .animate()
            .translationX(-width * PageTransition.PARALLAX * (1f - share))
            .alpha(DIMMED + (1f - DIMMED) * share)
            .setInterpolator(PageTransition.SPRING)
            .setDuration(SETTLE_MS)
            .start();
        current
            .animate()
            .translationX(width * share)
            .setInterpolator(PageTransition.SPRING)
            .setDuration(SETTLE_MS)
            .withEndAction(onDone)
            .start();
    }

    /** The web side has started to go back. */
    void onAnswer() {
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, PAGE_TIMEOUT_MS);
    }

    /** The WebView has painted the page; `onDone` runs once it is uncovered. */
    void onPageReady(Runnable onDone) {
        onPageReady = onDone;
        revealWhenReady();
    }

    private void revealWhenReady() {
        if (hasSlidOut && onPageReady != null) {
            end();
        }
    }

    /** Uncovers the page, whatever state the gesture is in. */
    void end() {
        handler.removeCallbacks(watchdog);
        state = State.IDLE;
        if (cover != null) {
            current.animate().cancel();
            previous.animate().cancel();
            if (cover.getParent() instanceof ViewGroup parent) {
                parent.removeView(cover);
            }
            cover = null;
            current = null;
            previous = null;
        }
        Runnable done = onPageReady;
        onPageReady = null;
        if (done != null) {
            done.run();
        }
    }
}
