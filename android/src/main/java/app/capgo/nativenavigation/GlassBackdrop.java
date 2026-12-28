package app.capgo.nativenavigation;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import androidx.annotation.RequiresApi;
import java.util.ArrayList;
import java.util.List;

/**
 * The live page behind the glass, blurred once and shared by all glass views.
 *
 * Glass views register here and are redrawn only in frames in which the page itself changed, so a
 * still page costs nothing.
 */
final class GlassBackdrop implements ViewTreeObserver.OnPreDrawListener {

    /** The same radius as the glass of the app's own sheets, so both look alike. */
    private static final float BLUR_DP = 18f;

    private final ViewGroup root;
    private final View chrome;
    private final View webView;
    private final List<View> consumers = new ArrayList<>();
    private final int[] rootLocation = new int[2];
    private final int[] targetLocation = new int[2];
    private int pageColor;
    private long lastSignature;
    private RenderNode page;
    private boolean isStale = true;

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

    /** Draws the blurred page into `canvas`, whose origin is the top left corner of `target`. */
    @RequiresApi(Build.VERSION_CODES.S)
    void draw(Canvas canvas, View target) {
        if (root.getWidth() == 0 || root.getHeight() == 0) {
            return;
        }
        if (page == null) {
            float radius = BLUR_DP * root.getResources().getDisplayMetrics().density;
            page = new RenderNode("nativeNavigationPage");
            page.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }
        if (isStale || !page.hasDisplayList()) {
            isStale = false;
            recordPage();
        }
        root.getLocationInWindow(rootLocation);
        target.getLocationInWindow(targetLocation);
        int save = canvas.save();
        canvas.translate(rootLocation[0] - targetLocation[0], rootLocation[1] - targetLocation[1]);
        canvas.drawRenderNode(page);
        canvas.restoreToCount(save);
    }

    /**
     * Records the whole page, never just the part behind a bar: Chromium keeps the tiles inside
     * the clip it was last drawn with, so a smaller node leaves blank areas in the page itself.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    private void recordPage() {
        page.setPosition(0, 0, root.getWidth(), root.getHeight());
        RecordingCanvas canvas = page.beginRecording();
        try {
            canvas.drawColor(pageColor);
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
        } finally {
            page.endRecording();
        }
    }

    private void invalidateConsumers() {
        isStale = true;
        for (View consumer : consumers) {
            if (consumer.isShown()) {
                consumer.invalidate();
            }
        }
    }

    /** Changes with everything that moves the page without dirtying it, such as a transition. */
    private long signature() {
        long signature = webView.getScrollY();
        signature = signature * 31 + root.getWidth() * 4096L + root.getHeight();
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
