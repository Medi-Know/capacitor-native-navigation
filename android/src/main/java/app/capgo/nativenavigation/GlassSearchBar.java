package app.capgo.nativenavigation;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import com.getcapacitor.JSObject;

/**
 * The search field that takes the navbar's place while the search tab is selected, with the X that
 * leaves search beside it.
 *
 * It appears at the right, where the navbar's buttons were, and widens to the left while the X
 * comes out of its right end, as the field of iOS does.
 */
@SuppressLint("ViewConstructor")
final class GlassSearchBar extends ViewGroup {

    private static final int HEIGHT_DP = 44;
    static final int MARGIN_DP = 16;
    private static final int GAP_DP = 12;
    private static final int CROSS_DP = 25;
    /** Share of the bar's width the field starts with. */
    private static final float START_SHARE = 0.62f;
    private static final long OPEN_MS = 360;

    private final GlassChrome chrome;
    private final GlassView glass;
    private final SearchField field;
    private final GlassView cancel;
    private final ImageView cross;
    private float open = 0f;
    private boolean isOpen = false;
    private ValueAnimator opening;

    GlassSearchBar(GlassChrome chrome, Runnable onCancel) {
        super(chrome.getContext());
        this.chrome = chrome;
        setClipChildren(false);
        // Not GONE: a view needs its size to take the focus in the moment it appears.
        setVisibility(INVISIBLE);

        cancel = new GlassView(chrome);
        cross = new ImageView(getContext());
        cross.setScaleType(ImageView.ScaleType.CENTER);
        cross.setContentDescription("Suche schließen");
        cross.setOnClickListener((view) -> onCancel.run());
        BarButtons.lightUpOnTouch(cross, cancel);
        cancel.addView(cross, matchParent());
        addView(cancel);

        glass = new GlassView(chrome);
        field = new SearchField(
            chrome,
            (query) -> chrome.emit("searchQueryChanged", new JSObject().put("query", query)),
            (query) -> chrome.emit("searchSubmit", new JSObject().put("query", query))
        );
        glass.addView(field, matchParent());
        addView(glass);
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
    }

    /** Takes over the placeholder and the current theme. */
    void style(String placeholder) {
        field.style(placeholder);
        Drawable glyph = ChromeIcons.builtIn(getContext(), ChromeIcons.XMARK, CROSS_DP).drawable();
        glyph.setTint(chrome.theme().label());
        cross.setImageDrawable(glyph);
    }

    /** Shows or hides the field; the keyboard comes only through {@link #beginEditing}. */
    void setOpen(boolean next) {
        if (isOpen == next) {
            return;
        }
        isOpen = next;
        if (opening != null) {
            opening.cancel();
        }
        if (!next) {
            field.endEditing();
            setVisibility(INVISIBLE);
            return;
        }
        setVisibility(VISIBLE);
        opening = ValueAnimator.ofFloat(0f, 1f).setDuration(OPEN_MS);
        opening.setInterpolator(new PathInterpolator(0.3f, 0.8f, 0.3f, 1f));
        opening.addUpdateListener((animation) -> {
            open = (float) animation.getAnimatedValue();
            requestLayout();
        });
        opening.start();
    }

    String query() {
        return field.query();
    }

    void setQuery(String query) {
        field.setQuery(query);
    }

    void beginEditing() {
        field.beginEditing();
    }

    void endEditing() {
        field.endEditing();
    }

    void leaveEditing() {
        field.leaveEditing();
    }

    /** Empties the field and tells the page. */
    void clear() {
        field.clear();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = chrome.px(HEIGHT_DP);
        float room = width - chrome.searchStart(width) - chrome.dp(MARGIN_DP);
        float start = room * START_SHARE;
        float full = room - height - chrome.dp(GAP_DP);
        measureExactly(glass, Math.round(start + (full - start) * open), height);
        measureExactly(cancel, height, height);
        setMeasuredDimension(width, height);
    }

    private static void measureExactly(View view, int width, int height) {
        view.measure(
            MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        );
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int end = r - l - chrome.px(MARGIN_DP);
        cancel.layout(end - cancel.getMeasuredWidth(), 0, end, cancel.getMeasuredHeight());
        cancel.setAlpha(Math.max(0f, 2f * open - 1f));
        int fieldEnd = Math.round(end - (cancel.getMeasuredWidth() + chrome.dp(GAP_DP)) * open);
        glass.layout(fieldEnd - glass.getMeasuredWidth(), 0, fieldEnd, glass.getMeasuredHeight());
    }
}
