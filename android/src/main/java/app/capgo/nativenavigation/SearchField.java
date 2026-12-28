package app.capgo.nativenavigation;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.util.function.Consumer;

/**
 * The search tab: a magnifier that opens into a text field.
 *
 * {@link #setOpenness} runs from 0, the round tab button, to 1, the field.
 */
final class SearchField extends FrameLayout {

    private static final int ICON_DP = 20;
    private static final int PADDING_DP = 16;
    private static final int TEXT_DP = 17;
    private static final int CLEAR_DP = 44;
    private static final int CLEAR_DISC_DP = 18;

    private final GlassChrome chrome;
    private final ImageView magnifier;
    private final EditText input;
    private final ImageView clear;
    private float openness = 0f;
    private boolean isSilent = false;

    SearchField(GlassChrome chrome, Consumer<String> onQuery, Consumer<String> onSubmit, Consumer<Boolean> onFocus) {
        super(chrome.getContext());
        this.chrome = chrome;
        magnifier = new ImageView(getContext());
        magnifier.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        input = new EditText(getContext());
        input.setBackground(null);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, chrome.dp(TEXT_DP));
        input.setPadding(0, 0, 0, 0);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.addTextChangedListener(
            new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence text, int start, int before, int count) {}

                @Override
                public void afterTextChanged(Editable text) {
                    updateClear();
                    if (!isSilent) {
                        onQuery.accept(text.toString());
                    }
                }
            }
        );
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH && action != EditorInfo.IME_NULL) {
                return false;
            }
            onSubmit.accept(input.getText().toString());
            endEditing();
            return true;
        });
        input.setOnFocusChangeListener((view, hasFocus) -> onFocus.accept(hasFocus));
        clear = new ImageView(getContext());
        clear.setContentDescription("Text löschen");
        clear.setOnClickListener((view) -> input.setText(""));

        addView(magnifier, new LayoutParams(chrome.px(ICON_DP), chrome.px(ICON_DP), Gravity.CENTER_VERTICAL));
        LayoutParams inputParams = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        inputParams.leftMargin = chrome.px(PADDING_DP + ICON_DP + 8);
        inputParams.rightMargin = chrome.px(CLEAR_DP);
        addView(input, inputParams);
        addView(clear, new LayoutParams(chrome.px(CLEAR_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
        setOpenness(0f);
    }

    /** Takes over the tab's icon, its placeholder and the current theme. */
    void style(ChromeIcons.Icon icon, String placeholder) {
        ChromeTheme theme = chrome.theme();
        Drawable glyph = (icon == null ? ChromeIcons.builtIn(getContext(), ChromeIcons.MAGNIFIER, ICON_DP) : icon).drawable().mutate();
        glyph.setTint(theme.label());
        magnifier.setImageDrawable(glyph);
        input.setHint(placeholder);
        input.setHintTextColor(theme.secondaryLabel());
        input.setTextColor(theme.label());
        clear.setImageDrawable(makeClearIcon(theme));
        int side = (chrome.px(CLEAR_DP) - chrome.px(CLEAR_DISC_DP)) / 2;
        clear.setPadding(side, 0, side, 0);
        clear.setScaleType(ImageView.ScaleType.FIT_CENTER);
    }

    private Drawable makeClearIcon(ChromeTheme theme) {
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(theme.secondaryLabel());
        disc.setSize(chrome.px(CLEAR_DISC_DP), chrome.px(CLEAR_DISC_DP));
        Drawable cross = ChromeIcons.builtIn(getContext(), ChromeIcons.XMARK, CLEAR_DISC_DP).drawable();
        cross.setTint(theme.dark() ? 0xFF1C1C1E : 0xFFFFFFFF);
        LayerDrawable icon = new LayerDrawable(new Drawable[] { disc, cross });
        int inset = chrome.px(4);
        icon.setLayerInset(1, inset, inset, inset, inset);
        return icon;
    }

    void setOpenness(float value) {
        openness = value;
        input.setAlpha(value);
        // Hiding a focused view takes its focus, and the morph starts at 0 with the focus just set.
        input.setVisibility(value > 0f || input.hasFocus() ? VISIBLE : INVISIBLE);
        updateClear();
        placeMagnifier();
    }

    private void updateClear() {
        clear.setVisibility(openness > 0.5f && input.length() > 0 ? VISIBLE : INVISIBLE);
    }

    private void placeMagnifier() {
        float closed = (getWidth() - chrome.px(ICON_DP)) / 2f;
        magnifier.setTranslationX(closed + (chrome.dp(PADDING_DP) - closed) * openness);
    }

    /**
     * Closed, the margins leave the input no width, and Android gives no focus to a view without a
     * size. One pixel is enough for the tap that opens the field to focus it right away.
     */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (input.getMeasuredWidth() == 0) {
            input.measure(
                MeasureSpec.makeMeasureSpec(1, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY)
            );
        }
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        placeMagnifier();
    }

    boolean isEditing() {
        return input.hasFocus();
    }

    void beginEditing() {
        input.setVisibility(VISIBLE);
        input.requestFocus();
        // The input connection exists only once the focus change has been handled.
        input.post(() -> keyboard().showSoftInput(input, 0));
    }

    void endEditing() {
        if (!input.hasFocus()) {
            return;
        }
        keyboard().hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
        chrome.focusPage();
    }

    /** Empties the field; `silently` spares the page a query it did not ask for. */
    void reset(boolean silently) {
        if (input.length() == 0) {
            return;
        }
        isSilent = silently;
        input.setText("");
        isSilent = false;
    }

    private InputMethodManager keyboard() {
        return (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
    }
}
