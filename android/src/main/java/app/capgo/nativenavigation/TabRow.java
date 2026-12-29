package app.capgo.nativenavigation;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Region;
import android.os.Build;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The tabs over the bar's glass and the pill behind the selected one.
 *
 * As on iOS the pill turns into a clear drop while it is touched or on its way: it swells beyond
 * the bar, and whatever lies inside it is larger and in the tint. It can be dragged and settles on
 * the tab under the finger. Folded, the row shows the selected tab and search in two circles.
 */
@SuppressLint("ViewConstructor")
final class TabRow extends ViewGroup {

    private static final float PILL_INSET_DP = 4f;
    private static final float PILL_SWELL_X_DP = 7f;
    private static final float PILL_SWELL_Y_DP = 6f;
    private static final float PILL_MAGNIFY = 0.12f;
    /** How far a pill reaches over the tabs beside its own. */
    private static final float PILL_OVERLAP_DP = 10f;
    private static final float LABEL_PADDING_DP = 23.3f;
    /** Room around a word in a bar at the top; there the pill covers just that. */
    private static final float TOP_LABEL_PADDING_DP = 32f;
    private static final float FOCUS_RING_DP = 2f;
    private static final long SLIDE_MS = 260;
    private static final long PRESS_MS = 130;
    private static final long RELEASE_MS = 260;

    /** A tab of the bar. */
    record Tab(
        String id,
        String title,
        ChromeIcons.Icon icon,
        ChromeIcons.Icon selectedIcon,
        String badge,
        boolean enabled,
        boolean isSearch
    ) {}

    /** What `setTabbar` may colour. */
    record TabColors(int tint, int inactive, int pill, int badge, int badgeText, boolean showsLabels, boolean showsIcons) {}

    private final GlassChrome chrome;
    private final IntConsumer onSelect;
    private final Runnable onFocus;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pill = new Path();
    private List<Tab> tabs = List.of();
    private TabColors colors;
    private int selected = 0;
    /** Position of the pill in tabs, so it survives a change of the row's size. */
    private float pillPosition = 0f;
    private float slideTarget = 0f;
    private float press = 0f;
    private boolean isHeld = false;
    private ValueAnimator slide;
    private ValueAnimator pressAnimation;
    private float barLeft = 0f;
    private float barWidth = 0f;
    private boolean isTop = false;
    private float fold = 0f;
    private float circleInset = 0f;
    private float[] centers = new float[0];
    private float[] widths = new float[0];

    /** @param onFocus Runs when the keyboard's focus reaches a tab. */
    TabRow(GlassChrome chrome, IntConsumer onSelect, Runnable onFocus) {
        super(chrome.getContext());
        this.chrome = chrome;
        this.onSelect = onSelect;
        this.onFocus = onFocus;
        setWillNotDraw(false);
        setClipChildren(false);
    }

    /** Rebuilds the tabs. The pill slides only through {@link #select}. */
    void setTabs(List<Tab> newTabs, TabColors newColors) {
        tabs = List.copyOf(newTabs);
        colors = newColors;
        removeAllViews();
        for (int index = 0; index < tabs.size(); index++) {
            int position = index;
            TabCell cell = new TabCell(chrome, tabs.get(index), colors);
            // For TalkBack and keyboards; fingers are handled by the row as a whole.
            cell.setOnClickListener((view) -> onSelect.accept(position));
            cell.setOnFocusChangeListener((view, hasFocus) -> {
                if (hasFocus) {
                    onFocus.run();
                }
                invalidate();
            });
            cell.setTop(isTop);
            addView(cell);
        }
        selected = Math.max(0, Math.min(selected, tabs.size() - 1));
        placeTabs();
        markSelected();
        requestLayout();
        invalidate();
    }

    /** Whether the bar stands at the top, where the tabs are words of their own width. */
    void setTop(boolean top) {
        if (isTop == top) {
            return;
        }
        isTop = top;
        for (int index = 0; index < getChildCount(); index++) {
            ((TabCell) getChildAt(index)).setTop(top);
        }
        placeTabs();
        requestLayout();
        invalidate();
    }

    /** Width a bar at the top takes when nothing limits it. */
    float topWidth() {
        float width = 2 * chrome.dp(PILL_INSET_DP);
        for (float label : labelWidths()) {
            width += label + chrome.dp(TOP_LABEL_PADDING_DP);
        }
        return width;
    }

    private float[] labelWidths() {
        float[] labels = new float[getChildCount()];
        for (int index = 0; index < labels.length; index++) {
            labels[index] = ((TabCell) getChildAt(index)).labelWidth();
        }
        return labels;
    }

    private float pillOverlap() {
        return isTop ? 0f : PILL_OVERLAP_DP;
    }

