package app.capgo.nativenavigation;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The tabs inside the capsule with the pill behind the selected one. The pill can be dragged from
 * tab to tab, as on iOS 26, and settles on the tab under the finger.
 */
@SuppressLint("ViewConstructor")
final class TabRow extends ViewGroup {

    private static final float PILL_INSET_DP = 4f;
    private static final float PRESSED_PILL_INSET_DP = -2f;
    private static final int LABEL_DP = 11;
    private static final int BADGE_DP = 17;
    private static final float DISABLED_ALPHA = 0.35f;
    private static final long SLIDE_MS = 320;
    private static final long PRESS_MS = 160;

    /** A tab of the capsule. */
    record Tab(String id, String title, ChromeIcons.Icon icon, ChromeIcons.Icon selectedIcon, String badge, boolean enabled) {}

    private final GlassChrome chrome;
    private final IntConsumer onSelect;
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Tab> tabs = List.of();
    private TabColors colors;
    private int selected = -1;
    /** Position of the pill in tab widths, so it survives a change of the row's size. */
    private float pillPosition = 0f;
    private float press = 0f;
    private ValueAnimator slide;
    private ValueAnimator pressAnimation;

    /** What `setTabbar` may colour. */
    record TabColors(int tint, int inactive, int pill, int badge, int badgeText, boolean showsLabels, boolean showsIcons) {}

    TabRow(GlassChrome chrome, IntConsumer onSelect) {
        super(chrome.getContext());
        this.chrome = chrome;
        this.onSelect = onSelect;
        setWillNotDraw(false);
        setClipChildren(false);
    }

    /** Rebuilds the tabs. The pill slides only through {@link #select}. */
    void setTabs(List<Tab> newTabs, TabColors newColors) {
        tabs = List.copyOf(newTabs);
        colors = newColors;
        removeAllViews();
        for (int index = 0; index < tabs.size(); index++) {
            addView(makeTab(index));
        }
        requestLayout();
        invalidate();
    }

    int selected() {
        return selected;
    }

    /** Moves the pill to `index`; -1 hides it, for the search tab outside the capsule. */
    void select(int index, boolean animated) {
        int previous = selected;
        selected = index;
        if (previous != index) {
            restyle(previous);
            restyle(index);
        }
        if (index < 0) {
            invalidate();
            return;
        }
        slidePillTo(index, animated && previous >= 0);
    }

    private void slidePillTo(float target, boolean animated) {
        if (slide != null) {
            slide.cancel();
        }
        if (!animated || pillPosition == target) {
            pillPosition = target;
            invalidate();
            return;
        }
        slide = ValueAnimator.ofFloat(pillPosition, target).setDuration(SLIDE_MS);
        slide.setInterpolator(new PathInterpolator(0.3f, 1.2f, 0.4f, 1f));
        slide.addUpdateListener((animation) -> {
            pillPosition = (float) animation.getAnimatedValue();
            invalidate();
        });
        slide.start();
    }

    private void restyle(int index) {
        if (index < 0 || index >= getChildCount()) {
            return;
        }
        removeViewAt(index);
        addView(makeTab(index), index);
    }

