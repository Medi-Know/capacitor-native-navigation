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
 * The soft edge under the navbar: the page blurs and fades into its own background colour towards
 * the top of the screen, the counterpart of the iOS scroll edge effect.
 */
final class EdgeFadeView extends View {

    private static final float BLUR_DP = 6f;
    /** Share of the view, from the top, in which the effect is at full strength. */
    private static final float SOLID_SHARE = 0.55f;
    private static final float TINT_ALPHA = 0.72f;
    private static final float TINT_ALPHA_WITHOUT_BLUR = 0.94f;

    private final GlassChrome chrome;
    private final GlassBlur blur;
    private final Paint paint = new Paint();

    EdgeFadeView(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        this.blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? new GlassBlur(chrome.dp(BLUR_DP)) : null;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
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
        int height = getHeight();
        boolean canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blur != null && canvas.isHardwareAccelerated();
        if (canBlur) {
            int layer = canvas.saveLayer(0, 0, getWidth(), height, null);
            canvas.clipRect(0, 0, getWidth(), height);
            blur.draw(canvas, this, chrome.backdrop(), 0f, 0f);
            paint.setShader(ramp(Color.BLACK));
            paint.setBlendMode(BlendMode.DST_IN);
            canvas.drawRect(0, 0, getWidth(), height, paint);
            paint.setBlendMode(null);
            canvas.restoreToCount(layer);
        }
        int color = chrome.backdrop().pageColor();
        paint.setShader(ramp(ChromeTheme.fade(color, canBlur ? TINT_ALPHA : TINT_ALPHA_WITHOUT_BLUR)));
        canvas.drawRect(0, 0, getWidth(), height, paint);
    }

    private LinearGradient ramp(int color) {
        return new LinearGradient(
            0,
            0,
            0,
            getHeight(),
            new int[] { color, color, ChromeTheme.fade(color, 0.45f), ChromeTheme.fade(color, 0f) },
            new float[] { 0f, SOLID_SHARE, 0.8f, 1f },
            Shader.TileMode.CLAMP
        );
    }
}
