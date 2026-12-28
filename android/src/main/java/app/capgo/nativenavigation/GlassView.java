package app.capgo.nativenavigation;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Build;
import android.widget.FrameLayout;

/**
 * A piece of glass: the blurred page, a tint over it, a lit rim and a soft shadow.
 *
 * Below Android 12 there is no blur, so the tint is nearly opaque there. The shadow lies outside
 * the view's bounds; parents must not clip their children.
 */
final class GlassView extends FrameLayout {

    private static final float RIM_DP = 12f;
    private static final float SHADOW_RADIUS_DP = 18f;
    private static final float SHADOW_OFFSET_DP = 6f;
    private static final float PRESSED_SCALE = 1.05f;
    private static final long PRESS_MS = 180;

    private final GlassChrome chrome;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final GlassLens lens;
    private float fixedCornerRadius = -1f;
    private Integer fill;
    private boolean isMenu = false;
    private float glow = 0f;
    private ValueAnimator pressAnimation;

    GlassView(GlassChrome chrome) {
        super(chrome.getContext());
        this.chrome = chrome;
        this.lens = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? new GlassLens() : null;
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
    }

    /** A fixed corner radius in px; without one the view is a capsule. */
    void setCornerRadius(float radius) {
        fixedCornerRadius = radius;
        invalidate();
    }

    /** Fills the glass with a solid colour, for a prominent button. */
    void setFill(Integer color) {
        fill = color;
        invalidate();
    }

    /** The denser material menus use, so their text stays readable. */
    void setMenuMaterial() {
        isMenu = true;
    }

    /** Lifts and lights the glass while a finger rests on it. */
    void setGlassPressed(boolean pressed) {
        float target = pressed ? 1f : 0f;
        if (pressAnimation != null) {
            pressAnimation.cancel();
        }
        pressAnimation = ValueAnimator.ofFloat(glow, target).setDuration(PRESS_MS);
        pressAnimation.addUpdateListener((animation) -> {
            glow = (float) animation.getAnimatedValue();
            float scale = 1f + (PRESSED_SCALE - 1f) * glow;
            setScaleX(scale);
            setScaleY(scale);
            invalidate();
        });
        pressAnimation.start();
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
        int width = getWidth();
        int height = getHeight();
        if (width == 0 || height == 0) {
            return;
        }
        ChromeTheme theme = chrome.theme();
        float radius = Math.min(fixedCornerRadius >= 0 ? fixedCornerRadius : height / 2f, Math.min(width, height) / 2f);
        shape.rewind();
        shape.addRoundRect(0, 0, width, height, radius, radius, Path.Direction.CW);

        drawShadow(canvas, theme);
        drawMaterial(canvas, theme, radius);
        drawRim(canvas, theme, radius);
    }

    private void drawShadow(Canvas canvas, ChromeTheme theme) {
        // Shadow layers of shapes are hardware accelerated from Android 9 on.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return;
        }
        shadowPaint.setColor(Color.BLACK);
        shadowPaint.setShadowLayer(chrome.dp(SHADOW_RADIUS_DP), 0, chrome.dp(SHADOW_OFFSET_DP), theme.shadow());
        int save = canvas.save();
        canvas.clipOutPath(shape);
        canvas.drawPath(shape, shadowPaint);
        canvas.restoreToCount(save);
    }

    private void drawMaterial(Canvas canvas, ChromeTheme theme, float radius) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        if (fill != null) {
            paint.setColor(fill);
            canvas.drawPath(shape, paint);
        } else {
            boolean canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated();
            if (canBlur) {
                int save = canvas.save();
                canvas.clipPath(shape);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isMenu) {
                    lens.draw(canvas, this, chrome.backdrop(), radius, chrome.dp(RIM_DP));
                } else {
                    chrome.backdrop().draw(canvas, this);
                }
                canvas.restoreToCount(save);
            }
            int tint = !canBlur ? theme.glassFallback() : isMenu ? theme.menuGlass() : theme.glass();
            paint.setColor(tint);
            canvas.drawPath(shape, paint);
        }
        if (glow > 0f) {
            paint.setColor(Color.argb(Math.round(glow * (theme.dark() ? 28 : 90)), 255, 255, 255));
            canvas.drawPath(shape, paint);
        }
    }

    /** A dark hairline that separates glass from a white page, and the light caught by the rim. */
    private void drawRim(Canvas canvas, ChromeTheme theme, float radius) {
        float width = getWidth();
        float height = getHeight();
        float line = chrome.dp(1f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(line / 2f);
        paint.setShader(null);
        paint.setColor(theme.hairline());
        canvas.drawRoundRect(0, 0, width, height, radius, radius, paint);

        int bright = theme.edgeLight();
        int dim = ChromeTheme.fade(bright, 0.25f);
        paint.setStrokeWidth(line);
        paint.setColor(Color.BLACK);
        paint.setShader(
            new LinearGradient(
                0,
                0,
                Math.min(width, height * 2f),
                height,
                new int[] { bright, dim, dim, bright },
                new float[] { 0f, 0.4f, 0.6f, 1f },
                Shader.TileMode.CLAMP
            )
        );
        float inset = line * 0.75f;
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius - inset, radius - inset, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }
}
