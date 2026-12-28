package app.capgo.nativenavigation;

import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * The page's upper edge under the navbar, in the two forms the iOS app has.
 *
 * On a tab the page only blurs softly behind the status bar and runs clear under the buttons. A
 * detail page has a title to read, so there a blurred band ends sharply below the navbar.
 */
final class EdgeFadeView extends View {

    private static final float SOFT_TINT_ALPHA = 0.35f;
    private static final float SOFT_TINT_ALPHA_WITHOUT_BLUR = 0.94f;
    private static final float BAND_ALPHA_WITHOUT_BLUR = 0.97f;

    private final GlassChrome chrome;
    private final Paint paint = new Paint();
    private boolean isBand = false;

    EdgeFadeView(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Whether to draw the band of a detail page instead of the soft edge. */
    void setBand(boolean band) {
        isBand = band;
        invalidate();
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
        if (isBand) {
            drawBand(canvas, canBlur);
        } else {
            drawSoftEdge(canvas, canBlur);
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

    private void drawSoftEdge(Canvas canvas, boolean canBlur) {
        int height = getHeight();
        if (canBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            int layer = canvas.saveLayer(0, 0, getWidth(), height, null);
            canvas.clipRect(0, 0, getWidth(), height);
            chrome.backdrop().draw(canvas, this);
            paint.setShader(ramp(Color.BLACK));
            paint.setBlendMode(BlendMode.DST_IN);
            canvas.drawRect(0, 0, getWidth(), height, paint);
            paint.setBlendMode(null);
            canvas.restoreToCount(layer);
        }
        int color = chrome.backdrop().pageColor();
        paint.setShader(ramp(ChromeTheme.fade(color, canBlur ? SOFT_TINT_ALPHA : SOFT_TINT_ALPHA_WITHOUT_BLUR)));
        canvas.drawRect(0, 0, getWidth(), height, paint);
    }

    private LinearGradient ramp(int color) {
        return new LinearGradient(
            0,
            0,
            0,
            getHeight(),
            new int[] { color, ChromeTheme.fade(color, 0.9f), ChromeTheme.fade(color, 0f) },
            new float[] { 0f, 0.45f, 1f },
            Shader.TileMode.CLAMP
        );
    }
}