    private View makeTab(int index) {
        Tab tab = tabs.get(index);
        boolean isSelected = index == selected;
        int color = isSelected ? colors.tint() : colors.inactive();
        FrameLayout frame = new FrameLayout(getContext());
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        ChromeIcons.Icon icon = isSelected && tab.selectedIcon() != null ? tab.selectedIcon() : tab.icon();
        if (colors.showsIcons() && icon != null) {
            content.addView(makeIcon(icon, color));
        }
        if (colors.showsLabels()) {
            content.addView(makeLabel(tab.title(), color));
        }
        frame.addView(content, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (tab.badge() != null && !tab.badge().isEmpty() && !"0".equals(tab.badge())) {
            frame.addView(makeBadge(tab.badge()));
        }
        frame.setAlpha(tab.enabled() ? 1f : DISABLED_ALPHA);
        frame.setEnabled(tab.enabled());
        frame.setSelected(isSelected);
        frame.setContentDescription(tab.badge() == null ? tab.title() : tab.title() + ", " + tab.badge());
        // For TalkBack and keyboards; fingers are handled by the row as a whole.
        frame.setOnClickListener((view) -> onSelect.accept(index));
        return frame;
    }

    private View makeIcon(ChromeIcons.Icon icon, int color) {
        ImageView image = new ImageView(getContext());
        Drawable drawable = icon.drawable().getConstantState() == null
            ? icon.drawable()
            : icon.drawable().getConstantState().newDrawable(getResources()).mutate();
        if (icon.template()) {
            drawable.setTintList(ColorStateList.valueOf(color));
        }
        image.setImageDrawable(drawable);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int height = chrome.px(icon.heightDp());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(chrome.px(icon.widthDp()), height);
        params.topMargin = chrome.px(2);
        params.bottomMargin = colors.showsLabels() ? chrome.px(5) : chrome.px(2);
        image.setLayoutParams(params);
        return image;
    }

    private View makeLabel(String title, int color) {
        TextView label = new TextView(getContext());
        label.setText(title);
        label.setTextColor(color);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, chrome.dp(LABEL_DP));
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setIncludeFontPadding(false);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    private View makeBadge(String text) {
        TextView badge = new TextView(getContext());
        badge.setText(text);
        badge.setTextColor(colors.badgeText());
        badge.setTextSize(TypedValue.COMPLEX_UNIT_PX, chrome.dp(11));
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setGravity(Gravity.CENTER);
        badge.setIncludeFontPadding(false);
        badge.setMinWidth(chrome.px(BADGE_DP));
        badge.setPadding(chrome.px(5), 0, chrome.px(5), 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(colors.badge());
        background.setCornerRadius(chrome.dp(BADGE_DP) / 2f);
        badge.setBackground(background);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT,
            chrome.px(BADGE_DP),
            Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        params.topMargin = chrome.px(5);
        badge.setLayoutParams(params);
        badge.setTranslationX(chrome.dp(13));
        return badge;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (selected < 0 || tabs.isEmpty()) {
            return;
        }
        float tabWidth = getWidth() / (float) tabs.size();
        float inset = chrome.dp(PILL_INSET_DP + (PRESSED_PILL_INSET_DP - PILL_INSET_DP) * press);
        float left = pillPosition * tabWidth + inset;
        float right = (pillPosition + 1) * tabWidth - inset;
        float radius = getHeight() / 2f - inset;
        pillPaint.setColor(colors.pill());
        canvas.drawRoundRect(left, inset, right, getHeight() - inset, radius, radius, pillPaint);
        if (press > 0f) {
            pillPaint.setColor(Color.argb(Math.round(press * (chrome.theme().dark() ? 24 : 110)), 255, 255, 255));
            canvas.drawRoundRect(left, inset, right, getHeight() - inset, radius, radius, pillPaint);
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return true;
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        if (tabs.isEmpty()) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                setPressed(true);
                if (selected >= 0) {
                    slidePillTo(clampedPosition(event.getX()), true);
                }
            }
            case MotionEvent.ACTION_MOVE -> {
                if (selected >= 0 && event.getEventTime() - event.getDownTime() > SLIDE_MS / 2) {
                    slidePillTo(clampedPosition(event.getX()), false);
                }
            }
            case MotionEvent.ACTION_UP -> {
                setPressed(false);
                choose(indexAt(event.getX()));
            }
            case MotionEvent.ACTION_CANCEL -> {
                setPressed(false);
                select(selected, true);
            }
            default -> {}
        }
        return true;
    }

    private void choose(int index) {
        if (tabs.get(index).enabled()) {
            onSelect.accept(index);
        } else {
            select(selected, true);
        }
    }

    private int indexAt(float x) {
        return Math.max(0, Math.min(tabs.size() - 1, (int) (x * tabs.size() / Math.max(1, getWidth()))));
    }

    private float clampedPosition(float x) {
        float centered = (x * tabs.size()) / Math.max(1, getWidth()) - 0.5f;
        return Math.max(0f, Math.min(tabs.size() - 1f, centered));
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        if (pressAnimation != null) {
            pressAnimation.cancel();
        }
        pressAnimation = ValueAnimator.ofFloat(press, pressed ? 1f : 0f).setDuration(PRESS_MS);
        pressAnimation.addUpdateListener((animation) -> {
            press = (float) animation.getAnimatedValue();
            invalidate();
        });
        pressAnimation.start();
    }

    @Override
    protected void dispatchSetPressed(boolean pressed) {
        // The pill shows the press; the tabs themselves stay as they are.
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int tabWidth = width / Math.max(1, getChildCount());
        for (int index = 0; index < getChildCount(); index++) {
            getChildAt(index)
                .measure(
                    MeasureSpec.makeMeasureSpec(tabWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
                );
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int index = 0; index < getChildCount(); index++) {
            View child = getChildAt(index);
            int left = (index * (r - l)) / getChildCount();
            child.layout(left, 0, left + child.getMeasuredWidth(), b - t);
        }
    }
}
