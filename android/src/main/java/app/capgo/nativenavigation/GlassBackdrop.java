package app.capgo.nativenavigation;

import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.util.ArrayList;
import java.util.List;

/**
 * The live page behind the glass.
 *
 * Glass views register here and draw the page through {@link #draw}. They are redrawn only in
 * frames in which the page itself changed, so a still page costs nothing.
 */
final class GlassBackdrop implements ViewTreeObserver.OnPreDrawListener {

    private final ViewGroup root;
    private final View chrome;
    private final View webView;
    private final List<View> consumers = new ArrayList<>();
    private final int[] rootLocation = new int[2];
    private final int[] targetLocation = new int[2];
    private int pageColor;
    private long lastSignature;

    GlassBackdrop(ViewGroup root, View chrome, View webView) {
        this.root = root;
        this.chrome = chrome;
        this.webView = webView;
    }

    void setPageColor(int color) {
        if (pageColor == color) {
            return;
        }
        pageColor = color;
        invalidateConsumers();
    }

    int pageColor() {
        return pageColor;
    }

    void register(View consumer) {
        consumers.add(consumer);
    }

    void unregister(View consumer) {
        consumers.remove(consumer);
    }

    @Override
    public boolean onPreDraw() {
        long signature = signature();
        if (webView.isDirty() || signature != lastSignature) {
            lastSignature = signature;
            invalidateConsumers();
        }
        return true;
    }

    /** Draws the page into `canvas`, whose origin is the top left corner of `target`. */
    void draw(Canvas canvas, View target) {
        canvas.drawColor(pageColor);
        root.getLocationInWindow(rootLocation);
        target.getLocationInWindow(targetLocation);
        canvas.translate(rootLocation[0] - targetLocation[0], rootLocation[1] - targetLocation[1]);
        for (int index = 0; index < root.getChildCount(); index++) {
            View child = root.getChildAt(index);
            if (child == chrome) {
                // Anything above the chrome lies in front of the glass, not behind it.
                break;
            }
            if (child.getVisibility() != View.VISIBLE || child.getWidth() == 0) {
                continue;
            }
            int save = canvas.save();
            canvas.translate(child.getLeft(), child.getTop());
            canvas.concat(child.getMatrix());
            child.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private void invalidateConsumers() {
        for (View consumer : consumers) {
            if (consumer.isShown()) {
                consumer.invalidate();
            }
        }
    }

    /** Changes with everything that moves the page without dirtying it, such as a transition. */
    private long signature() {
        long signature = webView.getScrollY();
        signature = signature * 31 + Float.floatToIntBits(webView.getTranslationX());
        for (int index = 0; index < root.getChildCount(); index++) {
            View child = root.getChildAt(index);
            if (child == chrome) {
                break;
            }
            signature = signature * 31 + Float.floatToIntBits(child.getTranslationX());
            signature = signature * 31 + Float.floatToIntBits(child.getAlpha());
            signature = signature * 31 + System.identityHashCode(child);
        }
        return signature;
    }
}
