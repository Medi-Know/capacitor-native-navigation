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
 * The page is blurred on a quarter of its size, which looks the same and leaves a sixteenth of the
 * pixels. The copy refers to the page's own render nodes, so the glass follows whatever a view below
 * the root's children paints or how it moves, such as a page sliding under a transition, without a
 * new recording. A still page costs nothing.
 */
final class GlassBackdrop implements ViewTreeObserver.OnPreDrawListener {

    /** The same radius as the glass of the app's own sheets, so both look alike. */
    private static final float BLUR_DP = 18f;
    /** How many times smaller than the page its blurred copy is. */
    private static final int DOWNSCALE = 4;

    private final ViewGroup root;
    private final View chrome;
    private final View webView;
    private final List<Consumer> consumers = new ArrayList<>();
    private final int[] rootLocation = new int[2];
    private final int[] targetLocation = new int[2];
    private int pageColor;
    private long lastSignature;
    private RenderNode page;

    GlassBackdrop(ViewGroup root, View chrome, View webView) {
        this.root = root;
        this.chrome = chrome;
        this.webView = webView;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Chromium draws the page for one size and place of its target. Drawn into the window
            // and into the glass, it would adjust itself to each in turn and never come to rest.
            // On a layer it draws once and both show the result.
            webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
    }

    void setPageColor(int color) {
        if (pageColor == color) {
            return;
        }
        pageColor = color;
        for (Consumer consumer : consumers) {
            consumer.view.invalidate();
        }
    }

    int pageColor() {
        return pageColor;
    }

    void register(View view) {
        consumers.add(new Consumer(view));
    }

    void unregister(View view) {
        consumers.removeIf((consumer) -> consumer.view == view);
    }

    @Override
    public boolean onPreDraw() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            update();
        }
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private void update() {
        root.getLocationInWindow(rootLocation);
        boolean isSeen = false;
        for (Consumer consumer : consumers) {
            if (consumer.view.isShown()) {
                isSeen = true;
                consumer.follow();
            }
        }
        if (!isSeen || root.getWidth() == 0 || root.getHeight() == 0) {
            return;
        }
        long signature = signature();
        if (page == null || !page.hasDisplayList() || webView.isDirty() || signature != lastSignature) {
            lastSignature = signature;
            recordPage();
        }
    }

    /** Draws the blurred page into `canvas`, whose origin is the top left corner of `target`. */
    @RequiresApi(Build.VERSION_CODES.S)
    void draw(Canvas canvas, View target) {
        if (page == null) {
            return;
        }
        root.getLocationInWindow(rootLocation);
        target.getLocationInWindow(targetLocation);
        float scale = scaleOf(target);
        if (scale <= 0f) {
            return;
        }
        int save = canvas.save();
        // A growing menu scales its glass, but not the page behind it.
        canvas.scale(1f / scale, 1f / scale);
        canvas.translate(rootLocation[0] - targetLocation[0], rootLocation[1] - targetLocation[1]);
        canvas.scale(DOWNSCALE, DOWNSCALE);
        canvas.drawRenderNode(page);
        canvas.restoreToCount(save);
    }

    /** The scale of `target` on the screen, with that of the views around it. */
    private float scaleOf(View target) {
        float scale = 1f;
        Object view = target;
        while (view instanceof View current && current != chrome) {
            scale *= current.getScaleX();
            view = current.getParent();
        }
        return scale;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private void recordPage() {
        if (page == null) {
            float radius = (BLUR_DP * root.getResources().getDisplayMetrics().density) / DOWNSCALE;
            page = new RenderNode("nativeNavigationPage");
            page.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }
        page.setPosition(0, 0, shrink(root.getWidth()), shrink(root.getHeight()));
        RecordingCanvas canvas = page.beginRecording();
        try {
            canvas.drawColor(pageColor);
            canvas.scale(1f / DOWNSCALE, 1f / DOWNSCALE);
            drawBelowChrome(canvas);
        } finally {
            page.endRecording();
        }
    }

    private static int shrink(int size) {
        return (size + DOWNSCALE - 1) / DOWNSCALE;
    }

    /**
     * Draws what lies behind the glass. Through the parent, because only a parent draws its
     * children as references to their render nodes; `child.draw` would draw the web page anew.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    private void drawBelowChrome(Canvas canvas) {
        List<View> hidden = new ArrayList<>();
        for (int index = Math.max(0, root.indexOfChild(chrome)); index < root.getChildCount(); index++) {
            View child = root.getChildAt(index);
            if (child.getVisibility() == View.VISIBLE) {
                hidden.add(child);
                // Changes only what this drawing sees, without a new layout or frame.
                child.setTransitionVisibility(View.INVISIBLE);
            }
        }
        try {
            root.draw(canvas);
        } finally {
            for (View child : hidden) {
                child.setTransitionVisibility(View.VISIBLE);
            }
        }
    }

    /** Changes with the size, the page colour and the root's own children, which are recorded by value. */
    private long signature() {
        long signature = webView.getScrollY();
        signature = signature * 31 + root.getWidth() * 4096L + root.getHeight();
        signature = signature * 31 + pageColor;
        for (int index = 0; index < root.getChildCount(); index++) {
            View child = root.getChildAt(index);
            if (child == chrome) {
                break;
            }
            signature = signature * 31 + System.identityHashCode(child);
            signature = signature * 31 + child.getVisibility();
            signature = signature * 31 + Float.floatToIntBits(child.getTranslationX());
            signature = signature * 31 + Float.floatToIntBits(child.getTranslationY());
            signature = signature * 31 + Float.floatToIntBits(child.getAlpha());
        }
        return signature;
    }

    /** A glass view and the place it was last drawn for. */
    private static final class Consumer {

        final View view;
        private final int[] drawnAt = new int[2];
        private final int[] now = new int[2];

        Consumer(View view) {
            this.view = view;
        }

        /** Moving a view does not draw it again, so its glass would keep showing the old place. */
        void follow() {
            view.getLocationInWindow(now);
            if (now[0] != drawnAt[0] || now[1] != drawnAt[1]) {
                drawnAt[0] = now[0];
                drawnAt[1] = now[1];
                view.invalidate();
            }
        }
    }
}
