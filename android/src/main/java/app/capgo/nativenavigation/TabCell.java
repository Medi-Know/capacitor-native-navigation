package app.capgo.nativenavigation;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

/**
 * One tab: an icon over its label, or in a bar at the top its label alone. The row draws it, once in the colour of rest and once in the
 * tint inside the pill; as a view it only carries what TalkBack reads and taps.
 */
@SuppressLint("ViewConstructor")
final class TabCell extends View {

    private static final float ICON_CENTER_DP = 24f;
    private static final float BASELINE_DP = 48.7f;
    private static final float LABEL_DP = 11f;
    private static final float LABEL_SPACING = 0.02f;
    private static final float TOP_LABEL_DP = 17f;
    private static final float TOP_SEARCH_ICON_DP = 18f;
    private static final float BADGE_DP = 17f;
    private static final float BADGE_X_DP = 13f;
    private static final float BADGE_TOP_DP = 5f;
    private static final float DISABLED_ALPHA = 0.35f;
    /** iOS draws the system's magnifier larger than the icons the app brings. */
    private static final float SEARCH_ICON_DP = 22f;

    private final GlassChrome chrome;
    private final TabRow.Tab tab;
    private final TabRow.TabColors colors;
    private final Drawable icon;
    private final Drawable selectedIcon;
    private final float iconScale;
    private boolean isTop = false;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);

    TabCell(GlassChrome chrome, TabRow.Tab tab, TabRow.TabColors colors) {
        super(chrome.getContext());
        this.chrome = chrome;
        this.tab = tab;
        this.colors = colors;
        icon = copyOf(tab.icon());
        selectedIcon = tab.selectedIcon() == null ? icon : copyOf(tab.selectedIcon());
        iconScale = tab.isSearch() && tab.icon() != null ? SEARCH_ICON_DP / tab.icon().heightDp() : 1f;
        text.setTextSize(chrome.dp(LABEL_DP));
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setLetterSpacing(LABEL_SPACING);
        text.setTextAlign(Paint.Align.CENTER);
        setContentDescription(hasBadge() ? tab.title() + ", " + tab.badge() : tab.title());
        setEnabled(tab.enabled());
    }

    TabRow.Tab tab() {
        return tab;
    }

    /** Whether the bar stands at the top: words only there, and for search the magnifier only. */
    void setTop(boolean top) {
        isTop = top;
        text.setTextSize(chrome.dp(top ? TOP_LABEL_DP : LABEL_DP));
        text.setLetterSpacing(top ? 0f : LABEL_SPACING);
    }

    private boolean showsOnlyIcon() {
        return isTop && tab.isSearch() && tab.icon() != null;
    }

    float labelWidth() {
        if (isTop) {
            return showsOnlyIcon() ? chrome.dp(TOP_SEARCH_ICON_DP) : text.measureText(tab.title());
        }
        return colors.showsLabels() ? text.measureText(tab.title()) : 0f;
    }

    /**
     * Draws the tab.
     *
     * @param x Centre of the tab.
     * @param fold 0 as part of the full bar, 1 as the icon in the middle of its circle.
     * @param strength Alpha of the whole tab.
     */
    void paint(Canvas canvas, float x, float fold, float strength, boolean isActive) {
        float alpha = strength * (tab.enabled() ? 1f : DISABLED_ALPHA);
        int color = isActive ? colors.tint() : colors.inactive();
        float middle = getHeight() / 2f;
        if (isTop) {
            paintAtTop(canvas, x, middle, color, alpha, isActive);
            return;
        }
        float iconY = colors.showsLabels() ? chrome.dp(ICON_CENTER_DP) : middle;
        if (colors.showsIcons()) {
            paintIcon(canvas, isActive ? selectedIcon : icon, x, iconY + (middle - iconY) * fold, iconScale, color, alpha);
        }
        float labelAlpha = alpha * Math.max(0f, 1f - 3f * fold);
        if (colors.showsLabels() && labelAlpha > 0f) {
            text.setColor(ChromeTheme.fade(color, labelAlpha));
            CharSequence title = TextUtils.ellipsize(tab.title(), text, getWidth(), TextUtils.TruncateAt.END);
            canvas.drawText(title, 0, title.length(), x, chrome.dp(BASELINE_DP), text);
        }
        if (hasBadge()) {
            paintBadge(canvas, x, chrome.dp(BADGE_TOP_DP), alpha);
        }
    }

    private void paintAtTop(Canvas canvas, float x, float middle, int color, float alpha, boolean isActive) {
        if (showsOnlyIcon()) {
            float scale = TOP_SEARCH_ICON_DP / tab.icon().heightDp();
            paintIcon(canvas, isActive ? selectedIcon : icon, x, middle, scale, color, alpha);
        } else {
            text.setColor(ChromeTheme.fade(color, alpha));
            CharSequence title = TextUtils.ellipsize(tab.title(), text, getWidth(), TextUtils.TruncateAt.END);
            canvas.drawText(title, 0, title.length(), x, middle - (text.ascent() + text.descent()) / 2f, text);
        }
        if (hasBadge()) {
            float size = text.getTextSize();
            float edge = labelWidth() / 2f;
            text.setTextSize(chrome.dp(LABEL_DP));
            paintBadge(canvas, x + edge - chrome.dp(BADGE_X_DP - 6), 0f, alpha);
            text.setTextSize(size);
        }
    }

    private void paintIcon(Canvas canvas, Drawable drawable, float x, float y, float scale, int color, float alpha) {
        if (drawable == null) {
            return;
        }
        ChromeIcons.Icon source = drawable == icon ? tab.icon() : tab.selectedIcon();
        float halfWidth = chrome.dp(source.widthDp()) * scale / 2f;
        float halfHeight = chrome.dp(source.heightDp()) * scale / 2f;
        drawable.setBounds(
            Math.round(x - halfWidth),
            Math.round(y - halfHeight),
            Math.round(x + halfWidth),
            Math.round(y + halfHeight)
        );
        if (source.template()) {
            drawable.setTint(color | 0xFF000000);
        }
        drawable.setAlpha(Math.round(255 * alpha * (source.template() ? (color >>> 24) / 255f : 1f)));
        drawable.draw(canvas);
    }

    private void paintBadge(Canvas canvas, float x, float top, float alpha) {
        text.setColor(ChromeTheme.fade(colors.badgeText(), alpha));
        float height = chrome.dp(BADGE_DP);
        float width = Math.max(height, text.measureText(tab.badge()) + chrome.dp(10));
        float left = x + chrome.dp(BADGE_X_DP) - width / 2f;
        badge.setColor(ChromeTheme.fade(colors.badge(), alpha));
        canvas.drawRoundRect(left, top, left + width, top + height, height / 2f, height / 2f, badge);
        canvas.drawText(tab.badge(), left + width / 2f, top + height / 2f - (text.ascent() + text.descent()) / 2f, text);
    }

    private boolean hasBadge() {
        return tab.badge() != null && !tab.badge().isEmpty() && !"0".equals(tab.badge());
    }

    private Drawable copyOf(ChromeIcons.Icon source) {
        if (source == null) {
            return null;
        }
        Drawable.ConstantState state = source.drawable().getConstantState();
        return state == null ? source.drawable() : state.newDrawable(getResources()).mutate();
    }

    /** A view that never draws asks for no frame, so TalkBack's mark would stay on the last tab. */
    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        boolean isDone = super.performAccessibilityAction(action, arguments);
        if (getParent() instanceof View row) {
            row.invalidate();
        }
        return isDone;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(Button.class.getName());
    }
}