    /** The bar's place in this view while it is not folded. */
    void setBar(float left, float width) {
        if (barLeft == left && barWidth == width) {
            return;
        }
        barLeft = left;
        barWidth = width;
        placeTabs();
        requestLayout();
    }

    /**
     * Folds the row towards its two circles.
     *
     * @param amount 0 for the full bar, 1 for the circles.
     * @param circleCenter Distance of a circle's centre from the view's side.
     */
    void setFold(float amount, float circleCenter) {
        fold = amount;
        circleInset = circleCenter;
        invalidate();
    }

    private void placeTabs() {
        int count = getChildCount();
        float[] labels = labelWidths();
        float inset = chrome.dp(PILL_INSET_DP + pillOverlap());
        float room = Math.max(0f, barWidth - 2 * inset);
        widths = isTop ? TabSpacing.natural(labels, room) : TabSpacing.widths(labels, room, chrome.dp(LABEL_PADDING_DP));
        centers = new float[count];
        float x = barLeft + inset;
        for (int index = 0; index < count; index++) {
            centers[index] = x + widths[index] / 2f;
            x += widths[index];
        }
    }

    /** Moves the pill to `index`. */
    void select(int index, boolean animated) {
        selected = Math.max(0, Math.min(index, tabs.size() - 1));
        markSelected();
        slidePillTo(selected, animated);
    }

    private void markSelected() {
        for (int index = 0; index < getChildCount(); index++) {
            getChildAt(index).setSelected(index == selected);
        }
    }

    private void slidePillTo(float target, boolean animated) {
        if (slide != null && slide.isRunning() && animated && slideTarget == target) {
            return;
        }
        if (slide != null) {
            slide.cancel();
        }
        slideTarget = target;
        if (!animated || pillPosition == target) {
            pillPosition = target;
            invalidate();
            return;
        }
        slide = ValueAnimator.ofFloat(pillPosition, target).setDuration(SLIDE_MS);
        slide.setInterpolator(new PathInterpolator(0.3f, 0.6f, 0.2f, 1f));
        slide.addUpdateListener((animation) -> {
            pillPosition = (float) animation.getAnimatedValue();
            invalidate();
        });
        slide.start();
    }

