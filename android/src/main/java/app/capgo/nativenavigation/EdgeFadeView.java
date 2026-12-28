package app.capgo.nativenavigation;

import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/** The page's upper edge under the navbar, in the forms of {@link EdgeStyle}. */
final class EdgeFadeView extends View {

    private static final float SOFT_TINT_ALPHA = 0.35f;
    private static final float SOFT_TINT_ALPHA_WITHOUT_BLUR = 0.94f;
    /** The soft edge keeps this share of its strength down to this part of its height. */
    private static final float SOFT_SHARE = 0.9f;
    private static final float SOFT_STOP = 0.45f;
    private static final float BAND_ALPHA_WITHOUT_BLUR = 0.97f;

    /** How far the veil reaches below the status bar, and up to where it is even. */
    private static final int VEIL_DP = 93;
    private static final int VEIL_EVEN_DP = 46;

    private final GlassChrome chrome;
    private final Paint paint = new Paint();
    private EdgeStyle style = EdgeStyle.SOFT;

    EdgeFadeView(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setStyle(EdgeStyle edgeStyle) {
        style = edgeStyle;
        invalidate();
    }

    static int heightBelowStatusBar(EdgeStyle style) {
        return switch (style) {
            case BAND -> GlassNavbar.HEIGHT_DP;
            case VEIL -> VEIL_DP;
            case SOFT, CLEAR -> 0;
        };
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        chrome.backdrop().register(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        chrome.backdrop().unregister(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        boolean canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated();
        switch (style) {
            case BAND -> drawBand(canvas, canBlur);
            case VEIL -> {
                float even = 1f - chrome.dp(VEIL_DP - VEIL_EVEN_DP) / getHeight();
                drawBlur(canvas, canBlur, 1f, even);
                drawTint(canvas, chrome.theme().veil(), 1f, even);
            }
            case CLEAR -> drawBlur(canvas, canBlur, SOFT_SHARE, SOFT_STOP);
            case SOFT -> {
                drawBlur(canvas, canBlur, SOFT_SHARE, SOFT_STOP);
                float alpha = canBlur ? SOFT_TINT_ALPHA : SOFT_TINT_ALPHA_WITHOUT_BLUR;
                drawTint(canvas, ChromeTheme.fade(chrome.backdrop().pageColor(), alpha), SOFT_SHARE, SOFT_STOP);
            }
        }
    }

    private void drawBand(Canvas canvas, boolean canBlur) {
        int scrim = chrome.theme().scrim();
        if (canBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            int save = canvas.save();
            canvas.clipRect(0, 0, getWidth(), getHeight());
            chrome.backdrop().draw(canvas, this);
            canvas.drawColor(scrim);
            canvas.restoreToCount(save);
            return;
        }
        paint.setShader(null);
        paint.setColor(ChromeTheme.fade(chrome.backdrop().pageColor(), BAND_ALPHA_WITHOUT_BLUR));
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
    }

    /** Blurs the page, with `share` of the strength left at `stop` and none at the lower end. */
    private void drawBlur(Canvas canvas, boolean canBlur, float share, float stop) {
        if (!canBlur || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        int layer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
        canvas.clipRect(0, 0, getWidth(), getHeight());
        chrome.backdrop().draw(canvas, this);
        paint.setShader(ramp(Color.BLACK, share, stop));
        paint.setBlendMode(BlendMode.DST_IN);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        paint.setBlendMode(null);
        canvas.restoreToCount(layer);
    }

    private void drawTint(Canvas canvas, int color, float share, float stop) {
        paint.setShader(ramp(color, share, stop));
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
    }

    private LinearGradient ramp(int color, float share, float stop) {
        int[] colors = { color, ChromeTheme.fade(color, share), ChromeTheme.fade(color, 0f) };
        return new LinearGradient(0, 0, 0, getHeight(), colors, new float[] { 0f, stop, 1f }, Shader.TileMode.CLAMP);
    }
}
