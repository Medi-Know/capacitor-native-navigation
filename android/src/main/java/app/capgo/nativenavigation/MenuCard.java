package app.capgo.nativenavigation;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import java.util.List;
import java.util.function.BiConsumer;

/** The glass card of one menu level with its rows, in the measures of a UIMenu on iOS 27. */
@SuppressLint("ViewConstructor")
final class MenuCard extends FrameLayout {

    private static final int WIDTH_DP = 250;
    private static final float MAX_WIDENING = 1.4f;
    private static final int ROW_DP = 42;
    private static final int CORNER_DP = 34;
    private static final int PADDING_DP = 10;
    private static final int ICON_CENTER_DP = 40;
    private static final int TEXT_START_DP = 64;
    /** Room the tick takes before the icons of a menu that has one. */
    private static final int TICK_ROOM_DP = 14;
    private static final int TICK_CENTER_DP = 27;
    private static final int END_DP = 25;
    private static final int ICON_BOX_DP = 24;
    private static final float ICON_LIMIT_DP = 17.5f;
    private static final int TEXT_SP = 17;
    private static final int TITLE_SP = 13;
    private static final int TITLE_ROW_DP = 36;
    private static final float DISABLED_ALPHA = 0.35f;
    private static final float CLOSED_SCALE = 0.2f;
    private static final float BEHIND_SCALE = 0.96f;
    private static final float BEHIND_ALPHA = 0.45f;
    private static final long OPEN_MS = 300;
    private static final long CLOSE_MS = 180;

    private final GlassChrome chrome;
    private final GlassView glass;
    private final LinearLayout rows;

