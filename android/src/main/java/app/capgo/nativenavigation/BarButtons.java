package app.capgo.nativenavigation;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.appcompat.widget.AppCompatTextView;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Builds the glass buttons of the navbar and the toolbar.
 *
 * As on iOS 26, neighbouring icons share one capsule, while a text button and a prominent button
 * each get glass of their own.
 */
final class BarButtons {

    private static final int GROUP_GAP_DP = 8;
    private static final int TITLE_PADDING_DP = 14;
    private static final int TITLE_SIZE_DP = 17;
    private static final int MIN_AREA_DP = 36;
    private static final float DISABLED_ALPHA = 0.32f;
    private static final float BADGE_RING_DP = 1.5f;

    /**
     * Measures of a bar's buttons in dp. An icon in a group takes its own width plus `room`, with
     * `gap` between two of them and `padding` at both ends; alone it gets a circle.
     */
    record Style(int size, int room, int gap, int padding) {}

    private final GlassChrome chrome;
    private final int sizeDp;
    private final Style style;
    private final BiConsumer<View, BarItem> onTap;

    BarButtons(GlassChrome chrome, Style style, BiConsumer<View, BarItem> onTap) {
        this.chrome = chrome;
        this.style = style;
        this.sizeDp = style.size();
        this.onTap = onTap;
    }

    /** Fills `row` with the items in their visual order from left to right. */
    void fill(LinearLayout row, List<BarItem> items) {
        row.removeAllViews();
        LinearLayout sharedContent = null;
        for (BarItem item : items) {
            ChromeIcons.Icon icon = ChromeIcons.from(chrome.getContext(), item.icon());
            boolean standsAlone = icon == null || item.prominent();
            if (standsAlone || sharedContent == null) {
                GlassView glass = new GlassView(chrome);
                LinearLayout content = new LinearLayout(chrome.getContext());
                content.setClipChildren(false);
                glass.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, chrome.px(sizeDp)));
                addGroup(row, glass, standsAlone);
                addButton(content, glass, item, icon);
                sharedContent = standsAlone ? null : content;
                continue;
            }
            addButton(sharedContent, (GlassView) sharedContent.getParent(), item, icon);
            spreadGroup(sharedContent);
        }
    }

    /** Gives the icons of a shared capsule their places; the touch areas meet in the gaps. */
    private void spreadGroup(LinearLayout content) {
        content.setPadding(chrome.px(style.padding()), 0, chrome.px(style.padding()), 0);
        int last = content.getChildCount() - 1;
        for (int index = 0; index <= last; index++) {
            View button = content.getChildAt(index);
            float iconWidth = button.getTag(R.id.cap_native_navigation_icon_width) instanceof Float width ? width : 0f;
            float area = Math.max(MIN_AREA_DP, iconWidth + style.room());
            float before = index == 0 ? 0 : style.gap() / 2f;
            float after = index == last ? 0 : style.gap() / 2f;
            float side = (area - iconWidth) / 2f;
            button.setPadding(chrome.px(before + side), button.getPaddingTop(), chrome.px(after + side), button.getPaddingBottom());
            button.setLayoutParams(new LinearLayout.LayoutParams(chrome.px(before + area + after), chrome.px(sizeDp)));
        }
    }

    /** An empty horizontal row that lets the shadows of its groups show. */
    static LinearLayout makeRow(GlassChrome chrome) {
        LinearLayout row = new LinearLayout(chrome.getContext());
        row.setClipChildren(false);
        row.setClipToPadding(false);
        return row;
    }

    private void addGroup(LinearLayout row, GlassView glass, boolean mayShrink) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, chrome.px(sizeDp));
        params.leftMargin = row.getChildCount() == 0 ? 0 : chrome.px(GROUP_GAP_DP);
        // LinearLayout hands out missing room by weight, so only text gives way.
        params.weight = mayShrink ? 1f : 0f;
        row.addView(glass, params);
    }

    private void addButton(LinearLayout content, GlassView glass, BarItem item, ChromeIcons.Icon icon) {
        View button = makeButton(item, icon);
        if (item.prominent()) {
            glass.setFill(item.tint() == null ? chrome.theme().tint() : item.tint());
        }
        button.setTag(item.id());
        button.setTag(R.id.cap_native_navigation_icon_width, icon == null ? 0f : icon.widthDp());
        button.setEnabled(item.enabled());
        button.setAlpha(item.enabled() ? 1f : DISABLED_ALPHA);
        button.setContentDescription(item.title());
        button.setOnClickListener((view) -> onTap.accept(view, item));
        lightUpOnTouch(button, glass);
        int width = icon == null ? ViewGroup.LayoutParams.WRAP_CONTENT : chrome.px(sizeDp);
        content.addView(button, new LinearLayout.LayoutParams(width, chrome.px(sizeDp)));
    }

    private View makeButton(BarItem item, ChromeIcons.Icon icon) {
        int color = item.prominent() ? Color.WHITE : item.tint() != null ? item.tint() : chrome.theme().label();
        if (icon == null) {
            TextView label = new ButtonText(chrome);
            label.setText(item.title());
            label.setTextColor(color);
            label.setPadding(chrome.px(TITLE_PADDING_DP), 0, chrome.px(TITLE_PADDING_DP), 0);
            return label;
        }
        ImageView image = new ButtonImage(chrome);
        Drawable drawable = icon.drawable().mutate();
        if (icon.template()) {
            drawable.setTintList(ColorStateList.valueOf(color));
        }
        image.setImageDrawable(item.badge() == null ? drawable : badged(drawable, item));
        image.setScaleType(ImageView.ScaleType.FIT_XY);
        int horizontal = Math.round((chrome.px(sizeDp) - chrome.dp(icon.widthDp())) / 2f);
        int vertical = Math.round((chrome.px(sizeDp) - chrome.dp(icon.heightDp())) / 2f);
        image.setPadding(horizontal, vertical, horizontal, vertical);
        return image;
    }

    private Drawable badged(Drawable drawable, BarItem item) {
        Drawable mark = null;
        if (item.hasBadgeMark()) {
            mark = ChromeIcons.builtIn(chrome.getContext(), ChromeIcons.CHECKMARK_BOLD, 12).drawable();
            mark.setTint(Color.WHITE);
        }
        return new BadgedIconDrawable(drawable, item.badge(), mark, chrome.dp(BADGE_RING_DP));
    }

    /** The glass under a button reacts to the finger; the click itself stays the button's. */
    @SuppressLint("ClickableViewAccessibility")
    static void lightUpOnTouch(View button, GlassView glass) {
        button.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && view.isEnabled()) {
                glass.setGlassPressed(true);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                glass.setGlassPressed(false);
            }
            return false;
        });
    }

    /** Text that TalkBack announces as a button. */
    private static final class ButtonText extends AppCompatTextView {

        ButtonText(GlassChrome chrome) {
            super(chrome.getContext());
            setTextSize(TypedValue.COMPLEX_UNIT_PX, chrome.dp(TITLE_SIZE_DP));
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setGravity(Gravity.CENTER);
            setSingleLine(true);
            setEllipsize(TextUtils.TruncateAt.END);
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return Button.class.getName();
        }
    }

    /** An image that TalkBack announces as a button. */
    private static final class ButtonImage extends AppCompatImageView {

        ButtonImage(GlassChrome chrome) {
            super(chrome.getContext());
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(Button.class.getName());
        }
    }
}
