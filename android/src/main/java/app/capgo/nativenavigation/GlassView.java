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
    private static final float SHADOW_RADIUS_DP = 10f;
    private static final float SHADOW_OFFSET_DP = 4f;
    /** A menu floats higher than a bar. */
    private static final float MENU_SHADOW_RADIUS_DP = 30f;
    private static final float MENU_SHADOW_OFFSET_DP = 8f;
    private static final float MENU_SHADOW_STRENGTH = 3f;
    private static final float HAIRLINE_DP = 0.7f;
    /** Share of the hairline's strength at the top and bottom of a light bar. */
    private static final float FLAT_EDGE_STRENGTH = 0.45f;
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
        this.lens = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? new GlassLens() : null;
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
        float blur = chrome.dp(isMenu ? MENU_SHADOW_RADIUS_DP : SHADOW_RADIUS_DP);
        float offset = chrome.dp(isMenu ? MENU_SHADOW_OFFSET_DP : SHADOW_OFFSET_DP);
        shadowPaint.setShadowLayer(blur, 0, offset, ChromeTheme.fade(theme.shadow(), isMenu ? MENU_SHADOW_STRENGTH : 1f));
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated()) {
                int save = canvas.save();
                canvas.clipPath(shape);
                GlassMaterial material = isMenu ? theme.menuGlass() : theme.glass();
                lens.draw(canvas, this, chrome.backdrop(), material, radius, chrome.dp(RIM_DP));
                canvas.restoreToCount(save);
            } else {
                paint.setColor(theme.glassFallback());
                canvas.drawPath(shape, paint);
            }
        }
        if (glow > 0f) {
            paint.setColor(Color.argb(Math.round(glow * (theme.dark() ? 28 : 90)), 255, 255, 255));
            canvas.drawPath(shape, paint);
        }
    }

    /** A dark hairline, strongest where the edge is upright, and the light caught just inside it. */
    private void drawRim(Canvas canvas, ChromeTheme theme, float radius) {
        float height = getHeight();
        int upright = theme.hairline();
        int flat = theme.dark() ? 0 : ChromeTheme.fade(upright, FLAT_EDGE_STRENGTH);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.BLACK);
        paint.setShader(
            new LinearGradient(0, 0, 0, height, new int[] { flat, upright, flat }, null, Shader.TileMode.CLAMP)
        );
        strokeInside(canvas, radius, 0, HAIRLINE_DP);
        paint.setShader(null);
        if (fill == null) {
            paint.setColor(theme.edgeLight());
            strokeInside(canvas, radius, HAIRLINE_DP, 1f);
            paint.setColor(ChromeTheme.fade(theme.edgeLight(), 0.35f));
            strokeInside(canvas, radius, HAIRLINE_DP + 1f, 1.6f);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Strokes the outline as a band of `widthDp` that begins `insetDp` inside the edge. */
    private void strokeInside(Canvas canvas, float radius, float insetDp, float widthDp) {
        float inset = chrome.dp(insetDp + widthDp / 2f);
        paint.setStrokeWidth(chrome.dp(widthDp));
        float corner = Math.max(0f, radius - inset);
        canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset, corner, corner, paint);
    }
}
