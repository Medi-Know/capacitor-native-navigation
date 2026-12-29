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

/** The text field of the search bar: a magnifier, the input and a button that empties it. */
final class SearchField extends FrameLayout {

    private static final long KEYBOARD_SLIDE_MS = 300;
    private static final int ICON_DP = 20;
    private static final int PADDING_DP = 12;
    private static final int TEXT_DP = 17;
    private static final int CLEAR_DP = 44;
    private static final int CLEAR_DISC_DP = 18;

    private final GlassChrome chrome;
    private final ImageView magnifier;
    private final EditText input;
    private final ImageView clear;

    private final Runnable leaveInput = this::giveFocusBack;

    SearchField(GlassChrome chrome, Consumer<String> onQuery, Consumer<String> onSubmit) {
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
                    onQuery.accept(text.toString());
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
        clear = new ImageView(getContext());
        clear.setContentDescription("Text löschen");
        clear.setOnClickListener((view) -> input.setText(""));

        LayoutParams iconParams = new LayoutParams(chrome.px(ICON_DP), chrome.px(ICON_DP), Gravity.CENTER_VERTICAL);
        iconParams.leftMargin = chrome.px(PADDING_DP);
        addView(magnifier, iconParams);
        LayoutParams inputParams = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        inputParams.leftMargin = chrome.px(PADDING_DP + ICON_DP + 8);
        inputParams.rightMargin = chrome.px(CLEAR_DP);
        addView(input, inputParams);
        addView(clear, new LayoutParams(chrome.px(CLEAR_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
        updateClear();
    }

    /** Takes over the placeholder and the current theme. */
    void style(String placeholder) {
        ChromeTheme theme = chrome.theme();
        Drawable glyph = ChromeIcons.builtIn(getContext(), ChromeIcons.MAGNIFIER, ICON_DP).drawable();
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
        disc.setColor(theme.label());
        disc.setSize(chrome.px(CLEAR_DISC_DP), chrome.px(CLEAR_DISC_DP));
        Drawable cross = ChromeIcons.builtIn(getContext(), ChromeIcons.XMARK, CLEAR_DISC_DP).drawable();
        cross.setTint(theme.dark() ? 0xFF1C1C1E : 0xFFFFFFFF);
        LayerDrawable icon = new LayerDrawable(new Drawable[] { disc, cross });
        int inset = chrome.px(4);
        icon.setLayerInset(1, inset, inset, inset, inset);
        return icon;
    }

    private void updateClear() {
        clear.setVisibility(input.length() > 0 ? VISIBLE : INVISIBLE);
    }

    String query() {
        return input.getText().toString();
    }

    void setQuery(String query) {
        input.setText(query);
        input.setSelection(input.length());
    }

    void beginEditing() {
        input.removeCallbacks(leaveInput);
        input.requestFocus();
        // The input connection exists only once the focus change has been handled.
        input.post(() -> keyboard().showSoftInput(input, 0));
    }

    void endEditing() {
        if (!input.hasFocus()) {
            return;
        }
        keyboard().hideSoftInputFromWindow(input.getWindowToken(), 0);
        leaveEditing();
    }

    /** Gives the focus back to the page once the keyboard, which is closing by itself, is gone. */
    void leaveEditing() {
        // Moved at once, the focus would turn the sliding keyboard into that of the page.
        input.removeCallbacks(leaveInput);
        input.postDelayed(leaveInput, KEYBOARD_SLIDE_MS);
    }

    private void giveFocusBack() {
        if (input.hasFocus() && !chrome.isKeyboardOpen() && !chrome.isKeyboardMoving()) {
            input.clearFocus();
            chrome.focusPage();
        }
    }

    /** Empties the field and tells the page, unless it is empty already. */
    void clear() {
        if (input.length() > 0) {
            input.setText("");
        }
    }

    private InputMethodManager keyboard() {
        return (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
    }
}