    MenuCard(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        setClipChildren(false);
        // Keeps taps between the rows from reaching the closing area behind the card.
        setClickable(true);
        rows = new LinearLayout(getContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, chrome.px(PADDING_DP), 0, chrome.px(PADDING_DP));
        ScrollView scroll = new ScrollView(getContext());
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        scroll.setClipToOutline(true);
        scroll.setOutlineProvider(
            new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), chrome.dp(CORNER_DP));
                }
            }
        );
        glass = new GlassView(chrome);
        glass.setMenuMaterial();
        glass.setCornerRadius(chrome.dp(CORNER_DP));
        glass.addView(scroll);
        addView(glass);
    }

    /** The width of a card in px; it grows with the system's text size, so words stay whole. */
    static int width(GlassChrome chrome) {
        float textScale = chrome.getResources().getConfiguration().fontScale;
        return chrome.px(WIDTH_DP * Math.max(1f, Math.min(textScale, MAX_WIDENING)));
    }

    /** Shows `entries`, under a header that leads back when `parent` is given. */
    void fill(BarItem parent, List<BarItem> entries, BiConsumer<View, BarItem> onTap, Runnable onBack) {
        rows.removeAllViews();
        if (parent != null) {
            addHeader(parent, onBack);
        }
        boolean hasTicks = entries.stream().anyMatch(BarItem::checked);
        for (BarItem entry : entries) {
            View row = makeRow(entry, hasTicks);
            row.setOnClickListener((view) -> onTap.accept(view, entry));
            rows.addView(row);
        }
    }

    /** Puts a small grey title above the entries. */
    void addTitle(String text) {
        TextView title = new TextView(getContext());
        title.setText(text);
        title.setTextColor(chrome.theme().secondaryLabel());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, TITLE_SP);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(chrome.px(TICK_CENTER_DP), 0, chrome.px(END_DP), 0);
        title.setMinHeight(chrome.px(TITLE_ROW_DP));
        rows.addView(title, 0);
    }

    View firstRow() {
        return rows.getChildAt(0);
    }

    /** Grows the card out of the point its pivot marks. */
    void grow() {
        animate().cancel();
        rows.setAlpha(1f);
        setScaleX(CLOSED_SCALE);
        setScaleY(CLOSED_SCALE);
        setAlpha(0f);
        setVisibility(VISIBLE);
        animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setInterpolator(new PathInterpolator(0.2f, 1.1f, 0.35f, 1f))
            .setDuration(OPEN_MS)
            .withEndAction(null)
            .start();
    }

    /** Shrinks the card back to its pivot. */
    void shrink(Runnable onDone) {
        animate()
            .scaleX(CLOSED_SCALE)
            .scaleY(CLOSED_SCALE)
            .alpha(0f)
            .setInterpolator(new PathInterpolator(0.4f, 0f, 0.8f, 1f))
            .setDuration(CLOSE_MS)
            .withEndAction(() -> {
                setVisibility(GONE);
                onDone.run();
            })
            .start();
    }

    /** Moves the card behind the submenu that opened from it, or back to the front. */
    void setBehind(boolean behind) {
        float scale = behind ? BEHIND_SCALE : 1f;
        animate().scaleX(scale).scaleY(scale).alpha(1f).setDuration(CLOSE_MS).withEndAction(null).start();
        rows.animate().alpha(behind ? BEHIND_ALPHA : 1f).setDuration(CLOSE_MS).start();
    }

    private void addHeader(BarItem parent, Runnable onBack) {
        LinearLayout header = makeRowFrame(true);
        header.addView(makeIcon(ChromeIcons.from(getContext(), parent.icon()), chrome.theme().label(), ICON_CENTER_DP));
        header.addView(makeLabel(parent.title(), chrome.theme().label(), true, TEXT_START_DP));
        header.addView(makeEndIcon(ChromeIcons.CHEVRON_DOWN));
        header.setContentDescription(parent.title() + ", zurück");
        header.setOnClickListener((view) -> onBack.run());
        rows.addView(header);
        View line = new View(getContext());
        line.setBackgroundColor(chrome.theme().separator());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, chrome.px(1));
        params.setMargins(chrome.px(END_DP), chrome.px(10), chrome.px(END_DP), chrome.px(10));
        rows.addView(line, params);
    }

    private View makeRow(BarItem entry, boolean hasTicks) {
        ChromeTheme theme = chrome.theme();
        int color = entry.destructive() ? theme.destructive() : theme.label();
        int shift = hasTicks ? TICK_ROOM_DP : 0;
        LinearLayout row = makeRowFrame(entry.enabled());
        if (hasTicks) {
            ChromeIcons.Icon tick = entry.checked() ? ChromeIcons.builtIn(getContext(), ChromeIcons.CHECKMARK, 16) : null;
            row.addView(makeIcon(tick, theme.label(), TICK_CENTER_DP));
        }
        int iconCenter = hasTicks ? ICON_CENTER_DP + shift - TICK_CENTER_DP - ICON_BOX_DP / 2 : ICON_CENTER_DP;
        row.addView(makeIcon(ChromeIcons.from(getContext(), entry.icon()), entry.tint() == null ? color : entry.tint(), iconCenter));
        row.addView(makeLabel(entry.title(), color, false, TEXT_START_DP));
        if (entry.hasMenu()) {
            row.addView(makeEndIcon(ChromeIcons.CHEVRON_RIGHT));
        }
        row.setContentDescription(entry.title());
        ViewCompat.setAccessibilityDelegate(row, new EntryDelegate(entry.checked()));
        return row;
    }

    private LinearLayout makeRowFrame(boolean enabled) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, chrome.px(END_DP), 0);
        row.setMinimumHeight(chrome.px(ROW_DP));
        row.setEnabled(enabled);
        row.setAlpha(enabled ? 1f : DISABLED_ALPHA);
        Drawable mask = new ColorDrawable(0xFFFFFFFF);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(chrome.theme().pill()), null, mask));
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** A label that begins `startDp` from the card's edge, after an icon centred at {@link #ICON_CENTER_DP}. */
    private TextView makeLabel(String text, int color, boolean strong, int startDp) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextColor(color);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        label.setTypeface(Typeface.create(strong ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        label.setIncludeFontPadding(false);
        label.setMaxLines(2);
        label.setPadding(chrome.px(startDp - ICON_CENTER_DP - ICON_BOX_DP / 2f), chrome.px(9), 0, chrome.px(9));
        label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return label;
    }

    private View makeEndIcon(String glyph) {
        View icon = makeIcon(ChromeIcons.builtIn(getContext(), glyph, 14), chrome.theme().label(), ICON_BOX_DP / 2);
        ((LinearLayout.LayoutParams) icon.getLayoutParams()).rightMargin = chrome.px(-6);
        return icon;
    }

    /** An icon in a fixed box whose centre lies `centerDp` behind the previous view, so labels line up. */
    private View makeIcon(ChromeIcons.Icon icon, int color, int centerDp) {
        ImageView image = new ImageView(getContext());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(chrome.px(ICON_BOX_DP), chrome.px(ICON_BOX_DP));
        params.leftMargin = chrome.px(centerDp - ICON_BOX_DP / 2f);
        image.setLayoutParams(params);
        if (icon == null) {
            return image;
        }
        Drawable drawable = icon.drawable().mutate();
        if (icon.template()) {
            drawable.setTint(color);
        }
        image.setImageDrawable(drawable);
        float scale = Math.min(1f, ICON_LIMIT_DP / Math.max(icon.widthDp(), icon.heightDp()));
        int horizontal = Math.round(chrome.dp(ICON_BOX_DP - icon.widthDp() * scale) / 2f);
        int vertical = Math.round(chrome.dp(ICON_BOX_DP - icon.heightDp() * scale) / 2f);
        image.setPadding(horizontal, vertical, horizontal, vertical);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return image;
    }

    /** Announces an entry as a button and says whether it is ticked. */
    private static final class EntryDelegate extends AccessibilityDelegateCompat {

        private final boolean checked;

        EntryDelegate(boolean checked) {
            this.checked = checked;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName("android.widget.Button");
            info.setSelected(checked);
        }
    }
}