    // --- Drawing ---

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (tabs.isEmpty() || centers.length != tabs.size()) {
            return;
        }
        if (fold > 0f) {
            drawFolded(canvas);
            return;
        }
        shapePill();
        drawPill(canvas);
        int outside = canvas.save();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            canvas.clipOutPath(pill);
        } else {
            canvas.clipPath(pill, Region.Op.DIFFERENCE);
        }
        drawTabs(canvas, false);
        canvas.restoreToCount(outside);

        int inside = canvas.save();
        canvas.clipPath(pill);
        float scale = 1f + PILL_MAGNIFY * press;
        canvas.scale(scale, scale, along(centers), getHeight() / 2f);
        drawTabs(canvas, true);
        canvas.restoreToCount(inside);
        drawFocus(canvas);
    }

    /** The cells never draw themselves, so the mark of a keyboard's focus is drawn here. */
    private void drawFocus(Canvas canvas) {
        int focused = indexOfChild(getFocusedChild());
        if (focused < 0) {
            return;
        }
        float half = widths[focused] / 2f + chrome.dp(pillOverlap());
        float inset = chrome.dp(PILL_INSET_DP);
        float radius = getHeight() / 2f - inset;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(chrome.dp(FOCUS_RING_DP));
        paint.setColor(colors.tint());
        float left = centers[focused] - half;
        canvas.drawRoundRect(left, inset, left + 2 * half, getHeight() - inset, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawTabs(Canvas canvas, boolean isActive) {
        for (int index = 0; index < tabs.size(); index++) {
            ((TabCell) getChildAt(index)).paint(canvas, centers[index], 0f, 1f, isActive);
        }
    }

    /** On the way to the circles only the selected tab and search stay; the pill fades. */
    private void drawFolded(Canvas canvas) {
        float rest = Math.max(0f, 1f - 2.5f * fold);
        if (rest > 0f) {
            shapePill();
            paint.setColor(ChromeTheme.fade(colors.pill(), rest));
            canvas.drawPath(pill, paint);
        }
        for (int index = 0; index < tabs.size(); index++) {
            TabCell cell = (TabCell) getChildAt(index);
            if (index == selected) {
                cell.paint(canvas, towards(centers[index], circleInset), fold, 1f, true);
            } else if (cell.tab().isSearch()) {
                cell.paint(canvas, towards(centers[index], getWidth() - circleInset), fold, 1f, false);
            } else if (rest > 0f) {
                cell.paint(canvas, towards(centers[index], circleInset), fold, rest, false);
            }
        }
    }

    private float towards(float x, float target) {
        return x + (target - x) * fold;
    }

    /** A per-tab value at the place the pill has between two tabs. */
    private float along(float[] values) {
        int from = Math.max(0, Math.min((int) pillPosition, values.length - 1));
        int to = Math.min(from + 1, values.length - 1);
        return values[from] + (values[to] - values[from]) * (pillPosition - from);
    }

    private void shapePill() {
        float half = along(widths) / 2f + chrome.dp(pillOverlap() + PILL_SWELL_X_DP * press);
        float inset = chrome.dp(PILL_INSET_DP - (PILL_INSET_DP + PILL_SWELL_Y_DP) * press);
        float center = along(centers);
        float radius = getHeight() / 2f - inset;
        pill.rewind();
        pill.addRoundRect(center - half, inset, center + half, getHeight() - inset, radius, radius, Path.Direction.CW);
    }

    private void drawPill(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ChromeTheme.fade(colors.pill(), 1f - press));
        canvas.drawPath(pill, paint);
        if (press <= 0f) {
            return;
        }
        boolean isDark = chrome.theme().dark();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            paint.setColor(0xFF000000);
            paint.setShadowLayer(chrome.dp(8), 0, chrome.dp(3), ChromeTheme.fade(0x40000000, press));
            int save = canvas.save();
            canvas.clipOutPath(pill);
            canvas.drawPath(pill, paint);
            canvas.restoreToCount(save);
            paint.clearShadowLayer();
        }
        paint.setColor(ChromeTheme.fade(isDark ? 0x26FFFFFF : 0x8CFFFFFF, press));
        canvas.drawPath(pill, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(chrome.dp(1.2f));
        paint.setColor(ChromeTheme.fade(isDark ? 0x66FFFFFF : 0xE6FFFFFF, press));
        canvas.drawPath(pill, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    // --- Touch ---

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return true;
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                // Folded, the circles take their own touches.
                if (tabs.isEmpty() || fold > 0f || x < barLeft || x > barLeft + barWidth) {
                    return false;
                }
                hold(true);
                slidePillTo(indexAt(x), true);
            }
            case MotionEvent.ACTION_MOVE -> {
                if (isHeld && event.getEventTime() - event.getDownTime() > SLIDE_MS) {
                    slidePillTo(positionAt(x), false);
                }
            }
            case MotionEvent.ACTION_UP -> {
                choose(indexAt(x));
                hold(false);
            }
            case MotionEvent.ACTION_CANCEL -> {
                select(selected, true);
                hold(false);
            }
            default -> {}
        }
        return true;
    }

    private void choose(int index) {
        if (tabs.get(index).enabled()) {
            slidePillTo(index, true);
            onSelect.accept(index);
        } else {
            select(selected, true);
        }
    }

    private int indexAt(float x) {
        int nearest = 0;
        for (int index = 1; index < centers.length; index++) {
            if (Math.abs(centers[index] - x) < Math.abs(centers[nearest] - x)) {
                nearest = index;
            }
        }
        return nearest;
    }

    /** The pill position whose centre is at `x`. */
    private float positionAt(float x) {
        for (int index = 0; index + 1 < centers.length; index++) {
            if (x <= centers[index + 1]) {
                return index + Math.max(0f, (x - centers[index]) / (centers[index + 1] - centers[index]));
            }
        }
        return centers.length - 1f;
    }

    /** Turns the pill into the drop while a finger holds it, and back once it has arrived. */
    private void hold(boolean held) {
        isHeld = held;
        if (pressAnimation != null) {
            pressAnimation.cancel();
        }
        pressAnimation = ValueAnimator.ofFloat(press, held ? 1f : 0f).setDuration(held ? PRESS_MS : RELEASE_MS);
        if (!held && slide != null && slide.isRunning()) {
            // A quick tap ends before the drop has formed: let it travel first.
            pressAnimation = ValueAnimator.ofFloat(press, 1f, 1f, 0f).setDuration(SLIDE_MS + RELEASE_MS / 2);
        }
        pressAnimation.addUpdateListener((animation) -> {
            press = (float) animation.getAnimatedValue();
            invalidate();
        });
        pressAnimation.start();
    }

    // --- Layout ---

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height = MeasureSpec.getSize(heightMeasureSpec);
        for (int index = 0; index < getChildCount(); index++) {
            getChildAt(index)
                .measure(
                    MeasureSpec.makeMeasureSpec(Math.max(0, Math.round(widths[index])), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
                );
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int index = 0; index < getChildCount(); index++) {
            int left = Math.round(centers[index] - widths[index] / 2f);
            getChildAt(index).layout(left, 0, left + getChildAt(index).getMeasuredWidth(), b - t);
        }
    }
}
